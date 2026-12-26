package com.origami.files.data

import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Files
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.origami.files.ui.theme.FileCategory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Pure-Kotlin iterative storage walker for non-media categories (APKs, documents, archives, code)
 * that Android 11+ MediaStore skips when directories contain `.nomedia` (e.g. `Download/QQ`,
 * `Download/WeiXin`) or when files are owned by third-party downloaders.
 */
internal object LocalFileCatalogWalker {
    val MEDIA_STORE_CATEGORIES: Set<FileCategory> = setOf(
        FileCategory.IMAGE,
        FileCategory.VIDEO,
        FileCategory.AUDIO,
    )

    fun isNonMediaCategory(category: FileCategory): Boolean = category !in MEDIA_STORE_CATEGORIES

    fun shouldSkipDirectory(dir: File, volumeRoot: File): Boolean {
        val name = dir.name
        if (name.startsWith('.')) return true
        val parent = dir.parentFile ?: return false
        if (parent.name.equals("Android", ignoreCase = true) &&
            parent.parentFile?.absolutePath == volumeRoot.absolutePath &&
            (name.equals("data", ignoreCase = true) || name.equals("obb", ignoreCase = true))
        ) {
            return true
        }
        return false
    }

    fun walkRoots(
        roots: List<File>,
        isCancelled: () -> Boolean = { false },
        onFile: (File, FileCategory) -> Boolean,
    ) {
        val visitedDirs = hashSetOf<String>()
        for (root in roots) {
            if (!root.exists() || !root.isDirectory) continue
            val stack = ArrayDeque<File>()
            stack.add(root)
            while (stack.isNotEmpty()) {
                if (isCancelled()) return
                val dir = stack.removeLast()
                if (java.nio.file.Files.isSymbolicLink(dir.toPath())) continue
                if (dir != root && shouldSkipDirectory(dir, root)) continue
                val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
                if (!visitedDirs.add(key)) continue
                val children = dir.listFiles() ?: continue
                for (child in children) {
                    if (isCancelled()) return
                    if (child.isDirectory) {
                        if (!java.nio.file.Files.isSymbolicLink(child.toPath()) &&
                            !shouldSkipDirectory(child, root)
                        ) {
                            stack.add(child)
                        }
                    } else if (child.isFile) {
                        val name = child.name
                        if (name.startsWith('.')) continue
                        val cat = FileCategory.fromFileName(name, false)
                        if (!onFile(child, cat)) return
                    }
                }
            }
        }
    }
}

class StorageRepository(private val context: Context) {

