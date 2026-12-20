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
        assertEquals(4 to 3, PlaybackDisplayPolicy.clampPipAspectPair(4, 3))
        assertEquals(238 to 100, PlaybackDisplayPolicy.clampPipAspectPair(32, 9))
        assertEquals(42 to 100, PlaybackDisplayPolicy.clampPipAspectPair(9, 24))
    }
}
