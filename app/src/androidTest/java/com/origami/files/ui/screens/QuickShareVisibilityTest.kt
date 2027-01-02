package com.origami.files.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.SortField
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class QuickShareVisibilityTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = FileItem("/local/sample.txt", "sample.txt", false, 64L, 0L)
    private var shared = emptyList<String>()
    private var compression: Pair<List<String>, Boolean>? = null

    @Test fun unsupportedDeviceKeepsHomeSearchWithoutNearbyButton() {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                HomeScreen(
                    volumes = emptyList(), categorySummaries = emptyList(), recentFiles = emptyList(),
                    transferTasks = emptyList(), scanResult = null, isScanning = false, showHiddenFiles = false,
                    ftpEnabled = false, rootModeEnabled = false, smbConnections = emptyList(),
                    cardOrder = emptyList(), hiddenCards = emptySet(), editMode = false, onToggleEditMode = {},
                    onMoveCard = { _, _ -> }, onToggleCardVisibility = {}, onSearchClick = {}, onScanClick = {},
                    onOpenLargeFiles = {}, onOpenCleanableFiles = {}, onCategoryClick = {}, onVolumeClick = {},
                    onOpenPath = {}, onRecentClick = {}, onShowAllRecent = {}, onToggleHidden = {}, onToggleFtp = {},
                    onToggleRoot = {}, onOpenSmb = {}, onEditSmb = {}, onAddSmb = {}, onOpenTransfers = {},
                    onQuickShare = null, hasAllFilesAccess = true, onRequestPermission = {}, bottomPadding = PaddingValues(),
                )
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.common_search)).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.nearby_title)).assertDoesNotExist()
    }

    private fun showBrowser(
        selected: Boolean = false,
        entries: List<FileItem> = listOf(file),
        archive: Boolean = false,
        grid: Boolean = false,
    ) {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                BrowserScreen(
                    state = BrowserState(
                        currentPath = "/local", items = entries,
                        activeZipPath = if (archive) "/local/archive.zip" else null,
                        selectedPaths = if (selected) entries.mapTo(mutableSetOf()) { it.path } else emptySet(),
                    ),
                    rootPath = "/local", rootModeEnabled = false, smbConnections = emptyList(), gridView = grid,
                    sortField = SortField.NAME, sortAscending = true, clipboard = null, onNavigateUp = {},
                    onOpenDirectory = {}, onJumpToPath = { false }, onOpenZipEntry = { _, _ -> },
                    onOpenSmb = { _, _ -> }, onEditSmb = {}, onAddSmb = {}, onRefresh = {}, onToggleGridView = {},
                    onSetSort = { _, _ -> }, onSearchActiveChange = {}, onSearchQueryChange = {},
                    onOpenItem = { _, _ -> }, onToggleSelect = {}, onSelectAll = {}, onClearSelection = {},
                    onShowDetails = {}, onCreateFolder = {}, onCreateTextFile = {}, onRenameItem = { _, _ -> },
                    onUploadFiles = {}, onDownloadSmbItem = {}, onCopySelected = {}, onMoveSelected = {},
                    onShareSelected = { shared = it }, onOpenQuickShare = null, onShareNearby = null,
                    onCompressSelected = { paths, _, offerShare -> compression = paths to offerShare },
                    onExtractSelected = {}, onDeleteSelected = {},
                    onPasteHere = {}, onClearClipboard = {}, onExtractZipHere = {}, bottomPadding = PaddingValues(),
                )
            }
        }
    }

    @Test fun mixedSelectionDoesNotSilentlyOmitAFolder() {
        val folder = FileItem("/local/docs", "docs", true, 0L, 0L)
        showBrowser(selected = true, entries = listOf(folder, file))
        val share = compose.onNodeWithText(context.getString(R.string.common_share))
        share.performClick()
        compose.onNodeWithText(context.getString(R.string.file_share_has_folders)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_cancel)).performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), shared) }
        share.performClick()
        compose.onNodeWithText(context.getString(R.string.file_share_files_only, 1)).performClick()
        compose.runOnIdle { assertEquals(listOf(file.path), shared) }
    }

    @Test fun folderOnlyOffersCompressionAndCannotSendEmptyShare() {
        val folder = FileItem("/local/docs", "docs", true, 0L, 0L)
        showBrowser(selected = true, entries = listOf(folder))
        compose.onNodeWithText(context.getString(R.string.common_share)).performClick()
        compose.onNodeWithText(context.getString(R.string.file_share_files_only, 0)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.file_share_compress)).performClick()
        compose.onNodeWithText(context.getString(R.string.browser_compress_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.browser_compress_confirm)).performClick()
        compose.runOnIdle {
            assertEquals(listOf(folder.path) to true, compression)
            assertEquals(emptyList<String>(), shared)
        }
    }

    @Test fun archiveEntriesKeepPreviewAndDetailsWithoutFakeSelection() {
        showBrowser(entries = listOf(file.copy(isVirtualZipEntry = true)), archive = true, grid = true)
        compose.onNodeWithText(context.getString(R.string.file_archive_extract_all)).assertIsDisplayed()
        compose.onNodeWithText(file.name).performTouchInput { longClick() }
        compose.onNodeWithText(context.getString(R.string.common_details)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.browser_action_multiselect)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.common_delete)).assertDoesNotExist()
    }

    @Test fun unsupportedBrowserMenuDoesNotShowQuickShare() {
        showBrowser()
        compose.onNodeWithContentDescription(context.getString(R.string.browser_more_options_cd)).performClick()
        compose.onNodeWithText(context.getString(R.string.browser_jump_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_title)).assertDoesNotExist()
    }

    @Test fun singleFileKeepsSystemSharingWithoutQuickShare() {
        showBrowser()
        compose.onNodeWithText("•••").performClick()
        compose.onNodeWithText(context.getString(R.string.nearby_title)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.common_share)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(file.path), shared) }
    }

    @Test fun multiSelectUsesSystemShareDirectlyWhenSendingIsUnsupported() {
        showBrowser(selected = true)
        compose.onNodeWithText(context.getString(R.string.common_share)).performClick()
        compose.onNodeWithText(context.getString(R.string.nearby_title)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(file.path), shared) }
    }
}
