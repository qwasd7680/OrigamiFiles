package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_COLS
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_ROWS
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import org.w3c.dom.Element
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.roundToInt

internal object XlsxParser {

    private data class CellStyleInfo(
        val numFmtId: Int = 0,
        val formatCode: String? = null,
        val bold: Boolean = false,
        val textColorArgb: Int? = null,
        val fillColorArgb: Int? = null,
    )

    private val DEFAULT_THEME_COLORS = listOf(
        0xFFFFFFFF.toInt(), // lt1
        0xFF000000.toInt(), // dk1
        0xFFE7E6E6.toInt(), // lt2
        0xFF44546A.toInt(), // dk2
        0xFF4472C4.toInt(), // accent1
        0xFFED7D31.toInt(), // accent2
        0xFFA5A5A5.toInt(), // accent3
        0xFFFFC000.toInt(), // accent4
        0xFF5B9BD5.toInt(), // accent5
        0xFF70AD47.toInt(), // accent6
    )

    fun parse(file: File): ParsedDocument.Spreadsheet {
        ZipFile(file).use { zip ->
            val workbookDoc = OfficeXmlUtils.parseXmlEntry(zip, "xl/workbook.xml")
                ?: throw IllegalStateException(AppStrings.get(R.string.err_xlsx_invalid))
            val rels = OfficeXmlUtils.parseRels(zip, "xl/_rels/workbook.xml.rels")
            val themeColors = parseThemeColors(zip)
            val sharedStrings = parseSharedStrings(zip)
            val styles = parseStyles(zip, themeColors)

            val sheetsNode = workbookDoc.documentElement.firstChildElement("sheets")
            val sheetElements = sheetsNode?.childElements("sheet").orEmpty()
            val sheets = mutableListOf<SheetData>()

            for ((idx, sheetEl) in sheetElements.withIndex()) {
                val name = sheetEl.attr("name") ?: "Sheet${idx + 1}"
                val rid = sheetEl.relAttr("id") ?: sheetEl.attr("id")
                val target = rid?.let { rels[it]?.first } ?: "worksheets/sheet${idx + 1}.xml"
                val sheetPath = OfficeXmlUtils.resolveRelativePath("xl", target)
                val sheetDoc = OfficeXmlUtils.parseXmlEntry(zip, sheetPath) ?: continue
                sheets.add(parseWorksheet(name, sheetDoc.documentElement, sharedStrings, styles))
            }

            if (sheets.isEmpty()) {
                throw IllegalStateException(AppStrings.get(R.string.err_xlsx_empty))
            }

            val totalRows = sheets.sumOf { it.rows.size }
            return ParsedDocument.Spreadsheet(
                sheets = sheets,
                subtitle = AppStrings.get(R.string.office_sub_xlsx, sheets.size, totalRows),
            )
        }
    }

