package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_COLS
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_ROWS
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipFile

/**
 * Lightweight OpenDocument (ODF) parser supporting .odt (Word), .ods (Excel), and .odp (Presentation).
 */
internal object OdfParser {

    fun parseOdt(file: File): ParsedDocument.Word {
        ZipFile(file).use { zip ->
            val doc = OfficeXmlUtils.parseXmlEntry(zip, "content.xml")
                ?: throw IllegalStateException(AppStrings.get(R.string.err_odt_invalid))
            val textRoot = doc.documentElement.descendantElements("text").firstOrNull()
                ?: doc.documentElement
            val blocks = mutableListOf<DocBlock>()
            for (child in textRoot.childElements()) {
                when (child.localNameCompat()) {
                    "h" -> {
                        val level = child.attr("outline-level")?.toIntOrNull()?.coerceIn(1, 6) ?: 1
                        val text = child.textContent.orEmpty()
                        if (text.isNotBlank()) {
                            blocks.add(DocBlock.Heading(level, listOf(DocRun(text, bold = true))))
                        }
                    }
                    "p" -> {
                        val text = child.textContent.orEmpty()
                        if (text.isNotBlank()) {
                            blocks.add(DocBlock.Paragraph(listOf(DocRun(text))))
                        }
                    }
                    "list" -> {
                        for (item in child.descendantElements("list-item")) {
                            val text = item.childElements("p").joinToString("\n") { it.textContent.orEmpty() }
                            if (text.isNotBlank()) {
                                blocks.add(DocBlock.Paragraph(listOf(DocRun(text)), listMarker = "•"))
                            }
                        }
                    }
                    "table" -> {
                        val rows = child.childElements("table-row").mapIndexedNotNull { rIdx, tr ->
                            val cells = tr.childElements("table-cell").map { tc ->
                                val t = tc.textContent.orEmpty().trim()
                                DocTableCell(listOf(DocBlock.Paragraph(listOf(DocRun(t)))))
                            }
                            if (cells.isEmpty()) null else DocTableRow(cells, isHeader = rIdx == 0)
                        }
                        if (rows.isNotEmpty()) blocks.add(DocBlock.Table(rows))
                    }
                }
            }
            return ParsedDocument.Word(
                blocks = blocks,
                subtitle = AppStrings.get(R.string.office_sub_odt, blocks.size),
            )
        }
    }

    fun parseOds(file: File): ParsedDocument.Spreadsheet {
        ZipFile(file).use { zip ->
            val doc = OfficeXmlUtils.parseXmlEntry(zip, "content.xml")
                ?: throw IllegalStateException(AppStrings.get(R.string.err_ods_invalid))
            val tables = doc.documentElement.descendantElements("table")
            val sheets = tables.mapIndexedNotNull { idx, tableEl ->
                val name = tableEl.attr("name") ?: "Sheet${idx + 1}"
                val rawRows = mutableListOf<List<SheetCell>>()
                var maxCol = 0
                var truncated = false
                for (tr in tableEl.childElements("table-row")) {
                    val rowRepeat = tr.attr("number-rows-repeated")?.toIntOrNull()?.coerceIn(1, 50) ?: 1
                    val cells = mutableListOf<SheetCell>()
                    for (tc in tr.childElements("table-cell")) {
                        val repeat = tc.attr("number-columns-repeated")?.toIntOrNull()?.coerceIn(1, 64) ?: 1
                        val valueType = tc.attr("value-type")
                        val rawText = tc.childElements("p").joinToString("\n") { it.textContent.orEmpty() }
                        val cellText = rawText.ifEmpty { tc.attr("value").orEmpty() }
                        val isNum = valueType == "float" || valueType == "currency" || valueType == "percentage"
                        val repeatBound = if (cellText.isEmpty() && cells.size > 0) minOf(repeat, 1) else repeat
                        for (k in 0 until repeatBound) {
                            if (cells.size >= MAX_SHEET_COLS) {
                                truncated = true
                                break
                            }
                            cells.add(SheetCell(text = cellText, isNumeric = isNum))
                        }
                    }
                    // Trim trailing empty cells
                    while (cells.isNotEmpty() && cells.last().text.isEmpty()) cells.removeAt(cells.lastIndex)
                    if (cells.isNotEmpty()) {
                        maxCol = maxOf(maxCol, cells.size)
                        repeat(minOf(rowRepeat, MAX_SHEET_ROWS - rawRows.size)) {
                            rawRows.add(cells)
                        }
                    }
                    if (rawRows.size >= MAX_SHEET_ROWS) {
                        truncated = true
                        break
                    }
                }
                if (rawRows.isEmpty()) return@mapIndexedNotNull null
                val colCount = maxCol.coerceAtLeast(1)
                val empty = SheetCell("")
                val normalized = rawRows.map { r -> List(colCount) { c -> r.getOrElse(c) { empty } } }
                val widths = (0 until colCount).map { c ->
                    var len = 4
                    for (r in 0 until minOf(normalized.size, 80)) len = maxOf(len, normalized[r][c].text.length)
                    (len * 9.5f + 22f).coerceIn(72f, 220f)
                }
                SheetData(name = name, rows = normalized, columnCount = colCount, colWidthsDp = widths, truncated = truncated)
            }
            if (sheets.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_ods_empty))
            return ParsedDocument.Spreadsheet(
                sheets = sheets,
                subtitle = AppStrings.get(R.string.office_sub_ods, sheets.size, sheets.sumOf { it.rows.size }),
            )
        }
    }

    fun parseOdp(file: File): ParsedDocument.Presentation {
        ZipFile(file).use { zip ->
            val doc = OfficeXmlUtils.parseXmlEntry(zip, "content.xml")
                ?: throw IllegalStateException(AppStrings.get(R.string.err_odp_invalid))
            val pages = doc.documentElement.descendantElements("page")
            val slides = pages.mapIndexed { idx, pageEl ->
                val elements = mutableListOf<SlideElement>()
                val frames = pageEl.childElements("frame")
                val fallbackStep = 0.78f / frames.size.coerceAtLeast(1)
                frames.forEachIndexed { fIdx, frame ->
                    val paragraphs = frame.descendantElements("p").mapNotNull { p ->
                        val t = p.textContent.orEmpty().trim()
                        if (t.isEmpty()) null else DocBlock.Paragraph(listOf(DocRun(t, bold = fIdx == 0, fontSizeSp = if (fIdx == 0) 24f else 15f)))
                    }
                    if (paragraphs.isNotEmpty()) {
                        val y = (0.10f + fIdx * fallbackStep).coerceIn(0.05f, 0.85f)
                        elements.add(
                            SlideElement.TextBox(
                                x = 0.08f, y = y, w = 0.84f, h = fallbackStep.coerceIn(0.12f, 0.55f),
                                paragraphs = paragraphs,
                            ),
                        )
                    }
                }
                val notes = pageEl.descendantElements("notes").firstOrNull()
                    ?.descendantElements("p")
                    ?.joinToString("\n") { it.textContent.orEmpty().trim() }
                    ?.takeIf { it.isNotBlank() }
                SlideData(index = idx, elements = elements, notes = notes)
            }
            if (slides.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_odp_empty))
            return ParsedDocument.Presentation(
                slides = slides,
                subtitle = AppStrings.get(R.string.office_sub_odp, slides.size),
            )
        }
    }
}
