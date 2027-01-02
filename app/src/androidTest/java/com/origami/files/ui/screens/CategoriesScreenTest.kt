package com.origami.files.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.SortField
import com.origami.files.data.matchingNames
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CategoriesScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val images = listOf("lake1.jpg", "lake2.jpg", "town.jpg").map {
        FileItem("/test/$it", it, false, 1024L, 0L)
    }
    private val requests = mutableListOf<List<String>>()

    private fun show(grid: Boolean, items: List<FileItem> = images, refresh: () -> Unit = {}) {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                var query by remember { mutableStateOf("") }
                var files by remember { mutableStateOf(items) }
                var category by remember { mutableStateOf<FileCategory?>(FileCategory.IMAGE) }
                CategoriesScreen(
                    selectedCategory = category, searchQuery = query,
                    files = files.filter { category == null || it.category == category }.matchingNames(query),
                    isLoading = false, isDeleting = false, gridView = grid,
                    sortField = SortField.NAME, sortAscending = true,
                    onSelectCategory = { category = it }, onSearchQueryChange = { query = it }, onRefresh = refresh,
                    onToggleGridView = {}, onSetSort = { _, _ -> },
                    onOpenItem = { _, _ -> error("Opened a file while selecting") },
                    onShowDetails = { error("Opened details while selecting") },
                    onDeleteSelected = { paths ->
                        requests.add(paths)
                        files = files.filterNot { it.path in paths }
                    },
                    bottomPadding = PaddingValues(),
                )
            }
        }
    }

    private fun action(id: Int) = compose.onNodeWithContentDescription(context.getString(id))
    private fun label(id: Int, vararg args: Any) = compose.onNodeWithText(context.getString(id, *args))

    @Test fun categoriesRememberScrollIndependentlyAndRefreshOnlyOnPull() {
        val items = List(60) { FileItem("/test/$it.jpg", "$it.jpg", false, 100, 0) }
        var refreshes = 0
        show(grid = false, items = items) { refreshes++ }
        fun listWith(name: String) = compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText(name)))
        listWith("0.jpg").performScrollToIndex(24)
        compose.onNodeWithText("24.jpg").assertIsDisplayed()
        label(R.string.common_all).performClick()
        compose.onNodeWithText("0.jpg").assertIsDisplayed()
        label(R.string.cat_image).performClick()
        compose.onNodeWithText("24.jpg").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, refreshes) }
        listWith("24.jpg").performScrollToIndex(0)
        listWith("0.jpg").performTouchInput { swipeDown() }
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test fun listLongPressAndReviewDisambiguateIdenticalFiles() {
        val copies = listOf("work", "backup").map { images.first().copy(path = "/$it/lake1.jpg") }
        show(grid = false, items = copies)
        compose.onNodeWithText("/work").performTouchInput { longClick() }
        label(R.string.browser_selected_count, 1).assertIsDisplayed()
        action(R.string.common_select_all).performClick()
        action(R.string.common_delete).performClick()
        // Both exact paths must be present in the dialog in addition to the underlying list.
        val dialog = androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())
        compose.onNode(hasText("/work") and dialog).assertIsDisplayed()
        compose.onNode(hasText("/backup") and dialog).assertIsDisplayed()
        label(R.string.common_cancel).performClick()
        label(R.string.browser_selected_count, 2).assertIsDisplayed()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
    }

    @Test fun gridLongPressStartsSelection() {
        show(grid = true)
        compose.onNodeWithText(images.first().name).performTouchInput { longClick() }
        label(R.string.browser_selected_count, 1).assertIsDisplayed()
        action(R.string.browser_deselect_cd).performClick()
        action(R.string.browser_action_multiselect).assertIsDisplayed()
    }

    @Test fun listRequiresConfirmationAndKeepsSelectionOnCancel() {
        show(grid = false)
        action(R.string.browser_action_multiselect).performClick()
        action(R.string.common_delete).assertIsNotEnabled()
        compose.onNodeWithText("lake1.jpg").performClick()
        compose.onNodeWithText("town.jpg").performClick()
        action(R.string.common_delete).performClick()
        label(R.string.browser_delete_multi_title, 2).assertExists()
        label(R.string.common_cancel).performClick()
        label(R.string.browser_selected_count, 2).assertExists()
        compose.runOnIdle { assertEquals(0, requests.size) }
        action(R.string.common_delete).performClick()
        label(R.string.common_delete).performClick()
        action(R.string.browser_action_multiselect).assertExists()
        compose.onNodeWithText("lake2.jpg").assertExists()
        compose.runOnIdle { assertEquals(listOf(listOf(images[0].path, images[2].path)), requests) }
    }

    @Test fun gridLimitsSelectAllToCurrentSearchAndClearsPreviousSelection() {
        show(grid = true)
        action(R.string.browser_action_multiselect).performClick()
        compose.onNodeWithText("town.jpg").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("lake")
        action(R.string.browser_action_multiselect).performClick()
        label(R.string.browser_selected_count, 0).assertExists()
        action(R.string.common_select_all).performClick()
        label(R.string.browser_selected_count, 2).assertExists()
        action(R.string.common_deselect_all).performClick()
        action(R.string.common_delete).assertIsNotEnabled()
        action(R.string.common_select_all).performClick()
        action(R.string.common_delete).performClick()
        label(R.string.common_delete).performClick()
        label(R.string.cat_empty_title).assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.onNodeWithText("town.jpg").assertExists()
        compose.runOnIdle { assertEquals(listOf(images.take(2).map { it.path }), requests) }
    }
}
