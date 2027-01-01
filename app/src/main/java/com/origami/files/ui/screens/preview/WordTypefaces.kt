package com.origami.files.ui.screens.preview

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.font.WebFontDecoder
import com.origami.files.data.office.DocBlock
import com.origami.files.data.office.DocRun
import com.origami.files.data.office.OfficeXmlUtils
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import com.origami.files.data.office.ParsedDocument
import com.origami.files.data.office.WordFontMetrics
import com.origami.files.data.office.WordMetrics
import com.origami.files.data.office.faceStyle
import com.origami.files.data.office.kernEnabled
import com.origami.files.data.office.wordFontId
import com.origami.files.data.office.wordMetricId
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private data class Face(val id: String, val style: Int)

private fun genericFamily(id: String): String = when (id) {
    "simsun", "stsong", "stzhongsong", "stfangsong", "stkaiti", "fangsong", "kaiti", "msmincho",
    "mspmincho", "yumincho", "timesnewroman", "times", "tinos", "liberationserif", "cambria", "caladea", "georgia",
    "palatinolinotype", "bookantiqua", "garamond", "notoserifsc", "constantia", "baskerville" -> "serif"
    "consolas", "couriernew", "menlo", "monaco", "cascadiacode", "lucidaconsole" -> "monospace"
    "arialnarrow" -> "sans-serif-condensed"
    "calibrilight", "microsoftyaheilight", "dengxianlight", "segoeuilight", "microsoftjhengheilight", "stxihei" -> "sans-serif-light"
    else -> "sans-serif"
}

/** Layout and drawing share the same per-document faces. Only bundled fonts are cached globally. */
internal class WordTypefaces private constructor(
    private val resolved: Map<Face, Typeface>,
    private val embedded: Set<Face>,
) : WordMetrics {
    private val probe = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        textSize = 256f
        hinting = Paint.HINTING_OFF
    }

    fun typeface(run: DocRun): Typeface {
        val face = Face(wordFontId(run.fontFamily), run.faceStyle())
        return resolved[face] ?: Typeface.create(genericFamily(face.id), face.style)
    }

    internal fun usesDocumentFont(run: DocRun): Boolean = Face(wordFontId(run.fontFamily), run.faceStyle()) in embedded

    override fun advance(code: Int, style: DocRun) = WordFontMetrics.advance(code, style)

    override fun advances(style: DocRun): FloatArray {
        val id = wordFontId(style.fontFamily)
        // A font subset may not contain every letter or punctuation mark. Use desktop
        // advances even for embedded faces so a missing glyph cannot reflow the document.
        if (WordFontMetrics.known(id) && WordFontMetrics.covers(style.text)) return WordFontMetrics.advances(style)
        probe.typeface = typeface(style)
        probe.fontFeatureSettings = style.features()
        probe.textLocale = style.wordLocale()
        val widths = FloatArray(style.text.length)
        probe.getTextWidths(style.text, widths)
        for (i in widths.indices) widths[i] = widths[i] / probe.textSize
        return widths
    }

    companion object {
        val system = WordTypefaces(emptyMap(), emptySet())

        suspend fun prepare(context: Context, file: File, doc: ParsedDocument.Word): WordTypefaces =
            withContext(Dispatchers.IO) {
                val names = mutableMapOf<Face, String>()
                fun register(run: DocRun) {
                    val name = run.fontFamily ?: return
                    if (names.size < 256) names[Face(wordFontId(name), run.faceStyle())] = name
                }
                fun collect(blocks: List<DocBlock>) {
                    for (block in blocks) {
                        val runs = when (block) {
                            is DocBlock.Heading -> block.runs
                            is DocBlock.Paragraph -> block.runs
                            is DocBlock.Table -> {
                                block.rows.forEach { row -> row.cells.forEach { collect(it.blocks) } }
                                continue
                            }
                            else -> continue
                        }
                        runs.forEach(::register)
                    }
                }
                collect(doc.blocks)
                for (section in doc.sections) {
                    for (labels in section.headers.values + section.footers.values) {
                        labels.forEach { it.runs.forEach(::register) }
                    }
                }
                val supplied = if (Build.VERSION.SDK_INT >= 29 && doc.sections.isNotEmpty() && names.isNotEmpty()) {
                    catchingUnlessCancelled { DocumentFonts.read(file, names.keys) }.getOrNull().orEmpty()
                } else emptyMap()
                val result = mutableMapOf<Face, Typeface>()
                for ((key, name) in names) {
                    ensureActive()
                    val native = Typeface.create(name, key.style)
                    val present = native.takeUnless { it == Typeface.defaultFromStyle(key.style) }
                    result[key] = supplied[key] ?: present ?: ReaderFonts.load(context, key)
                        ?: Typeface.create(genericFamily(key.id), key.style)
                }
                WordTypefaces(result, supplied.keys)
            }
    }
}

internal fun DocRun.features(): String = if (kernEnabled()) "'kern' 1" else "'kern' 0"

/** The same Unicode character can have different regional forms in a CJK fallback family. */
internal fun DocRun.wordLocale(): Locale = when (eastAsianLanguage) {
    "zh", "zh-cn", "zh-hans", "zh-sg" -> Locale.SIMPLIFIED_CHINESE
    "zh-hant", "zh-hk", "zh-tw", "zh-mo" -> Locale.TRADITIONAL_CHINESE
    "ja", "ja-jp" -> Locale.JAPANESE
    "ko", "ko-kr" -> Locale.KOREAN
    else -> Locale.getDefault()
}

/** Width-compatible Latin subsets. Decoding a bundled face is done once on the I/O dispatcher. */
private object ReaderFonts {
    private val loaded = mutableMapOf<Face, Typeface>()
    private val lock = Mutex()

