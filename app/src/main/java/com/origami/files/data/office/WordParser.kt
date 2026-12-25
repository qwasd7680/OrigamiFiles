package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.office.OfficeXmlUtils.MAX_IMAGE_BYTES
import com.origami.files.data.office.OfficeXmlUtils.MAX_TOTAL_IMAGE_BYTES
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import org.w3c.dom.Element
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

internal object DocxParser {

    private const val EMU_PER_PT = 12_700f
    private const val TWIP_PER_PT = 20f

    private data class StyleMeta(
        val basedOn: String? = null,
        val headingLevel: Int? = null,
        val bold: Boolean? = null,
        val italic: Boolean? = null,
        val colorArgb: Int? = null,
        val fontSizeSp: Float? = null,
        val fontFamily: String? = null,
        val spaceBeforePt: Float? = null,
        val spaceAfterPt: Float? = null,
        val lineHeightRatio: Float? = null,
        val alignment: DocAlign? = null,
    )

    private data class ResolvedStyle(
        val headingLevel: Int? = null,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val colorArgb: Int? = null,
        val fontSizeSp: Float? = null,
        val fontFamily: String? = null,
        val spaceBeforePt: Float? = null,
        val spaceAfterPt: Float? = null,
        val lineHeightRatio: Float? = null,
        val alignment: DocAlign? = null,
    )

    fun parse(file: File): ParsedDocument.Word {
        ZipFile(file).use { zip ->
            val docXml = OfficeXmlUtils.parseXmlEntry(zip, "word/document.xml")
                ?: throw IllegalStateException(AppStrings.get(R.string.err_docx_invalid))
            val rels = OfficeXmlUtils.parseRels(zip, "word/_rels/document.xml.rels")
            val rawStyles = parseStyles(zip)
            val styles = resolveStyleInheritance(rawStyles)
            val numbering = parseNumbering(zip)

            val mediaBytes = mutableMapOf<String, ByteArray>()
            var imageBudgetUsed = 0
            val listCounters = mutableMapOf<String, Int>()

            fun loadImage(rid: String, activeRels: Map<String, Pair<String, String>>, baseDir: String = "word"): String? {
                val target = activeRels[rid]?.first ?: return null
                val resolved = OfficeXmlUtils.resolveRelativePath(baseDir, target)
                if (resolved in mediaBytes) return resolved
                if (imageBudgetUsed >= MAX_TOTAL_IMAGE_BYTES) return null
                val bytes = runCatching { OfficeXmlUtils.findEntryBytes(zip, resolved, MAX_IMAGE_BYTES) }.getOrNull() ?: return null
                if (imageBudgetUsed + bytes.size > MAX_TOTAL_IMAGE_BYTES) return null
                mediaBytes[resolved] = bytes
                imageBudgetUsed += bytes.size
                return resolved
            }

            val body = docXml.documentElement.firstChildElement("body") ?: docXml.documentElement
            val sectPr = body.firstChildElement("sectPr")
                ?: body.descendantElements("sectPr").lastOrNull()
            val pageLayout = parsePageLayout(sectPr)

            // Parse optional header/footer referenced by sectPr
            val headerBlocks = parseHeaderOrFooter(zip, sectPr, rels, "headerReference", styles, numbering) { rid, hRels, dir ->
                loadImage(rid, hRels, dir)
            }
            val footerBlocks = parseHeaderOrFooter(zip, sectPr, rels, "footerReference", styles, numbering) { rid, fRels, dir ->
                loadImage(rid, fRels, dir)
            }

            val blocks = parseBlocks(body, styles, numbering, listCounters) { rid ->
                loadImage(rid, rels, "word")
            }
            val pageCountEstimate = (blocks.count { it is DocBlock.PageBreak } + 1)
            val subtitle = buildString {
                append(AppStrings.get(R.string.office_sub_docx, blocks.size))
                if (pageCountEstimate > 1) append(AppStrings.get(R.string.office_sub_pages_suffix, pageCountEstimate))
                if (mediaBytes.isNotEmpty()) append(AppStrings.get(R.string.office_sub_images_suffix, mediaBytes.size))
            }
            return ParsedDocument.Word(
                blocks = blocks,
                imageBytes = mediaBytes,
                subtitle = subtitle,
                pageLayout = pageLayout,
                headerBlocks = headerBlocks,
                footerBlocks = footerBlocks,
            )
        }
    }

