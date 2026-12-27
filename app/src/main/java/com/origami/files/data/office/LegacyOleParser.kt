package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_COLS
import com.origami.files.data.office.OfficeXmlUtils.MAX_SHEET_ROWS
import com.origami.files.i18n.AppStrings
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Pure-Kotlin OLE2 CFBF reader for legacy Office 97-2003 documents (.xls BIFF8, .doc, .ppt). */
internal object LegacyOleParser {
    private val CFBF_SIGNATURE = byteArrayOf(
        0xD0.toByte(),
        0xCF.toByte(),
        0x11.toByte(),
        0xE0.toByte(),
        0xA1.toByte(),
        0xB1.toByte(),
        0x1A.toByte(),
        0xE1.toByte(),
    )
    private const val END_OF_CHAIN = -2
    private const val MAX_FILE_BYTES = 32 * 1024 * 1024
    private const val MAX_STREAM_BYTES = 20 * 1024 * 1024

    fun isOle2(header: ByteArray): Boolean =
        header.size >= 8 && CFBF_SIGNATURE.indices.all { header[it] == CFBF_SIGNATURE[it] }

    private data class DirEntry(
        val name: String,
        val type: Int,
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
            while (curDifat >= 0 && difatVisited++ < difatSectorCount && fatSectors.size < fatSectorCount) {
                require(curDifat < physicalSectors && seenDifat.add(curDifat)) {
                    AppStrings.get(R.string.err_ole_invalid)
                }
                val off = sectorOffset(curDifat)
                if (off < 0 || off + sectorSize > data.size) break
                val perSector = (sectorSize / 4) - 1
                for (i in 0 until perSector) {
                    val s = buf.getInt(off + i * 4)
                    if (s in 0 until physicalSectors && fatSectors.size < fatSectorCount) fatSectors.add(s)
                }
                curDifat = buf.getInt(off + perSector * 4)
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
            val dirBuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
            entries = buildList {
                var dOff = 0
                while (dOff + 128 <= dirBytes.size) {
                    val nameLen = (dirBuf.getShort(dOff + 64).toInt() and 0xFFFF).coerceIn(0, 64)
                    val name = if (nameLen >= 2) {
                        String(dirBytes, dOff, nameLen - 2, Charsets.UTF_16LE)
                    } else {
                        ""
                    }
                    val size = if (sectorSize == 512) {
                        dirBuf.getInt(dOff + 120).toLong() and 0xFFFFFFFFL
                    } else {
                        dirBuf.getLong(dOff + 120).coerceAtLeast(0L)
                    }
                    add(
                        DirEntry(
                            name = name,
                            type = dirBytes[dOff + 66].toInt() and 0xFF,
                            startSector = dirBuf.getInt(dOff + 116),
                            size = size,
                        ),
                    )
                    dOff += 128
                }
            }
            val mfBytes = if (firstMiniFatSector >= 0) {
                readChain(firstMiniFatSector, 2 * 1024 * 1024)
            } else {
                ByteArray(0)
            }
            val mfBuf = ByteBuffer.wrap(mfBytes).order(ByteOrder.LITTLE_ENDIAN)
            miniFat = IntArray(mfBytes.size / 4) { mfBuf.getInt(it * 4) }
            val root = entries.firstOrNull { it.type == 5 }
            miniStream = if (root != null && root.startSector >= 0) {
                readChain(root.startSector, minOf(root.size, MAX_STREAM_BYTES.toLong()).toInt())
            } else {
                ByteArray(0)
            }
        }

        private fun sectorOffset(sector: Int): Int =
            ((sector.toLong() + 1L) * sectorSize.toLong()).let {
                if (it in 0L..Int.MAX_VALUE.toLong()) it.toInt() else -1
            }

        private fun readChain(startSector: Int, maxBytes: Int): ByteArray {
            if (startSector < 0) return ByteArray(0)
            val out = ByteArrayOutputStream()
            val visited = BooleanArray(fat.size)
            var s = startSector
            while (s >= 0 && s != END_OF_CHAIN && out.size() < maxBytes && s in fat.indices && !visited[s]) {
                visited[s] = true
                val off = sectorOffset(s)
                if (off < 0 || off >= data.size) break
                out.write(data, off, minOf(sectorSize, data.size - off, maxBytes - out.size()))
                s = fat[s]
            }
            return out.toByteArray()
        }

        private fun readMiniChain(startSector: Int, size: Int): ByteArray {
            if (startSector < 0 || size <= 0) return ByteArray(0)
            val out = ByteArrayOutputStream(minOf(size, MAX_STREAM_BYTES))
            val visited = BooleanArray(miniFat.size)
            var s = startSector
            while (s >= 0 && s != END_OF_CHAIN && out.size() < size && s in miniFat.indices && !visited[s]) {
                visited[s] = true
                val offLong = s.toLong() * miniSectorSize.toLong()
                if (offLong < 0L || offLong >= miniStream.size.toLong()) break
                val off = offLong.toInt()
                out.write(miniStream, off, minOf(miniSectorSize, miniStream.size - off, size - out.size()))
                s = miniFat[s]
            }
            return out.toByteArray()
        }

        fun readStream(vararg names: String): ByteArray? {
            val e = entries.firstOrNull { it.type == 2 && names.any { n -> n.equals(it.name, true) } } ?: return null
            val target = minOf(e.size, MAX_STREAM_BYTES.toLong()).toInt()
            if (target <= 0) return ByteArray(0)
            return if (e.size < miniCutoff && miniStream.isNotEmpty()) {
                readMiniChain(e.startSector, target)
            } else {
                readChain(e.startSector, target).let { if (it.size > target) it.copyOf(target) else it }
            }
        }
    }

