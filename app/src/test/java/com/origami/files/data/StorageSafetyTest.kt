package com.origami.files.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import com.jcraft.jsch.HostKeyRepository
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.KeyGenerator

class StorageSafetyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val io = LocalTransfers({}, {}, {})
    private fun sample() = tmp.newFile("original.txt").apply { writeBytes(ByteArray(150000) { it.toByte() }) }

    @Test fun selectionIncludesOnlyVisibleMatches() {
        val files = listOf("a.txt", "b.jpg", "old.TXT").map { FileItem(it, it, false, 1, 0) }
        assertEquals(listOf("a.txt", "old.TXT"), files.matchingNames(" TXT ").map { it.path })
        assertEquals(files, files.matchingNames(""))
        assertTrue(files.matchingNames("missing").isEmpty())
    }

    @Test fun exactLimitRemainsEditableAndOverflowIsReadOnly() {
        assertTrue("123".byteInputStream().readTextPreview(3).editable)
        assertFalse("1234".byteInputStream().readTextPreview(3).editable)
        assertThrows(IllegalArgumentException::class.java) {
            byteArrayOf(0).inputStream().readTextPreview()
        }
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            byteArrayOf(0xff.toByte()).inputStream().readTextPreview()
        }
    }

    @Test fun textSaveDoesNotReplaceAnExternalEdit() {
        val file = tmp.newFile("test.txt").apply { writeText("a") }
        saveLocalText(file, "a", "b")
        assertThrows(IllegalStateException::class.java) { saveLocalText(file, "a", "c") }
        assertEquals("b", file.readText())
        assertEquals(1, tmp.root.listFiles()!!.size)
    }

    @Test fun rejectsSelfAndDescendantDestinations() {
        val dir = tmp.newFolder("a")
        val child = File(dir, "child").apply { mkdir() }
        for (dest in listOf(dir, child)) {
            assertThrows(IllegalArgumentException::class.java) { io.copyOrMove(listOf(dir.path), dest, false) }
            assertThrows(IllegalArgumentException::class.java) { io.copyOrMove(listOf(dir.path), dest, true) }
            assertThrows(IllegalArgumentException::class.java) { io.compress(listOf(dir.path), File(dest, "out.zip")) }
        }
        assertTrue(child.listFiles()!!.isEmpty())
    }

    @Test fun cancelledMoveAndArchiveLeaveNoPartialOutput() {
        val src = sample()
        val dest = tmp.newFolder("out")
        fun interrupted(): LocalTransfers {
            var stop = false
            return LocalTransfers({ if (stop) throw CancellationException() }, {}, { stop = true })
        }
        assertThrows(CancellationException::class.java) {
            interrupted().copyOrMove(listOf(src.path), dest, true, allowRename = false)
        }
        assertThrows(CancellationException::class.java) {
            interrupted().compress(listOf(src.path), File(dest, "out.zip"))
        }
        val zip = io.compress(listOf(src.path), File(tmp.root, "ok.zip"))
        assertThrows(CancellationException::class.java) {
            interrupted().extract(zip, File(dest, "unpacked"))
        }
        assertEquals(150000L, src.length())
        assertTrue(dest.listFiles()!!.isEmpty())
    }

    @Test fun changedSourceAbortsBeforeRemoval() {
        val src = sample()
        val dest = tmp.newFolder("out")
        val changing = LocalTransfers({}, {}, { src.writeText("new") })
        assertThrows(IllegalStateException::class.java) {
            changing.copyOrMove(listOf(src.path), dest, true, allowRename = false)
        }
        assertEquals("new", src.readText())
        assertTrue(dest.listFiles()!!.isEmpty())
    }

    @Test fun fallbackMovePreservesContentsAndExistingNames() {
        val dir = tmp.newFolder("src")
        File(dir, "empty").mkdir()
        File(dir, "data").writeText("test")
        val dest = tmp.newFolder("dst")
        File(dest, "src").writeText("old")
        io.copyOrMove(listOf(dir.path), dest, true, allowRename = false)
        assertFalse(dir.exists())
        assertEquals("test", File(dest, "src (1)/data").readText())
        assertTrue(File(dest, "src (1)/empty").isDirectory)
        assertEquals("old", File(dest, "src").readText())
    }

    @Test fun archiveAndExtractionNeverClobberExistingData() {
        val src = sample()
        val existing = tmp.newFile("data.zip").apply { writeText("keep") }
        val zip = io.compress(listOf(src.path), existing)
        assertEquals("keep", existing.readText())
        assertEquals("data (1).zip", zip.name)
        val old = tmp.newFolder("data")
        File(old, src.name).writeText("original")
        val result = io.extract(zip, old)
        assertArrayEquals(src.readBytes(), File(result, src.name).readBytes())
        assertEquals("original", File(old, src.name).readText())
    }

    @Test fun invalidArchivePathsFailWithoutPublishing() {
        val zip = tmp.newFile("bad.zip")
        ZipOutputStream(zip.outputStream()).use {
            it.putNextEntry(ZipEntry("../other/file.txt"))
            it.write(1)
            it.closeEntry()
        }
        assertThrows(IllegalArgumentException::class.java) { io.extract(zip, File(tmp.root, "out")) }
        assertEquals(listOf(zip), tmp.root.listFiles()!!.toList())
    }

    @Test fun vaultRoundTripUsesIndependentNonces() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val raw = "连接测试"
        val encoded = ConnectionVault.encrypt(raw, key)
        assertNotEquals(encoded, ConnectionVault.encrypt(raw, key))
        assertEquals(raw, ConnectionVault.decrypt(encoded, key))
        assertThrows(java.security.GeneralSecurityException::class.java) {
            ConnectionVault.decrypt(encoded, KeyGenerator.getInstance("AES").generateKey())
        }
    }

    @Test fun hostKeyRequiresExactPreviouslyConfirmedFingerprint() {
        val first = PinnedHostKeys(null)
        val key = byteArrayOf(1, 2, 3)
        assertEquals(HostKeyRepository.NOT_INCLUDED, first.check("host", key))
        val known = PinnedHostKeys(requireNotNull(first.observed))
        assertEquals(HostKeyRepository.OK, known.check("host", key))
        assertEquals(HostKeyRepository.CHANGED, known.check("host", byteArrayOf(2)))
    }

    @Test fun cleanupDoesNotRemoveChangedFilesOrReplacementDirectories() {
        val file = tmp.newFile("sample.tmp").apply { writeText("a") }
        val item = FileItem(file.path, file.name, false, file.length(), file.lastModified())
        val kind = StorageInsightKind.CLEANABLE
        assertFalse(StorageScanPruner.deleteIfUnchanged(item.copy(lastModifiedMs = 0), kind))
        assertFalse(StorageScanPruner.deleteIfUnchanged(item, StorageInsightKind.LARGE_FILES))
        file.appendText("b")
        assertFalse(StorageScanPruner.deleteIfUnchanged(item, kind))
        assertTrue(StorageScanPruner.deleteIfUnchanged(item.copy(sizeBytes = 2, lastModifiedMs = file.lastModified()), kind))
        assertTrue(file.mkdir())
        val child = File(file, "keep").apply { writeText("safe") }
        assertFalse(StorageScanPruner.deleteIfUnchanged(item, kind))
        assertEquals("safe", child.readText())
    }

    @Test fun copyAndMoveKeepCompoundApkSuffixOnConflict() {
        val src = tmp.newFile("app.APK.1").apply { writeText("new") }
        val out = tmp.newFolder("out")
        File(out, src.name).writeText("existing")
        io.copyOrMove(listOf(src.path), out, move = false)
        io.copyOrMove(listOf(src.path), out, move = true)
        assertEquals("existing", File(out, src.name).readText())
        for (i in 1..2) {
            val copy = File(out, "app ($i).APK.1")
            assertEquals("new", copy.readText())
            assertTrue(com.origami.files.ui.theme.FileCategory.isApkPackageFileName(copy.name))
        }
    }

    @Test fun deleteDoesNotFollowLinksOrIgnoreDanglingLinks() {
        val parent = tmp.newFolder()
        val other = tmp.newFolder()
        val keep = File(other, "keep").apply { writeText("safe") }
        val link = File(parent, "link").toPath()
        try {
            java.nio.file.Files.createSymbolicLink(link, other.toPath())
        } catch (_: java.nio.file.FileSystemException) {
            org.junit.Assume.assumeTrue("Symlink privilege required", false)
            return
        }
        deleteTreeNoFollow(parent)
        assertTrue(keep.exists())
        val dangling = File(tmp.root,"dangling")
        java.nio.file.Files.createSymbolicLink(dangling.toPath(), File(other, "missing").toPath())
        deleteTreeNoFollow(dangling)
        assertFalse(java.nio.file.Files.isSymbolicLink(dangling.toPath()))
    }

    @Test fun acceptsZipRootMarkerAndNormalizesBrowsingOnly() {
        val source = tmp.newFile("root.zip")
        ZipOutputStream(source.outputStream()).use {
            it.putNextEntry(ZipEntry("./"))
            it.putNextEntry(ZipEntry("./child"))
            it.write(42)
        }
        assertEquals(42, File(io.extract(source, File(tmp.root, "out")), "child").readBytes().single().toInt())
        assertEquals("folder/file", zipDisplayPath("/folder\\file"))
        assertFalse(validLeaf("a\rb"))
        assertFalse(validLeaf("a\nb"))
    }

    @Test fun legacyTextPreviewCannotOverwriteSourceEncoding() {
        for (encoding in listOf(Charsets.UTF_16, charset("GBK"))) {
            val preview = "测试".toByteArray(encoding).inputStream().readTextPreview()
            assertEquals("测试", preview.text)
            assertFalse(preview.editable)
        }
    }


    @Test fun backgroundReadWaitsForEveryHighPriorityReaderIncludingCancelledJobs() = runTest {
        val gate = RemoteReadGate()
        val release = CompletableDeferred<Unit>()
        val first = launch { gate.read(SmbReadPriority.HIGH) { release.await() } }
        val second = launch { gate.read(SmbReadPriority.HIGH) { release.await() } }
        val queued = async { gate.read(SmbReadPriority.THUMBNAIL) { "ready" } }
        yield()
        assertFalse(queued.isCompleted)
        first.cancel()
        first.join()
        assertFalse(queued.isCompleted)
        release.complete(Unit)
        second.join()
        assertEquals("ready", queued.await())
    }

    @Test fun metadataFallbackDoesNotHideCancellation() {
        assertThrows(CancellationException::class.java) {
            catchingUnlessCancelled { throw CancellationException("stopped") }
        }
    }


    @Test fun smbOwnTimeoutIsAnIoFailureButParentCancellationIsPreserved() = runTest {
        val timeout = catchingUnlessCancelled {
            SmbRepository.networkTimeout(5) { kotlinx.coroutines.delay(100); true }
        }
        assertTrue(timeout.exceptionOrNull() is java.net.SocketTimeoutException)
        val cancelled = kotlinx.coroutines.withTimeoutOrNull(5) {
            catchingUnlessCancelled {
                SmbRepository.networkTimeout(100) { kotlinx.coroutines.delay(50); true }
            }
        }
        assertNull(cancelled)
    }

}
