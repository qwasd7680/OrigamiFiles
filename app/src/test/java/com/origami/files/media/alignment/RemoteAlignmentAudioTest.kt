@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.media.alignment

import android.net.TestUri
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileItem
import com.origami.files.data.LyricsParser
import com.origami.files.data.PrebufferHeadCache
import com.origami.files.data.RemoteFileRepository
import com.origami.files.data.RemoteMediaDataSource
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RemoteStream
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbReadPriority
import com.origami.files.data.SortField
import com.origami.files.data.StreamBlockCapture
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger

class RemoteAlignmentAudioTest {
    @get:Rule val temp = TemporaryFolder()

    private fun testUri(raw: String): Uri = TestUri(raw)

    private fun remoteItem(
        protocol: RemoteProtocol = RemoteProtocol.SMB,
        connId: String = "conn-1",
        relPath: String = "/Music/song #1.flac",
        sizeBytes: Long,
        lastModifiedMs: Long = 1_700_000_000_000L,
        remoteSource: String = "nas",
    ): FileItem = FileItem(
        path = "${protocol.uriScheme}://$connId$relPath",
        name = relPath.substringAfterLast('/'),
        isDirectory = false,
        sizeBytes = sizeBytes,
        lastModifiedMs = lastModifiedMs,
        isRemoteSmb = true,
        remoteProtocol = protocol,
        remoteSource = remoteSource,
        smbConnectionId = connId,
        smbRelativePath = relPath,
    )

    private fun sampleBytes(size: Int): ByteArray =
        ByteArray(size) { i -> ((i * 131 + 17) and 0xFF).toByte() }

    private fun readAll(source: DataSource, uri: Uri, from: Long = 0L, length: Long = C.LENGTH_UNSET.toLong()): ByteArray {
        val spec = DataSpec.Builder().setUri(uri).setPosition(from).setLength(length).build()
        val opened = source.open(spec)
        try {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(257)
            while (true) {
                val n = source.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
            }
            if (opened != C.LENGTH_UNSET.toLong()) {
                assertEquals(opened, out.size().toLong())
            }
            return out.toByteArray()
        } finally {
            source.close()
        }
    }

    @Test
    fun chunkCacheSnapshotAndContainsDoNotPromoteLruEntries() {
        val cache = ChunkBlockCache(maxChunks = 2)
        cache.put("a", 0L, byteArrayOf(1))
        cache.put("b", 0L, byteArrayOf(2))

        assertTrue(cache.contains("a", 0L))
        assertEquals(setOf(0L), cache.snapshot("a").keys)

        // Adding a 3rd entry must evict "a" (still eldest), proving snapshot/contains didn't promote it.
        cache.put("c", 0L, byteArrayOf(3))
        assertNull(cache.get("a", 0L))
        assertNotNull(cache.get("b", 0L))
        assertNotNull(cache.get("c", 0L))
    }

    @Test
    fun prebufferHeadPeekDoesNotPromoteLruEntries() {
        val heads = PrebufferHeadCache(maxTracks = 2)
        heads.put("t1", byteArrayOf(1, 2))
        heads.put("t2", byteArrayOf(3, 4))

        assertArrayEquals(byteArrayOf(1, 2), heads.peek("t1"))

        heads.put("t3", byteArrayOf(5, 6))
        assertNull(heads.peek("t1"))
        assertNotNull(heads.peek("t2"))
        assertNotNull(heads.peek("t3"))
    }

    @Test
    fun streamBlockCaptureAssemblesM4aMoovAtEofAndOggSeekReads() {
        val blockSize = 1024
        val total = 3 * blockSize + 300 // 3372 bytes (4 blocks)
        val data = sampleBytes(total)
        val cache = ChunkBlockCache(maxChunks = 8)
        val capture = StreamBlockCapture(cache, "track", total.toLong(), blockSize = blockSize)

        // Simulate ExoPlayer M4A probe:
        // 1. Read ftyp + mdat header [0, 48)
        capture.accept(0L, data, 0, 48)
        assertFalse(cache.contains("track", 0L))

        // 2. Seek to moov near EOF [3200, 3372)
        capture.accept(3200L, data, 3200, total - 3200)
        assertFalse(cache.contains("track", 3L))

        // 3. Seek back to sample 0 at offset 48 (overlapping back slightly at 40) and play to moovStart (3200)
        var pos = 40
        while (pos < 3200) {
            val step = minOf(193, 3200 - pos)
            capture.accept(pos.toLong(), data, pos, step)
            pos += step
        }

        // All 4 blocks should now be complete and byte-accurate.
        val snap = cache.snapshot("track")
        assertEquals(setOf(0L, 1L, 2L, 3L), snap.keys)
        for (i in 0L..3L) {
            val start = (i * blockSize).toInt()
            val end = minOf(total, start + blockSize)
            assertArrayEquals(data.copyOfRange(start, end), snap[i])
        }
        assertTrue(capture.partialSnapshot().isEmpty())
    }

