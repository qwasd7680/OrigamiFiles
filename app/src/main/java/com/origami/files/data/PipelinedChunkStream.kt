package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.IOException
import java.util.LinkedHashMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Thread-safe bounded LRU cache of aligned file chunks scoped to a single playback session.
 * Eliminates redundant network round-trips when ExoPlayer probes headers (offset 0) and
 * trailers (MP4 moov / MKV Cues) across repeated open/close seek bursts.
 */
class ChunkBlockCache(private val maxChunks: Int = 8) {
    private val lock = Any()
    private val map = object : LinkedHashMap<Pair<String, Long>, ByteArray>(maxChunks + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Long>, ByteArray>?): Boolean =
            size > maxChunks
    }
    private val lengths = object : LinkedHashMap<String, Long>(66, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > 64
    }

    fun get(key: String, chunkIndex: Long): ByteArray? = synchronized(lock) {
        map[key to chunkIndex]
    }

    /** Immutable byte arrays are published only after a read completes. Do not promote
     * alignment reads in the playback LRU or hold its lock during decoding or disk I/O. */
    internal fun snapshot(key: String): Map<Long, ByteArray> = synchronized(lock) {
        buildMap {
            for ((address, bytes) in map) if (address.first == key) put(address.second, bytes)
        }
    }

    internal fun contains(key: String, chunkIndex: Long): Boolean = synchronized(lock) {
        map.containsKey(key to chunkIndex)
    }

    fun put(key: String, chunkIndex: Long, data: ByteArray) = synchronized(lock) {
        map[key to chunkIndex] = data
    }

    fun getLength(key: String): Long? = synchronized(lock) {
        lengths[key]
    }

    fun putLength(key: String, length: Long) {
        if (length <= 0L) return
        synchronized(lock) { lengths[key] = length }
    }

    fun clear() = synchronized(lock) {
        map.clear()
        lengths.clear()
    }
}

/**
 * High-throughput asynchronous pipelined chunked read-ahead stream over a random-access remote file.
 *
 * ExoPlayer frequently reads tiny 16 B - 64 KB spans during demuxing; serving those directly over
 * SMB2 pays a full LAN RTT per call (~100-300 KB/s). This wrapper aligns network reads to 1 MB
 * blocks and keeps up to [prefetchChunks] upcoming blocks in flight across parallel reader workers,
 * delivering RAM-speed reads to ExoPlayer and multi-tens-of-MB/s LAN throughput on large files.
 */
