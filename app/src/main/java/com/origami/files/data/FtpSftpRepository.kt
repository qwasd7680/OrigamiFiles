package com.origami.files.data

import android.content.Context
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Vector
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply

class FtpSftpRepository(context: Context) : RemoteFileRepository {
    private val trust = SftpTrust(context.applicationContext)
    val hostConfirmation = trust.confirmation

    companion object {
        private const val NOOP_IDLE_MS = 15_000L

        fun friendlyRemoteError(t: Throwable): String {
            val msg = t.message.orEmpty()
            return when {
                t is UnknownHostException || t.cause is UnknownHostException ->
                    AppStrings.get(R.string.err_host_not_found)
                t is ConnectException || t.cause is ConnectException ->
                    AppStrings.get(R.string.err_conn_refused)
                t is SocketTimeoutException || t.cause is SocketTimeoutException ->
                    AppStrings.get(R.string.err_conn_timeout)
                msg.contains("Auth fail", true) ||
                    msg.contains("530", true) ||
                    msg.contains("Login incorrect", true) -> AppStrings.get(R.string.err_auth_failed)
                msg.contains("550", true) || msg.contains("Permission denied", true) ->
                    AppStrings.get(R.string.err_no_permission_or_missing)
                msg.contains("No such file", true) -> AppStrings.get(R.string.err_target_missing)
                msg.isNotBlank() -> msg
                else -> AppStrings.get(R.string.err_remote_conn_failed)
            }
        }

        internal fun literalSftpPath(path: String): String = buildString {
            for (c in path) {
                if (c == '\\' || c == '*' || c == '?') append('\\')
                append(c)
            }
        }

        private fun checkFtpArgument(value: String) =
            require(value.none { it == '\r' || it == '\n' || it == '\u0000' }) {
                AppStrings.get(R.string.err_invalid_filename)
            }

        fun resolveRemotePath(config: SmbConnectionConfig, relativePath: String): String {
            checkFtpArgument(relativePath)
            checkFtpArgument(config.shareName)
            val combined = listOf(
                SmbPathUtils.normalize(config.shareName),
                SmbPathUtils.normalize(relativePath),
            ).filter { it.isNotEmpty() }.joinToString("/")
            return if (combined.isEmpty()) "/" else "/$combined"
        }
    }

    private class FtpSession(
        val config: SmbConnectionConfig,
        val client: FTPClient,
        @Volatile var lastUsedMs: Long = System.currentTimeMillis(),
    )

    private val configRegistry = ConcurrentHashMap<String, SmbConnectionConfig>()
    private val ftpClients = ConcurrentHashMap<String, FtpSession>()
    private val sftpSessions = ConcurrentHashMap<String, Pair<SmbConnectionConfig, Session>>()
    private val connectionMutexes = ConcurrentHashMap<String, Mutex>()
    private val readGate = RemoteReadGate()
    private val closeScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private fun mutexFor(id: String): Mutex = connectionMutexes.computeIfAbsent(id) { Mutex() }

    private fun unsupported(protocol: RemoteProtocol): Nothing = error(
        AppStrings.get(
            if (protocol == RemoteProtocol.SMB) R.string.err_use_smb_repo else R.string.err_use_webdav_repo,
        ),
    )

    fun registerConfigs(configs: List<SmbConnectionConfig>) {
        val remote = configs.filter {
            it.protocol == RemoteProtocol.FTP || it.protocol == RemoteProtocol.SFTP
        }
        val ids = remote.mapTo(mutableSetOf()) { it.id }
        configRegistry.keys.filterNot { it in ids }.forEach(::closeConnection)
        configRegistry.keys.retainAll(ids)
        remote.forEach { cfg ->
            if (configRegistry.put(cfg.id, cfg)?.let { it != cfg } == true) closeConnection(cfg.id)
        }
    }

    fun getConfig(connectionId: String): SmbConnectionConfig? = configRegistry[connectionId]

    fun resetSessions() = (ftpClients.keys + sftpSessions.keys).forEach(::closeConnection)

    fun closeConnection(connectionId: String) {
        val ftp = ftpClients.remove(connectionId)
        val sftp = sftpSessions.remove(connectionId)
        closeScope.launch {
            mutexFor(connectionId).withLock {
                ftp?.let { disconnectFtpQuietly(it.client) }
                sftp?.let { runCatching { it.second.disconnect() } }
            }
        }
    }

