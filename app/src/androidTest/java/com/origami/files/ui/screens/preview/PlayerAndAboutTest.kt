package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.FileItem
import com.origami.files.data.OnlineLyricCandidate
import com.origami.files.data.OnlineLyricProvider
import com.origami.files.data.ParsedLyrics
import com.origami.files.media.AudioLoopMode
import com.origami.files.media.OnlineLyricsSearchState
import com.origami.files.ui.screens.AboutScreen
import com.origami.files.ui.screens.PlayerBrowseState
import com.origami.files.ui.screens.PlayerMusicScreen
import com.origami.files.ui.screens.PlayerScanProgress
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlayerAndAboutTest {
    @get:Rule val compose = createComposeRule()

    private val colors = ImmersivePlayerColors(
        Color.Black, Color.Black, Color.Black, Color.Cyan, Color.Cyan, Color.Cyan,
        Color.Black, Color.DarkGray, Color.DarkGray, Color.Gray, Color.White, Color.LightGray,
    )

    @Test fun avatarOpensInteractiveControlsWithoutOpeningGithub() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var openedUrl: String? = null
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                AboutScreen(
                    updateState = AppUpdateState.Idle,
                    onBack = {},
                    onCheckUpdate = {},
                    onDownloadUpdate = {},
                    onCancelDownload = {},
                    onInstallUpdate = {},
                    onOpenUrl = { openedUrl = it },
                    onCopyText = { _, _ -> },
                    bottomPadding = PaddingValues(0.dp),
                )
            }
        }
        val avatar = context.getString(R.string.about_avatar_cd, AppUpdateRepository.REPO_OWNER)
        val hide = context.getString(R.string.state_hide_details)
        compose.onNodeWithContentDescription(hide).assertDoesNotExist()
        compose.onNodeWithContentDescription(avatar).performScrollTo().performClick()
        val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        slider.performScrollTo().assertIsDisplayed()
        val wave = compose.onNodeWithContentDescription(context.getString(R.string.about_wave_animation))
        wave.assertIsOn()
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        wave.assertIsOff()
        compose.onNodeWithContentDescription(hide).performClick().assertDoesNotExist()
        compose.onNodeWithContentDescription(avatar).performClick()
        wave.assertIsOff().performClick().assertIsOn()
        compose.onNodeWithContentDescription(hide).performClick().assertDoesNotExist()
        compose.runOnIdle { assertTrue(openedUrl == null) }
        compose.onNodeWithText(context.getString(R.string.about_github_profile)).performClick()
        compose.runOnIdle { assertTrue(openedUrl?.endsWith("/" + AppUpdateRepository.REPO_OWNER) == true) }
    }

    @Test fun automaticUpdateCheckCanBeChangedFromAbout() {
        var enabled = false
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                AboutScreen(
                    updateState = AppUpdateState.Idle,
                    onBack = {},
                    onCheckUpdate = {},
                    onDownloadUpdate = {},
                    onCancelDownload = {},
                    onInstallUpdate = {},
                    onOpenUrl = {},
                    onCopyText = { _, _ -> },
                    bottomPadding = PaddingValues(0.dp),
                    autoCheckUpdates = false,
                    onToggleAutoCheckUpdates = { enabled = it },
                )
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val label = context.getString(R.string.settings_auto_update_title)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
        compose.onNodeWithText(label).assertIsOff().performClick()
        compose.runOnIdle { assertTrue(enabled) }
    }

    @Test fun albumPlayButtonAndDetailsAreSeparateActions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tracks = listOf("10.mp3", "2.mp3").map {
            FileItem("/$it", it, false, 12, 0, mediaAlbum = "Test record", mediaArtist = "Test artist")
        }
        var queue = emptyList<String>()
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                PlayerMusicScreen(
                    browse = PlayerBrowseState(visibleItems = tracks),
                    scanProgress = PlayerScanProgress(),
                    mediaFolders = emptyList(),
                    playlists = emptyList(),
                    allMusicTracks = tracks,
                    activeTrackPath = null,
                    onSelectSource = {},
                    onSearchQueryChange = {},
                    onScanAll = {},
                    onCancelScan = {},
                    onOpenFolderPicker = {},
                    onPlayMusic = { _, songs -> queue = songs.map { it.name } },
                    onCreatePlaylist = { _, _ -> },
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onAddTracksToPlaylist = { _, _ -> },
                    onRemoveTrackFromPlaylist = { _, _ -> },
                    bottomPadding = PaddingValues(0.dp),
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.player_view_albums_meta)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.player_play_all)).performScrollTo().performClick()
        compose.runOnIdle { assertTrue("Unexpected album queue: $queue", queue == listOf("2.mp3", "10.mp3")) }
        compose.onNodeWithText("Test record").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.player_stat_year)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.common_back)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.player_play_all)).performScrollTo().assertIsDisplayed()
    }

    @Test fun portraitCoverDrawsOutsideArtworkAndStillOpensLyrics() {
        var tapped = false
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                Box(Modifier.fillMaxSize().background(Color.Gray)) {
                    CoverStageContent(
                        bitmap = remember { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
                            eraseColor(android.graphics.Color.WHITE)
                        } },
                        title = "Album",
                        subtitle = "Artist",
                        specBadge = "",
                        isPlaying = true,
                        lyrics = ParsedLyrics(emptyList(), false),
                        activeLyricIndex = -1,
                        positionMs = remember { mutableLongStateOf(0L) },
                        colors = colors,
                        onToggleLyrics = { tapped = true },
                    )
                }
            }
        }
        val art = compose.onNodeWithContentDescription("Album")
        assertShadowBelow("Album")
        art.performClick()
        compose.runOnIdle { assertTrue(tapped) }
    }

    @Test fun compactCoverKeepsItsShadowWhilePaused() {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                Box(Modifier.fillMaxSize().background(Color.Gray), contentAlignment = Alignment.Center) {
                    AlbumArtworkCard(
                        bitmap = remember { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888) },
                        title = "Compact",
                        size = 160.dp,
                        scale = 0.94f,
                        colors = colors,
                        badgeSize = 64.dp,
                        compact = true,
                        onClick = {},
                    )
                }
            }
        }
        assertShadowBelow("Compact")
    }

    @Test fun landscapeCoverStaysSquareWhenTheControlsNeedMoreHeight() {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                Box(Modifier.size(240.dp, 118.dp), contentAlignment = Alignment.Center) {
                    AlbumArtworkCard(
                        bitmap = remember { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888) },
                        title = "Landscape",
                        size = 160.dp,
                        scale = 1f,
                        colors = colors,
                        badgeSize = 64.dp,
                        compact = true,
                        onClick = {},
                    )
                }
            }
        }
        val artwork = compose.onNodeWithContentDescription("Landscape").assertIsDisplayed()
        val bounds = artwork.fetchSemanticsNode().boundsInRoot
        assertEquals(bounds.height, bounds.width, 1f)
    }

    @Test fun allPlaybackActionsRemainAvailableOnNarrowScreens() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var queueOpened = false
        compose.setContent {
            OrigamiTheme(ThemeSettings(textScale = 1.4f)) {
                Box(Modifier.width(320.dp)) {
                    PlayerSeekAndDock(
                        compact = false,
                        positionMs = 100L,
                        displayPositionMs = 100L,
                        durationMs = 1000L,
                        scrubbing = false,
                        scrubFraction = 0f,
                        trackIndex = 0,
                        trackCount = 2,
                        isPlaying = true,
                        loopMode = AudioLoopMode.LIST,
                        colors = colors,
                        onScrubChange = {},
                        onScrubFinish = {},
                        onCycleLoop = {},
                        onPrevious = {},
                        onTogglePlay = {},
                        onNext = {},
                        onOpenPlaylist = { queueOpened = true },
                    )
                }
            }
        }
        val buttons = listOf(
            R.string.repeat_list, R.string.media_prev, R.string.media_pause,
            R.string.media_next, R.string.audio_playlist_cd,
        ).map { compose.onNodeWithContentDescription(context.getString(it)) }
        buttons.forEach { it.assertIsDisplayed().assertWidthIsAtLeast(44.dp) }
        buttons.last().performClick()
        compose.runOnIdle { assertTrue(queueOpened) }
    }

    @Test fun lyricResultsReachTheNavigationInsetAndLeaveTheLastResultSelectable() {
        val candidates = List(10) { index ->
            OnlineLyricCandidate(
                id = index.toString(),
                title = "Result $index",
                artist = "Artist",
                provider = OnlineLyricProvider.LRCLIB,
            )
        }
        var selected: OnlineLyricCandidate? = null
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                OnlineLyricsSearchSheet(
                    state = OnlineLyricsSearchState(candidates = candidates, searchedOnce = true),
                    hasOnlineLyricOverride = false,
                    colors = sheetColors,
                    onQueryChange = {},
                    onSearch = {},
                    onSelect = { selected = it },
                    onRestoreLocal = {},
                    onDismiss = {},
                )
            }
        }
        selectLastRow(candidates.lastIndex, candidates.last().title)
        compose.runOnIdle { assertEquals(candidates.last(), selected) }
    }

    @Test fun queueUsesAlbumColorsThroughTheInsetAndLeavesTheLastTrackSelectable() {
        val tracks = List(12) { FileItem("/$it.mp3", "$it.mp3", false, 42L, 0L, mediaTitle = "Track $it") }
        var selected = -1
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                AudioPlaylistSheet(tracks, 0, sheetColors, onSelect = { selected = it }, onDismiss = {})
            }
        }
        selectLastRow(tracks.lastIndex, tracks.last().displayMediaTitle)
        compose.runOnIdle { assertEquals(tracks.lastIndex, selected) }
    }

    private val sheetColors = colors.copy(bgMid = Color(0xFF523052))

    private fun selectLastRow(index: Int, label: String) {
        val list = compose.onNode(hasScrollToIndexAction()).assertIsDisplayed()
        val bounds = list.fetchSemanticsNode().boundsInRoot
        val pixels = compose.onNode(isDialog()).captureToImage().toPixelMap()
        val x = bounds.center.x.toInt()
        val edge = pixels[x, bounds.bottom.toInt() - 1]
        assertEquals(sheetColors.bgMid.red, edge.red, 0.03f)
        assertEquals(sheetColors.bgMid.green, edge.green, 0.03f)
        assertEquals(sheetColors.bgMid.blue, edge.blue, 0.03f)

        // Three-button navigation can darken the inset. The test palette's purple
        // tint must still show through instead of the default neutral sheet color.
        val inset = pixels[x, pixels.height - 1]
        assertTrue("Missing album tint in $inset", minOf(inset.red, inset.blue) > inset.green + 0.04f)

        list.performScrollToIndex(index)
        val last = compose.onNodeWithText(label).assertIsDisplayed()
        val row = last.fetchSemanticsNode().boundsInRoot
        val bottomGap = with(compose.density) { (bounds.bottom - row.bottom).toDp() }
        assertTrue("Last row overlaps the bottom fade", bottomGap >= 20.dp)
        last.performClick()
    }

    private fun assertShadowBelow(title: String) {
        val bounds = compose.onNodeWithContentDescription(title).fetchSemanticsNode().boundsInRoot
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val x = bounds.center.x.toInt()
        val y = bounds.bottom.toInt() + 2
        val below = pixels[x, y]
        assertTrue("Missing shadow below cover: $below", below.green < Color.Gray.green - 0.04f)
    }
}