    @Test
    fun streamBlockCaptureNeverPublishesGapsAndBoundsPartialBlocks() {
        val blockSize = 512
        val total = 6 * blockSize
        val data = sampleBytes(total)
        val cache = ChunkBlockCache(maxChunks = 16)
        val capture = StreamBlockCapture(cache, "k", total.toLong(), blockSize = blockSize, maxPartialBlocks = 2)

        // Write two disjoint pieces of block 0 with a gap in [100, 200)
        capture.accept(0L, data, 0, 100)
        capture.accept(200L, data, 200, 312)
        assertFalse(cache.contains("k", 0L))
        val spans0 = capture.partialSnapshot()[0L]!!.spans
        assertEquals(listOf(0 to 100, 200 to 512), spans0.map { it.start to it.end })

        // Touch 4 more blocks partially -> partials must stay bounded at maxPartialBlocks (2)
        for (b in 1..4) {
            capture.accept((b * blockSize).toLong(), data, b * blockSize, 64)
        }
        assertTrue(capture.partialSnapshot().size <= 2)
        assertTrue(cache.snapshot("k").isEmpty())
    }

    @Test
    fun smbRemoteAlignmentCombinesPrebufferHeadAndChunksAndRejectsTruncated() = runBlocking {
        val blockSize = 1024
        val total = 3 * blockSize + 400
        val data = sampleBytes(total)
        val item = remoteItem(RemoteProtocol.SMB, "smb-1", "/Album/track.flac", total.toLong())
        val heads = PrebufferHeadCache(maxTracks = 3)
        val chunks = ChunkBlockCache(maxChunks = 8)
        val remote = RemoteAlignmentAudio(
            item = item,
            heads = heads,
            chunks = chunks,
            blockSize = blockSize,
            maxRamBlocks = 8,
            pollDelayMs = 15L,
            cacheUriFactory = ::testUri,
        )

        // Head holds 1.5 blocks: block 0 complete, block 1 truncated (must be ignored from head).
        heads.put(item.path, data.copyOfRange(0, blockSize + 512))
        val smbKey = "smb-1:Album/track.flac:$total"
        // Put a truncated block 1 first -> must be ignored.
        chunks.put(smbKey, 1L, data.copyOfRange(blockSize, blockSize + 200))
        chunks.put(smbKey, 2L, data.copyOfRange(2 * blockSize, 3 * blockSize))
        chunks.put(smbKey, 3L, data.copyOfRange(3 * blockSize, total))
        assertEquals(setOf(0L, 2L, 3L), remote.snapshot().keys)

        val result = async {
            remote.withAudio(temp.root) { source, uri ->
                val full = readAll(source, uri)
                val slice = readAll(source, uri, from = 700L, length = 1500L)
                full to slice
            }
        }

        // Still waiting: block 1 is truncated and ready == false.
        delay(45L)
        assertFalse(result.isCompleted)

        // Supply valid block 1, but playback is still buffering (ready == false).
        chunks.put(smbKey, 1L, data.copyOfRange(blockSize, 2 * blockSize))
        delay(45L)
        assertFalse(result.isCompleted)

        // Playback reaches STATE_READY -> completes immediately.
        remote.ready = true
        val (full, slice) = result.await()
        assertArrayEquals(data, full)
        assertArrayEquals(data.copyOfRange(700, 2200), slice)
    }

