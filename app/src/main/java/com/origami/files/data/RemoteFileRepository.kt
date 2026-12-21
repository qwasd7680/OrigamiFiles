package com.origami.files.data

import java.io.File

interface RemoteStream : java.io.Closeable {
    val totalLength: Long
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
}

interface RemoteFileRepository {
    /** Called only from the Media3 loader thread. */
    fun openBlockingStreamAt(connectionId: String, remotePath: String, offset: Long): RemoteStream

    /** Optional overload accepting a session-scoped chunk cache for zero-latency seek bursts. */
    fun openBlockingStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
        chunkCache: ChunkBlockCache?,
    ): RemoteStream = openBlockingStreamAt(connectionId, remotePath, offset)

    /**
     * Lightweight stream for background metadata/thumbnail probes. Implementations should keep
     * this isolated from live playback connections, prefetch windows, and executors.
     */
    fun openProbeStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
        chunkCache: ChunkBlockCache? = null,
    ): RemoteStream = openBlockingStreamAt(connectionId, remotePath, offset, chunkCache)

    suspend fun testConnection(config: SmbConnectionConfig): Result<Int>

    suspend fun listDirectory(
        config: SmbConnectionConfig,
        remotePath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean = true,
    ): Result<List<FileItem>>

    suspend fun downloadToLocal(
        config: SmbConnectionConfig,
        remotePath: String,
        destFile: File,
        onBytes: (Long) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result<File>

    suspend fun <T : Any> readImageThumbnailOrFull(
        connectionId: String,
        remotePath: String,
        version: String = "",
        maxHeaderBytes: Int = 64 * 1024,
        maxFullBytes: Int = 16 * 1024 * 1024,
        tryDecodeHeader: (ByteArray) -> T?,
        decodeFull: (ByteArray) -> T?,
    ): Result<T>

    suspend fun readFileBytesInMemory(
        connectionId: String,
        remotePath: String,
        version: String = "",
        maxBytes: Int = 64 * 1024 * 1024,
        priority: SmbReadPriority = SmbReadPriority.HIGH,
    ): Result<ByteArray>

    suspend fun readTextInMemory(
        connectionId: String,
        remotePath: String,
        maxBytes: Int = 512 * 1024,
    ): Result<TextPreview>

    suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit>

    suspend fun createFolder(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit>

    suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit>

    suspend fun rename(
        config: SmbConnectionConfig,
        relativePath: String,
        newName: String,
        isDirectory: Boolean,
    ): Result<Unit>

    suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
    ): Result<Unit>
}

class RemoteFiles(private val smb: SmbRepository, private val ftp: FtpSftpRepository) {
    val hostConfirmation get() = ftp.hostConfirmation

    operator fun get(protocol: RemoteProtocol): RemoteFileRepository = when (protocol) {
        RemoteProtocol.SMB -> smb
        RemoteProtocol.FTP, RemoteProtocol.SFTP -> ftp
    }

    fun register(configs: List<SmbConnectionConfig>) {
        smb.registerConfigs(configs.filter { it.protocol == RemoteProtocol.SMB })
        ftp.registerConfigs(configs)
    }

    fun close(id: String) {
        smb.closeConnection(id)
        ftp.closeConnection(id)
    }

    fun config(id: String): SmbConnectionConfig? = smb.getConfig(id) ?: ftp.getConfig(id)
}
