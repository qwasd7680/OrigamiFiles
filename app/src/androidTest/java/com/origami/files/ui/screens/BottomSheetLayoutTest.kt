package com.origami.files.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.PinnedFolder
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.data.TransferType
import com.origami.files.data.UserPlaylist
import com.origami.files.data.VideoCatalog
import com.origami.files.data.VideoMediaType
import com.origami.files.data.VideoMetadataProvider
import com.origami.files.data.VideoScrapeCandidate
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BottomSheetLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun lastPlaylistCanBeSelectedAboveTheBottomInset() {
        val playlists = List(24) { UserPlaylist("id$it", "Playlist $it") }
        var selected: String? = null
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                AddTrackToPlaylistSheet(playlists, "/song.mp3", { selected = it }, {}, {})
            }
        }
        selectLastRow(playlists.lastIndex, playlists.last().name)
        compose.runOnIdle { assertEquals(playlists.last().id, selected) }
    }

    @Test fun videoResultsCanScrollDownToTheLastMatch() {
        val file = FileItem("/Cinema.mp4", "Cinema.mp4", false, 8000L, 0L)
        val video = VideoCatalog(listOf(file), emptyList()).groups.first()
        val matches = List(15) {
            VideoScrapeCandidate(VideoMetadataProvider.TMDB, "id$it", VideoMediaType.MOVIE, "Title $it")
        }
        var selected: VideoScrapeCandidate? = null
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                VideoMetadataSearchSheet(
                    target = video,
                    hasExistingMatch = false,
                    hasTmdbKey = true,
                    searchState = VideoMetadataSearchState(candidates = matches, searchedOnce = true),
                    onQueryChange = {},
                    onFilterChange = {},
                    onSearch = {},
                    onSelectCandidate = { selected = it },
                    onClearMatch = {},
                    onOpenScrapeSettings = {},
                    onDismiss = {},
                )
            }
        }
        selectLastRow(matches.lastIndex, matches.last().title)
        compose.runOnIdle { assertEquals(matches.last(), selected) }
    }

    @Test fun savedMediaFoldersCannotPushTheAddButtonOutOfReach() {
        val saved = List(20) { MediaLibraryFolder("/Music/$it", "Album $it") }
        var added: MediaFolderKind? = null
        compose.setContent {
            OrigamiTheme(ThemeSettings(textScale = 1.4f)) {
                AddMediaFolderSheet(
                    pickerState = FolderPickerState(isOpen = true, isRemote = false, currentLocalPath = "/Music"),
                    rootPath = "/Music",
                    savedFolders = saved,
                    folderCounts = emptyMap(),
                    remoteServers = emptyList(),
                    onSwitchMode = {},
                    onSelectServer = {},
                    onAddRemoteServer = {},
                    onEnterFolder = {},
                    onNavigateUp = {},
                    onRetry = {},
                    onConfirmAdd = { added = it },
                    onScanFolder = {},
                    onCycleFolderKind = {},
                    onRemoveFolder = {},
                    onDismiss = {},
                )
            }
        }
        val add = compose.onNodeWithText(context.getString(R.string.player_add_and_scan_folder))
        val button = add.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("/Music").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.player_folder_type)).assertIsDisplayed()
        assertEquals(button, add.fetchSemanticsNode().boundsInRoot)
        add.performClick()
        compose.runOnIdle { assertEquals(MediaFolderKind.BOTH, added) }
    }

    @Test fun remoteActionRemainsReachableBelowPinnedFolders() {
        val folders = List(25) { PinnedFolder("/Local/$it", "Folder $it") }
        var add = false
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                ManagePinnedFoldersSheet("/Local", folders, null, {}, {}, { _, _ -> }, { add = true }, {})
            }
        }
        val name = context.getString(R.string.browser_add_remote_server)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(name))
        compose.onNodeWithText(name).assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(add) }
    }

    @Test fun finalTransferHasRoomBelowItsProgressIndicator() {
        val jobs = List(20) {
            TransferTask("job$it", "File $it", TransferType.COPY, FileCategory.AUDIO, status = TransferStatus.COMPLETED)
        }
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                TransferSheet(jobs, {}, {}, {})
            }
        }
        val list = compose.onNode(hasScrollToIndexAction()).performScrollToIndex(jobs.lastIndex)
        val title = compose.onNodeWithText(jobs.last().title, substring = true).assertIsDisplayed()
        val gap = list.fetchSemanticsNode().boundsInRoot.bottom - title.fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(with(compose.density) { gap.toDp() } > 36.dp)
    }

    private fun selectLastRow(index: Int, label: String) {
        val list = compose.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
        val row = compose.onNodeWithText(label).assertIsDisplayed()
        val gap = list.fetchSemanticsNode().boundsInRoot.bottom - row.fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(with(compose.density) { gap.toDp() } >= 20.dp)
        row.performClick()
    }
}
