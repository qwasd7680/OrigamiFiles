package com.origami.files.data.office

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

    private data class StyleMeta(
        val headingLevel: Int? = null,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val colorArgb: Int? = null,
        val fontSizeSp: Float? = null,
    )

    fun parse(file: File): ParsedDocument.Word {
        ZipFile(file).use { zip ->
            val docXml = OfficeXmlUtils.parseXmlEntry(zip, "word/document.xml")
                ?: throw IllegalStateException("无效的 Word 文档：缺少 document.xml")
            val rels = OfficeXmlUtils.parseRels(zip, "word/_rels/document.xml.rels")
            val styles = parseStyles(zip)
            val numbering = parseNumbering(zip)

            val mediaBytes = mutableMapOf<String, ByteArray>()
            var imageBudgetUsed = 0
            val listCounters = mutableMapOf<String, Int>()

            fun loadImage(rid: String): String? {
                val target = rels[rid]?.first ?: return null
                val resolved = OfficeXmlUtils.resolveRelativePath("word", target)
                if (resolved in mediaBytes) return resolved
                if (imageBudgetUsed >= MAX_TOTAL_IMAGE_BYTES) return null
                val bytes = runCatching { OfficeXmlUtils.findEntryBytes(zip, resolved, MAX_IMAGE_BYTES) }.getOrNull() ?: return null
                if (imageBudgetUsed + bytes.size > MAX_TOTAL_IMAGE_BYTES) return null
                mediaBytes[resolved] = bytes
                imageBudgetUsed += bytes.size
                return resolved
            }

            val body = docXml.documentElement.firstChildElement("body") ?: docXml.documentElement
            val blocks = parseBlocks(body, styles, numbering, listCounters, ::loadImage)
            val pageCountEstimate = (blocks.count { it is DocBlock.PageBreak } + 1)
            val subtitle = buildString {
                append("DOCX · ${blocks.size} 个段落/元素")
                if (pageCountEstimate > 1) append(" · 约 $pageCountEstimate 页")
                if (mediaBytes.isNotEmpty()) append(" · ${mediaBytes.size} 张图片")
            }
            return ParsedDocument.Word(
                blocks = blocks,
                imageBytes = mediaBytes,
                subtitle = subtitle,
            )
        }
    }

    private fun parseStyles(zip: ZipFile): Map<String, StyleMeta> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "word/styles.xml") ?: return emptyMap()
        val result = mutableMapOf<String, StyleMeta>()
        for (styleEl in doc.documentElement.childElements("style")) {
            val id = styleEl.attr("styleId") ?: continue
            val name = styleEl.firstChildElement("name")?.attr("val")?.lowercase().orEmpty()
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
            val bold = rPr?.firstChildElement("b")?.let { it.attr("val") != "0" && it.attr("val") != "false" } ?: false
            val italic = rPr?.firstChildElement("i")?.let { it.attr("val") != "0" && it.attr("val") != "false" } ?: false
            val color = OfficeXmlUtils.parseHexColorArgb(rPr?.firstChildElement("color")?.attr("val"))
            val halfPts = rPr?.firstChildElement("sz")?.attr("val")?.toFloatOrNull()
            result[id] = StyleMeta(headingLevel, bold, italic, color, halfPts?.div(2f))
        }
        return result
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
        styles: Map<String, StyleMeta>,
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
        styles: Map<String, StyleMeta>,
        numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>,
        loadImage: (String) -> String?,
        out: MutableList<DocBlock>,
    ) {
        val pPr = p.firstChildElement("pPr")
        val styleId = pPr?.firstChildElement("pStyle")?.attr("val")
        val style = styleId?.let { styles[it] }
        val align = when (pPr?.firstChildElement("jc")?.attr("val")?.lowercase()) {
            "center" -> DocAlign.CENTER
            "right", "end" -> DocAlign.RIGHT
            "both", "distribute" -> DocAlign.JUSTIFY
            else -> DocAlign.LEFT
        }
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
                                if (runs.isNotEmpty()) {
                                    out.add(emitParagraphBlock(runs.toList(), style?.headingLevel, align, listMarker, ilvl))
                                    runs.clear()
                                }
                                val alt = rc.descendantElements("docPr").firstOrNull()?.attr("descr")
                                out.add(DocBlock.Image(mediaKey = key, altText = alt))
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

        val hasDivider = pPr?.firstChildElement("pBdr")?.firstChildElement("bottom") != null &&
            runs.all { it.text.isBlank() }

        if (runs.isNotEmpty()) {
            out.add(emitParagraphBlock(runs, style?.headingLevel, align, listMarker, ilvl))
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
    ): DocBlock {
        return if (headingLevel != null && listMarker == null) {
            DocBlock.Heading(level = headingLevel, runs = runs, alignment = align)
        } else {
            DocBlock.Paragraph(runs = runs, alignment = align, listMarker = listMarker, indentLevel = indentLevel)
        }
    }

    private fun parseTable(
        tbl: Element,
        styles: Map<String, StyleMeta>,
        numbering: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>,
        loadImage: (String) -> String?,
    ): DocBlock.Table? {
        val rows = mutableListOf<DocTableRow>()
        for ((rIdx, tr) in tbl.childElements("tr").withIndex()) {
            val isHeader = rIdx == 0 && tr.firstChildElement("trPr")?.firstChildElement("tblHeader") != null
            val cells = mutableListOf<DocTableCell>()
            for (tc in tr.childElements("tc")) {
                val tcPr = tc.firstChildElement("tcPr")
                val bg = OfficeXmlUtils.parseHexColorArgb(tcPr?.firstChildElement("shd")?.attr("fill"))
                val span = tcPr?.firstChildElement("gridSpan")?.attr("val")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val cellBlocks = parseBlocks(tc, styles, numbering, listCounters, loadImage)
                cells.add(DocTableCell(blocks = cellBlocks, backgroundArgb = bg, colSpan = span))
            }
            if (cells.isNotEmpty()) {
                rows.add(DocTableRow(cells = cells, isHeader = isHeader || (rIdx == 0 && rows.isEmpty())))
            }
        }
        return if (rows.isEmpty()) null else DocBlock.Table(rows)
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
            blocks = blocks.ifEmpty { listOf(DocBlock.Paragraph(listOf(DocRun("（空文档）")))) },
            subtitle = "RTF · ${blocks.size} 段",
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
        val stack = ArrayDeque<Boolean>() // true = skip current group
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
                    stack.addLast(skip)
                    i++
                }
                '}' -> {
                    skip = if (stack.isNotEmpty()) stack.removeLast() else false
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
                                // Collect consecutive \'xx bytes so multi-byte CJK (GBK) decodes properly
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
                                        // Skip fallback bytes/chars
                                        var toSkip = ucSkip
                                        while (toSkip > 0 && i < len) {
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
