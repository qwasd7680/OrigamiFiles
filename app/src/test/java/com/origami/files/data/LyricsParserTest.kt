package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class LyricsParserTest {

    @Test
    fun parsesStandardMultiTagEnhancedAndBilingualLrc() {
        val raw = """
            [ti:Sample Song]
            [ar:Origami]
            [offset:0]
            [00:05.00][00:20.50]Hello <00:05.50>world
            [00:05.00]你好世界
            [00:10.250]Second line
        """.trimIndent()

        val parsed = LyricsParser.parse(raw, sourceLabel = "同目录歌词")
        assertTrue(parsed.isSynced)
        assertEquals("同目录歌词", parsed.sourceLabel)
        assertEquals(3, parsed.lines.size)

        assertEquals(5_000L, parsed.lines[0].timeMs)
        assertEquals("Hello world", parsed.lines[0].text)
        assertEquals("你好世界", parsed.lines[0].translation)

        assertEquals(10_250L, parsed.lines[1].timeMs)
        assertEquals("Second line", parsed.lines[1].text)
        assertNull(parsed.lines[1].translation)

        assertEquals(20_500L, parsed.lines[2].timeMs)
        assertEquals("Hello world", parsed.lines[2].text)

        assertEquals(-1, parsed.activeIndexAt(4_999L))
        assertEquals(0, parsed.activeIndexAt(5_000L))
        assertEquals(0, parsed.activeIndexAt(10_249L))
        assertEquals(1, parsed.activeIndexAt(10_250L))
        assertEquals(2, parsed.activeIndexAt(25_000L))
    }

    @Test
    fun appliesOffsetTagCorrectly() {
        val raw = """
            [offset:500]
            [00:02.00]Line A
        """.trimIndent()
        val parsed = LyricsParser.parse(raw)
        assertTrue(parsed.isSynced)
        assertEquals(1_500L, parsed.lines[0].timeMs)
    }

    @Test
    fun fallsBackToStaticUnsyncedLines() {
        val raw = """
            [ti:No Timestamps]
            First verse
            Second verse
        """.trimIndent()
        val parsed = LyricsParser.parse(raw, sourceLabel = "内嵌歌词")
        assertFalse(parsed.isSynced)
        assertEquals(2, parsed.lines.size)
        assertEquals("First verse", parsed.lines[0].text)
        assertNull(parsed.lines[0].timeMs)
        assertEquals(-1, parsed.activeIndexAt(10_000L))
    }

    @Test
    fun decodesUtf8BomAndGbkLyricsBytes() {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "[00:01.00]中文歌词".toByteArray(Charsets.UTF_8)
        assertEquals("[00:01.00]中文歌词", LyricsParser.decodeLyricsBytes(utf8Bom))

        val gbkBytes = "[00:02.00]简体中文歌词".toByteArray(Charset.forName("GB18030"))
        assertEquals("[00:02.00]简体中文歌词", LyricsParser.decodeLyricsBytes(gbkBytes))
    }
}
