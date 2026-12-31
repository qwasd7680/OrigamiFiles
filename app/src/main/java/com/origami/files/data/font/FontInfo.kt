package com.origami.files.data.font

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.text.Normalizer
import java.util.BitSet
import java.util.Locale

/** Metadata only. Android renders the original font. An unreadable optional table is never fatal. */
internal class FontInfo(
    val family: String?,
    val style: String?,
    val fullName: String?,
    val version: String?,
    val glyphCount: Int?,
    val characters: IntArray,
) {
    fun supports(text: String): Boolean {
        if (characters.isEmpty()) return true // No supported Unicode cmap. Leave rendering to Android.
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            if (isVisible(cp) && characters.binarySearch(cp) < 0) return false
            index += Character.charCount(cp)
        }
        return true
    }

    fun sample(): String = buildString {
        for (i in 0 until minOf(characters.size, 16)) appendCodePoint(characters[i])
    }

    fun findCharacters(query: String): IntArray {
        val text = query.trim()
        if (text.isEmpty()) return characters
        // CJK keyboards may emit full-width Ｕ, ＋ or digits. Normalize the notation only,
        // so searching for a literal full-width glyph still finds the original code point.
        val notation = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(" ", "")
        if (notation.startsWith("U+", ignoreCase = true)) {
            val code = notation.drop(2).toIntOrNull(16)
            return if (code != null && characters.binarySearch(code) >= 0) intArrayOf(code) else IntArray(0)
        }
        return text.codePoints().toArray().distinct().filter { characters.binarySearch(it) >= 0 }.toIntArray()
    }
}

private fun isVisible(cp: Int): Boolean =
    cp in 0..0x10ffff && cp !in 0xd800..0xdfff && cp !in 0xfe00..0xfe0f &&
        cp !in 0xe0100..0xe01ef && (cp and 0xffff) < 0xfffe &&
        !Character.isISOControl(cp) && !Character.isSpaceChar(cp) && Character.getType(cp) != Character.FORMAT.toInt()

/** Reads bounded slices of the OpenType directory, without mapping the whole file on the JVM heap. */
internal object FontInspector {
    private const val MAX_TABLE_BYTES = 4 * 1024 * 1024
    private const val TRUE_TYPE = 0x00010000
    private const val APPLE_TRUE_TYPE = 0x74727565 // true
    private const val OPEN_TYPE = 0x4f54544f // OTTO
    private const val NAME = 0x6e616d65
    private const val MAXP = 0x6d617870
    private const val CMAP = 0x636d6170
    private const val COLLECTION = 0x74746366 // ttcf

    /** Both TrueType and OpenType collections use absolute table offsets shared across faces. */
    fun faceOffsets(file: RandomAccessFile): List<Long> {
        file.seek(0)
        if (file.readInt() != COLLECTION) return listOf(0L)
        val version = file.readInt()
        require(version == 0x10000 || version == 0x20000)
        val count = file.readInt()
        require(count in 1..256)
        val firstDirectory = 12L + count * 4L + if (version == 0x20000) 12L else 0L
        val lastDirectory = file.length() - 12
        return List(count) {
            val offset = file.readInt().toLong() and 0xffffffffL
            require(offset in firstDirectory..lastDirectory)
            offset
        }
    }

    fun read(
        file: RandomAccessFile,
        locale: Locale,
        directory: Long = 0,
        nameOnly: Boolean = false,
    ): FontInfo {
        file.seek(directory)
        require(file.readInt() in intArrayOf(TRUE_TYPE, APPLE_TRUE_TYPE, OPEN_TYPE))
        val count = file.readUnsignedShort()
        val size = file.length()
        require(count in 1..4095 && size >= directory + 12L + count * 16L)
        file.seek(directory + 12L)
        val tables = mutableMapOf<Int, Pair<Long, Int>>()
        repeat(count) {
            val tag = file.readInt()
            file.readInt() // Checksum
            val offset = file.readInt().toLong() and 0xffffffffL
            val length = file.readInt().toLong() and 0xffffffffL
            require(offset + length <= size)
            if ((tag == NAME || (!nameOnly && (tag == CMAP || tag == MAXP))) && length in 1..MAX_TABLE_BYTES.toLong()) {
                tables[tag] = offset to length.toInt()
            }
        }
        fun table(tag: Int): ByteBuffer? {
            val (start, length) = tables[tag] ?: return null
            file.seek(start)
            return ByteBuffer.wrap(ByteArray(length).also(file::readFully))
        }

        val names = table(NAME)?.let { runCatching { names(it, locale) }.getOrNull() }.orEmpty()
        val glyphs = table(MAXP)?.takeIf { it.limit() >= 6 }?.u16(4)?.takeIf { it > 0 }
        val chars = table(CMAP)?.let { runCatching { coverage(it, glyphs ?: 65536) }.getOrNull() }
        return FontInfo(
            family = names[16] ?: names[1],
            style = names[17] ?: names[2],
            fullName = names[4],
            version = names[5],
            glyphCount = glyphs,
            characters = chars ?: IntArray(0),
        )
    }

