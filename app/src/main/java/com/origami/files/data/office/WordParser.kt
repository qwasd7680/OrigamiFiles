package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.data.office.OfficeXmlUtils.MAX_RECURSION_DEPTH
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.boolChild
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import com.origami.files.i18n.AppStrings
import org.w3c.dom.Element
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

internal object DocxParser {
    private const val EMU_PER_PT = 12_700f; private const val TWIP_PER_PT = 20f

    private data class StyleMeta(
        val basedOn: String? = null, val headingLevel: Int? = null, val bold: Boolean? = null, val italic: Boolean? = null,
        val colorArgb: Int? = null, val fontSizeSp: Float? = null, val fontFamily: String? = null,
        val spaceBeforePt: Float? = null, val spaceAfterPt: Float? = null, val lineHeightRatio: Float? = null, val alignment: DocAlign? = null,
    )
    private data class ResolvedStyle(
        val headingLevel: Int? = null, val bold: Boolean = false, val italic: Boolean = false,
        val colorArgb: Int? = null, val fontSizeSp: Float? = null, val fontFamily: String? = null,
        val spaceBeforePt: Float? = null, val spaceAfterPt: Float? = null, val lineHeightRatio: Float? = null, val alignment: DocAlign? = null,
    )

    fun parse(file: File): ParsedDocument.Word = ZipFile(file).use { zip ->
        val docXml = OfficeXmlUtils.parseXmlEntry(zip, "word/document.xml") ?: throw IllegalStateException(AppStrings.get(R.string.err_docx_invalid))
        val rels = OfficeXmlUtils.parseRels(zip, "word/_rels/document.xml.rels")
        val styles = resolveStyleInheritance(parseStyles(zip)); val numbering = parseNumbering(zip)
        val mediaBytes = mutableMapOf<String, ByteArray>(); val budget = IntArray(1); val listCounters = mutableMapOf<String, Int>()
        fun loadImg(rid: String, activeRels: Map<String, Pair<String, String>>, dir: String = "word") =
            activeRels[rid]?.first?.let { OfficeXmlUtils.loadZipImage(zip, dir, it, mediaBytes, budget) }
        val body = docXml.documentElement.firstChildElement("body") ?: docXml.documentElement
        val sectPr = body.firstChildElement("sectPr") ?: body.descendantElements("sectPr").lastOrNull()
        val header = parseHeaderOrFooter(zip, sectPr, rels, "headerReference", styles, numbering, ::loadImg)
        val footer = parseHeaderOrFooter(zip, sectPr, rels, "footerReference", styles, numbering, ::loadImg)
        val blocks = parseBlocks(body, styles, numbering, listCounters, 0) { loadImg(it, rels) }
        val pages = blocks.count { it is DocBlock.PageBreak } + 1
        val sub = buildString {
            append(AppStrings.get(R.string.office_sub_docx, blocks.size))
            if (pages > 1) append(AppStrings.get(R.string.office_sub_pages_suffix, pages))
            if (mediaBytes.isNotEmpty()) append(AppStrings.get(R.string.office_sub_images_suffix, mediaBytes.size))
        }
        ParsedDocument.Word(blocks, mediaBytes, sub, pageLayout = parsePageLayout(sectPr), headerBlocks = header, footerBlocks = footer)
    }

    private fun parsePageLayout(sectPr: Element?): DocPageLayout {
        if (sectPr == null) return DocPageLayout()
        val sz = sectPr.firstChildElement("pgSz"); val mar = sectPr.firstChildElement("pgMar")
        return DocPageLayout(
            sz?.attr("w")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(300f, 1400f) ?: 595.3f,
            sz?.attr("h")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(300f, 1400f) ?: 841.9f,
            mar?.attr("top")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f,
            mar?.attr("right")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f,
            mar?.attr("bottom")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f,
            mar?.attr("left")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f,
        )
    }

