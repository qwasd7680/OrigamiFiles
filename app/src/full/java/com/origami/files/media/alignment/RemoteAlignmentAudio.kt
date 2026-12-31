@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.media.alignment

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import com.origami.files.data.CapturedPartialBlock
import com.origami.files.data.CapturedSpan
import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileItem
import com.origami.files.data.PipelinedChunkStream
import com.origami.files.data.PlaybackByteCapture
import com.origami.files.data.PrebufferHeadCache
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.StreamBlockCapture
import com.origami.files.media.RemoteTimingSession
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val DEFAULT_BLOCK_SIZE = PipelinedChunkStream.DEFAULT_CHUNK_SIZE
private const val DEFAULT_MAX_RAM_BLOCKS = 48
private const val DEFAULT_MIN_FREE_BYTES = 64L * DEFAULT_BLOCK_SIZE
private const val TEMP_DIR_NAME = "nla-remote-tmp"
internal const val MAX_REMOTE_AUDIO_BYTES = 256L * DEFAULT_BLOCK_SIZE

/**
 * Thrown when an offline demuxer requests a byte range that playback has not fetched yet.
 * Deliberately extends [IOException] (not [EOFException]) so Media3 extractor sniffing does
 * not swallow it as a benign short-stream probe.
 */
internal class IncompletePlaybackCacheException : IOException("Playback cache is missing required audio bytes")

