package com.origami.files.data

import android.util.LruCache
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

enum class SmbReadPriority {
    HIGH,
    PREFETCH,
    THUMBNAIL,
}

class SmbRepository : RemoteFileRepository {
    companion object {
        fun friendlySmbError(t: Throwable): String {
            val msg = t.message.orEmpty()
            return when {
                t is UnknownHostException || t.cause is UnknownHostException ->
                    AppStrings.get(R.string.err_host_not_found)
                t is ConnectException || t.cause is ConnectException ||
                    t is NoRouteToHostException || t.cause is NoRouteToHostException ->
                    AppStrings.get(R.string.err_conn_refused_smb)
                t is SocketTimeoutException || t.cause is SocketTimeoutException ||
                    t is TimeoutException || t.cause is TimeoutException ||
                    t is TimeoutCancellationException ->
                    AppStrings.get(R.string.err_conn_timeout_nas)
                msg.contains("STATUS_LOGON_FAILURE", ignoreCase = true) ->
                    AppStrings.get(R.string.err_auth_failed)
                msg.contains("STATUS_BAD_NETWORK_NAME", ignoreCase = true) ->
                    AppStrings.get(R.string.err_share_missing)
                msg.contains("STATUS_ACCESS_DENIED", ignoreCase = true) ->
                    AppStrings.get(R.string.err_no_permission_account)
                msg.contains("STATUS_OBJECT_NAME_NOT_FOUND", ignoreCase = true) ->
                    AppStrings.get(R.string.err_target_missing)
                msg.contains("Broken pipe", ignoreCase = true) ||
                    msg.contains("Connection reset", ignoreCase = true) ||
                    msg.contains("TransportException", ignoreCase = true) ->
                    AppStrings.get(R.string.err_smb_disconnected)
                msg.isNotBlank() -> msg
                else -> AppStrings.get(R.string.err_smb_failed)
            }
        }

        internal fun isFileLevelSmbError(t: Throwable): Boolean {
            val msg = t.message.orEmpty()
            return msg.contains("STATUS_OBJECT_NAME_NOT_FOUND", ignoreCase = true) ||
                msg.contains("STATUS_OBJECT_PATH_NOT_FOUND", ignoreCase = true) ||
                msg.contains("STATUS_ACCESS_DENIED", ignoreCase = true) ||
                msg.contains("STATUS_SHARING_VIOLATION", ignoreCase = true) ||
                msg.contains("STATUS_FILE_IS_A_DIRECTORY", ignoreCase = true) ||
                msg.contains("STATUS_OBJECT_NAME_COLLISION", ignoreCase = true)
        }

        internal fun isConnectOrUnreachableError(t: Throwable): Boolean {
            if (isFileLevelSmbError(t)) return false
            val chain = generateSequence(t) { it.cause }.toList()
            if (chain.any { it is kotlinx.coroutines.CancellationException && it !is TimeoutCancellationException }) {
                return false
            }
            return chain.any { e ->
                val msg = e.message.orEmpty()
                e is UnknownHostException ||
                    e is ConnectException ||
                    e is NoRouteToHostException ||
                    e is SocketTimeoutException ||
                    e is TimeoutException ||
                    e is TimeoutCancellationException ||
                    (e is SocketException && (
                        msg.contains("unreachable", ignoreCase = true) ||
                            msg.contains("EHOSTUNREACH", ignoreCase = true) ||
                            msg.contains("ENETUNREACH", ignoreCase = true) ||
                            msg.contains("ECONNREFUSED", ignoreCase = true)
                        )) ||
                    msg.contains("STATUS_LOGON_FAILURE", ignoreCase = true) ||
                    msg.contains("STATUS_BAD_NETWORK_NAME", ignoreCase = true)
            }
        }

        internal fun isStaleTransportError(t: Throwable): Boolean {
            if (isFileLevelSmbError(t)) return false
            val chain = generateSequence(t) { it.cause }.toList()
            if (chain.any { it is TimeoutCancellationException }) return true
            if (chain.any { it is kotlinx.coroutines.CancellationException }) return false
            return chain.any { e ->
                val name = e.javaClass.name
                val msg = e.message.orEmpty()
                e is IOException ||
                    e is TimeoutException ||
                    name.contains("TransportException", ignoreCase = true) ||
                    name.contains("SMBRuntimeException", ignoreCase = true) ||
                    msg.contains("Broken pipe", ignoreCase = true) ||
                    msg.contains("Connection reset", ignoreCase = true) ||
                    msg.contains("Socket closed", ignoreCase = true) ||
                    msg.contains("not connected", ignoreCase = true) ||
                    msg.contains("Timed out", ignoreCase = true) ||
                    msg.contains("Timeout", ignoreCase = true) ||
                    msg.contains("STATUS_USER_SESSION_DELETED", ignoreCase = true) ||
                    msg.contains("STATUS_NETWORK_NAME_DELETED", ignoreCase = true) ||
                    msg.contains("STATUS_INVALID_HANDLE", ignoreCase = true) ||
                    msg.contains("STATUS_CONNECTION_DISCONNECTED", ignoreCase = true)
            }
        }
    }

