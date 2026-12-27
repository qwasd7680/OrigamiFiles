package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_COLS
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_ROWS
import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.boolChild
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.descendantElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import com.origami.files.data.office.OfficeXmlUtils.localNameCompat
import com.origami.files.data.office.OfficeXmlUtils.relAttr
import com.origami.files.i18n.AppStrings
import org.w3c.dom.Element
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

internal object XlsxParser {
    private const val MAX_CELL_CHARS = 32_767

    private data class CellStyleInfo(
        val numFmtId: Int = 0,
        val formatCode: String? = null,
        val isDate: Boolean = false,
        val bold: Boolean = false,
        val textColorArgb: Int? = null,
        val fillColorArgb: Int? = null,
    )

    private val THEME_KEYS = listOf(
        "lt1",
        "dk1",
        "lt2",
        "dk2",
        "accent1",
        "accent2",
        "accent3",
        "accent4",
        "accent5",
        "accent6",
    )
    private val DEFAULT_THEME_MAP = mapOf(
        "lt1" to 0xFFFFFFFF.toInt(),
        "dk1" to 0xFF000000.toInt(),
        "lt2" to 0xFFE7E6E6.toInt(),
        "dk2" to 0xFF44546A.toInt(),
        "accent1" to 0xFF4472C4.toInt(),
        "accent2" to 0xFFED7D31.toInt(),
        "accent3" to 0xFFA5A5A5.toInt(),
        "accent4" to 0xFFFFC000.toInt(),
        "accent5" to 0xFF5B9BD5.toInt(),
        "accent6" to 0xFF70AD47.toInt(),
    )