    private fun parsePageLayout(sectPr: Element?): DocPageLayout {
        if (sectPr == null) return DocPageLayout()
        val pgSz = sectPr.firstChildElement("pgSz")
        val pgMar = sectPr.firstChildElement("pgMar")
        val wPt = pgSz?.attr("w")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(300f, 1400f) ?: 595.3f
        val hPt = pgSz?.attr("h")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(300f, 1400f) ?: 841.9f
        val topPt = pgMar?.attr("top")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f
        val rightPt = pgMar?.attr("right")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f
        val bottomPt = pgMar?.attr("bottom")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f
        val leftPt = pgMar?.attr("left")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(12f, 160f) ?: 56f
        return DocPageLayout(wPt, hPt, topPt, rightPt, bottomPt, leftPt)
    }

    private fun parseHeaderOrFooter(
        zip: ZipFile,
        sectPr: Element?,
        docRels: Map<String, Pair<String, String>>,
        refTag: String,
        styles: Map<String, ResolvedStyle>,
        numbering: Map<String, Boolean>,
        loadImage: (String, Map<String, Pair<String, String>>, String) -> String?,
    ): List<DocBlock> {
        if (sectPr == null) return emptyList()
        val refs = sectPr.childElements(refTag)
        val chosen = refs.firstOrNull { it.attr("type") == "default" } ?: refs.firstOrNull() ?: return emptyList()
        val rid = chosen.relAttr("id") ?: return emptyList()
        val target = docRels[rid]?.first ?: return emptyList()
        val path = OfficeXmlUtils.resolveRelativePath("word", target)
        val doc = OfficeXmlUtils.parseXmlEntry(zip, path) ?: return emptyList()
        val dir = path.substringBeforeLast('/', "word")
        val fileName = path.substringAfterLast('/')
        val partRels = OfficeXmlUtils.parseRels(zip, "$dir/_rels/$fileName.rels")
        val counters = mutableMapOf<String, Int>()
        return parseBlocks(doc.documentElement, styles, numbering, counters) { imgRid ->
            loadImage(imgRid, partRels, dir)
        }
    }

