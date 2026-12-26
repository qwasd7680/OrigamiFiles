package com.origami.files.ui.screens.preview

import com.origami.files.data.LyricWord
import com.origami.files.data.LyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeLyricClockAndWordGroupingTest {

    @Test
    fun smoothClockNeverRewindsOnAudioTrackBackwardJitter() {
        val clock = SmoothLyricClock(64_750L)
        // Advance steadily through "c" (64775..64995)
        var last = clock.currentMs
        for (i in 1..12) {
            val hardwareTarget = 64_750L + i * 16L
            val next = clock.step(hardwareTarget, deltaMs = 16.6)
            assertTrue("Expected monotonic advance: $next >= $last", next >= last)
            last = next
        }
        assertTrue("Clock should be well into 'c': $last", last >= 64_930L)

        // Simulate a sudden -150 ms AudioTrack/Bluetooth timestamp recalibration jump
        var stalledTarget = last - 150L
        for (frame in 1..20) {
            stalledTarget += 16L
            val next = clock.step(stalledTarget, deltaMs = 16.6)
            assertTrue("Clock MUST NOT rewind on backward hardware jitter ($next < $last)", next >= last)
            last = next
        }
    }

    @Test
    fun smoothClockDampsSuddenForwardHardwareSpikeWithoutTeleporting() {
        val clock = SmoothLyricClock(64_750L)
        // Simulate +140 ms sudden spike from player.currentPosition
        val afterOneFrame = clock.step(targetMs = 64_890L, deltaMs = 16.6)
        assertTrue(
            "Single frame should ease forward gradually rather than jumping +140ms: $afterOneFrame",
            afterOneFrame in 64_765L..64_810L,
        )
    }

    @Test
    fun smoothClockSnapsImmediatelyOnExplicitSeekOrLargeJump() {
        val clock = SmoothLyricClock(65_000L)
        assertEquals(64_700L, clock.snap(64_700L))
        // Loop back to 0:00 (> 650 ms discontinuity) snaps immediately
        assertEquals(12L, clock.step(targetMs = 12L, deltaMs = 16.6))
    }

    @Test
    fun groupsSplitLatinSyllablesFromRealExoTtmlWhileKeepingCjkSeparate() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:55.855" end="00:59.093"><span begin="00:55.855" end="00:56.136">你</span><span begin="00:56.136" end="00:56.320">永</span><span begin="00:56.320" end="00:56.628">远都</span></p>
                <p begin="01:02.071" end="01:06.127"><span begin="01:02.071" end="01:02.371">So</span> <span begin="01:02.371" end="01:02.797">baby,</span> <span begin="01:02.797" end="01:02.998">don't</span> <span begin="01:02.998" end="01:03.217">c</span><span begin="01:03.217" end="01:04.241">ry,</span> <span begin="01:04.775" end="01:04.995">c</span><span begin="01:04.995" end="01:06.127">ry</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsed = LyricsParser.parse(ttml)
        assertEquals(2, parsed.lines.size)

        // 1. CJK line stays split into 3 independent character groups
        val cjkLine = parsed.lines[0]
        val cjkGroups = groupVisualWords(cjkLine.text, cjkLine.words)
        assertEquals(listOf("你", "永", "远都"), cjkGroups.map { cjkLine.text.substring(it.charStart, it.charEnd) })

        // 2. English line merges "c"+"ry," into "cry," and "c"+"ry" into "cry"
        val engLine = parsed.lines[1]
        val engGroups = groupVisualWords(engLine.text, engLine.words)
        assertEquals(
            listOf("So", "baby,", "don't", "cry,", "cry"),
            engGroups.map { engLine.text.substring(it.charStart, it.charEnd) },
        )

        val secondCry = engGroups.last()
        assertEquals(2, secondCry.parts.size)
        assertEquals(64_775L, secondCry.startMs)
        assertEquals(66_127L, secondCry.endMs)
        assertTrue("Merged held word 'cry' (1352 ms) must bloom uniformly", secondCry.emphasisAt(65_400L) > 0.5f)
    }

    @Test
    fun doesNotMergeUnspacedCamelCaseOrGappedSeparateWords() {
        val lineText = "CryCry"
        val words = listOf(
            LyricWord("Cry", 63_036L, 64_159L),
            LyricWord("Cry", 64_737L, 65_951L),
        )
        val groups = groupVisualWords(lineText, words)
        assertEquals(2, groups.size)
        assertEquals(listOf("Cry", "Cry"), groups.map { lineText.substring(it.charStart, it.charEnd) })
    }

    @Test
    fun isolatesHyphensWhetherAttachedOrTimedSeparately() {
        val cases = listOf(
            listOf(LyricWord("la-", 0, 600), LyricWord("la", 600, 1000)),
            listOf(LyricWord("la", 0, 400), LyricWord("-la", 400, 1000)),
            listOf(LyricWord("la", 0, 400), LyricWord("-", 400, 600), LyricWord("la", 600, 1000)),
            listOf(LyricWord("la-la", 0, 1000)),
        )
        for (words in cases) {
            val groups = groupVisualWords("la-la", words)
            assertEquals(listOf("la", "-", "la"), groups.map { "la-la".substring(it.charStart, it.charEnd) })
            assertEquals(listOf(0L, 400L, 600L), groups.map { it.startMs })
            assertEquals(listOf(400L, 600L, 1000L), groups.map { it.endMs })
            assertEquals(listOf(false, true, false), groups.map { it.isHyphen })
            assertTrue(groups.first().touchesHyphen && groups.last().touchesHyphen)
        }
    }

    @Test
    fun repeatedHyphensNeverBloomOrChangeOriginalOffsets() {
        val text = "  lo-lo‑lo  "
        val groups = groupVisualWords(text, listOf(LyricWord(text, 0, 8000)))
        assertEquals(listOf(2, 4, 5, 7, 8), groups.map { it.charStart })
        assertEquals(listOf(4, 5, 7, 8, 10), groups.map { it.charEnd })
        assertEquals(0f, groups[1].emphasisAt(2700L), 0f)
        assertEquals(0f, groups[3].emphasisAt(5700L), 0f)
        assertTrue(groups[2].emphasisAt(3900L) > 0.9f)
    }

    @Test
    fun piecewiseProgressSweepsContinuouslyAcrossSyllableBoundary() {
        val slices = listOf(
            VisualTimingSlice(startMs = 64_775L, endMs = 64_995L, startFraction = 0f, endFraction = 0.36f),
            VisualTimingSlice(startMs = 64_995L, endMs = 66_127L, startFraction = 0.36f, endFraction = 1f),
        )
        assertEquals(0f, evaluatePiecewiseProgress(slices, 64_775L, 66_127L, 64_775L), 0.001f)
        assertEquals(0.18f, evaluatePiecewiseProgress(slices, 64_775L, 66_127L, 64_885L), 0.01f)
        assertEquals(0.36f, evaluatePiecewiseProgress(slices, 64_775L, 66_127L, 64_995L), 0.001f)
        assertEquals(0.68f, evaluatePiecewiseProgress(slices, 64_775L, 66_127L, 65_561L), 0.01f)
        assertEquals(1f, evaluatePiecewiseProgress(slices, 64_775L, 66_127L, 66_127L), 0.001f)
    }
}
