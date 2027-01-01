package com.origami.files.data.archive

import com.origami.files.data.LocalTransfers
import com.origami.files.data.RemoteRandomAccessHandle
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.util.Base64
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteArchiveChannelTest {
    @get:Rule val temp = TemporaryFolder()

    private class Handle(
        val bytes: ByteArray,
        val maxRead: Int = Int.MAX_VALUE,
        override val totalLength: Long = bytes.size.toLong(),
    ) : RemoteRandomAccessHandle {
        var read = 0L
        var closes = 0

        override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
            check(closes == 0)
            if (offset >= bytes.size) return 0 // SMB EOF
            val n = minOf(maxRead, length, bytes.size - offset.toInt())
            bytes.copyInto(buffer, destOffset, offset.toInt(), offset.toInt() + n)
            read += n
            return n
        }

        override fun close() { closes++ }
    }

    @Test fun shortReadsCrossPageBoundariesAndBackwardsSeeksReuseThePage() {
        val bytes = ByteArray(131_391).also { Random(3).nextBytes(it) }
        val handle = Handle(bytes, maxRead = 351)
        val channel = RemoteArchiveChannel(0, {}) { handle }
        channel.use {
            assertEquals(bytes.size.toLong(), it.size())
            val dst = ByteBuffer.allocateDirect(723).apply { position(5) }
            assertEquals(718, it.position(65_510).read(dst))
            dst.flip().position(5)
            assertArrayEquals(bytes.copyOfRange(65_510, 66_228), ByteArray(718).also { b -> dst.get(b) })
            val read = handle.read
            repeat(150) { i -> it.position(66_200L - i).read(ByteBuffer.allocate(1)) }
            assertEquals(read, handle.read)
            assertEquals(4, it.position(bytes.size - 4L).read(ByteBuffer.allocate(20)))
            assertEquals(-1, it.read(ByteBuffer.allocate(8)))
            assertEquals(0, it.read(ByteBuffer.allocate(0)))
            assertEquals(-1, it.position(Long.MAX_VALUE).read(ByteBuffer.allocate(2)))
            assertThrows(NonWritableChannelException::class.java) { it.write(ByteBuffer.allocate(1)) }
        }
        channel.close()
        assertEquals(1, handle.closes)
        assertThrows(ClosedChannelException::class.java) { channel.size() }
    }

    @Test fun interruptedOrChangedRemoteSourceCannotPublishPartialBytes() {
        val wrongLength = Handle(ByteArray(128))
        assertThrows(IllegalStateException::class.java) {
            RemoteArchiveChannel(256, {}) { wrongLength }.use { it.read(ByteBuffer.allocate(10)) }
        }
        assertEquals(1, wrongLength.closes)
        val short = Handle(ByteArray(52), totalLength = 256)
        assertThrows(EOFException::class.java) {
            RemoteArchiveChannel(256, {}) { short }.use { it.read(ByteBuffer.allocate(12)) }
        }
        assertEquals(1, short.closes)
        val slow = Handle(ByteArray(2048), maxRead = 32)
        assertThrows(CancellationException::class.java) {
            RemoteArchiveChannel(2048, { if (slow.read > 0) throw CancellationException() }) { slow }
                .use { it.read(ByteBuffer.allocate(100)) }
        }
        assertEquals(32L, slow.read)
        assertEquals(1, slow.closes)
    }

    @Test fun remoteZipIndexSkipsLocalHeadersAndOnlyTheRequestedEntryIsFetched() {
        val buffer = ByteArrayOutputStream()
        val payload = ByteArray(128 * 1024).also { Random(15).nextBytes(it) }
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("資料/文件.txt"))
            zip.write("hello from SMB".toByteArray())
            zip.closeEntry()
            repeat(64) {
                zip.putNextEntry(ZipEntry("bulk/$it.bin"))
                zip.write(payload)
                zip.closeEntry()
            }
        }
        val bytes = buffer.toByteArray()
        val name = File(temp.root, "absent.ZIP")
        val index = Handle(bytes)
        val entries = ArchiveReader(name, openChannel = { RemoteArchiveChannel(index.totalLength, {}) { index } }) {}.index()
        assertEquals(65, entries.size)
        assertEquals("資料/文件.txt", entries.first().norm)
        assertTrue("index read ${index.read} of ${bytes.size}", index.read <= 2 * 65536)
        assertEquals(1, index.closes)
        val content = Handle(bytes, maxRead = 4077)
        val output = File(temp.root, "preview")
        extractPreview(name, entries.first().raw, output, {
            RemoteArchiveChannel(content.totalLength, {}) { content }
        }) {}
        assertEquals("hello from SMB", output.readText())
        assertTrue("preview read ${content.read} of ${bytes.size}", content.read <= 3 * 65536)
        assertEquals(1, content.closes)
        assertFalse(name.exists())
    }

    @Test fun splitRarUsesOneRemoteHandleAtATimeAndClosesEachOne() {
        val parts = listOf("small5.part01.rar", "small5.part02.rar").map {
            requireNotNull(javaClass.getResourceAsStream("/rar/$it")).use { input -> input.readBytes() }
        }
        val handles = mutableListOf<Handle>()
        val name = File(temp.root, "remote.part01.rar")
        val open = {
            openVolumeChannels(name.name, parts) { part ->
                RemoteArchiveChannel(part.size.toLong(), {}) {
                    check(handles.all { it.closes == 1 })
                    Handle(part, 11).also(handles::add)
                }
            }
        }
        assertEquals(2, ArchiveReader(name, openChannel = open) {}.index().size)
        val output = File(temp.root, "pages")
        extractPreview(name, "pages.bin", output, open) {}
        assertEquals(13480L, output.length())
        assertTrue(handles.size >= 4 && handles.all { it.closes == 1 })
        assertFalse(name.exists())
    }

    @Test fun sevenZipAndRarDecodeFromRemoteHandlesWithoutALocalContainer() {
        val input = temp.newFile("one.txt").apply { writeText("remote seven") }
        val seven = LocalTransfers({}, {}, {}).compress(listOf(input.path), File(temp.root, "original.7z"))
        val rar = Base64.getDecoder().decode(
            "UmFyIRoHAQDFGjMyAwEAANOgHKMcAgIOBA4gitMy1QAAD25vdGVzL2hlbGxvLnR4dE9yaWdhbWkgRmlsZXMKGbI6NQMFAAA=",
        )
        for ((ext, bytes, expected) in listOf(
            Triple("7z", seven.readBytes(), "remote seven"),
            Triple("rar", rar, "Origami Files\n"),
        )) {
            val file = File(temp.root, "remote.$ext")
            val handles = mutableListOf<Handle>()
            val open = { RemoteArchiveChannel(bytes.size.toLong(), {}) { Handle(bytes, 13).also(handles::add) } }
            val entry = ArchiveReader(file, openChannel = open) {}.index().single()
            val out = File(temp.root, "$ext.txt")
            extractPreview(file, entry.raw, out, open) {}
            assertEquals(expected, out.readText())
            assertEquals(listOf(1, 1), handles.map { it.closes })
            assertFalse(file.exists())
        }
    }
}