    fun parse(file: File): ParsedDocument.Spreadsheet = ZipFile(file).use { zip ->
        val wbDoc = OfficeXmlUtils.parseXmlEntry(zip, "xl/workbook.xml")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_xlsx_invalid))
        val rels = OfficeXmlUtils.parseRels(zip, "xl/_rels/workbook.xml.rels")
        val themeMap = OfficeXmlUtils.parseThemeColorMap(zip, "xl/theme/theme1.xml", DEFAULT_THEME_MAP)
        val themeColors = THEME_KEYS.map(themeMap::getValue)
        val sharedStrings = parseSharedStrings(zip)
        val styles = parseStyles(zip, themeColors)
        val sheets = wbDoc.documentElement.firstChildElement("sheets")?.childElements("sheet").orEmpty()
            .mapIndexedNotNull { idx, el ->
                val target = (el.relAttr("id") ?: el.attr("id"))?.let { rels[it]?.first }
                    ?: "worksheets/sheet${idx + 1}.xml"
                parseWorksheetStreaming(
                    zip = zip,
                    entryPath = OfficeXmlUtils.resolveRelativePath("xl", target),
                    name = el.attr("name") ?: "Sheet${idx + 1}",
                    sharedStrings = sharedStrings,
                    styles = styles,
                )
            }
        if (sheets.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_xlsx_empty))
        ParsedDocument.Spreadsheet(
            sheets = sheets,
            subtitle = AppStrings.get(R.string.office_sub_xlsx, sheets.size, sheets.sumOf { it.rows.size }),
        )
    }

    private fun resolveColor(el: Element?, themeColors: List<Int>): Int? {
        if (el == null) return null
        val base = el.attr("rgb")?.let(OfficeXmlUtils::parseHexColorArgb)
            ?: el.attr("theme")?.toIntOrNull()?.takeIf { it in themeColors.indices }?.let { themeColors[it] }
            ?: return null
        val tint = el.attr("tint")?.toDoubleOrNull() ?: 0.0
        return if (tint != 0.0) OfficeXmlUtils.applyTint(base, tint) else base
    }

    private fun parseSharedStrings(zip: ZipFile): List<String> = OfficeXmlUtils.parseXmlEntry(zip, "xl/sharedStrings.xml")
        ?.documentElement?.childElements("si")?.map { si ->
            buildString {
                for (run in si.descendantElements("t")) {
                    if ((run.parentNode as? Element)?.localNameCompat() == "rPh") continue
                    val text = run.textContent.orEmpty()
                    check(text.length <= MAX_CELL_CHARS - length) { AppStrings.get(R.string.err_office_too_large) }
                    append(text)
                }
            }
        }.orEmpty()

    private fun parseStyles(zip: ZipFile, themeColors: List<Int>): List<CellStyleInfo> {
        val root = OfficeXmlUtils.parseXmlEntry(zip, "xl/styles.xml")?.documentElement ?: return emptyList()
        val customFmts = buildMap {
            root.firstChildElement("numFmts")?.childElements("numFmt")?.forEach { el ->
                val id = el.attr("numFmtId")?.toIntOrNull()
                val code = el.attr("formatCode")
                if (id != null && code != null) put(id, code)
            }
        }
        val fonts = root.firstChildElement("fonts")?.childElements("font")?.map {
            (it.boolChild("b") ?: false) to resolveColor(it.firstChildElement("color"), themeColors)
        }.orEmpty()
        val fills = root.firstChildElement("fills")?.childElements("fill")?.map {
            val p = it.firstChildElement("patternFill") ?: return@map null
            if ((p.attr("patternType") ?: "none") == "none") {
                null
            } else {
                resolveColor(p.firstChildElement("fgColor"), themeColors)
            }
        }.orEmpty()
        return root.firstChildElement("cellXfs")?.childElements("xf").orEmpty().map { xf ->
            val fmtId = xf.attr("numFmtId")?.toIntOrNull() ?: 0
            val code = customFmts[fmtId]
            val font = fonts.getOrNull(xf.attr("fontId")?.toIntOrNull() ?: -1)
            val fill = fills.getOrNull(xf.attr("fillId")?.toIntOrNull() ?: -1)
            CellStyleInfo(
                numFmtId = fmtId,
                formatCode = code,
                isDate = OfficeXmlUtils.isDateNumFmt(fmtId, code),
                bold = font?.first ?: false,
                textColorArgb = font?.second,
                fillColorArgb = fill,
            )
        }
    }

    // Count decompressed bytes, including rows outside the preview. Never trust ZIP metadata alone.
    private class WorksheetInput(private val source: InputStream) : InputStream() {
        private var remaining = OfficeXmlUtils.MAX_XML_BYTES

        private fun consume(count: Int) {
            check(count <= remaining) { AppStrings.get(R.string.err_office_too_large) }
            remaining -= count
        }

        override fun read(): Int = source.read().also { if (it >= 0) consume(1) }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            source.read(buffer, offset, minOf(length, remaining + 1)).also { if (it > 0) consume(it) }
    }

    private fun parseWorksheetStreaming(
        zip: ZipFile,
        entryPath: String,
        name: String,
        sharedStrings: List<String>,
        styles: List<CellStyleInfo>,
    ): SheetData? {
        val entry = zip.getEntry(entryPath)
            ?: zip.entries().asSequence().firstOrNull { it.name.equals(entryPath, true) }
            ?: return null
        check(entry.size <= OfficeXmlUtils.MAX_XML_BYTES) { AppStrings.get(R.string.err_office_too_large) }
        val sparse = linkedMapOf<Int, MutableMap<Int, SheetCell>>()
        val widthByCol = mutableMapOf<Int, Float>()
        val merged = mutableListOf<MergedCellRange>()
        var maxCol = 0
        var maxRow = 0
        var truncated = false

        val handler = object : DefaultHandler() {
            var rowIdx = -1
            var nextRow = 0
            var rowMap: MutableMap<Int, SheetCell>? = null
            var inCell = false
            var nextCol = 0
            var colIdx = 0
            var cellType = ""
            var styleIdx = -1
            var inInline = false
            var inPhonetic = false
            var capture: StringBuilder? = null
            val fBuf = StringBuilder()
            val vBuf = StringBuilder()
            val iBuf = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
                when (qName.substringAfter(':')) {
                    "col" -> {
                        val first = attrs.getValue("min")?.toIntOrNull() ?: 1
                        val wChars = attrs.getValue("width")?.toFloatOrNull() ?: return
                        if (first !in 1..MAX_SHEET_COLS) return
                        val maxC = (attrs.getValue("max")?.toIntOrNull() ?: first).coerceIn(0, MAX_SHEET_COLS) - 1
                        val wDp = (wChars * 8.2f + 16f).coerceIn(56f, 260f)
                        for (c in (first - 1)..minOf(maxC, MAX_SHEET_COLS - 1)) widthByCol[c] = wDp
                    }
                    "row" -> {
                        rowIdx = attrs.getValue("r")?.toIntOrNull()?.minus(1) ?: nextRow
                        nextRow = rowIdx + 1
                        nextCol = 0
                        // mergeCells follows sheetData, so skip excess rows without stopping SAX.
                        rowMap = if (rowIdx in 0 until MAX_SHEET_ROWS) {
                            sparse.getOrPut(rowIdx) { mutableMapOf() }
                        } else {
                            truncated = true
                            null
                        }
                    }
                    "c" -> if (rowMap != null) {
                        inCell = true
                        colIdx = attrs.getValue("r")?.let(OfficeXmlUtils::parseCellRef)?.second ?: nextCol
                        nextCol = colIdx + 1
                        if (colIdx >= MAX_SHEET_COLS) {
                            truncated = true
                            inCell = false
                            return
                        }
                        cellType = attrs.getValue("t") ?: ""
                        styleIdx = attrs.getValue("s")?.toIntOrNull() ?: -1
                        fBuf.setLength(0)
                        vBuf.setLength(0)
                        iBuf.setLength(0)
                    }
                    "f" -> if (inCell) capture = fBuf
                    "v" -> if (inCell) capture = vBuf
                    "is" -> if (inCell) inInline = true
                    "rPh" -> if (inInline) inPhonetic = true
                    "t" -> if (inInline && !inPhonetic) capture = iBuf
                    "mergeCell" -> {
                        val parts = (attrs.getValue("ref") ?: return).split(":")
                        if (parts.size != 2) return
                        val s = OfficeXmlUtils.parseCellRef(parts[0]) ?: return
                        val e = OfficeXmlUtils.parseCellRef(parts[1]) ?: return
                        if (minOf(s.first, e.first) < MAX_SHEET_ROWS && minOf(s.second, e.second) < MAX_SHEET_COLS) {
                            merged.add(
                                MergedCellRange(
                                    startRow = s.first.coerceAtMost(MAX_SHEET_ROWS - 1),
                                    startCol = s.second.coerceAtMost(MAX_SHEET_COLS - 1),
                                    endRow = e.first.coerceAtMost(MAX_SHEET_ROWS - 1),
                                    endCol = e.second.coerceAtMost(MAX_SHEET_COLS - 1),
                                ),
                            )
                        }
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                val buffer = capture ?: return
                check(length <= MAX_CELL_CHARS - buffer.length) { AppStrings.get(R.string.err_office_too_large) }
                buffer.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                when (qName.substringAfter(':')) {
                    "f", "v", "t" -> capture = null
                    "rPh" -> inPhonetic = false
                    "is" -> inInline = false
                    "row" -> rowMap = null
                    "c" -> if (inCell) {
                        inCell = false
                        val st = styles.getOrNull(styleIdx)
                        val formula = if (fBuf.isNotBlank()) "=$fBuf" else null
                        val raw = vBuf.toString()
                        var isNum = false
                        val text = when (cellType) {
                            "s" -> raw.toIntOrNull()?.takeIf { it in sharedStrings.indices }
                                ?.let(sharedStrings::get).orEmpty()
                            "inlineStr" -> iBuf.toString()
                            "b" -> if (raw == "1" || raw.equals("true", true)) "TRUE" else "FALSE"
                            "str", "e" -> raw
                            else -> if (raw.isEmpty()) {
                                formula.orEmpty()
                            } else {
                                isNum = true
                                OfficeXmlUtils.formatExcelNumber(
                                    raw = raw,
                                    numFmtId = st?.numFmtId ?: 0,
                                    formatCode = st?.formatCode,
                                    knownDate = st?.isDate ?: false,
                                )
                            }
                        }
                        if (text.isNotEmpty() || st?.fillColorArgb != null || formula != null) {
                            rowMap?.put(
                                colIdx,
                                SheetCell(
                                    text = text,
                                    isNumeric = isNum && !(st?.isDate ?: false),
                                    bold = st?.bold ?: false,
                                    backgroundArgb = st?.fillColorArgb,
                                    textColorArgb = st?.textColorArgb,
                                    formula = formula,
                                ),
                            )
                            if (colIdx + 1 > maxCol) maxCol = colIdx + 1
                            if (rowIdx + 1 > maxRow) maxRow = rowIdx + 1
                        }
                    }
                }
            }
        }
        zip.getInputStream(entry).use { input ->
            OfficeXmlUtils.hardenSaxFactory().newSAXParser()
                .parse(WorksheetInput(input).buffered(32 * 1024), handler)
        }
        val cols = maxCol.coerceAtLeast(1).coerceAtMost(MAX_SHEET_COLS)
        val dense = OfficeXmlUtils.buildDenseRows(
            sparseRows = sparse,
            rowCount = maxRow.coerceAtMost(MAX_SHEET_ROWS),
            colCount = cols,
        )
        return SheetData(
            name = name,
            rows = dense,
            columnCount = cols,
            mergedCells = merged,
            colWidthsDp = OfficeXmlUtils.estimateColumnWidths(
                rows = dense,
                colCount = cols,
                overrides = widthByCol,
                round = true,
            ),
            truncated = truncated,
        )
    }
}

