package com.origami.files.data

import android.util.LruCache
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
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class SmbReadPriority { HIGH, PREFETCH, THUMBNAIL }

class SmbRepository : RemoteFileRepository {
    companion object {
        internal suspend fun <T : Any> networkTimeout(millis: Long, block: suspend () -> T): T =
            withTimeoutOrNull(millis) { block() } ?: throw SocketTimeoutException("SMB operation timed out")

        fun friendlySmbError(t: Throwable): String {
            val msg = t.message.orEmpty()
            return when {
                t is UnknownHostException || t.cause is UnknownHostException ->
                    AppStrings.get(R.string.err_host_not_found)
                t is ConnectException ||
                    t.cause is ConnectException ||
                    t is NoRouteToHostException ||
                    t.cause is NoRouteToHostException -> AppStrings.get(R.string.err_conn_refused_smb)
                t is SocketTimeoutException ||
                    t.cause is SocketTimeoutException ||
                    t is TimeoutException ||
                    t.cause is TimeoutException ||
                    t is TimeoutCancellationException -> AppStrings.get(R.string.err_conn_timeout_nas)
                msg.contains("STATUS_LOGON_FAILURE", true) -> AppStrings.get(R.string.err_auth_failed)
                msg.contains("STATUS_BAD_NETWORK_NAME", true) -> AppStrings.get(R.string.err_share_missing)
                msg.contains("STATUS_ACCESS_DENIED", true) ->
                    AppStrings.get(R.string.err_no_permission_account)
                msg.contains("STATUS_OBJECT_NAME_NOT_FOUND", true) ->
                    AppStrings.get(R.string.err_target_missing)
                listOf("Broken pipe", "Connection reset", "TransportException").any {
                    msg.contains(it, true)
                } -> AppStrings.get(R.string.err_smb_disconnected)
                msg.isNotBlank() -> msg
                else -> AppStrings.get(R.string.err_smb_failed)
            }
        }

        private val FILE_LEVEL_TOKENS = listOf(
            "STATUS_OBJECT_NAME_NOT_FOUND",
            "STATUS_OBJECT_PATH_NOT_FOUND",
            "STATUS_ACCESS_DENIED",
            "STATUS_SHARING_VIOLATION",
            "STATUS_FILE_IS_A_DIRECTORY",
            "STATUS_OBJECT_NAME_COLLISION",
        )
        private val STALE_TOKENS = listOf(
            "TransportException",
            "SMBRuntimeException",
            "Broken pipe",
            "Connection reset",
            "Socket closed",
            "not connected",
            "Timed out",
            "Timeout",
            "STATUS_USER_SESSION_DELETED",
            "STATUS_NETWORK_NAME_DELETED",
            "STATUS_INVALID_HANDLE",
            "STATUS_CONNECTION_DISCONNECTED",
        )
        private val UNREACHABLE_TOKENS = listOf(
            "unreachable",
            "EHOSTUNREACH",
            "ENETUNREACH",
            "ECONNREFUSED",
        )

        internal fun isFileLevelSmbError(t: Throwable): Boolean =
            t.message.orEmpty().let { m -> FILE_LEVEL_TOKENS.any { m.contains(it, true) } }

        internal fun isConnectOrUnreachableError(t: Throwable): Boolean {
            if (isFileLevelSmbError(t)) return false
            val chain = generateSequence(t) { it.cause }.toList()
            if (chain.any { it is CancellationException && it !is TimeoutCancellationException }) return false
            return chain.any { e ->
                val msg = e.message.orEmpty()
                e is UnknownHostException ||
                    e is ConnectException ||
                    e is NoRouteToHostException ||
                    e is SocketTimeoutException ||
                    e is TimeoutException ||
                    e is TimeoutCancellationException ||
                    (e is SocketException && UNREACHABLE_TOKENS.any { msg.contains(it, true) }) ||
                    msg.contains("STATUS_LOGON_FAILURE", true) ||
                    msg.contains("STATUS_BAD_NETWORK_NAME", true)
            }
        }

        internal fun isStaleTransportError(t: Throwable): Boolean {
            if (isFileLevelSmbError(t)) return false
            val chain = generateSequence(t) { it.cause }.toList()
            if (chain.any { it is TimeoutCancellationException }) return true
            if (chain.any { it is CancellationException }) return false
            return chain.any { e ->
                e is IOException ||
                    e is TimeoutException ||
                    STALE_TOKENS.any {
                        e.javaClass.name.contains(it, true) || e.message.orEmpty().contains(it, true)
                    }
            }
        }
    }

