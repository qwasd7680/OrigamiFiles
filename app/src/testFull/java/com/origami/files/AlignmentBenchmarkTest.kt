package com.origami.files

import com.origami.files.data.LyricLine
import com.origami.files.data.ParsedLyrics
import com.origami.files.media.alignment.AlignedLyricLine
import com.origami.files.media.alignment.LyricAlignment
import com.origami.files.media.alignment.withAlignment
import kotlin.system.measureNanoTime
import org.junit.Assert.assertTrue
import org.junit.Test

class AlignmentBenchmarkTest {
    @Test
    fun benchmark_lyricAlignmentShiftBinarySearch() {
        val lines = (0 until 2000).map { LyricLine(it * 1000L, "line $it") }
        val base = ParsedLyrics(lines, isSynced = true)
        val aligned = (0 until 2000 step 4).map { idx ->
            val t = idx * 1000 + 500
            AlignedLyricLine(idx, intArrayOf(lines[idx].text.length), intArrayOf(t), intArrayOf(t + 400), true)
        }
        val alignment = LyricAlignment(aligned, offsetMs = 500, timed = true)
        base.withAlignment(alignment)
        val ms = measureNanoTime {
            val res = base.withAlignment(alignment)
            assertTrue(res != null && res.lines.size == 2000)
        } / 1_000_000.0
        println("BENCH LyricAlignment.withAlignment (2000 lines, 500 placed): %.2f ms".format(ms))
        assertTrue("Expected < 150 ms, got $ms ms", ms < 150.0)
    }
}
