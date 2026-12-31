package com.origami.files.ui.screens.preview

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.LyricsParser
import com.origami.files.media.alignment.AlignmentStorageInfo
import com.origami.files.ui.screens.LyricTimingScreen
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class LyricTimingControlTest {
    @get:Rule val compose = createComposeRule()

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
}
