package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Shared helpers across SMB, WebDAV, FTP, and SFTP repositories to eliminate duplicated
 * item construction, sorting, buffered downloads, and image header/body probing.
 */
internal object RemoteProtocolCommon {
    const val THUMB_HEADER_BYTES = 16 * 1024
    const val THUMB_MAX_BYTES = 256 * 1024
    const val TRANSFER_BUFFER_BYTES = 256 * 1024

    fun toRemoteFileItem(
        config: SmbConnectionConfig,
        relativePath: String,
        name: String,
        isDirectory: Boolean,
        sizeBytes: Long,
        lastModifiedMs: Long,
        isSymbolicLink: Boolean = false,
    ): FileItem {
        val cleanName = name.trim()
        val mime = if (isDirectory) null else StorageRepository.guessCanonicalMimeType(cleanName)
        return FileItem(
            path = SmbPathUtils.displayUri(config.protocol, config.id, relativePath),
            name = cleanName,
            isDirectory = isDirectory,
            sizeBytes = if (isDirectory) 0L else sizeBytes.coerceAtLeast(0L),
            lastModifiedMs = lastModifiedMs.coerceAtLeast(0L),
            category = FileCategory.fromFileName(cleanName, isDirectory),
            mimeType = mime,
            isRemoteSmb = true,
            smbConnectionId = config.id,
            smbRelativePath = relativePath,
            remoteProtocol = config.protocol,
            remoteSource = config.cacheSource,
            isSymbolicLink = isSymbolicLink,
        )
    }

    fun sortRemoteEntries(
        entries: List<FileItem>,
        showHidden: Boolean,
        sortField: SortField,
        ascending: Boolean,
        smartNumericSort: Boolean,
    ): List<FileItem> {
        val filtered = if (showHidden) entries else entries.filterNot { it.name.startsWith(".") }
        return FileSorter.sort(filtered, sortField, ascending, smartNumericSort).items
    }

    suspend fun copyStreamToFile(
        input: InputStream,
        dest: File,
        onBytes: ((Long) -> Unit)? = null,
        bufferSize: Int = TRANSFER_BUFFER_BYTES,
    ): Long {
        val buf = ByteArray(bufferSize)
        var total = 0L
        val ctx = currentCoroutineContext()
        BufferedOutputStream(FileOutputStream(dest), bufferSize).use { out ->
            while (true) {
                ctx.ensureActive()
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
                onBytes?.invoke(n.toLong())
            }
            out.flush()
        }
        return total
    }

    fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 32 * 1024))
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val remaining = maxBytes - total
            if (remaining <= 0) return out.toByteArray()
            val n = input.read(buf, 0, minOf(buf.size, remaining))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
