package com.origami.files.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.LocalTransfers
import com.origami.files.data.StorageRepository
import com.origami.files.data.TransferManager
import com.origami.files.data.TransferStatus
import com.origami.files.data.archive.ArchiveSource
import com.origami.files.data.archive.ArchiveTestContext
import com.origami.files.data.archive.ExtractionPlan
import com.origami.files.data.archive.createInPlaceExtractor
import com.origami.files.data.deleteTreeNoFollow
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.lingala.zip4j.ZipFile as PasswordZip
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ArchiveDialogsTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun label(id: Int) = context.getString(id)
    private fun click(id: Int) = compose.onNode(hasText(label(id)) and hasClickAction()).performClick()

    @Test fun selectingEveryRarVolumeQueuesOneNonDestructiveTask() {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "rar-ui-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            val items = listOf("small5.part02.rar", "small5.part01.rar").map { name ->
                val part = File(dir, name).apply { writeBytes(assets.open(name).use { it.readBytes() }) }
                FileItem(part.path, part.name, false, part.length(), part.lastModified())
            }
            val manager = TransferManager(scope, { _, _ -> }, {})
            val controller = ArchiveController(
                scope, StorageRepository(context).previewCache, manager, createInPlaceExtractor(ArchiveTestContext(context)),
                onBanner = { _, _ -> }, onStart = {}, onRemoved = { error("RAR parts must be retained") },
            )
            compose.setContent { OrigamiTheme(ThemeSettings()) { ArchiveDialogHost(controller) } }
            compose.runOnIdle { controller.request(items) }
            compose.waitUntil(10_000) { controller.prompt.value != null }
            val request = requireNotNull(controller.prompt.value)
            assertEquals("small5.part01.rar", request.sources.single().file.name)
            assertFalse(request.offerInPlace || request.allowDeleteAfter || request.requiresPassword)
            compose.onNodeWithText(label(R.string.archive_in_place)).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.archive_delete_after)).assertDoesNotExist()
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            click(R.string.common_extract)
            compose.waitUntil(10_000) { manager.tasks.value.singleOrNull()?.status == TransferStatus.COMPLETED }
            assertEquals("Last file after the split.", File(dir, "small5/last.txt").readText().trim())
            assertTrue(items.all { File(it.path).isFile })
        } finally {
            scope.cancel()
            deleteTreeNoFollow(dir)
        }
    }

    @Test fun confirmedModesReachTheTransferQueueAndRespectExistingOutput() {
        val root = requireNotNull(context.getExternalFilesDir(null))
        val dir = Files.createTempDirectory(root.toPath(), "archive-ui-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val testContext = ArchiveTestContext(context)
        val journal = File(testContext.noBackupFilesDir, "archive-runs/runs/${dir.name}")
        try {
            val text = File(dir, "note.txt").apply { writeText("saved") }
            val pack = LocalTransfers({}, {}, {}).compress(listOf(text.path), File(dir, "sample.zip"))
            val item = FileItem(pack.path, pack.name, false, pack.length(), pack.lastModified())
            val removed = CopyOnWriteArrayList<String>()
            val manager = TransferManager(scope, { _, _ -> }, {})
            if (!BuildConfig.IS_FULL) {
                Files.createDirectories(journal.parentFile!!.toPath())
                journal.writeText("saved by Full")
            }
            val engine = createInPlaceExtractor(testContext)
            val controller = ArchiveController(
                scope, StorageRepository(context).previewCache, manager, engine,
                onBanner = { _, _ -> }, onStart = {}, onRemoved = { removed.addAll(it) },
            )
            compose.setContent { OrigamiTheme(ThemeSettings()) { ArchiveDialogHost(controller) } }
            compose.runOnIdle { controller.request(listOf(item)) }
            compose.waitUntil(10_000) { controller.prompt.value != null }
            assertEquals(BuildConfig.IS_FULL, controller.prompt.value!!.offerInPlace)
            assertFalse(controller.prompt.value!!.requiresPassword)
            compose.onNodeWithText(label(R.string.archive_enter_password)).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.archive_password)).assertDoesNotExist()
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            if (!BuildConfig.IS_FULL) {
                assertNull(engine)
                compose.onNodeWithText(label(R.string.archive_in_place)).assertDoesNotExist()
                // Even a stale or invalid UI action cannot start an in-place task.
                compose.runOnIdle { controller.start(controller.prompt.value!!, ExtractionMode.IN_PLACE, null, "") }
                assertNotNull(controller.prompt.value)
                assertTrue(manager.tasks.value.isEmpty())
            }
            click(R.string.common_extract)
            compose.waitUntil(10_000) { manager.tasks.value.singleOrNull()?.status == TransferStatus.COMPLETED }
            assertTrue(pack.isFile)
            assertTrue(removed.isEmpty())
            assertEquals("saved", File(dir, "sample/note.txt").readText())

            compose.runOnIdle { controller.request(listOf(item)) }
            compose.waitUntil(10_000) { controller.prompt.value != null }
            val mode = if (BuildConfig.IS_FULL) R.string.archive_in_place else R.string.archive_delete_after
            compose.onNodeWithText(label(mode)).performClick()
            val confirm = label(R.string.archive_confirm_delete)
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText(confirm) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(pack.exists())
            click(R.string.archive_confirm_delete)
            compose.waitUntil(15_000) { manager.tasks.value.count { it.status == TransferStatus.COMPLETED } == 2 }
            assertFalse(pack.exists())
            assertEquals(listOf(pack.path), removed.toList())
            assertEquals("saved", File(dir, "sample (1)/note.txt").readText())
            assertEquals("saved", File(dir, "sample/note.txt").readText())
            if (!BuildConfig.IS_FULL) assertEquals("saved by Full", journal.readText())
        } finally {
            scope.cancel()
            if (!BuildConfig.IS_FULL) Files.deleteIfExists(journal.toPath())
            deleteTreeNoFollow(dir)
        }
    }

    @Test fun onlyEncryptedArchivesAskForAPasswordAndCanBeExtractedFromTheDialog() {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "archive-password-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val source = File(dir, "note.txt").apply { writeText("checked") }
            val pack = File(dir, "protected.zip")
            val key = "archive-ui"
            PasswordZip(pack, key.toCharArray()).use { zip ->
                zip.addFile(source, ZipParameters().apply {
                    isEncryptFiles = true
                    encryptionMethod = EncryptionMethod.AES
                })
            }
            val manager = TransferManager(scope, { _, _ -> }, {})
            val controller = ArchiveController(
                scope, StorageRepository(context).previewCache, manager, null,
                onBanner = { _, _ -> }, onStart = {}, onRemoved = {},
            )
            compose.setContent { OrigamiTheme(ThemeSettings()) { ArchiveDialogHost(controller) } }
            compose.runOnIdle { controller.request(pack.path) }
            compose.waitUntil(10_000) { controller.prompt.value != null }
            assertTrue(controller.prompt.value!!.requiresPassword)
            compose.onNode(hasText(label(R.string.common_extract)) and hasClickAction()).assertIsNotEnabled()
            compose.onNode(hasSetTextAction()).performScrollTo().performTextInput(key)
            click(R.string.common_extract)
            compose.waitUntil(15_000) { manager.tasks.value.singleOrNull()?.status == TransferStatus.COMPLETED }
            assertEquals("checked", File(dir, "protected/note.txt").readText())
            assertTrue(pack.isFile)
            val plain = LocalTransfers({}, {}, {}).compress(listOf(source.path), File(dir, "plain.7z"))
            compose.runOnIdle { controller.request(plain.path) }
            compose.waitUntil(10_000) { controller.prompt.value != null }
            assertFalse(controller.prompt.value!!.requiresPassword)
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.archive_enter_password)).assertDoesNotExist()
        } finally {
            scope.cancel()
            deleteTreeNoFollow(dir)
        }
    }

    @Test fun formatSelectorReplacesCompoundExtensionAndKeepsBase() {
        var chosen = ""
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                CompressArchiveDialog(onConfirm = { chosen = it }, onDismiss = {})
            }
        }
        compose.onNodeWithText("ZIP").performClick()
        compose.onNodeWithText("TAR.GZ").performScrollTo().performClick()
        compose.onNodeWithText("TAR.GZ").performClick()
        compose.onNodeWithText("7z").performScrollTo().performClick()
        click(R.string.browser_compress_confirm)
        compose.runOnIdle { assertEquals(label(R.string.browser_default_zip_name).removeSuffix(".zip") + ".7z", chosen) }
    }

    @Test fun deletionAlwaysStartsOffAndCanBeCancelledWithoutStartingWork() {
        val file = File.createTempFile("doc", ".rar", context.cacheDir)
        try {
            val prompt = ExtractionRequest(listOf(ArchiveSource.capture(file)), false)
            var cancelled = false
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    ExtractArchiveDialog(
                        prompt, check = { error("In-place extraction unavailable") },
                        onStart = { _, _, _ -> error("Cancelled") }, onRestore = { error("No run") },
                        onDismiss = { cancelled = true },
                    )
                }
            }
            compose.onNodeWithText(label(R.string.archive_keep)).assertIsSelected()
            compose.onNodeWithText(label(R.string.archive_delete_after)).assertIsNotSelected().performClick()
            compose.onNodeWithText(label(R.string.archive_in_place)).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.archive_confirm_delete)).assertIsDisplayed()
            click(R.string.common_cancel)
            compose.runOnIdle { assertTrue(cancelled) }
        } finally {
            Files.deleteIfExists(file.toPath())
        }
    }

    @Test fun onlyFullCanRequestAnInPlacePlanEvenIfTheSourceSupportsIt() {
        val file = File.createTempFile("archive", ".zip", context.cacheDir)
        try {
            val source = ArchiveSource.capture(file)
            val request = ExtractionRequest(listOf(source), true)
            val expected = ExtractionPlan(source, source.destination, 2048L, 8096L, 4096L, 0, false, null)
            var confirmed: ExtractionPlan? = null
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    ExtractArchiveDialog(
                        request, check = { expected },
                        onStart = { mode, plan, _ ->
                            assertEquals(ExtractionMode.IN_PLACE, mode)
                            confirmed = plan
                        },
                        onRestore = { error("Not paused") },
                        onDismiss = {},
                    )
                }
            }
            compose.onNodeWithText(label(R.string.archive_keep)).assertIsSelected()
            if (!BuildConfig.IS_FULL) {
                compose.onNodeWithText(label(R.string.archive_in_place)).assertDoesNotExist()
                compose.onNodeWithText(label(R.string.archive_delete_after)).assertIsNotSelected()
                compose.runOnIdle { assertNull(confirmed) }
                return
            }
            compose.onNodeWithText(label(R.string.archive_in_place)).assertIsNotSelected().performClick()
            compose.onNodeWithText(label(R.string.archive_in_place_note)).performScrollTo().assertIsDisplayed()
            compose.runOnIdle { assertNull(confirmed) }
            click(R.string.archive_confirm_delete)
            compose.runOnIdle { assertEquals(expected, confirmed) }
        } finally {
            Files.deleteIfExists(file.toPath())
        }
    }
}