    private fun parseHeaderOrFooter(
        zip: ZipFile, sectPr: Element?, docRels: Map<String, Pair<String, String>>, refTag: String,
        styles: Map<String, ResolvedStyle>, numbering: Map<String, Boolean>,
        loadImg: (String, Map<String, Pair<String, String>>, String) -> String?,
    ): List<DocBlock> {
        val refs = sectPr?.childElements(refTag).orEmpty()
        val rid = (refs.firstOrNull { it.attr("type") == "default" } ?: refs.firstOrNull())?.relAttr("id") ?: return emptyList()
        val path = OfficeXmlUtils.resolveRelativePath("word", docRels[rid]?.first ?: return emptyList())
        val doc = OfficeXmlUtils.parseXmlEntry(zip, path) ?: return emptyList()
        val dir = path.substringBeforeLast('/', "word"); val partRels = OfficeXmlUtils.parseRels(zip, "$dir/_rels/${path.substringAfterLast('/')}.rels")
        return parseBlocks(doc.documentElement, styles, numbering, mutableMapOf(), 0) { loadImg(it, partRels, dir) }
    }

    private fun parseStyles(zip: ZipFile): Map<String, StyleMeta> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "word/styles.xml") ?: return emptyMap()
        return buildMap {
            for (el in doc.documentElement.childElements("style")) {
                val id = el.attr("styleId") ?: continue; val name = el.firstChildElement("name")?.attr("val")?.lowercase().orEmpty()
                val pPr = el.firstChildElement("pPr"); val rPr = el.firstChildElement("rPr")
                val ol = pPr?.firstChildElement("outlineLvl")?.attr("val")?.toIntOrNull()
                val hLvl = when {
                    name == "title" || id.equals("Title", true) -> 1; name == "subtitle" || id.equals("Subtitle", true) -> 2
                    ol != null && ol in 0..5 -> ol + 1
                    name.startsWith("heading ") -> name.removePrefix("heading ").trim().toIntOrNull()?.coerceIn(1, 6)
                    id.startsWith("Heading", true) -> id.removePrefix("Heading").removePrefix("heading").toIntOrNull()?.coerceIn(1, 6)
                    name.startsWith("标题 ") -> name.removePrefix("标题 ").trim().toIntOrNull()?.coerceIn(1, 6); else -> null
                }
                val sp = pPr?.firstChildElement("spacing")
                put(id, StyleMeta(
                    el.firstChildElement("basedOn")?.attr("val"), hLvl, rPr?.boolChild("b"), rPr?.boolChild("i"),
                    OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("color")?.attr("val")), rPr?.firstChildElement("sz")?.attr("val")?.toFloatOrNull()?.div(2f),
                    rPr?.firstChildElement("rFonts")?.let { it.attr("eastAsia") ?: it.attr("ascii") ?: it.attr("hAnsi") },
                    sp?.attr("before")?.toFloatOrNull()?.div(TWIP_PER_PT), sp?.attr("after")?.toFloatOrNull()?.div(TWIP_PER_PT),
                    parseLineHeightRatio(sp), parseAlign(pPr?.firstChildElement("jc")?.attr("val")),
                ))
            }
        }
    }

    private fun resolveStyleInheritance(raw: Map<String, StyleMeta>): Map<String, ResolvedStyle> {
        val resolved = mutableMapOf<String, ResolvedStyle>()
        fun resolve(id: String, depth: Int): ResolvedStyle = resolved[id] ?: run {
            val m = raw[id] ?: return ResolvedStyle()
            val p = if (depth < 8 && m.basedOn != null && m.basedOn != id) resolve(m.basedOn, depth + 1) else ResolvedStyle()
            ResolvedStyle(
                m.headingLevel ?: p.headingLevel, m.bold ?: p.bold, m.italic ?: p.italic, m.colorArgb ?: p.colorArgb,
                m.fontSizeSp ?: p.fontSizeSp, m.fontFamily ?: p.fontFamily, m.spaceBeforePt ?: p.spaceBeforePt,
                m.spaceAfterPt ?: p.spaceAfterPt, m.lineHeightRatio ?: p.lineHeightRatio, m.alignment ?: p.alignment,
            ).also { resolved[id] = it }
        }
        raw.keys.forEach { resolve(it, 0) }; return resolved
    }

    private fun parseAlign(raw: String?): DocAlign? = when (raw?.lowercase()) {
        "center" -> DocAlign.CENTER; "right", "end" -> DocAlign.RIGHT; "both", "distribute" -> DocAlign.JUSTIFY; "left", "start" -> DocAlign.LEFT; else -> null
    }

    private fun parseLineHeightRatio(sp: Element?): Float? {
        val line = sp?.attr("line")?.toFloatOrNull() ?: return null
        return when (sp.attr("lineRule")?.lowercase() ?: "auto") {
            "auto" -> (line / 240f).coerceIn(1.0f, 2.8f); "exact", "atleast" -> ((line / TWIP_PER_PT) / 12f).coerceIn(1.0f, 3.0f); else -> null
        }
    }

    private fun parseNumbering(zip: ZipFile): Map<String, Boolean> {
        val root = OfficeXmlUtils.parseXmlEntry(zip, "word/numbering.xml")?.documentElement ?: return emptyMap()
        val abs = buildMap {
            for (el in root.childElements("abstractNum")) {
                val id = el.attr("abstractNumId") ?: continue
                val fmt = el.firstChildElement("lvl")?.firstChildElement("numFmt")?.attr("val")?.lowercase().orEmpty()
                put(id, fmt.isNotEmpty() && fmt != "bullet" && fmt != "none")
            }
        }
        return buildMap {
            for (el in root.childElements("num")) {
                val id = el.attr("numId") ?: continue; val absId = el.firstChildElement("abstractNumId")?.attr("val") ?: continue
                put(id, abs[absId] ?: false)
            }
        }
    }

    private fun parseBlocks(
        container: Element, styles: Map<String, ResolvedStyle>, numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>, depth: Int, loadImage: (String) -> String?,
    ): List<DocBlock> {
        if (depth > MAX_RECURSION_DEPTH) return emptyList()
        return buildList {
            for (c in container.childElements()) when (c.localNameCompat()) {
                "p" -> parseParagraph(c, styles, numbering, listCounters, loadImage, this)
                "tbl" -> parseTable(c, styles, numbering, listCounters, depth + 1, loadImage)?.let(::add)
                "sdt" -> c.firstChildElement("sdtContent")?.let { addAll(parseBlocks(it, styles, numbering, listCounters, depth + 1, loadImage)) }
            }
        }
    }

    private fun parseParagraph(
        p: Element, styles: Map<String, ResolvedStyle>, numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>, loadImage: (String) -> String?, out: MutableList<DocBlock>,
    ) {
        val pPr = p.firstChildElement("pPr"); val st = pPr?.firstChildElement("pStyle")?.attr("val")?.let(styles::get) ?: styles["Normal"]
        val align = parseAlign(pPr?.firstChildElement("jc")?.attr("val")) ?: st?.alignment ?: DocAlign.LEFT
        val sp = pPr?.firstChildElement("spacing")
        val sbPt = sp?.attr("before")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 60f) ?: st?.spaceBeforePt
        val saPt = sp?.attr("after")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 60f) ?: st?.spaceAfterPt
        val lhRatio = parseLineHeightRatio(sp) ?: st?.lineHeightRatio
        val ind = pPr?.firstChildElement("ind")
        val leftInd = ind?.attr("left")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 120f)
        val firstInd = ind?.attr("firstLine")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 96f)
            ?: ind?.attr("firstLineChars")?.toFloatOrNull()?.let { (it / 100f) * (st?.fontSizeSp ?: 11f) }?.coerceIn(0f, 96f)
        val pBg = OfficeXmlUtils.parseHexColorArgb(pPr?.firstChildElement("shd")?.attr("fill"))
        val pBdr = pPr?.firstChildElement("pBdr")
        val lBdr = OfficeXmlUtils.parseHexColorArgb(pBdr?.firstChildElement("left")?.attr("color"))
        val bBdr = OfficeXmlUtils.parseHexColorArgb(pBdr?.firstChildElement("bottom")?.attr("color"))
        val numPr = pPr?.firstChildElement("numPr"); val ilvl = numPr?.firstChildElement("ilvl")?.attr("val")?.toIntOrNull() ?: 0
        val numId = numPr?.firstChildElement("numId")?.attr("val")
        val marker = if (numId != null && numId != "0") {
            if (numbering[numId] == true) { val k = "$numId:$ilvl"; val n = (listCounters[k] ?: 0) + 1; listCounters[k] = n; "$n." }
            else when (ilvl % 3) { 0 -> "•"; 1 -> "◦"; else -> "▪" }
        } else null
        val runs = mutableListOf<DocRun>(); var hasPageBreak = false

        fun flushRuns() {
            if (runs.isEmpty()) return; val list = runs.toList(); runs.clear(); val h = st?.headingLevel
            out.add(if (h != null && marker == null) DocBlock.Heading(h, list, align, sbPt, saPt, lhRatio)
                else DocBlock.Paragraph(list, align, marker, ilvl, sbPt, saPt, lhRatio, firstInd, leftInd, pBg, lBdr, bBdr))
        }
        fun processRun(r: Element) {
            val rPr = r.firstChildElement("rPr")
            val bold = rPr?.boolChild("b") ?: st?.bold ?: false; val italic = rPr?.boolChild("i") ?: st?.italic ?: false
            val ul = rPr?.firstChildElement("u")?.let { it.attr("val") != "none" } ?: false; val strike = rPr?.boolChild("strike") ?: false
            val color = OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("color")?.attr("val")) ?: st?.colorArgb
            val hl = OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("highlight")?.attr("val")) ?: OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("shd")?.attr("fill"))
            val sz = rPr?.firstChildElement("sz")?.attr("val")?.toFloatOrNull()?.div(2f) ?: st?.fontSizeSp
            val fam = rPr?.firstChildElement("rFonts")?.let { it.attr("eastAsia") ?: it.attr("ascii") ?: it.attr("hAnsi") } ?: st?.fontFamily
            val vert = rPr?.firstChildElement("vertAlign")?.attr("val")?.lowercase()
            val tb = StringBuilder()
            fun flushText() { if (tb.isNotEmpty()) { runs.add(DocRun(tb.toString(), bold, italic, ul, strike, color, hl, sz, fam, vert == "superscript", vert == "subscript")); tb.clear() } }
            for (rc in r.childElements()) when (rc.localNameCompat()) {
                "t" -> tb.append(rc.textContent ?: ""); "tab" -> tb.append("    ")
                "br" -> if (rc.attr("type") == "page") { flushText(); hasPageBreak = true } else tb.append('\n')
                "drawing", "pict" -> {
                    flushText()
                    val blip = rc.descendantElements("blip").firstOrNull()
                    val rid = blip?.relAttr("embed") ?: blip?.relAttr("link") ?: rc.descendantElements("imagedata").firstOrNull()?.relAttr("id")
                    val key = rid?.let(loadImage) ?: continue; flushRuns()
                    val ext = rc.descendantElements("extent").firstOrNull()
                    out.add(DocBlock.Image(key, rc.descendantElements("docPr").firstOrNull()?.attr("descr"), ext?.attr("cx")?.toFloatOrNull()?.div(EMU_PER_PT)?.coerceIn(12f, 900f), ext?.attr("cy")?.toFloatOrNull()?.div(EMU_PER_PT)?.coerceIn(12f, 1200f), align))
                }
            }
            flushText()
        }
        for (c in p.childElements()) when (c.localNameCompat()) { "r" -> processRun(c); "hyperlink", "ins", "smartTag" -> c.descendantElements("r").forEach(::processRun) }
        if (runs.isNotEmpty()) flushRuns() else if (bBdr != null) out.add(DocBlock.Divider)
        if (hasPageBreak) out.add(DocBlock.PageBreak)
    }

    private fun parseTable(
        tbl: Element, styles: Map<String, ResolvedStyle>, numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>, depth: Int, loadImage: (String) -> String?,
    ): DocBlock.Table? {
        val tblBdr = tbl.firstChildElement("tblPr")?.firstChildElement("tblBorders")?.let { b ->
            OfficeXmlUtils.parseHexColorArgb(b.firstChildElement("insideH")?.attr("color") ?: b.firstChildElement("top")?.attr("color") ?: b.firstChildElement("left")?.attr("color"))
        }
        val widths = tbl.firstChildElement("tblGrid")?.childElements("gridCol")?.mapNotNull { it.attr("w")?.toFloatOrNull()?.div(TWIP_PER_PT)?.takeIf { w -> w > 1f } }.orEmpty()
        val rawRows = mutableListOf<MutableList<DocTableCell>>(); val headers = mutableListOf<Boolean>()
        for ((rIdx, tr) in tbl.childElements("tr").withIndex()) {
            val isH = rIdx == 0 && tr.firstChildElement("trPr")?.firstChildElement("tblHeader") != null
            val cells = tr.childElements("tc").map { tc ->
                val tcPr = tc.firstChildElement("tcPr"); val vm = tcPr?.firstChildElement("vMerge")
                val va = when (tcPr?.firstChildElement("vAlign")?.attr("val")?.lowercase()) { "center" -> DocVerticalAlign.CENTER; "bottom" -> DocVerticalAlign.BOTTOM; else -> DocVerticalAlign.TOP }
                val tcW = tcPr?.firstChildElement("tcW")?.takeIf { (it.attr("type")?.lowercase() ?: "dxa") == "dxa" }?.attr("w")?.toFloatOrNull()?.div(TWIP_PER_PT)?.takeIf { it > 1f }
                val cb = tcPr?.firstChildElement("tcBorders")?.let { OfficeXmlUtils.parseHexColorArgb(it.firstChildElement("bottom")?.attr("color") ?: it.firstChildElement("right")?.attr("color")) }
                DocTableCell(parseBlocks(tc, styles, numbering, listCounters, depth, loadImage), OfficeXmlUtils.parseHexColorArgb(tcPr?.firstChildElement("shd")?.attr("fill")),
                    tcPr?.firstChildElement("gridSpan")?.attr("val")?.toIntOrNull()?.coerceAtLeast(1) ?: 1, 1, tcW, cb, va, vm != null && vm.attr("val") != "restart")
            }.toMutableList()
            if (cells.isNotEmpty()) { rawRows.add(cells); headers.add(isH || (rIdx == 0 && rawRows.size == 1)) }
        }
        if (rawRows.isEmpty()) return null
        val mergeCol = mutableMapOf<Int, Pair<Int, Int>>()
        for (rIdx in rawRows.indices) {
            var slot = 0
            for (cIdx in rawRows[rIdx].indices) {
                val cell = rawRows[rIdx][cIdx]
                if (cell.isVerticalMergeContinuation) mergeCol[slot]?.let { (or, oc) -> rawRows[or][oc] = rawRows[or][oc].let { it.copy(rowSpan = it.rowSpan + 1) } }
                else mergeCol[slot] = rIdx to cIdx
                slot += cell.colSpan
            }
        }
        return DocBlock.Table(rawRows.mapIndexed { i, c -> DocTableRow(c, headers[i]) }, widths, tblBdr)
    }
}