    private fun disconnectFtpQuietly(client: FTPClient) {
        runCatching { client.disconnect() }
    }

    private fun listFtp(ftp: FTPClient, path: String): List<FTPFile> {
        val entries = if (ftp.hasFeature("MLST")) ftp.mlistDir(path) else ftp.listFiles(path)
        if (FTPReply.isPositiveCompletion(ftp.replyCode)) return entries.filterNotNull()
        val plain = try {
            ftp.setListHiddenFiles(false)
            ftp.listFiles(path)
        } finally {
            ftp.setListHiddenFiles(true)
        }
        check(FTPReply.isPositiveCompletion(ftp.replyCode)) {
            AppStrings.get(R.string.err_no_permission_or_missing)
        }
        return plain.filterNotNull()
    }

    private fun requireUnusedFtpPath(ftp: FTPClient, path: String) {
        val parent = path.substringBeforeLast('/').ifEmpty { "/" }
        val exists = listFtp(ftp, parent).any { it.name.equals(path.substringAfterLast('/'), true) }
        check(!exists) { AppStrings.get(R.string.err_target_name_exists) }
    }

    private fun requireUnusedSftpPath(ch: ChannelSftp, path: String) {
        try {
            ch.lstat(literalSftpPath(path))
        } catch (e: SftpException) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return else throw e
        }
        error(AppStrings.get(R.string.err_target_name_exists))
    }

    private fun openFtpClient(config: SmbConnectionConfig): FTPClient {
        val client = FTPClient().apply {
            connectTimeout = 12_000
            defaultTimeout = 20_000
            setListHiddenFiles(true)
            controlEncoding = "UTF-8"
            setAutodetectUTF8(true)
            bufferSize = RemoteProtocolCommon.TRANSFER_BUFFER_BYTES
        }
        try {
            client.connect(config.host.trim(), config.port)
            if (!FTPReply.isPositiveCompletion(client.replyCode)) {
                error(AppStrings.get(R.string.err_ftp_rejected, client.replyCode))
            }
            val user = if (config.anonymous) "anonymous" else config.username.ifBlank { "anonymous" }
            val pass = if (config.anonymous) "anonymous@origami" else config.password
            checkFtpArgument(user)
            checkFtpArgument(pass)
            if (!client.login(user, pass)) error(AppStrings.get(R.string.err_auth_failed_530))
            client.soTimeout = 25_000
            if (config.passiveMode) client.enterLocalPassiveMode() else client.enterLocalActiveMode()
            client.setFileType(FTP.BINARY_FILE_TYPE)
            return client
        } catch (t: Throwable) {
            disconnectFtpQuietly(client)
            throw t
        }
    }

    private suspend fun <T> withFtp(config: SmbConnectionConfig, block: suspend (FTPClient) -> T): T =
        mutexFor(config.id).withLock {
            val now = System.currentTimeMillis()
            val existing = ftpClients[config.id]
            val session = if (existing != null && existing.config == config && existing.client.isConnected) {
                val alive = (now - existing.lastUsedMs < NOOP_IDLE_MS) ||
                    runCatching { existing.client.sendNoOp() }.getOrDefault(false)
                if (alive) {
                    existing
                } else {
                    disconnectFtpQuietly(existing.client)
                    ftpClients.remove(config.id)
                    FtpSession(config, openFtpClient(config)).also { ftpClients[config.id] = it }
                }
            } else {
                existing?.let { disconnectFtpQuietly(it.client) }
                FtpSession(config, openFtpClient(config)).also { ftpClients[config.id] = it }
            }
            try {
                block(session.client).also { session.lastUsedMs = System.currentTimeMillis() }
            } catch (t: Throwable) {
                disconnectFtpQuietly(session.client)
                ftpClients.remove(config.id, session)
                throw t
            }
        }

    private suspend fun openSftpSession(config: SmbConnectionConfig): Session {
        val host = config.host.trim().removeSurrounding("[", "]")
        val endpoint = "[${host.lowercase()}]:${config.port}"
        var expected = trust.known(endpoint)
        repeat(2) { attempt ->
            val keys = PinnedHostKeys(expected)
            val session = JSch().apply { setHostKeyRepository(keys) }
                .getSession(config.username.trim(), host, config.port)
                .apply {
                    setPassword(config.password)
                    setConfig("StrictHostKeyChecking", "yes")
                    setConfig("PreferredAuthentications", "password,keyboard-interactive,publickey")
                    serverAliveInterval = 30_000
                }
            try {
                session.connect(12_000)
                return session
            } catch (e: Exception) {
                session.disconnect()
                currentCoroutineContext().ensureActive()
                val fp = keys.observed
                if (attempt != 0 || fp == null || fp == expected) throw e
                trust.confirm(endpoint, expected, fp)
                expected = fp
            }
        }
        error(AppStrings.get(R.string.err_host_fingerprint_failed))
    }

    private suspend fun getOrOpenSftpSession(config: SmbConnectionConfig): Session {
        sftpSessions[config.id]?.takeIf { it.first == config && it.second.isConnected }?.let {
            return it.second
        }
        return mutexFor(config.id).withLock {
            sftpSessions[config.id]?.takeIf { it.first == config && it.second.isConnected }?.let {
                return@withLock it.second
            }
            sftpSessions.remove(config.id)?.let { runCatching { it.second.disconnect() } }
            openSftpSession(config).also { sftpSessions[config.id] = config to it }
        }
    }

    private fun isStaleSftpError(t: Throwable): Boolean {
        val chain = generateSequence(t) { it.cause }.toList()
        if (chain.any { it is CancellationException }) return false
        val tokens = listOf(
            "Broken pipe",
            "Connection reset",
            "session is down",
            "channel is not opened",
            "Socket closed",
            "Pipe closed",
        )
        return chain.any { e ->
            val msg = e.message.orEmpty()
            e is SocketException || tokens.any { msg.contains(it, true) }
        }
    }

    private suspend fun <T> withSftpChannel(
        config: SmbConnectionConfig,
        block: suspend (ChannelSftp) -> T,
    ): T {
        var captured: Session? = null
        suspend fun runOnce(): T {
            val session = getOrOpenSftpSession(config).also { captured = it }
            val ch = session.openChannel("sftp") as ChannelSftp
            try {
                ch.connect(10_000)
                return block(ch)
            } finally {
                runCatching { ch.disconnect() }
            }
        }
        return try {
            runOnce()
        } catch (t: Throwable) {
            val s = captured ?: throw t
            if (!isStaleSftpError(t)) throw t
            if (sftpSessions.remove(config.id, config to s)) runCatching { s.disconnect() }
            runOnce()
        }
    }

    private suspend fun <T> remoteIo(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(friendlyRemoteError(e), e))
        }
    }

    private suspend fun <T : Any> readThumbFromStream(
        input: InputStream,
        maxHeaderBytes: Int,
        maxFullBytes: Int,
        awaitIdle: Boolean,
        tryDecodeHeader: (ByteArray) -> T?,
        decodeFull: (ByteArray) -> T?,
        onBeforeFullDecode: (() -> Unit)? = null,
    ): Pair<T, Boolean> {
        val header = RemoteProtocolCommon.readBoundedBytes(input, maxHeaderBytes) ?: ByteArray(0)
        currentCoroutineContext().ensureActive()
        tryDecodeHeader(header)?.let { return it to (header.size < maxHeaderBytes) }
        val full = readBytesFromStream(
            input = input,
            maxBytes = maxFullBytes,
            initialCap = maxOf(header.size, RemoteProtocolCommon.THUMB_MAX_BYTES),
            awaitIdle = awaitIdle,
            seed = header,
        ) {
            AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024))
        }
        onBeforeFullDecode?.invoke()
        currentCoroutineContext().ensureActive()
        return (decodeFull(full) ?: error(AppStrings.get(R.string.err_thumb_decode))) to true
    }

    private suspend fun readBytesFromStream(
        input: InputStream,
        maxBytes: Int,
        initialCap: Int,
        awaitIdle: Boolean,
        seed: ByteArray? = null,
        onExceed: () -> String = {
            AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong()))
        },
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

    override suspend fun testConnection(config: SmbConnectionConfig): Result<Int> = remoteIo {
        val base = resolveRemotePath(config, "")
        when (config.protocol) {
            RemoteProtocol.FTP -> openFtpClient(config).let { c ->
                try {
                    listFtp(c, base).count { it.name != "." && it.name != ".." }
                } finally {
                    disconnectFtpQuietly(c)
                }
            }
            RemoteProtocol.SFTP -> openSftpSession(config).let { s ->
                try {
                    val ch = s.openChannel("sftp") as ChannelSftp
                    try {
                        ch.connect(10_000)
                        @Suppress("UNCHECKED_CAST")
                        val entries = ch.ls(literalSftpPath(base)) as Vector<ChannelSftp.LsEntry>
                        entries.count { it.filename != "." && it.filename != ".." }
                    } finally {
                        runCatching { ch.disconnect() }
                    }
                } finally {
                    runCatching { s.disconnect() }
                }
            }
            else -> unsupported(config.protocol)
        }
    }

    override suspend fun listDirectory(
        config: SmbConnectionConfig,
        remotePath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean,
    ): Result<List<FileItem>> = remoteIo {
        val norm = SmbPathUtils.normalize(remotePath)
        val abs = resolveRemotePath(config, norm)
        val items = when (config.protocol) {
            RemoteProtocol.FTP -> withFtp(config) { ftp ->
                listFtp(ftp, abs).filter { validLeaf(it.name) }.map { i ->
                    RemoteProtocolCommon.toRemoteFileItem(
                        config = config,
                        relativePath = SmbPathUtils.childPath(norm, i.name),
                        name = i.name,
                        isDirectory = i.isDirectory,
                        sizeBytes = i.size,
                        lastModifiedMs = i.timestamp?.timeInMillis ?: 0L,
                        isSymbolicLink = i.isSymbolicLink,
                    ).copy(isRemoteSmb = true, name = i.name)
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                @Suppress("UNCHECKED_CAST")
                val entries = ch.ls(literalSftpPath(abs)) as Vector<ChannelSftp.LsEntry>
                entries.filter { validLeaf(it.filename) }.map { e ->
                    RemoteProtocolCommon.toRemoteFileItem(
                        config = config,
                        relativePath = SmbPathUtils.childPath(norm, e.filename),
                        name = e.filename,
                        isDirectory = e.attrs.isDir && !e.attrs.isLink,
                        sizeBytes = e.attrs.size,
                        lastModifiedMs = e.attrs.mTime.toLong() * 1000L,
                        isSymbolicLink = e.attrs.isLink,
                    ).copy(isRemoteSmb = true, name = e.filename)
                }
            }
            else -> unsupported(config.protocol)
        }
        RemoteProtocolCommon.sortRemoteEntries(
            entries = items,
            showHidden = showHidden,
            sortField = sortField,
            ascending = sortAscending,
            smartNumericSort = smartNumericSort,
        )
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
        readGate.read(SmbReadPriority.THUMBNAIL) {
            catchingUnlessCancelled {
                val cfg = configRegistry[connectionId]
                    ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val abs = resolveRemotePath(cfg, remotePath)
                when (cfg.protocol) {
                    RemoteProtocol.FTP -> withFtp(cfg) { ftp ->
                        val stream = ftp.retrieveFileStream(abs)
                            ?: error(AppStrings.get(R.string.err_ftp_open_failed, ftp.replyCode))
                        var keepAlive = false
                        var checkedEof = false
                        try {
                            val (value, eof) = readThumbFromStream(
                                input = stream,
                                maxHeaderBytes = maxHeaderBytes,
                                maxFullBytes = maxFullBytes,
                                awaitIdle = false,
                                tryDecodeHeader = tryDecodeHeader,
                                decodeFull = decodeFull,
                            ) {
                                stream.close()
                                checkedEof = true
                                check(ftp.completePendingCommand()) {
                                    AppStrings.get(R.string.err_ftp_read_incomplete)
                                }
                                keepAlive = true
                            }
                            if (!checkedEof) {
                                if (eof) {
                                    stream.close()
                                    keepAlive = ftp.completePendingCommand()
                                } else {
                                    keepAlive = runCatching { ftp.abort() }.getOrDefault(false)
                                    runCatching { stream.close() }
                                }
                            }
                            value
                        } finally {
                            if (!keepAlive) {
                                runCatching { stream.close() }
                                disconnectFtpQuietly(ftp)
                                ftpClients.remove(cfg.id)
                            }
                        }
                    }
                    RemoteProtocol.SFTP -> withSftpChannel(cfg) { ch ->
                        ch.get(literalSftpPath(abs)).use { input ->
                            readThumbFromStream(
                                input = input,
                                maxHeaderBytes = maxHeaderBytes,
                                maxFullBytes = maxFullBytes,
                                awaitIdle = true,
                                tryDecodeHeader = tryDecodeHeader,
                                decodeFull = decodeFull,
                            ).first
                        }
                    }
                    else -> unsupported(cfg.protocol)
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
        readGate.read(priority) {
            catchingUnlessCancelled {
                val cfg = configRegistry[connectionId]
                    ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val abs = resolveRemotePath(cfg, remotePath)
                when (cfg.protocol) {
                    RemoteProtocol.FTP -> withFtp(cfg) { ftp ->
                        val stream = ftp.retrieveFileStream(abs)
                            ?: error(AppStrings.get(R.string.err_ftp_open_failed, ftp.replyCode))
                        var ok = false
                        try {
                            val data = readBytesFromStream(
                                input = stream,
                                maxBytes = maxBytes,
                                initialCap = RemoteProtocolCommon.TRANSFER_BUFFER_BYTES,
                                awaitIdle = false,
                            )
                            stream.close()
                            check(ftp.completePendingCommand()) {
                                AppStrings.get(R.string.err_ftp_read_incomplete)
                            }
                            ok = true
                            data
                        } finally {
                            if (!ok) {
                                runCatching { stream.close() }
                                disconnectFtpQuietly(ftp)
                                ftpClients.remove(cfg.id)
                            }
                        }
                    }
                    RemoteProtocol.SFTP -> withSftpChannel(cfg) { ch ->
                        val expected = runCatching { ch.stat(literalSftpPath(abs)).size }.getOrDefault(0L)
                        if (expected > maxBytes) {
                            error(
                                AppStrings.get(
                                    R.string.err_preview_mem_limit,
                                    FileFormatters.formatBytes(maxBytes.toLong()),
                                ),
                            )
                        }
                        val initialCap = if (expected > 0L) {
                            expected.toInt()
                        } else {
                            RemoteProtocolCommon.TRANSFER_BUFFER_BYTES
                        }
                        ch.get(literalSftpPath(abs)).use { input ->
                            readBytesFromStream(
                                input = input,
                                maxBytes = maxBytes,
                                initialCap = initialCap,
                                awaitIdle = priority != SmbReadPriority.HIGH,
                            )
                        }
                    }
                    else -> unsupported(cfg.protocol)
                }
            }
        }
    }

    class RemoteInputStreamHandle(
        rawStream: InputStream,
        override val totalLength: Long,
        private var onEof: (() -> Unit)? = null,
        private val onClose: () -> Unit,
    ) : RemoteStream {
        private val inputStream = BufferedInputStream(rawStream, RemoteProtocolCommon.TRANSFER_BUFFER_BYTES)

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            inputStream.read(buffer, offset, length).also {
                if (it < 0) {
                    onEof?.invoke()
                    onEof = null
                }
            }

        override fun close() {
            runCatching { inputStream.close() }
            runCatching { onClose() }
        }
    }

    override fun openBlockingStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
    ): RemoteInputStreamHandle {
        val cfg = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
        return openStream(cfg, remotePath, offset)
    }

    override fun openTransferStream(config: SmbConnectionConfig, remotePath: String): RemoteStream =
        openStream(config, remotePath, 0L, transfer = true)

    private fun openStream(
        config: SmbConnectionConfig,
        remotePath: String,
        offset: Long,
        transfer: Boolean = false,
    ): RemoteInputStreamHandle {
        val abs = resolveRemotePath(config, remotePath)
        return when (config.protocol) {
            RemoteProtocol.SFTP -> {
                val session = runBlocking { getOrOpenSftpSession(config) }
                var opened: ChannelSftp? = null
                try {
                    val ch = (session.openChannel("sftp") as ChannelSftp).also {
                        opened = it
                        it.connect(10_000)
                    }
                    val len = runCatching { ch.stat(literalSftpPath(abs)).size }.getOrDefault(-1L)
                    RemoteInputStreamHandle(
                        rawStream = ch.get(literalSftpPath(abs), null, offset.coerceAtLeast(0L)),
                        totalLength = len,
                    ) { runCatching { ch.disconnect() } }
                } catch (t: Throwable) {
                    runCatching { opened?.disconnect() }
                    val shouldEvict = !session.isConnected || isStaleSftpError(t)
                    if (shouldEvict && sftpSessions.remove(config.id, config to session)) {
                        runCatching { session.disconnect() }
                    }
                    throw t
                }
            }
            RemoteProtocol.FTP -> {
                val client = openFtpClient(config)
                try {
                    val len = runCatching { client.getSize(abs)?.toLongOrNull() ?: -1L }.getOrDefault(-1L)
                    if (offset > 0L) client.restartOffset = offset
                    val stream = client.retrieveFileStream(abs)
                        ?: error(AppStrings.get(R.string.err_ftp_stream_failed, client.replyCode))
                    RemoteInputStreamHandle(
                        rawStream = stream,
                        totalLength = len,
                        onEof = {
                            if (transfer) {
                                stream.close()
                                check(client.completePendingCommand()) {
                                    AppStrings.get(R.string.err_ftp_download_incomplete)
                                }
                            }
                        },
                    ) { disconnectFtpQuietly(client) }
                } catch (t: Throwable) {
                    disconnectFtpQuietly(client)
                    throw t
                }
            }
            else -> unsupported(config.protocol)
        }
    }

    override suspend fun upload(
        config: SmbConnectionConfig,
        remotePath: String,
        size: Long,
        write: (OutputStream) -> Unit,
    ): Result<Unit> = remoteIo {
        val path = resolveRemotePath(config, remotePath)
        when (config.protocol) {
            RemoteProtocol.FTP -> withFtp(config) { ftp ->
                requireUnusedFtpPath(ftp, path)
                val stream = ftp.storeFileStream(path)
                    ?: error(AppStrings.get(R.string.err_write_failed_code, ftp.replyCode))
                stream.use(write)
                check(ftp.completePendingCommand()) {
                    AppStrings.get(R.string.err_write_failed_code, ftp.replyCode)
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                requireUnusedSftpPath(ch, path)
                ch.put(literalSftpPath(path)).use(write)
            }
            else -> unsupported(config.protocol)
        }
    }

    override suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit> = remoteIo {
        val cfg = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
        val abs = resolveRemotePath(cfg, remotePath)
        val bytes = content.toByteArray(Charsets.UTF_8)
        when (cfg.protocol) {
            RemoteProtocol.FTP -> withFtp(cfg) { ftp ->
                ByteArrayInputStream(bytes).use {
                    check(ftp.storeFile(abs, it)) {
                        AppStrings.get(R.string.err_write_failed_code, ftp.replyCode)
                    }
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(cfg) { ch ->
                ByteArrayInputStream(bytes).use { ch.put(it, literalSftpPath(abs)) }
            }
            else -> unsupported(cfg.protocol)
        }
    }

    override suspend fun downloadToLocal(
        config: SmbConnectionConfig,
        remotePath: String,
        destFile: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Result<File> = remoteIo {
        val abs = resolveRemotePath(config, remotePath)
        destFile.parentFile?.mkdirs()
        val progress: (Long) -> Unit = { n ->
            if (isCancelled()) throw CancellationException()
            onBytes(n)
        }
        when (config.protocol) {
            RemoteProtocol.FTP -> withFtp(config) { ftp ->
                val stream = ftp.retrieveFileStream(abs)
                    ?: error(AppStrings.get(R.string.err_download_failed_code, ftp.replyCode))
                var ok = false
                try {
                    stream.use { RemoteProtocolCommon.copyStreamToFile(it, destFile, progress) }
                    if (isCancelled()) throw CancellationException()
                    check(ftp.completePendingCommand()) {
                        AppStrings.get(R.string.err_ftp_download_incomplete)
                    }
                    ok = true
                } finally {
                    if (!ok) {
                        runCatching { stream.close() }
                        disconnectFtpQuietly(ftp)
                        ftpClients.remove(config.id)
                    }
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                ch.get(literalSftpPath(abs)).use {
                    RemoteProtocolCommon.copyStreamToFile(it, destFile, progress)
                }
            }
            else -> unsupported(config.protocol)
        }
        if (isCancelled()) throw CancellationException()
        destFile
    }

    override suspend fun createFolder(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = remoteIo {
        require(validLeaf(name)) { AppStrings.get(R.string.err_invalid_filename) }
        val abs = resolveRemotePath(config, SmbPathUtils.childPath(parentRelativePath, name))
        when (config.protocol) {
            RemoteProtocol.FTP -> withFtp(config) {
                check(it.makeDirectory(abs)) {
                    AppStrings.get(R.string.err_mkdir_failed_code, it.replyCode)
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(config) { it.mkdir(abs) }
            else -> unsupported(config.protocol)
        }
    }

    override suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = remoteIo {
        require(validLeaf(name)) { AppStrings.get(R.string.err_invalid_filename) }
        val abs = resolveRemotePath(config, SmbPathUtils.childPath(parentRelativePath, name))
        when (config.protocol) {
            RemoteProtocol.FTP -> withFtp(config) { ftp ->
                requireUnusedFtpPath(ftp, abs)
                ByteArrayInputStream(ByteArray(0)).use {
                    check(ftp.storeFile(abs, it)) {
                        AppStrings.get(R.string.err_mkfile_failed_code, ftp.replyCode)
                    }
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                requireUnusedSftpPath(ch, abs)
                ByteArrayInputStream(ByteArray(0)).use { ch.put(it, literalSftpPath(abs)) }
            }
            else -> unsupported(config.protocol)
        }
    }

    override suspend fun move(
        config: SmbConnectionConfig,
        relativePath: String,
        destinationPath: String,
        isDirectory: Boolean,
    ): Result<Unit> = remoteIo {
        val src = resolveRemotePath(config, relativePath)
        val dst = resolveRemotePath(config, destinationPath)
        when (config.protocol) {
            RemoteProtocol.FTP -> withFtp(config) { ftp ->
                requireUnusedFtpPath(ftp, dst)
                check(ftp.rename(src, dst)) {
                    AppStrings.get(R.string.err_rename_failed_code, ftp.replyCode)
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                requireUnusedSftpPath(ch, dst)
                ch.rename(literalSftpPath(src), literalSftpPath(dst))
            }
            else -> unsupported(config.protocol)
        }
    }

    override suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
        recursive: Boolean,
    ): Result<Unit> = remoteIo {
        val abs = resolveRemotePath(config, relativePath)
        when (config.protocol) {
            RemoteProtocol.FTP -> withFtp(config) { ftp ->
                when {
                    isDirectory && recursive -> deleteFtpRecursive(ftp, abs)
                    isDirectory -> check(ftp.removeDirectory(abs)) {
                        AppStrings.get(R.string.err_delete_failed_code, ftp.replyCode)
                    }
                    else -> check(ftp.deleteFile(abs)) {
                        AppStrings.get(R.string.err_delete_failed_code, ftp.replyCode)
                    }
                }
            }
            RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                when {
                    isDirectory && recursive -> deleteSftpRecursive(ch, abs)
                    isDirectory -> ch.rmdir(literalSftpPath(abs))
                    else -> ch.rm(literalSftpPath(abs))
                }
            }
            else -> unsupported(config.protocol)
        }
    }

    private fun deleteFtpRecursive(ftp: FTPClient, path: String) {
        for (child in listFtp(ftp, path)) {
            if (child.name == "." || child.name == "..") continue
            require(validLeaf(child.name))
            val cp = if (path == "/") "/${child.name}" else "$path/${child.name}"
            if (child.isDirectory && !child.isSymbolicLink) {
                deleteFtpRecursive(ftp, cp)
            } else {
                check(ftp.deleteFile(cp)) {
                    AppStrings.get(R.string.err_delete_failed_code, ftp.replyCode)
                }
            }
        }
        check(ftp.removeDirectory(path)) {
            AppStrings.get(R.string.err_rmdir_failed_code, ftp.replyCode)
        }
    }

    private fun deleteSftpRecursive(ch: ChannelSftp, path: String) {
        val lp = literalSftpPath(path)
        if (ch.lstat(lp).isLink) {
            ch.rm(lp)
            return
        }
        @Suppress("UNCHECKED_CAST")
        for (child in ch.ls(lp) as Vector<ChannelSftp.LsEntry>) {
            if (child.filename == "." || child.filename == "..") continue
            require(validLeaf(child.filename))
            val cp = if (path == "/") "/${child.filename}" else "$path/${child.filename}"
            if (child.attrs.isDir && !child.attrs.isLink) {
                deleteSftpRecursive(ch, cp)
            } else {
                ch.rm(literalSftpPath(cp))
            }
        }
        ch.rmdir(lp)
    }
}