    private fun ByteBuffer.u16(at: Int) = getShort(at).toInt() and 0xffff

    private fun names(data: ByteBuffer, locale: Locale): Map<Int, String> {
        val preferred = when (locale.language) {
            "zh" -> 4
            "ja" -> 17
            else -> 9
        }
        val records = data.u16(2)
        val strings = data.u16(4)
        require(6 + records * 12 <= strings && strings <= data.limit())
        val result = mutableMapOf<Int, Pair<Int, String>>()
        for (i in 0 until records) {
            val pos = 6 + i * 12
            val id = data.u16(pos + 6)
            if (id != 1 && id != 2 && id != 4 && id != 5 && id != 16 && id != 17) continue
            val platform = data.u16(pos)
            val encoding = data.u16(pos + 2)
            if (platform != 0 && !(platform == 3 && encoding in intArrayOf(0, 1, 10))) continue
            val language = data.u16(pos + 4) and 0x3ff
            val score = when {
                platform == 3 && language == preferred -> 3
                platform == 3 && language == 9 -> 2
                platform == 0 -> 1
                else -> 0
            }
            if ((result[id]?.first ?: -1) >= score) continue
            val length = data.u16(pos + 8)
            val offset = strings + data.u16(pos + 10)
            if (length !in 2..1024 || length % 2 != 0 || offset + length > data.limit()) continue
            val value = String(data.array(), offset, length, Charsets.UTF_16BE)
                .filterNot { it.isISOControl() || it in '\u202a'..'\u202e' }.trim()
            if (value.isNotBlank()) result[id] = score to value
        }
        return result.mapValues { it.value.second }
    }

    // Prefer a full Unicode map over a legacy BMP map. Do not use Paint.hasGlyph, which
    // also searches Android's fallback fonts and would report unrelated characters.
    private fun coverage(data: ByteBuffer, glyphs: Int): IntArray {
        val count = data.u16(2)
        require(count in 1..256 && 4 + 8 * count <= data.limit())
        val candidates = (0 until count).mapNotNull { index ->
            val pos = 4 + 8 * index
            val platform = data.u16(pos)
            val encoding = data.u16(pos + 2)
            val start = data.getInt(pos + 4)
            if (start !in 0..data.limit() - 2 ||
                (platform != 0 && !(platform == 3 && encoding in intArrayOf(0, 1, 10)))
            ) return@mapNotNull null
            val rank = when (data.u16(start)) {
                12, 13 -> 2
                4 -> 1
                else -> return@mapNotNull null
            }
            start to rank
        }.distinctBy { it.first }.sortedByDescending { it.second }
        for ((start, _) in candidates.take(4)) {
            val chars = runCatching { readMap(data, start, glyphs) }.getOrNull() ?: continue
            if (chars.isNotEmpty()) return chars
        }
        return IntArray(0)
    }

    private fun readMap(data: ByteBuffer, start: Int, glyphs: Int): IntArray {
        val format = data.u16(start)
        val size = if (format == 4) data.u16(start + 2) else data.getInt(start + 4)
        require(size in 16..data.limit() - start)
        val map = ByteBuffer.wrap(data.array(), start, size).slice()
        val present = BitSet()
        fun add(cp: Int, glyph: Int) {
            if (glyph in 1 until glyphs && isVisible(cp)) present.set(cp)
        }
        var last = -1
        if (format == 4) {
            val n = map.u16(6) / 2
            require(n > 0 && n * 8 + 16 <= size)
            for (i in 0 until n) {
                val end = map.u16(14 + i * 2)
                val first = map.u16(16 + n * 2 + i * 2)
                require(first > last && end >= first)
                last = end
                val delta = map.u16(16 + n * 4 + i * 2)
                val word = 16 + n * 6 + i * 2
                val range = map.u16(word)
                for (cp in first..end) {
                    val raw = if (range == 0) cp else map.u16(word + range + 2 * (cp - first))
                    if (raw != 0) add(cp, (raw + delta) and 0xffff)
                }
            }
        } else {
            val count = map.getInt(12)
            require(count in 1..(size - 16) / 12)
            for (i in 0 until count) {
                val pos = 16 + i * 12
                val first = map.getInt(pos)
                val end = map.getInt(pos + 4)
                val glyph = map.getInt(pos + 8)
                require(first > last && end in first..0x10ffff && glyph >= 0)
                last = end
                for (cp in first..end) add(cp, if (format == 13) glyph else glyph + cp - first)
            }
        }
        var cp = -1
        return IntArray(present.cardinality()) { present.nextSetBit(cp + 1).also { cp = it } }
    }
}
