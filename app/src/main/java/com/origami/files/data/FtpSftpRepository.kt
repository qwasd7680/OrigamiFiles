package com.origami.files.data

import kotlinx.coroutines.launch
import com.jcraft.jsch.ChannelSftp
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Vector
import java.util.concurrent.ConcurrentHashMap

class FtpSftpRepository(context: android.content.Context) : RemoteFileRepository {
    private val trust = SftpTrust(context.applicationContext)
    val hostConfirmation = trust.confirmation

    companion object {
        fun friendlyRemoteError(t: Throwable): String {
            val msg = t.message.orEmpty()
            return when {
                t is UnknownHostException || t.cause is UnknownHostException ->
                    AppStrings.get(R.string.err_host_not_found)
                t is ConnectException || t.cause is ConnectException ->
                    AppStrings.get(R.string.err_conn_refused)
                t is SocketTimeoutException || t.cause is SocketTimeoutException ->
                    AppStrings.get(R.string.err_conn_timeout)
                msg.contains("Auth fail", ignoreCase = true) ||
                    msg.contains("530", ignoreCase = true) ||
                    msg.contains("Login incorrect", ignoreCase = true) ->
                    AppStrings.get(R.string.err_auth_failed)
                msg.contains("550", ignoreCase = true) ||
                    msg.contains("Permission denied", ignoreCase = true) ->
                    AppStrings.get(R.string.err_no_permission_or_missing)
                msg.contains("No such file", ignoreCase = true) ->
                    AppStrings.get(R.string.err_target_missing)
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

        private fun checkFtpArgument(value: String) {
            require(value.none { it == '\r' || it == '\n' || it == '\u0000' }) {
                AppStrings.get(R.string.err_invalid_filename)
            }
        }

        fun resolveRemotePath(config: SmbConnectionConfig, relativePath: String): String {
            checkFtpArgument(relativePath)
            checkFtpArgument(config.shareName)
            val base = SmbPathUtils.normalize(config.shareName)
            val rel = SmbPathUtils.normalize(relativePath)
            val combined = listOf(base, rel).filter { it.isNotEmpty() }.joinToString("/")
            return if (combined.isEmpty()) "/" else "/$combined"
        }
    }

    private val configRegistry = ConcurrentHashMap<String, SmbConnectionConfig>()
    private val ftpClients = ConcurrentHashMap<String, Pair<SmbConnectionConfig, FTPClient>>()
    private val sftpSessions = ConcurrentHashMap<String, Pair<SmbConnectionConfig, Session>>()
    private val connectionMutexes = ConcurrentHashMap<String, Mutex>()

    private val readGate = RemoteReadGate()

    private fun mutexFor(id: String): Mutex = connectionMutexes.computeIfAbsent(id) { Mutex() }

    fun registerConfigs(configs: List<SmbConnectionConfig>) {
        val remoteFiles = configs.filter { it.protocol == RemoteProtocol.FTP || it.protocol == RemoteProtocol.SFTP }
        val remoteIds = remoteFiles.mapTo(mutableSetOf()) { it.id }
        val staleIds = configRegistry.keys.filterNot { it in remoteIds }
        staleIds.forEach { closeConnection(it) }
        configRegistry.keys.retainAll(remoteIds)
        remoteFiles.forEach { cfg ->
            val prev = configRegistry.put(cfg.id, cfg)
            if (prev != null && prev != cfg) {
                closeConnection(cfg.id)
            }
        }
    }

    fun getConfig(connectionId: String): SmbConnectionConfig? = configRegistry[connectionId]

    private val closeScope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

    fun resetSessions() {
        (ftpClients.keys + sftpSessions.keys).forEach(::closeConnection)
    }

    fun closeConnection(connectionId: String) {
        val ftp = ftpClients.remove(connectionId)
        val sftp = sftpSessions.remove(connectionId)
        closeScope.launch {
            mutexFor(connectionId).withLock {
                ftp?.let { disconnectFtpQuietly(it.second) }
                sftp?.let { runCatching { it.second.disconnect() } }
            }
        }
    }

    private fun disconnectFtpQuietly(client: FTPClient) {
        runCatching { client.disconnect() }
    }

    private fun listFtp(ftp: FTPClient, path: String): List<FTPFile> {
        // Some servers treat the "-a" in LIST -a /dir as a literal part of the path.
        val entries = if (ftp.hasFeature("MLST")) ftp.mlistDir(path) else ftp.listFiles(path)
        if (FTPReply.isPositiveCompletion(ftp.replyCode)) return entries.filterNotNull()
        val plain = try {
            ftp.setListHiddenFiles(false)
            ftp.listFiles(path)
        } finally {
            ftp.setListHiddenFiles(true)
        }
        check(FTPReply.isPositiveCompletion(ftp.replyCode)) { AppStrings.get(R.string.err_no_permission_or_missing) }
        return plain.filterNotNull()
    }

    private fun requireUnusedFtpPath(ftp: FTPClient, path: String) {
        val parent = path.substringBeforeLast('/').ifEmpty { "/" }
        check(listFtp(ftp, parent).none { it.name.equals(path.substringAfterLast('/'), ignoreCase = true) }) {
            AppStrings.get(R.string.err_target_name_exists)
        }
    }

    private fun requireUnusedSftpPath(ch: ChannelSftp, path: String) {
        try {
            ch.lstat(literalSftpPath(path))
        } catch (e: com.jcraft.jsch.SftpException) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return
            throw e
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
            bufferSize = 256 * 1024
        }
        try {
            client.connect(config.host.trim(), config.port)
            val reply = client.replyCode
            if (!FTPReply.isPositiveCompletion(reply)) {
                error(AppStrings.get(R.string.err_ftp_rejected, reply))
            }
            val user = if (config.anonymous) "anonymous" else config.username.ifBlank { "anonymous" }
            val pass = if (config.anonymous) "anonymous@origami" else config.password
            checkFtpArgument(user)
            checkFtpArgument(pass)
            if (!client.login(user, pass)) {
                error(AppStrings.get(R.string.err_auth_failed_530))
            }
            client.soTimeout = 25_000
            if (config.passiveMode) client.enterLocalPassiveMode() else client.enterLocalActiveMode()
            client.setFileType(FTP.BINARY_FILE_TYPE)
            return client
        } catch (t: Throwable) {
            disconnectFtpQuietly(client)
            throw t
        }
    }

    private suspend fun <T> withFtp(
        config: SmbConnectionConfig,
        block: suspend (FTPClient) -> T,
    ): T = mutexFor(config.id).withLock {
        val existing = ftpClients[config.id]
        val client = if (existing != null && existing.first == config && existing.second.isConnected) {
            val alive = runCatching { existing.second.sendNoOp() }.getOrDefault(false)
            if (alive) {
                existing.second
            } else {
                disconnectFtpQuietly(existing.second)
                ftpClients.remove(config.id)
                openFtpClient(config).also { ftpClients[config.id] = config to it }
            }
        } else {
            existing?.second?.let { disconnectFtpQuietly(it) }
            openFtpClient(config).also { ftpClients[config.id] = config to it }
        }
        try {
            block(client)
        } catch (t: Throwable) {
            // Reset FTP control channel on any failure/cancellation so it never falls out of sync
            disconnectFtpQuietly(client)
            ftpClients.remove(config.id)
            throw t
        }
    }

    private suspend fun openSftpSession(config: SmbConnectionConfig): Session {
        val host = config.host.trim().removeSurrounding("[", "]")
        val endpoint = "[${host.lowercase()}]:${config.port}"
        var expected = trust.known(endpoint)
        repeat(2) { attempt ->
            val keys = PinnedHostKeys(expected)
            val jsch = JSch().apply { setHostKeyRepository(keys) }
            val session = jsch.getSession(config.username.trim(), host, config.port)
            session.setPassword(config.password)
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "password,keyboard-interactive,publickey")
            session.serverAliveInterval = 30_000
            try {
                session.connect(12_000)
                return session
            } catch (e: Exception) {
                session.disconnect()
                currentCoroutineContext().ensureActive()
                val fingerprint = keys.observed
                if (attempt != 0 || fingerprint == null || fingerprint == expected) throw e
                // Strict verification rejected this handshake before authentication.
                trust.confirm(endpoint, expected, fingerprint)
                expected = fingerprint
            }
        }
        error(AppStrings.get(R.string.err_host_fingerprint_failed))
    }

