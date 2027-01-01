package com.origami.files.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class CacheGroup { PREVIEWS, IMAGES, LYRICS, TIMINGS, UPDATES }

internal data class CacheItem(
    val group: CacheGroup,
    val file: File,
    val bytes: Long,
    val modified: FileTime,
    val identity: Any,
)

internal class CacheInventory(val items: List<CacheItem>, val unreadable: Int) {
    val sizes = items.groupBy { it.group }.mapValues { (_, entries) -> entries.sumOf { it.bytes } }
    val total = sizes.values.sum()
}

internal data class CacheClearResult(val bytes: Long, val removed: Int, val skipped: Int)

/** Only remove completed, reproducible entries from the snapshot the user confirmed.
 * Never descend through links, staging areas, external storage or the app's files directory. */
internal class AppCacheCleaner(
    private val root: File,
    private val previews: PreviewCache,
    private val inUse: (CacheGroup, File) -> Boolean = { _, _ -> false },
    private val resetImages: () -> Unit = {},
) {
    private val mutex = Mutex()
    private val token = Regex("[0-9a-f]{32}")
    private val digest = Regex("[0-9a-f]{64}")
    private val previewRoot = File(root, "remote_preview")

    private class Bucket(val group: CacheGroup, val dir: String, val accepts: (File) -> Boolean)
    private val buckets = listOf(
        Bucket(CacheGroup.IMAGES, "origami_media_thumbs") { it.extension == "jpg" && digest.matches(it.nameWithoutExtension) },
        Bucket(CacheGroup.IMAGES, "video_artwork") { it.extension == "img" && token.matches(it.nameWithoutExtension) },
        Bucket(CacheGroup.LYRICS, "online_lyrics") {
            it.name == "lrcshare_catalog.cache" || (it.extension == "json" && token.matches(it.nameWithoutExtension))
        },
        Bucket(CacheGroup.TIMINGS, "lyric-timings") { digest.matches(it.name) },
        Bucket(CacheGroup.UPDATES, "updates") { it.extension.equals("apk", ignoreCase = true) },
    )

    private fun directory(file: File) = Files.isDirectory(file.toPath(), NOFOLLOW_LINKS)

    private fun item(group: CacheGroup, file: File): CacheItem? {
        if (inUse(group, file)) return null
        val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (!attrs.isRegularFile) return null
        return CacheItem(group, file, attrs.size(), attrs.lastModifiedTime(), attrs.fileIdentity(file))
    }

    suspend fun scan(): CacheInventory = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!directory(root)) return@withLock CacheInventory(emptyList(), 0)
            val entries = mutableListOf<CacheItem>()
            var unreadable = 0
            fun children(dir: File): Array<File> {
                if (!directory(dir)) return emptyArray()
                return dir.listFiles() ?: run { unreadable++; emptyArray() }
            }
            fun collect(group: CacheGroup, file: File) {
                try {
                    item(group, file)?.let(entries::add)
                } catch (_: IOException) {
                    if (Files.exists(file.toPath(), NOFOLLOW_LINKS)) unreadable++
                } catch (_: SecurityException) {
                    unreadable++
                }
            }
            for (bucket in buckets) {
                for (file in children(File(root, bucket.dir))) {
                    currentCoroutineContext().ensureActive()
                    if (bucket.accepts(file)) collect(bucket.group, file)
                }
            }
            for (version in children(previewRoot)) {
                currentCoroutineContext().ensureActive()
                if (!token.matches(version.name)) continue
                for (file in children(version)) {
                    if (!file.name.startsWith(".origami-") && previews.isIdle(file)) {
                        collect(CacheGroup.PREVIEWS, file)
                    }
                }
            }
            CacheInventory(entries, unreadable)
        }
    }

    private fun removeIfUnchanged(entry: CacheItem): Boolean {
        if (!directory(root)) return false
        val file = entry.file
        val dir = file.parentFile ?: return false
        if (entry.group == CacheGroup.PREVIEWS) {
            if (dir.parentFile != previewRoot || !token.matches(dir.name) || !directory(previewRoot) ||
                file.name.startsWith(".origami-")
            ) return false
        } else if (buckets.none { it.group == entry.group && dir == File(root, it.dir) && it.accepts(file) }) {
            return false
        }
        if (!directory(dir) || item(entry.group, file) != entry) return false
        return Files.deleteIfExists(file.toPath())
    }

    suspend fun clear(inventory: CacheInventory, selected: Set<CacheGroup>): CacheClearResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            var removed = 0
            var bytes = 0L
            var skipped = 0
            var imagesChanged = false
            try {
                for (entry in inventory.items) {
                    currentCoroutineContext().ensureActive()
                    if (entry.group !in selected) continue
                    val deleted = try {
                        if (entry.group == CacheGroup.PREVIEWS) {
                            previews.removeIfIdle(entry.file) { removeIfUnchanged(entry) }
                        } else removeIfUnchanged(entry)
                    } catch (_: IOException) {
                        false
                    } catch (_: SecurityException) {
                        false
                    }
                    if (deleted) {
                        removed++
                        bytes += entry.bytes
                        if (entry.group == CacheGroup.IMAGES) imagesChanged = true
                    } else skipped++
                }
            } finally {
                if (imagesChanged) resetImages()
            }
            CacheClearResult(bytes, removed, skipped)
        }
    }
}