    private fun parseStyles(zip: ZipFile): Map<String, StyleMeta> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "word/styles.xml") ?: return emptyMap()
        val result = mutableMapOf<String, StyleMeta>()
        for (styleEl in doc.documentElement.childElements("style")) {
            val id = styleEl.attr("styleId") ?: continue
            val name = styleEl.firstChildElement("name")?.attr("val")?.lowercase().orEmpty()
            val basedOn = styleEl.firstChildElement("basedOn")?.attr("val")
            val pPr = styleEl.firstChildElement("pPr")
            val rPr = styleEl.firstChildElement("rPr")
            val outlineLvl = pPr?.firstChildElement("outlineLvl")?.attr("val")?.toIntOrNull()
            val headingLevel = when {
                name == "title" || id.equals("Title", true) -> 1
                name == "subtitle" || id.equals("Subtitle", true) -> 2
                outlineLvl != null && outlineLvl in 0..5 -> outlineLvl + 1
                name.startsWith("heading ") -> name.removePrefix("heading ").trim().toIntOrNull()?.coerceIn(1, 6)
                id.startsWith("Heading", true) -> id.removePrefix("Heading").removePrefix("heading").toIntOrNull()?.coerceIn(1, 6)
                name.startsWith("标题 ") -> name.removePrefix("标题 ").trim().toIntOrNull()?.coerceIn(1, 6)
                else -> null
            }
            val bold = rPr?.firstChildElement("b")?.let { it.attr("val") != "0" && it.attr("val") != "false" }
            val italic = rPr?.firstChildElement("i")?.let { it.attr("val") != "0" && it.attr("val") != "false" }
            val color = OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("color")?.attr("val"))
            val halfPts = rPr?.firstChildElement("sz")?.attr("val")?.toFloatOrNull()
            val fontFamily = rPr?.firstChildElement("rFonts")?.let {
                it.attr("eastAsia") ?: it.attr("ascii") ?: it.attr("hAnsi")
            }
            val spacing = pPr?.firstChildElement("spacing")
            val spaceBefore = spacing?.attr("before")?.toFloatOrNull()?.div(TWIP_PER_PT)
            val spaceAfter = spacing?.attr("after")?.toFloatOrNull()?.div(TWIP_PER_PT)
            val lineRatio = parseLineHeightRatio(spacing)
            val align = parseAlign(pPr?.firstChildElement("jc")?.attr("val"))
            result[id] = StyleMeta(
                basedOn = basedOn,
                headingLevel = headingLevel,
                bold = bold,
                italic = italic,
                colorArgb = color,
                fontSizeSp = halfPts?.div(2f),
                fontFamily = fontFamily,
                spaceBeforePt = spaceBefore,
                spaceAfterPt = spaceAfter,
                lineHeightRatio = lineRatio,
                alignment = align,
            )
        }
        return result
    }

    private fun resolveStyleInheritance(raw: Map<String, StyleMeta>): Map<String, ResolvedStyle> {
        val resolved = mutableMapOf<String, ResolvedStyle>()
        fun resolve(id: String, depth: Int): ResolvedStyle {
            resolved[id]?.let { return it }
            val meta = raw[id] ?: return ResolvedStyle()
            val parent = if (depth < 8 && meta.basedOn != null && meta.basedOn != id) {
                resolve(meta.basedOn, depth + 1)
            } else ResolvedStyle()
            val out = ResolvedStyle(
                headingLevel = meta.headingLevel ?: parent.headingLevel,
                bold = meta.bold ?: parent.bold,
                italic = meta.italic ?: parent.italic,
                colorArgb = meta.colorArgb ?: parent.colorArgb,
                fontSizeSp = meta.fontSizeSp ?: parent.fontSizeSp,
                fontFamily = meta.fontFamily ?: parent.fontFamily,
                spaceBeforePt = meta.spaceBeforePt ?: parent.spaceBeforePt,
                spaceAfterPt = meta.spaceAfterPt ?: parent.spaceAfterPt,
                lineHeightRatio = meta.lineHeightRatio ?: parent.lineHeightRatio,
                alignment = meta.alignment ?: parent.alignment,
            )
            resolved[id] = out
            return out
        }
        raw.keys.forEach { resolve(it, 0) }
        return resolved
    }

    private fun parseAlign(raw: String?): DocAlign? = when (raw?.lowercase()) {
        "center" -> DocAlign.CENTER
        "right", "end" -> DocAlign.RIGHT
        "both", "distribute" -> DocAlign.JUSTIFY
        "left", "start" -> DocAlign.LEFT
        else -> null
    }

    private fun parseLineHeightRatio(spacing: Element?): Float? {
        if (spacing == null) return null
        val line = spacing.attr("line")?.toFloatOrNull() ?: return null
        val rule = spacing.attr("lineRule")?.lowercase() ?: "auto"
        return when (rule) {
            "auto" -> (line / 240f).coerceIn(1.0f, 2.8f)
            "exact", "atleast" -> ((line / TWIP_PER_PT) / 12f).coerceIn(1.0f, 3.0f)
            else -> null
        }
    }

    /** Maps numId -> isOrdered (true = decimal/roman/alpha, false = bullet). */
    private fun parseNumbering(zip: ZipFile): Map<String, Boolean> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "word/numbering.xml") ?: return emptyMap()
        val abstractOrdered = mutableMapOf<String, Boolean>()
        for (absEl in doc.documentElement.childElements("abstractNum")) {
            val id = absEl.attr("abstractNumId") ?: continue
            val fmt = absEl.firstChildElement("lvl")?.firstChildElement("numFmt")?.attr("val")?.lowercase().orEmpty()
            abstractOrdered[id] = fmt.isNotEmpty() && fmt != "bullet" && fmt != "none"
        }
        val numOrdered = mutableMapOf<String, Boolean>()
        for (numEl in doc.documentElement.childElements("num")) {
            val numId = numEl.attr("numId") ?: continue
            val absId = numEl.firstChildElement("abstractNumId")?.attr("val") ?: continue
            numOrdered[numId] = abstractOrdered[absId] ?: false
        }
        return numOrdered
    }

    private fun parseBlocks(
        container: Element,
        styles: Map<String, ResolvedStyle>,
        numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>,
        loadImage: (String) -> String?,
    ): List<DocBlock> {
        val blocks = mutableListOf<DocBlock>()
        for (child in container.childElements()) {
            when (child.localNameCompat()) {
                "p" -> parseParagraph(child, styles, numbering, listCounters, loadImage, blocks)
                "tbl" -> parseTable(child, styles, numbering, listCounters, loadImage)?.let { blocks.add(it) }
                "sdt" -> {
                    val content = child.firstChildElement("sdtContent")
                    if (content != null) {
                        blocks.addAll(parseBlocks(content, styles, numbering, listCounters, loadImage))
                    }
                }
            }
        }
        return blocks
    }

    private fun parseParagraph(
        p: Element,
        styles: Map<String, ResolvedStyle>,
        numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>,
        loadImage: (String) -> String?,
        out: MutableList<DocBlock>,
    ) {
        val pPr = p.firstChildElement("pPr")
        val styleId = pPr?.firstChildElement("pStyle")?.attr("val")
        val style = styleId?.let { styles[it] } ?: styles["Normal"]
        val align = parseAlign(pPr?.firstChildElement("jc")?.attr("val")) ?: style?.alignment ?: DocAlign.LEFT

        val spacing = pPr?.firstChildElement("spacing")
        val spaceBeforePt = spacing?.attr("before")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 60f) ?: style?.spaceBeforePt
        val spaceAfterPt = spacing?.attr("after")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 60f) ?: style?.spaceAfterPt
        val lineHeightRatio = parseLineHeightRatio(spacing) ?: style?.lineHeightRatio

        val ind = pPr?.firstChildElement("ind")
        val leftIndentPt = ind?.attr("left")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 120f)
        val firstLineIndentPt = ind?.attr("firstLine")?.toFloatOrNull()?.div(TWIP_PER_PT)?.coerceIn(0f, 96f)
            ?: ind?.attr("firstLineChars")?.toFloatOrNull()?.let { (it / 100f) * (style?.fontSizeSp ?: 11f) }
                ?.coerceIn(0f, 96f)

        val pBg = OfficeXmlUtils.parseHexColorArgb(pPr?.firstChildElement("shd")?.attr("fill"))
        val pBdr = pPr?.firstChildElement("pBdr")
        val leftBorderColor = OfficeXmlUtils.parseHexColorArgb(pBdr?.firstChildElement("left")?.attr("color"))
        val bottomBorderColor = OfficeXmlUtils.parseHexColorArgb(pBdr?.firstChildElement("bottom")?.attr("color"))

        val numPr = pPr?.firstChildElement("numPr")
        val ilvl = numPr?.firstChildElement("ilvl")?.attr("val")?.toIntOrNull() ?: 0
        val numId = numPr?.firstChildElement("numId")?.attr("val")
        val listMarker = if (numId != null && numId != "0") {
            if (numbering[numId] == true) {
                val counterKey = "$numId:$ilvl"
                val next = (listCounters[counterKey] ?: 0) + 1
                listCounters[counterKey] = next
                "$next."
            } else {
                when (ilvl % 3) {
                    0 -> "•"
                    1 -> "◦"
                    else -> "▪"
                }
            }
        } else null

        val runs = mutableListOf<DocRun>()
        var hasPageBreak = false

        fun flushRuns() {
            if (runs.isNotEmpty()) {
                out.add(
                    emitParagraphBlock(
                        runs = runs.toList(),
                        headingLevel = style?.headingLevel,
                        align = align,
                        listMarker = listMarker,
                        indentLevel = ilvl,
                        spaceBeforePt = spaceBeforePt,
                        spaceAfterPt = spaceAfterPt,
                        lineHeightRatio = lineHeightRatio,
                        firstLineIndentPt = firstLineIndentPt,
                        leftIndentPt = leftIndentPt,
                        bg = pBg,
                        leftBorder = leftBorderColor,
                        bottomBorder = bottomBorderColor,
                    ),
                )
                runs.clear()
            }
        }

        fun processRun(r: Element) {
            val rPr = r.firstChildElement("rPr")
            val bold = rPr?.firstChildElement("b")?.let { it.attr("val") != "0" && it.attr("val") != "false" } ?: (style?.bold ?: false)
            val italic = rPr?.firstChildElement("i")?.let { it.attr("val") != "0" && it.attr("val") != "false" } ?: (style?.italic ?: false)
            val underline = rPr?.firstChildElement("u")?.let { it.attr("val") != "none" } ?: false
            val strike = rPr?.firstChildElement("strike")?.let { it.attr("val") != "0" && it.attr("val") != "false" } ?: false
            val color = OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("color")?.attr("val")) ?: style?.colorArgb
            val highlight = OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("highlight")?.attr("val"))
                ?: OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("shd")?.attr("fill"))
            val sizeSp = rPr?.firstChildElement("sz")?.attr("val")?.toFloatOrNull()?.div(2f) ?: style?.fontSizeSp
            val fontFamily = rPr?.firstChildElement("rFonts")?.let {
                it.attr("eastAsia") ?: it.attr("ascii") ?: it.attr("hAnsi")
            } ?: style?.fontFamily
            val vertAlign = rPr?.firstChildElement("vertAlign")?.attr("val")?.lowercase()
            val isSup = vertAlign == "superscript"
            val isSub = vertAlign == "subscript"

            val textBuf = StringBuilder()
            fun flushText() {
                if (textBuf.isNotEmpty()) {
                    runs.add(
                        DocRun(
                            text = textBuf.toString(),
                            bold = bold,
                            italic = italic,
                            underline = underline,
                            strikethrough = strike,
                            colorArgb = color,
                            highlightArgb = highlight,
                            fontSizeSp = sizeSp,
                            fontFamily = fontFamily,
                            isSuperscript = isSup,
                            isSubscript = isSub,
                        ),
                    )
                    textBuf.clear()
                }
            }

            for (rc in r.childElements()) {
                when (rc.localNameCompat()) {
                    "t" -> textBuf.append(rc.textContent ?: "")
                    "tab" -> textBuf.append("    ")
                    "br" -> {
                        if (rc.attr("type") == "page") {
                            flushText()
                            hasPageBreak = true
                        } else {
                            textBuf.append('\n')
                        }
                    }
                    "drawing", "pict" -> {
                        flushText()
                        val blip = rc.descendantElements("blip").firstOrNull()
                        val rid = blip?.relAttr("embed") ?: blip?.relAttr("link")
                            ?: rc.descendantElements("imagedata").firstOrNull()?.relAttr("id")
                        if (rid != null) {
                            val key = loadImage(rid)
                            if (key != null) {
                                flushRuns()
                                val extent = rc.descendantElements("extent").firstOrNull()
                                val widthPt = extent?.attr("cx")?.toFloatOrNull()?.div(EMU_PER_PT)?.coerceIn(12f, 900f)
                                val heightPt = extent?.attr("cy")?.toFloatOrNull()?.div(EMU_PER_PT)?.coerceIn(12f, 1200f)
                                val alt = rc.descendantElements("docPr").firstOrNull()?.attr("descr")
                                out.add(
                                    DocBlock.Image(
                                        mediaKey = key,
                                        altText = alt,
                                        widthPt = widthPt,
                                        heightPt = heightPt,
                                        alignment = align,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            flushText()
        }

        for (child in p.childElements()) {
            when (child.localNameCompat()) {
                "r" -> processRun(child)
                "hyperlink", "ins", "smartTag" -> child.descendantElements("r").forEach(::processRun)
            }
        }

        val hasDivider = bottomBorderColor != null && runs.all { it.text.isBlank() }

        if (runs.isNotEmpty()) {
            flushRuns()
        } else if (hasDivider) {
            out.add(DocBlock.Divider)
        }
        if (hasPageBreak) {
            out.add(DocBlock.PageBreak)
        }
    }

    private fun emitParagraphBlock(
        runs: List<DocRun>,
        headingLevel: Int?,
        align: DocAlign,
        listMarker: String?,
        indentLevel: Int,
        spaceBeforePt: Float?,
        spaceAfterPt: Float?,
        lineHeightRatio: Float?,
        firstLineIndentPt: Float?,
        leftIndentPt: Float?,
        bg: Int?,
        leftBorder: Int?,
        bottomBorder: Int?,
    ): DocBlock {
        return if (headingLevel != null && listMarker == null) {
            DocBlock.Heading(
                level = headingLevel,
                runs = runs,
                alignment = align,
                spaceBeforePt = spaceBeforePt,
                spaceAfterPt = spaceAfterPt,
                lineHeightRatio = lineHeightRatio,
            )
        } else {
            DocBlock.Paragraph(
                runs = runs,
                alignment = align,
                listMarker = listMarker,
                indentLevel = indentLevel,
                spaceBeforePt = spaceBeforePt,
                spaceAfterPt = spaceAfterPt,
                lineHeightRatio = lineHeightRatio,
                firstLineIndentPt = firstLineIndentPt,
                leftIndentPt = leftIndentPt,
                backgroundArgb = bg,
                borderLeftColorArgb = leftBorder,
                borderBottomColorArgb = bottomBorder,
            )
        }
    }

    private fun parseTable(
        tbl: Element,
        styles: Map<String, ResolvedStyle>,
        numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>,
        loadImage: (String) -> String?,
    ): DocBlock.Table? {
        val tblPr = tbl.firstChildElement("tblPr")
        val tblBorderColor = tblPr?.firstChildElement("tblBorders")?.let { borders ->
            OfficeXmlUtils.parseHexColorArgb(
                borders.firstChildElement("insideH")?.attr("color")
                    ?: borders.firstChildElement("top")?.attr("color")
                    ?: borders.firstChildElement("left")?.attr("color"),
            )
        }
        val gridWidthsPt = tbl.firstChildElement("tblGrid")?.childElements("gridCol")
            ?.mapNotNull { it.attr("w")?.toFloatOrNull()?.div(TWIP_PER_PT)?.takeIf { w -> w > 1f } }
            .orEmpty()

        val rawRows = mutableListOf<MutableList<DocTableCell>>()
        val headerFlags = mutableListOf<Boolean>()

        for ((rIdx, tr) in tbl.childElements("tr").withIndex()) {
            val isHeader = rIdx == 0 && tr.firstChildElement("trPr")?.firstChildElement("tblHeader") != null
            val cells = mutableListOf<DocTableCell>()
            for (tc in tr.childElements("tc")) {
                val tcPr = tc.firstChildElement("tcPr")
                val bg = OfficeXmlUtils.parseHexColorArgb(tcPr?.firstChildElement("shd")?.attr("fill"))
                val span = tcPr?.firstChildElement("gridSpan")?.attr("val")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val tcW = tcPr?.firstChildElement("tcW")?.let { wEl ->
                    val type = wEl.attr("type")?.lowercase() ?: "dxa"
                    if (type == "dxa") wEl.attr("w")?.toFloatOrNull()?.div(TWIP_PER_PT)?.takeIf { it > 1f } else null
                }
                val vMergeEl = tcPr?.firstChildElement("vMerge")
                val isVMergeContinue = vMergeEl != null && vMergeEl.attr("val") != "restart"
                val vAlign = when (tcPr?.firstChildElement("vAlign")?.attr("val")?.lowercase()) {
                    "center" -> DocVerticalAlign.CENTER
                    "bottom" -> DocVerticalAlign.BOTTOM
                    else -> DocVerticalAlign.TOP
                }
                val cellBorderColor = tcPr?.firstChildElement("tcBorders")?.let { cb ->
                    OfficeXmlUtils.parseHexColorArgb(
                        cb.firstChildElement("bottom")?.attr("color")
                            ?: cb.firstChildElement("right")?.attr("color"),
                    )
                }
                val cellBlocks = parseBlocks(tc, styles, numbering, listCounters, loadImage)
                cells.add(
                    DocTableCell(
                        blocks = cellBlocks,
                        backgroundArgb = bg,
                        colSpan = span,
                        rowSpan = 1,
                        widthPt = tcW,
                        borderColorArgb = cellBorderColor,
                        verticalAlign = vAlign,
                        isVerticalMergeContinuation = isVMergeContinue,
                    ),
                )
            }
            if (cells.isNotEmpty()) {
                rawRows.add(cells)
                headerFlags.add(isHeader || (rIdx == 0 && rawRows.size == 1))
            }
        }
        if (rawRows.isEmpty()) return null

        // Resolve vertical merge rowSpan by column slot
        val activeMergeByCol = mutableMapOf<Int, Pair<Int, Int>>() // colSlot -> (startRowIdx, cellIdxInRow)
        for (rIdx in rawRows.indices) {
            var colSlot = 0
            val row = rawRows[rIdx]
            for (cIdx in row.indices) {
                val cell = row[cIdx]
                if (cell.isVerticalMergeContinuation) {
                    val owner = activeMergeByCol[colSlot]
                    if (owner != null) {
                        val ownerRow = rawRows[owner.first]
                        val ownerCell = ownerRow[owner.second]
                        ownerRow[owner.second] = ownerCell.copy(rowSpan = ownerCell.rowSpan + 1)
                    }
                } else {
                    activeMergeByCol[colSlot] = rIdx to cIdx
                }
                colSlot += cell.colSpan
            }
        }

        val finalRows = rawRows.mapIndexed { idx, cells ->
            DocTableRow(cells = cells, isHeader = headerFlags[idx])
        }
        return DocBlock.Table(
            rows = finalRows,
            columnWidthsPt = gridWidthsPt,
            borderColorArgb = tblBorderColor,
        )
    }
}

internal object RtfParser {
    private val SKIP_DESTINATIONS = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer",
        "footnote", "xmlnstbl", "listtable", "listoverridetable", "revtbl", "rsidtbl",
        "generator", "themedata", "colorschememapping", "latentstyles", "datastore",
    )

    fun parse(file: File): ParsedDocument.Word {
        val rawBytes = file.inputStream().use { input ->
            val max = 8 * 1024 * 1024
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > max) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        val text = extractPlainText(rawBytes)
        val blocks = text.split('\n').mapNotNull { line ->
            val trimmed = line.trimEnd('\r')
            if (trimmed.isBlank()) null
            else DocBlock.Paragraph(listOf(DocRun(trimmed)))
        }
        return ParsedDocument.Word(
            blocks = blocks.ifEmpty { listOf(DocBlock.Paragraph(listOf(DocRun(AppStrings.get(R.string.office_empty_doc))))) },
            subtitle = AppStrings.get(R.string.office_sub_rtf, blocks.size),
        )
    }

    internal fun extractPlainText(bytes: ByteArray): String {
        val header = String(bytes, 0, minOf(bytes.size, 1024), Charsets.US_ASCII)
        val charset: Charset = when {
            header.contains("\\ansicpg936") || header.contains("\\fcharset134") ->
                runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
            header.contains("\\ansicpg950") ->
                runCatching { Charset.forName("Big5") }.getOrDefault(Charsets.UTF_8)
            header.contains("\\ansicpg932") ->
                runCatching { Charset.forName("Shift_JIS") }.getOrDefault(Charsets.UTF_8)
            else -> runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
        }

        val out = StringBuilder()
        val stack = ArrayDeque<Pair<Boolean, Int>>()
        var skip = false
        var ucSkip = 1
        var i = 0
        val len = bytes.size

        fun readHexByte(pos: Int): Int? {
            if (pos + 1 >= len) return null
            val hi = (bytes[pos].toInt() and 0xFF).toChar().digitToIntOrNull(16) ?: return null
            val lo = (bytes[pos + 1].toInt() and 0xFF).toChar().digitToIntOrNull(16) ?: return null
            return (hi shl 4) or lo
        }

        while (i < len) {
            val ch = (bytes[i].toInt() and 0xFF).toChar()
            when (ch) {
                '{' -> {
                    stack.addLast(skip to ucSkip)
                    i++
                }
                '}' -> {
                    val restored = stack.removeLastOrNull()
                    skip = restored?.first ?: false
                    ucSkip = restored?.second ?: 1
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= len) break
                    val next = (bytes[i].toInt() and 0xFF).toChar()
                    when (next) {
                        '\\', '{', '}' -> {
                            if (!skip) out.append(next)
                            i++
                        }
                        '*' -> {
                            skip = true
                            i++
                        }
                        '\'' -> {
                            i++
                            val hexBuf = java.io.ByteArrayOutputStream()
                            val b = readHexByte(i)
                            if (b != null) {
                                hexBuf.write(b)
                                i += 2
                                while (i + 3 < len && bytes[i] == '\\'.code.toByte() && bytes[i + 1] == '\''.code.toByte()) {
                                    val nb = readHexByte(i + 2) ?: break
                                    hexBuf.write(nb)
                                    i += 4
                                }
                                if (!skip) out.append(String(hexBuf.toByteArray(), charset))
                            }
                        }
                        '\n', '\r' -> {
                            if (!skip) out.append('\n')
                            i++
                        }
                        else -> {
                            if (next.isLetter()) {
                                val wordStart = i
                                while (i < len && (bytes[i].toInt() and 0xFF).toChar().isLetter()) i++
                                val word = String(bytes, wordStart, i - wordStart, Charsets.US_ASCII)
                                val numStart = i
                                if (i < len && bytes[i] == '-'.code.toByte()) i++
                                while (i < len && (bytes[i].toInt() and 0xFF).toChar().isDigit()) i++
                                val param = if (i > numStart) String(bytes, numStart, i - numStart, Charsets.US_ASCII).toIntOrNull() else null
                                if (i < len && bytes[i] == ' '.code.toByte()) i++

                                if (word in SKIP_DESTINATIONS) {
                                    skip = true
                                } else when (word) {
                                    "par", "line", "row" -> if (!skip) out.append('\n')
                                    "tab", "cell" -> if (!skip) out.append('\t')
                                    "uc" -> if (param != null) ucSkip = param.coerceIn(0, 4)
                                    "u" -> {
                                        if (param != null && !skip) {
                                            val code = if (param < 0) param + 65536 else param
                                            out.append(code.toChar())
                                        }
                                        var toSkip = ucSkip
                                        while (toSkip > 0 && i < len) {
                                            if (bytes[i].toInt().toChar() in "{}") break
                                            if (bytes[i] == '\\'.code.toByte() && i + 3 < len && bytes[i + 1] == '\''.code.toByte()) {
                                                i += 4
                                            } else {
                                                i++
                                            }
                                            toSkip--
                                        }
                                    }
                                    "emdash" -> if (!skip) out.append('—')
                                    "endash" -> if (!skip) out.append('–')
                                    "lquote" -> if (!skip) out.append('‘')
                                    "rquote" -> if (!skip) out.append('’')
                                    "ldblquote" -> if (!skip) out.append('“')
                                    "rdblquote" -> if (!skip) out.append('”')
                                }
                            } else {
                                i++
                            }
                        }
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (!skip) out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
