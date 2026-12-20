package com.origami.files.data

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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class SmbReadPriority {
    HIGH,
    PREFETCH,
    THUMBNAIL,
}

class SmbRepository {
    companion object {
        fun friendlySmbError(t: Throwable): String {
            val msg = t.message.orEmpty()
            return when {
                t is UnknownHostException || t.cause is UnknownHostException ->
                    "找不到主机地址，请检查 IP 或主机名"
                t is ConnectException || t.cause is ConnectException ->
                    "连接被拒绝，请确认 SMB 服务已开启且端口正确（默认 445）"
                t is SocketTimeoutException || t.cause is SocketTimeoutException ->
                    "连接超时，请确认设备与 NAS 在同一局域网"
                msg.contains("STATUS_LOGON_FAILURE", ignoreCase = true) ->
                    "用户名或密码错误"
                msg.contains("STATUS_BAD_NETWORK_NAME", ignoreCase = true) ->
                    "共享名不存在，请检查 Share 名称"
                msg.contains("STATUS_ACCESS_DENIED", ignoreCase = true) ->
                    "没有访问权限，请检查账号权限"
                msg.contains("STATUS_OBJECT_NAME_NOT_FOUND", ignoreCase = true) ->
                    "目标文件或文件夹不存在"
                msg.isNotBlank() -> msg
                else -> "SMB 连接失败"
            }
        }
    }

    private val client: SMBClient by lazy {
        val config = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withMultiProtocolNegotiate(true)
            .withReadBufferSize(1024 * 1024)
            .withWriteBufferSize(1024 * 1024)
            .withDfsEnabled(false)
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build()
        SMBClient(config)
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

    private data class ActiveSession(
        val config: SmbConnectionConfig,
        val connection: Connection,
        val session: Session,
        val share: DiskShare,
    ) {
        val isAlive: Boolean
            get() = connection.isConnected && share.isConnected

        fun closeQuietly() {
            runCatching { share.close() }
            runCatching { session.close() }
            runCatching { connection.close() }
        }
    }

    private val configRegistry = ConcurrentHashMap<String, SmbConnectionConfig>()
    private val sessions = ConcurrentHashMap<String, ActiveSession>()
    private val mutexes = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(id: String): Mutex = mutexes.computeIfAbsent(id) { Mutex() }

    fun registerConfigs(configs: List<SmbConnectionConfig>) {
        val validIds = configs.mapTo(mutableSetOf()) { it.id }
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

    private suspend fun getOrOpenShare(config: SmbConnectionConfig): DiskShare {
        val existing = sessions[config.id]
        if (existing != null && existing.isAlive && existing.config == config) {
            return existing.share
        }
        return mutexFor(config.id).withLock {
            val recheck = sessions[config.id]
            if (recheck != null && recheck.isAlive && recheck.config == config) {
                return@withLock recheck.share
            }
            recheck?.closeQuietly()
            sessions.remove(config.id)

            val connection = client.connect(config.host.trim(), config.port)
            val session = try {
                connection.authenticate(authContextFor(config))
            } catch (e: Throwable) {
                runCatching { connection.close() }
                throw e
            }
            val cleanShare = config.shareName.trim('/', '\\')
            val share = try {
                session.connectShare(cleanShare) as? DiskShare
                    ?: error("目标共享不是文件共享（DiskShare）")
            } catch (e: Throwable) {
                runCatching { session.close() }
                runCatching { connection.close() }
                throw e
            }
            val active = ActiveSession(config, connection, session, share)
            sessions[config.id] = active
            share
        }
    }

    suspend fun testConnection(config: SmbConnectionConfig): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val connection = client.connect(config.host.trim(), config.port)
            try {
                connection.authenticate(authContextFor(config)).use { session ->
                    val cleanShare = config.shareName.trim('/', '\\')
                    val share = session.connectShare(cleanShare) as? DiskShare
                        ?: error("目标共享不是文件共享（DiskShare）")
                    share.use { ds ->
                        ds.list("").count { it.fileName != "." && it.fileName != ".." }
                    }
                }
            } finally {
                runCatching { connection.close() }
            }
        }.recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
    }

