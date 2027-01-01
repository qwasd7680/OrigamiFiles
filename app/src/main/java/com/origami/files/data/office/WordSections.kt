package com.origami.files.data.office

import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.boolChild
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import org.w3c.dom.Element

/** Geometry is always in printer's points. Only the display transform uses screen pixels. */
data class WordColumn(val width: Float, val gap: Float = 0f)

data class WordTab(val position: Float, val alignment: String)

data class WordImageEffects(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f,
)

data class WordAnchor(
    val horizontal: String,
    val vertical: String,
    val x: Float,
    val y: Float,
    val alignX: String?,
    val alignY: String?,
    val wrap: String,
    val behind: Boolean,
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
)

data class WordParagraph(
    val parts: List<DocBlock>,
    val markSize: Float = 12f,
    val alignment: DocAlign = DocAlign.LEFT,
    val left: Float = 0f,
    val right: Float = 0f,
    val first: Float = 0f,
    val before: Float = 0f,
    val after: Float = 0f,
    val line: Float = 1f,
    val lineRule: String = "auto",
    val snap: Boolean = true,
    val widowControl: Boolean = true,
    val keepLines: Boolean = false,
    val keepNext: Boolean = false,
    val pageBefore: Boolean = false,
    val sectionEnd: Boolean = false,
    val autoSpaceLetters: Boolean = true,
    val autoSpaceNumbers: Boolean = true,
    val wrapWords: Boolean = true,
    val kinsoku: Boolean = true,
    val overflowPunctuation: Boolean = true,
    val tabs: List<WordTab> = emptyList(),
    val defaultTab: Float = 36f,
)

data class WordBandLine(val runs: List<DocRun>, val alignment: String, val size: Float, val row: Int)
data class WordSection(
    val paper: DocPageLayout,
    val paragraphs: List<WordParagraph>,
    val columns: List<WordColumn>,
    val separator: Boolean = false,
    val start: String = "nextPage",
    val grid: Float = 0f,
    val headerDistance: Float = 36f,
    val footerDistance: Float = 36f,
    val pageNumber: Int? = null,
    val pageFormat: String = "decimal",
    val titlePage: Boolean = false,
    val headers: Map<String, List<WordBandLine>> = emptyMap(),
    val footers: Map<String, List<WordBandLine>> = emptyMap(),
    val compressPunctuation: Boolean = false,
    val modernSpacing: Boolean = false,
    val balanceCharacterWidths: Boolean = false,
    val characterSpacingPt: Float = 0f,
    val cellPitchPt: Float = 0f,
    val kernPunctuation: Boolean = true,
) {
    val width get() = paper.widthPt - paper.marginLeftPt - paper.marginRightPt
    val height get() = paper.heightPt - paper.marginTopPt - paper.marginBottomPt
}

private fun Element.points(name: String) = attr(name)?.toFloatOrNull()?.takeIf { it.isFinite() }?.div(20f)
private fun Element.value(name: String) = firstChildElement(name)?.attr("val")
private fun String?.emu() = this?.toFloatOrNull()?.takeIf { it.isFinite() }
    ?.div(12_700f)?.coerceIn(-3000f, 3000f) ?: 0f

internal fun Element.wordImageEffects(): WordImageEffects {
    val ext = descendantElements("effectExtent").firstOrNull() ?: return WordImageEffects()
    return WordImageEffects(
        ext.attr("l").emu().coerceAtLeast(0f), ext.attr("t").emu().coerceAtLeast(0f),
        ext.attr("r").emu().coerceAtLeast(0f), ext.attr("b").emu().coerceAtLeast(0f),
    )
}