    private class BoundedTimeoutSocketFactory(
        private val connectMs: Int = 3_500,
        private val readMs: Int = 6_000,
    ) : SocketFactory() {
        private fun cfg(s: Socket) = s.apply {
            soTimeout = readMs
            tcpNoDelay = true
        }

        override fun createSocket() = cfg(Socket())

        override fun createSocket(host: String, port: Int) = cfg(Socket()).apply {
            connect(InetSocketAddress(host, port), connectMs)
        }

        override fun createSocket(host: String, port: Int, lh: InetAddress, lp: Int) =
            cfg(Socket()).apply {
                bind(InetSocketAddress(lh, lp))
                connect(InetSocketAddress(host, port), connectMs)
            }

        override fun createSocket(host: InetAddress, port: Int) = cfg(Socket()).apply {
            connect(InetSocketAddress(host, port), connectMs)
        }

        override fun createSocket(addr: InetAddress, port: Int, la: InetAddress, lp: Int) =
            cfg(Socket()).apply {
                bind(InetSocketAddress(la, lp))
                connect(InetSocketAddress(addr, port), connectMs)
            }
    }

    private inner class ActiveSession(
        val config: SmbConnectionConfig,
        val client: SMBClient,
        val connection: Connection,
        val session: Session,
        val share: DiskShare,
    ) {
        val isAlive: Boolean get() = connection.isConnected && share.isConnected

        fun closeQuietly() {
            closeExecutor.execute {
                runCatching { connection.close(true) }
                runCatching { client.close() }
            }
        }
    }

    private class Pool {
        val sessions = ConcurrentHashMap<String, ActiveSession>()
        private val mutexes = ConcurrentHashMap<String, Mutex>()

        fun mutex(id: String): Mutex = mutexes.computeIfAbsent(id) { Mutex() }

        fun remove(id: String) {
            sessions.remove(id)?.closeQuietly()
        }

        fun evictIfMatch(id: String, captured: ActiveSession?) {
            if (captured != null) {
                if (sessions.remove(id, captured)) captured.closeQuietly()
            } else {
                sessions.remove(id)?.closeQuietly()
            }
        }

        fun clear() {
            sessions.values.forEach { it.closeQuietly() }
            sessions.clear()
        }
    }

    private val closeExecutor = Executors.newCachedThreadPool { r ->
        Thread(r, "smb-force-close").apply { isDaemon = true }
    }
    private val readGate = RemoteReadGate()
    private val configRegistry = ConcurrentHashMap<String, SmbConnectionConfig>()
    private val mainPool = Pool()
    private val previewPool = Pool()
    private val streamPool = Pool()
    private val allPools = listOf(mainPool, previewPool, streamPool)
    private val unreachableUntilMs = ConcurrentHashMap<String, Long>()
    private val UNREACHABLE_COOLDOWN_MS = 15_000L

    private val rawBytesCache = object : LruCache<String, ByteArray>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    private fun newClient(): SMBClient = SMBClient(
        SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withSocketFactory(BoundedTimeoutSocketFactory())
            .withMultiProtocolNegotiate(true)
            .withReadBufferSize(1024 * 1024)
            .withWriteBufferSize(1024 * 1024)
            .withDfsEnabled(false)
            .withTimeout(6, TimeUnit.SECONDS)
            .withSoTimeout(6, TimeUnit.SECONDS)
            .build(),
    )

    private fun rawCacheKey(connectionId: String, remotePath: String, version: String) =
        "$connectionId:${SmbPathUtils.normalize(remotePath)}\u0000$version"

    private fun evictRawCache(connectionId: String, remotePath: String? = null) {
        val prefix = if (remotePath == null) "$connectionId:" else rawCacheKey(connectionId, remotePath, "")
        runCatching { rawBytesCache.snapshot() }.getOrNull()?.keys
            ?.filter { it.startsWith(prefix) }
            ?.forEach { rawBytesCache.remove(it) }
    }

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
        allPools.forEach(Pool::clear)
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

    private fun openRead(share: DiskShare, smbPath: String) = share.openFile(
        smbPath,
        EnumSet.of(AccessMask.GENERIC_READ),
        null,
        SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OPEN,
        null,
    )

