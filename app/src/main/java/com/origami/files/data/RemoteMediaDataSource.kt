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
 * Custom Media3 DataSource that streams SMB, FTP, and SFTP video/audio directly
 * without downloading the full file first (supports random-access seeking for .mov/.mp4).
 */
@OptIn(UnstableApi::class)
class RemoteMediaDataSource(
    private val repository: RemoteFileRepository,
    private val item: FileItem,
    private val sidecars: Map<Uri, FileItem>,
    private val chunkCache: ChunkBlockCache,
) : BaseDataSource(/* isNetwork = */ true) {

    private var currentUri: Uri? = null
    private var opened = false
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var streamHandle: RemoteStream? = null

    override fun open(dataSpec: DataSpec): Long {
        val source = sidecars[dataSpec.uri] ?: item
        val connId = source.smbConnectionId ?: throw IOException(AppStrings.get(R.string.err_remote_conn_id_missing))
        val relPath = source.smbRelativePath ?: throw IOException(AppStrings.get(R.string.err_remote_path_missing))

        currentUri = dataSpec.uri
        transferInitializing(dataSpec)

        try {
            val handle = repository.openBlockingStreamAt(connId, relPath, dataSpec.position, chunkCache)
            streamHandle = handle
            val totalLength = handle.totalLength
            bytesRemaining = when {
                dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
                totalLength >= 0L -> (totalLength - dataSpec.position).coerceAtLeast(0L)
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

        val read = try {
            val stream = streamHandle ?: throw IOException(AppStrings.get(R.string.err_remote_stream_not_open))
            stream.read(buffer, offset, toRead)
        } catch (t: Throwable) {
            throw IOException(t.message ?: AppStrings.get(R.string.err_remote_stream_read), t)
        }

        if (read <= 0) {
            return C.RESULT_END_OF_INPUT
        }
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read.toLong()
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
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
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            RemoteMediaDataSource(repository, item, sidecars, chunkCache)
    }
}
