package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TransferManagerTest {

    @Test
    fun `downloadRemote completes with accurate bytes and 100 percent progress`() = runBlocking {
        val tempDir = Files.createTempDirectory("origami_dl_test").toFile()
        val destFile = File(tempDir, "sample.bin")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val completed = CompletableDeferred<Unit>()
            var completedCalls = 0
            val manager = TransferManager(
                scope = scope,
                onBanner = { _, _ -> },
                onCompleted = {
                    completedCalls++
                    completed.complete(Unit)
                },
            )
            manager.downloadRemote(
                title = "sample.bin",
                category = FileCategory.OTHER,
                totalBytes = 2048L,
                destFile = destFile,
            ) { temp, onBytes, _ ->
                temp.writeBytes(ByteArray(2048))
                onBytes(1024L)
                delay(15)
                onBytes(1024L)
                Result.success(temp)
            }

            withTimeout(3_000L) { completed.await() }
            val finished = manager.tasks.first { list ->
                list.firstOrNull()?.status == TransferStatus.COMPLETED
            }.first()
            assertEquals(TransferType.DOWNLOAD, finished.type)
            assertEquals(2048L, finished.bytesProcessed)
            assertEquals(2048L, finished.totalBytes)
            assertEquals(100, finished.progressPercent)
            assertEquals(SavedDownload(destFile.absolutePath, false), finished.savedDownload)
            assertEquals(1, completedCalls)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `copyOrMove reliably finishes with COMPLETED and 100 percent progress`() = runBlocking {
        val tempDir = Files.createTempDirectory("origami_copy_test").toFile()
        val srcDir = File(tempDir, "src").apply { mkdirs() }
        val dstDir = File(tempDir, "dst").apply { mkdirs() }
        val srcFile = File(srcDir, "payload.bin").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val completed = CompletableDeferred<Unit>()
            var completedCalls = 0
            val manager = TransferManager(
                scope = scope,
                onBanner = { _, _ -> },
                onCompleted = {
                    completedCalls++
                    completed.complete(Unit)
                },
            )
            manager.copyOrMove(
                paths = listOf(srcFile.absolutePath),
                destinationDir = dstDir.absolutePath,
                isMove = false,
            )

            withTimeout(3_000L) { completed.await() }
            val finished = manager.tasks.first { list ->
                list.firstOrNull()?.status == TransferStatus.COMPLETED
            }.first()
            assertEquals(TransferType.COPY, finished.type)
            assertEquals(4096L, finished.bytesProcessed)
            assertEquals(100, finished.progressPercent)
            assertTrue(File(dstDir, "payload.bin").exists())
            assertEquals(1, completedCalls)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test fun localResultsMatchPublishedPathsForCopiesMovesAndBatches() = runBlocking {
        val root = Files.createTempDirectory("origami-results").toFile()
        try {
            val input = File(root, "input").apply { mkdirs() }
            val output = File(root, "output").apply { mkdirs() }
            val note = File(input, "note.txt").apply { writeText("new") }
            val existing = File(output, "note.txt").apply { writeText("old") }
            val manager = TransferManager(this, { _, _ -> }, {})
            suspend fun paste(sources: List<File>, move: Boolean): TransferTask {
                manager.copyOrMove(sources.map { it.path }, output.path, move)
                return withTimeout(5_000) { manager.tasks.first { !it.first().active }.first() }
            }
            val copied = paste(listOf(note), false)
            assertEquals("note (1).txt", copied.title)
            val copyResult = requireNotNull(copied.savedDownload)
            assertEquals("new", File(copyResult.path).readText())
            assertEquals(output.path, copyResult.openTarget().path)
            assertTrue(copyResult.openTarget().isDirectory)
            val second = File(input, "other.txt").apply { writeText("newer") }
            val batch = requireNotNull(paste(listOf(note, second), false).savedDownload)
            assertEquals(output.path, batch.path)
            assertEquals(2, batch.itemCount)
            assertEquals(1, batch.renamedCount)
            val moved = paste(listOf(note), true)
            assertEquals("note (3).txt", moved.title)
            assertEquals("new", File(requireNotNull(moved.savedDownload).path).readText())
            assertFalse(note.exists())
            assertEquals("old", existing.readText())
            manager.copyOrMove(listOf(existing.path), output.path, true)
            assertEquals(3, manager.tasks.value.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun clipboardKnowsLocalAliasesAndRequiresTheSameRemoteConnection() {
        val file = FileItem("/sdcard/Download/file.txt", "file.txt", false, 1, 0)
        val cut = ClipboardState(mode = ClipboardMode.MOVE, items = listOf(file))
        assertTrue(cut.alreadyAt("/storage/emulated/0/Download", null))
        assertFalse(cut.copy(mode = ClipboardMode.COPY).alreadyAt("/sdcard/Download", null))
        val remote = cut.copy(items = listOf(file.copy(isRemoteSmb = true, smbConnectionId = "one", smbRelativePath = "docs/file.txt")))
        assertTrue(remote.alreadyAt("/docs/", "one"))
        assertFalse(remote.alreadyAt("docs", "two"))
        assertFalse(remote.alreadyAt("other", "one"))
    }

    @Test
    fun cancelledDownloadRemovesOnlyItsOwnStagingFile() = runBlocking {
        val tempDir = Files.createTempDirectory("origami_cancel_test").toFile()
        val existing = File(tempDir, "important.txt").apply { writeText("original") }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val started = CompletableDeferred<Unit>()
            val manager = TransferManager(scope, { _, _ -> }, { error("Must not complete") })
            manager.downloadRemote(existing.name, FileCategory.OTHER, 64L, existing) { file, _, _ ->
                file.writeText("partial")
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
            withTimeout(3000L) { started.await() }
            manager.cancelTask(manager.tasks.value.single().id)
            withTimeout(3000L) {
                while (tempDir.listFiles()?.size != 1) delay(10L)
            }
            assertEquals(TransferStatus.CANCELLED, manager.tasks.value.single().status)
            assertNull(manager.tasks.value.single().savedDownload)
            assertEquals("original", existing.readText())
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun partialDownloadFailsWithoutPublishing() = runBlocking {
        val tempDir = Files.createTempDirectory("origami_incomplete_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val manager = TransferManager(scope, { _, _ -> }, { error("Must not complete") })
            manager.downloadRemote("test.bin", FileCategory.OTHER, 80L, File(tempDir, "test.bin")) { file, _, _ ->
                file.writeText("partial")
                Result.success(file)
            }
            withTimeout(3000L) { manager.tasks.first { it.single().status == TransferStatus.FAILED } }
            assertNull(manager.tasks.value.single().savedDownload)
            assertTrue(tempDir.listFiles()!!.isEmpty())
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun queuedTaskIsCancellableAndSurvivesClearFinishedUntilCancelled() = runBlocking {
        val dir = Files.createTempDirectory("origami_queue_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val manager = TransferManager(scope, { _, _ -> }, {})
            val gate = CompletableDeferred<Unit>()
            val running = List(2) { CompletableDeferred<Unit>() }
            running.forEachIndexed { i, started ->
                manager.downloadRemote("file$i", FileCategory.OTHER, 2, File(dir, "file$i")) { file, _, _ ->
                    started.complete(Unit)
                    gate.await()
                    file.writeText("ok")
                    Result.success(file)
                }
            }
            withTimeout(3000) { running.forEach { it.await() } }
            manager.downloadRemote("queued", FileCategory.OTHER, 2, File(dir, "queued")) { _, _, _ ->
                error("Cancelled work should never run")
            }
            manager.clearFinished()
            val queued = manager.tasks.value.single { it.title == "queued" }
            assertEquals(TransferStatus.QUEUED, queued.status)
            manager.cancelTask(queued.id)
            gate.complete(Unit)
            val final = withTimeout(3000) { manager.tasks.first { tasks -> tasks.none { it.active } } }
            assertEquals(TransferStatus.CANCELLED, final.single { it.id == queued.id }.status)
            assertEquals(2, final.count { it.status == TransferStatus.COMPLETED })
            assertEquals(2, dir.listFiles()!!.size)
            manager.clearFinished()
            assertTrue(manager.tasks.value.isEmpty())
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun downloadRemoteFolderReportsTotalBytesAndCompletes() = runBlocking {
        val tempDir = Files.createTempDirectory("origami_folder_dl_test").toFile()
        val targetFolder = File(tempDir, "Photos")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val completed = CompletableDeferred<Unit>()
            var lastBanner: String? = null
            val manager = TransferManager(
                scope = scope,
                onBanner = { msg, _ -> lastBanner = msg },
                onCompleted = { completed.complete(Unit) },
            )
            manager.downloadRemoteFolder(
                title = "Photos",
                destDir = targetFolder,
            ) { root, onTotalBytes, onBytes, _ ->
                root.mkdirs()
                onTotalBytes(3072L)
                File(root, "a.jpg").writeBytes(ByteArray(1024))
                onBytes(1024L)
                File(root, "b.jpg").writeBytes(ByteArray(2048))
                onBytes(2048L)
                2
            }

            withTimeout(3_000L) { completed.await() }
            val task = manager.tasks.first { it.firstOrNull()?.status == TransferStatus.COMPLETED }.first()
            assertEquals(FileCategory.FOLDER, task.category)
            assertEquals(TransferType.DOWNLOAD, task.type)
            assertEquals(3072L, task.totalBytes)
            assertEquals(3072L, task.bytesProcessed)
            assertEquals(100, task.progressPercent)
            assertNull(lastBanner)
            assertEquals(SavedDownload(targetFolder.absolutePath, true), task.savedDownload)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test fun immediateDownloadKeepsThePublishedNameWithoutASuccessBanner() = runBlocking {
        val dir = Files.createTempDirectory("origami-name").toFile()
        try {
            val existing = File(dir, "report.txt").apply { writeText("keep") }
            val completed = CompletableDeferred<Set<String>>()
            val banners = mutableListOf<BannerTone>()
            val manager = TransferManager(this, { _, tone -> banners.add(tone) }, { completed.complete(it) })
            manager.downloadRemote(existing.name, FileCategory.CODE, 3, existing) { file, _, _ ->
                file.writeText("new")
                Result.success(file)
            }
            assertEquals(setOf(dir.path), withTimeout(3000) { completed.await() })
            val task = manager.tasks.value.single()
            val saved = requireNotNull(task.savedDownload)
            assertEquals(File(dir, "report (1).txt").path, saved.path)
            assertEquals("new", File(saved.path).readText())
            assertEquals("keep", existing.readText())
            assertTrue(banners.isEmpty())
            manager.dismissDownloads(setOf("different-task"))
            assertTrue(manager.tasks.value.single().savedDownload!!.pending)
            manager.dismissDownloads(setOf(task.id))
            assertFalse(manager.tasks.value.single().savedDownload!!.pending)
            assertEquals(saved.path, manager.tasks.value.single().savedDownload!!.path)
            manager.clearFinished()
            assertTrue(manager.tasks.value.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun silentAndCacheDownloadsDoNotOfferTransientFiles() = runBlocking {
        val dir = Files.createTempDirectory("origami-preview").toFile()
        try {
            val manager = TransferManager(this, { _, _ -> error("Unexpected banner") }, {})
            val cache = PreviewCache(File(dir, "preview"))
            val target = cache.target("server", "item", "cached.txt", 2, 1)
            for (cached in listOf(true, false)) {
                manager.downloadRemote(
                    "item", FileCategory.CODE, 2, if (cached) target else File(dir, "silent"),
                    silentBanner = !cached, cache = if (cached) cache else null,
                ) { file, _, _ ->
                    file.writeText("ok")
                    Result.success(file)
                }
            }
            val rows = withTimeout(3000) { manager.tasks.first { all -> all.none { it.active } } }
            assertTrue(rows.all { it.status == TransferStatus.COMPLETED && it.savedDownload == null })
        } finally {
            dir.deleteRecursively()
        }
    }
}