    private fun openWrite(share: DiskShare, smbPath: String, disposition: SMB2CreateDisposition) =
        share.openFile(
            smbPath,
            EnumSet.of(AccessMask.GENERIC_WRITE),
            EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            disposition,
            null,
        )

    fun registerConfigs(configs: List<SmbConnectionConfig>) {
        val validIds = configs.mapTo(mutableSetOf()) { it.id }
        configRegistry.keys.filterNot { it in validIds }.forEach(::closeConnection)
        configRegistry.keys.retainAll(validIds)
        configs.forEach { cfg ->
            if (configRegistry.put(cfg.id, cfg)?.let { it != cfg } == true) closeConnection(cfg.id)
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

    private suspend fun getOrOpenShareFromPool(
        config: SmbConnectionConfig,
        pool: Pool,
    ): Pair<DiskShare, Boolean> {
        pool.sessions[config.id]?.takeIf { it.isAlive && it.config == config }?.let {
            return it.share to true
        }
        return pool.mutex(config.id).withLock {
            pool.sessions[config.id]?.takeIf { it.isAlive && it.config == config }?.let {
                return@withLock it.share to true
            }
            pool.remove(config.id)
            var pendingClient: SMBClient? = null
            var pendingConn: Connection? = null
            val active = try {
                networkTimeout(8_000L) {
                    val cli = newClient().also { pendingClient = it }
                    val conn = cli.connect(config.host.trim(), config.port).also { pendingConn = it }
                    val sess = conn.authenticate(authContextFor(config))
                    val ds = sess.connectShare(config.shareName.trim('/', '\\')) as? DiskShare
                        ?: error(AppStrings.get(R.string.err_smb_not_disk_share))
                    ActiveSession(config, cli, conn, sess, ds)
                }
            } catch (t: Throwable) {
                closeExecutor.execute {
                    pendingConn?.let { runCatching { it.close(true) } }
                    pendingClient?.let { runCatching { it.close() } }
                }
                if (isConnectOrUnreachableError(t) || isStaleTransportError(t)) markUnreachable(config.id)
                throw t
            }
            pool.sessions[config.id] = active
            clearUnreachable(config.id)
            active.share to false
        }
    }

    private suspend fun <T> withFreshShareRetry(
        config: SmbConnectionConfig,
        pool: Pool = mainPool,
        canRetry: () -> Boolean = { true },
        block: suspend (DiskShare) -> T,
    ): T {
        val (firstShare, wasReused) = getOrOpenShareFromPool(config, pool)
        val captured = pool.sessions[config.id]
        return try {
            block(firstShare).also { clearUnreachable(config.id) }
        } catch (t: Throwable) {
            if (!isStaleTransportError(t)) throw t
            pool.evictIfMatch(config.id, captured)
            if (!wasReused || isConnectOrUnreachableError(t) || !canRetry()) {
                markUnreachable(config.id)
                throw t
            }
            val (retryShare, _) = getOrOpenShareFromPool(config, pool)
            val retryCaptured = pool.sessions[config.id]
            try {
                block(retryShare).also { clearUnreachable(config.id) }
            } catch (retryErr: Throwable) {
                if (isStaleTransportError(retryErr) || isConnectOrUnreachableError(retryErr)) {
                    pool.evictIfMatch(config.id, retryCaptured)
                    markUnreachable(config.id)
                }
                throw retryErr
            }
        }
    }

    private fun openHandleWithRetry(
        config: SmbConnectionConfig,
        pool: Pool,
        smbPath: String,
    ): com.hierynomus.smbj.share.File {
        fun openOnce() = openRead(runBlocking { getOrOpenShareFromPool(config, pool).first }, smbPath)
        val hadCached = pool.sessions[config.id]?.isAlive == true
        return try {
            openOnce()
        } catch (t: Throwable) {
            if (isFileLevelSmbError(t)) throw t
            pool.sessions[config.id]?.let { cur ->
                pool.sessions.remove(config.id, cur)
                cur.closeQuietly()
            }
            if (!hadCached || isConnectOrUnreachableError(t)) {
                markUnreachable(config.id)
                throw t
            }
            try {
                openOnce()
            } catch (re: Throwable) {
                if (isStaleTransportError(re) || isConnectOrUnreachableError(re)) markUnreachable(config.id)
                throw re
            }
        }
    }

    private fun readSmbAt(
        config: SmbConnectionConfig,
        file: com.hierynomus.smbj.share.File,
        offset: Long,
        dest: ByteArray,
        destOffset: Int,
        len: Int,
    ): Int = try {
        file.read(dest, offset, destOffset, len).coerceAtLeast(0)
    } catch (t: Throwable) {
        if (t.message.orEmpty().contains("STATUS_END_OF_FILE", true)) {
            0
        } else {
            if (isStaleTransportError(t) || isConnectOrUnreachableError(t)) markUnreachable(config.id)
            throw t
        }
    }

    override suspend fun testConnection(config: SmbConnectionConfig): Result<Int> =
        withContext(Dispatchers.IO) {
            clearUnreachable(config.id)
            catchingUnlessCancelled {
                networkTimeout(10_000L) {
                    val client = newClient()
                    val connection = try {
                        client.connect(config.host.trim(), config.port)
                    } catch (t: Throwable) {
                        closeExecutor.execute { runCatching { client.close() } }
                        throw t
                    }
                    try {
                        connection.authenticate(authContextFor(config)).use { session ->
                            val share = session.connectShare(config.shareName.trim('/', '\\')) as? DiskShare
                                ?: error(AppStrings.get(R.string.err_smb_not_disk_share))
                            share.use { ds -> ds.list("").count { it.fileName != "." && it.fileName != ".." } }
                        }
                    } finally {
                        closeExecutor.execute {
                            runCatching { connection.close(true) }
                            runCatching { client.close() }
                        }
                    }
                }
            }.onSuccess { clearUnreachable(config.id) }
                .recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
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
        catchingUnlessCancelled {
            val norm = SmbPathUtils.normalize(remotePath)
            val rawList = withFreshShareRetry(config, previewPool) { share ->
                networkTimeout(8_000L) { share.list(SmbPathUtils.toSmbPath(norm)) }
            }
            val items = rawList.filter { it.fileName != "." && it.fileName != ".." }.map { info ->
                val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                val isLink = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value) != 0L
                RemoteProtocolCommon.toRemoteFileItem(
                    config = config,
                    relativePath = SmbPathUtils.childPath(norm, info.fileName),
                    name = info.fileName,
                    isDirectory = isDir,
                    sizeBytes = info.endOfFile,
                    lastModifiedMs = info.lastWriteTime.toEpochMillis(),
                    isSymbolicLink = isLink,
                ).copy(isRemoteSmb = true, name = info.fileName)
            }
            RemoteProtocolCommon.sortRemoteEntries(
                entries = items,
                showHidden = showHidden,
                sortField = sortField,
                ascending = sortAscending,
                smartNumericSort = smartNumericSort,
            )
        }.recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
    }

    override suspend fun downloadToLocal(
        config: SmbConnectionConfig,
        remotePath: String,
        destFile: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            destFile.parentFile?.mkdirs()
            var emitted = 0L
            withFreshShareRetry(config, canRetry = { emitted == 0L && !isCancelled() }) { share ->
                openRead(share, SmbPathUtils.toSmbPath(remotePath)).use { rf ->
                    rf.inputStream.use { inp ->
                        RemoteProtocolCommon.copyStreamToFile(
                            input = inp,
                            dest = destFile,
                            onBytes = { n ->
                                if (isCancelled()) throw CancellationException()
                                emitted += n
                                onBytes(n)
                            },
                        )
                    }
                }
            }
            if (isCancelled()) throw CancellationException()
            destFile
        }.recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
    }

