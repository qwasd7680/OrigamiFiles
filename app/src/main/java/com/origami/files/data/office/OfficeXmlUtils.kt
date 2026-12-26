package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.roundToInt

internal object OfficeXmlUtils {
    const val MAX_XML_BYTES = 24 * 1024 * 1024
    const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
    const val MAX_TOTAL_IMAGE_BYTES = 32 * 1024 * 1024
    const val MAX_SHEET_ROWS = 2000
    const val MAX_SHEET_COLS = 64

    fun normalizeZipPath(path: String): String {
        val parts = mutableListOf<String>()
        for (segment in path.replace('\\', '/').split('/')) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(segment)
            }
        }
        return parts.joinToString("/")
    }

    fun resolveRelativePath(baseDir: String, target: String): String {
        val clean = target.replace('\\', '/')
        return if (clean.startsWith("/")) {
            normalizeZipPath(clean.trimStart('/'))
        } else {
            normalizeZipPath(if (baseDir.isEmpty()) clean else "$baseDir/$clean")
        }
    }

    fun findEntryBytes(zip: ZipFile, rawPath: String, maxBytes: Int = MAX_XML_BYTES): ByteArray? {
        val normalized = normalizeZipPath(rawPath)
        val entry = zip.getEntry(normalized)
            ?: zip.entries().asSequence().firstOrNull { normalizeZipPath(it.name).equals(normalized, ignoreCase = true) }
            ?: return null
        if (entry.isDirectory) return null
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream(entry.size.coerceIn(1024L, 64L * 1024).toInt())
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalStateException(AppStrings.get(R.string.err_office_too_large))
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    fun parseXmlEntry(zip: ZipFile, path: String, maxBytes: Int = MAX_XML_BYTES): Document? {
        val bytes = findEntryBytes(zip, path, maxBytes) ?: return null
        return parseXml(bytes)
    }

    fun parseRels(zip: ZipFile, relsPath: String): Map<String, Pair<String, String>> {
        val doc = parseXmlEntry(zip, relsPath) ?: return emptyMap()
        val result = mutableMapOf<String, Pair<String, String>>()
        val nodes = doc.documentElement.childElements("Relationship")
        for (el in nodes) {
            val id = el.getAttribute("Id")
            val target = el.getAttribute("Target")
            val type = el.getAttribute("Type")
            if (id.isNotEmpty() && target.isNotEmpty()) {
                result[id] = target to type
            }
        }
        return result
    }

    fun Element.localNameCompat(): String = localName ?: tagName.substringAfter(':')

    fun Node.childElements(localName: String? = null): List<Element> {
        val list = mutableListOf<Element>()
        var child = firstChild
        while (child != null) {
            if (child is Element && (localName == null || child.localNameCompat() == localName)) {
                list.add(child)
            }
            child = child.nextSibling
        }
        return list
    }

    fun Element.firstChildElement(localName: String): Element? {
        var child = firstChild
        while (child != null) {
            if (child is Element && child.localNameCompat() == localName) return child
            child = child.nextSibling
        }
        return null
    }

    fun Element.descendantElements(localName: String): List<Element> {
        val result = mutableListOf<Element>()
        fun walk(node: Node) {
            var child = node.firstChild
            while (child != null) {
                if (child is Element) {
                    if (child.localNameCompat() == localName) result.add(child)
                    walk(child)
                }
                child = child.nextSibling
            }
        }
        walk(this)
        return result
    }

    fun Element.attr(localName: String): String? {
        if (hasAttribute(localName)) return getAttribute(localName).takeIf { it.isNotEmpty() }
        val attrs = attributes
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            val name = a.localName ?: a.nodeName.substringAfter(':')
            if (name == localName) return a.nodeValue?.takeIf { it.isNotEmpty() }
        }
        return null
    }

    /** Reads an OOXML relationship attribute (e.g. `r:id`, `r:embed`, `r:link`) without colliding with unprefixed `id`. */
    fun Element.relAttr(localName: String): String? {
        val ns = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        if (hasAttributeNS(ns, localName)) {
            return getAttributeNS(ns, localName).takeIf { it.isNotEmpty() }
        }
        val attrs = attributes
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            val nodeName = a.nodeName
            if (nodeName == "r:$localName" || nodeName.endsWith(":$localName")) {
                return a.nodeValue?.takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    fun parseHexColorArgb(raw: String?, defaultAlpha: Int = 0xFF): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("#").lowercase(Locale.US)
        if (cleaned == "auto" || cleaned == "none" || cleaned == "transparent") return null
        val named = WORD_NAMED_COLORS[cleaned]
        if (named != null) return named
        return when (cleaned.length) {
            6 -> cleaned.toIntOrNull(16)?.let { (defaultAlpha shl 24) or it }
            8 -> cleaned.toLongOrNull(16)?.toInt()
            3 -> {
                val r = cleaned[0].digitToIntOrNull(16) ?: return null
                val g = cleaned[1].digitToIntOrNull(16) ?: return null
                val b = cleaned[2].digitToIntOrNull(16) ?: return null
                (defaultAlpha shl 24) or ((r * 17) shl 16) or ((g * 17) shl 8) or (b * 17)
            }
            else -> null
        }
    }

    fun applyTint(argb: Int, tint: Double): Int {
        if (tint == 0.0) return argb
        val a = (argb ushr 24) and 0xFF
        var r = ((argb ushr 16) and 0xFF).toDouble()
        var g = ((argb ushr 8) and 0xFF).toDouble()
        var b = (argb and 0xFF).toDouble()
        if (tint > 0.0) {
            r += (255.0 - r) * tint
            g += (255.0 - g) * tint
            b += (255.0 - b) * tint
        } else {
            val factor = 1.0 + tint
            r *= factor
            g *= factor
            b *= factor
        }
        return (a shl 24) or
            (r.roundToInt().coerceIn(0, 255) shl 16) or
            (g.roundToInt().coerceIn(0, 255) shl 8) or
            b.roundToInt().coerceIn(0, 255)
    }

    private val WORD_NAMED_COLORS = mapOf(
        "black" to 0xFF000000.toInt(),
        "blue" to 0xFF0000FF.toInt(),
        "cyan" to 0xFF00FFFF.toInt(),
        "green" to 0xFF008000.toInt(),
        "magenta" to 0xFFFF00FF.toInt(),
        "red" to 0xFFFF0000.toInt(),
        "yellow" to 0xFFFFFF00.toInt(),
        "white" to 0xFFFFFFFF.toInt(),
        "darkblue" to 0xFF00008B.toInt(),
        "darkcyan" to 0xFF008B8B.toInt(),
        "darkgreen" to 0xFF006400.toInt(),
        "darkmagenta" to 0xFF8B008B.toInt(),
        "darkred" to 0xFF8B0000.toInt(),
        "darkyellow" to 0xFF808000.toInt(),
        "darkgray" to 0xFFA9A9A9.toInt(),
        "darkgrey" to 0xFFA9A9A9.toInt(),
        "lightgray" to 0xFFD3D3D3.toInt(),
        "lightgrey" to 0xFFD3D3D3.toInt(),
    )

    fun parseCellRef(ref: String): Pair<Int, Int>? {
        if (ref.isEmpty()) return null
        var col = 0
        var i = 0
        while (i < ref.length && ref[i].isLetter()) {
            val value = ref[i].uppercaseChar() - 'A' + 1
            if (value !in 1..26 || col > (Int.MAX_VALUE - value) / 26) return null
            col = col * 26 + value
            i++
        }
        val row = ref.substring(i).toIntOrNull() ?: return null
        if (col <= 0 || row <= 0) return null
        return (row - 1) to (col - 1)
    }

    fun columnLabel(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val QUOTED_LITERAL_REGEX = Regex("\"[^\"]*\"")
    private val BRACKET_SECTION_REGEX = Regex("\\[[^]]*]")

    fun isDateNumFmt(numFmtId: Int, formatCode: String?): Boolean {
        if (numFmtId in 14..22 || numFmtId in 27..36 || numFmtId in 45..47 || numFmtId in 50..58) return true
        if (formatCode.isNullOrBlank()) return false
        val stripped = formatCode
            .replace(QUOTED_LITERAL_REGEX, "")
            .replace(BRACKET_SECTION_REGEX, "")
            .lowercase(Locale.US)
        return ('y' in stripped || 'm' in stripped || 'd' in stripped) && '0' !in stripped && '#' !in stripped
    }

    fun formatExcelNumber(raw: String, numFmtId: Int = 0, formatCode: String? = null, knownDate: Boolean? = null): String {
        val value = raw.toDoubleOrNull() ?: return raw
        if (value.isNaN() || value.isInfinite()) return raw
        val isDate = knownDate ?: isDateNumFmt(numFmtId, formatCode)
        if (isDate && value in 0.0..100000.0) {
            val days = value.toLong()
            val minutes = ((value - days) * 1440.0).roundToInt()
            val hasTime = numFmtId in 18..22 || numFmtId in 45..47 || formatCode?.contains("h", true) == true
            val time = "%02d:%02d".format(Locale.ROOT, minutes / 60 % 24, minutes % 60)
            if (hasTime && (days == 0L || numFmtId in 18..21 || numFmtId in 45..47)) return time
            val date = EXCEL_EPOCH.plusDays(days + if (hasTime) minutes / 1440 else 0).format(DATE_FMT)
            return if (hasTime && minutes > 0) "$date $time" else date
        }
        if (numFmtId == 9 || formatCode?.contains("%") == true && formatCode.none { it == 'y' || it == 'd' }) {
            val pct = value * 100.0
            return if (numFmtId == 9 || abs(pct - pct.roundToInt()) < 1e-6) {
                "${pct.roundToInt()}%"
            } else {
                String.format(Locale.US, "%.2f%%", pct)
            }
        }
        if (abs(value - value.toLong()) < 1e-9 && abs(value) < 1e15) {
            return value.toLong().toString()
        }
        val rounded = String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
        return rounded.ifEmpty { "0" }
    }

    fun decodeTextWithFallback(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            start = 3
        } else if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        } else if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val utf8Decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching {
            utf8Decoder.decode(java.nio.ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
        }.getOrElse {
            val gbk = runCatching { Charset.forName("GB18030") }.getOrNull()
                ?: runCatching { Charset.forName("GBK") }.getOrNull()
                ?: Charsets.UTF_8
            String(bytes, start, bytes.size - start, gbk)
        }
    }
}