internal object CsvParser {
    fun parse(file: File, isTsv: Boolean = false): ParsedDocument.Spreadsheet {
        val text = OfficeXmlUtils.decodeTextWithFallback(
            file.inputStream().use { OfficeXmlUtils.readStreamBounded(it, 16 * 1024 * 1024) },
        )
        val (rawRows, truncated) = parseDelimited(text, if (isTsv) '\t' else detectDelimiter(text))
        val colCount = rawRows.maxOfOrNull { it.size }?.coerceAtLeast(1)?.coerceAtMost(MAX_SHEET_COLS) ?: 1
        val norm = rawRows.mapIndexed { rIdx, row ->
            List(colCount) { c ->
                val v = row.getOrElse(c) { "" }
                SheetCell(
                    text = v,
                    isNumeric = v.isNotEmpty() && v.replace(",", "").toDoubleOrNull() != null,
                    bold = rIdx == 0,
                )
            }
        }
        val label = if (isTsv) "TSV" else "CSV"
        val sheet = SheetData(
            name = file.nameWithoutExtension.ifBlank { label },
            rows = norm,
            columnCount = colCount,
            colWidthsDp = OfficeXmlUtils.estimateColumnWidths(rows = norm, colCount = colCount),
            truncated = truncated,
        )
        return ParsedDocument.Spreadsheet(
            sheets = listOf(sheet),
            subtitle = AppStrings.get(R.string.office_sub_csv, label, norm.size, colCount),
        )
    }

