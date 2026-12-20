package com.origami.files.data

object StorageScanPruner {

    private const val PRIMARY_STORAGE_ALIAS = "/sdcard"
    private const val PRIMARY_STORAGE_CANONICAL = "/storage/emulated/0"

    fun normalizePath(path: String): String {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return ""
        val withoutTrailing = if (trimmed.length > 1) trimmed.trimEnd('/') else trimmed
        return when {
            withoutTrailing == PRIMARY_STORAGE_ALIAS -> PRIMARY_STORAGE_CANONICAL
            withoutTrailing.startsWith("$PRIMARY_STORAGE_ALIAS/") ->
                PRIMARY_STORAGE_CANONICAL + withoutTrailing.removePrefix(PRIMARY_STORAGE_ALIAS)
            else -> withoutTrailing
        }
    }

    fun normalizeSet(paths: Collection<String>): Set<String> =
        paths.mapNotNull { p -> normalizePath(p).takeIf { it.isNotEmpty() } }.toSet()

    fun matchesDeleted(path: String, normalizedDeleted: Set<String>): Boolean {
        if (normalizedDeleted.isEmpty()) return false
        val norm = normalizePath(path)
        if (norm in normalizedDeleted) return true
        return normalizedDeleted.any { deleted ->
            deleted != "/" && norm.startsWith("$deleted/")
        }
    }

    fun prune(result: StorageScanResult, deletedPaths: Collection<String>): StorageScanResult {
        if (deletedPaths.isEmpty()) return result
        val deletedSet = normalizeSet(deletedPaths)
        if (deletedSet.isEmpty()) return result

        val newLarge = result.largeFiles.filterNot { matchesDeleted(it.path, deletedSet) }
        val newClean = result.cleanableFiles.filterNot { matchesDeleted(it.path, deletedSet) }
        if (newLarge.size == result.largeFiles.size && newClean.size == result.cleanableFiles.size) {
            return result
        }

        val tempItems = newClean.filterNot { it.extension == "apk" }
        val apkItems = newClean.filter { it.extension == "apk" }
        return result.copy(
            largeFiles = newLarge,
            largeFilesCount = newLarge.size,
            largeFilesBytes = newLarge.sumOf { it.sizeBytes },
            cleanableFiles = newClean,
            tempFilesCount = tempItems.size,
            tempFilesBytes = tempItems.sumOf { it.sizeBytes },
            apkCount = apkItems.size,
            apkBytes = apkItems.sumOf { it.sizeBytes },
        )
    }

    fun pruneItems(items: List<FileItem>, deletedPaths: Collection<String>): List<FileItem> {
        if (items.isEmpty() || deletedPaths.isEmpty()) return items
        val deletedSet = normalizeSet(deletedPaths)
        if (deletedSet.isEmpty()) return items
        return items.filterNot { matchesDeleted(it.path, deletedSet) }
    }

    fun renameInScan(result: StorageScanResult, oldPath: String, newName: String): StorageScanResult {
        val normOld = normalizePath(oldPath)
        val trimmed = normOld.trimEnd('/')
        if ('/' !in trimmed) return result
        val parent = trimmed.substringBeforeLast('/').ifEmpty { "/" }
        val newPath = if (parent == "/") "/$newName" else "$parent/$newName"

        fun remap(list: List<FileItem>): List<FileItem> = list.map { item ->
            if (normalizePath(item.path) == normOld) {
                item.copy(path = newPath, name = newName)
            } else {
                item
            }
        }

        val newLarge = remap(result.largeFiles)
        val newClean = remap(result.cleanableFiles)
        val tempItems = newClean.filterNot { it.extension == "apk" }
        val apkItems = newClean.filter { it.extension == "apk" }
        return result.copy(
            largeFiles = newLarge,
            largeFilesCount = newLarge.size,
            largeFilesBytes = newLarge.sumOf { it.sizeBytes },
            cleanableFiles = newClean,
            tempFilesCount = tempItems.size,
            tempFilesBytes = tempItems.sumOf { it.sizeBytes },
            apkCount = apkItems.size,
            apkBytes = apkItems.sumOf { it.sizeBytes },
        )
    }
}
