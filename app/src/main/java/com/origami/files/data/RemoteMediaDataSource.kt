package com.origami.files.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.IOException

/**
 * Thread-safe bounded LRU cache holding the exact offset-0 byte prefix of prebuffered remote
 * audio tracks (previous & next neighbors) so track switching starts instantaneously from RAM.
 */
class PrebufferHeadCache(private val maxTracks: Int = 3) {
    private val lock = Any()
    private val map = object : LinkedHashMap<String, ByteArray>(maxTracks + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean =
            size > maxTracks
    }

    fun get(key: String): ByteArray? = synchronized(lock) { map[key] }

    internal fun peek(key: String): ByteArray? = synchronized(lock) {
        map.entries.firstOrNull { it.key == key }?.value
    }

    fun put(key: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        synchronized(lock) { map[key] = bytes }
    }

    fun clear() = synchronized(lock) { map.clear() }
}

/**
 * Custom Media3 DataSource that streams SMB, FTP, and SFTP video/audio directly
 * without downloading the full file first (supports random-access seeking for .mov/.mp4).
 * When a prebuffered head prefix exists for offset-0 reads, serves directly from RAM and
 * seamlessly hands off to the network stream if playback reads beyond the cached prefix.
 */
@OptIn(UnstableApi::class)
class RemoteMediaDataSource(
    private val repository: RemoteFileRepository,
    private val item: FileItem,
    private val sidecars: Map<Uri, FileItem>,
    private val chunkCache: ChunkBlockCache,
    private val prebufferCache: PrebufferHeadCache? = null,
    private val capture: PlaybackByteCapture? = null,
) : BaseDataSource(/* isNetwork = */ true) {

    private var currentUri: Uri? = null
    private var opened = false
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var streamHandle: RemoteStream? = null
    private var activeSource: FileItem? = null
    private var currentPosition: Long = 0L
    private var activePrefix: ByteArray? = null

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.position < 0L) throw IOException("Negative position: ${dataSpec.position}")
        val source = sidecars[dataSpec.uri] ?: item
        val connId = source.smbConnectionId ?: throw IOException(AppStrings.get(R.string.err_remote_conn_id_missing))
        val relPath = source.smbRelativePath ?: throw IOException(AppStrings.get(R.string.err_remote_path_missing))

        currentUri = dataSpec.uri
        activeSource = source
        currentPosition = dataSpec.position
        transferInitializing(dataSpec)

        val cachedPrefix = prebufferCache?.get(source.path)
            ?.takeIf { source.sizeBytes > 0L && dataSpec.position < it.size }
        if (cachedPrefix != null) {
            activePrefix = cachedPrefix
            streamHandle = null
            val avail = (source.sizeBytes - dataSpec.position).coerceAtLeast(0L)
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(dataSpec.length, avail)
            } else {
                avail
            }
            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        }

        activePrefix = null
        try {
            val handle = repository.openBlockingStreamAt(connId, relPath, dataSpec.position, chunkCache)
            streamHandle = handle
            val totalLength = handle.totalLength
            val avail = if (totalLength >= 0L) (totalLength - dataSpec.position).coerceAtLeast(0L) else -1L
            bytesRemaining = when {
                dataSpec.length != C.LENGTH_UNSET.toLong() && avail >= 0L -> minOf(dataSpec.length, avail)
                dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
                avail >= 0L -> avail
                else -> C.LENGTH_UNSET.toLong()
            }

            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (t: Throwable) {
            closeQuietly()
            throw IOException(t.message ?: AppStrings.get(R.string.err_remote_stream_open), t)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }

        // Serve from RAM prebuffer prefix if current position is inside the cached head bytes
        val prefix = activePrefix
        if (prefix != null && currentPosition < prefix.size) {
            val pOff = currentPosition.toInt()
            val copyLen = minOf(toRead, prefix.size - pOff)
            System.arraycopy(prefix, pOff, buffer, offset, copyLen)
            if (activeSource === item) capture?.accept(currentPosition, buffer, offset, copyLen)
            currentPosition += copyLen
            if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
                bytesRemaining -= copyLen.toLong()
            }
            bytesTransferred(copyLen)
            return copyLen
        }

        // Seamlessly open the live network stream once playback crosses past the prebuffered head
        val stream = streamHandle ?: run {
            val source = activeSource ?: throw IOException(AppStrings.get(R.string.err_remote_stream_not_open))
            val connId = source.smbConnectionId ?: throw IOException(AppStrings.get(R.string.err_remote_conn_id_missing))
            val relPath = source.smbRelativePath ?: throw IOException(AppStrings.get(R.string.err_remote_path_missing))
            activePrefix = null
            try {
                repository.openBlockingStreamAt(connId, relPath, currentPosition, chunkCache).also {
                    streamHandle = it
                }
            } catch (t: Throwable) {
                throw IOException(t.message ?: AppStrings.get(R.string.err_remote_stream_open), t)
            }
        }

        val read = try {
            stream.read(buffer, offset, toRead)
        } catch (t: Throwable) {
            throw IOException(t.message ?: AppStrings.get(R.string.err_remote_stream_read), t)
        }

        if (read <= 0) {
            return C.RESULT_END_OF_INPUT
        }
        if (activeSource === item) capture?.accept(currentPosition, buffer, offset, read)
        currentPosition += read
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read.toLong()
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        activeSource = null
        activePrefix = null
        closeQuietly()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeQuietly() {
        streamHandle?.let { runCatching { it.close() } }
        streamHandle = null
    }

    class Factory(
        private val repository: RemoteFileRepository,
        private val item: FileItem,
        private val sidecars: Map<Uri, FileItem> = emptyMap(),
        private val chunkCache: ChunkBlockCache = ChunkBlockCache(maxChunks = 8),
        private val prebufferCache: PrebufferHeadCache? = null,
        private val capture: PlaybackByteCapture? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            RemoteMediaDataSource(repository, item, sidecars, chunkCache, prebufferCache, capture)
    }
}