    private suspend fun readStreamCapped(
        input: InputStream,
        maxBytes: Int,
        initialCap: Int,
        awaitIdle: Boolean,
        seed: ByteArray? = null,
        onExceed: () -> String,
    ): ByteArray {
        val out = ByteArrayOutputStream(initialCap)
        var total = seed?.let {
            out.write(it)
            it.size
        } ?: 0
        val buf = ByteArray(RemoteProtocolCommon.TRANSFER_BUFFER_BYTES)
        while (true) {
            currentCoroutineContext().ensureActive()
            if (awaitIdle) readGate.awaitIdle()
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) error(onExceed())
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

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
        readGate.read(SmbReadPriority.THUMBNAIL) {
            catchingUnlessCancelled {
                if (isRecentlyUnreachable(connectionId)) {
                    throw IOException(AppStrings.get(R.string.err_smb_disconnected))
                }
                val cfg = configRegistry[connectionId]
                    ?: error(AppStrings.get(R.string.err_smb_config_missing))
                withFreshShareRetry(cfg) { share ->
                    useRemoteFile(openRead(share, SmbPathUtils.toSmbPath(remotePath))) { rf ->
                        rf.inputStream.use { input ->
                            val header = RemoteProtocolCommon.readBoundedBytes(input, maxHeaderBytes)
                                ?: ByteArray(0)
                            currentCoroutineContext().ensureActive()
                            tryDecodeHeader(header)?.let { return@withFreshShareRetry it }
                            val expected = runCatching {
                                rf.fileInformation.standardInformation.endOfFile
                            }.getOrDefault(0L)
                            if (expected > maxFullBytes) {
                                error(
                                    AppStrings.get(
                                        R.string.err_thumb_source_too_large,
                                        expected / (1024 * 1024),
                                    ),
                                )
                            }
                            val cap = if (expected > 0L) {
                                expected.coerceAtMost(maxFullBytes.toLong()).toInt()
                            } else {
                                maxOf(header.size, RemoteProtocolCommon.THUMB_MAX_BYTES)
                            }
                            val full = readStreamCapped(
                                input = input,
                                maxBytes = maxFullBytes,
                                initialCap = cap,
                                awaitIdle = true,
                                seed = header,
                            ) {
                                AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024))
                            }
                            currentCoroutineContext().ensureActive()
                            if (full.size <= 8 * 1024 * 1024) {
                                rawBytesCache.put(rawCacheKey(connectionId, remotePath, version), full)
                            }
                            decodeFull(full) ?: error(AppStrings.get(R.string.err_thumb_decode))
                        }
                    }
                }
            }
        }
    }

    override suspend fun readFileBytesInMemory(
        connectionId: String,
        remotePath: String,
        version: String,
        maxBytes: Int,
        priority: SmbReadPriority,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val cacheKey = rawCacheKey(connectionId, remotePath, version)
        rawBytesCache.get(cacheKey)?.takeIf { it.size <= maxBytes }?.let {
            return@withContext Result.success(it)
        }
        if (priority != SmbReadPriority.HIGH && isRecentlyUnreachable(connectionId)) {
            return@withContext Result.failure(IOException(AppStrings.get(R.string.err_smb_disconnected)))
        }
        readGate.read(priority) {
            catchingUnlessCancelled {
                rawBytesCache.get(cacheKey)?.takeIf { it.size <= maxBytes }?.let {
                    return@catchingUnlessCancelled it
                }
                if (priority != SmbReadPriority.HIGH && isRecentlyUnreachable(connectionId)) {
                    throw IOException(AppStrings.get(R.string.err_smb_disconnected))
                }
                val cfg = configRegistry[connectionId]
                    ?: error(AppStrings.get(R.string.err_smb_config_missing))
                val pool = if (priority == SmbReadPriority.HIGH) previewPool else mainPool
                withFreshShareRetry(cfg, pool) { share ->
                    useRemoteFile(openRead(share, SmbPathUtils.toSmbPath(remotePath))) { rf ->
                        val len = runCatching { rf.length }.getOrDefault(0L)
                        val limitMsg = {
                            AppStrings.get(R.string.err_preview_mem_limit, "${maxBytes / (1024 * 1024)} MB")
                        }
                        if (len > maxBytes) error(limitMsg())
                        val data = if (len in (1024L * 1024L)..maxBytes.toLong()) {
                            readParallelSlices(rf, len.toInt(), priority)
                        } else {
                            val cap = if (len > 0L) len.toInt() else RemoteProtocolCommon.TRANSFER_BUFFER_BYTES
                            rf.inputStream.use {
                                readStreamCapped(
                                    input = it,
                                    maxBytes = maxBytes,
                                    initialCap = cap,
                                    awaitIdle = priority != SmbReadPriority.HIGH,
                                    onExceed = limitMsg,
                                )
                            }
                        }
                        if (data.size <= 8 * 1024 * 1024) rawBytesCache.put(cacheKey, data)
                        data
                    }
                }
            }
        }
    }

    private suspend fun readParallelSlices(
        rf: com.hierynomus.smbj.share.File,
        totalLen: Int,
        priority: SmbReadPriority,
    ): ByteArray {
        val result = ByteArray(totalLen)
        val sliceSize = 512 * 1024
        val nextOffset = AtomicInteger(0)
        val workers = minOf(4, (totalLen + sliceSize - 1) / sliceSize)
        coroutineScope {
            (0 until workers).map {
                async(Dispatchers.IO) {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (priority != SmbReadPriority.HIGH) readGate.awaitIdle()
                        val start = nextOffset.getAndAdd(sliceSize)
                        if (start >= totalLen) break
                        val sliceLen = minOf(sliceSize, totalLen - start)
                        var filled = 0
                        while (filled < sliceLen) {
                            currentCoroutineContext().ensureActive()
                            val read = rf.read(
                                result,
                                (start + filled).toLong(),
                                start + filled,
                                sliceLen - filled,
                            )
                            if (read <= 0) {
                                throw IOException("Short read from SMB slice at $start ($filled/$sliceLen)")
                            }
                            filled += read
                        }
                    }
                }
            }.awaitAll()
        }
        return result
    }

    private fun openPipelinedStream(
        connectionId: String,
        remotePath: String,
        offset: Long,
        chunkCache: ChunkBlockCache?,
        pool: Pool,
        chunkSize: Int,
        prefetchChunks: Int,
        executor: ExecutorService,
        failFastIfUnreachable: Boolean = false,
        endpoint: SmbConnectionConfig? = null,
    ): RemoteStream {
        if (failFastIfUnreachable && isRecentlyUnreachable(connectionId)) {
            throw IOException(AppStrings.get(R.string.err_smb_disconnected))
        }
        val cfg = endpoint ?: configRegistry[connectionId]
            ?: error(AppStrings.get(R.string.err_smb_config_missing))
        val smbPath = SmbPathUtils.toSmbPath(remotePath)
        val baseKey = "$connectionId:${SmbPathUtils.normalize(remotePath)}"
        val cachedLen = chunkCache?.getLength(baseKey)
        val initialChunk = offset.coerceAtLeast(0L) / chunkSize.toLong()
        val hasWarmHit = cachedLen != null && chunkCache.get("$baseKey:$cachedLen", initialChunk) != null
        val handleLock = Any()
        var closed = false
        var lazyFile: com.hierynomus.smbj.share.File? =
            if (hasWarmHit) null else openHandleWithRetry(cfg, pool, smbPath)
        val length = cachedLen ?: runCatching { lazyFile?.length ?: -1L }
            .getOrDefault(-1L)
            .also { if (it > 0L) chunkCache?.putLength(baseKey, it) }

        fun ensureFile() = synchronized(handleLock) {
            if (closed) throw IOException(AppStrings.get(R.string.err_remote_stream_closed))
            lazyFile ?: openHandleWithRetry(cfg, pool, smbPath).also { lazyFile = it }
        }

        return PipelinedChunkStream(
            totalLength = length,
            initialPosition = offset,
            cacheKey = "$baseKey:$length",
            chunkCache = chunkCache,
            chunkSize = chunkSize,
            prefetchChunks = prefetchChunks,
            executor = executor,
            readAt = { fileOffset, dest, destOffset, readLen ->
                readSmbAt(cfg, ensureFile(), fileOffset, dest, destOffset, readLen)
            },
            onClose = {
                val f = synchronized(handleLock) {
                    closed = true
                    lazyFile.also { lazyFile = null }
                }
                if (f != null) closeExecutor.execute { runCatching { f.close() } }
            },
        )
    }

    override fun openBlockingStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
    ): RemoteStream = openBlockingStreamAt(connectionId, remotePath, offset, chunkCache = null)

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
        pool = streamPool,
        chunkSize = PipelinedChunkStream.DEFAULT_CHUNK_SIZE,
        prefetchChunks = PipelinedChunkStream.DEFAULT_PREFETCH_CHUNKS,
        executor = PipelinedChunkStream.sharedExecutor,
    )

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
        pool = mainPool,
        chunkSize = PipelinedChunkStream.PROBE_CHUNK_SIZE,
        prefetchChunks = PipelinedChunkStream.PROBE_PREFETCH_CHUNKS,
        executor = PipelinedChunkStream.probeExecutor,
        failFastIfUnreachable = true,
    )

    override fun openRandomAccessProbe(
        connectionId: String,
        remotePath: String,
        knownLength: Long,
    ): RemoteRandomAccessHandle {
        if (isRecentlyUnreachable(connectionId)) {
            throw IOException(AppStrings.get(R.string.err_smb_disconnected))
        }
        val cfg = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
        val rf = openHandleWithRetry(cfg, mainPool, SmbPathUtils.toSmbPath(remotePath))
        val length = if (knownLength > 0L) knownLength else runCatching { rf.length }.getOrDefault(-1L)
        return object : RemoteRandomAccessHandle {
            override val totalLength = length

            override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int) =
                if (length <= 0) 0 else readSmbAt(cfg, rf, offset, buffer, destOffset, length)

            override fun close() {
                closeExecutor.execute { runCatching { rf.close() } }
            }
        }
    }

    override suspend fun readTextInMemory(
        connectionId: String,
        remotePath: String,
        maxBytes: Int,
    ): Result<TextPreview> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val cfg = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
            withFreshShareRetry(cfg) { share ->
                openRead(share, SmbPathUtils.toSmbPath(remotePath)).use { rf ->
                    rf.inputStream.use { it.readTextPreview(maxBytes) }
                }
            }
        }
    }

    override fun openTransferStream(config: SmbConnectionConfig, remotePath: String): RemoteStream =
        openPipelinedStream(
            connectionId = config.id,
            remotePath = remotePath,
            offset = 0L,
            chunkCache = null,
            pool = mainPool,
            chunkSize = PipelinedChunkStream.PROBE_CHUNK_SIZE,
            prefetchChunks = PipelinedChunkStream.PROBE_PREFETCH_CHUNKS,
            executor = PipelinedChunkStream.probeExecutor,
            endpoint = config,
        )

    override suspend fun upload(
        config: SmbConnectionConfig,
        remotePath: String,
        size: Long,
        write: (OutputStream) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            withFreshShareRetry(config, canRetry = { false }) { share ->
                openWrite(share, SmbPathUtils.toSmbPath(remotePath), SMB2CreateDisposition.FILE_CREATE)
                    .use { it.outputStream.use(write) }
            }
        }
    }

    override suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val cfg = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_smb_config_missing))
            withFreshShareRetry(cfg) { share ->
                openWrite(
                    share = share,
                    smbPath = SmbPathUtils.toSmbPath(remotePath),
                    disposition = SMB2CreateDisposition.FILE_OVERWRITE_IF,
                ).use { file ->
                    file.outputStream.use { out -> out.write(content.toByteArray(Charsets.UTF_8)) }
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
        catchingUnlessCancelled {
            require(validLeaf(name)) { AppStrings.get(R.string.err_invalid_filename) }
            withFreshShareRetry(config) {
                it.mkdir(SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parentRelativePath, name)))
            }
        }
    }

    override suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            require(validLeaf(name)) { AppStrings.get(R.string.err_invalid_filename) }
            withFreshShareRetry(config) { share ->
                openWrite(
                    share = share,
                    smbPath = SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parentRelativePath, name)),
                    disposition = SMB2CreateDisposition.FILE_CREATE,
                ).use {}
            }
        }
    }

    override suspend fun move(
        config: SmbConnectionConfig,
        relativePath: String,
        destinationPath: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val oldSmb = SmbPathUtils.toSmbPath(relativePath)
            val newSmb = SmbPathUtils.toSmbPath(destinationPath)
            val mask = EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ)
            withFreshShareRetry(config) { share ->
                if (isDirectory) {
                    share.openDirectory(
                        oldSmb,
                        mask,
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    ).use { it.rename(newSmb, false) }
                } else {
                    share.openFile(
                        oldSmb,
                        mask,
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    ).use { it.rename(newSmb, false) }
                }
            }
            evictRawCache(config.id)
        }
    }

    override suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
        recursive: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val smbPath = SmbPathUtils.toSmbPath(relativePath)
            withFreshShareRetry(config) { share ->
                if (isDirectory) {
                    share.rmdir(smbPath, recursive)
                    evictRawCache(config.id)
                } else {
                    share.rm(smbPath)
                    evictRawCache(config.id, relativePath)
                }
            }
        }
    }

    fun closeConnection(connectionId: String) {
        allPools.forEach { it.remove(connectionId) }
        evictRawCache(connectionId)
    }

    fun closeAll() {
        allPools.forEach(Pool::clear)
        rawBytesCache.evictAll()
    }
}