    suspend fun load(context: Context, face: Face): Typeface? {
        val name = when (wordMetricId(face.id)) {
            "timesnewroman" -> "tinos"
            "arial" -> "arimo"
            "calibri", "aptos", "aptosdisplay" -> "carlito"
            "cambria" -> "caladea"
            else -> return null
        }
        val asset = Face(name, face.style)
        return lock.withLock {
            loaded[asset]?.let { return@withLock it }
            val weight = if (face.style and Typeface.BOLD != 0) 700 else 400
            val variant = if (face.style and Typeface.ITALIC != 0) "italic" else "normal"
            val suffix = if (name == "arimo") "variable" else weight.toString()
            catchingUnlessCancelled {
                val input = File.createTempFile("reader-", ".woff2", context.cacheDir)
                try {
                    context.assets.open("word-fonts/$name-$suffix-$variant.woff2").use { stream ->
                        input.outputStream().use { out -> stream.copyTo(out) }
                    }
                    WebFontDecoder.use(input, context.cacheDir) { decoded ->
                        FileInputStream(decoded).use { stream ->
                            val builder = Typeface.Builder(stream.fd)
                            if (name == "arimo") builder.setFontVariationSettings("'wght' $weight")
                            builder.setWeight(weight).setItalic(variant == "italic").build()
                        }
                    }
                } finally {
                    input.delete()
                }
            }.getOrNull()?.also { loaded[asset] = it }
        }
    }
}

/** OOXML embedded faces are scoped to this reader and never installed, exported, or written to disk. */
@RequiresApi(29)
private object DocumentFonts {
    private const val MAX_FACE = 16 * 1024 * 1024
    private const val TOTAL = 24 * 1024 * 1024
    private val variants = listOf("embedRegular", "embedBold", "embedItalic", "embedBoldItalic")

    suspend fun read(source: File, requested: Set<Face>): Map<Face, Typeface> = ZipFile(source).use { zip ->
        val table = OfficeXmlUtils.parseXmlEntry(zip, "word/fontTable.xml", 2 * 1024 * 1024)
            ?: return@use emptyMap()
        val rels = OfficeXmlUtils.parseRels(zip, "word/_rels/fontTable.xml.rels")
        val result = mutableMapOf<Face, Typeface>()
        var budget = TOTAL
        val ids = requested.groupBy { it.id }
        for (entry in table.documentElement.childElements("font")) {
            currentCoroutineContext().ensureActive()
            val id = wordFontId(entry.attr("name"))
            val desired = ids[id] ?: continue
            val options = mutableMapOf<Int, FontFamily>()
            for (style in (desired.map { it.style } + 0).distinct()) {
                if (style == 0 && desired.all { it.style in options }) break
                val ref = entry.childElements(variants[style]).firstOrNull() ?: continue
                val (target, kind) = rels[ref.relAttr("id")] ?: continue
                if (!kind.endsWith("/font") || ':' in target) continue
                val part = OfficeXmlUtils.resolveRelativePath("word", target)
                if (!part.startsWith("word/")) continue
                val record = zip.getEntry(part) ?: continue
                if (record.size !in 32L..minOf(budget, MAX_FACE).toLong()) continue
                budget -= record.size.toInt()
                val resolved = catchingUnlessCancelled {
                    DataInputStream(zip.getInputStream(record)).use {
                        documentFamily(it, record.size.toInt(), ref.attr("fontKey"))
                    }
                }.getOrNull() ?: continue
                options[style] = resolved
            }
            for (request in desired) {
                val base = options[request.style] ?: options[0] ?: continue
                val weight = if (request.style and Typeface.BOLD != 0) 700 else 400
                val slant = if (request.style and Typeface.ITALIC != 0) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT
                result[request] = Typeface.CustomFallbackBuilder(base)
                    .setStyle(FontStyle(weight, slant)).setSystemFallback(genericFamily(id)).build()
            }
        }
        result
    }

    // WordprocessingML font embedding (§17.8.1). Use the font metadata supplied by
    // the containing document solely to present the text of that document.
    private suspend fun documentFamily(input: DataInputStream, size: Int, key: String?): FontFamily {
        val bytes = ByteArray(32)
        input.readFully(bytes)
        if (key != null) {
            val id = key.trim('{', '}').replace("-", "").lowercase(Locale.ROOT)
            require(id.length == 32)
            for (i in 0 until 16) {
                val start = (15 - i) * 2
                val value = id.substring(start, start + 2).toInt(16)
                for (pos in intArrayOf(i, i + 16)) bytes[pos] = (bytes[pos].toInt() xor value).toByte()
            }
        }
        // Only hand a recognizable sfnt / OpenType header to the platform.
        when (ByteBuffer.wrap(bytes).int) {
            0x00010000, 0x4f54544f, 0x74727565, 0x74746366 -> Unit
            else -> throw IllegalArgumentException("Unrecognized document font")
        }
        // Stream into one bounded direct buffer. A large CJK font should not also
        // require multiple full-sized byte arrays on the Java heap.
        val buffer = ByteBuffer.allocateDirect(size)
        buffer.put(bytes)
        val chunk = ByteArray(32 * 1024)
        while (buffer.hasRemaining()) {
            currentCoroutineContext().ensureActive()
            val count = minOf(chunk.size, buffer.remaining())
            input.readFully(chunk, 0, count)
            buffer.put(chunk, 0, count)
        }
        require(input.read() == -1)
        buffer.flip()
        val font = Font.Builder(buffer).build()
        return FontFamily.Builder(font).build()
    }
}