internal fun Element.wordAnchor(): WordAnchor? {
    val a = descendantElements("anchor").firstOrNull() ?: return null
    val h = a.firstChildElement("positionH")
    val v = a.firstChildElement("positionV")
    return WordAnchor(
        h?.attr("relativeFrom") ?: "column", v?.attr("relativeFrom") ?: "paragraph",
        h?.firstChildElement("posOffset")?.textContent.emu(),
        v?.firstChildElement("posOffset")?.textContent.emu(),
        h?.firstChildElement("align")?.textContent, v?.firstChildElement("align")?.textContent,
        a.childElements().firstOrNull { it.localNameCompat().startsWith("wrap") }?.localNameCompat() ?: "wrapNone",
        a.attr("behindDoc") in setOf("1", "true"),
        a.attr("distL").emu(), a.attr("distR").emu(), a.attr("distT").emu(), a.attr("distB").emu(),
    )
}

internal class WordSections(
    private val settings: Element?,
    private val styles: WordStyles,
    private val bandXml: (String) -> Element?,
) {
    private val normalSize = styles.paragraph(null).fontSizeSp ?: 11f
    private val sections = mutableListOf<WordSection>()
    private var paragraphs = mutableListOf<WordParagraph>()
    private val bands = mutableMapOf<String, List<WordBandLine>>()
    private val compress = settings?.value("characterSpacingControl")?.startsWith("compress") == true
    private val compat = settings?.firstChildElement("compat")
    private val modern = compat?.childElements("compatSetting")
        ?.firstOrNull { it.attr("name") == "compatibilityMode" }?.attr("val")?.toIntOrNull()?.let { it >= 15 } == true
    private val evenOdd = settings?.boolChild("evenAndOddHeaders") == true

    fun add(
        element: Element,
        parts: List<DocBlock>,
        style: WordParagraphStyle,
        renderedStart: Boolean = false,
    ) {
        val p = element.firstChildElement("pPr")
        val section = p?.firstChildElement("sectPr")
        val cascade = WordProperties(listOfNotNull(p) + style.paragraph.layers)
        val mark = (p?.firstChildElement("rPr")?.value("sz")?.toFloatOrNull()?.div(2f) ?: style.fontSizeSp ?: 12f)
            .coerceIn(1f, 400f)
        fun setting(key: String, default: Boolean) = cascade.flag(key) ?: default
        val indents = cascade.layers.mapNotNull { it.firstChildElement("ind") }
        fun indent(vararg names: String): Float? = indents.firstNotNullOfOrNull { ind ->
            names.firstNotNullOfOrNull { key ->
                val points = ind.points(key) ?: ind.attr(key + "Chars")?.toFloatOrNull()?.times(mark / 100f)
                if (key == "hanging") points?.unaryMinus() else points
            }
        }
        val rule = cascade.value("spacing", "lineRule") ?: "auto"
        val pitch = cascade.number("spacing", "line")?.div(20f)
        val leading = if (rule == "auto") pitch?.div(12f) ?: 1f else pitch ?: 0f
        fun spacing(name: String): Float {
            val auto = cascade.value("spacing", name + "Autospacing")
            if (auto == "1" || auto == "true") return mark
            return ((cascade.number("spacing", name) ?: 0f) / 20f).coerceIn(0f, 300f)
        }
        val tabs = mutableMapOf<Float, WordTab>()
        for (layer in cascade.layers.asReversed()) {
            for (tab in layer.firstChildElement("tabs")?.childElements("tab").orEmpty()) {
                val position = tab.points("pos") ?: continue
                val kind = tab.attr("val") ?: "left"
                when (kind) {
                    "clear" -> tabs.remove(position)
                    "bar" -> Unit
                    else -> tabs[position] = WordTab(position, kind)
                }
            }
        }
        val format = parts.firstOrNull { it is DocBlock.Paragraph || it is DocBlock.Heading }
        val alignment = when (format) {
            is DocBlock.Paragraph -> format.alignment
            is DocBlock.Heading -> format.alignment
            else -> (parts.firstOrNull() as? DocBlock.Image)?.alignment ?: style.alignment ?: DocAlign.LEFT
        }
        // In current Word layouts ragged lines keep their natural spacing. Older
        // compatibility modes allow compression even on left-aligned paragraphs.
        val adjust = !modern || alignment == DocAlign.JUSTIFY
        paragraphs.add(WordParagraph(
            parts, mark, alignment,
            left = (indent("start", "left") ?: 0f).coerceIn(-200f, 1000f),
            right = (indent("end", "right") ?: 0f).coerceIn(-200f, 1000f),
            first = (indent("firstLine", "hanging") ?: 0f).coerceIn(-200f, 1000f),
            before = spacing("before"),
            after = spacing("after"),
            line = leading.coerceIn(0f, 500f), lineRule = rule, snap = setting("snapToGrid", true),
            widowControl = setting("widowControl", true), keepLines = setting("keepLines", false),
            keepNext = setting("keepNext", format is DocBlock.Heading),
            pageBefore = renderedStart || setting("pageBreakBefore", false),
            sectionEnd = section != null,
            autoSpaceLetters = setting("autoSpaceDE", true),
            autoSpaceNumbers = setting("autoSpaceDN", true),
            wrapWords = setting("wordWrap", true),
            kinsoku = setting("kinsoku", true),
            overflowPunctuation = setting("overflowPunct", adjust),
            tabs = tabs.values.sortedBy { it.position },
            defaultTab = settings?.value("defaultTabStop")?.toFloatOrNull()?.div(20f)?.coerceIn(1f, 720f) ?: 36f,
        ))
        if (section != null) end(section)
    }

    fun finish(last: Element?): List<WordSection> {
        if (paragraphs.isNotEmpty() || sections.isEmpty() || last != null) end(last)
        return sections
    }

    private fun end(sect: Element?) {
        val paper = DocxParser.parsePageLayout(sect)
        val margin = sect?.firstChildElement("pgMar")
        val columns = sect?.firstChildElement("cols")
        val explicit = columns?.childElements("col").orEmpty()
        val count = (columns?.attr("num")?.toIntOrNull() ?: explicit.size).coerceIn(1, 16)
        val width = (paper.widthPt - paper.marginLeftPt - paper.marginRightPt).coerceAtLeast(36f)
        val gap = (columns?.points("space") ?: 36f).coerceIn(0f, width / (2 * count))
        val regular = (width - gap * (count - 1)) / count
        val named = explicit.take(count).mapIndexed { i, col ->
            WordColumn(col.points("w") ?: regular, if (i == count - 1) 0f else col.points("space") ?: gap)
        }
        val geometry = if (named.size == count && named.all { it.width > 0 && it.gap >= 0 } &&
            kotlin.math.abs(named.sumOf { (it.width + it.gap).toDouble() } - width) < 2.0
        ) named else List(count) { WordColumn(regular, if (it == count - 1) 0f else gap) }
        val grid = sect?.firstChildElement("docGrid")
        // charSpace is a signed delta in 1/4096 pt, unlike linePitch which is in twips.
        val spacing = grid?.attr("charSpace")?.toIntOrNull()?.div(4096f)?.coerceIn(-400f, 400f) ?: 0f
        val numbers = sect?.firstChildElement("pgNumType")
        val previous = sections.lastOrNull()
        fun running(tag: String, inherited: Map<String, List<WordBandLine>>?): Map<String, List<WordBandLine>> {
            val refs = sect?.childElements(tag).orEmpty()
            if (refs.isEmpty()) return inherited.orEmpty()
            val values = inherited.orEmpty().toMutableMap()
            for (ref in refs) {
                val id = ref.relAttr("id") ?: continue
                val kind = ref.attr("type") ?: "default"
                if (kind == "even" && !evenOdd) continue
                values[kind] = bands.getOrPut(id) { parseBand(bandXml(id)) }
            }
            return values
        }
        sections.add(WordSection(
            paper, paragraphs, geometry, separator = columns?.attr("sep") in setOf("true", "1", "on"),
            start = sect?.value("type") ?: "nextPage",
            grid = if (grid?.attr("type") in setOf("lines", "linesAndChars", "snapToChars"))
                grid?.points("linePitch")?.coerceIn(0f, 200f) ?: 0f else 0f,
            headerDistance = margin?.points("header") ?: 36f, footerDistance = margin?.points("footer") ?: 36f,
            pageNumber = numbers?.attr("start")?.toIntOrNull(), pageFormat = numbers?.attr("fmt") ?: "decimal",
            titlePage = sect?.boolChild("titlePg") == true,
            headers = running("headerReference", previous?.headers),
            footers = running("footerReference", previous?.footers), compressPunctuation = compress,
            modernSpacing = modern,
            balanceCharacterWidths = compat?.boolChild("balanceSingleByteDoubleByteWidth") == true,
            characterSpacingPt = if (grid?.attr("type") == "linesAndChars") spacing else 0f,
            cellPitchPt = if (grid?.attr("type") == "snapToChars") (normalSize + spacing).coerceIn(1f, 400f) else 0f,
            kernPunctuation = settings?.boolChild("noPunctuationKerning") != true,
        ))
        paragraphs = mutableListOf()
    }

    private fun parseBand(root: Element?): List<WordBandLine> = buildList {
        for ((row, p) in root?.childElements("p").orEmpty().withIndex()) {
            val props = p.firstChildElement("pPr")
            val paragraph = styles.paragraph(props)
            val markProps = props?.firstChildElement("rPr")
            val fields = mutableListOf(mutableListOf<DocRun>())
            var skipResult = false
            fun placeholder(instruction: String): String? = when (instruction.trim().substringBefore(' ').uppercase()) {
                "PAGE" -> PAGE
                "NUMPAGES" -> PAGES
                else -> null
            }
            fun append(value: String, style: WordRunStyle) {
                for ((i, part) in value.split('\t').withIndex()) {
                    if (i > 0) fields.add(mutableListOf())
                    style.append(part, fields.last())
                }
            }
            for (el in p.childElements()) {
                when (el.localNameCompat()) {
                    "fldSimple" -> {
                        val value = placeholder(el.attr("instr").orEmpty()) ?: continue
                        val font = el.firstChildElement("r")?.firstChildElement("rPr") ?: markProps
                        append(value, styles.runStyle(paragraph, font))
                    }
                    "r" -> {
                        val style = styles.runStyle(paragraph, el.firstChildElement("rPr"))
                        for (part in el.childElements()) when (part.localNameCompat()) {
                            "instrText" -> {
                                val value = placeholder(part.textContent.orEmpty())
                                if (value != null) append(value, style)
                                skipResult = value != null
                            }
                            "fldChar" -> if (part.attr("fldCharType") == "end") skipResult = false
                            "t" -> if (!skipResult) append(part.textContent.orEmpty(), style)
                            "tab" -> fields.add(mutableListOf())
                        }
                    }
                }
            }
            val align = props?.value("jc") ?: paragraph.paragraph.value("jc") ?: "left"
            val size = (fields.flatten().mapNotNull { it.fontSizeSp }.maxOrNull()
                ?: markProps?.value("sz")?.toFloatOrNull()?.takeIf(Float::isFinite)?.div(2f)
                ?: paragraph.fontSizeSp ?: 9f).coerceIn(5f, 60f)
            for ((i, runs) in fields.withIndex()) {
                if (runs.all { it.text.isBlank() }) continue
                val position = if (fields.size == 1) align else listOf("left", "center", "right")[i.coerceAtMost(2)]
                add(WordBandLine(runs, position, size, row))
            }
            // A floating PAGE field is often duplicated in a VML compatibility branch.
            for (anchor in p.descendantElements("anchor")) {
                val code = anchor.descendantElements("instrText").firstOrNull()?.textContent?.trim().orEmpty()
                if (code.substringBefore(' ').equals("PAGE", true)) {
                    val side = anchor.firstChildElement("positionH")?.firstChildElement("align")?.textContent
                    val font = anchor.descendantElements("rPr").firstOrNull() ?: markProps
                    val runs = mutableListOf<DocRun>()
                    styles.runStyle(paragraph, font).append(PAGE, runs)
                    add(WordBandLine(runs, side ?: "right", size, row))
                }
            }
        }
    }

    companion object {
        const val PAGE = "\u0001"
        const val PAGES = "\u0002"
    }
}
