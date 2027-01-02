package com.origami.files.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.SortField
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FileDetailSheetTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val image = FileItem("/test/photo.jpg", "photo.jpg", false, 1024L, 0L)
    private val actions = mutableListOf<String>()

    private fun showImages() {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                var selected by remember { mutableStateOf<FileItem?>(null) }
                CategoriesScreen(
                    selectedCategory = FileCategory.IMAGE, searchQuery = "", files = listOf(image),
                    isLoading = false, gridView = false, sortField = SortField.NAME, sortAscending = true,
                    isDeleting = false, onDeleteSelected = {}, onRefresh = {},
                    onSelectCategory = {}, onSearchQueryChange = {}, onToggleGridView = {}, onSetSort = { _, _ -> },
                    onOpenItem = { _, _ -> }, onShowDetails = { selected = it }, bottomPadding = PaddingValues(),
                )
                selected?.let { item ->
                    FileDetailSheet(
                        item = item, exif = null, mediaMeta = emptyList(),
                        onPreview = { actions.add("preview") }, onOpen = { actions.add("open") },
                        onShare = { actions.add("share") }, onRename = { actions.add("rename") },
                        onDelete = { actions.add("delete") }, onExtractZip = {}, onCopyPath = {},
                        onDismiss = { selected = null },
                    )
                }
            }
        }
    }

    private fun label(id: Int) = compose.onNodeWithText(context.getString(id))

    @Test fun remoteArchiveHasOneBrowserActionAndASeparateDownload() {
        val archive = FileItem("smb://lab/docs/file.7z", "file.7z", false, 1024L, 0L, isRemoteSmb = true)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                FileDetailSheet(
                    item = archive, exif = null, mediaMeta = emptyList(),
                    onPreview = { actions.add("text") }, onOpen = { actions.add("browse") },
                    onShare = {}, onRename = {}, onDelete = {}, onExtractZip = {}, onCopyPath = {},
                    onDownloadSmb = { actions.add("download") }, onDismiss = {},
                )
            }
        }
        label(R.string.common_open).assertDoesNotExist()
        label(R.string.common_preview).assertDoesNotExist()
        label(R.string.detail_extract_here).assertDoesNotExist()
        label(R.string.common_download).assertIsDisplayed()
        label(R.string.browser_action_preview_open).performTouchInput { click() }
        assertEquals(listOf("browse"), actions)
    }

    private fun requestDelete() {
        label(R.string.common_delete).performScrollTo().performTouchInput { click() }
        label(R.string.detail_delete_msg).assertIsDisplayed()
        label(R.string.common_share).assertDoesNotExist()
        assertEquals(emptyList<String>(), actions)
    }

    @Test fun cancellingDeleteRestoresActionsAndAllowsRenameOrAnotherDelete() {
        showImages()
        compose.onNodeWithText("•••").performTouchInput { click() }
        requestDelete()
        label(R.string.common_cancel).performTouchInput { click() }
        label(R.string.common_rename).performScrollTo().performTouchInput { click() }
        label(R.string.common_save).assertIsDisplayed()
        label(R.string.common_share).assertDoesNotExist()
        label(R.string.common_cancel).performTouchInput { click() }
        requestDelete()
        label(R.string.common_delete).performTouchInput { click() }
        label(R.string.detail_delete_msg).assertDoesNotExist()
        label(R.string.common_share).assertDoesNotExist()
        assertEquals(listOf("delete"), actions)
    }

    @Test fun detailsThenCancelDeleteStillAllowsPreviewOpenAndShare() {
        showImages()
        val buttons = listOf(R.string.common_preview, R.string.common_open, R.string.common_share)
        for (button in buttons) {
            compose.onNodeWithContentDescription(context.getString(R.string.file_details_for, image.name))
                .performTouchInput { click() }
            label(R.string.common_delete).performScrollTo().performTouchInput { click() }
            label(R.string.detail_delete_msg).assertIsDisplayed()
            label(R.string.common_cancel).performTouchInput { click() }
            label(button).performScrollTo().performTouchInput { click() }
            label(R.string.common_share).assertDoesNotExist()
        }
        assertEquals(listOf("preview", "open", "share"), actions)
    }
}