    private fun parseThemeColors(zip: ZipFile): List<Int> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "xl/theme/theme1.xml") ?: return DEFAULT_THEME_COLORS
        val clrScheme = doc.documentElement.descendantElements("clrScheme").firstOrNull() ?: return DEFAULT_THEME_COLORS
        fun readColor(tag: String, fallback: Int): Int {
            val el = clrScheme.firstChildElement(tag) ?: return fallback
            val srgb = el.firstChildElement("srgbClr")?.attr("val")
            val sys = el.firstChildElement("sysClr")?.attr("lastClr")
            return OfficeXmlUtils.parseHexColorArgb(srgb ?: sys) ?: fallback
        }
        return listOf(
            readColor("lt1", DEFAULT_THEME_COLORS[0]),
            readColor("dk1", DEFAULT_THEME_COLORS[1]),
            readColor("lt2", DEFAULT_THEME_COLORS[2]),
            readColor("dk2", DEFAULT_THEME_COLORS[3]),
            readColor("accent1", DEFAULT_THEME_COLORS[4]),
            readColor("accent2", DEFAULT_THEME_COLORS[5]),
            readColor("accent3", DEFAULT_THEME_COLORS[6]),
            readColor("accent4", DEFAULT_THEME_COLORS[7]),
            readColor("accent5", DEFAULT_THEME_COLORS[8]),
            readColor("accent6", DEFAULT_THEME_COLORS[9]),
        )
    }

    private fun resolveColor(el: Element?, themeColors: List<Int>): Int? {
        if (el == null) return null
        val rgb = el.attr("rgb")
        val themeIdx = el.attr("theme")?.toIntOrNull()
        val tint = el.attr("tint")?.toDoubleOrNull() ?: 0.0
        val base = when {
            rgb != null -> OfficeXmlUtils.parseHexColorArgb(rgb)
            themeIdx != null && themeIdx in themeColors.indices -> themeColors[themeIdx]
            else -> null
        } ?: return null
        return if (tint != 0.0) OfficeXmlUtils.applyTint(base, tint) else base
    }

    private fun parseSharedStrings(zip: ZipFile): List<String> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "xl/sharedStrings.xml") ?: return emptyList()
        val result = mutableListOf<String>()
        for (si in doc.documentElement.childElements("si")) {
            val sb = StringBuilder()
            for (t in si.descendantElements("t")) {
                val parent = t.parentNode as? Element
                if (parent?.localNameCompat() == "rPh") continue // skip phonetic furigana guides
                sb.append(t.textContent ?: "")
            }
            result.add(sb.toString())
        }
        return result
    }

    private fun parseStyles(zip: ZipFile, themeColors: List<Int>): List<CellStyleInfo> {
        val doc = OfficeXmlUtils.parseXmlEntry(zip, "xl/styles.xml") ?: return emptyList()
        val root = doc.documentElement

        val customFormats = mutableMapOf<Int, String>()
        root.firstChildElement("numFmts")?.childElements("numFmt")?.forEach { el ->
            val id = el.attr("numFmtId")?.toIntOrNull()
            val code = el.attr("formatCode")
            if (id != null && code != null) customFormats[id] = code
        }

        val fonts = root.firstChildElement("fonts")?.childElements("font")?.map { fontEl ->
            val bold = fontEl.firstChildElement("b")?.let { b ->
                b.attr("val") != "0" && b.attr("val") != "false"
            } ?: false
            val color = resolveColor(fontEl.firstChildElement("color"), themeColors)
            bold to color
        }.orEmpty()

        val fills = root.firstChildElement("fills")?.childElements("fill")?.map { fillEl ->
            val pattern = fillEl.firstChildElement("patternFill") ?: return@map null
            val patternType = pattern.attr("patternType") ?: "none"
            if (patternType == "none") return@map null
            resolveColor(pattern.firstChildElement("fgColor"), themeColors)
        }.orEmpty()

        val cellXfs = root.firstChildElement("cellXfs")?.childElements("xf").orEmpty()
        return cellXfs.map { xf ->
            val numFmtId = xf.attr("numFmtId")?.toIntOrNull() ?: 0
            val fontIdx = xf.attr("fontId")?.toIntOrNull() ?: -1
            val fillIdx = xf.attr("fillId")?.toIntOrNull() ?: -1
            val font = fonts.getOrNull(fontIdx)
            val fill = fills.getOrNull(fillIdx)
            CellStyleInfo(
                numFmtId = numFmtId,
                formatCode = customFormats[numFmtId],
                bold = font?.first ?: false,
                textColorArgb = font?.second,
                fillColorArgb = fill,
            )
        }
    }

    private fun parseWorksheet(
        name: String,
        root: Element,
        sharedStrings: List<String>,
        styles: List<CellStyleInfo>,
    ): SheetData {
        val sparseRows = linkedMapOf<Int, MutableMap<Int, SheetCell>>()
        var maxCol = 0
        var maxRow = 0
        var truncated = false

        val colsEl = root.firstChildElement("cols")
        val widthByCol = mutableMapOf<Int, Float>()
        colsEl?.childElements("col")?.forEach { colEl ->
            val first = colEl.attr("min")?.toIntOrNull() ?: 1
            if (first !in 1..MAX_SHEET_COLS) return@forEach
            val minC = first - 1
            val maxC = (colEl.attr("max")?.toIntOrNull() ?: first).coerceIn(0, MAX_SHEET_COLS) - 1
            val widthChars = colEl.attr("width")?.toFloatOrNull() ?: return@forEach
            val widthDp = (widthChars * 8.2f + 16f).coerceIn(56f, 260f)
            for (c in minC..minOf(maxC, MAX_SHEET_COLS - 1)) {
                widthByCol[c] = widthDp
            }
        }

        val sheetDataEl = root.firstChildElement("sheetData")
        val rowElements = sheetDataEl?.childElements("row").orEmpty()
        for ((fallbackRowIdx, rowEl) in rowElements.withIndex()) {
            val rowIdx = (rowEl.attr("r")?.toIntOrNull()?.minus(1)) ?: fallbackRowIdx
            if (rowIdx !in 0 until MAX_SHEET_ROWS) {
                truncated = true
                break
            }
            val rowMap = sparseRows.getOrPut(rowIdx) { mutableMapOf() }
            var fallbackCol = 0
            for (cellEl in rowEl.childElements("c")) {
                val ref = cellEl.attr("r")
                val parsedRef = ref?.let(OfficeXmlUtils::parseCellRef)
                val colIdx = parsedRef?.second ?: fallbackCol
                fallbackCol = colIdx + 1
                if (colIdx >= MAX_SHEET_COLS) {
                    truncated = true
                    continue
                }
                val cellType = cellEl.attr("t") ?: ""
                val styleIdx = cellEl.attr("s")?.toIntOrNull() ?: -1
                val style = styles.getOrNull(styleIdx)
                val formula = cellEl.firstChildElement("f")?.textContent?.takeIf { it.isNotBlank() }?.let { "=$it" }
                val rawValue = cellEl.firstChildElement("v")?.textContent ?: ""

                var isNumeric = false
                val text = when (cellType) {
                    "s" -> {
                        val sIdx = rawValue.toIntOrNull()
                        if (sIdx != null && sIdx in sharedStrings.indices) sharedStrings[sIdx] else ""
                    }
                    "inlineStr" -> {
                        val isEl = cellEl.firstChildElement("is")
                        isEl?.descendantElements("t")?.joinToString("") { it.textContent ?: "" }.orEmpty()
                    }
                    "b" -> if (rawValue == "1" || rawValue.equals("true", true)) "TRUE" else "FALSE"
                    "str", "e" -> rawValue
                    else -> {
                        if (rawValue.isEmpty()) {
                            formula.orEmpty()
                        } else {
                            isNumeric = true
                            OfficeXmlUtils.formatExcelNumber(
                                rawValue,
                                numFmtId = style?.numFmtId ?: 0,
                                formatCode = style?.formatCode,
                            )
                        }
                    }
                }

                if (text.isNotEmpty() || style?.fillColorArgb != null || formula != null) {
                    rowMap[colIdx] = SheetCell(
                        text = text,
                        isNumeric = isNumeric && !OfficeXmlUtils.isDateNumFmt(style?.numFmtId ?: 0, style?.formatCode),
                        bold = style?.bold ?: false,
                        backgroundArgb = style?.fillColorArgb,
                        textColorArgb = style?.textColorArgb,
                        formula = formula,
                    )
                    if (colIdx + 1 > maxCol) maxCol = colIdx + 1
                    if (rowIdx + 1 > maxRow) maxRow = rowIdx + 1
                }
            }
        }

        val mergedCells = root.firstChildElement("mergeCells")?.childElements("mergeCell")?.mapNotNull { el ->
            val ref = el.attr("ref") ?: return@mapNotNull null
            val parts = ref.split(":")
            if (parts.size != 2) return@mapNotNull null
            val s = OfficeXmlUtils.parseCellRef(parts[0]) ?: return@mapNotNull null
            val e = OfficeXmlUtils.parseCellRef(parts[1]) ?: return@mapNotNull null
            if (minOf(s.first, e.first) >= MAX_SHEET_ROWS || minOf(s.second, e.second) >= MAX_SHEET_COLS) return@mapNotNull null
            MergedCellRange(
                s.first.coerceAtMost(MAX_SHEET_ROWS - 1), s.second.coerceAtMost(MAX_SHEET_COLS - 1),
                e.first.coerceAtMost(MAX_SHEET_ROWS - 1), e.second.coerceAtMost(MAX_SHEET_COLS - 1),
            )
        }.orEmpty()

        val finalRowCount = maxRow.coerceAtMost(MAX_SHEET_ROWS)
        val finalColCount = maxCol.coerceAtLeast(1).coerceAtMost(MAX_SHEET_COLS)
        val emptyCell = SheetCell("")
        val denseRows = (0 until finalRowCount).map { r ->
            val rowMap = sparseRows[r]
            if (rowMap == null) {
                List(finalColCount) { emptyCell }
            } else {
                List(finalColCount) { c -> rowMap[c] ?: emptyCell }
            }
        }

        // Compute adaptive default column widths from sample rows if not declared in XML
        val widths = (0 until finalColCount).map { c ->
            widthByCol[c] ?: run {
                var maxLen = 4
                val sampleLimit = minOf(denseRows.size, 80)
                for (r in 0 until sampleLimit) {
                    val len = denseRows[r][c].text.length
                    if (len > maxLen) maxLen = len
                }
                (maxLen * 9.5f + 22f).coerceIn(72f, 220f).roundToInt().toFloat()
            }
        }

        return SheetData(
            name = name,
            rows = denseRows,
            columnCount = finalColCount,
            mergedCells = mergedCells,
            colWidthsDp = widths,
            truncated = truncated,
        )
    }
}

