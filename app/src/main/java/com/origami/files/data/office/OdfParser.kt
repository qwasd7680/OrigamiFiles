package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_COLS
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_ROWS
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.i18n.AppStrings
import java.io.File
import java.util.zip.ZipFile

/** Lightweight OpenDocument (ODF) parser supporting .odt, .ods, and .odp. */
internal object OdfParser {
    private val ODS_CELL_TAGS = setOf("table-cell", "covered-table-cell")
    private val ODS_NUMERIC_TYPES = setOf("float", "currency", "percentage")

    fun parseOdt(file: File): ParsedDocument.Word = ZipFile(file).use { zip ->
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "content.xml")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_odt_invalid))
        val root = doc.documentElement.descendantElements("text").firstOrNull() ?: doc.documentElement
        val blocks = buildList {
            for (c in root.childElements()) {
                when (c.localNameCompat()) {
                    "h" -> c.textContent.orEmpty().takeIf(String::isNotBlank)?.let { text ->
                        val level = c.attr("outline-level")?.toIntOrNull()?.coerceIn(1, 6) ?: 1
                        add(DocBlock.Heading(level = level, runs = listOf(DocRun(text = text, bold = true))))
                    }
                    "p" -> c.textContent.orEmpty().takeIf(String::isNotBlank)?.let { text ->
                        add(DocBlock.Paragraph(runs = listOf(DocRun(text = text))))
                    }
                    "list" -> c.descendantElements("list-item").forEach { item ->
                        item.childElements("p").joinToString("\n") { it.textContent.orEmpty() }
                            .takeIf(String::isNotBlank)?.let { text ->
                                add(DocBlock.Paragraph(runs = listOf(DocRun(text = text)), listMarker = "•"))
                            }
                    }
                    "table" -> c.childElements("table-row").mapIndexedNotNull { rIdx, tr ->
                        tr.childElements("table-cell").map { tc ->
                            val cellText = tc.textContent.orEmpty().trim()
                            DocTableCell(blocks = listOf(DocBlock.Paragraph(runs = listOf(DocRun(text = cellText)))))
                        }.takeIf { it.isNotEmpty() }?.let { DocTableRow(cells = it, isHeader = rIdx == 0) }
                    }.takeIf { it.isNotEmpty() }?.let { add(DocBlock.Table(rows = it)) }
                }
            }
        }
        ParsedDocument.Word(blocks = blocks, subtitle = AppStrings.get(R.string.office_sub_odt, blocks.size))
    }

    fun parseOds(file: File): ParsedDocument.Spreadsheet = ZipFile(file).use { zip ->
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "content.xml")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_ods_invalid))
        val sheets = doc.documentElement.descendantElements("table").mapIndexedNotNull { idx, tableEl ->
            val rawRows = mutableListOf<List<SheetCell>>()
            var maxCol = 0
            var truncated = false
            for (tr in tableEl.childElements("table-row")) {
                val rowRepeat = tr.attr("number-rows-repeated")?.toIntOrNull()?.coerceIn(1, 50) ?: 1
                val cells = mutableListOf<SheetCell>()
                for (tc in tr.childElements()) {
                    if (tc.localNameCompat() !in ODS_CELL_TAGS) continue
                    val repeat = tc.attr("number-columns-repeated")?.toIntOrNull()?.coerceIn(1, 64) ?: 1
                    val cellText = tc.childElements("p").joinToString("\n") { it.textContent.orEmpty() }
                        .ifEmpty { tc.attr("value").orEmpty() }
                    val isNum = tc.attr("value-type") in ODS_NUMERIC_TYPES
                    repeat(repeat) {
                        if (cells.size >= MAX_SHEET_COLS) {
                            truncated = true
                            return@repeat
                        }
                        cells.add(SheetCell(text = cellText, isNumeric = isNum))
                    }
                }
                while (cells.isNotEmpty() && cells.last().text.isEmpty()) {
                    cells.removeAt(cells.lastIndex)
                }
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
            val cols = maxCol.coerceAtLeast(1)
            val empty = SheetCell(text = "")
            val norm = rawRows.map { r -> List(cols) { c -> r.getOrElse(c) { empty } } }
            SheetData(
                name = tableEl.attr("name") ?: "Sheet${idx + 1}",
                rows = norm,
                columnCount = cols,
                colWidthsDp = OfficeXmlUtils.estimateColumnWidths(rows = norm, colCount = cols),
                truncated = truncated,
            )
        }
        if (sheets.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_ods_empty))
        ParsedDocument.Spreadsheet(
            sheets = sheets,
            subtitle = AppStrings.get(R.string.office_sub_ods, sheets.size, sheets.sumOf { it.rows.size }),
        )
    }

    fun parseOdp(file: File): ParsedDocument.Presentation = ZipFile(file).use { zip ->
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "content.xml")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_odp_invalid))
        val slides = doc.documentElement.descendantElements("page").mapIndexed { idx, pageEl ->
            val frames = pageEl.childElements("frame")
            val step = 0.78f / frames.size.coerceAtLeast(1)
            val elements = frames.mapIndexedNotNull { fIdx, frame ->
                val ps = frame.descendantElements("p").mapNotNull { p ->
                    p.textContent.orEmpty().trim().takeIf(String::isNotEmpty)?.let { text ->
                        DocBlock.Paragraph(
                            runs = listOf(
                                DocRun(
                                    text = text,
                                    bold = fIdx == 0,
                                    fontSizeSp = if (fIdx == 0) 24f else 15f,
                                ),
                            ),
                        )
                    }
                }
                if (ps.isEmpty()) {
                    null
                } else {
                    SlideElement.TextBox(
                        x = 0.08f,
                        y = (0.10f + fIdx * step).coerceIn(0.05f, 0.85f),
                        w = 0.84f,
                        h = step.coerceIn(0.12f, 0.55f),
                        paragraphs = ps,
                    )
                }
            }
            val notes = pageEl.descendantElements("notes").firstOrNull()?.descendantElements("p")
                ?.joinToString("\n") { it.textContent.orEmpty().trim() }
                ?.takeIf(String::isNotBlank)
            SlideData(index = idx, elements = elements, notes = notes)
        }
        if (slides.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_odp_empty))
        ParsedDocument.Presentation(
            slides = slides,
            subtitle = AppStrings.get(R.string.office_sub_odp, slides.size),
        )
    }
}
