package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Serializes loads of the same version and never publishes an incomplete preview. */
class PreviewCache(
    private val root: File,
    private val maxBytes: Long = 200L * 1024 * 1024,
) {
    private val locks = Array(32) { Mutex() }
    private val maintenance = Mutex()

    fun target(source: String, path: String, name: String, size: Long, modified: Long): File {
        val key = "${source.length}:$source${path.length}:$path:$size:$modified"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val token = digest.take(16).joinToString("") { "%02x".format(it) }
        return File(File(root, token), name.takeIf(::validLeaf) ?: "preview")
    }

    private fun lock(file: File) = locks[file.hashCode().and(Int.MAX_VALUE) % locks.size]

    suspend fun find(file: File, size: Long): File? = withContext(Dispatchers.IO) {
        lock(file).withLock { lookup(file, size) }
    }

    private fun lookup(file: File, size: Long): File? {
        if (!file.isFile || (size > 0L && file.length() != size)) return null
        file.setLastModified(System.currentTimeMillis())
        return file
    }

    suspend fun load(
        destination: File,
        size: Long,
        protect: File? = null,
        write: suspend (File) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val result = lock(destination).withLock {
            lookup(destination, size)?.let { return@withLock it }
            StagedOutput(destination).use { stage ->
                write(stage.file)
                currentCoroutineContext().ensureActive()
                check(stage.file.isFile && (size <= 0 || stage.file.length() == size)) { AppStrings.get(R.string.err_preview_incomplete_write) }
                if (destination.exists()) check(destination.delete()) { AppStrings.get(R.string.err_preview_cache_update) }
                stage.publish()
            }
        }
        try {
            trim(setOfNotNull(result, protect))
        } catch (_: SecurityException) {
            // Cleanup must not prevent a successfully cached file from opening.
        }
        result
    }

    suspend fun trim(protected: Set<File> = emptySet()) = withContext(Dispatchers.IO) {
        maintenance.withLock {
            val files = root.walkTopDown().onEnter { !it.name.startsWith(".origami-") }
                .filter { it.isFile }.toList()
            var total = files.sumOf { it.length() }
            if (total <= maxBytes) return@withLock
            for (file in files.sortedBy { it.lastModified() }) {
                currentCoroutineContext().ensureActive()
                if (file in protected) continue
                val guard = lock(file)
                if (!guard.tryLock()) continue
                try {
                    val length = file.length()
                    if (file.delete()) {
                        total -= length
                        file.parentFile?.takeIf { it != root }?.delete()
                    }
                } finally {
                    guard.unlock()
                }
                if (total <= maxBytes) break
            }
        }
    }
}
