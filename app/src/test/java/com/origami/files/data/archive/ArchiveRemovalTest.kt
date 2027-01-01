package com.origami.files.data.archive

import com.origami.files.data.LocalTransfers
import com.origami.files.data.TransferManager
import com.origami.files.data.TransferStatus
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveRemovalTest {
    @get:Rule val tmp = TemporaryFolder()
    private val io = LocalTransfers({}, {}, {})
    private fun archive(name: String): File {
        val input = File(tmp.root, "payload.txt").apply { writeText(name) }
        return io.compress(listOf(input.path), File(tmp.root, name))
    }

    @Test fun keepIsDefaultAndOptInPublishesBeforeDeletingEachSuccessfulSource() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val completed = mutableListOf<String>()
            val manager = TransferManager(scope, { _, _ -> }, {})
            val kept = archive("keep.tar.gz")
            val first = archive("one.7z")
            val damaged = tmp.newFile("broken.tar").apply { writeText("invalid") }
            val last = archive("two.zip")
            val existing = tmp.newFolder("one")
            val old = File(existing, "payload.txt").apply { writeText("do not change") }

            manager.extract(ArchiveSource.capture(kept))
            listOf(first, damaged, last).forEach { file ->
                manager.extract(ArchiveSource.capture(file), deleteAfter = true) { removed ->
                    val out = if (file == first) "one (1)" else "two"
                    if (File(tmp.root, "$out/payload.txt").readText() == file.name && !file.exists()) {
                        completed += removed
                    }
                }
            }
            val result = withTimeout(15_000) { manager.tasks.first { tasks -> tasks.none { it.active } } }
            assertEquals(3, result.count { it.status == TransferStatus.COMPLETED })
            assertEquals(TransferStatus.FAILED, result.single { it.title == damaged.name }.status)
            assertEquals(setOf(first.path, last.path), completed.toSet())
            assertTrue(kept.exists())
            assertEquals("keep.tar.gz", File(tmp.root, "keep/payload.txt").readText())
            assertEquals("invalid", damaged.readText())
            assertFalse(File(tmp.root, "broken").exists())
            assertEquals("do not change", old.readText())
        } finally {
            scope.cancel()
        }
    }

    @Test fun cancelledQueuedRemovalLeavesTheOriginalAndNoDestination() = runTest {
        val file = archive("queued.zip")
        val manager = TransferManager(this, { _, _ -> }, { error("must not finish") })
        manager.extract(ArchiveSource.capture(file), deleteAfter = true)
        manager.cancelTask(manager.tasks.value.single().id)
        assertEquals(TransferStatus.CANCELLED, manager.tasks.value.single().status)
        assertTrue(file.exists())
        assertFalse(File(tmp.root, "queued").exists())
    }

    @Test fun sourceReplacementWithTheSameLengthAndDateIsNeverRemoved() {
        val file = archive("one.zip")
        val source = ArchiveSource.capture(file)
        val time = Files.getLastModifiedTime(file.toPath())
        val saved = File(tmp.root, "original")
        Files.move(file.toPath(), saved.toPath())
        file.writeBytes(ByteArray(saved.length().toInt()) { 42 })
        Files.setLastModifiedTime(file.toPath(), time)
        assertFalse(source.deleteIfUnchanged())
        assertTrue(file.isFile)
        assertThrows(IllegalStateException::class.java) { source.verify() }
    }

    @Test fun outputStaysPrivateIfTheSourceChangesDuringExtraction() {
        val file = archive("source.zip")
        val source = ArchiveSource.capture(file)
        val changing = LocalTransfers({}, {}, {
            Files.setLastModifiedTime(file.toPath(), FileTime.fromMillis(1_700_000_000_000))
        })
        assertThrows(IllegalStateException::class.java) {
            changing.extract(source, deleteAfter = true, password = null)
        }
        assertFalse(source.destination.exists())
        assertFalse(source.deleteIfUnchanged())
        assertTrue(file.exists())
    }

    @Test fun deletionRefusesUnrecognizedPackagesAndDirectories() {
        val name = archive("app.apk.zip")
        val apk = File(tmp.root, "app.apk")
        name.copyTo(apk)
        assertFalse(ArchiveSource.capture(apk).deleteIfUnchanged())
        val folder = tmp.newFolder("folder.zip")
        assertThrows(IllegalStateException::class.java) { ArchiveSource.capture(folder) }
        assertTrue(folder.isDirectory)
        assertTrue(apk.isFile)
    }
}