    /**
     * Kernel-bounded connect timeout [SocketFactory] so SMBJ never stalls for 60-120s OS TCP
     * SYN retries when a LAN NAS goes offline or the phone leaves Wi-Fi.
     */
    private class BoundedTimeoutSocketFactory(
        private val connectTimeoutMs: Int = 3_500,
        private val readTimeoutMs: Int = 6_000,
    ) : SocketFactory() {
        private fun configure(sock: Socket): Socket = sock.apply {
            soTimeout = readTimeoutMs
            tcpNoDelay = true
        }

        override fun createSocket(): Socket = configure(Socket())

        override fun createSocket(host: String, port: Int): Socket = configure(Socket()).apply {
            connect(InetSocketAddress(host, port), connectTimeoutMs)
        }

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            configure(Socket()).apply {
                bind(InetSocketAddress(localHost, localPort))
                connect(InetSocketAddress(host, port), connectTimeoutMs)
            }

        override fun createSocket(host: InetAddress, port: Int): Socket = configure(Socket()).apply {
            connect(InetSocketAddress(host, port), connectTimeoutMs)
        }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            configure(Socket()).apply {
                bind(InetSocketAddress(localAddress, localPort))
                connect(InetSocketAddress(address, port), connectTimeoutMs)
            }
    }

    private val closeExecutor = Executors.newCachedThreadPool { r ->
        Thread(r, "smb-force-close").apply { isDaemon = true }
    }

    private val client: SMBClient by lazy {
        val config = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withSocketFactory(BoundedTimeoutSocketFactory())
            .withMultiProtocolNegotiate(true)
            .withReadBufferSize(1024 * 1024)
            .withWriteBufferSize(1024 * 1024)
            .withDfsEnabled(false)
            .withTimeout(6, TimeUnit.SECONDS)
            .withSoTimeout(6, TimeUnit.SECONDS)
            .build()
        SMBClient(config)
    }

    // Short-lived fail-fast cooldown for unreachable servers so background thumbnails & tag probes
    // don't pile up on a dead LAN IP; explicit user actions & network changes clear it immediately.
    private val unreachableUntilMs = ConcurrentHashMap<String, Long>()
    private val UNREACHABLE_COOLDOWN_MS = 15_000L

    override fun isRecentlyUnreachable(connectionId: String): Boolean {
        val until = unreachableUntilMs[connectionId] ?: return false
        if (System.currentTimeMillis() < until) return true
        unreachableUntilMs.remove(connectionId, until)
        return false
    }

    override fun markUnreachable(connectionId: String) {
        unreachableUntilMs[connectionId] = System.currentTimeMillis() + UNREACHABLE_COOLDOWN_MS
        closeConnection(connectionId)
    }

    override fun clearUnreachable(connectionId: String) {
        unreachableUntilMs.remove(connectionId)
    }

    fun resetAllSessionsForNetworkChange() {
        unreachableUntilMs.clear()
        sessions.values.forEach { it.closeQuietly() }
        sessions.clear()
        previewSessions.values.forEach { it.closeQuietly() }
        previewSessions.clear()
        streamSessions.values.forEach { it.closeQuietly() }
        streamSessions.clear()
    }

    private inline fun <R> useRemoteFile(
        file: com.hierynomus.smbj.share.File,
        block: (com.hierynomus.smbj.share.File) -> R,
    ): R {
        var failed = false
        return try {
            block(file)
        } catch (t: Throwable) {
            failed = true
            throw t
        } finally {
            if (failed) {
                closeExecutor.execute { runCatching { file.close() } }
            } else {
                runCatching { file.close() }
            }
        }
    }

    private val highPriorityActive = AtomicInteger(0)
    private val highPriorityState = MutableStateFlow(0)
    private val thumbnailSemaphore = Semaphore(3)
    private val prefetchSemaphore = Semaphore(2)

    private suspend fun awaitNoHighPriority() {
        if (highPriorityActive.get() > 0) {
            highPriorityState.first { it == 0 }
        }
    }

    private suspend fun <T> withReadPriority(
        priority: SmbReadPriority,
        block: suspend () -> T,
    ): T = when (priority) {
        SmbReadPriority.HIGH -> {
            highPriorityState.value = highPriorityActive.incrementAndGet()
            try {
                block()
            } finally {
                highPriorityState.value = highPriorityActive.decrementAndGet().coerceAtLeast(0)
            }
        }
        SmbReadPriority.PREFETCH -> {
            awaitNoHighPriority()
            prefetchSemaphore.withPermit {
                awaitNoHighPriority()
                block()
            }
        }
        SmbReadPriority.THUMBNAIL -> {
            awaitNoHighPriority()
            thumbnailSemaphore.withPermit {
                awaitNoHighPriority()
                block()
            }
        }
    }

    private inner class ActiveSession(
        val config: SmbConnectionConfig,
        val connection: Connection,
        val session: Session,
        val share: DiskShare,
    ) {
        val isAlive: Boolean
            get() = connection.isConnected && share.isConnected

        /**
         * Tears down the underlying TCP socket immediately on a background thread without waiting
         * for SMB2 TREE_DISCONNECT / LOGOFF replies (which otherwise stall 30s+ on half-open sockets).
         */
        fun closeQuietly() {
            val conn = connection
            closeExecutor.execute {
                runCatching { conn.close(true) }
            }
        }
    }

