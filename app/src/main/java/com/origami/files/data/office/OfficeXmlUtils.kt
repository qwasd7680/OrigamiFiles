package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.roundToInt

internal object OfficeXmlUtils {
    const val MAX_XML_BYTES = 24 * 1024 * 1024
    const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
    const val MAX_TOTAL_IMAGE_BYTES = 32 * 1024 * 1024
    const val MAX_SHEET_ROWS = 2000
    const val MAX_SHEET_COLS = 64
    const val MAX_RECURSION_DEPTH = 64
    private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val QUOTED_LITERAL_REGEX = Regex("\"[^\"]*\"")
    private val BRACKET_SECTION_REGEX = Regex("\\[[^]]*]")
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

    fun normalizeZipPath(path: String): String {
        val parts = mutableListOf<String>()
        for (seg in path.replace('\\', '/').split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    fun resolveRelativePath(baseDir: String, target: String): String = target.replace('\\', '/').let {
        val combined = when {
            it.startsWith("/") -> it.trimStart('/')
            baseDir.isEmpty() -> it
            else -> "$baseDir/$it"
        }
        normalizeZipPath(combined)
    }

    fun readStreamBounded(
        input: InputStream,
        maxBytes: Int,
        throwOnOverflow: Boolean = false,
        initialCapacity: Int = 8192,
    ): ByteArray {
        val out = ByteArrayOutputStream(initialCapacity.coerceIn(1024, 64 * 1024))
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                if (throwOnOverflow) throw IllegalStateException(AppStrings.get(R.string.err_office_too_large))
                break
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun findEntryBytes(zip: ZipFile, rawPath: String, maxBytes: Int = MAX_XML_BYTES): ByteArray? {
        val norm = normalizeZipPath(rawPath)
        val entry = zip.getEntry(norm)
            ?: zip.entries().asSequence().firstOrNull { normalizeZipPath(it.name).equals(norm, true) }
            ?: return null
        if (entry.isDirectory) return null
        return zip.getInputStream(entry).use {
            readStreamBounded(
                input = it,
                maxBytes = maxBytes,
                throwOnOverflow = true,
                initialCapacity = entry.size.coerceIn(1024L, 64L * 1024).toInt(),
            )
        }
    }

    fun loadZipImage(
        zip: ZipFile,
        baseDir: String,
        target: String,
        mediaBytes: MutableMap<String, ByteArray>,
        budgetUsed: IntArray,
    ): String? {
        val resolved = resolveRelativePath(baseDir, target)
        if (resolved in mediaBytes) return resolved
        if (budgetUsed[0] >= MAX_TOTAL_IMAGE_BYTES) return null
        val bytes = runCatching { findEntryBytes(zip, resolved, MAX_IMAGE_BYTES) }.getOrNull() ?: return null
        if (budgetUsed[0] + bytes.size > MAX_TOTAL_IMAGE_BYTES) return null
        mediaBytes[resolved] = bytes
        budgetUsed[0] += bytes.size
        return resolved
    }

    fun parseXml(bytes: ByteArray): Document = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
    }.newDocumentBuilder().parse(ByteArrayInputStream(bytes))

    fun hardenSaxFactory(): SAXParserFactory = SAXParserFactory.newInstance().apply {
        isNamespaceAware = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
    }

    fun parseXmlEntry(zip: ZipFile, path: String, maxBytes: Int = MAX_XML_BYTES): Document? =
        findEntryBytes(zip, path, maxBytes)?.let(::parseXml)

    fun parseRels(zip: ZipFile, relsPath: String): Map<String, Pair<String, String>> {
        val doc = parseXmlEntry(zip, relsPath) ?: return emptyMap()
        return buildMap {
            for (el in doc.documentElement.childElements("Relationship")) {
                val id = el.getAttribute("Id")
                val target = el.getAttribute("Target")
                if (id.isNotEmpty() && target.isNotEmpty()) put(id, target to el.getAttribute("Type"))
            }
        }
    }

    fun parseThemeColorMap(zip: ZipFile, themePath: String, defaults: Map<String, Int>): Map<String, Int> {
        val clrScheme = parseXmlEntry(zip, themePath)
            ?.documentElement
            ?.descendantElements("clrScheme")
            ?.firstOrNull()
            ?: return defaults
        val result = defaults.toMutableMap()
        for (el in clrScheme.childElements()) {
            val rawColor = el.firstChildElement("srgbClr")?.attr("val")
                ?: el.firstChildElement("sysClr")?.attr("lastClr")
            parseHexColorArgb(rawColor)?.let { result[el.localNameCompat()] = it }
        }
        result["dk1"]?.let { result["tx1"] = it }
        result["lt1"]?.let { result["bg1"] = it }
        result["dk2"]?.let { result["tx2"] = it }
        result["lt2"]?.let { result["bg2"] = it }
        return result
    }

    fun buildDenseRows(
        sparseRows: Map<Int, Map<Int, SheetCell>>,
        rowCount: Int,
        colCount: Int,
    ): List<List<SheetCell>> {
        val empty = SheetCell(text = "")
        return (0 until rowCount).map { r ->
            val rm = sparseRows[r]
            if (rm == null) List(colCount) { empty } else List(colCount) { c -> rm[c] ?: empty }
        }
    }

    fun estimateColumnWidths(
        rows: List<List<SheetCell>>,
        colCount: Int,
        sampleRows: Int = 80,
        overrides: Map<Int, Float> = emptyMap(),
        round: Boolean = false,
    ): List<Float> = (0 until colCount).map { c ->
        overrides[c] ?: run {
            var maxLen = 4
            for (r in 0 until minOf(rows.size, sampleRows)) {
                maxLen = maxOf(maxLen, rows[r].getOrNull(c)?.text?.length ?: 0)
            }
            val w = (maxLen * 9.5f + 22f).coerceIn(72f, 220f)
            if (round) w.roundToInt().toFloat() else w
        }
    }

    fun escapeHtml(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    fun Element.localNameCompat(): String = localName ?: tagName.substringAfter(':')

    fun Node.childElements(localName: String? = null): List<Element> = buildList {
        var child = firstChild
        while (child != null) {
            if (child is Element && (localName == null || child.localNameCompat() == localName)) add(child)
            child = child.nextSibling
        }
    }

    fun Element.firstChildElement(localName: String): Element? {
        var child = firstChild
        while (child != null) {
            if (child is Element && child.localNameCompat() == localName) return child
            child = child.nextSibling
        }
        return null
    }

    fun Element.descendantElements(localName: String): List<Element> = buildList {
        fun walk(node: Node) {
            var child = node.firstChild
            while (child != null) {
                if (child is Element) {
                    if (child.localNameCompat() == localName) add(child)
                    walk(child)
                }
                child = child.nextSibling
            }
        }
        walk(this@descendantElements)
    }

    fun Element.attr(localName: String): String? {
        if (hasAttribute(localName)) return getAttribute(localName).takeIf(String::isNotEmpty)
        for (i in 0 until attributes.length) {
            val a = attributes.item(i)
            if ((a.localName ?: a.nodeName.substringAfter(':')) == localName) {
                return a.nodeValue?.takeIf(String::isNotEmpty)
            }
        }
        return null
    }

    /** Reads an OOXML relationship attribute (`r:id`, `r:embed`, `r:link`) without colliding with unprefixed `id`. */
    fun Element.relAttr(localName: String): String? {
        if (hasAttributeNS(REL_NS, localName)) return getAttributeNS(REL_NS, localName).takeIf(String::isNotEmpty)
        for (i in 0 until attributes.length) {
            val a = attributes.item(i)
            if (a.nodeName == "r:$localName" || a.nodeName.endsWith(":$localName")) {
                return a.nodeValue?.takeIf(String::isNotEmpty)
            }
        }
        return null
    }

    fun Element.boolChild(localName: String): Boolean? =
        firstChildElement(localName)?.let { el -> el.attr("val").let { it != "0" && it != "false" } }

    fun parseHexColorArgb(raw: String?, defaultAlpha: Int = 0xFF): Int? {
        if (raw.isNullOrBlank()) return null
        val c = raw.trim().removePrefix("#").lowercase(Locale.US)
        if (c == "auto" || c == "none" || c == "transparent") return null
        WORD_NAMED_COLORS[c]?.let { return it }
        return when (c.length) {
            6 -> c.toIntOrNull(16)?.let { (defaultAlpha shl 24) or it }
            8 -> c.toLongOrNull(16)?.toInt()
            3 -> {
                val r = c[0].digitToIntOrNull(16) ?: return null
                val g = c[1].digitToIntOrNull(16) ?: return null
                val b = c[2].digitToIntOrNull(16) ?: return null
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
            val f = 1.0 + tint
            r *= f
            g *= f
            b *= f
        }
        return (a shl 24) or
            (r.roundToInt().coerceIn(0, 255) shl 16) or
            (g.roundToInt().coerceIn(0, 255) shl 8) or
            b.roundToInt().coerceIn(0, 255)
    }

    fun parseCellRef(ref: String): Pair<Int, Int>? {
        if (ref.isEmpty()) return null
        var col = 0
        var i = 0
        while (i < ref.length && ref[i].isLetter()) {
            val v = ref[i].uppercaseChar() - 'A' + 1
            if (v !in 1..26 || col > (Int.MAX_VALUE - v) / 26) return null
            col = col * 26 + v
            i++
        }
        val row = ref.substring(i).toIntOrNull() ?: return null
        return if (col <= 0 || row <= 0) null else (row - 1) to (col - 1)
    }

    fun columnLabel(index: Int): String = buildString {
        var n = index + 1
        while (n > 0) {
            append(('A'.code + (n - 1) % 26).toChar())
            n = (n - 1) / 26
        }
    }.reversed()

    fun isDateNumFmt(numFmtId: Int, formatCode: String?): Boolean {
        if (numFmtId in 14..22 || numFmtId in 27..36 || numFmtId in 45..47 || numFmtId in 50..58) return true
        if (formatCode.isNullOrBlank()) return false
        val s = formatCode
            .replace(QUOTED_LITERAL_REGEX, "")
            .replace(BRACKET_SECTION_REGEX, "")
            .lowercase(Locale.US)
        return ('y' in s || 'm' in s || 'd' in s) && '0' !in s && '#' !in s
    }

    fun formatExcelNumber(
        raw: String,
        numFmtId: Int = 0,
        formatCode: String? = null,
        knownDate: Boolean? = null,
    ): String {
        val value = raw.toDoubleOrNull() ?: return raw
        if (value.isNaN() || value.isInfinite()) return raw
        if ((knownDate ?: isDateNumFmt(numFmtId, formatCode)) && value in 0.0..100000.0) {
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
        if (abs(value - value.toLong()) < 1e-9 && abs(value) < 1e15) return value.toLong().toString()
        return String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.').ifEmpty { "0" }
    }

    fun decodeTextWithFallback(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val start = when {
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() -> 3
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> 0
        }
        val dec = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching { dec.decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString() }.getOrElse {
            val gbk = runCatching { Charset.forName("GB18030") }.getOrNull()
                ?: runCatching { Charset.forName("GBK") }.getOrNull()
                ?: Charsets.UTF_8
            String(bytes, start, bytes.size - start, gbk)
        }
    }
}
