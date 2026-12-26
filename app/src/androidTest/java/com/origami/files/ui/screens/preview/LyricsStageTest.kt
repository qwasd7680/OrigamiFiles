package com.origami.files.ui.screens.preview

import com.origami.files.media.PlaybackBridge
import com.origami.files.media.ActivePlaybackNotification
import com.origami.files.media.alignment.AlignmentStorageInfo
import com.origami.files.ui.screens.LyricTimingScreen
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.origami.files.data.LyricsParser
import com.origami.files.data.FileItem
import com.origami.files.R
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assume.assumeTrue
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LyricsStageTest {
    @get:Rule val compose = createComposeRule()

    private val lyrics = LyricsParser.parse("""
        <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
          <p begin="0s" end="3s"><span begin="0s" end="0.3s">Fly</span> <span begin="0.3s" end="2.5s">high</span> <span begin="2.5s" end="3s">now</span><span ttm:role="x-translation" xml:lang="zh-Hans">高飞</span><span ttm:role="x-translation" xml:lang="ja">飛んで</span></p>
          <p begin="3s">Next line</p>
        </div></body></tt>
    """.trimIndent())

    @Test fun heldWordBloomsWithoutReflowingNeighbors() {
        val position = mutableLongStateOf(300L)
        compose.setContent {
            KaraokeLyricLineText(
                line = lyrics.lines.first(), positionMs = position, activeColor = Color.White,
                inactiveColor = Color.Gray, glowColor = Color.Cyan,
                style = TextStyle(fontSize = 26.sp, lineHeight = 40.sp), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().background(Color.Black),
            )
        }
        val node = compose.onNodeWithText("Fly high now")
        val beforeLayouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(beforeLayouts) }
        val beforeLayout = beforeLayouts.single()
        val before = node.captureToImage().toPixelMap()
        compose.runOnIdle { position.longValue = 1700L }
        val afterLayouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(afterLayouts) }
        val afterLayout = afterLayouts.single()
        val during = node.captureToImage().toPixelMap()
        assertEquals(before.width, during.width)
        assertEquals(before.height, during.height)
        // Neighboring glyphs never reflow when a held word scales & blooms
        assertEquals(beforeLayout.getBoundingBox(0), afterLayout.getBoundingBox(0))
        assertEquals(beforeLayout.getBoundingBox(9), afterLayout.getBoundingBox(9))
        var changed = 0
        for (y in 0 until before.height) for (x in 0 until before.width) {
            if (before[x, y] != during[x, y]) changed++
        }
        assertTrue(changed > 50)
    }

    private val colors = ImmersivePlayerColors(
        Color.Black, Color.Black, Color.Black, Color.Cyan, Color.Cyan, Color.Cyan,
        Color.Black, Color.DarkGray, Color.DarkGray, Color.Gray, Color.White, Color.LightGray,
    )

    @Test fun enablingAndDisablingTimingRestoresSource() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("nlaFixture"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = requireNotNull(args.getString("nlaFixture"))
        val audio = File(context.filesDir, "$name.wav")
        val track = FileItem(audio.path, audio.name, false, audio.length(), audio.lastModified())
        val source = LyricsParser.parse(File(context.filesDir, "$name.txt").readText())
        var timingEnabled by mutableStateOf(false)
        var latestHasWords = false
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                val timing = rememberLyricTiming(track, source, 0L, enabled = timingEnabled)
                latestHasWords = timing.lyrics.hasWordTiming
                LyricsStageContent(
                    bitmap = null, title = "Test", subtitle = "", lyrics = timing.lyrics,
                    activeLyricIndex = 0, positionMs = remember { mutableLongStateOf(0L) },
                    colors = colors, hasOnlineLyricOverride = false, translationChoice = "auto",
                    onTranslationChange = {}, onBackToCover = {}, onSeekTo = {},
                    onSearchOnlineLyrics = {}, onRestoreLocalLyrics = {},
                    timingStatusLabel = timing.statusLabel,
                )
            }
        }
        compose.runOnIdle { timingEnabled = true }
        compose.waitUntil(20_000) { latestHasWords }
        compose.runOnIdle { timingEnabled = false }
        compose.runOnIdle { assertTrue(!latestHasWords) }
    }

    @Test fun lyricTimingSettingsScreenTogglesMasterSwitch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var enabled by mutableStateOf(false)
        val info = AlignmentStorageInfo(
            supported = true,
            modelsInstalled = true,
            installedBytes = 8_661_328L,
            expectedModelBytes = 8_661_328L,
            cachedTracks = 3,
            cacheBytes = 12_288L,
            activeAbi = "arm64-v8a",
        )
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                LyricTimingScreen(
                    enabled = enabled,
                    onToggleEnabled = { enabled = it },
                    onOpenUrl = {},
                    onShowBanner = { _, _ -> },
                    onBack = {},
                    bottomPadding = PaddingValues(),
                    storageInfoOverride = info,
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.timing_master_switch_title)).performClick()
        compose.runOnIdle { assertTrue(enabled) }
        compose.onNodeWithText(context.getString(R.string.timing_pill_ready)).assertExists()
    }

    @Test fun consecutiveAutomaticScrollsKeepTheActiveLineAtTheSameHeight() {
        val song = LyricsParser.parse((0..30).joinToString("\n") { "[00:$it.00]Verse $it" })
        var index by mutableStateOf(10)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                LyricsStageContent(
                    bitmap = null, title = "Test", subtitle = "", lyrics = song,
                    activeLyricIndex = index, positionMs = remember { mutableLongStateOf(0L) },
                    colors = colors, hasOnlineLyricOverride = false, translationChoice = "auto",
                    onTranslationChange = {}, onBackToCover = {}, onSeekTo = {},
                    onSearchOnlineLyrics = {}, onRestoreLocalLyrics = {},
                )
            }
        }
        val anchor = compose.onNodeWithText("Verse 10").fetchSemanticsNode().boundsInRoot.top
        for (next in 11..13) {
            compose.runOnIdle { index = next }
            val top = compose.onNodeWithText("Verse $next").fetchSemanticsNode().boundsInRoot.top
            assertEquals(anchor, top, 3f)
        }
    }

    @Test fun bilingualLyricsDoNotShowATranslationButtonInEitherLayout() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val label = context.getString(com.origami.files.R.string.audio_translation_language)
        var compact by mutableStateOf(false)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                LyricsStageContent(
                    bitmap = null, title = "Test", subtitle = "", lyrics = lyrics, activeLyricIndex = 0,
                    positionMs = remember { mutableLongStateOf(0L) }, colors = colors,
                    hasOnlineLyricOverride = false, translationChoice = "auto", onTranslationChange = {},
                    compactHeader = compact,
                    onBackToCover = {}, onSeekTo = {}, onSearchOnlineLyrics = {}, onRestoreLocalLyrics = {},
                )
            }
        }
        for (compactHeader in listOf(false, true)) {
            compose.runOnIdle { compact = compactHeader }
            compose.onNodeWithText("Fly high now", useUnmergedTree = true).assertExists()
            compose.onNodeWithContentDescription(label, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test fun pendingPlaybackStartHandlesImmediateStopAndRestart() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val playing = ActivePlaybackNotification("Test", "", isPlaying = true)
        compose.setContent { androidx.compose.material3.Text("Playback service test") }
        compose.runOnIdle {
            PlaybackBridge.syncBackgroundService(context, playing)
            assertTrue(PlaybackBridge.awaitingStart)
            PlaybackBridge.syncBackgroundService(context, null)
        }
        compose.waitUntil(10_000) { !PlaybackBridge.awaitingStart && PlaybackBridge.foregroundService == null }
        compose.runOnIdle { PlaybackBridge.syncBackgroundService(context, playing) }
        compose.waitUntil(10_000) { PlaybackBridge.foregroundService != null }
        compose.runOnIdle {
            PlaybackBridge.syncBackgroundService(context, playing.copy(isPlaying = false))
            assertTrue(!PlaybackBridge.awaitingStart)
            PlaybackBridge.syncBackgroundService(context, null)
        }
    }

}