/** Session-scoped, read-only view of playback data. There is deliberately no NAS client here. */
internal class RemoteAlignmentAudio internal constructor(
    override val item: FileItem,
    private val heads: PrebufferHeadCache,
    private val chunks: ChunkBlockCache,
    private val blockSize: Int = DEFAULT_BLOCK_SIZE,
    private val maxRamBlocks: Int = DEFAULT_MAX_RAM_BLOCKS,
    private val minFreeBytes: Long = DEFAULT_MIN_FREE_BYTES,
    private val pollDelayMs: Long = 250L,
    private val cacheUriFactory: (String) -> Uri = ::defaultCacheUri,
    private val fileUriFactory: (File) -> Uri = Uri::fromFile,
    private val verifyPartial: (DataSource, Uri) -> Unit = ::verifyAudioReadable,
) : RemoteTimingSession {
    private val totalBytes = item.sizeBytes
    private val protocol = item.remoteProtocol ?: RemoteProtocol.SMB
    private val path = SmbPathUtils.normalize(requireNotNull(item.smbRelativePath))
    val identity = listOf("remote", protocol.name, item.smbConnectionId, item.remoteSource, path, totalBytes, item.lastModifiedMs)
        .joinToString("\u0000")
    private val key = if (protocol == RemoteProtocol.SMB) "${item.smbConnectionId}:$path:$totalBytes" else identity

    @Volatile override var ready = false
    @Volatile override var loadedToEnd = false
    @Volatile override var collecting = false

    private val streamCapture: StreamBlockCapture? = if (protocol == RemoteProtocol.SMB) null else {
        StreamBlockCapture(chunks, key, totalBytes, blockSize = blockSize)
    }

    override val capture: PlaybackByteCapture? = streamCapture?.let { writer ->
        PlaybackByteCapture { position, buffer, offset, length ->
            if (collecting) writer.accept(position, buffer, offset, length)
        }
    }

    /** Never keep incomplete arrays, or splice a truncated network response into a full song. */
    internal fun snapshot(): Map<Long, BlockSlice> {
        val head = heads.peek(item.path)
        val cached = chunks.snapshot(key)
        val out = HashMap<Long, BlockSlice>(cached.size + 4)
        for ((index, data) in cached) {
            val offset = index * blockSize.toLong()
            if (offset !in 0L until totalBytes) continue
            val expected = minOf(totalBytes - offset, blockSize.toLong()).toInt()
            if (data.size == expected) out[index] = BlockSlice(data, 0, expected)
        }
        if (head != null) {
            var offset = 0
            while (offset < head.size && offset.toLong() < totalBytes) {
                val expected = minOf(totalBytes - offset.toLong(), blockSize.toLong()).toInt()
                if (head.size - offset < expected) break
                out[offset.toLong() / blockSize.toLong()] = BlockSlice(head, offset, expected)
                offset += expected
            }
        }
        return out
    }

    private fun partialSnapshot(): Map<Long, CapturedPartialBlock> =
        streamCapture?.partialSnapshot().orEmpty()

    private fun coverageSignature(complete: Map<Long, *>, partials: Map<Long, CapturedPartialBlock>): Long {
        var partialBytes = 0L
        for (p in partials.values) {
            for (s in p.spans) partialBytes += (s.end - s.start)
        }
        return complete.size.toLong() * 1_000_000_007L + partialBytes * 31L + (streamCapture?.observedBytes ?: 0L)
    }

    private fun coverageSignature(writtenCount: Int, partials: Map<Long, CapturedPartialBlock>): Long {
        var partialBytes = 0L
        for (p in partials.values) {
            for (s in p.spans) partialBytes += (s.end - s.start)
        }
        return writtenCount.toLong() * 1_000_000_007L + partialBytes * 31L + (streamCapture?.observedBytes ?: 0L)
    }

    /** Small tracks stay in RAM. For tracks larger than the LRU budget, save blocks before
     * eviction on the analysis coroutine. Never wait for disk or a consumer on a playback thread. */
    suspend fun <T> withAudio(dir: File, use: suspend (DataSource, Uri) -> T): T {
        require(totalBytes in 1..MAX_REMOTE_AUDIO_BYTES)
        val count = ((totalBytes - 1L) / blockSize.toLong() + 1L).toInt()
        val uri = cacheUriFactory(item.name)
        if (count <= maxRamBlocks) {
            var lastPartialSignature = Long.MIN_VALUE
            while (true) {
                currentCoroutineContext().ensureActive()
                if (ready) {
                    val blocks = snapshot()
                    if (blocks.size == count) {
                        return use(PlaybackBlocks(blocks, totalBytes, blockSize), uri)
                    }
                    if (loadedToEnd && streamCapture != null) {
                        val sig = streamCapture.partialSignature()
                        if (sig != lastPartialSignature) {
                            val partials = partialSnapshot()
                            if (partials.isNotEmpty()) {
                                lastPartialSignature = sig
                                val merged = HashMap<Long, BlockSlice>(blocks.size + partials.size)
                                merged.putAll(blocks)
                                for ((idx, partial) in partials) {
                                    if (idx !in merged) {
                                        merged[idx] = BlockSlice(partial.data, 0, partial.data.size, partial.spans)
                                    }
                                }
                                if (tryVerify(PlaybackBlocks(merged, totalBytes, blockSize), uri)) {
                                    return use(PlaybackBlocks(merged, totalBytes, blockSize), uri)
                                }
                            }
                        }
                    }
                }
                delay(pollDelayMs)
            }
        }

        val tempDir = File(dir, TEMP_DIR_NAME).apply { mkdirs() }
        sweepOrphanedTempFilesOnce(tempDir)
        if (tempDir.usableSpace < totalBytes + minFreeBytes) throw IOException("Insufficient temporary storage")
        val temp = File.createTempFile("nla-", ".tmp", tempDir)
        try {
            val written = BooleanArray(count)
            var writtenCount = 0
            var missing = count
            var lastPartialSignature = Long.MIN_VALUE
            var partialReadySpans: Map<Long, List<CapturedSpan>>? = null

            RandomAccessFile(temp, "rw").use { out ->
                while (missing > 0) {
                    for ((index, block) in snapshot()) {
                        currentCoroutineContext().ensureActive()
                        val idx = index.toInt()
                        if (idx !in written.indices || written[idx]) continue
                        out.seek(index * blockSize.toLong())
                        out.write(block.data, block.start, block.length)
                        written[idx] = true
                        writtenCount++
                        missing--
                    }
                    if (missing == 0) break
                    if (ready && loadedToEnd && streamCapture != null) {
                        val partials = partialSnapshot()
                        if (partials.isNotEmpty()) {
                            val sig = coverageSignature(writtenCount, partials)
                            if (sig != lastPartialSignature) {
                                lastPartialSignature = sig
                                val spansByIndex = HashMap<Long, List<CapturedSpan>>(partials.size)
                                for ((index, partial) in partials) {
                                    val idx = index.toInt()
                                    if (idx !in written.indices || written[idx]) continue
                                    val blockStart = index * blockSize.toLong()
                                    for (span in partial.spans) {
                                        out.seek(blockStart + span.start.toLong())
                                        out.write(partial.data, span.start, span.end - span.start)
                                    }
                                    spansByIndex[index] = partial.spans
                                }
                                if (spansByIndex.isNotEmpty()) {
                                    val probe = SpilledPlaybackBlocks(temp, totalBytes, blockSize, written.copyOf(), spansByIndex)
                                    if (tryVerify(probe, uri)) {
                                        partialReadySpans = spansByIndex
                                        break
                                    }
                                }
                            }
                        }
                    }
                    delay(pollDelayMs)
                }
            }
            while (!ready) {
                currentCoroutineContext().ensureActive()
                delay(pollDelayMs)
            }
            val verifiedPartialSpans = partialReadySpans
            return if (verifiedPartialSpans != null) {
                use(SpilledPlaybackBlocks(temp, totalBytes, blockSize, written, verifiedPartialSpans), uri)
            } else {
                use(FileDataSource(), fileUriFactory(temp))
            }
        } finally {
            temp.delete()
        }
    }

    private fun tryVerify(source: DataSource, uri: Uri): Boolean = try {
        verifyPartial(source, uri)
        true
    } catch (_: IncompletePlaybackCacheException) {
        false
    } catch (_: IOException) {
        false
    }

    companion object {
        private val swept = AtomicBoolean(false)

        private fun sweepOrphanedTempFilesOnce(tempDir: File) {
            if (!swept.compareAndSet(false, true)) return
            tempDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("nla-") && file.name.endsWith(".tmp")) {
                    file.delete()
                }
            }
        }
    }
}