    suspend fun listDirectory(
        config: SmbConnectionConfig,
        remotePath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean = true,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = SmbPathUtils.normalize(remotePath)
            val smbDir = SmbPathUtils.toSmbPath(normalized)
            val share = getOrOpenShare(config)
            val rawList = share.list(smbDir)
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
                        smbConnectionId = config.id,
                        smbRelativePath = relPath,
                    )
                }
            FileSorter.sort(items, sortField, sortAscending, smartNumericSort).items
        }.recoverCatching { throw IllegalStateException(friendlySmbError(it), it) }
    }

    suspend fun downloadToLocal(
        config: SmbConnectionConfig,
        remotePath: String,
        destFile: File,
        onBytes: (Long) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val share = getOrOpenShare(config)
            val smbPath = SmbPathUtils.toSmbPath(remotePath)
            destFile.parentFile?.mkdirs()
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
                            onBytes(read.toLong())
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
    suspend fun <T : Any> readImageThumbnailOrFull(
        connectionId: String,
        remotePath: String,
        maxHeaderBytes: Int = 64 * 1024,
        maxFullBytes: Int = 16 * 1024 * 1024,
        tryDecodeHeader: (ByteArray) -> T?,
        decodeFull: (ByteArray) -> T?,
    ): Result<T> = withContext(Dispatchers.IO) {
        withReadPriority(SmbReadPriority.THUMBNAIL) {
            runCatching {
                val config = configRegistry[connectionId] ?: error("SMB 连接配置不存在")
                val share = getOrOpenShare(config)
                val smbPath = SmbPathUtils.toSmbPath(remotePath)
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                ).use { remoteFile ->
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
                            return@runCatching headerThumb
                        }

                        // 2. Fallback: stream the rest of the file from the same open handle
                        val expectedSize = runCatching {
                            remoteFile.fileInformation.standardInformation.endOfFile
                        }.getOrDefault(0L)
                        if (expectedSize > maxFullBytes) {
                            error("缩略图原图过大（${expectedSize / (1024 * 1024)} MB）")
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
                            if (total > maxFullBytes) error("文件超过缩略图预览上限（${maxFullBytes / (1024 * 1024)} MB）")
                            out.write(buf, 0, read)
                        }
                        currentCoroutineContext().ensureActive()
                        decodeFull(out.toByteArray()) ?: error("无法解码缩略图")
                    }
                }
            }
        }
    }

    /**
     * Reads a remote SMB file directly into RAM (zero local disk download).
     */
    suspend fun readFileBytesInMemory(
        connectionId: String,
        remotePath: String,
        maxBytes: Int = 64 * 1024 * 1024,
        priority: SmbReadPriority = SmbReadPriority.HIGH,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        withReadPriority(priority) {
            runCatching {
                val config = configRegistry[connectionId] ?: error("SMB 连接配置不存在")
                val share = getOrOpenShare(config)
                val smbPath = SmbPathUtils.toSmbPath(remotePath)
                share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                ).use { remoteFile ->
                    val expectedSize = runCatching {
                        remoteFile.fileInformation.standardInformation.endOfFile
                    }.getOrDefault(0L)
                    if (expectedSize > maxBytes) {
                        error("文件超过内存预览上限（${maxBytes / (1024 * 1024)} MB）")
                    }
                    val initialCap = if (expectedSize > 0L) {
                        expectedSize.coerceAtMost(maxBytes.toLong()).toInt()
                    } else {
                        256 * 1024
                    }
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
                            if (total > maxBytes) error("文件超过内存预览上限（${maxBytes / (1024 * 1024)} MB）")
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    }
                }
            }
        }
    }

    suspend fun readTextInMemory(
        connectionId: String,
        remotePath: String,
        maxBytes: Int = 512 * 1024,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = configRegistry[connectionId] ?: error("SMB 连接配置不存在")
            val share = getOrOpenShare(config)
            val smbPath = SmbPathUtils.toSmbPath(remotePath)
            share.openFile(
                smbPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ).use { remoteFile ->
                remoteFile.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var truncated = false
                    while (out.size() < maxBytes) {
                        val toRead = minOf(buf.size, maxBytes - out.size())
                        val read = input.read(buf, 0, toRead)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        if (out.size() >= maxBytes) truncated = true
                    }
                    val text = out.toByteArray().toString(Charsets.UTF_8)
                    if (truncated) "$text\n\n…（文件超过 512KB，仅预览前段）" else text
                }
            }
        }
    }

    suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = configRegistry[connectionId] ?: error("SMB 连接配置不存在")
            val share = getOrOpenShare(config)
            val smbPath = SmbPathUtils.toSmbPath(remotePath)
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
    }

    suspend fun createFolder(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(name.isNotBlank()) { "名称不能为空" }
            val share = getOrOpenShare(config)
            val smbPath = SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parentRelativePath, name.trim()))
            share.mkdir(smbPath)
        }
    }

    suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(name.isNotBlank()) { "名称不能为空" }
            val share = getOrOpenShare(config)
            val smbPath = SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parentRelativePath, name.trim()))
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

    suspend fun rename(
        config: SmbConnectionConfig,
        oldRelativePath: String,
        newName: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(newName.isNotBlank()) { "名称不能为空" }
            val share = getOrOpenShare(config)
            val oldSmb = SmbPathUtils.toSmbPath(oldRelativePath)
            val parent = SmbPathUtils.parentPath(oldRelativePath)
            val newSmb = SmbPathUtils.toSmbPath(SmbPathUtils.childPath(parent, newName.trim()))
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
    }

    suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val share = getOrOpenShare(config)
            val smbPath = SmbPathUtils.toSmbPath(relativePath)
            if (isDirectory) {
                share.rmdir(smbPath, true)
            } else {
                share.rm(smbPath)
            }
        }
    }

    fun closeConnection(connectionId: String) {
        sessions.remove(connectionId)?.closeQuietly()
    }

    fun closeAll() {
        sessions.values.forEach { it.closeQuietly() }
        sessions.clear()
        runCatching { client.close() }
    }
}
