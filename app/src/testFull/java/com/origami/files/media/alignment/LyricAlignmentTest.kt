package com.origami.files.media.alignment

import com.origami.files.data.LyricLine
import com.origami.files.data.LyricWord
import com.origami.files.data.LyricsParser
import com.origami.files.data.ParsedLyrics
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricAlignmentTest {
    @get:Rule val temp = TemporaryFolder()

    private val plain = LyricsParser.parse("天晴\n下雨\n风停")
    private val fakeReading = LyricPronouncer { _, ends, _ -> ends.map { intArrayOf(5) } }

    private fun line(i: Int, start: Int, trusted: Boolean = true) = AlignedLyricLine(
        i, intArrayOf(1, 2), intArrayOf(start, start + 200), intArrayOf(start + 150, start + 500), trusted
    )

    @Test fun plainTextPreservesSourceAndUsesOrderedLineFallback() {
        val original = plain.copy(lines = plain.lines.map { it.copy(translation = "translated", romanization = "reading") })
        val result = original.withAlignment(LyricAlignment(listOf(line(0, 400), line(2, 3000)), null, false))!!
        assertTrue(result.isSynced)
        assertEquals(listOf(400L, 900L, 3000L), result.lines.map { it.timeMs })
        assertEquals(listOf(LyricWord("天", 400, 550), LyricWord("晴", 600, 900)), result.lines[0].words)
        assertEquals("reading", result.lines[0].romanization)
        assertEquals("translated", result.lines[1].translation)
        assertFalse(result.lines[1].hasWordTiming)
        assertEquals(2, result.activeIndexAt(3100))
        assertFalse(original.isSynced)
    }

    @Test fun untrustedTimedLineKeepsShiftedLrcAndNoWords() {
        val original = LyricsParser.parse("[00:01]天晴\n[00:03]下雨\n[00:05]风停")
        val result = original.withAlignment(
            LyricAlignment(listOf(line(0, 1200), line(1, 9000, false), line(2, 5200)), 200, true)
        )!!
        assertEquals(3200L, result.lines[1].timeMs)
        assertFalse(result.lines[1].hasWordTiming)
        assertEquals(2, result.activeIndexAt(5300))
    }

    @Test fun rejectWholeMismatchAndProtectExistingWords() {
        assertNull(plain.withAlignment(LyricAlignment(listOf(line(0, 200, false)), null, false)))
        val existing = LyricsParser.parse("[00:01]<00:01>天<00:02>晴\n[00:04]下雨")
        assertTrue(existing.hasWordTiming)
        assertNull(existing.withAlignment(LyricAlignment(listOf(line(0, 400)), null, true)))
    }

    @Test fun planTreatsUntimedInputAsUntimedAndOmitsCredits() {
        val plan = planLyricAlignment(listOf(LyricLine(null, "作词：小明")) + plain.lines, fakeReading)!!
        assertFalse(plan.timed)
        assertEquals(listOf(1, 2, 3), plan.lines.map { it.entryIndex })
        assertNull(planLyricAlignment(plain.lines.take(1), fakeReading))
        assertArrayEquals(intArrayOf(1000, 3000), planLyricAlignment(
            LyricsParser.parse("[00:01]天晴\n[00:03]下雨").lines, fakeReading
        )!!.lineStartMs)
    }

    @Test fun cacheInvalidatesOnReplacementOrLyricEditAndIgnoresTruncation() {
        val track = temp.newFile()
        val root = temp.newFolder()
        fun cache(lyrics: ParsedLyrics = plain) = AlignmentCache(root, track, lyrics.lines)
        val value = LyricAlignment(listOf(line(0, 400), line(2, 3000)), null, false)
        cache().write(value)
        assertEquals(plain.withAlignment(value), plain.withAlignment(cache().read()!!))
        assertNull(cache(LyricsParser.parse("天暗\n下雨\n风停")).read())
        root.listFiles()!!.single().listFiles()!!.single().writeBytes(byteArrayOf(1))
        assertNull(cache().read())
        cache().write(value)
        track.writeText("changed")
        assertNull(cache().read())
    }
}