internal object RtfParser {
    private val SKIP_DESTINATIONS = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer", "footnote", "xmlnstbl",
        "listtable", "listoverridetable", "revtbl", "rsidtbl", "generator", "themedata", "colorschememapping", "latentstyles", "datastore",
    )

    fun parse(file: File): ParsedDocument.Word {
        val rawBytes = file.inputStream().use { OfficeXmlUtils.readStreamBounded(it, 8 * 1024 * 1024) }
        val blocks = extractPlainText(rawBytes).split('\n').mapNotNull { it.trimEnd('\r').takeIf(String::isNotBlank)?.let { l -> DocBlock.Paragraph(listOf(DocRun(l))) } }
        return ParsedDocument.Word(blocks.ifEmpty { listOf(DocBlock.Paragraph(listOf(DocRun(AppStrings.get(R.string.office_empty_doc))))) }, subtitle = AppStrings.get(R.string.office_sub_rtf, blocks.size))
    }

    internal fun extractPlainText(bytes: ByteArray): String {
        val hdr = String(bytes, 0, minOf(bytes.size, 1024), Charsets.US_ASCII)
        val cs: Charset = when {
            hdr.contains("\\ansicpg936") || hdr.contains("\\fcharset134") -> runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
            hdr.contains("\\ansicpg950") -> runCatching { Charset.forName("Big5") }.getOrDefault(Charsets.UTF_8)
            hdr.contains("\\ansicpg932") -> runCatching { Charset.forName("Shift_JIS") }.getOrDefault(Charsets.UTF_8)
            else -> runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
        }
        val out = StringBuilder(); val stack = ArrayDeque<Pair<Boolean, Int>>(); var skip = false; var uc = 1; var i = 0; val len = bytes.size
        fun hex(p: Int) = if (p + 1 >= len) null else {
            val hi = (bytes[p].toInt() and 0xFF).toChar().digitToIntOrNull(16) ?: return null
            val lo = (bytes[p + 1].toInt() and 0xFF).toChar().digitToIntOrNull(16) ?: return null
            (hi shl 4) or lo
        }
        while (i < len) {
            val ch = (bytes[i].toInt() and 0xFF).toChar()
            when (ch) {
                '{' -> { stack.addLast(skip to uc); i++ }
                '}' -> { stack.removeLastOrNull()?.let { skip = it.first; uc = it.second } ?: run { skip = false; uc = 1 }; i++ }
                '\\' -> {
                    if (++i >= len) break; val next = (bytes[i].toInt() and 0xFF).toChar()
                    when (next) {
                        '\\', '{', '}' -> { if (!skip) out.append(next); i++ }; '*' -> { skip = true; i++ }
                        '\n', '\r' -> { if (!skip) out.append('\n'); i++ }
                        '\'' -> {
                            i++; val hb = ByteArrayOutputStream()
                            hex(i)?.let { f -> hb.write(f); i += 2; while (i + 3 < len && bytes[i] == '\\'.code.toByte() && bytes[i + 1] == '\''.code.toByte()) { hb.write(hex(i + 2) ?: break); i += 4 }; if (!skip) out.append(String(hb.toByteArray(), cs)) }
                        }
                        else -> if (next.isLetter()) {
                            val ws = i; while (i < len && (bytes[i].toInt() and 0xFF).toChar().isLetter()) i++
                            val word = String(bytes, ws, i - ws, Charsets.US_ASCII); val ns = i
                            if (i < len && bytes[i] == '-'.code.toByte()) i++; while (i < len && (bytes[i].toInt() and 0xFF).toChar().isDigit()) i++
                            val param = if (i > ns) String(bytes, ns, i - ns, Charsets.US_ASCII).toIntOrNull() else null
                            if (i < len && bytes[i] == ' '.code.toByte()) i++
                            if (word in SKIP_DESTINATIONS) skip = true else when (word) {
                                "par", "line", "row" -> if (!skip) out.append('\n'); "tab", "cell" -> if (!skip) out.append('\t')
                                "uc" -> if (param != null) uc = param.coerceIn(0, 4)
                                "u" -> {
                                    if (param != null && !skip) out.append((if (param < 0) param + 65536 else param).toChar())
                                    var rem = uc; while (rem-- > 0 && i < len) { if (bytes[i].toInt().toChar() in "{}") break; i += if (bytes[i] == '\\'.code.toByte() && i + 3 < len && bytes[i + 1] == '\''.code.toByte()) 4 else 1 }
                                }
                                "emdash" -> if (!skip) out.append('—'); "endash" -> if (!skip) out.append('–')
                                "lquote" -> if (!skip) out.append('‘'); "rquote" -> if (!skip) out.append('’'); "ldblquote" -> if (!skip) out.append('“'); "rdblquote" -> if (!skip) out.append('”')
                            }
                        } else i++
                    }
                }
                '\r', '\n' -> i++; else -> { if (!skip) out.append(ch); i++ }
            }
        }
        return out.toString()
    }
}