    @Test
    fun largeWebDavTrackSpillsBlocksBeforeLruEvictionAndCleansTempFile() = runBlocking {
        val blockSize = 1024
        val total = 5 * blockSize + 111 // 6 blocks > maxRamBlocks (2)
        val data = sampleBytes(total)
        val item = remoteItem(RemoteProtocol.WEBDAV, "dav-1", "/HiRes/symphony.flac", total.toLong())
        val heads = PrebufferHeadCache(maxTracks = 2)
        val chunks = ChunkBlockCache(maxChunks = 2) // Smaller than total blocks to force eviction!
        val remote = RemoteAlignmentAudio(
            item = item,
            heads = heads,
            chunks = chunks,
            blockSize = blockSize,
            maxRamBlocks = 2,
            minFreeBytes = 0L,
            pollDelayMs = 15L,
            cacheUriFactory = ::testUri,
            fileUriFactory = { f -> testUri(f.toURI().toString()) },
        )
        remote.collecting = true
        val capture = requireNotNull(remote.capture)
        val dir = temp.newFolder("spill-ok")

        var observedFile: File? = null
        val job = async {
            remote.withAudio(dir) { source, uri ->
                assertTrue(source is FileDataSource)
                val file = File(java.net.URI(uri.toString()))
                observedFile = file
                file.readBytes()
            }
        }

        // Stream blocks slowly enough that withAudio spills each before the 2-chunk LRU evicts it.
        var pos = 0
        while (pos < total) {
            val end = minOf(total, pos + blockSize)
            capture.accept(pos.toLong(), data, pos, end - pos)
            pos = end
            delay(40L)
        }
        remote.ready = true

        val spilledBytes = job.await()
        assertArrayEquals(data, spilledBytes)
        assertNotNull(observedFile)
        assertFalse("Temp file must be deleted after alignment", observedFile!!.exists())
    }

    @Test
    fun cancelledLargeTrackDeletesTempFileImmediately() = runBlocking {
        val blockSize = 1024
        val total = 4 * blockSize
        val data = sampleBytes(total)
        val item = remoteItem(RemoteProtocol.SFTP, "sftp-1", "/Music/long.wav", total.toLong())
        val remote = RemoteAlignmentAudio(
            item = item,
            heads = PrebufferHeadCache(2),
            chunks = ChunkBlockCache(2),
            blockSize = blockSize,
            maxRamBlocks = 2,
            minFreeBytes = 0L,
            pollDelayMs = 15L,
            cacheUriFactory = ::testUri,
            fileUriFactory = { f -> testUri(f.toURI().toString()) },
        )
        remote.collecting = true
        val dir = temp.newFolder("spill-cancel")

        val job = launch {
            remote.withAudio(dir) { _, _ -> }
        }
        remote.capture!!.accept(0L, data, 0, blockSize)
        delay(50L)
        job.cancelAndJoin()

        val remaining = File(dir, "nla-remote-tmp").listFiles().orEmpty()
        assertTrue("Expected no leftover temp files, found ${remaining.map { it.name }}", remaining.isEmpty())
    }

    @Test
    fun partialFallbackAllowsSkippedTrailingMetadataButWaitsOnMissingMiddle() = runBlocking {
        val blockSize = 1024
        val total = 3 * blockSize + 200 // 3272 bytes; suppose last 120 bytes are trailing WAV LIST chunk
        val playableEnd = total - 120
        val data = sampleBytes(total)
        val item = remoteItem(RemoteProtocol.FTP, "ftp-1", "/Audio/live.wav", total.toLong())
        val verifyCalls = AtomicInteger(0)

        val remote = RemoteAlignmentAudio(
            item = item,
            heads = PrebufferHeadCache(2),
            chunks = ChunkBlockCache(8),
            blockSize = blockSize,
            maxRamBlocks = 8,
            pollDelayMs = 15L,
            cacheUriFactory = ::testUri,
            verifyPartial = { source, uri ->
                verifyCalls.incrementAndGet()
                val read = readAll(source, uri, from = 0L, length = playableEnd.toLong())
                assertEquals(playableEnd, read.size)
            },
        )
        remote.collecting = true
        val capture = requireNotNull(remote.capture)

        val job = async {
            remote.withAudio(temp.root) { source, uri ->
                readAll(source, uri, from = 0L, length = playableEnd.toLong())
            }
        }

        // User jumped over block 1: capture block 0 + block 2 + playable prefix of block 3.
        capture.accept(0L, data, 0, blockSize)
        capture.accept((2 * blockSize).toLong(), data, 2 * blockSize, playableEnd - 2 * blockSize)
        remote.ready = true
        remote.loadedToEnd = true

        delay(80L)
        assertFalse("Missing middle block must keep alignment waiting", job.isCompleted)
        // Must verify once for this coverage state and NOT busy-loop!
        assertEquals(1, verifyCalls.get())

        // Now user replays from start and fills missing block 1 (still never reading trailing 120 bytes).
        capture.accept(blockSize.toLong(), data, blockSize, blockSize)
        val result = job.await()
        assertArrayEquals(data.copyOfRange(0, playableEnd), result)
        assertEquals(2, verifyCalls.get())
    }