    companion object {
        private val CANONICAL_MIME_MAP: Map<String, String> = mapOf(
            // Office & documents
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "xlsm" to "application/vnd.ms-excel.sheet.macroEnabled.12",
            "xlsb" to "application/vnd.ms-excel.sheet.binary.macroEnabled.12",
            "xltx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
            "xls" to "application/vnd.ms-excel",
            "csv" to "text/csv",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "doc" to "application/msword",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "ppt" to "application/vnd.ms-powerpoint",
            "odt" to "application/vnd.oasis.opendocument.text",
            "ods" to "application/vnd.oasis.opendocument.spreadsheet",
            "odp" to "application/vnd.oasis.opendocument.presentation",
            "rtf" to "application/rtf",
            "pdf" to "application/pdf",
            "epub" to "application/epub+zip",
            // Video
            "mov" to "video/quicktime",
            "mp4" to "video/mp4",
            "m4v" to "video/mp4",
            "mkv" to "video/x-matroska",
            "avi" to "video/x-msvideo",
            "webm" to "video/webm",
            "flv" to "video/x-flv",
            "wmv" to "video/x-ms-wmv",
            "ts" to "video/mp2t",
            "m2ts" to "video/mp2t",
            "3gp" to "video/3gpp",
            "rmvb" to "video/vnd.rn-realvideo",
            // Audio
            "mp3" to "audio/mpeg",
            "flac" to "audio/flac",
            "alac" to "audio/mp4",
            "m4a" to "audio/mp4",
            "m4b" to "audio/mp4",
            "m4r" to "audio/mp4",
            "wav" to "audio/wav",
            "aiff" to "audio/aiff",
            "aif" to "audio/aiff",
            "aifc" to "audio/aiff",
            "caf" to "audio/x-caf",
            "ogg" to "audio/ogg",
            "oga" to "audio/ogg",
            "opus" to "audio/opus",
            "aac" to "audio/aac",
            "wma" to "audio/x-ms-wma",
            "mka" to "audio/x-matroska",
            "ac3" to "audio/ac3",
            "eac3" to "audio/eac3",
            "dts" to "audio/vnd.dts",
            "mlp" to "audio/mlp",
            "amr" to "audio/amr",
            "awb" to "audio/amr-wb",
            "wv" to "audio/wavpack",
            // Archives & APK
            "zip" to "application/zip",
            "rar" to "application/vnd.rar",
            "7z" to "application/x-7z-compressed",
            "tar" to "application/x-tar",
            "gz" to "application/gzip",
            "apk" to "application/vnd.android.package-archive",
            "apk.1" to "application/vnd.android.package-archive",
            // Text & code
            "md" to "text/markdown",
            "markdown" to "text/markdown",
            "txt" to "text/plain",
            "kt" to "text/plain",
            "kts" to "text/plain",
            "java" to "text/plain",
            "py" to "text/plain",
            "json" to "application/json",
            "xml" to "application/xml",
            "yaml" to "text/plain",
            "yml" to "text/plain",
            "toml" to "text/plain",
            "log" to "text/plain",
        )

        fun guessCanonicalMimeType(name: String): String? =
            CANONICAL_MIME_MAP[FileCategory.extensionOf(name)]
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            listOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        }
    }

    fun primaryRootPath(): String =
        if (hasAllFilesAccess()) {
            Environment.getExternalStorageDirectory().absolutePath
        } else {
            context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath
        }

    fun getStorageVolumes(): List<StorageVolumeInfo> {
        val result = mutableListOf<StorageVolumeInfo>()
        val primaryDir = Environment.getExternalStorageDirectory()
        runCatching {
            val stat = StatFs(primaryDir.absolutePath)
            result.add(
                StorageVolumeInfo(
                    id = "primary",
                    label = AppStrings.get(R.string.common_internal_storage),
                    rootPath = primaryDir.absolutePath,
                    totalBytes = stat.totalBytes,
                    freeBytes = stat.availableBytes,
                    isPrimary = true,
                    isRemovable = false,
                ),
            )
        }
        val externalDirs = context.getExternalFilesDirs(null)
        externalDirs.drop(1).forEachIndexed { idx, dir ->
            if (dir != null) {
                val root = dir.absolutePath.substringBefore("/Android/data").ifBlank { dir.absolutePath }
                runCatching {
                    val stat = StatFs(root)
                    if (stat.totalBytes > 0L) {
                        result.add(
                            StorageVolumeInfo(
                                id = "ext_$idx",
                                label = AppStrings.get(R.string.common_external_storage_n, idx + 1),
                                rootPath = root,
                                totalBytes = stat.totalBytes,
                                freeBytes = stat.availableBytes,
                                isPrimary = false,
                                isRemovable = true,
                            ),
                        )
                    }
                }
            }
        }
        return result
    }

    suspend fun ensureDemoWorkspaceIfSandboxed() = withContext(Dispatchers.IO) {
        if (hasAllFilesAccess()) return@withContext
        val root = File(primaryRootPath())
        if (root.listFiles()?.isNotEmpty() == true) return@withContext
        runCatching {
            val docsDir = AppStrings.get(R.string.sandbox_dir_docs).ifEmpty { "Documents" }
            val codeDir = AppStrings.get(R.string.sandbox_dir_code).ifEmpty { "Code Notes" }
            val dlDir = AppStrings.get(R.string.sandbox_dir_downloads).ifEmpty { "Downloads" }
            File(root, docsDir).mkdirs()
            File(root, codeDir).mkdirs()
            File(root, dlDir).mkdirs()
            File(root, "$docsDir/${AppStrings.get(R.string.sandbox_welcome_filename).ifEmpty { "Welcome to Origami Files.md" }}").writeText(
                "# Origami Files\n\n" + AppStrings.get(R.string.sandbox_welcome_body),
            )
            File(root, "$codeDir/ThemeSample.kt").writeText(
                """
                package com.origami.files.demo

                import androidx.compose.runtime.Composable

                // Sample Kotlin file demonstrating syntax highlighting and line numbers
                data class OrigamiFile(
                    val name: String,
                    val sizeBytes: Long,
                    val isFolder: Boolean = false,
                )

                fun formatSummary(items: List<OrigamiFile>): String {
                    val total = items.sumOf { it.sizeBytes }
                    return "${'$'}{items.size} items, ${'$'}total bytes total"
                }
                """.trimIndent(),
            )
            File(root, "$codeDir/config.json").writeText(
                """
                {
                  "app": "Origami Files",
                  "designSystem": "M3 Expressive + prism_ui",
                  "features": ["multi-format", "liquid-glass", "bento-dashboard", "dynamic-color"],
                  "version": "1.0.0"
                }
                """.trimIndent(),
            )
            // Create a sample ZIP file for virtual archive browsing demonstration
            val sampleZip = File(root, "$dlDir/${AppStrings.get(R.string.sandbox_sample_zip_name).ifEmpty { "Sample Archive.zip" }}")
            ZipOutputStream(BufferedOutputStream(FileOutputStream(sampleZip))).use { zos ->
                zos.putNextEntry(ZipEntry(AppStrings.get(R.string.sandbox_sample_readme_name).ifEmpty { "README.txt" }))
                zos.write(AppStrings.get(R.string.sandbox_sample_readme_body).toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("notes/design.md"))
                zos.write(AppStrings.get(R.string.sandbox_sample_design_body).toByteArray())
                zos.closeEntry()
            }
        }
    }

    suspend fun listDirectory(
        path: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean = true,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(path)
            if (!dir.exists() || !dir.isDirectory) {
                return@runCatching emptyList()
            }
            val files = dir.listFiles() ?: error(AppStrings.get(R.string.err_dir_unreadable))
            val mapped = files
                .filter { showHidden || !it.name.startsWith(".") }
                .map { file ->
                    val isDir = file.isDirectory
                    FileItem(
                        path = file.absolutePath,
                        name = file.name,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else file.length(),
                        lastModifiedMs = file.lastModified(),
                        category = FileCategory.fromFileName(file.name, isDir),
                        childCount = null,
                        mimeType = if (isDir) null else guessMimeType(file.name),
                    )
                }
            FileSorter.sort(mapped, sortField, sortAscending, smartNumericSort).items
        }
    }

    suspend fun listZipArchive(
        zipPath: String,
        innerPrefix: String = "",
        sortField: SortField = SortField.NAME,
        sortAscending: Boolean = true,
        smartNumericSort: Boolean = true,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val zipFile = File(zipPath)
            val normalizedPrefix = innerPrefix.trimStart('/').let {
                if (it.isEmpty() || it.endsWith('/')) it else "$it/"
            }
            val folders = mutableMapOf<String, Long>()
            val files = mutableListOf<FileItem>()
            val seenFiles = hashSetOf<String>()
            ZipFile(zipFile).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = zipDisplayPath(entry.name)
                    if (!name.startsWith(normalizedPrefix) || name == normalizedPrefix) continue
                    val remainder = name.removePrefix(normalizedPrefix)
                    val slashIdx = remainder.indexOf('/')
                    if (slashIdx >= 0) {
                        val folderName = remainder.substring(0, slashIdx)
                        if (folderName.isNotEmpty()) {
                            val existing = folders[folderName] ?: 0L
                            folders[folderName] = maxOf(existing, entry.time)
                        }
                    } else if (remainder.isNotEmpty() && !entry.isDirectory && seenFiles.add(name)) {
                        files.add(
                            FileItem(
                                path = "$zipPath!/$name",
                                name = remainder,
                                isDirectory = false,
                                sizeBytes = entry.size.coerceAtLeast(0L),
                                lastModifiedMs = entry.time.coerceAtLeast(0L),
                                category = FileCategory.fromFileName(remainder, false),
                                mimeType = guessMimeType(remainder),
                                isVirtualZipEntry = true,
                                zipContainerPath = zipPath,
                                zipEntryPath = entry.name,
                            ),
                        )
                    }
                }
            }
            val folderItems = folders.map { (folderName, time) ->
                val fullEntry = "$normalizedPrefix$folderName/"
                FileItem(
                    path = "$zipPath!/$fullEntry",
                    name = folderName,
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMs = time.coerceAtLeast(0L),
                    category = FileCategory.FOLDER,
                    isVirtualZipEntry = true,
                    zipContainerPath = zipPath,
                    zipEntryPath = fullEntry,
                )
            }
            FileSorter.sort(folderItems + files, sortField, sortAscending, smartNumericSort).items
        }
    }

    suspend fun extractZipEntryToTemp(zipPath: String, entryPath: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = zipDisplayPath(entryPath).substringAfterLast('/')
                require(validLeaf(safeName)) { AppStrings.get(R.string.err_invalid_zip_entry_name) }
                val archive = File(zipPath)
                val cached = previewCache.target("zip", "$zipPath!/$entryPath", safeName, archive.length(), archive.lastModified())
                ZipFile(archive).use { zip ->
                    val entry = zip.getEntry(entryPath) ?: error(AppStrings.get(R.string.err_zip_entry_missing))
                    previewCache.load(cached, entry.size, protect = archive) { temp ->
                        zip.getInputStream(entry).use { input ->
                            temp.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    output.write(buffer, 0, n)
                                }
                            }
                        }
                    }
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }

    suspend fun loadCategorySummaries(): List<CategorySummary> = withContext(Dispatchers.IO) {
        val counts = mutableMapOf<FileCategory, Int>()
        val sizes = mutableMapOf<FileCategory, Long>()

        visitFiles(summaryOnly = true) { _, _, cat, size, _, _ ->
            counts[cat] = (counts[cat] ?: 0) + 1
            sizes[cat] = (sizes[cat] ?: 0L) + size
            true
        }

        FileCategory.browseCategories.map { cat ->
            CategorySummary(
                category = cat,
                count = counts[cat] ?: 0,
                totalBytes = sizes[cat] ?: 0L,
            )
        }
    }

    suspend fun loadFilesByCategory(
        category: FileCategory?,
        query: String = "",
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<FileItem>()
        visitFiles(category, query.trim()) { path, name, cat, size, modified, mime ->
            result.add(FileItem(path, name, false, size, modified, cat, mimeType = mime ?: guessMimeType(name)))
            true
        }
        result
    }

    suspend fun loadRecentFiles(limit: Int = 10): List<FileItem> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val ordered = hasAllFilesAccess()
        val result = RecentFiles(limit)
        visitFiles(recent = true, recentMediaLimit = limit, indexed = ordered) { path, name, cat, size, modified, mime ->
            result.offer(modified) {
                FileItem(path, name, false, size, modified, cat, mimeType = mime ?: guessMimeType(name))
            }
            true
        }
        result.newestFirst()
    }

    private fun searchableVolumeRoots(): List<File> {
        if (!hasAllFilesAccess()) return listOf(File(primaryRootPath()))
        val roots = getStorageVolumes()
            .map { File(it.rootPath) }
            .distinctBy { it.absolutePath }
        return roots.ifEmpty { listOf(File(primaryRootPath())) }
    }

    /**
     * Hybrid catalog visitor:
     * - Media categories (IMAGE / VIDEO / AUDIO) query MediaStore when All Files Access is granted
     *   so `.nomedia` folders (app caches, stickers, game assets) stay cleanly excluded.
     * - Non-media categories (APK / DOCUMENT / PDF / SPREADSHEET / PRESENTATION / ARCHIVE / CODE /
     *   EBOOK / FONT) walk storage volumes directly because Android 11+ MediaStore skips `.nomedia`
     *   download folders (such as `Download/QQ`, `Download/WeiXin`) and often omits `.apk` / `.apk.1`
     *   files owned by third-party apps.
     */
    private suspend fun visitFiles(
        category: FileCategory? = null,
        query: String = "",
        summaryOnly: Boolean = false,
        recent: Boolean = false,
        recentMediaLimit: Int = Int.MAX_VALUE,
        indexed: Boolean = hasAllFilesAccess(),
        visit: (String, String, FileCategory, Long, Long, String?) -> Boolean,
    ) {
        val job = currentCoroutineContext()
        fun matches(name: String, cat: FileCategory): Boolean {
            if (name.startsWith('.') || !name.contains(query, ignoreCase = true)) return false
            return category == null || cat == category
        }

        if (!indexed) {
            LocalFileCatalogWalker.walkRoots(
                roots = listOf(File(primaryRootPath())),
                isCancelled = { !job.isActive },
            ) { file, cat ->
                job.ensureActive()
                if (!matches(file.name, cat)) return@walkRoots true
                visit(file.absolutePath, file.name, cat, file.length(), file.lastModified(), null)
            }
            return
        }

        val queryMediaStore = category == null || !LocalFileCatalogWalker.isNonMediaCategory(category)
        val walkNonMedia = category == null || LocalFileCatalogWalker.isNonMediaCategory(category)

        if (queryMediaStore) {
            val columns = arrayOf(
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE,
            )
            val sort = if (recent) "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC" else null
            var mediaVisited = 0
            try {
                context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    if (summaryOnly) columns.take(3).toTypedArray() else columns,
                    null, null, sort,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        job.ensureActive()
                        val path = cursor.getString(0) ?: continue
                        val name = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/')
                        val cat = FileCategory.fromFileName(name, false)
                        // When also doing a direct walk for non-media, keep MediaStore strictly on media to avoid duplicates.
                        if (walkNonMedia && LocalFileCatalogWalker.isNonMediaCategory(cat)) continue
                        if (!matches(name, cat)) continue
                        val size = cursor.getLong(2)
                        if (!File(path).isFile) continue
                        val modified = if (summaryOnly) 0L else cursor.getLong(3) * 1000L
                        val mime = if (summaryOnly) null else cursor.getString(4)
                        if (!visit(path, name, cat, size, modified, mime)) return
                        mediaVisited++
                        if (recent && mediaVisited >= recentMediaLimit) break
                    }
                }
            } catch (_: SecurityException) {
                // Access can be revoked while a query is running.
            } catch (_: android.database.SQLException) {
                // A removable volume may disappear while its cursor is being consumed.
            }
        }

        if (walkNonMedia) {
            LocalFileCatalogWalker.walkRoots(
                roots = searchableVolumeRoots(),
                isCancelled = { !job.isActive },
            ) { file, cat ->
                job.ensureActive()
                if (!LocalFileCatalogWalker.isNonMediaCategory(cat)) return@walkRoots true
                if (!matches(file.name, cat)) return@walkRoots true
                val modified = if (summaryOnly) 0L else file.lastModified()
                visit(file.absolutePath, file.name, cat, file.length(), modified, null)
            }
        }
    }

    suspend fun runQuickScan(): StorageScanResult = withContext(Dispatchers.IO) {
        val root = File(primaryRootPath())
        val largeList = mutableListOf<FileItem>()
        val cleanableList = mutableListOf<FileItem>()
        var largeBytes = 0L
        var tempCount = 0
        var tempBytes = 0L
        var apkCount = 0
        var apkBytes = 0L
        var emptyFolders = 0

        val pending = ArrayDeque<File>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val file = pending.removeLast()
            try {
                if (java.nio.file.Files.isSymbolicLink(file.toPath())) continue
                if (file.isDirectory) {
                    val children = file.listFiles() ?: continue
                    if (file != root && children.isEmpty()) emptyFolders++
                    pending.addAll(children)
                } else {
                    val len = file.length()
                    val isLarge = len >= StorageScanPruner.LARGE_THRESHOLD
                    val cleanable = StorageScanPruner.isCleanable(file.name)
                    if (isLarge || cleanable) {
                        val item = FileItem(
                            path = file.absolutePath,
                            name = file.name,
                            isDirectory = false,
                            sizeBytes = len,
                            lastModifiedMs = file.lastModified(),
                            category = FileCategory.fromFileName(file.name, false),
                            mimeType = guessMimeType(file.name),
                        )
                        if (isLarge) {
                            largeList.add(item)
                            largeBytes += len
                        }
                        if (cleanable) {
                            cleanableList.add(item)
                            if (item.isApkPackage) {
                                apkCount++
                                apkBytes += len
                            } else {
                                tempCount++
                                tempBytes += len
                            }
                        }
                    }
                }
            } catch (_: SecurityException) {
                // An unreadable subtree must not abort unrelated roots.
                continue
            } catch (_: java.nio.file.InvalidPathException) {
                continue
            }
        }
        currentCoroutineContext().ensureActive()
        largeList.sortByDescending { it.sizeBytes }
        cleanableList.sortByDescending { it.sizeBytes }

        StorageScanResult(
            largeFilesCount = largeList.size,
            largeFilesBytes = largeBytes,
            tempFilesCount = tempCount,
            tempFilesBytes = tempBytes,
            apkCount = apkCount,
            apkBytes = apkBytes,
            emptyFoldersCount = emptyFolders,
            largeFiles = largeList,
            cleanableFiles = cleanableList,
            scannedAtMs = System.currentTimeMillis(),
        )
    }

    suspend fun createFolder(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = name.trim()
            require(validLeaf(clean)) { AppStrings.get(R.string.err_empty_name) }
            val target = File(parentPath, clean)
            require(!target.exists()) { AppStrings.get(R.string.err_folder_exists) }
            check(target.mkdirs()) { AppStrings.get(R.string.err_create_folder_failed) }
            target
        }
    }

    suspend fun createTextFile(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = name.trim()
            require(validLeaf(clean)) { AppStrings.get(R.string.err_empty_name) }
            val target = File(parentPath, clean)
            require(!target.exists()) { AppStrings.get(R.string.err_file_exists) }
            check(target.createNewFile()) { AppStrings.get(R.string.err_create_file_failed) }
            target
        }
    }

    suspend fun rename(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(path)
            val clean = newName.trim()
            require(clean.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val dest = File(src.parentFile, clean)
            require(validLeaf(clean))
            val sameSpellingExceptCase = src.name.equals(clean, ignoreCase = true) &&
                !Files.isSymbolicLink(dest.toPath()) && !Files.isSymbolicLink(src.toPath()) &&
                src.parentFile?.list()?.let { clean !in it } == true &&
                runCatching { Files.isSameFile(src.toPath(), dest.toPath()) }.getOrDefault(false)
            require(Files.notExists(dest.toPath(), NOFOLLOW_LINKS) || sameSpellingExceptCase) { AppStrings.get(R.string.err_target_name_exists) }
            check(src.renameTo(dest)) { AppStrings.get(R.string.err_rename_failed) }
            dest
        }
    }

    data class DeleteOutcome(
        val deletedPaths: List<String>,
        val failedPaths: List<String>,
    )

    suspend fun deleteScanned(items: List<FileItem>, kind: StorageInsightKind): DeleteOutcome =
        withContext(Dispatchers.IO) {
            val deleted = mutableListOf<String>()
            val skipped = mutableListOf<String>()
            for (item in items) {
                currentCoroutineContext().ensureActive()
                val removed = runCatching { StorageScanPruner.deleteIfUnchanged(item, kind) }.getOrDefault(false)
                if (removed) deleted.add(item.path) else skipped.add(item.path)
            }
            DeleteOutcome(deleted, skipped)
        }

    suspend fun deletePaths(paths: List<String>): DeleteOutcome = withContext(Dispatchers.IO) {
        val deleted = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (p in paths) {
            val f = File(p)
            if (runCatching { deleteTreeNoFollow(f) }.isSuccess) {
                deleted.add(p)
            } else {
                failed.add(p)
            }
        }
        DeleteOutcome(deletedPaths = deleted, failedPaths = failed)
    }

    suspend fun notifyMediaStoreDeleted(paths: List<String>) = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext
        val uri = MediaStore.Files.getContentUri("external")
        val parents = mutableSetOf<String>()
        for (p in paths) {
            runCatching {
                context.contentResolver.delete(
                    uri,
                    "${MediaStore.Files.FileColumns.DATA} = ?",
                    arrayOf(p),
                )
            }
            File(p).parentFile?.absolutePath?.let { parents.add(it) }
        }
        runCatching {
            MediaScannerConnection.scanFile(
                context,
                paths.toTypedArray(),
                null,
                null,
            )
        }
    }

    suspend fun readExif(path: String): ExifMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            val exif = ExifInterface(path)
            val entries = buildList {
                val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                if (w > 0 && h > 0) add(AppStrings.get(R.string.exif_resolution) to "$w × $h")
                exif.getAttribute(ExifInterface.TAG_MAKE)?.let { add(AppStrings.get(R.string.exif_make) to it) }
                exif.getAttribute(ExifInterface.TAG_MODEL)?.let { add(AppStrings.get(R.string.exif_model) to it) }
                exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { add(AppStrings.get(R.string.exif_aperture) to "f/$it") }
                exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.let { add(AppStrings.get(R.string.exif_exposure) to "${it}s") }
                exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { add("ISO" to it) }
                exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { add(AppStrings.get(R.string.exif_focal_length) to it) }
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { add(AppStrings.get(R.string.exif_date_taken) to it) }
            }
            if (entries.isEmpty()) null else ExifMetadata(entries)
        }.getOrNull()
    }

    suspend fun readMediaMetadata(path: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(path)
                buildList {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.let { add(AppStrings.get(R.string.media_meta_duration) to FileFormatters.formatDuration(it)) }
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    if (!w.isNullOrBlank() && !h.isNullOrBlank()) add(AppStrings.get(R.string.exif_resolution) to "$w × $h")
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toLongOrNull()?.let { add(AppStrings.get(R.string.media_meta_bitrate) to "${it / 1000} kbps") }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { it.isNotBlank() }?.let { add(AppStrings.get(R.string.media_meta_artist) to it) }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.takeIf { it.isNotBlank() }?.let { add(AppStrings.get(R.string.media_meta_album) to it) }
                }
            } finally {
                retriever.release()
            }
        }.getOrDefault(emptyList())
    }

    private fun readPackageInfo(path: String, flags: Int) = runCatching {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, flags)
        }
    }.getOrNull()

    suspend fun prepareApk(item: FileItem): FileItem {
        if (!FileCategory.isApk1FileName(item.name)) return item
        val staged = previewCache.stageApk(File(item.path))
        return item.copy(path = staged.absolutePath)
    }

    suspend fun readApkInfo(path: String): ApkMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            val pm = context.packageManager
            val flags = PackageManager.GET_PERMISSIONS or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val info = readPackageInfo(path, flags)
                ?: readPackageInfo(path, PackageManager.GET_PERMISSIONS)
                ?: return@runCatching null
            val appInfo = info.applicationInfo?.apply {
                sourceDir = path
                publicSourceDir = path
            }
            val label = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: info.packageName
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            val apkFile = File(path)
            val quickArchive = ApkArchiveInspector.inspectArchive(apkFile, computeSha256 = false)
            val apkCerts = ApkAnalyzer.extractCertificates(info)
                .ifEmpty { ApkAnalyzer.readJarFallbackCertificates(apkFile) }
            val installedCompare = ApkAnalyzer.compareWithInstalled(context, info.packageName, versionCode, apkCerts)
            ApkMetadata(
                appName = label,
                packageName = info.packageName,
                versionName = info.versionName ?: AppStrings.get(R.string.common_unknown),
                versionCode = versionCode,
                minSdk = appInfo?.minSdkVersion ?: 0,
                targetSdk = appInfo?.targetSdkVersion ?: 0,
                abis = quickArchive.abis,
                installedCompare = installedCompare,
                permissions = info.requestedPermissions?.toList().orEmpty(),
            )
        }.getOrNull()
    }

    suspend fun analyzeApk(path: String): ApkAnalysisReport = ApkAnalyzer.analyze(context, path)

    data class DetectedRootManager(
        val packageName: String,
        val label: String,
    )

    enum class ModuleLaunchResult {
        LAUNCHED_DIRECT,
        LAUNCHED_CHOOSER,
        FAILED,
    }

    fun detectInstalledRootManagers(): List<DetectedRootManager> = runCatching {
        val pm = context.packageManager
        val found = linkedMapOf<String, DetectedRootManager>()
        for (known in RootModuleInspector.KNOWN_MANAGERS) {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(context.cacheDir, "dummy.zip")),
                    "application/zip",
                )
                setPackage(known.packageName)
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                setPackage(known.packageName)
            }
            if (viewIntent.resolveActivity(pm) != null || sendIntent.resolveActivity(pm) != null) {
                found.putIfAbsent(known.packageName, DetectedRootManager(known.packageName, known.label))
            }
        }
        val probeView = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(context.cacheDir, "dummy.zip")),
                "application/zip",
            )
        }
        for (info in pm.queryIntentActivities(probeView, 0)) {
            val pkg = info.activityInfo.packageName
            if (pkg in found) continue
            val lowerPkg = pkg.lowercase()
            val labelText = info.loadLabel(pm).toString()
            val lowerLabel = labelText.lowercase()
            val matched = RootModuleInspector.KNOWN_MANAGERS.firstOrNull {
                lowerPkg.contains(it.keyword) || lowerLabel.contains(it.keyword)
            }
            if (matched != null) {
                found[pkg] = DetectedRootManager(pkg, labelText.ifBlank { matched.label })
            }
        }
        found.values.toList()
    }.getOrDefault(emptyList())

    fun openModuleWithManager(path: String, targetPackage: String? = null): ModuleLaunchResult = runCatching {
        val file = File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val pm = context.packageManager

        fun buildViewIntent(pkg: String? = null): Intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/zip")
            if (pkg != null) setPackage(pkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        fun buildSendIntent(pkg: String? = null): Intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (pkg != null) setPackage(pkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val candidates = if (targetPackage != null) {
            listOf(targetPackage)
        } else {
            detectInstalledRootManagers().map { it.packageName }
        }

        if (targetPackage != null || candidates.size == 1) {
            for (pkg in candidates) {
                val viewIntent = buildViewIntent(pkg)
                if (viewIntent.resolveActivity(pm) != null) {
                    context.startActivity(viewIntent)
                    return@runCatching ModuleLaunchResult.LAUNCHED_DIRECT
                }
                val sendIntent = buildSendIntent(pkg)
                if (sendIntent.resolveActivity(pm) != null) {
                    context.startActivity(sendIntent)
                    return@runCatching ModuleLaunchResult.LAUNCHED_DIRECT
                }
            }
        }

        context.startActivity(
            Intent.createChooser(buildViewIntent(), AppStrings.get(R.string.chooser_install_module))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        ModuleLaunchResult.LAUNCHED_CHOOSER
    }.getOrDefault(ModuleLaunchResult.FAILED)

    fun openWithExternalApp(path: String): Boolean = runCatching {
        val file = File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = guessMimeType(file.name)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, AppStrings.get(R.string.chooser_open_with)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun shareFiles(paths: List<String>): Boolean = runCatching {
        val files = paths.map(::File).filter { it.isFile }
        val uris = files.mapTo(ArrayList()) { f ->
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        }
        if (uris.isEmpty()) return@runCatching false
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = guessMimeType(files.first().path)
                putExtra(Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }.apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, AppStrings.get(R.string.chooser_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun installApk(path: String): Boolean = runCatching {
        val file = File(path)
        if (!file.isFile) return@runCatching false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.onFailure { err ->
        android.util.Log.e("OrigamiInstall", "installApk failed for $path", err)
    }.getOrDefault(false)

    val previewCache by lazy { PreviewCache(File(context.cacheDir, "remote_preview")) }

    fun guessMimeType(name: String): String {
        val ext = FileCategory.extensionOf(name)
        CANONICAL_MIME_MAP[ext]?.let { return it }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }
}