internal object CsvParser {

    fun parse(file: File, isTsv: Boolean = false): ParsedDocument.Spreadsheet {
        val bytes = file.inputStream().use { input ->
            val max = 16 * 1024 * 1024
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(chunk)
                if (n <= 0) break
                total += n
                if (total > max) break
                buf.write(chunk, 0, n)
            }
            buf.toByteArray()
        }
        val text = OfficeXmlUtils.decodeTextWithFallback(bytes)
        val delimiter = if (isTsv) '\t' else detectDelimiter(text)
        val parsed = parseDelimited(text, delimiter)
        val colCount = parsed.first.maxOfOrNull { it.size }?.coerceAtLeast(1)?.coerceAtMost(MAX_SHEET_COLS) ?: 1
        val normalized = parsed.first.mapIndexed { rowIdx, row ->
            List(colCount) { colIdx ->
                val v = row.getOrElse(colIdx) { "" }
                val numeric = v.isNotEmpty() && v.replace(",", "").toDoubleOrNull() != null
                SheetCell(text = v, isNumeric = numeric, bold = rowIdx == 0)
            }
        }
        val widths = (0 until colCount).map { c ->
            var maxLen = 4
            for (r in 0 until minOf(normalized.size, 80)) {
                maxLen = maxOf(maxLen, normalized[r][c].text.length)
            }
            (maxLen * 9.5f + 22f).coerceIn(72f, 220f)
        }
        val label = if (isTsv) "TSV" else "CSV"
        return ParsedDocument.Spreadsheet(
            sheets = listOf(
                SheetData(
                    name = file.nameWithoutExtension.ifBlank { label },
                    rows = normalized,
                    columnCount = colCount,
                    colWidthsDp = widths,
                    truncated = parsed.second,
                ),
            ),
            subtitle = AppStrings.get(R.string.office_sub_csv, label, normalized.size, colCount),
        )
    }

    private fun detectDelimiter(text: String): Char {
        val sample = text.lineSequence().take(5).joinToString("\n")
        val commas = sample.count { it == ',' }
        val semis = sample.count { it == ';' }
        val tabs = sample.count { it == '\t' }
        return when {
            tabs > commas && tabs > semis -> '\t'
            semis > commas -> ';'
            else -> ','
        }
    }

    internal fun parseDelimited(text: String, delimiter: Char): Pair<List<List<String>>, Boolean> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var truncated = false
        var i = 0

        fun finishRow() {
            currentRow.add(field.toString())
            field.clear()
            if (currentRow.size > 1 || currentRow.firstOrNull()?.isNotEmpty() == true) {
                rows.add(
                    if (currentRow.size > MAX_SHEET_COLS) {
                        truncated = true
                        currentRow.take(MAX_SHEET_COLS)
                    } else {
                        currentRow
                    },
                )
            }
            currentRow = mutableListOf()
        }

        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> if (field.isEmpty()) inQuotes = true else field.append(ch)
                    delimiter -> {
                        currentRow.add(field.toString())
                        field.clear()
                    }
                    '\r' -> {
                        finishRow()
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        if (rows.size >= MAX_SHEET_ROWS) {
                            truncated = true
                            break
                        }
                    }
                    '\n' -> {
                        finishRow()
                        if (rows.size >= MAX_SHEET_ROWS) {
                            truncated = true
                            break
                        }
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (!truncated && (field.isNotEmpty() || currentRow.isNotEmpty())) {
            finishRow()
        }
        return rows to truncated
    }
}
