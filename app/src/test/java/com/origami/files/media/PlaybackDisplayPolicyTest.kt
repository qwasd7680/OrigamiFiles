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
}