private fun defaultCacheUri(name: String): Uri =
    Uri.Builder().scheme("cache").authority("track").appendPath(name).build()

private fun verifyAudioReadable(source: DataSource, uri: Uri) {
    AudioSampleReader(source, uri).use { reader ->
        reader.readFormat()
        while (reader.next() >= 0) {
            // Only validate demuxing through every audio packet; no decoding or inference.
        }
    }
}

internal class BlockSlice(
    val data: ByteArray,
    val start: Int,
    val length: Int,
    val spans: List<CapturedSpan>? = null,
) {
    fun availableFrom(within: Int): Int {
        if (within < 0 || within >= length) return 0
        val covered = spans ?: return length - within
        for (span in covered) {
            if (within < span.start) return 0
            if (within < span.end) return span.end - within
        }
        return 0
    }
}

/** A complete or span-verified snapshot pins immutable blocks only for the duration of offline decoding. */
internal class PlaybackBlocks(
    private val blocks: Map<Long, BlockSlice>,
    private val totalBytes: Long,
    private val blockSize: Int = DEFAULT_BLOCK_SIZE,
) : BaseDataSource(false) {
    private var current: Uri? = null
    private var position = 0L
    private var end = 0L

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.position > totalBytes) throw EOFException()
        transferInitializing(dataSpec)
        current = dataSpec.uri
        position = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) totalBytes else position + minOf(totalBytes - position, dataSpec.length)
        transferStarted(dataSpec)
        return end - position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= end) return C.RESULT_END_OF_INPUT
        val block = blocks[position / blockSize.toLong()] ?: throw IncompletePlaybackCacheException()
        val within = (position % blockSize.toLong()).toInt()
        val available = block.availableFrom(within)
        if (available <= 0) throw IncompletePlaybackCacheException()
        val n = minOf(length, available, (end - position).toInt())
        if (n <= 0) throw EOFException()
        block.data.copyInto(buffer, offset, block.start + within, block.start + within + n)
        position += n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = current

    override fun close() {
        if (current != null) transferEnded()
        current = null
    }
}

/** Disk-backed read-only source for large tracks (>48 MiB) that enforces exact verified byte coverage. */
internal class SpilledPlaybackBlocks(
    private val file: File,
    private val totalBytes: Long,
    private val blockSize: Int,
    private val completeBlocks: BooleanArray,
    private val partialSpans: Map<Long, List<CapturedSpan>>,
) : BaseDataSource(false) {
    private var current: Uri? = null
    private var raf: RandomAccessFile? = null
    private var position = 0L
    private var end = 0L

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.position > totalBytes) throw EOFException()
        transferInitializing(dataSpec)
        raf = RandomAccessFile(file, "r")
        current = dataSpec.uri
        position = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) totalBytes else position + minOf(totalBytes - position, dataSpec.length)
        transferStarted(dataSpec)
        return end - position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= end) return C.RESULT_END_OF_INPUT
        val index = position / blockSize.toLong()
        val idx = index.toInt()
        val blockStart = index * blockSize.toLong()
        val expectedBlockSize = minOf(blockSize.toLong(), totalBytes - blockStart).toInt()
        val within = (position - blockStart).toInt()
        val available = when {
            idx in completeBlocks.indices && completeBlocks[idx] -> expectedBlockSize - within
            else -> availableInSpans(partialSpans[index], within)
        }
        if (available <= 0) throw IncompletePlaybackCacheException()
        val toRead = minOf(length, available, (end - position).toInt())
        if (toRead <= 0) throw EOFException()
        val handle = raf ?: throw IOException("Spilled source is closed")
        handle.seek(position)
        val n = handle.read(buffer, offset, toRead)
        if (n <= 0) throw EOFException()
        position += n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = current

    override fun close() {
        raf?.let { runCatching { it.close() } }
        raf = null
        if (current != null) transferEnded()
        current = null
    }

    private fun availableInSpans(spans: List<CapturedSpan>?, within: Int): Int {
        if (spans == null) return 0
        for (span in spans) {
            if (within < span.start) return 0
            if (within < span.end) return span.end - within
        }
        return 0
    }
}