class PipelinedChunkStream(
    override val totalLength: Long,
    initialPosition: Long,
    private val cacheKey: String? = null,
    private val chunkCache: ChunkBlockCache? = null,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    private val prefetchChunks: Int = DEFAULT_PREFETCH_CHUNKS,
    private val executor: ExecutorService = sharedExecutor,
    private val readAt: (fileOffset: Long, dest: ByteArray, destOffset: Int, length: Int) -> Int,
    private val onClose: () -> Unit,
) : RemoteStream {

    companion object {
        const val DEFAULT_CHUNK_SIZE: Int = 1024 * 1024 // 1 MB aligned to SMB2 large MTU reads
        const val DEFAULT_PREFETCH_CHUNKS: Int = 6 // 6 MB read-ahead window
        const val PROBE_CHUNK_SIZE: Int = 256 * 1024 // 256 KB lightweight probe reads
        const val PROBE_PREFETCH_CHUNKS: Int = 1 // 256 KB read-ahead so thumbnails never starve playback
        private val workerId = AtomicInteger(1)
        private val probeWorkerId = AtomicInteger(1)
        internal val sharedExecutor: ExecutorService = Executors.newFixedThreadPool(4) { runnable ->
            Thread(runnable, "origami-smb-prefetch-${workerId.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
        internal val probeExecutor: ExecutorService = Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "origami-smb-probe-${probeWorkerId.getAndIncrement()}").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }
    }

    private var position: Long = initialPosition.coerceAtLeast(0L)
    private val closed = AtomicBoolean(false)
    private val closeDispatched = AtomicBoolean(false)
    private val activeReads = AtomicInteger(0)
    private val inFlight = ConcurrentHashMap<Long, CompletableFuture<ByteArray>>()

    private fun maybeDispatchClose() {
        if (closed.get() && activeReads.get() == 0 && closeDispatched.compareAndSet(false, true)) {
            runCatching { onClose() }
        }
    }

    init {
        if (totalLength < 0L || position < totalLength) {
            schedulePrefetch(position / chunkSize)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length <= 0) return 0
        if (closed.get()) throw IOException(AppStrings.get(R.string.err_remote_stream_closed))
        if (totalLength >= 0L && position >= totalLength) return -1

        val chunkIndex = position / chunkSize
        val offsetInChunk = (position % chunkSize).toInt()

        val data = awaitChunk(chunkIndex)
        if (offsetInChunk >= data.size) {
            return -1
        }
        val toCopy = minOf(length, data.size - offsetInChunk)
        System.arraycopy(data, offsetInChunk, buffer, offset, toCopy)
        position += toCopy

        val nextChunk = position / chunkSize
        if (nextChunk > chunkIndex) {
            schedulePrefetch(nextChunk)
            evictBehind(nextChunk - 1)
        }
        return toCopy
    }

    private fun schedulePrefetch(fromChunk: Long) {
        if (closed.get()) return
        val maxChunkExclusive = when {
            totalLength == 0L -> 0L
            totalLength > 0L -> (totalLength - 1L) / chunkSize + 1L
            else -> fromChunk + prefetchChunks + 1L
        }
        val endChunk = minOf(fromChunk + prefetchChunks, maxChunkExclusive - 1L)
        if (endChunk < fromChunk) return

        for (idx in fromChunk..endChunk) {
            ensureChunkRequested(idx)
        }
    }

    private fun ensureChunkRequested(chunkIndex: Long): CompletableFuture<ByteArray> {
        inFlight[chunkIndex]?.let { return it }

        if (cacheKey != null && chunkCache != null) {
            chunkCache.get(cacheKey, chunkIndex)?.let { cached ->
                val done = CompletableFuture.completedFuture(cached)
                inFlight.putIfAbsent(chunkIndex, done)
                return done
            }
        }

        val future = CompletableFuture<ByteArray>()
        val existing = inFlight.putIfAbsent(chunkIndex, future)
        if (existing != null) return existing

        try {
            executor.execute {
                if (closed.get()) {
                    future.cancel(false)
                    return@execute
                }
                try {
                    val bytes = fetchChunkBlocking(chunkIndex)
                    val chunkStart = chunkIndex * chunkSize.toLong()
                    val expectedLen = if (totalLength >= 0L) {
                        minOf(chunkSize.toLong(), (totalLength - chunkStart).coerceAtLeast(0L)).toInt()
                    } else {
                        chunkSize
                    }
                    if (!closed.get() && cacheKey != null && chunkCache != null && bytes.isNotEmpty() && bytes.size == expectedLen) {
                        chunkCache.put(cacheKey, chunkIndex, bytes)
                    }
                    future.complete(bytes)
                } catch (t: Throwable) {
                    inFlight.remove(chunkIndex, future)
                    future.completeExceptionally(t)
                }
            }
        } catch (t: Throwable) {
            inFlight.remove(chunkIndex, future)
            future.completeExceptionally(t)
        }
        return future
    }

    private fun fetchChunkBlocking(chunkIndex: Long): ByteArray {
        val chunkStart = chunkIndex * chunkSize.toLong()
        if (totalLength >= 0L && chunkStart >= totalLength) {
            return ByteArray(0)
        }
        val targetLen = if (totalLength >= 0L) {
            minOf(chunkSize.toLong(), totalLength - chunkStart).toInt()
        } else {
            chunkSize
        }
        if (targetLen <= 0) return ByteArray(0)

        val buf = ByteArray(targetLen)
        var filled = 0
        activeReads.incrementAndGet()
        try {
            while (filled < targetLen) {
                if (closed.get()) throw IOException(AppStrings.get(R.string.err_remote_stream_closed))
                val read = readAt(chunkStart + filled, buf, filled, targetLen - filled)
                if (read <= 0) break
                filled += read
            }
        } finally {
            activeReads.decrementAndGet()
            maybeDispatchClose()
        }
        return if (filled == targetLen) buf else buf.copyOf(filled)
    }

    private fun awaitChunk(chunkIndex: Long): ByteArray {
        val future = ensureChunkRequested(chunkIndex)
        return try {
            future.get(15L, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.CancellationException) {
            throw IOException(AppStrings.get(R.string.err_remote_stream_closed), e)
        } catch (e: TimeoutException) {
            inFlight.remove(chunkIndex, future)
            future.cancel(true)
            throw IOException(AppStrings.get(R.string.err_conn_timeout_nas), e)
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            if (cause is IOException) throw cause
            throw IOException(cause.message ?: AppStrings.get(R.string.err_remote_chunk_read), cause)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException(AppStrings.get(R.string.err_remote_stream_interrupted), e)
        }
    }

    private fun evictBehind(minKeepChunk: Long) {
        if (minKeepChunk <= 0L) return
        val keys = inFlight.keys()
        while (keys.hasMoreElements()) {
            val k = keys.nextElement()
            if (k < minKeepChunk) {
                inFlight.remove(k)?.cancel(false)
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val keys = inFlight.keys()
        while (keys.hasMoreElements()) {
            val k = keys.nextElement()
            inFlight.remove(k)?.cancel(false)
        }
        maybeDispatchClose()
    }
}
