package com.origami.files.data

import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

internal inline fun <T> catchingUnlessCancelled(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** A single atomic state both counts foreground readers and wakes background waiters. */
internal class RemoteReadGate {
    private val foreground = MutableStateFlow(0)
    private val thumbnails = Semaphore(3)
    private val prefetch = Semaphore(2)

    suspend fun awaitIdle() {
        foreground.first { it == 0 }
    }

    suspend fun <T> read(priority: SmbReadPriority, block: suspend () -> T): T {
        if (priority == SmbReadPriority.HIGH) {
            foreground.update { it + 1 }
            try {
                return block()
            } finally {
                foreground.update { it - 1 }
            }
        }
        awaitIdle()
        val permits = if (priority == SmbReadPriority.THUMBNAIL) thumbnails else prefetch
        return permits.withPermit {
            awaitIdle()
            block()
        }
    }
}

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
                if (resolvedLength <= 0L && stream == null) {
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
                stream = null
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

    /** Opens a separate reader bound to the selected endpoint, even if settings change mid-copy. */
    fun openTransferStream(config: SmbConnectionConfig, remotePath: String): RemoteStream

    /** Write a new file. Authentication retries may invoke the writer again from byte zero. */
    suspend fun upload(
        config: SmbConnectionConfig,
        remotePath: String,
        size: Long,
        write: (java.io.OutputStream) -> Unit,
    ): Result<Unit>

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
    ): Result<TextPreview> = withContext(Dispatchers.IO) {
        runCatching {
            openProbeStreamAt(connectionId, remotePath, 0L).use { stream ->
                val bytes = ByteArray(maxBytes + 1)
                var count = 0
                while (count < bytes.size) {
                    currentCoroutineContext().ensureActive()
                    val n = stream.read(bytes, count, bytes.size - count)
                    if (n <= 0) break
                    count += n
                }
                bytes.inputStream(0, count).use { it.readTextPreview(maxBytes) }
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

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
    ): Result<Unit> {
        if (!validLeaf(newName.trim())) return Result.failure(IllegalArgumentException(AppStrings.get(R.string.err_invalid_filename)))
        val parent = SmbPathUtils.parentPath(relativePath)
        return move(config, relativePath, SmbPathUtils.childPath(parent, newName.trim()), isDirectory)
    }

    suspend fun move(
        config: SmbConnectionConfig,
        relativePath: String,
        destinationPath: String,
        isDirectory: Boolean,
    ): Result<Unit>

    suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
        recursive: Boolean = true,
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

    @Synchronized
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
        ftp.resetSessions()
        webdav.resetSessions()
    }

    internal fun endpoint(config: SmbConnectionConfig) = RemoteEndpoint(config, get(config.protocol))

    fun configFor(item: FileItem, active: SmbConnectionConfig?): SmbConnectionConfig? {
        val id = item.smbConnectionId ?: return active
        return config(id) ?: active?.takeIf { it.id == id }
    }

    fun config(id: String): SmbConnectionConfig? = smb.getConfig(id) ?: ftp.getConfig(id) ?: webdav.getConfig(id)
}