    private val configRegistry = ConcurrentHashMap<String, SmbConnectionConfig>()
    private val sessions = ConcurrentHashMap<String, ActiveSession>()
    private val mutexes = ConcurrentHashMap<String, Mutex>()
    // Dedicated 2nd SMB connection for HIGH priority previews so thumbnails never head-of-line block
    private val previewSessions = ConcurrentHashMap<String, ActiveSession>()
    private val previewMutexes = ConcurrentHashMap<String, Mutex>()
    // Dedicated 3rd SMB connection for large video/audio media streaming so playback never stalls
    private val streamSessions = ConcurrentHashMap<String, ActiveSession>()
    private val streamMutexes = ConcurrentHashMap<String, Mutex>()

    // Bounded 24 MB in-memory raw-byte LRU cache for fallback full downloads (files <= 8 MB)
    private val rawBytesCache = object : LruCache<String, ByteArray>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    private fun rawCacheKey(connectionId: String, remotePath: String, version: String): String =
        "$connectionId:${SmbPathUtils.normalize(remotePath)}\u0000$version"

    private fun evictRawCache(connectionId: String, remotePath: String? = null) {
        val prefix = if (remotePath == null) "$connectionId:" else rawCacheKey(connectionId, remotePath, "")
        val snap = runCatching { rawBytesCache.snapshot() }.getOrNull() ?: return
        snap.keys.filter { it.startsWith(prefix) }.forEach { rawBytesCache.remove(it) }
    }

    private fun mutexFor(id: String): Mutex = mutexes.computeIfAbsent(id) { Mutex() }
    private fun previewMutexFor(id: String): Mutex = previewMutexes.computeIfAbsent(id) { Mutex() }
    private fun streamMutexFor(id: String): Mutex = streamMutexes.computeIfAbsent(id) { Mutex() }

    fun registerConfigs(configs: List<SmbConnectionConfig>) {
        val validIds = configs.mapTo(mutableSetOf()) { it.id }
        configRegistry.keys.filterNot { it in validIds }.forEach(::closeConnection)
        configRegistry.keys.retainAll(validIds)
        configs.forEach { cfg ->
            val prev = configRegistry.put(cfg.id, cfg)
            if (prev != null && prev != cfg) {
                closeConnection(cfg.id)
            }
        }
    }

    fun getConfig(connectionId: String): SmbConnectionConfig? = configRegistry[connectionId]

    private fun authContextFor(config: SmbConnectionConfig): AuthenticationContext = when {
        config.anonymous -> AuthenticationContext.anonymous()
        config.username.isBlank() -> AuthenticationContext.guest()
        else -> AuthenticationContext(
            config.username,
            config.password.toCharArray(),
            config.domain.ifBlank { null },
        )
    }

