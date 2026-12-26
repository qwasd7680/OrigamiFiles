package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_COLS
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_ROWS
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow

/**
 * Compact pure-Kotlin OLE2 Compound File Binary Format (CFBF) reader for legacy
 * Office 97-2003 documents (.xls BIFF8, .doc text fallback, .ppt text atoms).
 */
internal object LegacyOleParser {
    private val CFBF_SIGNATURE = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte(),
    )
    private const val END_OF_CHAIN = -2
    private const val MAX_FILE_BYTES = 32 * 1024 * 1024
    private const val MAX_STREAM_BYTES = 20 * 1024 * 1024

    fun isOle2(header: ByteArray): Boolean =
        header.size >= 8 && CFBF_SIGNATURE.indices.all { header[it] == CFBF_SIGNATURE[it] }

    private data class DirEntry(
        val name: String,
        val type: Int, // 1=storage, 2=stream, 5=root
        val startSector: Int,
        val size: Long,
    )

    private class OleFile(private val data: ByteArray) {
        private val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        private val sectorSize: Int
        private val miniSectorSize: Int
        private val miniCutoff: Int
        private val fat: IntArray
        private val entries: List<DirEntry>
        private val miniFat: IntArray
        private val miniStream: ByteArray

        init {
            require(isOle2(data) && data.size >= 512) { AppStrings.get(R.string.err_ole_invalid) }
            val sectorShift = buf.getShort(30).toInt() and 0xFFFF
            val miniShift = buf.getShort(32).toInt() and 0xFFFF
            require(sectorShift == 9 || sectorShift == 12) { AppStrings.get(R.string.err_ole_invalid) }
            sectorSize = 1 shl sectorShift
            miniSectorSize = 1 shl miniShift.coerceIn(4, 12)
            val fatSectorCount = buf.getInt(44)
            val firstDirSector = buf.getInt(48)
            miniCutoff = buf.getInt(56).takeIf { it > 0 } ?: 4096
            val firstMiniFatSector = buf.getInt(60)
            val firstDifatSector = buf.getInt(68)
            val difatSectorCount = buf.getInt(72)

            val physicalSectors = data.size / sectorSize - 1
            require(fatSectorCount in 0..physicalSectors && difatSectorCount in 0..physicalSectors) {
                AppStrings.get(R.string.err_ole_invalid)
            }
            val fatSectors = linkedSetOf<Int>()
            val seenDifat = hashSetOf<Int>()
            for (i in 0 until 109) {
                val s = buf.getInt(76 + i * 4)
                if (s in 0 until physicalSectors && fatSectors.size < fatSectorCount) fatSectors.add(s)
            }
            var curDifat = firstDifatSector
            var difatVisited = 0
            while (curDifat >= 0 && difatVisited < difatSectorCount && fatSectors.size < fatSectorCount) {
                require(curDifat < physicalSectors && seenDifat.add(curDifat)) { AppStrings.get(R.string.err_ole_invalid) }
                val off = sectorOffset(curDifat)
                if (off < 0 || off + sectorSize > data.size) break
                val entriesPerSector = (sectorSize / 4) - 1
                for (i in 0 until entriesPerSector) {
                    val s = buf.getInt(off + i * 4)
                    if (s in 0 until physicalSectors && fatSectors.size < fatSectorCount) fatSectors.add(s)
                }
                curDifat = buf.getInt(off + entriesPerSector * 4)
                difatVisited++
            }

            fat = IntArray(physicalSectors) { END_OF_CHAIN }
            var next = 0
            for (fs in fatSectors) {
                val off = sectorOffset(fs)
                val count = minOf(physicalSectors - next, sectorSize / 4)
                for (i in 0 until count) fat[next++] = buf.getInt(off + i * 4)
                if (next == physicalSectors) break
            }

            val dirBytes = readChain(firstDirSector, MAX_STREAM_BYTES)
            val dirList = mutableListOf<DirEntry>()
            val dirBuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
            var dOff = 0
            while (dOff + 128 <= dirBytes.size) {
                val nameLen = (dirBuf.getShort(dOff + 64).toInt() and 0xFFFF).coerceIn(0, 64)
                val name = if (nameLen >= 2) {
                    String(dirBytes, dOff, nameLen - 2, Charsets.UTF_16LE)
                } else ""
                val type = dirBytes[dOff + 66].toInt() and 0xFF
                val startSector = dirBuf.getInt(dOff + 116)
                val size = if (sectorSize == 512) {
                    dirBuf.getInt(dOff + 120).toLong() and 0xFFFFFFFFL
                } else {
                    dirBuf.getLong(dOff + 120).coerceAtLeast(0L)
                }
                dirList.add(DirEntry(name, type, startSector, size))
                dOff += 128
            }
            entries = dirList

            val miniFatBytes = if (firstMiniFatSector >= 0) readChain(firstMiniFatSector, 2 * 1024 * 1024) else ByteArray(0)
            val miniFatBuf = ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN)
            miniFat = IntArray(miniFatBytes.size / 4) { i -> miniFatBuf.getInt(i * 4) }

            val rootEntry = entries.firstOrNull { it.type == 5 }
            miniStream = if (rootEntry != null && rootEntry.startSector >= 0) {
                readChain(rootEntry.startSector, minOf(rootEntry.size, MAX_STREAM_BYTES.toLong()).toInt())
            } else ByteArray(0)
        }

        private fun sectorOffset(sector: Int): Int {
            val pos = (sector.toLong() + 1L) * sectorSize.toLong()
            return if (pos in 0L..Int.MAX_VALUE.toLong()) pos.toInt() else -1
        }

        private fun readChain(startSector: Int, maxBytes: Int): ByteArray {
            if (startSector < 0) return ByteArray(0)
            val out = ByteArrayOutputStream()
            val visited = BooleanArray(fat.size)
            var sector = startSector
            while (sector >= 0 && sector != END_OF_CHAIN && out.size() < maxBytes) {
                if (sector !in fat.indices || visited[sector]) break
                visited[sector] = true
                val off = sectorOffset(sector)
                if (off < 0 || off >= data.size) break
                val len = minOf(sectorSize, data.size - off, maxBytes - out.size())
                out.write(data, off, len)
                sector = fat[sector]
            }
            return out.toByteArray()
        }

        private fun readMiniChain(startSector: Int, size: Int): ByteArray {
            if (startSector < 0 || size <= 0) return ByteArray(0)
            val out = ByteArrayOutputStream(minOf(size, MAX_STREAM_BYTES))
            val visited = BooleanArray(miniFat.size)
            var sector = startSector
            while (sector >= 0 && sector != END_OF_CHAIN && out.size() < size) {
                if (sector !in miniFat.indices || visited[sector]) break
                visited[sector] = true
                val offLong = sector.toLong() * miniSectorSize.toLong()
                if (offLong < 0L || offLong >= miniStream.size.toLong()) break
                val off = offLong.toInt()
                val len = minOf(miniSectorSize, miniStream.size - off, size - out.size())
                out.write(miniStream, off, len)
                sector = miniFat[sector]
            }
            return out.toByteArray()
        }

        fun readStream(vararg candidateNames: String): ByteArray? {
            val entry = entries.firstOrNull { e ->
                e.type == 2 && candidateNames.any { it.equals(e.name, ignoreCase = true) }
            } ?: return null
            val targetSize = minOf(entry.size, MAX_STREAM_BYTES.toLong()).toInt()
            if (targetSize <= 0) return ByteArray(0)
            return if (entry.size < miniCutoff && miniStream.isNotEmpty()) {
                readMiniChain(entry.startSector, targetSize)
            } else {
                val raw = readChain(entry.startSector, targetSize)
                if (raw.size > targetSize) raw.copyOf(targetSize) else raw
            }
        }
    }

    private fun readBoundedFile(file: File): ByteArray {
        require(file.length() <= MAX_FILE_BYTES) { AppStrings.get(R.string.err_ole_too_large) }
        return file.readBytes()
    }

    fun parseXls(file: File): ParsedDocument.Spreadsheet {
        val ole = OleFile(readBoundedFile(file))
        val workbook = ole.readStream("Workbook", "Book")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_xls_corrupt))
        val sheets = parseBiff8(workbook)
        if (sheets.isEmpty()) {
            throw IllegalStateException(AppStrings.get(R.string.err_xls_parse))
        }
        return ParsedDocument.Spreadsheet(
            sheets = sheets,
            subtitle = AppStrings.get(R.string.office_sub_xls, sheets.size, sheets.sumOf { it.rows.size }),
            isLegacyFallback = true,
        )
    }

    private fun parseBiff8(bytes: ByteArray): List<SheetData> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val sheetNames = mutableListOf<String>()
        val sst = mutableListOf<String>()
        val rawRecords = mutableListOf<Triple<Int, Int, Int>>() // (recId, offset, length)

        var pos = 0
        while (pos + 4 <= bytes.size) {
            val id = buf.getShort(pos).toInt() and 0xFFFF
            val len = buf.getShort(pos + 2).toInt() and 0xFFFF
            val dataOff = pos + 4
            if (dataOff + len > bytes.size) break
            rawRecords.add(Triple(id, dataOff, len))
            pos = dataOff + len
        }

        // First pass: collect BOUNDSHEET names & SST
        var i = 0
        while (i < rawRecords.size) {
            val (id, off, len) = rawRecords[i]
            when (id) {
                0x0085 -> { // BOUNDSHEET
                    if (len >= 8) {
                        val nameLen = bytes[off + 6].toInt() and 0xFF
                        val flags = bytes[off + 7].toInt() and 0xFF
                        val isUnicode = (flags and 0x01) != 0
                        val byteCount = if (isUnicode) nameLen * 2 else nameLen
                        if (off + 8 + byteCount <= off + len) {
                            val name = if (isUnicode) {
                                String(bytes, off + 8, byteCount, Charsets.UTF_16LE)
                            } else {
                                String(bytes, off + 8, byteCount, Charsets.ISO_8859_1)
                            }
                            sheetNames.add(name)
                        }
                    }
                }
                0x00FC -> { // SST + following CONTINUE (0x003C)
                    val chunks = mutableListOf(bytes.copyOfRange(off, off + len))
                    var j = i + 1
                    while (j < rawRecords.size && rawRecords[j].first == 0x003C) {
                        val (_, cOff, cLen) = rawRecords[j]
                        chunks.add(bytes.copyOfRange(cOff, cOff + cLen))
                        j++
                    }
                    parseSstChunks(chunks, sst)
                    i = j - 1
                }
            }
            i++
        }

        // Second pass: walk each BOF..EOF worksheet substream
        val sheets = mutableListOf<SheetData>()
        var sheetIdx = -1
        var currentRows: LinkedHashMap<Int, MutableMap<Int, SheetCell>>? = null
        var maxRow = 0
        var maxCol = 0
        var inWorkbookGlobals = true
        var lastFormulaRow = -1
        var lastFormulaCol = -1

        fun flushSheet() {
            val map = currentRows ?: return
            if (map.isEmpty()) {
                currentRows = null
                return
            }
            val rowCount = maxRow.coerceIn(1, MAX_SHEET_ROWS)
            val colCount = maxCol.coerceIn(1, MAX_SHEET_COLS)
            val empty = SheetCell("")
            val rows = (0 until rowCount).map { r ->
                val rm = map[r]
                if (rm == null) List(colCount) { empty } else List(colCount) { c -> rm[c] ?: empty }
            }
            val widths = (0 until colCount).map { c ->
                var maxLen = 4
                for (r in 0 until minOf(rows.size, 60)) maxLen = maxOf(maxLen, rows[r][c].text.length)
                (maxLen * 9.5f + 22f).coerceIn(72f, 220f)
            }
            val name = sheetNames.getOrElse(sheetIdx) { "Sheet${sheets.size + 1}" }
            sheets.add(SheetData(name = name, rows = rows, columnCount = colCount, colWidthsDp = widths))
            currentRows = null
        }

        fun putCell(r: Int, c: Int, text: String, numeric: Boolean = false) {
            if (r !in 0 until MAX_SHEET_ROWS || c !in 0 until MAX_SHEET_COLS || text.isEmpty()) return
            val map = currentRows ?: return
            map.getOrPut(r) { mutableMapOf() }[c] = SheetCell(text = text, isNumeric = numeric)
            if (r + 1 > maxRow) maxRow = r + 1
            if (c + 1 > maxCol) maxCol = c + 1
        }

        var nestedStreams = 0
        for ((id, off, len) in rawRecords) {
            if (nestedStreams > 0) {
                if (id == 0x0809) nestedStreams++
                if (id == 0x000A) nestedStreams--
                continue
            }
            when (id) {
                0x0809 -> { // BOF
                    val type = if (len >= 4) buf.getShort(off + 2).toInt() and 0xFFFF else 0
                    if (currentRows != null && type != 0x0010) {
                        nestedStreams++
                        continue
                    }
                    if (type == 0x0005) {
                        inWorkbookGlobals = true
                    } else if (type == 0x0010) {
                        flushSheet()
                        inWorkbookGlobals = false
                        sheetIdx++
                        currentRows = linkedMapOf()
                        maxRow = 0
                        maxCol = 0
                    }
                }
                0x000A -> { // EOF
                    if (!inWorkbookGlobals) flushSheet()
                }
                0x00FD -> { // LABELSST
                    if (!inWorkbookGlobals && len >= 10) {
                        val r = buf.getShort(off).toInt() and 0xFFFF
                        val c = buf.getShort(off + 2).toInt() and 0xFFFF
                        val sIdx = buf.getInt(off + 6)
                        if (sIdx in sst.indices) putCell(r, c, sst[sIdx])
                    }
                }
                0x0204 -> { // LABEL
                    if (!inWorkbookGlobals && len >= 8) {
                        val r = buf.getShort(off).toInt() and 0xFFFF
                        val c = buf.getShort(off + 2).toInt() and 0xFFFF
                        val slen = buf.getShort(off + 6).toInt() and 0xFFFF
                        if (len >= 9) {
                            val unicode = (bytes[off + 8].toInt() and 0x01) != 0
                            val bc = if (unicode) slen * 2 else slen
                            if (9 + bc <= len) {
                                val text = if (unicode) String(bytes, off + 9, bc, Charsets.UTF_16LE)
                                else String(bytes, off + 9, bc, Charsets.ISO_8859_1)
                                putCell(r, c, text)
                            }
                        }
                    }
                }
                0x0203 -> { // NUMBER
                    if (!inWorkbookGlobals && len >= 14) {
                        val r = buf.getShort(off).toInt() and 0xFFFF
                        val c = buf.getShort(off + 2).toInt() and 0xFFFF
                        val v = buf.getDouble(off + 6)
                        putCell(r, c, OfficeXmlUtils.formatExcelNumber(v.toString()), numeric = true)
                    }
                }
                0x027E -> { // RK
                    if (!inWorkbookGlobals && len >= 10) {
                        val r = buf.getShort(off).toInt() and 0xFFFF
                        val c = buf.getShort(off + 2).toInt() and 0xFFFF
                        val rk = decodeRk(buf.getInt(off + 6))
                        putCell(r, c, OfficeXmlUtils.formatExcelNumber(rk.toString()), numeric = true)
                    }
                }
                0x00BD -> { // MULRK
                    if (!inWorkbookGlobals && len >= 6) {
                        val r = buf.getShort(off).toInt() and 0xFFFF
                        val firstCol = buf.getShort(off + 2).toInt() and 0xFFFF
                        val lastCol = buf.getShort(off + len - 2).toInt() and 0xFFFF
                        var p = off + 4
                        var c = firstCol
                        while (c <= lastCol && p + 6 <= off + len - 2) {
                            val rk = decodeRk(buf.getInt(p + 2))
                            putCell(r, c, OfficeXmlUtils.formatExcelNumber(rk.toString()), numeric = true)
                            p += 6
                            c++
                        }
                    }
                }
                0x0006 -> { // FORMULA
                    if (!inWorkbookGlobals && len >= 14) {
                        val r = buf.getShort(off).toInt() and 0xFFFF
                        val c = buf.getShort(off + 2).toInt() and 0xFFFF
                        lastFormulaRow = r
                        lastFormulaCol = c
                        val marker = buf.getShort(off + 12).toInt() and 0xFFFF
                        if (marker != 0xFFFF) {
                            val v = buf.getDouble(off + 6)
                            putCell(r, c, OfficeXmlUtils.formatExcelNumber(v.toString()), numeric = true)
                        }
                    }
                }
                0x0207 -> { // STRING (formula result)
                    if (!inWorkbookGlobals && len >= 3 && lastFormulaRow >= 0 && lastFormulaCol >= 0) {
                        val slen = buf.getShort(off).toInt() and 0xFFFF
                        val unicode = (bytes[off + 2].toInt() and 0x01) != 0
                        val bc = if (unicode) slen * 2 else slen
                        if (3 + bc <= len) {
                            val text = if (unicode) String(bytes, off + 3, bc, Charsets.UTF_16LE)
                            else String(bytes, off + 3, bc, Charsets.ISO_8859_1)
                            putCell(lastFormulaRow, lastFormulaCol, text)
                        }
                        lastFormulaRow = -1
                        lastFormulaCol = -1
                    }
                }
            }
        }
        flushSheet()
        return sheets
    }

    private fun decodeRk(rk: Int): Double {
        val raw = if ((rk and 0x02) != 0) {
            (rk shr 2).toDouble()
        } else {
            val bits = (rk and 0xFFFFFFFC.toInt()).toLong() shl 32
            Double.fromBits(bits)
        }
        return if ((rk and 0x01) != 0) raw / 100.0 else raw
    }

    private fun parseSstChunks(chunks: List<ByteArray>, out: MutableList<String>) {
        if (chunks.isEmpty() || chunks[0].size < 8) return
        val firstBuf = ByteBuffer.wrap(chunks[0]).order(ByteOrder.LITTLE_ENDIAN)
        val totalUnique = firstBuf.getInt(4).coerceIn(0, 100_000)

        var chunkIdx = 0
        var offset = 8
        var activeUnicode = false

        fun ensureAvailable(continueCharFlag: Boolean = false): Boolean {
            while (offset >= chunks[chunkIdx].size) {
                chunkIdx++
                if (chunkIdx >= chunks.size) return false
                offset = 0
                if (continueCharFlag && chunks[chunkIdx].isNotEmpty()) {
                    activeUnicode = (chunks[chunkIdx][0].toInt() and 0x01) != 0
                    offset = 1
                }
            }
            return true
        }

        fun readByte(): Int? {
            if (!ensureAvailable(false)) return null
            return chunks[chunkIdx][offset++].toInt() and 0xFF
        }

        fun readShort(): Int? {
            val lo = readByte() ?: return null
            val hi = readByte() ?: return null
            return lo or (hi shl 8)
        }

        fun readInt(): Int? {
            val lo = readShort() ?: return null
            val hi = readShort() ?: return null
            return lo or (hi shl 16)
        }

        fun skipBytes(count: Int) {
            var remaining = count
            while (remaining > 0 && ensureAvailable(false)) {
                val avail = chunks[chunkIdx].size - offset
                val step = minOf(remaining, avail)
                offset += step
                remaining -= step
            }
        }

        for (s in 0 until totalUnique) {
            val charCount = readShort() ?: break
            val flags = readByte() ?: break
            activeUnicode = (flags and 0x01) != 0
            val hasExt = (flags and 0x04) != 0
            val hasRich = (flags and 0x08) != 0
            val richRuns = if (hasRich) (readShort() ?: 0) else 0
            val extSize = if (hasExt) (readInt() ?: 0) else 0

            val sb = StringBuilder(charCount.coerceAtMost(256))
            var rem = charCount
            while (rem > 0) {
                if (!ensureAvailable(true)) break
                val charByteLen = if (activeUnicode) 2 else 1
                if (offset + charByteLen <= chunks[chunkIdx].size) {
                    val ch = if (activeUnicode) {
                        val lo = chunks[chunkIdx][offset].toInt() and 0xFF
                        val hi = chunks[chunkIdx][offset + 1].toInt() and 0xFF
                        offset += 2
                        (lo or (hi shl 8)).toChar()
                    } else {
                        (chunks[chunkIdx][offset++].toInt() and 0xFF).toChar()
                    }
                    sb.append(ch)
                    rem--
                } else {
                    offset = chunks[chunkIdx].size
                }
            }
            out.add(sb.toString())
            if (richRuns > 0) skipBytes(richRuns * 4)
            if (extSize > 0) skipBytes(extSize)
        }
    }

    fun parseDoc(file: File): ParsedDocument.Word {
        val ole = OleFile(readBoundedFile(file))
        val wordStream = ole.readStream("WordDocument")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_doc_corrupt))
        val extracted = extractReadableParagraphs(wordStream)
        val blocks = extracted.map { DocBlock.Paragraph(listOf(DocRun(it))) }
        if (blocks.isEmpty()) {
            throw IllegalStateException(AppStrings.get(R.string.err_doc_parse))
        }
        return ParsedDocument.Word(
            blocks = blocks,
            subtitle = AppStrings.get(R.string.office_sub_doc, blocks.size),
            isLegacyFallback = true,
        )
    }

    fun parsePpt(file: File): ParsedDocument.Presentation {
        val ole = OleFile(readBoundedFile(file))
        val pptStream = ole.readStream("PowerPoint Document")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_ppt_corrupt))
        val buf = ByteBuffer.wrap(pptStream).order(ByteOrder.LITTLE_ENDIAN)
        val slides = mutableListOf<SlideData>()
        val slideTexts = mutableListOf<String>()

        fun flushSlide() {
            val cleaned = slideTexts.map { it.trim() }.filter { it.isNotEmpty() }
            if (cleaned.isEmpty()) return
            val paragraphs = cleaned.take(12).mapIndexed { i, t ->
                DocBlock.Paragraph(listOf(DocRun(t, bold = i == 0, fontSizeSp = if (i == 0) 20f else 14f)))
            }
            slides.add(
                SlideData(
                    index = slides.size,
                    elements = listOf(SlideElement.TextBox(0.08f, 0.12f, 0.84f, 0.76f, paragraphs)),
                ),
            )
            slideTexts.clear()
        }

        var pos = 0
        while (pos + 8 <= pptStream.size) {
            val verInst = buf.getShort(pos).toInt() and 0xFFFF
            val recType = buf.getShort(pos + 2).toInt() and 0xFFFF
            val recLen = buf.getInt(pos + 4)
            val ver = verInst and 0x0F
            val dataOff = pos + 8
            if (recLen < 0 || recLen > pptStream.size - dataOff) break
            when (recType) {
                0x03EE -> { // Slide container boundary
                    flushSlide()
                    pos = dataOff
                    continue
                }
                0x0FA0 -> { // TextCharsAtom (UTF-16LE)
                    val txt = String(pptStream, dataOff, recLen, Charsets.UTF_16LE)
                        .replace('\r', '\n').trim()
                    if (txt.isNotEmpty()) slideTexts.add(txt)
                }
                0x0FA8 -> { // TextBytesAtom (ISO-8859-1)
                    val txt = String(pptStream, dataOff, recLen, Charsets.ISO_8859_1)
                        .replace('\r', '\n').trim()
                    if (txt.isNotEmpty()) slideTexts.add(txt)
                }
            }
            pos = if (ver == 0x0F) dataOff else dataOff + recLen
        }
        flushSlide()

        if (slides.isEmpty()) {
            val fallback = extractReadableParagraphs(pptStream)
            if (fallback.isEmpty()) {
                throw IllegalStateException(AppStrings.get(R.string.err_ppt_parse))
            }
            slides.add(
                SlideData(
                    index = 0,
                    elements = listOf(
                        SlideElement.TextBox(
                            0.08f, 0.10f, 0.84f, 0.80f,
                            fallback.take(15).map { DocBlock.Paragraph(listOf(DocRun(it))) },
                        ),
                    ),
                ),
            )
        }
        return ParsedDocument.Presentation(
            slides = slides,
            aspectRatio = 4f / 3f,
            subtitle = AppStrings.get(R.string.office_sub_ppt, slides.size),
            isLegacyFallback = true,
        )
    }

    /** Extracts clean UTF-16LE text runs (works well for Chinese/English Word 97-2003 files). */
    private fun extractReadableParagraphs(bytes: ByteArray): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i + 1 < bytes.size && result.size < 600) {
            val code = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
            val isGood = code in 0x0020..0x007E ||
                code in 0x4E00..0x9FFF ||
                code in 0x3000..0x303F ||
                code in 0xFF00..0xFFEF ||
                code in 0x2010..0x2027
            if (isGood) {
                sb.append(code.toChar())
            } else if (code == 0x000D || code == 0x000A || code == 0x0007) {
                val candidate = sb.toString().trim()
                if (candidate.length >= 2 && candidate.any { it.isLetterOrDigit() }) {
                    result.add(candidate)
                }
                sb.clear()
            } else {
                val candidate = sb.toString().trim()
                if (candidate.length >= 4 && candidate.any { it.isLetterOrDigit() }) {
                    result.add(candidate)
                }
                sb.clear()
            }
            i += 2
        }
        val tail = sb.toString().trim()
        if (tail.length >= 4) result.add(tail)
        return result.distinct()
    }
}