    private fun detectDelimiter(text: String): Char {
        val s = text.lineSequence().take(5).joinToString("\n")
        val commas = s.count { it == ',' }
        val semis = s.count { it == ';' }
        val tabs = s.count { it == '\t' }
        return when {
            tabs > commas && tabs > semis -> '\t'
            semis > commas -> ';'
            else -> ','
        }
    }

    internal fun parseDelimited(text: String, delimiter: Char): Pair<List<List<String>>, Boolean> {
        val rows = mutableListOf<List<String>>()
        var cur = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var truncated = false
        var i = 0

        fun finishRow() {
            cur.add(field.toString())
            field.clear()
            if (cur.size > 1 || cur.firstOrNull()?.isNotEmpty() == true) {
                if (cur.size > MAX_SHEET_COLS) {
                    truncated = true
                    rows.add(cur.take(MAX_SHEET_COLS))
                } else {
                    rows.add(cur)
                }
            }
            cur = mutableListOf()
        }

        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    }
                    inQuotes = false
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> if (field.isEmpty()) inQuotes = true else field.append(ch)
                    delimiter -> {
                        cur.add(field.toString())
                        field.clear()
                    }
                    '\r', '\n' -> {
                        finishRow()
                        if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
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
        if (!truncated && (field.isNotEmpty() || cur.isNotEmpty())) finishRow()
        return rows to truncated
    }
}
