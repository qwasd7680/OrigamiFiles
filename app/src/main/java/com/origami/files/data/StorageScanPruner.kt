package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes

object StorageScanPruner {
    internal const val LARGE_THRESHOLD = 50L * 1024 * 1024

    internal fun isCleanable(name: String): Boolean =
        FileCategory.isApkPackageFileName(name) || name.endsWith(".tmp", true) ||
            name.endsWith(".log", true) || name.endsWith(".bak", true) || name.endsWith(".cache", true)

    // A scan is a snapshot. Never recursively delete a replacement directory or follow a link.
    internal fun deleteIfUnchanged(item: FileItem, kind: StorageInsightKind): Boolean {
        val file = File(item.path)
        if (item.isDirectory || file.name != item.name) return false
        if (kind == StorageInsightKind.CLEANABLE && !isCleanable(item.name)) return false
        if (kind == StorageInsightKind.LARGE_FILES && item.sizeBytes < LARGE_THRESHOLD) return false
        val attrs = runCatching {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        }.getOrNull() ?: return false
        return attrs.isRegularFile && attrs.size() == item.sizeBytes &&
            attrs.lastModifiedTime().toMillis() == item.lastModifiedMs && file.delete()
    }

    private const val PRIMARY_STORAGE_ALIAS = "/sdcard"
    private const val PRIMARY_STORAGE_CANONICAL = "/storage/emulated/0"

    fun normalizePath(path: String): String {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return ""
        val isAbsolute = trimmed.startsWith('/')
        val parts = ArrayList<String>()
        for (seg in trimmed.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> {
                    if (parts.isNotEmpty() && parts.last() != "..") {
                        parts.removeAt(parts.lastIndex)
                    } else if (!isAbsolute) {
                        parts.add(seg)
                    }
                }
                else -> parts.add(seg)
            }
        }
        val collapsed = if (isAbsolute) {
            if (parts.isEmpty()) "/" else "/" + parts.joinToString("/")
        } else {
            parts.joinToString("/")
        }
        return when {
            collapsed == PRIMARY_STORAGE_ALIAS -> PRIMARY_STORAGE_CANONICAL
            collapsed.startsWith("$PRIMARY_STORAGE_ALIAS/") ->
                PRIMARY_STORAGE_CANONICAL + collapsed.removePrefix(PRIMARY_STORAGE_ALIAS)
            else -> collapsed
        }
    }

    fun normalizeSet(paths: Collection<String>): Set<String> =
        paths.mapNotNullTo(HashSet()) { p -> normalizePath(p).takeIf { it.isNotEmpty() } }

    fun matchesDeleted(path: String, normalizedDeleted: Set<String>): Boolean {
        if (normalizedDeleted.isEmpty()) return false
        val norm = normalizePath(path)
        if (norm in normalizedDeleted) return true
        var end = norm.lastIndexOf('/')
        while (end > 0) {
            if (norm.substring(0, end) in normalizedDeleted) return true
            end = norm.lastIndexOf('/', end - 1)
        }
        return false
    }

    fun prune(result: StorageScanResult, deletedPaths: Collection<String>): StorageScanResult =
        pruneNormalized(result, normalizeSet(deletedPaths))

    internal fun pruneNormalized(result: StorageScanResult, deletedSet: Set<String>): StorageScanResult {
        if (deletedSet.isEmpty()) return result

        val newLarge = result.largeFiles.filterNot { matchesDeleted(it.path, deletedSet) }
        val newClean = result.cleanableFiles.filterNot { matchesDeleted(it.path, deletedSet) }
        if (newLarge.size == result.largeFiles.size && newClean.size == result.cleanableFiles.size) {
            return result
        }

        return result.withFiles(newLarge, newClean)
    }

    private fun StorageScanResult.withFiles(large: List<FileItem>, clean: List<FileItem>): StorageScanResult {
        var apkCount = 0
        var apkBytes = 0L
        var tempBytes = 0L
        for (item in clean) {
            if (item.isApkPackage) {
                apkCount++
                apkBytes += item.sizeBytes
            } else {
                tempBytes += item.sizeBytes
            }
        }
        return copy(
            largeFiles = large,
            largeFilesCount = large.size,
            largeFilesBytes = large.sumOf { it.sizeBytes },
            cleanableFiles = clean,
            tempFilesCount = clean.size - apkCount,
            tempFilesBytes = tempBytes,
            apkCount = apkCount,
            apkBytes = apkBytes,
        )
    }

    fun pruneItems(items: List<FileItem>, deletedPaths: Collection<String>): List<FileItem> =
        pruneNormalizedItems(items, normalizeSet(deletedPaths))

    internal fun pruneNormalizedItems(items: List<FileItem>, deletedSet: Set<String>): List<FileItem> {
        if (items.isEmpty() || deletedSet.isEmpty()) return items
        val kept = items.filterNot { matchesDeleted(it.path, deletedSet) }
        return if (kept.size == items.size) items else kept
    }

    fun renameInScan(
        result: StorageScanResult,
        oldPath: String,
        newName: String,
        original: FileItem? = null,
        resolveMime: (String) -> String? = StorageRepository.Companion::guessCanonicalMimeType,
    ): StorageScanResult {
        val old = normalizePath(oldPath)
        if ('/' !in old || old == "/" || !validLeaf(newName)) return result
        val oldPrefix = "$old/"
        val newPath = old.substringBeforeLast('/') + "/" + newName
        var renamed: FileItem? = null
        fun rename(item: FileItem): FileItem = item.copy(
            path = newPath,
            name = newName,
            category = FileCategory.fromFileName(newName, false),
            mimeType = resolveMime(newName),
        ).also { renamed = it }

        fun remap(item: FileItem): FileItem {
            val path = normalizePath(item.path)
            return when {
                path == old -> renamed ?: rename(item)
                path.startsWith(oldPrefix) -> item.copy(path = newPath + path.substring(old.length))
                else -> item
            }
        }

        val large = result.largeFiles.map(::remap).distinctBy { normalizePath(it.path) }
        val clean = result.cleanableFiles.mapNotNullTo(ArrayList()) { item ->
            remap(item).takeIf { isCleanable(it.name) }
        }.distinctBy { normalizePath(it.path) }.toMutableList()
        // A small document can enter the scan for the first time after a rename.
        if (isCleanable(newName) && clean.none { normalizePath(it.path) == newPath }) {
            val candidate = renamed ?: original?.takeUnless { it.isDirectory }?.let(::rename)
            if (candidate != null) {
                val index = clean.indexOfFirst { it.sizeBytes < candidate.sizeBytes }
                clean.add(if (index == -1) clean.size else index, candidate)
            }
        }
        return result.withFiles(large, clean)
    }
}