    private suspend fun getOrOpenSftpSession(config: SmbConnectionConfig): Session {
        val existing = sftpSessions[config.id]
        if (existing != null && existing.first == config && existing.second.isConnected) {
            return existing.second
        }
        return mutexFor(config.id).withLock {
            val recheck = sftpSessions[config.id]
            if (recheck != null && recheck.first == config && recheck.second.isConnected) {
                return@withLock recheck.second
            }
            recheck?.second?.let { runCatching { it.disconnect() } }
            sftpSessions.remove(config.id)
            val created = openSftpSession(config)
            sftpSessions[config.id] = config to created
            created
        }
    }

    private fun isStaleSftpError(t: Throwable): Boolean {
        val chain = generateSequence(t) { it.cause }.toList()
        if (chain.any { it is kotlinx.coroutines.CancellationException }) return false
        return chain.any { e ->
            val msg = e.message.orEmpty()
            e is java.net.SocketException ||
                msg.contains("Broken pipe", ignoreCase = true) ||
                msg.contains("Connection reset", ignoreCase = true) ||
                msg.contains("session is down", ignoreCase = true) ||
                msg.contains("channel is not opened", ignoreCase = true) ||
                msg.contains("Socket closed", ignoreCase = true) ||
                msg.contains("Pipe closed", ignoreCase = true)
        }
    }