    /**
     * Returns `(share, wasReused)` so callers never retry a brand-new connection that already
     * failed to reach the server, while still retrying transparently once if an older cached
     * session died silently while idle/backgrounded.
     */
    private suspend fun getOrOpenShareFromPool(
        config: SmbConnectionConfig,
        pool: ConcurrentHashMap<String, ActiveSession>,
        mutex: Mutex,
    ): Pair<DiskShare, Boolean> {
        val existing = pool[config.id]
        if (existing != null && existing.isAlive && existing.config == config) {
            return existing.share to true
        }
        return mutex.withLock {
            val recheck = pool[config.id]
            if (recheck != null && recheck.isAlive && recheck.config == config) {
                return@withLock recheck.share to true
            }
            recheck?.closeQuietly()
            pool.remove(config.id)

            var pendingConn: Connection? = null
            val cancelHook = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) {
                    pendingConn?.let { c -> closeExecutor.execute { runCatching { c.close(true) } } }
                }
            }
            val (connection, session, share) = try {
                withTimeout(8_000L) {
                    val conn = client.connect(config.host.trim(), config.port)
                    pendingConn = conn
                    val sess = try {
                        conn.authenticate(authContextFor(config))
                    } catch (e: Throwable) {
                        closeExecutor.execute { runCatching { conn.close(true) } }
                        throw e
                    }
                    val cleanShare = config.shareName.trim('/', '\\')
                    val ds = try {
                        sess.connectShare(cleanShare) as? DiskShare
                            ?: error(AppStrings.get(R.string.err_smb_not_disk_share))
                    } catch (e: Throwable) {
                        closeExecutor.execute { runCatching { conn.close(true) } }
                        throw e
                    }
                    Triple(conn, sess, ds)
                }
            } catch (t: Throwable) {
                pendingConn?.let { c -> closeExecutor.execute { runCatching { c.close(true) } } }
                if (isConnectOrUnreachableError(t) || isStaleTransportError(t)) {
                    markUnreachable(config.id)
                }
                throw t
            } finally {
                cancelHook.dispose()
            }
            val active = ActiveSession(config, connection, session, share)
            pool[config.id] = active
            clearUnreachable(config.id)
            share to false
        }
    }

    private suspend fun getOrOpenShare(config: SmbConnectionConfig): DiskShare =
        getOrOpenShareFromPool(config, sessions, mutexFor(config.id)).first

    private suspend fun getOrOpenPreviewShare(config: SmbConnectionConfig): DiskShare =
        getOrOpenShareFromPool(config, previewSessions, previewMutexFor(config.id)).first

    private suspend fun getOrOpenStreamShare(config: SmbConnectionConfig): DiskShare =
        getOrOpenShareFromPool(config, streamSessions, streamMutexFor(config.id)).first

    private fun evictIfMatch(
        configId: String,
        pool: ConcurrentHashMap<String, ActiveSession>,
        captured: ActiveSession?,
    ) {
        if (captured != null) {
            if (pool.remove(configId, captured)) {
                captured.closeQuietly()
            }
        } else {
            pool.remove(configId)?.closeQuietly()
        }
    }

    /**
     * Runs an SMB operation against a cached session pool; if a *reused* cached session silently
     * dropped its TCP socket while idle/backgrounded, evicts the stale session, reconnects once,
     * and retries transparently. Never double-retries a brand-new connection or unreachable host.
     */
    private suspend fun <T> withFreshShareRetry(
        config: SmbConnectionConfig,
        pool: ConcurrentHashMap<String, ActiveSession> = sessions,
        mutex: Mutex = mutexFor(config.id),
        canRetry: () -> Boolean = { true },
        block: suspend (DiskShare) -> T,
    ): T {
        val (firstShare, wasReused) = getOrOpenShareFromPool(config, pool, mutex)
        val captured = pool[config.id]
        val cancelHook = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null && captured != null) {
                evictIfMatch(config.id, pool, captured)
            }
        }
        return try {
            val res = block(firstShare)
            clearUnreachable(config.id)
            res
        } catch (t: Throwable) {
            if (!isStaleTransportError(t)) throw t
            evictIfMatch(config.id, pool, captured)
            if (!wasReused || isConnectOrUnreachableError(t) || !canRetry()) {
                markUnreachable(config.id)
                throw t
            }
            val (retryShare, _) = getOrOpenShareFromPool(config, pool, mutex)
            val retryCaptured = pool[config.id]
            try {
                val res = block(retryShare)
                clearUnreachable(config.id)
                res
            } catch (retryErr: Throwable) {
                if (isStaleTransportError(retryErr) || isConnectOrUnreachableError(retryErr)) {
                    evictIfMatch(config.id, pool, retryCaptured)
                    markUnreachable(config.id)
                }
                throw retryErr
            }
        } finally {
            cancelHook.dispose()
        }
    }

    override suspend fun testConnection(config: SmbConnectionConfig): Result<Int> = withContext(Dispatchers.IO) {
        clearUnreachable(config.id)
        runCatching {
            withTimeout(10_000L) {
                val connection = client.connect(config.host.trim(), config.port)
                try {
                    connection.authenticate(authContextFor(config)).use { session ->
                        val cleanShare = config.shareName.trim('/', '\\')
                        val share = session.connectShare(cleanShare) as? DiskShare
                            ?: error(AppStrings.get(R.string.err_smb_not_disk_share))
                        share.use { ds ->
                            ds.list("").count { it.fileName != "." && it.fileName != ".." }
                        }
                    }
                } finally {
                    closeExecutor.execute { runCatching { connection.close(true) } }
                }
            }
        }.onSuccess {
            clearUnreachable(config.id)
        }.recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
    }

    override suspend fun listDirectory(
        config: SmbConnectionConfig,
        remotePath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        clearUnreachable(config.id)
        runCatching {
            val normalized = SmbPathUtils.normalize(remotePath)
            val smbDir = SmbPathUtils.toSmbPath(normalized)
            // Use the dedicated preview fast-lane pool so interactive directory browsing & folder
            // picking never contend with background thumbnail or tag probes, and bound wait time
            // so half-open sockets trigger an immediate force-close + clean reconnect.
            val rawList = withFreshShareRetry(
                config = config,
                pool = previewSessions,
                mutex = previewMutexFor(config.id),
            ) { share ->
                withTimeout(8_000L) {
                    share.list(smbDir)
                }
            }
            val items = rawList
                .filter { info ->
                    val name = info.fileName
                    name != "." && name != ".." && (showHidden || !name.startsWith("."))
                }
                .map { info ->
                    val name = info.fileName
                    val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                    val relPath = SmbPathUtils.childPath(normalized, name)
                    FileItem(
                        path = SmbPathUtils.displayUri(config.id, relPath),
                        name = name,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else info.endOfFile.coerceAtLeast(0L),
                        lastModifiedMs = info.lastWriteTime.toEpochMillis().coerceAtLeast(0L),
                        category = FileCategory.fromFileName(name, isDir),
                        isRemoteSmb = true,
                        remoteProtocol = RemoteProtocol.SMB,
                        remoteSource = config.cacheSource,
                        smbConnectionId = config.id,
                        smbRelativePath = relPath,
                    )
                }
            FileSorter.sort(items, sortField, sortAscending, smartNumericSort).items
        }.recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
    }

    override suspend fun downloadToLocal(
        config: SmbConnectionConfig,
        remotePath: String,
        destFile: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val smbPath = SmbPathUtils.toSmbPath(remotePath)
            destFile.parentFile?.mkdirs()
            var emitted = 0L
            withFreshShareRetry(config, canRetry = { emitted == 0L && !isCancelled() }) { share ->
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                ).use { remoteFile ->
                    remoteFile.inputStream.use { input ->
                        BufferedOutputStream(FileOutputStream(destFile)).use { output ->
                            val buf = ByteArray(256 * 1024)
                            while (!isCancelled()) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                emitted += read.toLong()
                                onBytes(read.toLong())
                            }
                        }
                    }
                }
            }
            destFile
        }.recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
    }

    /**
     * Reads at most [maxHeaderBytes] first to attempt instant embedded EXIF thumbnail decoding
     * before falling back to reading the remainder of the file on the same open handle.
     */
    override suspend fun <T : Any> readImageThumbnailOrFull(
        connectionId: String,
        remotePath: String,
        version: String,
        maxHeaderBytes: Int,
        maxFullBytes: Int,
        tryDecodeHeader: (ByteArray) -> T?,
        decodeFull: (ByteArray) -> T?,
    ): Result<T> = withContext(Dispatchers.IO) {
        if (isRecentlyUnreachable(connectionId)) {
            return@withContext Result.failure(IOException(AppStrings.get(R.string.err_smb_disconnected)))
        }
        withReadPriority(SmbReadPriority.THUMBNAIL) {
            runCatching {
                if (isRecentlyUnreachable(connectionId)) {
                    throw IOException(AppStrings.get(R.string.err_smb_disconnected))
                }
                val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
                val smbPath = SmbPathUtils.toSmbPath(remotePath)
                withFreshShareRetry(config) { share ->
                useRemoteFile(
                    share.openFile(
                        smbPath,
                        EnumSet.of(AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    ),
                ) { remoteFile ->
                    remoteFile.inputStream.use { input ->
                        // 1. Fast path: read only header (<= 64 KB) for embedded EXIF thumbnail
                        val headerOut = ByteArrayOutputStream(maxHeaderBytes)
                        val headerChunk = ByteArray(16 * 1024)
                        while (headerOut.size() < maxHeaderBytes) {
                            currentCoroutineContext().ensureActive()
                            val toRead = minOf(headerChunk.size, maxHeaderBytes - headerOut.size())
                            val read = input.read(headerChunk, 0, toRead)
                            if (read <= 0) break
                            headerOut.write(headerChunk, 0, read)
                        }
                        val headerBytes = headerOut.toByteArray()
                        currentCoroutineContext().ensureActive()
                        val headerThumb = tryDecodeHeader(headerBytes)
                        if (headerThumb != null) {
                            return@withFreshShareRetry headerThumb
                        }

                        // 2. Fallback: stream the rest of the file from the same open handle
                        val expectedSize = runCatching {
                            remoteFile.fileInformation.standardInformation.endOfFile
                        }.getOrDefault(0L)
                        if (expectedSize > maxFullBytes) {
                            error(AppStrings.get(R.string.err_thumb_source_too_large, expectedSize / (1024 * 1024)))
                        }
                        val initialCap = if (expectedSize > 0L) {
                            expectedSize.coerceAtMost(maxFullBytes.toLong()).toInt()
                        } else {
                            maxOf(headerBytes.size, 256 * 1024)
                        }
                        val out = ByteArrayOutputStream(initialCap)
                        out.write(headerBytes)
                        val buf = ByteArray(256 * 1024)
                        var total = headerBytes.size
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            awaitNoHighPriority()
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > maxFullBytes) error(AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024)))
                            out.write(buf, 0, read)
                        }
                        currentCoroutineContext().ensureActive()
                        val fullBytes = out.toByteArray()
                        if (fullBytes.size <= 8 * 1024 * 1024) {
                            rawBytesCache.put(rawCacheKey(connectionId, remotePath, version), fullBytes)
                        }
                        decodeFull(fullBytes) ?: error(AppStrings.get(R.string.err_thumb_decode))
                    }
                }
                }
            }
        }
    }

    /**
     * Reads a remote SMB file directly into RAM (zero local disk download).
     * Uses a dedicated preview SMB connection for HIGH priority, checks the in-memory raw LRU cache,
     * and performs 4-way parallel offset-slice reads into a single ByteArray for files >= 1 MB.
     */
    override suspend fun readFileBytesInMemory(
        connectionId: String,
        remotePath: String,
        version: String,
        maxBytes: Int,
        priority: SmbReadPriority,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val cacheKey = rawCacheKey(connectionId, remotePath, version)
        rawBytesCache.get(cacheKey)?.let { cached ->
            if (cached.size <= maxBytes) {
                return@withContext Result.success(cached)
            }
        }
        if (priority != SmbReadPriority.HIGH && isRecentlyUnreachable(connectionId)) {
            return@withContext Result.failure(IOException(AppStrings.get(R.string.err_smb_disconnected)))
        }
        withReadPriority(priority) {
            runCatching {
                rawBytesCache.get(cacheKey)?.let { cached ->
                    if (cached.size <= maxBytes) return@runCatching cached
                }
                if (priority != SmbReadPriority.HIGH && isRecentlyUnreachable(connectionId)) {
                    throw IOException(AppStrings.get(R.string.err_smb_disconnected))
                }
                val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
                val pool = if (priority == SmbReadPriority.HIGH) previewSessions else sessions
                val mutex = if (priority == SmbReadPriority.HIGH) previewMutexFor(config.id) else mutexFor(config.id)
                val smbPath = SmbPathUtils.toSmbPath(remotePath)
                withFreshShareRetry(config, pool, mutex) { share ->
                useRemoteFile(
                    share.openFile(
                        smbPath,
                        EnumSet.of(AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    ),
                ) { remoteFile ->
                    val fileLength = runCatching { remoteFile.length }.getOrDefault(0L)
                    if (fileLength > maxBytes) {
                        error(AppStrings.get(R.string.err_preview_mem_limit, "${maxBytes / (1024 * 1024)} MB"))
                    }

                    val data: ByteArray = if (fileLength in (1024L * 1024L)..maxBytes.toLong()) {
                        // 4-way parallel SMB2 offset-slice read into single exact-size ByteArray
                        val totalLen = fileLength.toInt()
                        val result = ByteArray(totalLen)
                        val sliceSize = 512 * 1024
                        val nextOffset = AtomicInteger(0)
                        val workers = minOf(4, (totalLen + sliceSize - 1) / sliceSize)
                        coroutineScope {
                            (0 until workers).map {
                                async(Dispatchers.IO) {
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        if (priority != SmbReadPriority.HIGH) {
                                            awaitNoHighPriority()
                                        }
                                        val start = nextOffset.getAndAdd(sliceSize)
                                        if (start >= totalLen) break
                                        val end = minOf(start + sliceSize, totalLen)
                                        var pos = start
                                        while (pos < end) {
                                            currentCoroutineContext().ensureActive()
                                            val read = remoteFile.read(result, pos.toLong(), pos, end - pos)
                                            if (read <= 0) break
                                            pos += read
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                        result
                    } else {
                        val initialCap = if (fileLength > 0L) fileLength.toInt() else 256 * 1024
                        remoteFile.inputStream.use { input ->
                            val out = ByteArrayOutputStream(initialCap)
                            val buf = ByteArray(256 * 1024)
                            var total = 0
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                if (priority != SmbReadPriority.HIGH) {
                                    awaitNoHighPriority()
                                }
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > maxBytes) error(AppStrings.get(R.string.err_preview_mem_limit, "${maxBytes / (1024 * 1024)} MB"))
                                out.write(buf, 0, read)
                            }
                            out.toByteArray()
                        }
                    }

                    if (data.size <= 8 * 1024 * 1024) {
                        rawBytesCache.put(cacheKey, data)
                    }
                    data
                }
                }
            }
        }
    }

    class SmbStreamHandle(
        val file: com.hierynomus.smbj.share.File,
        override val totalLength: Long,
        private var position: Long,
    ) : RemoteStream {
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = file.read(buffer, position, offset, length)
            if (count > 0) position += count
            return count
        }

        override fun close() {
            val f = file
            Executors.newSingleThreadExecutor { r -> Thread(r, "smb-stream-close").apply { isDaemon = true } }
                .let { exec ->
                    exec.execute {
                        try {
                            runCatching { f.close() }
                        } finally {
                            exec.shutdown()
                        }
                    }
                }
        }
    }

    private fun openPipelinedStream(
        connectionId: String,
        remotePath: String,
        offset: Long,
        chunkCache: ChunkBlockCache?,
        pool: ConcurrentHashMap<String, ActiveSession>,
        mutex: Mutex,
        chunkSize: Int,
        prefetchChunks: Int,
        executor: java.util.concurrent.ExecutorService,
        failFastIfUnreachable: Boolean = false,
    ): RemoteStream {
        if (failFastIfUnreachable && isRecentlyUnreachable(connectionId)) {
            throw IOException(AppStrings.get(R.string.err_smb_disconnected))
        }
        val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
        val smbPath = SmbPathUtils.toSmbPath(remotePath)
        val baseKey = "$connectionId:${SmbPathUtils.normalize(remotePath)}"

        fun openHandle(): Pair<com.hierynomus.smbj.share.File, Boolean> {
            val (share, wasReused) = runBlocking { getOrOpenShareFromPool(config, pool, mutex) }
            return share.openFile(
                smbPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ) to wasReused
        }

        fun openHandleWithRetry(): com.hierynomus.smbj.share.File {
            val hadCachedBefore = pool[config.id]?.isAlive == true
            return try {
                openHandle().first
            } catch (t: Throwable) {
                if (isFileLevelSmbError(t)) throw t
                val current = pool[config.id]
                if (current != null && (!current.isAlive || pool.remove(config.id, current))) {
                    pool.remove(config.id, current)
                    current.closeQuietly()
                }
                if (!hadCachedBefore || isConnectOrUnreachableError(t)) {
                    markUnreachable(config.id)
                    throw t
                }
                try {
                    openHandle().first
                } catch (retryErr: Throwable) {
                    if (isStaleTransportError(retryErr) || isConnectOrUnreachableError(retryErr)) {
                        markUnreachable(config.id)
                    }
                    throw retryErr
                }
            }
        }

        // Fast zero-RTT path: if this seek lands inside a chunk already cached in RAM, defer opening
        // a new SMB2 file handle until an actual cache miss occurs (instant lyric/scrub seeks!).
        val cachedLen = chunkCache?.getLength(baseKey)
        val initialChunkIndex = (offset.coerceAtLeast(0L)) / chunkSize.toLong()
        val hasWarmHit = cachedLen != null && chunkCache.get("$baseKey:$cachedLen", initialChunkIndex) != null

        val handleLock = Any()
        var streamClosed = false
        var lazyRemoteFile: com.hierynomus.smbj.share.File? = if (hasWarmHit) null else openHandleWithRetry()
        val length = if (cachedLen != null) {
            cachedLen
        } else {
            runCatching { lazyRemoteFile?.length ?: -1L }.getOrDefault(-1L).also { len ->
                if (len > 0L) chunkCache?.putLength(baseKey, len)
            }
        }
        val cacheKey = "$baseKey:$length"

        fun ensureRemoteFile(): com.hierynomus.smbj.share.File {
            synchronized(handleLock) {
                if (streamClosed) throw IOException(AppStrings.get(R.string.err_remote_stream_closed))
                lazyRemoteFile?.let { return it }
            }
            val opened = openHandleWithRetry()
            synchronized(handleLock) {
                if (streamClosed) {
                    closeExecutor.execute { runCatching { opened.close() } }
                    throw IOException(AppStrings.get(R.string.err_remote_stream_closed))
                }
                lazyRemoteFile?.let { existing ->
                    closeExecutor.execute { runCatching { opened.close() } }
                    return existing
                }
                lazyRemoteFile = opened
                return opened
            }
        }

        return PipelinedChunkStream(
            totalLength = length,
            initialPosition = offset,
            cacheKey = cacheKey,
            chunkCache = chunkCache,
            chunkSize = chunkSize,
            prefetchChunks = prefetchChunks,
            executor = executor,
            readAt = { fileOffset, dest, destOffset, readLen ->
                try {
                    val count = ensureRemoteFile().read(dest, fileOffset, destOffset, readLen)
                    if (count < 0) 0 else count
                } catch (t: Throwable) {
                    val msg = t.message.orEmpty()
                    if (msg.contains("STATUS_END_OF_FILE", ignoreCase = true)) {
                        0
                    } else {
                        if (isStaleTransportError(t) || isConnectOrUnreachableError(t)) {
                            markUnreachable(config.id)
                        }
                        throw t
                    }
                }
            },
            onClose = {
                val f = synchronized(handleLock) {
                    streamClosed = true
                    lazyRemoteFile.also { lazyRemoteFile = null }
                }
                if (f != null) {
                    closeExecutor.execute { runCatching { f.close() } }
                }
            },
        )
    }

    /**
     * Opens a high-throughput pipelined random-access stream for Media3 DataSource
     * (called on ExoPlayer loader thread). Uses a dedicated SMB stream connection,
     * reconnects once if a stale share fails, and prefetches 1 MB chunks in parallel.
     */
    override fun openBlockingStreamAt(connectionId: String, remotePath: String, offset: Long): RemoteStream =
        openBlockingStreamAt(connectionId, remotePath, offset, chunkCache = null)

    override fun openBlockingStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
        chunkCache: ChunkBlockCache?,
    ): RemoteStream = openPipelinedStream(
        connectionId = connectionId,
        remotePath = remotePath,
        offset = offset,
        chunkCache = chunkCache,
        pool = streamSessions,
        mutex = streamMutexFor(connectionId),
        chunkSize = PipelinedChunkStream.DEFAULT_CHUNK_SIZE,
        prefetchChunks = PipelinedChunkStream.DEFAULT_PREFETCH_CHUNKS,
        executor = PipelinedChunkStream.sharedExecutor,
    )

    /**
     * Lightweight isolated stream for thumbnail/metadata probes: uses the general browsing pool,
     * smaller 256 KB chunks, minimal read-ahead, and a low-priority executor so it never contends
     * with or resets active video/audio playback connections.
     */
    override fun openProbeStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
        chunkCache: ChunkBlockCache?,
    ): RemoteStream = openPipelinedStream(
        connectionId = connectionId,
        remotePath = remotePath,
        offset = offset,
        chunkCache = chunkCache,
        pool = sessions,
        mutex = mutexFor(connectionId),
        chunkSize = PipelinedChunkStream.PROBE_CHUNK_SIZE,
        prefetchChunks = PipelinedChunkStream.PROBE_PREFETCH_CHUNKS,
        executor = PipelinedChunkStream.probeExecutor,
        failFastIfUnreachable = true,
    )

    /**
     * Opens ONE SMB file handle on the browsing pool for random-access thumbnail/tag probing.
     * Avoids repeated SMB2 CREATE/QUERY_INFO/CLOSE round-trips on every seek and never touches
     * the dedicated live playback connection.
     */
    override fun openRandomAccessProbe(
        connectionId: String,
        remotePath: String,
        knownLength: Long,
    ): RemoteRandomAccessHandle {
        if (isRecentlyUnreachable(connectionId)) {
            throw IOException(AppStrings.get(R.string.err_smb_disconnected))
        }
        val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
        val smbPath = SmbPathUtils.toSmbPath(remotePath)

        fun openHandle(): com.hierynomus.smbj.share.File {
            val (share, _) = runBlocking { getOrOpenShareFromPool(config, sessions, mutexFor(config.id)) }
            return share.openFile(
                smbPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            )
        }

        val hadCachedBefore = sessions[config.id]?.isAlive == true
        val remoteFile = try {
            openHandle()
        } catch (t: Throwable) {
            if (isFileLevelSmbError(t)) throw t
            val current = sessions[config.id]
            if (current != null && (!current.isAlive || sessions.remove(config.id, current))) {
                sessions.remove(config.id, current)
                current.closeQuietly()
            }
            if (!hadCachedBefore || isConnectOrUnreachableError(t)) {
                markUnreachable(config.id)
                throw t
            }
            try {
                openHandle()
            } catch (retryErr: Throwable) {
                if (isStaleTransportError(retryErr) || isConnectOrUnreachableError(retryErr)) {
                    markUnreachable(config.id)
                }
                throw retryErr
            }
        }

        val length = if (knownLength > 0L) knownLength else runCatching { remoteFile.length }.getOrDefault(-1L)
        return object : RemoteRandomAccessHandle {
            override val totalLength: Long = length

            override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
                if (length <= 0) return 0
                return try {
                    val count = remoteFile.read(buffer, offset, destOffset, length)
                    if (count < 0) 0 else count
                } catch (t: Throwable) {
                    if (t.message.orEmpty().contains("STATUS_END_OF_FILE", ignoreCase = true)) {
                        0
                    } else {
                        if (isStaleTransportError(t) || isConnectOrUnreachableError(t)) {
                            markUnreachable(config.id)
                        }
                        throw t
                    }
                }
            }

            override fun close() {
                closeExecutor.execute { runCatching { remoteFile.close() } }
            }
        }
    }

    override suspend fun readTextInMemory(
        connectionId: String,
        remotePath: String,
        maxBytes: Int,
    ): Result<TextPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
            val smbPath = SmbPathUtils.toSmbPath(remotePath)
            withFreshShareRetry(config) { share ->
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                ).use { remoteFile ->
                    remoteFile.inputStream.use { input ->
                        input.readTextPreview(maxBytes)
                    }
                }
            }
        }
    }

    override suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
            val smbPath = SmbPathUtils.toSmbPath(remotePath)
            withFreshShareRetry(config) { share ->
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_WRITE),
                    EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OVERWRITE_IF,
                    null,
                ).use { remoteFile ->
                    remoteFile.outputStream.use { output ->
                        output.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
            }
            evictRawCache(connectionId, remotePath)
        }
    }

    override suspend fun createFolder(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(name.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val smbPath = SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parentRelativePath, name.trim()))
            withFreshShareRetry(config) { share -> share.mkdir(smbPath) }
        }
    }

    override suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(name.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val smbPath = SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parentRelativePath, name.trim()))
            withFreshShareRetry(config) { share ->
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_WRITE),
                    EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_CREATE,
                    null,
                ).use { /* created empty */ }
            }
        }
    }

    override suspend fun rename(
        config: SmbConnectionConfig,
        relativePath: String,
        newName: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(newName.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val oldSmb = SmbPathUtils.toSmbPath(relativePath)
            val parent = SmbPathUtils.parentPath(relativePath)
            val newSmb = SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parent, newName.trim()))
            withFreshShareRetry(config) { share ->
                if (isDirectory) {
                    share.openDirectory(
                        oldSmb,
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    ).use { dir -> dir.rename(newSmb, false) }
                } else {
                    share.openFile(
                        oldSmb,
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    ).use { file -> file.rename(newSmb, false) }
                }
            }
            evictRawCache(config.id)
        }
    }

    override suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val smbPath = SmbPathUtils.toSmbPath(relativePath)
            withFreshShareRetry(config) { share ->
                if (isDirectory) {
                    share.rmdir(smbPath, true)
                    evictRawCache(config.id)
                } else {
                    share.rm(smbPath)
                    evictRawCache(config.id, relativePath)
                }
            }
        }
    }

    fun closeConnection(connectionId: String) {
        sessions.remove(connectionId)?.closeQuietly()
        previewSessions.remove(connectionId)?.closeQuietly()
        streamSessions.remove(connectionId)?.closeQuietly()
        evictRawCache(connectionId)
    }

    fun closeAll() {
        sessions.values.forEach { it.closeQuietly() }
        sessions.clear()
        previewSessions.values.forEach { it.closeQuietly() }
        previewSessions.clear()
        streamSessions.values.forEach { it.closeQuietly() }
        streamSessions.clear()
        rawBytesCache.evictAll()
        runCatching { client.close() }
    }
}
