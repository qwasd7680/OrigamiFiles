package com.origami.files.data.font

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontInspectorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sfnt(vararg tables: Pair<String, ByteArray>): ByteArray {
        val header = 12 + tables.size * 16
        val data = ByteBuffer.allocate(header + tables.sumOf { it.second.size })
        data.putInt(0x10000).putShort(tables.size.toShort()).position(12)
        var start = header
        for ((tag, bytes) in tables) {
            data.put(tag.toByteArray()).putInt(0).putInt(start).putInt(bytes.size)
            start += bytes.size
        }
        tables.forEach { data.put(it.second) }
        return data.array()
    }

    private fun inspect(data: ByteArray, locale: Locale = Locale.ENGLISH): FontInfo {
        val file = tmp.newFile().apply { writeBytes(data) }
        return RandomAccessFile(file, "r").use { FontInspector.read(it, locale) }
    }

    private fun cmap(subtable: ByteArray): ByteArray = ByteBuffer.allocate(12 + subtable.size)
        .putShort(0).putShort(1).putShort(3).putShort(10).putInt(12).put(subtable).array()

    @Test fun selectsLocalizedNameAndReadsUnsignedGlyphCount() {
        val en = "Example".toByteArray(Charsets.UTF_16BE)
        val zh = "示例字体".toByteArray(Charsets.UTF_16BE)
        val names = ByteBuffer.allocate(30 + en.size + zh.size).apply {
            putShort(0).putShort(2).putShort(30)
            putShort(3).putShort(1).putShort(0x409).putShort(4).putShort(en.size.toShort()).putShort(0)
            putShort(3).putShort(1).putShort(0x804).putShort(4).putShort(zh.size.toShort()).putShort(en.size.toShort())
            put(en).put(zh)
        }
        val data = sfnt("name" to names.array(), "maxp" to byteArrayOf(0, 1, 0, 0, -1, -1))
        assertEquals("Example", inspect(data).fullName)
        assertEquals("示例字体", inspect(data, Locale.CHINA).fullName)
        assertEquals("Example", inspect(data, Locale.JAPANESE).fullName)
        assertEquals(65535, inspect(data).glyphCount)
    }

    @Test fun readsBothDeltaAndOffsetSegmentsWithoutMissingGlyphs() {
        val map = ByteBuffer.allocate(46).apply {
            // A–B use idDelta. X–Z have an explicit mapping with Y pointing to .notdef.
            intArrayOf(
                4, 46, 0, 6, 4, 1, 2,
                66, 90, 65535, 0,
                65, 88, 65535,
                -64, 1, 1,
                0, 4, 0,
                2, 0, 3,
            ).forEach { putShort(it.toShort()) }
        }
        val info = inspect(sfnt("cmap" to cmap(map.array())))
        assertArrayEquals(intArrayOf(65, 66, 88, 90), info.characters)
        assertTrue(info.supports("A B\nXZ"))
        assertFalse(info.supports("Y"))
        assertFalse(info.supports("中"))
    }

    @Test fun supplementaryAndPrivateUseCharactersKeepWholeCodePoints() {
        val map = ByteBuffer.allocate(40).putShort(12).putShort(0).putInt(40).putInt(0).putInt(2)
            .putInt(0xe000).putInt(0xe001).putInt(1)
            .putInt(0x1f310).putInt(0x1f310).putInt(3)
        val info = inspect(sfnt("cmap" to cmap(map.array())))
        assertArrayEquals(intArrayOf(0xe000, 0xe001, 0x1f310), info.characters)
        assertEquals("\ue000\ue001🌐", info.sample())
        assertTrue(info.supports("🌐"))
        assertArrayEquals(intArrayOf(0x1f310), info.findCharacters("u+1F310"))
        assertArrayEquals(intArrayOf(0x1f310), info.findCharacters("🌐🌐"))
    }

    @Test fun normalizesCodePointNotationWithoutChangingLiteralFullWidthGlyphs() {
        val characters = intArrayOf(0x2b, 0x41, 0xff0b, 0xff21)
        val info = FontInfo(null, null, null, null, null, characters)
        listOf("U+0041", "U＋0041", "ｕ＋００４１", " U + 0041 ").forEach { query ->
            assertArrayEquals(intArrayOf(0x41), info.findCharacters(query))
        }
        assertArrayEquals(intArrayOf(0xff0b, 0xff21), info.findCharacters("＋Ａ"))
        assertTrue(info.findCharacters("U+110000").isEmpty())
        assertArrayEquals(characters, info.findCharacters(""))
    }

    @Test fun rejectsBrokenDirectoryAndBoundsChecksOptionalTables() {
        assertThrows(IllegalArgumentException::class.java) { inspect("fake font".toByteArray()) }
        val truncated = sfnt("name" to byteArrayOf(1, 2))
        assertThrows(IllegalArgumentException::class.java) { inspect(truncated.copyOf(truncated.size - 1)) }
        val badMap = ByteBuffer.allocate(28).putShort(12).putShort(0).putInt(28).putInt(0).putInt(1)
            .putInt(0).putInt(Int.MAX_VALUE).putInt(1)
        val info = inspect(sfnt("name" to byteArrayOf(1), "cmap" to cmap(badMap.array())))
        assertEquals(null, info.fullName)
        assertTrue(info.characters.isEmpty())
    }
}
