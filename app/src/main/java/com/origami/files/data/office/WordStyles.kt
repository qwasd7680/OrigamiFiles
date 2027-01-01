package com.origami.files.data.office

import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import org.w3c.dom.Element
import java.util.zip.ZipFile

/** Cascading properties, highest precedence first. Attributes of rFonts, ind and spacing inherit independently. */
internal class WordProperties(val layers: List<Element>) {
    fun value(tag: String, attribute: String = "val"): String? =
        layers.firstNotNullOfOrNull { it.firstChildElement(tag)?.attr(attribute) }

    fun number(tag: String, attribute: String = "val"): Float? =
        value(tag, attribute)?.toFloatOrNull()?.takeIf(Float::isFinite)

    fun flag(tag: String): Boolean? = layers.firstNotNullOfOrNull {
        it.firstChildElement(tag)?.let { value -> value.attr("val")?.lowercase() !in listOf("0", "false", "off") }
    }
}

internal class WordParagraphStyle(
    val paragraph: WordProperties,
    val text: WordProperties,
    val headingLevel: Int?,
) {
    val fontSizeSp = text.number("sz")?.div(2f)
    val alignment = parseWordAlignment(paragraph.value("jc"))
    val spaceBeforePt = paragraph.number("spacing", "before")?.div(20f)
    val spaceAfterPt = paragraph.number("spacing", "after")?.div(20f)
    val lineHeightRatio = paragraph.number("spacing", "line")?.div(240f)
}

internal fun parseWordAlignment(raw: String?): DocAlign? = when (raw?.lowercase()) {
    "center" -> DocAlign.CENTER
    "right", "end" -> DocAlign.RIGHT
    "both", "distribute" -> DocAlign.JUSTIFY
    "left", "start" -> DocAlign.LEFT
    else -> null
}

/** The script of each character selects the relevant Word font slot (MS-OI29500 §2.1.88). */
internal class WordStyles(zip: ZipFile, settings: Element?, rels: Map<String, Pair<String, String>>) {
    private val root = OfficeXmlUtils.parseXmlEntry(zip, "word/styles.xml")?.documentElement
    private val defaults = root?.firstChildElement("docDefaults")
    private val defaultText = defaults?.firstChildElement("rPrDefault")?.firstChildElement("rPr")
    private val defaultParagraph = defaults?.firstChildElement("pPrDefault")?.firstChildElement("pPr")
    private val definitions = root?.childElements("style").orEmpty().associateBy { it.attr("styleId") }
    private val normal = definitions.values.firstOrNull {
        it.attr("type") == "paragraph" && it.attr("default") in setOf("true", "1", "on")
    }?.attr("styleId") ?: "Normal"
    private val paragraphs = mutableMapOf<String, WordParagraphStyle>()
    private val chains = mutableMapOf<String, List<Element>>()
    private val themeLang = settings?.firstChildElement("themeFontLang")
    private val scheme = run {
        val target = rels.values.firstOrNull { it.second.endsWith("/theme") }?.first
        val path = target?.let { OfficeXmlUtils.resolveRelativePath("word", it) } ?: "word/theme/theme1.xml"
        val theme = OfficeXmlUtils.parseXmlEntry(zip, path)
        theme?.documentElement?.descendantElements("fontScheme")?.firstOrNull()
    }

    private fun chain(id: String): List<Element> = chains.getOrPut(id) {
        val result = mutableListOf<Element>()
        var style = definitions[id]
        while (style != null && result.size < 32 && style !in result) {
            result.add(style)
            val next = style.firstChildElement("basedOn")?.attr("val") ?: break
            style = definitions[next]
        }
        result
    }

    fun paragraph(pPr: Element?): WordParagraphStyle {
        val requested = pPr?.firstChildElement("pStyle")?.attr("val")
        val id = requested?.takeIf { it in definitions } ?: normal
        return paragraphs.getOrPut(id) {
            val hierarchy = chain(id)
            val p = WordProperties(hierarchy.mapNotNull { it.firstChildElement("pPr") } + listOfNotNull(defaultParagraph))
            val r = WordProperties(hierarchy.mapNotNull { it.firstChildElement("rPr") } + listOfNotNull(defaultText))
            val heading = hierarchy.firstNotNullOfOrNull { style ->
                val name = style.firstChildElement("name")?.attr("val")?.lowercase().orEmpty()
                val key = style.attr("styleId")?.lowercase().orEmpty()
                val level = style.firstChildElement("pPr")?.firstChildElement("outlineLvl")?.attr("val")?.toIntOrNull()
                when {
                    name == "title" || key == "title" -> 1
                    name == "subtitle" || key == "subtitle" -> 2
                    level != null && level in 0..5 -> level + 1
                    name.startsWith("heading ") || name.startsWith("标题 ") -> name.substringAfter(' ').toIntOrNull()
                    key.startsWith("heading") -> key.removePrefix("heading").toIntOrNull()
                    else -> null
                }
            }
            WordParagraphStyle(p, r, heading?.coerceIn(1, 6))
        }
    }

    private fun themeFont(key: String, language: String): String? {
        val family = scheme?.firstChildElement(if (key.startsWith("major")) "majorFont" else "minorFont")
        if (key.endsWith("EastAsia") || key.endsWith("Bidi")) {
            val east = key.endsWith("EastAsia")
            val lang = (themeLang?.attr(if (east) "eastAsia" else "bidi") ?: language).lowercase()
            val script = when {
                lang.startsWith("ja") -> "Jpan"
                lang.startsWith("ko") -> "Hang"
                lang.startsWith("zh-tw") || lang.startsWith("zh-hk") || "hant" in lang || lang.startsWith("zh-mo") -> "Hant"
                lang.startsWith("ar") -> "Arab"
                lang.startsWith("he") -> "Hebr"
                lang.startsWith("th") -> "Thai"
                lang.startsWith("hi") -> "Deva"
                else -> if (east) "Hans" else "Arab"
            }
            return family?.firstChildElement(if (east) "ea" else "cs")?.attr("typeface")
                ?: family?.childElements("font")?.firstOrNull { it.attr("script") == script }?.attr("typeface")
        }
        return family?.firstChildElement("latin")?.attr("typeface")
    }

