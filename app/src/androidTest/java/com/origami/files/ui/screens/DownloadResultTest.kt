package com.origami.files.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.TransferStatus
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadResultTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val folder = TemporaryFolder(context.cacheDir)
    private val store = ViewModelStore()
    private lateinit var model: MainViewModel
    private val openLabel get() = context.getString(R.string.download_open_now)
    private var available by mutableStateOf(true)

    @After fun release() = compose.runOnUiThread { store.clear() }

    private fun start(scale: Float = 1f) {
        model = compose.runOnUiThread {
            val factory = ViewModelProvider.AndroidViewModelFactory(context.applicationContext as Application)
            ViewModelProvider(store, factory)[MainViewModel::class.java]
        }
        compose.setContent {
            OrigamiTheme(ThemeSettings(textScale = scale)) {
                val sheet by model.showTransferSheet.collectAsStateWithLifecycle()
                val tasks by model.transferTasks.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.width(320.dp)) {
                        UpdatePillHost(
                            model, showTransferPill = available && !sheet, showDownloadPill = available && !sheet,
                            showUpdatePill = false, miniPlayerVisible = false, imagePreview = false,
                        )
                    }
                    if (sheet) TransferSheet(
                        tasks, model.transferManager::cancelTask, model.transferManager::clearFinished,
                        model::closeTransferSheet, onOpenDownload = model::openDownload,
                    )
                }
            }
        }
        compose.waitUntil(10_000) { model.browser.value.currentPath.isNotEmpty() }
    }

    private fun download(
        target: File,
        batchId: String? = null,
        gate: CompletableDeferred<Unit>? = null,
    ) {
        model.transferManager.downloadRemote(target.name, FileCategory.CODE, 3, target, batchId = batchId) { temp, bytes, _ ->
            bytes(1)
            gate?.await()
            temp.writeText("new")
            bytes(2)
            Result.success(temp)
        }
    }

    private fun waitFor(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun progressTurnsIntoTheRealSavedPathAndOpensTheLocalCopy() {
        start(1.3f)
        val original = folder.newFile("一份同名的长文件名-report-notes.txt").apply { writeText("old") }
        val saved = File(folder.root, original.nameWithoutExtension + " (1).txt")
        val gate = CompletableDeferred<Unit>()
        compose.runOnIdle { download(original, gate = gate) }
        compose.waitUntil(10_000) { model.transferTasks.value.single().bytesProcessed == 1L }
        compose.onNodeWithText(openLabel).assertDoesNotExist()
        gate.complete(Unit)
        waitFor(openLabel)
        compose.onNodeWithText(saved.absolutePath).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.download_complete)).assertIsDisplayed()
        assertTrue(model.banners.value.isEmpty())
        compose.onNodeWithText(openLabel).assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { model.previews.activePreview.value is PreviewRequest.TextCode }
        val item = (model.previews.activePreview.value as PreviewRequest.TextCode).item
        assertFalse(item.isRemoteSmb)
        assertEquals(saved.absolutePath, item.path)
        assertEquals("new", File(item.path).readText())
        assertEquals("old", original.readText())
        assertNull(model.transferTasks.value.downloadNotice())
    }

    @Test fun delayedAndEmptyFolderResultsStayAvailableInTheTransferSheet() {
        start()
        val destination = folder.newFolder("empty")
        compose.runOnIdle {
            available = false
            model.transferManager.downloadRemoteFolder("empty", destination) { _, _, _, _ -> 0 }
        }
        compose.waitUntil(10_000) { model.transferTasks.value.single().status == TransferStatus.COMPLETED }
        compose.mainClock.advanceTimeBy(8_000)
        compose.onNodeWithText(openLabel).assertDoesNotExist()
        compose.runOnIdle { available = true }
        waitFor(openLabel)
        compose.onNodeWithText(destination.path).performClick()
        compose.waitForIdle()
        assertTrue(model.showTransferSheet.value)
        assertNull(model.transferTasks.value.downloadNotice())
        compose.onNodeWithText(destination.path).assertIsDisplayed()
        compose.onNodeWithText(openLabel).performClick()
        compose.waitUntil(10_000) { model.browser.value.currentPath == destination.path }
        assertFalse(model.showTransferSheet.value)
        assertTrue(model.banners.value.isEmpty())
    }

    @Test fun groupResultOpensTheSharedFolderAfterBothItemsFinish() {
        start()
        val gate = CompletableDeferred<Unit>()
        compose.runOnIdle {
            download(File(folder.root, "first.txt"), "selection")
            download(File(folder.root, "last.txt"), "selection", gate)
        }
        compose.waitUntil(10_000) { model.transferTasks.value.count { it.status == TransferStatus.COMPLETED } == 1 }
        compose.onNodeWithText(openLabel).assertDoesNotExist()
        gate.complete(Unit)
        waitFor(openLabel)
        compose.onNodeWithText(context.getString(R.string.download_complete_multiple, 2)).assertIsDisplayed()
        compose.onNodeWithText(folder.root.path).assertIsDisplayed()
        compose.onNodeWithText(openLabel).performClick()
        compose.waitUntil(10_000) { model.browser.value.currentPath == folder.root.path }
        assertNull(model.transferTasks.value.downloadNotice())
    }

    @Test fun expiresOnlyOnceAndHistoryHandlesRemovedFiles() {
        start()
        val file = File(folder.root, "later.txt")
        compose.runOnIdle { download(file) }
        waitFor(openLabel)
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText(openLabel).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitUntil(10_000) { model.transferTasks.value.downloadNotice() == null }
        compose.onNodeWithText(openLabel).assertDoesNotExist()
        assertTrue(file.delete())
        compose.runOnIdle { model.openTransferSheet() }
        waitFor(openLabel)
        compose.onNodeWithText(openLabel).performClick()
        compose.waitUntil(10_000) { model.banners.value.any { it.message == context.getString(R.string.err_target_missing) } }
        assertNull(model.previews.activePreview.value)
        compose.onNodeWithText(openLabel).assertDoesNotExist()
    }
}
