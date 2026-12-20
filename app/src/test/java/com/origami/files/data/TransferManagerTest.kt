package com.origami.files.data

import android.content.ContextWrapper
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
                storageRepository = StorageRepository(ContextWrapper(null)),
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
            ) { onBytes, _ ->
                destFile.writeBytes(ByteArray(2048))
                onBytes(1024L)
                delay(15)
                onBytes(1024L)
                Result.success(destFile)
            }

            withTimeout(3_000L) { completed.await() }
            val finished = manager.tasks.first { list ->
                list.firstOrNull()?.status == TransferStatus.COMPLETED
            }.first()
            assertEquals(TransferType.DOWNLOAD, finished.type)
            assertEquals(2048L, finished.bytesProcessed)
            assertEquals(2048L, finished.totalBytes)
            assertEquals(100, finished.progressPercent)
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
                storageRepository = StorageRepository(ContextWrapper(null)),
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
}