    fun runStyle(p: WordParagraphStyle, rPr: Element?): WordRunStyle {
        val id = rPr?.firstChildElement("rStyle")?.attr("val")
        val character = id?.let { chain(it) }.orEmpty()
        val props = WordProperties(listOfNotNull(rPr) + character.mapNotNull { it.firstChildElement("rPr") } + p.text.layers)
        val fonts = props.layers.mapNotNull { it.firstChildElement("rFonts") }
        val lang = props.value("lang", "eastAsia") ?: themeLang?.attr("eastAsia").orEmpty()
        fun family(name: String): String? {
            val theme = if (name == "cs") "cstheme" else name + "Theme"
            return fonts.firstNotNullOfOrNull { el ->
                el.attr(theme)?.let { themeFont(it, lang) } ?: el.attr(name)
            }?.trim()?.take(128)?.takeIf { it.isNotEmpty() }
        }
        val ascii = family("ascii")
        val other = family("hAnsi") ?: ascii
        val east = family("eastAsia")?.takeUnless { it.equals("Times New Roman", true) && ascii == other }
        val hint = fonts.firstNotNullOfOrNull { it.attr("hint") }
        val cs = family("cs")
        val vert = props.value("vertAlign")?.lowercase()
        val base = DocRun(
            text = "",
            bold = props.flag("b") == true, italic = props.flag("i") == true,
            underline = props.value("u")?.let { it != "none" } ?: props.flag("u") ?: false,
            strikethrough = props.flag("strike") == true,
            colorArgb = OfficeXmlUtils.parseHexColorArgb(props.value("color")),
            highlightArgb = OfficeXmlUtils.parseHexColorArgb(props.value("highlight"))
                ?: OfficeXmlUtils.parseHexColorArgb(props.value("shd", "fill")),
            fontSizeSp = props.number("sz")?.div(2f)?.coerceIn(1f, 400f),
            isSuperscript = vert == "superscript", isSubscript = vert == "subscript",
            latinPunctuation = hint != "eastAsia",
            spacingPt = (props.number("spacing") ?: 0f).coerceIn(-400f, 400f) / 20f,
            widthScale = (props.number("w") ?: 100f).coerceIn(1f, 600f) / 100f,
            kernFromPt = props.number("kern")?.div(2f),
            baselineShiftPt = (props.number("position") ?: 0f).coerceIn(-800f, 800f) / 2f,
            eastAsianLanguage = lang.lowercase().ifEmpty { null },
            snapToGrid = props.flag("snapToGrid") ?: true,
        )
        return WordRunStyle(
            base, ascii ?: other, other, east, cs, hint == "eastAsia",
            props.flag("cs") == true || props.flag("rtl") == true, lang,
            props.number("szCs")?.div(2f), props.flag("bCs"), props.flag("iCs"),
        )
    }
}

internal fun isChinesePhonetic(code: Int): Boolean = when (code) {
    0xe0, 0xe1, in 0xe8..0xea, 0xec, 0xed, 0xf2, 0xf3, 0xf9, 0xfa, 0xfc,
    in 0x100..0x2af -> true
    else -> false
}

internal class WordRunStyle(
    private val base: DocRun,
    private val ascii: String?,
    private val high: String?,
    private val east: String?,
    private val complex: String?,
    private val hintEast: Boolean,
    private val forceComplex: Boolean,
    private val language: String,
    private val csSize: Float?,
    private val csBold: Boolean?,
    private val csItalic: Boolean?,
) {
    private val chinese = language.startsWith("zh", true)
    private fun eastChar(code: Int): Boolean = when (code) {
        in 0x2e80..0xa4cf, in 0xac00..0xd7af, in 0xf900..0xfaff, in 0xfe30..0xfe6f,
        in 0xff01..0xffef, in 0x1100..0x11ff, in 0x20000..0x323af -> true
        in 0x2000..0x27bf, in 0x2e00..0x2e7f, in 0x2b0..0x4ff -> hintEast
        0xa1, 0xa4, 0xa7, 0xa8, 0xaa, 0xad, 0xaf, in 0xb0..0xb4, in 0xb6..0xba,
        in 0xbc..0xbf, 0xd7, 0xf7 -> hintEast
        else -> hintEast && chinese && isChinesePhonetic(code)
    }

    private fun family(code: Int): String? = when {
        forceComplex -> complex ?: high
        code < 128 -> ascii
        eastChar(code) -> east ?: high
        else -> high
    }

    fun append(text: String, result: MutableList<DocRun>) {
        val style = if (!forceComplex) base else base.copy(
            bold = csBold ?: base.bold, italic = csItalic ?: base.italic,
            fontSizeSp = csSize ?: base.fontSizeSp,
        )
        var i = 0
        var start = 0
        var current: String? = null
        while (i < text.length) {
            val code = text.codePointAt(i)
            val face = family(code)
            if (i > start && current != face) {
                result.add(style.copy(text = text.substring(start, i), fontFamily = current))
                start = i
            }
            current = face
            i = wordClusterEnd(text, i)
        }
        if (start < text.length) result.add(style.copy(text = text.substring(start), fontFamily = current))
    }
}