    @Test
    fun spilledPartialFallbackValidatesTrailingSkippedMetadata() = runBlocking {
        val blockSize = 1024
        val total = 4 * blockSize + 200 // 5 blocks > maxRamBlocks (2)
        val playableEnd = total - 100
        val data = sampleBytes(total)
        val item = remoteItem(RemoteProtocol.WEBDAV, "dav-2", "/HiRes/master.wav", total.toLong())
        val dir = temp.newFolder("spill-partial")

        val remote = RemoteAlignmentAudio(
            item = item,
            heads = PrebufferHeadCache(2),
            chunks = ChunkBlockCache(2),
            blockSize = blockSize,
            maxRamBlocks = 2,
            minFreeBytes = 0L,
            pollDelayMs = 15L,
            cacheUriFactory = ::testUri,
            fileUriFactory = { f -> testUri(f.toURI().toString()) },
            verifyPartial = { source, uri ->
                val bytes = readAll(source, uri, from = 0L, length = playableEnd.toLong())
                assertEquals(playableEnd, bytes.size)
            },
        )
        remote.collecting = true
        val capture = requireNotNull(remote.capture)

        val job = async {
            remote.withAudio(dir) { source, uri ->
                assertTrue(source is SpilledPlaybackBlocks)
                readAll(source, uri, from = 0L, length = playableEnd.toLong())
            }
        }

        // Stream blocks 0..3 completely, and only the playable prefix of block 4 (skipping trailing 100 bytes).
        for (b in 0..3) {
            capture.accept((b * blockSize).toLong(), data, b * blockSize, blockSize)
            delay(35L)
        }
        capture.accept((4 * blockSize).toLong(), data, 4 * blockSize, playableEnd - 4 * blockSize)
        remote.ready = true
        remote.loadedToEnd = true

        val result = job.await()
        assertArrayEquals(data.copyOfRange(0, playableEnd), result)
        assertTrue(File(dir, "nla-remote-tmp").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun remoteAlignmentIdentityDistinguishesProtocolConnectionPathSizeAndMtime() {
        val heads = PrebufferHeadCache(2)
        val chunks = ChunkBlockCache(2)
        val base = RemoteAlignmentAudio(remoteItem(RemoteProtocol.SMB, "c1", "/a/song.mp3", 1000L, 100L), heads, chunks)
        val diffProto = RemoteAlignmentAudio(remoteItem(RemoteProtocol.WEBDAV, "c1", "/a/song.mp3", 1000L, 100L), heads, chunks)
        val diffConn = RemoteAlignmentAudio(remoteItem(RemoteProtocol.SMB, "c2", "/a/song.mp3", 1000L, 100L), heads, chunks)
        val diffSize = RemoteAlignmentAudio(remoteItem(RemoteProtocol.SMB, "c1", "/a/song.mp3", 1001L, 100L), heads, chunks)
        val diffMtime = RemoteAlignmentAudio(remoteItem(RemoteProtocol.SMB, "c1", "/a/song.mp3", 1000L, 200L), heads, chunks)

        assertNotEquals(base.identity, diffProto.identity)
        assertNotEquals(base.identity, diffConn.identity)
        assertNotEquals(base.identity, diffSize.identity)
        assertNotEquals(base.identity, diffMtime.identity)

        val root = temp.newFolder("cache-root")
        val lyrics = LyricsParser.parse("天晴\n下雨")
        val value = LyricAlignment(
            listOf(AlignedLyricLine(0, intArrayOf(1, 2), intArrayOf(100, 200), intArrayOf(180, 350), true)),
            null,
            false,
        )
        AlignmentCache(root, base.identity, lyrics.lines).write(value)
        assertNotNull(AlignmentCache(root, base.identity, lyrics.lines).read())
        assertNull(AlignmentCache(root, diffMtime.identity, lyrics.lines).read())
        assertNull(AlignmentCache(root, diffProto.identity, lyrics.lines).read())
    }

    @Test
    fun remoteMediaDataSourceCapturesPrefixAndStreamWhileIgnoringSidecarsAndZeroExtraOpens() = runBlocking {
        val blockSize = 1024
        val total = 2 * blockSize + 300
        val audioBytes = sampleBytes(total)
        val sidecarBytes = "WEBVTT\n\n00:00.000 --> 00:01.000\nhello\n".toByteArray()
        val item = remoteItem(RemoteProtocol.WEBDAV, "dav-9", "/Music/track.mp3", total.toLong())
        val sidecar = remoteItem(RemoteProtocol.WEBDAV, "dav-9", "/Music/track.vtt", sidecarBytes.size.toLong())
        val audioUri = testUri("webdav://dav-9/Music/track.mp3")
        val sidecarUri = testUri("webdav://dav-9/Music/track.vtt")

        val heads = PrebufferHeadCache(maxTracks = 2).apply {
            // Put a 1.5-block head prefix so RemoteMediaDataSource must hand off mid-block to the live stream.
            put(item.path, audioBytes.copyOfRange(0, blockSize + 512))
        }
        val chunks = ChunkBlockCache(maxChunks = 8)
        val remote = RemoteAlignmentAudio(
            item = item,
            heads = heads,
            chunks = chunks,
            blockSize = blockSize,
            maxRamBlocks = 8,
            pollDelayMs = 15L,
            cacheUriFactory = ::testUri,
        ).apply { collecting = true }

        val audioStreamOpens = AtomicInteger(0)
        val repo = object : RemoteFileRepository {
            override suspend fun testConnection(config: SmbConnectionConfig) = error("unused")
            override suspend fun listDirectory(
                config: SmbConnectionConfig,
                remotePath: String,
                showHidden: Boolean,
                sortField: SortField,
                sortAscending: Boolean,
                smartNumericSort: Boolean,
            ) = error("unused")
            override fun openTransferStream(config: SmbConnectionConfig, remotePath: String): RemoteStream = error("unused")
            override suspend fun upload(config: SmbConnectionConfig, remotePath: String, size: Long, write: (OutputStream) -> Unit) = error("unused")
            override suspend fun downloadToLocal(
                config: SmbConnectionConfig,
                remotePath: String,
                destFile: File,
                onBytes: (Long) -> Unit,
                isCancelled: () -> Boolean,
            ) = error("unused")
            override suspend fun <T : Any> readImageThumbnailOrFull(
                connectionId: String,
                remotePath: String,
                version: String,
                maxHeaderBytes: Int,
                maxFullBytes: Int,
                tryDecodeHeader: (ByteArray) -> T?,
                decodeFull: (ByteArray) -> T?,
            ) = error("unused")
            override suspend fun readFileBytesInMemory(
                connectionId: String,
                remotePath: String,
                version: String,
                maxBytes: Int,
                priority: SmbReadPriority,
            ) = error("unused")
            override suspend fun writeTextRemote(connectionId: String, remotePath: String, content: String) = error("unused")
            override suspend fun createFolder(config: SmbConnectionConfig, parentRelativePath: String, name: String) = error("unused")
            override suspend fun createTextFile(config: SmbConnectionConfig, parentRelativePath: String, name: String) = error("unused")
            override suspend fun move(config: SmbConnectionConfig, relativePath: String, destinationPath: String, isDirectory: Boolean) = error("unused")
            override suspend fun delete(config: SmbConnectionConfig, relativePath: String, isDirectory: Boolean, recursive: Boolean) = error("unused")
            override fun openBlockingStreamAt(connectionId: String, remotePath: String, offset: Long): RemoteStream {
                val payload = if (remotePath.endsWith(".vtt")) sidecarBytes else {
                    audioStreamOpens.incrementAndGet()
                    audioBytes
                }
                return object : RemoteStream {
                    override val totalLength: Long = payload.size.toLong()
                    private var pos = offset.toInt().coerceIn(0, payload.size)
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (pos >= payload.size) return -1
                        val n = minOf(length, payload.size - pos, 211)
                        payload.copyInto(buffer, offset, pos, pos + n)
                        pos += n
                        return n
                    }
                    override fun close() = Unit
                }
            }
        }

        val ds = RemoteMediaDataSource.Factory(
            repository = repo,
            item = item,
            sidecars = mapOf(sidecarUri to sidecar),
            chunkCache = chunks,
            prebufferCache = heads,
            capture = remote.capture,
        ).createDataSource()

        // Reading a sidecar subtitle must never corrupt the captured audio blocks.
        assertArrayEquals(sidecarBytes, readAll(ds, sidecarUri))
        // Reading the audio seamlessly across prebuffer head + live stream captures all blocks.
        assertArrayEquals(audioBytes, readAll(ds, audioUri))
        assertEquals(1, audioStreamOpens.get())

        remote.ready = true
        val alignedInput = remote.withAudio(temp.root) { source, uri ->
            readAll(source, uri)
        }
        assertArrayEquals(audioBytes, alignedInput)
        // Alignment must NEVER open a second connection to the NAS repository.
        assertEquals(1, audioStreamOpens.get())
    }
}
