package com.origami.files.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException

/**
 * Custom Media3 DataSource that streams SMB, FTP, and SFTP video/audio directly
 * without downloading the full file first (supports random-access seeking for .mov/.mp4).
 */
@OptIn(UnstableApi::class)
class RemoteMediaDataSource(
    private val smbRepository: SmbRepository,
    private val ftpSftpRepository: FtpSftpRepository,
    private val item: FileItem,
) : BaseDataSource(/* isNetwork = */ true) {

    private var currentUri: Uri? = null
    private var opened = false
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var smbPosition: Long = 0L

    private var smbHandle: SmbRepository.SmbStreamHandle? = null
    private var streamHandle: FtpSftpRepository.RemoteInputStreamHandle? = null

    override fun open(dataSpec: DataSpec): Long {
        val connId = item.smbConnectionId ?: throw IOException("远程连接 ID 缺失")
        val relPath = item.smbRelativePath ?: throw IOException("远程文件路径缺失")
        val protocol = item.remoteProtocol ?: RemoteProtocol.SMB

        currentUri = dataSpec.uri
        transferInitializing(dataSpec)

        try {
            val totalLength: Long
            if (protocol == RemoteProtocol.SMB) {
                val handle = smbRepository.openBlockingStreamHandle(connId, relPath)
                smbHandle = handle
                smbPosition = dataSpec.position
                totalLength = handle.length
            } else {
                val handle = ftpSftpRepository.openBlockingStreamAt(connId, relPath, dataSpec.position)
                streamHandle = handle
                totalLength = handle.totalLength
            }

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
            throw IOException(t.message ?: "无法打开远程媒体流", t)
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
            val sHandle = smbHandle
            val rHandle = streamHandle
            when {
                sHandle != null -> {
                    val n = sHandle.file.read(buffer, smbPosition, offset, toRead)
                    if (n > 0) smbPosition += n
                    n
                }
                rHandle != null -> rHandle.inputStream.read(buffer, offset, toRead)
                else -> throw IOException("媒体流尚未打开")
            }
        } catch (t: Throwable) {
            throw IOException(t.message ?: "读取远程媒体流失败", t)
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
        smbHandle?.let { runCatching { it.close() } }
        smbHandle = null
        streamHandle?.let { runCatching { it.close() } }
        streamHandle = null
    }

    class Factory(
        private val smbRepository: SmbRepository,
        private val ftpSftpRepository: FtpSftpRepository,
        private val item: FileItem,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            RemoteMediaDataSource(smbRepository, ftpSftpRepository, item)
    }
}
