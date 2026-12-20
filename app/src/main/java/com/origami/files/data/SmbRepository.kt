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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SmbRepository {
    private val client: SMBClient by lazy {
        val config = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build()
        SMBClient(config)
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
        }
    }

    suspend fun listDirectory(
        config: SmbConnectionConfig,
        remotePath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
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
                        smbConnectionId = config.id,
                        smbRelativePath = relPath,
                    )
                }
            sortItems(items, sortField, sortAscending)
        }
    }

    /**
     * Reads a remote SMB file directly into RAM (zero local disk download).
     */
    suspend fun readFileBytesInMemory(
        connectionId: String,
        remotePath: String,
        maxBytes: Int = 64 * 1024 * 1024,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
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
                    val buf = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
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

    private fun sortItems(
        items: List<FileItem>,
        field: SortField,
        ascending: Boolean,
    ): List<FileItem> {
        val comparator = compareBy<FileItem> { !it.isDirectory }.then(
            when (field) {
                SortField.NAME -> if (ascending) compareBy(String.CASE_INSENSITIVE_ORDER) { it.name } else compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.name }
                SortField.DATE -> if (ascending) compareBy { it.lastModifiedMs } else compareByDescending { it.lastModifiedMs }
                SortField.SIZE -> if (ascending) compareBy { it.sizeBytes } else compareByDescending { it.sizeBytes }
                SortField.TYPE -> if (ascending) compareBy({ it.extension }, { it.name.lowercase() }) else compareByDescending<FileItem> { it.extension }.thenBy { it.name.lowercase() }
            },
        )
        return items.sortedWith(comparator)
    }
}
