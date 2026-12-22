package com.origami.files.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

interface RemoteStream : java.io.Closeable {
    val totalLength: Long
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
}

/**
 * Single open random-access handle for lightweight metadata/thumbnail probing.
 * Avoids SMB2 CREATE/QUERY_INFO/CLOSE round-trips on every seek.
 */
interface RemoteRandomAccessHandle : java.io.Closeable {
    val totalLength: Long
    fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int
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

    /**
     * Opens a single persistent random-access handle for thumbnail/tag probes.
     * Passing [knownLength] > 0 avoids an extra metadata round-trip.
     */
    fun openRandomAccessProbe(
        connectionId: String,
        remotePath: String,
        knownLength: Long = -1L,
    ): RemoteRandomAccessHandle = object : RemoteRandomAccessHandle {
        private var stream: RemoteStream? = null
        private var pos: Long = 0L
        private var resolvedLength: Long = knownLength

        override val totalLength: Long
            get() {
                if (resolvedLength <= 0L) {
                    val s = openProbeStreamAt(connectionId, remotePath, 0L)
                    stream = s
                    pos = 0L
                    resolvedLength = s.totalLength
                }
                return resolvedLength
            }

        override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
            if (length <= 0) return 0
            val s = if (stream != null && pos == offset) {
                stream!!
            } else {
                stream?.let { runCatching { it.close() } }
                val opened = openProbeStreamAt(connectionId, remotePath, offset)
                if (resolvedLength <= 0L && opened.totalLength > 0L) {
                    resolvedLength = opened.totalLength
                }
                stream = opened
                pos = offset
                opened
            }
            val n = s.read(buffer, destOffset, length)
            if (n > 0) pos += n
            return n
        }

        override fun close() {
            stream?.let { runCatching { it.close() } }
            stream = null
        }
    }

    suspend fun testConnection(config: SmbConnectionConfig): Result<Int>

    /**
     * Fast kernel-bounded TCP reachability probe (<= [timeoutMs]) used before scanning or
     * resuming so offline NAS/servers fail fast without stalling on full protocol handshakes.
     */
    suspend fun isServerReachable(config: SmbConnectionConfig, timeoutMs: Int = 2_500): Boolean =
        withContext(Dispatchers.IO) {
            val host = config.host.trim()
            if (host.isEmpty() || config.port !in 1..65535) return@withContext false
            runCatching {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(host, config.port), timeoutMs)
                }
                true
            }.getOrDefault(false)
        }

    fun isRecentlyUnreachable(connectionId: String): Boolean = false
    fun clearUnreachable(connectionId: String) {}
    fun markUnreachable(connectionId: String) {}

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

class RemoteFiles(
    private val smb: SmbRepository,
    private val ftp: FtpSftpRepository,
    private val webdav: WebDavRepository,
) {
    val hostConfirmation get() = ftp.hostConfirmation

    operator fun get(protocol: RemoteProtocol): RemoteFileRepository = when (protocol) {
        RemoteProtocol.SMB -> smb
        RemoteProtocol.FTP, RemoteProtocol.SFTP -> ftp
        RemoteProtocol.WEBDAV -> webdav
    }

    fun register(configs: List<SmbConnectionConfig>) {
        smb.registerConfigs(configs.filter { it.protocol == RemoteProtocol.SMB })
        ftp.registerConfigs(configs.filter { it.protocol == RemoteProtocol.FTP || it.protocol == RemoteProtocol.SFTP })
        webdav.registerConfigs(configs.filter { it.protocol == RemoteProtocol.WEBDAV })
    }

    fun close(id: String) {
        smb.closeConnection(id)
        ftp.closeConnection(id)
        webdav.closeConnection(id)
    }

    fun resetAllForNetworkChange() {
        smb.resetAllSessionsForNetworkChange()
    }

    fun config(id: String): SmbConnectionConfig? = smb.getConfig(id) ?: ftp.getConfig(id) ?: webdav.getConfig(id)
}