    private fun readBoundedFile(file: File): ByteArray {
        require(file.length() <= MAX_FILE_BYTES) { AppStrings.get(R.string.err_ole_too_large) }
        return file.readBytes()
    }

    fun parseXls(file: File): ParsedDocument.Spreadsheet {
        val wb = OleFile(readBoundedFile(file)).readStream("Workbook", "Book")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_xls_corrupt))
        val sheets = parseBiff8(wb)
        if (sheets.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_xls_parse))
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
        val recs = mutableListOf<Triple<Int, Int, Int>>()
        var pos = 0
        while (pos + 4 <= bytes.size) {
            val id = buf.getShort(pos).toInt() and 0xFFFF
            val len = buf.getShort(pos + 2).toInt() and 0xFFFF
            if (pos + 4 + len > bytes.size) break
            recs.add(Triple(id, pos + 4, len))
            pos += 4 + len
        }

        fun str(off: Int, len: Int, u16: Boolean): String = String(
            bytes,
            off,
            if (u16) len * 2 else len,
            if (u16) Charsets.UTF_16LE else Charsets.ISO_8859_1,
        )

        var i = 0
        while (i < recs.size) {
            val (id, off, len) = recs[i]
            when (id) {
                0x0085 -> if (len >= 8) {
                    val nl = bytes[off + 6].toInt() and 0xFF
                    val u16 = (bytes[off + 7].toInt() and 0x01) != 0
                    if (8 + (if (u16) nl * 2 else nl) <= len) sheetNames.add(str(off + 8, nl, u16))
                }
                0x00FC -> {
                    val chunks = mutableListOf(bytes.copyOfRange(off, off + len))
                    var j = i + 1
                    while (j < recs.size && recs[j].first == 0x003C) {
                        val (_, co, cl) = recs[j++]
                        chunks.add(bytes.copyOfRange(co, co + cl))
                    }
                    parseSstChunks(chunks, sst)
                    i = j - 1
                }
            }
            i++
        }

        val sheets = mutableListOf<SheetData>()
        var sheetIdx = -1
        var curRows: LinkedHashMap<Int, MutableMap<Int, SheetCell>>? = null
        var maxR = 0
        var maxC = 0
        var inGlobals = true
        var lfR = -1
        var lfC = -1
        var nested = 0

        fun flush() {
            val map = curRows ?: return
            curRows = null
            if (map.isEmpty()) return
            val rc = maxR.coerceIn(1, MAX_SHEET_ROWS)
            val cc = maxC.coerceIn(1, MAX_SHEET_COLS)
            val rows = OfficeXmlUtils.buildDenseRows(sparseRows = map, rowCount = rc, colCount = cc)
            sheets.add(
                SheetData(
                    name = sheetNames.getOrElse(sheetIdx) { "Sheet${sheets.size + 1}" },
                    rows = rows,
                    columnCount = cc,
                    colWidthsDp = OfficeXmlUtils.estimateColumnWidths(
                        rows = rows,
                        colCount = cc,
                        sampleRows = 60,
                    ),
                ),
            )
        }

        fun put(r: Int, c: Int, text: String, num: Boolean = false) {
            if (r !in 0 until MAX_SHEET_ROWS || c !in 0 until MAX_SHEET_COLS || text.isEmpty()) return
            curRows?.getOrPut(r) { mutableMapOf() }?.set(c, SheetCell(text = text, isNumeric = num)) ?: return
            if (r + 1 > maxR) maxR = r + 1
            if (c + 1 > maxC) maxC = c + 1
        }

        for ((id, off, len) in recs) {
            if (nested > 0) {
                if (id == 0x0809) {
                    nested++
                } else if (id == 0x000A) {
                    nested--
                }
                continue
            }
            when (id) {
                0x0809 -> {
                    val t = if (len >= 4) buf.getShort(off + 2).toInt() and 0xFFFF else 0
                    if (curRows != null && t != 0x0010) {
                        nested++
                        continue
                    }
                    if (t == 0x0005) {
                        inGlobals = true
                    } else if (t == 0x0010) {
                        flush()
                        inGlobals = false
                        sheetIdx++
                        curRows = linkedMapOf()
                        maxR = 0
                        maxC = 0
                    }
                }
                0x000A -> if (!inGlobals) flush()
                0x00FD -> if (!inGlobals && len >= 10) {
                    buf.getInt(off + 6).takeIf { it in sst.indices }?.let {
                        put(
                            r = buf.getShort(off).toInt() and 0xFFFF,
                            c = buf.getShort(off + 2).toInt() and 0xFFFF,
                            text = sst[it],
                        )
                    }
                }
                0x0204 -> if (!inGlobals && len >= 9) {
                    val sl = buf.getShort(off + 6).toInt() and 0xFFFF
                    val u16 = (bytes[off + 8].toInt() and 0x01) != 0
                    if (9 + (if (u16) sl * 2 else sl) <= len) {
                        put(
                            r = buf.getShort(off).toInt() and 0xFFFF,
                            c = buf.getShort(off + 2).toInt() and 0xFFFF,
                            text = str(off + 9, sl, u16),
                        )
                    }
                }
                0x0203 -> if (!inGlobals && len >= 14) {
                    put(
                        r = buf.getShort(off).toInt() and 0xFFFF,
                        c = buf.getShort(off + 2).toInt() and 0xFFFF,
                        text = OfficeXmlUtils.formatExcelNumber(buf.getDouble(off + 6).toString()),
                        num = true,
                    )
                }
                0x027E -> if (!inGlobals && len >= 10) {
                    put(
                        r = buf.getShort(off).toInt() and 0xFFFF,
                        c = buf.getShort(off + 2).toInt() and 0xFFFF,
                        text = OfficeXmlUtils.formatExcelNumber(decodeRk(buf.getInt(off + 6)).toString()),
                        num = true,
                    )
                }
                0x00BD -> if (!inGlobals && len >= 6) {
                    val r = buf.getShort(off).toInt() and 0xFFFF
                    val lastC = buf.getShort(off + len - 2).toInt() and 0xFFFF
                    var p = off + 4
                    var c = buf.getShort(off + 2).toInt() and 0xFFFF
                    while (c <= lastC && p + 6 <= off + len - 2) {
                        put(
                            r = r,
                            c = c++,
                            text = OfficeXmlUtils.formatExcelNumber(decodeRk(buf.getInt(p + 2)).toString()),
                            num = true,
                        )
                        p += 6
                    }
                }
                0x0006 -> if (!inGlobals && len >= 14) {
                    lfR = buf.getShort(off).toInt() and 0xFFFF
                    lfC = buf.getShort(off + 2).toInt() and 0xFFFF
                    if ((buf.getShort(off + 12).toInt() and 0xFFFF) != 0xFFFF) {
                        put(
                            r = lfR,
                            c = lfC,
                            text = OfficeXmlUtils.formatExcelNumber(buf.getDouble(off + 6).toString()),
                            num = true,
                        )
                    }
                }
                0x0207 -> if (!inGlobals && len >= 3 && lfR >= 0 && lfC >= 0) {
                    val sl = buf.getShort(off).toInt() and 0xFFFF
                    val u16 = (bytes[off + 2].toInt() and 0x01) != 0
                    if (3 + (if (u16) sl * 2 else sl) <= len) {
                        put(r = lfR, c = lfC, text = str(off + 3, sl, u16))
                    }
                    lfR = -1
                    lfC = -1
                }
            }
        }
        flush()
        return sheets
    }

    private fun decodeRk(rk: Int): Double {
        val raw = if ((rk and 0x02) != 0) {
            (rk shr 2).toDouble()
        } else {
            Double.fromBits((rk and 0xFFFFFFFC.toInt()).toLong() shl 32)
        }
        return if ((rk and 0x01) != 0) raw / 100.0 else raw
    }

    private fun parseSstChunks(chunks: List<ByteArray>, out: MutableList<String>) {
        if (chunks.isEmpty() || chunks[0].size < 8) return
        val total = ByteBuffer.wrap(chunks[0]).order(ByteOrder.LITTLE_ENDIAN).getInt(4).coerceIn(0, 100_000)
        var ci = 0
        var off = 8
        var u16 = false

        fun ensure(chk: Boolean = false): Boolean {
            while (off >= chunks[ci].size) {
                if (++ci >= chunks.size) return false
                off = 0
                if (chk && chunks[ci].isNotEmpty()) {
                    u16 = (chunks[ci][0].toInt() and 0x01) != 0
                    off = 1
                }
            }
            return true
        }

        fun rB(): Int? = if (!ensure()) null else chunks[ci][off++].toInt() and 0xFF

        fun rS(): Int? {
            val lo = rB() ?: return null
            return lo or ((rB() ?: return null) shl 8)
        }

        fun rI(): Int? {
            val lo = rS() ?: return null
            return lo or ((rS() ?: return null) shl 16)
        }

        fun skip(n: Int) {
            var r = n
            while (r > 0 && ensure()) {
                val step = minOf(r, chunks[ci].size - off)
                off += step
                r -= step
            }
        }

        repeat(total) {
            val cc = rS() ?: return
            val fl = rB() ?: return
            u16 = (fl and 0x01) != 0
            val rich = if ((fl and 0x08) != 0) (rS() ?: 0) else 0
            val ext = if ((fl and 0x04) != 0) (rI() ?: 0) else 0
            val sb = StringBuilder(cc.coerceAtMost(256))
            var rem = cc
            while (rem > 0 && ensure(true)) {
                if (off + (if (u16) 2 else 1) <= chunks[ci].size) {
                    val ch = if (u16) {
                        val lo = chunks[ci][off].toInt() and 0xFF
                        val hi = chunks[ci][off + 1].toInt() and 0xFF
                        off += 2
                        (lo or (hi shl 8)).toChar()
                    } else {
                        (chunks[ci][off++].toInt() and 0xFF).toChar()
                    }
                    sb.append(ch)
                    rem--
                } else {
                    off = chunks[ci].size
                }
            }
            out.add(sb.toString())
            if (rich > 0) skip(rich * 4)
            if (ext > 0) skip(ext)
        }
    }

    fun parseDoc(file: File): ParsedDocument.Word {
        val stream = OleFile(readBoundedFile(file)).readStream("WordDocument")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_doc_corrupt))
        val blocks = extractReadableParagraphs(stream).map {
            DocBlock.Paragraph(runs = listOf(DocRun(text = it)))
        }
        if (blocks.isEmpty()) throw IllegalStateException(AppStrings.get(R.string.err_doc_parse))
        return ParsedDocument.Word(
            blocks = blocks,
            subtitle = AppStrings.get(R.string.office_sub_doc, blocks.size),
            isLegacyFallback = true,
        )
    }

    fun parsePpt(file: File): ParsedDocument.Presentation {
        val stream = OleFile(readBoundedFile(file)).readStream("PowerPoint Document")
            ?: throw IllegalStateException(AppStrings.get(R.string.err_ppt_corrupt))
        val buf = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        val slides = mutableListOf<SlideData>()
        val texts = mutableListOf<String>()

        fun flush() {
            val cleaned = texts.map(String::trim).filter(String::isNotEmpty)
            if (cleaned.isEmpty()) return
            val ps = cleaned.take(12).mapIndexed { i, t ->
                DocBlock.Paragraph(
                    runs = listOf(
                        DocRun(
                            text = t,
                            bold = i == 0,
                            fontSizeSp = if (i == 0) 20f else 14f,
                        ),
                    ),
                )
            }
            slides.add(
                SlideData(
                    index = slides.size,
                    elements = listOf(
                        SlideElement.TextBox(
                            x = 0.08f,
                            y = 0.12f,
                            w = 0.84f,
                            h = 0.76f,
                            paragraphs = ps,
                        ),
                    ),
                ),
            )
            texts.clear()
        }

        var pos = 0
        while (pos + 8 <= stream.size) {
            val ver = buf.getShort(pos).toInt() and 0x0F
            val type = buf.getShort(pos + 2).toInt() and 0xFFFF
            val len = buf.getInt(pos + 4)
            val off = pos + 8
            if (len < 0 || len > stream.size - off) break
            when (type) {
                0x03EE -> {
                    flush()
                    pos = off
                    continue
                }
                0x0FA0 -> String(stream, off, len, Charsets.UTF_16LE)
                    .replace('\r', '\n')
                    .trim()
                    .takeIf(String::isNotEmpty)
                    ?.let(texts::add)
                0x0FA8 -> String(stream, off, len, Charsets.ISO_8859_1)
                    .replace('\r', '\n')
                    .trim()
                    .takeIf(String::isNotEmpty)
                    ?.let(texts::add)
            }
            pos = if (ver == 0x0F) off else off + len
        }
        flush()
        if (slides.isEmpty()) {
            val fb = extractReadableParagraphs(stream).takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException(AppStrings.get(R.string.err_ppt_parse))
            val paragraphs = fb.take(15).map { DocBlock.Paragraph(runs = listOf(DocRun(text = it))) }
            slides.add(
                SlideData(
                    index = 0,
                    elements = listOf(
                        SlideElement.TextBox(
                            x = 0.08f,
                            y = 0.10f,
                            w = 0.84f,
                            h = 0.80f,
                            paragraphs = paragraphs,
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

    private fun extractReadableParagraphs(bytes: ByteArray): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i + 1 < bytes.size && out.size < 600) {
            val code = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
            val good = code in 0x0020..0x007E ||
                code in 0x4E00..0x9FFF ||
                code in 0x3000..0x303F ||
                code in 0xFF00..0xFFEF ||
                code in 0x2010..0x2027
            if (good) {
                sb.append(code.toChar())
            } else {
                val c = sb.toString().trim()
                val min = if (code == 0x000D || code == 0x000A || code == 0x0007) 2 else 4
                if (c.length >= min && c.any(Char::isLetterOrDigit)) out.add(c)
                sb.clear()
            }
            i += 2
        }
        sb.toString().trim().takeIf { it.length >= 4 }?.let(out::add)
        return out.distinct()
    }
}
