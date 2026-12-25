package com.origami.files.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDisplayPolicyTest {

    @Test
    fun hidesUnsupportedOverlayWhenDolbyVisionFallbackRendersFrames() {
        // Simulates Dolby Vision Profile 7 where Tracks.Group.isSupported == false
        // while ExoPlayer falls back and renders the HEVC base layer.
        assertFalse(
            PlaybackDisplayPolicy.shouldShowUnsupportedVideoOverlay(
                hasVideoTrackGroups = true,
                anyVideoGroupSupported = false,
                anyVideoGroupSelected = false,
                firstFrameRendered = true,
                videoDecoderName = "c2.qti.hevc.decoder",
                videoWidth = 3840,
                videoHeight = 2160,
                isBuffering = false,
                explicitError = null,
            ),
        )
        assertFalse(
            PlaybackDisplayPolicy.shouldShowUnsupportedVideoOverlay(
                hasVideoTrackGroups = true,
                anyVideoGroupSupported = false,
                anyVideoGroupSelected = true,
                firstFrameRendered = false,
                videoDecoderName = null,
                videoWidth = 0,
                videoHeight = 0,
                isBuffering = false,
                explicitError = null,
            ),
        )
    }

    @Test
    fun hidesUnsupportedOverlayWhileBufferingOrWithoutVideoGroups() {
        assertFalse(
            PlaybackDisplayPolicy.shouldShowUnsupportedVideoOverlay(
                hasVideoTrackGroups = true,
                anyVideoGroupSupported = false,
                anyVideoGroupSelected = false,
                firstFrameRendered = false,
                videoDecoderName = null,
                videoWidth = 0,
                videoHeight = 0,
                isBuffering = true,
                explicitError = null,
            ),
        )
        assertFalse(
            PlaybackDisplayPolicy.shouldShowUnsupportedVideoOverlay(
                hasVideoTrackGroups = false,
                anyVideoGroupSupported = false,
                anyVideoGroupSelected = false,
                firstFrameRendered = false,
                videoDecoderName = null,
                videoWidth = 0,
                videoHeight = 0,
                isBuffering = false,
                explicitError = null,
            ),
        )
    }

    @Test
    fun showsUnsupportedOverlayOnlyForGenuineFailureOrExplicitError() {
        assertTrue(
            PlaybackDisplayPolicy.shouldShowUnsupportedVideoOverlay(
                hasVideoTrackGroups = true,
                anyVideoGroupSupported = false,
                anyVideoGroupSelected = false,
                firstFrameRendered = false,
                videoDecoderName = null,
                videoWidth = 0,
                videoHeight = 0,
                isBuffering = false,
                explicitError = null,
            ),
        )
        assertTrue(
            PlaybackDisplayPolicy.shouldShowUnsupportedVideoOverlay(
                hasVideoTrackGroups = true,
                anyVideoGroupSupported = true,
                anyVideoGroupSelected = true,
                firstFrameRendered = true,
                videoDecoderName = "c2.android.hevc.decoder",
                videoWidth = 1920,
                videoHeight = 1080,
                isBuffering = false,
                explicitError = "无法连接服务器",
            ),
        )
    }

    @Test
    fun clampsPipAspectRatioToLegalAndroidBounds() {
        assertEquals(16 to 9, PlaybackDisplayPolicy.clampPipAspectPair(0, 0))
        assertEquals(16 to 9, PlaybackDisplayPolicy.clampPipAspectPair(-1, 1080))
        for ((width, height) in listOf(1920 to 1080, 1080 to 1920, 3840 to 2160, 1280 to 720)) {
            val (w, h) = PlaybackDisplayPolicy.clampPipAspectPair(width, height)
            assertEquals(width * h, w * height)
        }
        assertEquals(4 to 3, PlaybackDisplayPolicy.clampPipAspectPair(4, 3))
        assertEquals(238 to 100, PlaybackDisplayPolicy.clampPipAspectPair(32, 9))
        assertEquals(42 to 100, PlaybackDisplayPolicy.clampPipAspectPair(9, 24))
    }

    @Test
    fun computesAdaptivePlayerHeightForMainstreamVideoRatios() {
        // 16:9 on 400x800 phone -> 225dp
        val h16x9 = PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(400f, 800f, 1920, 1080, VideoAspectMode.ADAPTIVE)
        assertEquals(225f, h16x9, 0.5f)

        // 2.39:1 cinema -> clamped to 2.15:1 (~186dp)
        val hCinema = PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(400f, 800f, 3840, 1606, VideoAspectMode.ADAPTIVE)
        assertEquals(400f / 2.15f, hCinema, 1f)

        // 4:3 -> expands nicely to ~300dp
        val h4x3 = PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(400f, 800f, 1440, 1080, VideoAspectMode.ADAPTIVE)
        assertEquals(300f, h4x3, 1f)

        // 9:16 portrait video -> expands taller capped at 60% screen height (480dp)
        val hPortrait = PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(400f, 800f, 1080, 1920, VideoAspectMode.ADAPTIVE)
        assertEquals(480f, hPortrait, 1f)

        // Fixed 4:3 & 16:9 modes
        assertEquals(300f, PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(400f, 800f, 1920, 1080, VideoAspectMode.RATIO_4_3), 0.5f)
        assertEquals(225f, PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(400f, 800f, 1080, 1920, VideoAspectMode.RATIO_16_9), 0.5f)

        // Unknown dimensions -> defaults cleanly to 16:9
        assertEquals(225f, PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(400f, 800f, 0, 0, VideoAspectMode.ADAPTIVE), 0.5f)
    }

    @Test
    fun resolvesLongPressBoostSpeed() {
        assertEquals(2f, PlaybackDisplayPolicy.resolveLongPressBoostSpeed(1f, 2f), 0.001f)
        assertEquals(2f, PlaybackDisplayPolicy.resolveLongPressBoostSpeed(1.5f, 2f), 0.001f)
        assertEquals(3f, PlaybackDisplayPolicy.resolveLongPressBoostSpeed(2f, 2f), 0.001f)
        assertEquals(2.5f, PlaybackDisplayPolicy.resolveLongPressBoostSpeed(1f, 2.5f), 0.001f)
        assertEquals(3f, PlaybackDisplayPolicy.resolveLongPressBoostSpeed(3f, 2f), 0.001f)
    }

    @Test
    fun computesHorizontalSeekTargetWithDurationAwareSensitivityAndClamping() {
        // Short 30s clip: full width scrubs 30s, half width scrubs 15s
        assertEquals(
            20_000L,
            PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(
                startPositionMs = 5_000L,
                durationMs = 30_000L,
                dragDeltaPx = 500f,
                containerWidthPx = 1000f,
            ),
        )
        // Clamps to 0 and durationMs
        assertEquals(
            0L,
            PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(5_000L, 30_000L, -800f, 1000f),
        )
        assertEquals(
            30_000L,
            PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(25_000L, 30_000L, 800f, 1000f),
        )

        // Mid-length 2m19s clip (139s): full width scrubs 90s -> half width = +45s
        assertEquals(
            59_000L,
            PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(14_000L, 139_000L, 500f, 1000f),
        )

        // Long 2h movie (7,200s): full width capped at 180s -> 1/3 width = +60s
        assertEquals(
            660_000L,
            PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(600_000L, 7_200_000L, 333.333f, 1000f),
        )

        // Non-positive duration/width returns safe clamped start
        assertEquals(12_000L, PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(12_000L, 0L, 200f, 1000f))
        assertEquals(12_000L, PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(12_000L, 60_000L, 200f, 0f))
    }

    @Test
    fun formatsSeekDeltaCleanly() {
        assertEquals("0s", PlaybackDisplayPolicy.formatSeekDelta(0L))
        assertEquals("0s", PlaybackDisplayPolicy.formatSeekDelta(500L))
        assertEquals("+12s", PlaybackDisplayPolicy.formatSeekDelta(12_000L))
        assertEquals("-5s", PlaybackDisplayPolicy.formatSeekDelta(-5_000L))
        assertEquals("+1m", PlaybackDisplayPolicy.formatSeekDelta(60_000L))
        assertEquals("-2m 05s", PlaybackDisplayPolicy.formatSeekDelta(-125_000L))
    }

    @Test
    fun computesPortraitPlayerHeightBoundsAcrossAspectRatios() {
        // 16:9 on 400x800: expanded=225, shrinks gently to 162 while playing, 56 while paused
        val b16x9 = PlaybackDisplayPolicy.computePortraitPlayerHeightBounds(400f, 800f, 1920, 1080, VideoAspectMode.ADAPTIVE)
        assertEquals(225f, b16x9.expandedDp, 0.5f)
        assertEquals(162f, b16x9.minPlayingDp, 0.5f)
        assertEquals(56f, b16x9.minimizedDp, 0.1f)

        // 4:3 on 400x800: expanded=300, shrinks cleanly to 16:9 (225) while playing, 56 while paused
        val b4x3 = PlaybackDisplayPolicy.computePortraitPlayerHeightBounds(400f, 800f, 1440, 1080, VideoAspectMode.ADAPTIVE)
        assertEquals(300f, b4x3.expandedDp, 0.5f)
        assertEquals(225f, b4x3.minPlayingDp, 0.5f)
        assertEquals(56f, b4x3.minimizedDp, 0.1f)

        // 9:16 vertical on 400x800: expanded=480, shrinks cleanly to 16:9 (225) while playing, 56 while paused
        val bVertical = PlaybackDisplayPolicy.computePortraitPlayerHeightBounds(400f, 800f, 1080, 1920, VideoAspectMode.ADAPTIVE)
        assertEquals(480f, bVertical.expandedDp, 1f)
        assertEquals(225f, bVertical.minPlayingDp, 0.5f)
        assertEquals(56f, bVertical.minimizedDp, 0.1f)

        // 2.39:1 ultrawide on 400x800: expanded=~186, floored at 156 while playing
        val bCinema = PlaybackDisplayPolicy.computePortraitPlayerHeightBounds(400f, 800f, 3840, 1606, VideoAspectMode.ADAPTIVE)
        assertEquals(400f / 2.15f, bCinema.expandedDp, 1f)
        assertEquals(156f, bCinema.minPlayingDp, 0.5f)
        assertEquals(56f, bCinema.minimizedDp, 0.1f)
    }

    @Test
    fun portraitScrollCollapsePlayingShrinksToCompactAndExpandsAtTop() {
        val expanded = 300f
        val minPlaying = 225f

        // Upward drag while playing shrinks down to minPlaying and stops there
        val step1 = PlaybackDisplayPolicy.consumePortraitPreScroll(
            deltaY = -120f,
            currentHeightPx = expanded,
            minAllowedHeightPx = minPlaying,
            expandedHeightPx = expanded,
            listAtTop = true,
        )
        assertEquals(minPlaying, step1.nextHeightPx, 0.01f)
        assertEquals(-75f, step1.consumedY, 0.01f)

        // Further upward drag while playing consumes 0 (passed to list)
        val step2 = PlaybackDisplayPolicy.consumePortraitPreScroll(
            deltaY = -80f,
            currentHeightPx = minPlaying,
            minAllowedHeightPx = minPlaying,
            expandedHeightPx = expanded,
            listAtTop = false,
        )
        assertEquals(minPlaying, step2.nextHeightPx, 0.01f)
        assertEquals(0f, step2.consumedY, 0.01f)

        // Downward drag while list is NOT at top consumes 0 (list scrolls first)
        val step3 = PlaybackDisplayPolicy.consumePortraitPreScroll(
            deltaY = 60f,
            currentHeightPx = minPlaying,
            minAllowedHeightPx = minPlaying,
            expandedHeightPx = expanded,
            listAtTop = false,
        )
        assertEquals(minPlaying, step3.nextHeightPx, 0.01f)
        assertEquals(0f, step3.consumedY, 0.01f)

        // Downward drag once list reaches top expands back to expanded
        val step4 = PlaybackDisplayPolicy.consumePortraitPreScroll(
            deltaY = 100f,
            currentHeightPx = minPlaying,
            minAllowedHeightPx = minPlaying,
            expandedHeightPx = expanded,
            listAtTop = true,
        )
        assertEquals(expanded, step4.nextHeightPx, 0.01f)
        assertEquals(75f, step4.consumedY, 0.01f)

        // Continuous post-scroll downward delta also expands smoothly
        val post = PlaybackDisplayPolicy.consumePortraitPostScroll(
            availableY = 40f,
            currentHeightPx = minPlaying,
            expandedHeightPx = expanded,
        )
        assertEquals(265f, post.nextHeightPx, 0.01f)
        assertEquals(40f, post.consumedY, 0.01f)
    }

    @Test
    fun portraitScrollCollapsePausedMinimizesToTopBarAndSettlesCleanly() {
        val expanded = 300f
        val minPlaying = 225f
        val minimized = 56f

        // Upward drag while paused collapses all the way down to minimized
        val collapsed = PlaybackDisplayPolicy.consumePortraitPreScroll(
            deltaY = -400f,
            currentHeightPx = expanded,
            minAllowedHeightPx = minimized,
            expandedHeightPx = expanded,
            listAtTop = true,
        )
        assertEquals(minimized, collapsed.nextHeightPx, 0.01f)
        assertEquals(-(expanded - minimized), collapsed.consumedY, 0.01f)

        // Minimized fraction ramps cleanly only below minPlaying
        assertEquals(0f, PlaybackDisplayPolicy.computeMinimizedFraction(expanded, minPlaying, minimized), 0.001f)
        assertEquals(0f, PlaybackDisplayPolicy.computeMinimizedFraction(minPlaying, minPlaying, minimized), 0.001f)
        assertEquals(0.5f, PlaybackDisplayPolicy.computeMinimizedFraction((minPlaying + minimized) / 2f, minPlaying, minimized), 0.001f)
        assertEquals(1f, PlaybackDisplayPolicy.computeMinimizedFraction(minimized, minPlaying, minimized), 0.001f)

        // Settle behavior while playing
        assertEquals(
            minPlaying,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(270f, -600f, true, true, expanded, minPlaying, minimized),
            0.01f,
        )
        assertEquals(
            expanded,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(250f, 600f, true, true, expanded, minPlaying, minimized),
            0.01f,
        )
        assertEquals(
            minPlaying,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(270f, 0f, true, false, expanded, minPlaying, minimized),
            0.01f,
        )

        // Settle behavior while paused at top
        assertEquals(
            minimized,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(150f, 0f, false, true, expanded, minPlaying, minimized),
            0.01f,
        )
        assertEquals(
            expanded,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(240f, 0f, false, true, expanded, minPlaying, minimized),
            0.01f,
        )
        assertEquals(
            minimized,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(250f, -500f, false, true, expanded, minPlaying, minimized),
            0.01f,
        )
        assertEquals(
            expanded,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(90f, 500f, false, true, expanded, minPlaying, minimized),
            0.01f,
        )

        // Settle behavior while paused and scrolled down (!listAtTop)
        assertEquals(
            minPlaying,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(minPlaying, 0f, false, false, expanded, minPlaying, minimized),
            0.01f,
        )
        assertEquals(
            minimized,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(minPlaying, -500f, false, false, expanded, minPlaying, minimized),
            0.01f,
        )
        assertEquals(
            minimized,
            PlaybackDisplayPolicy.computePortraitSettleTargetPx(110f, 0f, false, false, expanded, minPlaying, minimized),
            0.01f,
        )
    }
}
