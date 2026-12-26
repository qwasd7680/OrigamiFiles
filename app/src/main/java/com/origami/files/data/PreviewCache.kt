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
import java.nio.file.Files
import java.security.MessageDigest

/** Serializes loads of the same version and never publishes an incomplete preview. */
class PreviewCache(
    private val root: File,
    private val maxBytes: Long = 200L * 1024 * 1024,
) {
    private val locks = Array(32) { Mutex() }
    private val maintenance = Mutex()

    fun contains(file: File): Boolean = file.absoluteFile.toPath().normalize()
        .startsWith(root.absoluteFile.toPath().normalize())

    fun target(source: String, path: String, name: String, size: Long, modified: Long): File {
        val key = "${source.length}:$source${path.length}:$path:$size:$modified"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val token = digest.take(16).joinToString("") { "%02x".format(it) }
        return File(File(root, token), name.takeIf(::validLeaf) ?: "preview")
    }

    /** Publish the exact bytes used for both package inspection and the installer. */
    internal suspend fun stageApk(source: File): File = withContext(Dispatchers.IO) {
        val size = source.length()
        val modified = source.lastModified()
        val base = source.name.dropLast(".apk.1".length).ifEmpty { "package" }
        val name = "$base.apk"
        val digest = MessageDigest.getInstance("SHA-256")
        // Keep the in-progress copy out of trim() until its content key is known.
        StagedOutput(File(root, name)).use { pending ->
            source.inputStream().use { input ->
                pending.file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                }
            }
            check(pending.file.length() == size && source.length() == size && source.lastModified() == modified) {
                AppStrings.get(R.string.err_source_changed, source.name)
            }
            val key = digest.digest().joinToString("") { "%02x".format(it) }
            val destination = target("apk", key, name, size, 0L)
            load(destination, size, protect = source) { temp ->
                Files.move(pending.file.toPath(), temp.toPath())
            }
        }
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

    private val activeLock = Any()
    private val activePaths = HashMap<String, Int>()

    private fun acquireActive(file: File) {
        synchronized(activeLock) { activePaths[file.path] = (activePaths[file.path] ?: 0) + 1 }
    }

    private fun releaseActive(file: File) {
        synchronized(activeLock) {
            val left = (activePaths[file.path] ?: 1) - 1
            if (left <= 0) activePaths.remove(file.path) else activePaths[file.path] = left
        }
    }

    private fun isActive(file: File): Boolean = synchronized(activeLock) { file.path in activePaths }

    suspend fun load(
        destination: File,
        size: Long,
        protect: File? = null,
        write: suspend (File) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val result = lock(destination).withLock {
            lookup(destination, size)?.let {
                acquireActive(it)
                return@withLock it
            }
            StagedOutput(destination).use { stage ->
                write(stage.file)
                currentCoroutineContext().ensureActive()
                check(stage.file.isFile && (size <= 0 || stage.file.length() == size)) { AppStrings.get(R.string.err_preview_incomplete_write) }
                if (destination.exists()) check(destination.delete()) { AppStrings.get(R.string.err_preview_cache_update) }
                stage.publish().also(::acquireActive)
            }
        }
        try {
            trim(setOfNotNull(result, protect))
        } catch (_: SecurityException) {
            // Cleanup must not prevent a successfully cached file from opening.
        } finally {
            releaseActive(result)
        }
        result
    }

    suspend fun trim(protected: Set<File> = emptySet()) = withContext(Dispatchers.IO) {
        maintenance.withLock {
            val files = collectCachedFiles(root)
            var total = files.sumOf { it.length() }
            if (total <= maxBytes) return@withLock
            for (file in files.sortedBy { it.lastModified() }) {
                currentCoroutineContext().ensureActive()
                if (file in protected || isActive(file)) continue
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

    private fun collectCachedFiles(dir: File): List<File> {
        val out = mutableListOf<File>()
        fun visit(current: File) {
            val children = current.listFiles() ?: return
            for (child in children) {
                if (child.name.startsWith(".origami-")) continue
                if (child.isDirectory) visit(child)
                else if (child.isFile) out.add(child)
            }
        }
        visit(dir)
        return out
    }
}