    private suspend fun <T> withSftpChannel(
        config: SmbConnectionConfig,
        block: suspend (ChannelSftp) -> T,
    ): T {
        var captured: Session? = null
        suspend fun runOnce(): Pair<Session, T> {
            val session = getOrOpenSftpSession(config)
            captured = session
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(10_000)
                return session to block(channel)
            } finally {
                runCatching { channel.disconnect() }
            }
        }

        return try {
            runOnce().second
        } catch (t: Throwable) {
            if (captured == null || !isStaleSftpError(t)) throw t
            captured?.let { session ->
                if (sftpSessions.remove(config.id, config to session)) runCatching { session.disconnect() }
            }
            runOnce().second
        }
    }

    override suspend fun testConnection(config: SmbConnectionConfig): Result<Int> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val basePath = resolveRemotePath(config, "")
            when (config.protocol) {
                RemoteProtocol.FTP -> {
                    val client = openFtpClient(config)
                    try {
                        listFtp(client, basePath).count { it.name != "." && it.name != ".." }
                    } finally {
                        disconnectFtpQuietly(client)
                    }
                }
                RemoteProtocol.SFTP -> {
                    val session = openSftpSession(config)
                    try {
                        val channel = session.openChannel("sftp") as ChannelSftp
                        try {
                            channel.connect(10_000)
                            @Suppress("UNCHECKED_CAST")
                            val entries = channel.ls(literalSftpPath(basePath)) as Vector<ChannelSftp.LsEntry>
                            entries.count { it.filename != "." && it.filename != ".." }
                        } finally {
                            runCatching { channel.disconnect() }
                        }
                    } finally {
                        runCatching { session.disconnect() }
                    }
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    override suspend fun listDirectory(
        config: SmbConnectionConfig,
        remotePath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val normalized = SmbPathUtils.normalize(remotePath)
            val absPath = resolveRemotePath(config, normalized)
            val items = when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    listFtp(ftp, absPath)
                        .filter { info ->
                            validLeaf(info.name) && (showHidden || !info.name.startsWith("."))
                        }
                        .map { info ->
                            val name = info.name
                            val isDir = info.isDirectory
                            val relPath = SmbPathUtils.childPath(normalized, name)
                            FileItem(
                                path = SmbPathUtils.displayUri(RemoteProtocol.FTP, config.id, relPath),
                                name = name,
                                isDirectory = isDir,
                                sizeBytes = if (isDir) 0L else info.size.coerceAtLeast(0L),
                                lastModifiedMs = info.timestamp?.timeInMillis?.coerceAtLeast(0L) ?: 0L,
                                category = FileCategory.fromFileName(name, isDir),
                                isRemoteSmb = true,
                                isSymbolicLink = info.isSymbolicLink,
                                remoteProtocol = RemoteProtocol.FTP,
                                remoteSource = config.cacheSource,
                                smbConnectionId = config.id,
                                smbRelativePath = relPath,
                            )
                        }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                    @Suppress("UNCHECKED_CAST")
                    val entries = ch.ls(literalSftpPath(absPath)) as Vector<ChannelSftp.LsEntry>
                    entries
                        .filter { entry ->
                            validLeaf(entry.filename) &&
                                entry.filename != ".." &&
                                (showHidden || !entry.filename.startsWith("."))
                        }
                        .map { entry ->
                            val name = entry.filename
                            val isDir = entry.attrs.isDir && !entry.attrs.isLink
                            val relPath = SmbPathUtils.childPath(normalized, name)
                            FileItem(
                                path = SmbPathUtils.displayUri(RemoteProtocol.SFTP, config.id, relPath),
                                name = name,
                                isDirectory = isDir,
                                sizeBytes = if (isDir) 0L else entry.attrs.size.coerceAtLeast(0L),
                                lastModifiedMs = (entry.attrs.mTime.toLong() * 1000L).coerceAtLeast(0L),
                                category = FileCategory.fromFileName(name, isDir),
                                isRemoteSmb = true,
                                isSymbolicLink = entry.attrs.isLink,
                                remoteProtocol = RemoteProtocol.SFTP,
                                remoteSource = config.cacheSource,
                                smbConnectionId = config.id,
                                smbRelativePath = relPath,
                            )
                        }
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
            FileSorter.sort(items, sortField, sortAscending, smartNumericSort).items
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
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
                val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val absPath = resolveRemotePath(config, remotePath)
                when (config.protocol) {
                    RemoteProtocol.FTP -> withFtp(config) { ftp ->
                        val stream = ftp.retrieveFileStream(absPath)
                            ?: error(AppStrings.get(R.string.err_ftp_open_failed, ftp.replyCode))
                        var finishedCleanly = false
                        try {
                            val headerOut = ByteArrayOutputStream(maxHeaderBytes)
                            val headerBuf = ByteArray(16 * 1024)
                            while (headerOut.size() < maxHeaderBytes) {
                                currentCoroutineContext().ensureActive()
                                val toRead = minOf(headerBuf.size, maxHeaderBytes - headerOut.size())
                                val read = stream.read(headerBuf, 0, toRead)
                                if (read <= 0) break
                                headerOut.write(headerBuf, 0, read)
                            }
                            val headerBytes = headerOut.toByteArray()
                            currentCoroutineContext().ensureActive()
                            val headerThumb = tryDecodeHeader(headerBytes)
                            if (headerThumb != null) {
                                stream.close()
                                // A short read can leave more than one pending FTP reply.
                                ftpClients.remove(config.id)
                                disconnectFtpQuietly(ftp)
                                finishedCleanly = true
                                return@withFtp headerThumb
                            }

                            val out = ByteArrayOutputStream(maxOf(headerBytes.size, 256 * 1024))
                            out.write(headerBytes)
                            val buf = ByteArray(256 * 1024)
                            var total = headerBytes.size
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = stream.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > maxFullBytes) {
                                    error(AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024)))
                                }
                                out.write(buf, 0, read)
                            }
                            stream.close()
                            if (!ftp.completePendingCommand()) {
                                error(AppStrings.get(R.string.err_ftp_read_incomplete))
                            }
                            finishedCleanly = true
                            currentCoroutineContext().ensureActive()
                            decodeFull(out.toByteArray()) ?: error(AppStrings.get(R.string.err_thumb_decode))
                        } finally {
                            if (!finishedCleanly) {
                                runCatching { stream.close() }
                                disconnectFtpQuietly(ftp)
                                ftpClients.remove(config.id)
                            }
                        }
                    }
                    RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                        ch.get(literalSftpPath(absPath)).use { input ->
                            val headerOut = ByteArrayOutputStream(maxHeaderBytes)
                            val headerBuf = ByteArray(16 * 1024)
                            while (headerOut.size() < maxHeaderBytes) {
                                currentCoroutineContext().ensureActive()
                                val toRead = minOf(headerBuf.size, maxHeaderBytes - headerOut.size())
                                val read = input.read(headerBuf, 0, toRead)
                                if (read <= 0) break
                                headerOut.write(headerBuf, 0, read)
                            }
                            val headerBytes = headerOut.toByteArray()
                            currentCoroutineContext().ensureActive()
                            val headerThumb = tryDecodeHeader(headerBytes)
                            if (headerThumb != null) {
                                return@withSftpChannel headerThumb
                            }

                            val out = ByteArrayOutputStream(maxOf(headerBytes.size, 256 * 1024))
                            out.write(headerBytes)
                            val buf = ByteArray(256 * 1024)
                            var total = headerBytes.size
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                readGate.awaitIdle()
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > maxFullBytes) {
                                    error(AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024)))
                                }
                                out.write(buf, 0, read)
                            }
                            currentCoroutineContext().ensureActive()
                            decodeFull(out.toByteArray()) ?: error(AppStrings.get(R.string.err_thumb_decode))
                        }
                    }
                    RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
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
                val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val absPath = resolveRemotePath(config, remotePath)
                when (config.protocol) {
                    RemoteProtocol.FTP -> withFtp(config) { ftp ->
                        val stream = ftp.retrieveFileStream(absPath)
                            ?: error(AppStrings.get(R.string.err_ftp_open_failed, ftp.replyCode))
                        var finishedCleanly = false
                        try {
                            val out = ByteArrayOutputStream(256 * 1024)
                            val buf = ByteArray(256 * 1024)
                            var total = 0
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = stream.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > maxBytes) error(AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong())))
                                out.write(buf, 0, read)
                            }
                            stream.close()
                            if (!ftp.completePendingCommand()) error(AppStrings.get(R.string.err_ftp_read_incomplete))
                            finishedCleanly = true
                            out.toByteArray()
                        } finally {
                            if (!finishedCleanly) {
                                runCatching { stream.close() }
                                disconnectFtpQuietly(ftp)
                                ftpClients.remove(config.id)
                            }
                        }
                    }
                    RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                        val expectedSize = runCatching { ch.stat(literalSftpPath(absPath)).size }.getOrDefault(0L)
                        if (expectedSize > maxBytes) {
                            error(AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong())))
                        }
                        val cap = if (expectedSize > 0L) expectedSize.toInt() else 256 * 1024
                        ch.get(literalSftpPath(absPath)).use { input ->
                            val out = ByteArrayOutputStream(cap)
                            val buf = ByteArray(256 * 1024)
                            var total = 0
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                if (priority != SmbReadPriority.HIGH) readGate.awaitIdle()
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > maxBytes) error(AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong())))
                                out.write(buf, 0, read)
                            }
                            out.toByteArray()
                        }
                    }
                    RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
                }
            }
        }
    }

    class RemoteInputStreamHandle(
        rawStream: java.io.InputStream,
        override val totalLength: Long,
        private var onEof: (() -> Unit)? = null,
        private val onClose: () -> Unit,
    ) : RemoteStream {
        private val inputStream = java.io.BufferedInputStream(rawStream, 256 * 1024)

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = inputStream.read(buffer, offset, length)
            if (count < 0) {
                onEof?.invoke()
                onEof = null
            }
            return count
        }

        override fun close() {
            runCatching { inputStream.close() }
            runCatching { onClose() }
        }
    }

    /**
     * Opens a blocking stream starting at [offset] for Media3 DataSource (called on ExoPlayer loader thread).
     */
    override fun openBlockingStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
    ): RemoteInputStreamHandle {
        val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
        return openStream(config, remotePath, offset)
    }

    override fun openTransferStream(config: SmbConnectionConfig, remotePath: String): RemoteStream =
        openStream(config, remotePath, 0L, transfer = true)

    private fun openStream(config: SmbConnectionConfig, remotePath: String, offset: Long, transfer: Boolean = false): RemoteInputStreamHandle {
        val absPath = resolveRemotePath(config, remotePath)
        return when (config.protocol) {
            RemoteProtocol.SFTP -> {
                val session = runBlocking { getOrOpenSftpSession(config) }
                var opened: ChannelSftp? = null
                try {
                    val channel = session.openChannel("sftp") as ChannelSftp
                    opened = channel
                    channel.connect(10_000)
                    val totalLength = runCatching { channel.stat(literalSftpPath(absPath)).size }.getOrDefault(-1L)
                    val input = channel.get(literalSftpPath(absPath), null, offset.coerceAtLeast(0L))
                    RemoteInputStreamHandle(input, totalLength) {
                        runCatching { channel.disconnect() }
                    }
                } catch (t: Throwable) {
                    runCatching { opened?.disconnect() }
                    if (!session.isConnected || isStaleSftpError(t)) {
                        if (sftpSessions.remove(config.id, config to session)) runCatching { session.disconnect() }
                    }
                    throw t
                }
            }
            RemoteProtocol.FTP -> {
                // Dedicated FTP connection so streaming playback never blocks directory browsing
                val client = openFtpClient(config)
                try {
                    val totalLength = runCatching { client.getSize(absPath)?.toLongOrNull() ?: -1L }.getOrDefault(-1L)
                    if (offset > 0L) {
                        client.restartOffset = offset
                    }
                    val stream = client.retrieveFileStream(absPath)
                        ?: error(AppStrings.get(R.string.err_ftp_stream_failed, client.replyCode))
                    RemoteInputStreamHandle(stream, totalLength, onEof = {
                        if (transfer) {
                            stream.close()
                            check(client.completePendingCommand()) { AppStrings.get(R.string.err_ftp_download_incomplete) }
                        }
                    }) {
                        disconnectFtpQuietly(client)
                    }
                } catch (t: Throwable) {
                    disconnectFtpQuietly(client)
                    throw t
                }
            }
            RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
            RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
        }
    }

    override suspend fun upload(
        config: SmbConnectionConfig,
        remotePath: String,
        size: Long,
        write: (java.io.OutputStream) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val path = resolveRemotePath(config, remotePath)
            when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    requireUnusedFtpPath(ftp, path)
                    val stream = ftp.storeFileStream(path)
                        ?: error(AppStrings.get(R.string.err_write_failed_code, ftp.replyCode))
                    stream.use(write)
                    check(ftp.completePendingCommand()) { AppStrings.get(R.string.err_write_failed_code, ftp.replyCode) }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                    requireUnusedSftpPath(ch, path)
                    ch.put(literalSftpPath(path)).use(write)
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    override suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
            val absPath = resolveRemotePath(config, remotePath)
            val bytes = content.toByteArray(Charsets.UTF_8)
            when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    ByteArrayInputStream(bytes).use { input ->
                        check(ftp.storeFile(absPath, input)) { AppStrings.get(R.string.err_write_failed_code, ftp.replyCode) }
                    }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                    ByteArrayInputStream(bytes).use { input ->
                        ch.put(input, literalSftpPath(absPath))
                    }
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    override suspend fun downloadToLocal(
        config: SmbConnectionConfig,
        remotePath: String,
        destFile: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val absPath = resolveRemotePath(config, remotePath)
            destFile.parentFile?.mkdirs()
            when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    val stream = ftp.retrieveFileStream(absPath)
                        ?: error(AppStrings.get(R.string.err_download_failed_code, ftp.replyCode))
                    var finishedCleanly = false
                    try {
                        stream.use { input ->
                            BufferedOutputStream(FileOutputStream(destFile)).use { output ->
                                val buf = ByteArray(256 * 1024)
                                while (!isCancelled()) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    onBytes(read.toLong())
                                }
                            }
                        }
                        if (isCancelled()) {
                            // A short read can leave more than one pending FTP reply.
                            ftpClients.remove(config.id)
                            disconnectFtpQuietly(ftp)
                            finishedCleanly = true
                        } else {
                            check(ftp.completePendingCommand()) { AppStrings.get(R.string.err_ftp_download_incomplete) }
                            finishedCleanly = true
                        }
                    } finally {
                        if (!finishedCleanly) {
                            runCatching { stream.close() }
                            disconnectFtpQuietly(ftp)
                            ftpClients.remove(config.id)
                        }
                    }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                    ch.get(literalSftpPath(absPath)).use { input ->
                        BufferedOutputStream(FileOutputStream(destFile)).use { output ->
                            val buf = ByteArray(256 * 1024)
                            while (!isCancelled()) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                onBytes(read.toLong())
                            }
                        }
                    }
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
            if (isCancelled()) throw kotlinx.coroutines.CancellationException()
            destFile
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    override suspend fun createFolder(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            require(name.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val absPath = resolveRemotePath(config, SmbPathUtils.childPath(parentRelativePath, name.trim()))
            when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    check(ftp.makeDirectory(absPath)) { AppStrings.get(R.string.err_mkdir_failed_code, ftp.replyCode) }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch -> ch.mkdir(absPath) }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    override suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            require(name.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val absPath = resolveRemotePath(config, SmbPathUtils.childPath(parentRelativePath, name.trim()))
            when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    requireUnusedFtpPath(ftp, absPath)
                    ByteArrayInputStream(ByteArray(0)).use { input ->
                        check(ftp.storeFile(absPath, input)) { AppStrings.get(R.string.err_mkfile_failed_code, ftp.replyCode) }
                    }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                    requireUnusedSftpPath(ch, absPath)
                    ByteArrayInputStream(ByteArray(0)).use { input ->
                        ch.put(input, literalSftpPath(absPath))
                    }
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    override suspend fun move(
        config: SmbConnectionConfig,
        relativePath: String,
        destinationPath: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val src = resolveRemotePath(config, relativePath)
            val dest = resolveRemotePath(config, destinationPath)
            when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    requireUnusedFtpPath(ftp, dest)
                    check(ftp.rename(src, dest)) { AppStrings.get(R.string.err_rename_failed_code, ftp.replyCode) }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                    requireUnusedSftpPath(ch, dest)
                    ch.rename(literalSftpPath(src), literalSftpPath(dest))
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    override suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
        recursive: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val absPath = resolveRemotePath(config, relativePath)
            when (config.protocol) {
                RemoteProtocol.FTP -> withFtp(config) { ftp ->
                    if (isDirectory) {
                        if (recursive) deleteFtpRecursive(ftp, absPath)
                        else check(ftp.removeDirectory(absPath)) { AppStrings.get(R.string.err_delete_failed_code, ftp.replyCode) }
                    } else {
                        check(ftp.deleteFile(absPath)) { AppStrings.get(R.string.err_delete_failed_code, ftp.replyCode) }
                    }
                }
                RemoteProtocol.SFTP -> withSftpChannel(config) { ch ->
                    if (isDirectory) {
                        if (recursive) deleteSftpRecursive(ch, absPath)
                        else ch.rmdir(literalSftpPath(absPath))
                    } else {
                        ch.rm(literalSftpPath(absPath))
                    }
                }
                RemoteProtocol.SMB -> error(AppStrings.get(R.string.err_use_smb_repo))
                RemoteProtocol.WEBDAV -> error(AppStrings.get(R.string.err_use_webdav_repo))
            }
        }.recoverCatching { throw IllegalStateException(friendlyRemoteError(it), it) }
    }

    private fun deleteFtpRecursive(ftp: FTPClient, path: String) {
        for (child in listFtp(ftp, path)) {
            if (child.name == "." || child.name == "..") continue
            val childPath = if (path == "/") "/${child.name}" else "$path/${child.name}"
            require(validLeaf(child.name))
            if (child.isDirectory && !child.isSymbolicLink) deleteFtpRecursive(ftp, childPath)
            else check(ftp.deleteFile(childPath)) { AppStrings.get(R.string.err_delete_failed_code, ftp.replyCode) }
        }
        check(ftp.removeDirectory(path)) { AppStrings.get(R.string.err_rmdir_failed_code, ftp.replyCode) }
    }

    private fun deleteSftpRecursive(ch: ChannelSftp, path: String) {
        if (ch.lstat(literalSftpPath(path)).isLink) {
            ch.rm(literalSftpPath(path))
            return
        }
        @Suppress("UNCHECKED_CAST")
        val children = ch.ls(literalSftpPath(path)) as Vector<ChannelSftp.LsEntry>
        for (child in children) {
            if (child.filename == "." || child.filename == "..") continue
            val childPath = if (path == "/") "/${child.filename}" else "$path/${child.filename}"
            require(validLeaf(child.filename))
            if (child.attrs.isDir && !child.attrs.isLink) deleteSftpRecursive(ch, childPath)
            else ch.rm(literalSftpPath(childPath))
        }
        ch.rmdir(literalSftpPath(path))
    }
}
