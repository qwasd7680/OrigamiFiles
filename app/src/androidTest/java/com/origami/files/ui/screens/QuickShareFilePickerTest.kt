package com.origami.files.ui.screens

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.FileItem
import com.origami.files.data.StorageRepository
import com.origami.files.data.StorageVolumeInfo
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class QuickShareFilePickerTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "picker")
    private val folder = File(root, "Documents")
    private val card = File(context.cacheDir, "card")
    private val state = QuickSharePickerState(listOf(root), root)
    private var confirmed: Boolean? = null
    private var requested = false

    private fun entry(parent: File, name: String, directory: Boolean = false) =
        FileItem(File(parent, name).path, name, directory, if (directory) 0 else 27L, 0)

    @Test fun sendButtonOpensTheAppPickerAndCancelReturnsToQuickShare() {
        val store = ViewModelStore()
        val folder = Files.createTempDirectory(context.cacheDir.toPath(), "share-host-").toFile()
        val sample = File(folder, "local-document.md").apply { writeText("test") }
        try {
            val vm = compose.runOnUiThread {
                val factory = ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application)
                ViewModelProvider(store, factory)[MainViewModel::class.java].also { it.quickShare.open() }
            }
            org.junit.Assume.assumeTrue(vm.quickShare.support.value.canSend)
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    QuickShareHost(vm, AppPreferences(), folder.path, false) { error("Unexpected permission request") }
                }
            }
            val send = compose.onNodeWithText(context.getString(R.string.nearby_send))
            send.performClick()
            compose.onNodeWithText(context.getString(R.string.nearby_picker_title)).assertIsDisplayed()
            compose.waitUntil(timeoutMillis = 10_000) {
                compose.onAllNodesWithText(sample.name).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(sample.name).performClick()
            compose.onNodeWithContentDescription(context.getString(R.string.common_cancel)).performClick()
            send.assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(ShareStage.HOME, vm.quickShare.state.value?.stage)
                assertNull(vm.quickShare.state.value?.picker)
                vm.quickShare.dismiss()
            }
        } finally {
            compose.runOnUiThread { store.clear() }
            com.origami.files.data.deleteTreeNoFollow(folder)
        }
    }

    private fun show(
        picker: QuickSharePickerState = state,
        hasAccess: Boolean = true,
        load: suspend (File, File) -> List<FileItem>,
    ) {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                QuickShareFilePicker(
                    state = picker, hasAccess = hasAccess,
                    volumes = listOf(StorageVolumeInfo("sd", "SD Card", card.path, 1, 1, false, true)),
                    onGrant = { requested = true }, onFinish = { confirmed = it }, loadFolder = load,
                )
            }
        }
    }

    @Test fun chooseAcrossFoldersReviewAndRemoveBeforeConfirming() {
        show { _, dir ->
            if (dir == root) listOf(entry(root, folder.name, true), entry(root, "first.pdf"))
            else listOf(entry(folder, "next.md"))
        }
        val next = compose.onNodeWithText(context.getString(R.string.nearby_picker_next))
        next.assertIsNotEnabled()
        compose.onNodeWithText("first.pdf").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText(folder.name).performClick()
        compose.onNodeWithText("next.md").performClick()
        compose.onNodeWithText(context.getString(R.string.browser_selected_count, 2)).performClick()
        compose.onNodeWithText(context.getString(R.string.nearby_picker_selected)).assertIsDisplayed()
        compose.onNodeWithText("first.pdf").performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.common_back)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.browser_nav_up_cd)).performClick()
        compose.onNodeWithText("first.pdf").assertIsOff()
        compose.runOnIdle {
            assertNull(confirmed)
            assertEquals(listOf(File(folder, "next.md").path), state.selected.keys.toList())
        }
        next.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(true, confirmed) }
    }

    @Test fun filterSelectAllReviewAndClear() {
        show { _, _ -> listOf(entry(root, "a.txt"), entry(root, "b.TXT"), entry(root, "other.pdf")) }
        compose.onNodeWithContentDescription(context.getString(R.string.common_search)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("txt")
        compose.onNodeWithText("other.pdf").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.common_select_all)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.common_back)).performClick()
        compose.onNodeWithText("other.pdf").performScrollTo().assertIsOff()
        compose.onNodeWithText(context.getString(R.string.browser_selected_count, 2)).performClick()
        compose.onNodeWithText(context.getString(R.string.nearby_picker_clear)).performClick()
        compose.onNodeWithText(context.getString(R.string.nearby_picker_next)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(context.getString(R.string.common_cancel)).performClick()
        compose.runOnIdle { assertEquals(false, confirmed) }
    }

    @Test fun switchStorageWithoutDroppingPriorSelection() {
        val picker = QuickSharePickerState(listOf(root, card), root)
        show(picker) { _, dir -> listOf(entry(dir, "same.txt")) }
        compose.onNodeWithText("same.txt").performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.browser_switch_source_cd)).performClick()
        compose.onNodeWithText("SD Card").performClick()
        compose.onNodeWithText("same.txt").assertIsOff().performClick()
        compose.runOnIdle {
            assertEquals(card, picker.directory)
            assertEquals(2, picker.selected.size)
        }
    }

    @Test fun longPathsKeepEveryParentReachableFromTheOverflowMenu() {
        val parent = File(root, "Download")
        val nested = File(parent, "Trip/Images/April/Notes")
        val picker = QuickSharePickerState(listOf(root), nested)
        show(picker) { _, dir -> listOf(entry(dir, "readme.txt")) }
        compose.onNodeWithText("readme.txt").performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.nearby_picker_parents)).performClick()
        compose.onNodeWithText(parent.name).performClick()
        compose.runOnIdle {
            assertEquals(parent, picker.directory)
            assertEquals(1, picker.selected.size)
        }
    }

    @Test fun sandboxOnlyRequestsMoreAccessOnExplicitTap() {
        show(hasAccess = false) { _, _ -> emptyList() }
        compose.onNodeWithText(context.getString(R.string.nearby_picker_app_files)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.browser_empty_folder_title)).assertIsDisplayed()
        compose.runOnIdle { assertFalse(requested) }
        compose.onNodeWithText(context.getString(R.string.nearby_picker_grant)).performClick()
        compose.runOnIdle { assertTrue(requested); assertNull(confirmed) }
    }

    @Test fun unreadableFolderSupportsRetryAndKeepsSelectedFiles() {
        var tries = 0
        val selected = entry(root, "selected.txt")
        state.toggle(listOf(selected))
        show { _, _ ->
            if (tries++ == 0) error("offline")
            listOf(selected)
        }
        compose.onNodeWithText(context.getString(R.string.common_retry)).performScrollTo().performClick()
        compose.onNodeWithText(selected.name).assertIsOn()
        compose.runOnIdle { assertNull(confirmed) }
    }

    @Test fun directoryListingObeysHiddenPreferenceAndExcludesSymlinks() {
        val parent = Files.createTempDirectory(context.cacheDir.toPath(), "picker-test-").toFile()
        try {
            val storage = StorageRepository(context)
            val dir = File(parent, "Local").apply { mkdir() }
            val real = File(dir, "sample.zip").apply { writeText("sample") }
            File(dir, ".hidden").writeText("hidden")
            val link = File(dir, "linked")
            Files.createSymbolicLink(link.toPath(), parent.toPath())
            Files.createSymbolicLink(File(dir, "copy.zip").toPath(), real.toPath())
            runBlocking {
                val visible = storage.shareFolder(dir, dir, AppPreferences())
                assertEquals(listOf("sample.zip"), visible.map { it.name })
                assertTrue(visible.single().canShareNearby)
                assertEquals(2, storage.shareFolder(dir, dir, AppPreferences(showHiddenFiles = true)).size)
                assertFalse(link.isShareDirectoryUnder(dir))
                assertFalse(File(link, "Local").isShareDirectoryUnder(dir))
                assertTrue(runCatching { storage.shareFolder(dir, parent, AppPreferences()) }.isFailure)
            }
        } finally {
            com.origami.files.data.deleteTreeNoFollow(parent)
        }
    }
}
