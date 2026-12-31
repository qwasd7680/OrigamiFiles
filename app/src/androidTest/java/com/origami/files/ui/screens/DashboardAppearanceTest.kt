package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.ui.components.FilePreviewTopBar
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.PlayerLibraryScreenShell
import com.origami.files.ui.components.PrismSwitchRow
import com.origami.files.ui.screens.preview.ApkProcessingDialog
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.PlayerHomeCardId
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DashboardAppearanceTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun hiddenCardsRemainRecoverableEvenWhenTheDashboardIsEmpty() {
        val id = PlayerHomeCardId.MUSIC_PICKS
        val label = context.getString(id.titleRes)
        var edit by mutableStateOf(false)
        var hidden by mutableStateOf(emptySet<PlayerHomeCardId>())
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                PlayerHomeScreen(
                    state = PlayerLibraryUiState(),
                    mediaFolders = emptyList(),
                    cardOrder = listOf(id),
                    hiddenCards = hidden,
                    editMode = edit,
                    onToggleEditMode = { edit = !edit },
                    onMoveCard = { _, _ -> error("No adjacent card") },
                    onToggleCardVisibility = { card ->
                        hidden = if (card in hidden) hidden - card else hidden + card
                    },
                    hasAllFilesAccess = true,
                    onRequestPermission = {},
                    onScanAll = {},
                    onScanFolder = {},
                    onCancelScan = {},
                    onOpenFolderPicker = {},
                    onOpenFolderInPlayer = {},
                    onRemoveFolder = {},
                    onPlayVideo = {},
                    onPlayMusic = { _, _ -> },
                    onShuffleMusic = {},
                    onSeeAllVideos = {},
                    onSeeAllMusic = {},
                    bottomPadding = PaddingValues(0.dp),
                )
            }
        }
        fun button(res: Int) = compose.onNodeWithContentDescription(context.getString(res))
        fun cardAction(res: Int) = compose.onNodeWithContentDescription(context.getString(res) + " · " + label)
        button(R.string.home_edit_cards).performClick()
        cardAction(R.string.common_move_up).assertIsNotEnabled()
        cardAction(R.string.common_move_down).assertIsNotEnabled()
        cardAction(R.string.common_hide).performClick()
        button(R.string.common_done).performClick()
        compose.runOnIdle { assertTrue(id in hidden) }
        compose.onNodeWithText(label).assertDoesNotExist()
        button(R.string.home_edit_cards).performClick()
        cardAction(R.string.common_show).performClick()
        button(R.string.common_done).performClick()
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    @Test fun switchRowHasOneAccessibleActionAndTogglesOnce() {
        var checked by mutableStateOf(false)
        var changes = 0
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                PrismSwitchRow(
                    title = "History",
                    checked = checked,
                    leadingIcon = Icons.Rounded.History,
                    leadingPlateColor = AppAccents.purple,
                    onCheckedChange = {
                        changes++
                        checked = it
                    },
                )
            }
        }
        compose.onNode(isToggleable()).assertIsOff()
        compose.onNodeWithText("History").performClick()
        compose.onNode(isToggleable()).assertIsOn()
        compose.runOnIdle { assertEquals(1, changes) }
    }

    @Test fun addingFoldersStaysReachableWhileScrollingThroughSources() {
        var added = 0
        val folders = List(12) { MediaLibraryFolder("/Music/$it", "Folder $it") }
        compose.setContent {
            OrigamiTheme(ThemeSettings(textScale = 1.4f)) {
                Box(Modifier.width(320.dp)) {
                    MediaSourceChipRow(
                        selectedKey = PlayerBrowseState.SOURCE_ALL,
                        showLocalChip = true,
                        localLabel = "Local music",
                        folders = folders,
                        onSelectSource = {},
                        onAddFolder = { added++ },
                    )
                }
            }
        }
        val add = compose.onNodeWithText(context.getString(R.string.player_add_folder_short))
        val initial = add.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Folder 11").performScrollTo().assertIsDisplayed()
        assertEquals(initial, add.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        add.performClick()
        compose.runOnIdle { assertEquals(1, added) }
    }

    @Test fun libraryFiltersAndScanStatusScrollAwayWithTheHeader() {
        val label = context.getString(R.string.player_reading_tags_title, "Media")
        var cancelled = false
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                PlayerLibraryScreenShell(
                    title = "Library",
                    subtitle = "Music",
                    listState = rememberLazyListState(),
                    contentPadding = PaddingValues(0.dp),
                    headerActions = {},
                    topBanner = {
                        ScanProgressBanner(
                            progress = PlayerScanProgress(isScanning = true, folderLabel = "Media", isReadingTags = true),
                            onCancel = { cancelled = true },
                        )
                    },
                    filterRow = { Text("Sources") },
                ) {
                    items(60) { Text("Song $it", Modifier.height(64.dp)) }
                }
            }
        }
        compose.onNodeWithText(label).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.player_stop_scan)).performClick()
        compose.runOnIdle { assertTrue(cancelled) }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(35)
        compose.onNodeWithText("Library").assertIsNotDisplayed()
        compose.onNodeWithText("Sources").assertIsNotDisplayed()
        compose.onNodeWithText(label).assertIsNotDisplayed()
        list.performScrollToIndex(0)
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    @Test fun progressPillUpdatesInPlaceAndDisappearsWhenFinished() {
        var opened = false
        var task by mutableStateOf<ProgressPillInfo?>(null)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                Box(Modifier.fillMaxSize()) { LiveProgressPill(task, 16.dp) }
            }
        }
        compose.runOnIdle {
            task = ProgressPillInfo("File", "10%", 0.1f, TextOverflow.MiddleEllipsis) { opened = true }
        }
        compose.onNodeWithText("10%").assertIsDisplayed()
        compose.runOnIdle { task = task?.copy(metric = "90%", progress = 0.9f) }
        compose.onNodeWithText("90%").performClick()
        compose.runOnIdle {
            assertTrue(opened)
            task = null
        }
        compose.onNodeWithText("File").assertDoesNotExist()
    }

    @Test fun documentActionsLeaveRoomForTheFilenameAndExtension() {
        val name = "quarterly-report-with-a-very-long-name-and-a-date-2026-12-31.xlsx"
        compose.setContent {
            OrigamiTheme(ThemeSettings(textScale = 1.4f)) {
                Box(Modifier.width(320.dp)) {
                    FilePreviewTopBar(
                        title = name,
                        subtitle = "XLSX",
                        onBack = {},
                        actionCount = 4,
                        typeBadge = true,
                    ) {
                        repeat(4) { GlassCircleButton(Icons.Rounded.History, "Action $it", {}) }
                    }
                }
            }
        }
        val title = compose.onNodeWithText(name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val first = compose.onNodeWithContentDescription("Action 0").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithContentDescription("Action 3").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Actions crowded the title", first.top >= title.bottom && last.top >= title.bottom)
        assertTrue("No room for the extension", title.width > first.width * 3)
    }

    @Test fun processingUsesAModalWindowAndKeepsTheOperationLabel() {
        var running by mutableStateOf(true)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                if (running) ApkProcessingDialog("Build package")
            }
        }
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText("Build package").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.apk_toolkit_processing)).assertIsDisplayed()
        compose.runOnIdle { running = false }
        compose.onNode(isDialog()).assertDoesNotExist()
    }
}
