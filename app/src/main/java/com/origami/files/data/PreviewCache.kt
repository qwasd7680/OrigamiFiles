package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Serializes loads of the same version and never publishes an incomplete preview. */
class PreviewCache(private val root: File, private val maxBytes: Long = 200L * 1024 * 1024) {
    private val locks = Array(32) { Mutex() }
    private val maintenance = Mutex()
    private val activeLock = Any()
    private val activePaths = HashMap<Path, Int>()

    // A load through "dir/./file" and an eviction of "dir/file" must use the same lock and pin.
    private fun pathKey(file: File): Path = file.absoluteFile.toPath().normalize()

    private fun lock(key: Path) = locks[key.hashCode().and(Int.MAX_VALUE) % locks.size]

    fun contains(file: File): Boolean = pathKey(file).startsWith(pathKey(root))

    fun target(source: String, path: String, name: String, size: Long, modified: Long): File {
        val payload = "${source.length}:$source${path.length}:$path:$size:$modified".toByteArray()
        val token = AtomicPersistence.sha256Hex(payload).take(32)
        return File(File(root, token), name.takeIf(::validLeaf) ?: "preview")
    }

    /** Publish the exact bytes used for both package inspection and the installer. */
    internal suspend fun stageApk(source: File): File = withContext(Dispatchers.IO) {
        withPin(source) { stageApkBytes(source) }
    }

    private suspend fun stageApkBytes(source: File): File {
        val size = source.length()
        val modified = source.lastModified()
        val name = "${source.name.dropLast(".apk.1".length).ifEmpty { "package" }}.apk"
        val digest = MessageDigest.getInstance("SHA-256")
        return StagedOutput(File(root, name)).use { pending ->
            source.inputStream().use { input ->
                pending.file.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                    }
                }
            }
            check(
                pending.file.length() == size &&
                    source.length() == size &&
                    source.lastModified() == modified,
            ) {
                AppStrings.get(R.string.err_source_changed, source.name)
            }
            val key = digest.digest().joinToString("") { "%02x".format(it) }
            load(
                destination = target("apk", key, name, size, 0L),
                size = size,
            ) { Files.move(pending.file.toPath(), it.toPath()) }
        }
    }

    private fun lookup(file: File, size: Long): File? =
        if (!file.isFile || (size > 0L && file.length() != size)) {
            null
        } else {
            file.also { it.setLastModified(System.currentTimeMillis()) }
        }

    suspend fun find(file: File, size: Long): File? = withContext(Dispatchers.IO) {
        lock(pathKey(file)).withLock { lookup(file, size) }
    }

    private fun trackActive(file: File, delta: Int) = synchronized(activeLock) {
        val key = pathKey(file)
        val next = (activePaths[key] ?: 0) + delta
        if (next <= 0) activePaths.remove(key) else activePaths[key] = next
    }

    private suspend fun <T> withPin(source: File?, block: suspend () -> T): T {
        if (source == null || !contains(source)) return block()
        lock(pathKey(source)).withLock { trackActive(source, 1) }
        return try {
            block()
        } finally {
            trackActive(source, -1)
        }
    }

    internal fun isIdle(file: File): Boolean {
        val key = pathKey(file)
        return contains(file) && !lock(key).isLocked && synchronized(activeLock) { key !in activePaths }
    }

    internal suspend fun removeIfIdle(file: File, remove: () -> Boolean): Boolean =
        maintenance.withLock { evict(file, remove) }

    private fun evict(file: File, remove: () -> Boolean): Boolean {
        val key = pathKey(file)
        val guard = lock(key)
        if (!contains(file) || !guard.tryLock()) return false
        try {
            // A cache hit may have pinned this path since the directory scan.
            if (synchronized(activeLock) { key in activePaths } || !remove()) return false
            file.parentFile?.takeIf { it != root }?.delete()
            return true
        } finally {
            guard.unlock()
        }
    }

    /** Refresh a source without reliable version information, staging the new bytes before replacement. */
    suspend fun load(
        destination: File,
        size: Long,
        protect: File? = null,
        refresh: Boolean = false,
        write: suspend (File) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        withPin(protect) {
            val result = lock(pathKey(destination)).withLock {
                if (!refresh) {
                    lookup(destination, size)?.let { return@withLock it.also { f -> trackActive(f, 1) } }
                }
                StagedOutput(destination).use { stage ->
                    write(stage.file)
                    currentCoroutineContext().ensureActive()
                    check(stage.file.isFile && (size <= 0 || stage.file.length() == size)) {
                        AppStrings.get(R.string.err_preview_incomplete_write)
                    }
                    if (destination.exists()) {
                        check(destination.delete()) { AppStrings.get(R.string.err_preview_cache_update) }
                    }
                    stage.publish().also { trackActive(it, 1) }
                }
            }
            try {
                trim(setOf(result))
            } catch (_: SecurityException) {
                // Best-effort cache eviction.
            } finally {
                trackActive(result, -1)
            }
            result
        }
    }

    suspend fun trim(protected: Set<File> = emptySet()) = withContext(Dispatchers.IO) {
        maintenance.withLock {
            val files = collectFiles(root)
            var total = files.sumOf { it.length() }
            if (total <= maxBytes) return@withLock
            val protectedPaths = protected.mapTo(mutableSetOf(), ::pathKey)
            for (file in files.sortedBy { it.lastModified() }) {
                currentCoroutineContext().ensureActive()
                val key = pathKey(file)
                if (key in protectedPaths) continue
                evict(file) {
                    val len = file.length()
                    file.delete().also { if (it) total -= len }
                }
                if (total <= maxBytes) break
            }
        }
    }

    private fun collectFiles(dir: File): List<File> = buildList {
        if (Files.isSymbolicLink(dir.toPath())) return@buildList
        dir.listFiles()?.forEach { child ->
            if (child.name.startsWith(".origami-") || Files.isSymbolicLink(child.toPath())) return@forEach
            if (child.isDirectory) {
                addAll(collectFiles(child))
            } else if (child.isFile) {
                add(child)
            }
        }
    }
}
