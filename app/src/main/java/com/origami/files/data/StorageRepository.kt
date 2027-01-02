package com.origami.files.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.SQLException
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.origami.files.R
import com.origami.files.data.archive.ArchiveFormat
import com.origami.files.data.archive.ArchiveMember
import com.origami.files.data.archive.ArchivePreviewInput
import com.origami.files.data.archive.ArchiveReader
import com.origami.files.data.archive.RemoteArchive
import com.origami.files.data.archive.archiveVolumes
import com.origami.files.data.archive.extractPreview
import com.origami.files.data.install.SplitPackage
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import java.util.LinkedHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Pure-Kotlin iterative storage walker for non-media categories skipped by MediaStore. */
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
        return parent.name.equals("Android", ignoreCase = true) &&
            parent.parentFile?.absolutePath == volumeRoot.absolutePath &&
            (name.equals("data", ignoreCase = true) || name.equals("obb", ignoreCase = true))
    }

    fun walkRoots(
        roots: List<File>,
        isCancelled: () -> Boolean = { false },
        onFile: (File, FileCategory) -> Boolean,
    ) {
        val visitedDirs = hashSetOf<String>()
        for (root in roots) {
            if (!root.exists() || !root.isDirectory) continue
            val stack = ArrayDeque<File>().apply { add(root) }
            while (stack.isNotEmpty()) {
                if (isCancelled()) return
                val dir = stack.removeLast()
                if (Files.isSymbolicLink(dir.toPath()) || (dir != root && shouldSkipDirectory(dir, root))) {
                    continue
                }
                if (!visitedDirs.add(runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath))) {
                    continue
                }
                for (child in dir.listFiles() ?: continue) {
                    if (isCancelled()) return
                    if (child.isDirectory) {
                        if (!Files.isSymbolicLink(child.toPath()) && !shouldSkipDirectory(child, root)) {
                            stack.add(child)
                        }
                    } else if (child.isFile && !child.name.startsWith('.')) {
                        if (!onFile(child, FileCategory.fromFileName(child.name, false))) return
                    }
                }
            }
        }
    }
}

class StorageRepository(private val context: Context) {
    private data class ArchiveKey(
        val path: String,
        val length: Long,
        val mtime: Long,
        val parts: String,
        val locale: java.util.Locale = AppStrings.activeLocale(),
    )
    private fun archiveKey(file: File) = ArchiveKey(
        file.absolutePath, file.length(), file.lastModified(),
        archiveVolumes(file).filterNot { it.absolutePath == file.absolutePath }
            .joinToString(";") { "${it.name}:${it.length()}:${it.lastModified()}" },
    )
    private val archiveCache = object : LinkedHashMap<ArchiveKey, List<ArchiveMember>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ArchiveKey, List<ArchiveMember>>?) =
            size > 4 || (size > 1 && values.sumOf { it.size } > 100_000)
    }

    companion object {
        const val MAX_ZIP_ENTRY_BYTES = 512L * 1024 * 1024

        internal fun checkZipPreviewSize(bytes: Long) {
            check(bytes <= MAX_ZIP_ENTRY_BYTES) {
                AppStrings.get(R.string.err_zip_preview_limit, FileFormatters.formatBytes(MAX_ZIP_ENTRY_BYTES))
            }
        }

        private val CANONICAL_MIME_MAP: Map<String, String> = mapOf(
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
            "jar" to "application/java-archive",
            "cbz" to "application/vnd.comicbook+zip",
            "cbr" to "application/vnd.comicbook-rar",
            "apk" to "application/vnd.android.package-archive",
            "apk.1" to "application/vnd.android.package-archive",
            "apks" to "application/zip",
            "apkm" to "application/zip",
            "xapk" to "application/zip",
            "ipa" to "application/zip",
            "ttf" to "font/ttf",
            "otf" to "font/otf",
            "ttc" to "font/collection",
            "otc" to "font/collection",
            "woff" to "font/woff",
            "woff2" to "font/woff2",
            "md" to "text/markdown",
            "markdown" to "text/markdown",
            "txt" to "text/plain",
            "kt" to "text/plain",
            "kts" to "text/plain",
            "java" to "text/plain",
            "py" to "text/plain",
            "yaml" to "text/plain",
            "yml" to "text/plain",
            "toml" to "text/plain",
            "log" to "text/plain",
            "json" to "application/json",
            "xml" to "application/xml",
        )

        fun guessCanonicalMimeType(name: String): String? =
            CANONICAL_MIME_MAP[FileCategory.extensionOf(name)] ?: ArchiveFormat.fromName(name)?.mime
    }

    fun hasAllFilesAccess(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        listOf(
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ).all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    fun primaryRootPath(): String = if (hasAllFilesAccess()) {
        Environment.getExternalStorageDirectory().absolutePath
    } else {
        context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath
    }

    fun getStorageVolumes(): List<StorageVolumeInfo> = buildList {
        val primaryDir = Environment.getExternalStorageDirectory()
        runCatching {
            val s = StatFs(primaryDir.absolutePath)
            add(
                StorageVolumeInfo(
                    id = "primary",
                    label = AppStrings.get(R.string.common_internal_storage),
                    rootPath = primaryDir.absolutePath,
                    totalBytes = s.totalBytes,
                    freeBytes = s.availableBytes,
                    isPrimary = true,
                    isRemovable = false,
                ),
            )
        }
        context.getExternalFilesDirs(null).drop(1).forEachIndexed { idx, dir ->
            if (dir != null) {
                runCatching {
                    val root = dir.absolutePath.substringBefore("/Android/data").ifBlank { dir.absolutePath }
                    val s = StatFs(root)
                    if (s.totalBytes > 0L) {
                        add(
                            StorageVolumeInfo(
                                id = "ext_$idx",
                                label = AppStrings.get(R.string.common_external_storage_n, idx + 1),
                                rootPath = root,
                                totalBytes = s.totalBytes,
                                freeBytes = s.availableBytes,
                                isPrimary = false,
                                isRemovable = true,
                            ),
                        )
                    }
                }
            }
        }
    }

    suspend fun ensureDemoWorkspaceIfSandboxed() = withContext(Dispatchers.IO) {
        if (hasAllFilesAccess()) return@withContext
        val root = File(primaryRootPath())
        if (root.listFiles()?.isNotEmpty() == true) return@withContext
        runCatching {
            val docsDir = AppStrings.get(R.string.sandbox_dir_docs).ifEmpty { "Documents" }
            val codeDir = AppStrings.get(R.string.sandbox_dir_code).ifEmpty { "Code Notes" }
            val dlDir = AppStrings.get(R.string.sandbox_dir_downloads).ifEmpty { "Downloads" }
            listOf(docsDir, codeDir, dlDir).forEach { File(root, it).mkdirs() }
            val welcomeName = AppStrings.get(R.string.sandbox_welcome_filename)
                .ifEmpty { "Welcome to Origami Files.md" }
            File(root, "$docsDir/$welcomeName")
                .writeText("# Origami Files\n\n${AppStrings.get(R.string.sandbox_welcome_body)}")
            File(root, "$codeDir/ThemeSample.kt").writeText(
                "package com.origami.files.demo\n\nimport androidx.compose.runtime.Composable\n\n" +
                    "// Sample Kotlin file demonstrating syntax highlighting and line numbers\n" +
                    "data class OrigamiFile(val name: String, val sizeBytes: Long, val isFolder: Boolean = false)\n\n" +
                    "fun formatSummary(items: List<OrigamiFile>): String =\n" +
                    "    \"${'$'}{items.size} items, ${'$'}{items.sumOf { it.sizeBytes }} bytes total\"",
            )
            File(root, "$codeDir/config.json").writeText(
                "{\n  \"app\": \"Origami Files\",\n  \"designSystem\": \"M3 Expressive + prism_ui\",\n" +
                    "  \"features\": [\"multi-format\", \"liquid-glass\", \"bento-dashboard\", \"dynamic-color\"],\n" +
                    "  \"version\": \"1.0.0\"\n}",
            )
            val zipName = AppStrings.get(R.string.sandbox_sample_zip_name)
                .ifEmpty { "Sample Archive.zip" }
            val readmeName = AppStrings.get(R.string.sandbox_sample_readme_name)
                .ifEmpty { "README.txt" }
            val sampleZip = File(root, "$dlDir/$zipName")
            ZipOutputStream(BufferedOutputStream(FileOutputStream(sampleZip))).use { zos ->
                zos.putNextEntry(ZipEntry(readmeName))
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
            if (!dir.exists() || !dir.isDirectory) return@runCatching emptyList()
            val files = dir.listFiles() ?: error(AppStrings.get(R.string.err_dir_unreadable))
            val mapped = files.filter { showHidden || !it.name.startsWith(".") }.map { f ->
                val isDir = f.isDirectory
                FileItem(
                    path = f.absolutePath,
                    name = f.name,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else f.length(),
                    lastModifiedMs = f.lastModified(),
                    category = FileCategory.fromFileName(f.name, isDir),
                    mimeType = if (isDir) null else guessMimeType(f.name),
                )
            }
            FileSorter.sort(mapped, sortField, sortAscending, smartNumericSort).items
        }
    }

    private suspend fun archiveInput(path: String, remote: RemoteArchive?): Pair<ArchivePreviewInput, ArchiveKey> {
        if (remote == null) {
            check(!SmbPathUtils.isRemoteUri(path)) { AppStrings.get(R.string.banner_remote_expired) }
            val file = File(path)
            return ArchivePreviewInput(file) to archiveKey(file)
        }
        val item = remote.item
        check(item.path == path) { AppStrings.get(R.string.banner_remote_expired) }
        val input = remote.input(previewCache)
        return input to ArchiveKey(path, item.sizeBytes, item.lastModifiedMs, input.file.absolutePath)
    }

    private suspend fun archiveEntries(input: ArchivePreviewInput, key: ArchiveKey): List<ArchiveMember> {
        synchronized(archiveCache) { archiveCache[key]?.let { return it } }
        val ctx = currentCoroutineContext()
        val parsed = ArchiveReader(input.file, locale = key.locale, openChannel = input.openChannel) {
            ctx.ensureActive()
        }.index()
        ctx.ensureActive()
        synchronized(archiveCache) { archiveCache[key] = parsed }
        return parsed
    }

    suspend fun listZipArchive(
        zipPath: String,
        innerPrefix: String = "",
        sortField: SortField = SortField.NAME,
        sortAscending: Boolean = true,
        smartNumericSort: Boolean = true,
        remote: RemoteArchive? = null,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val prefix = innerPrefix.trimStart('/').let {
                if (it.isEmpty() || it.endsWith('/')) it else "$it/"
            }
            val folders = mutableMapOf<String, Long>()
            val files = mutableListOf<FileItem>()
            val seen = hashSetOf<String>()
            val (input, key) = archiveInput(zipPath, remote)
            for (e in archiveEntries(input, key)) {
                currentCoroutineContext().ensureActive()
                if (!e.norm.startsWith(prefix) || e.norm == prefix) continue
                val rem = e.norm.removePrefix(prefix)
                val slash = rem.indexOf('/')
                if (slash >= 0) {
                    val fn = rem.substring(0, slash)
                    if (fn.isNotEmpty()) folders[fn] = maxOf(folders[fn] ?: 0L, e.time)
                } else if (rem.isNotEmpty() && !e.isDir && seen.add(e.norm)) {
                    files.add(
                        FileItem(
                            path = "$zipPath!/${e.norm}",
                            name = rem,
                            isDirectory = false,
                            sizeBytes = e.size,
                            lastModifiedMs = e.time.coerceAtLeast(0),
                            category = FileCategory.fromFileName(rem, false),
                            mimeType = guessMimeType(rem),
                            isVirtualZipEntry = true,
                            zipContainerPath = zipPath,
                            zipEntryPath = e.raw,
                        ),
                    )
                }
            }
            val folderItems = folders.map { (name, time) ->
                val full = "$prefix$name/"
                FileItem(
                    path = "$zipPath!/$full",
                    name = name,
                    isDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMs = time,
                    category = FileCategory.FOLDER,
                    isVirtualZipEntry = true,
                    zipContainerPath = zipPath,
                    zipEntryPath = full,
                )
            }
            FileSorter.sort(folderItems + files, sortField, sortAscending, smartNumericSort).items
        }
    }

    suspend fun extractZipEntryToTemp(
        zipPath: String,
        entryPath: String,
        remote: RemoteArchive? = null,
    ): Result<File> =
        withContext(Dispatchers.IO) {
            catchingUnlessCancelled {
                val safeName = zipDisplayPath(entryPath).substringAfterLast('/')
                require(validLeaf(safeName)) { AppStrings.get(R.string.err_invalid_zip_entry_name) }
                val (input, key) = archiveInput(zipPath, remote)
                val cached = previewCache.target(
                    source = "archive:${key.parts}",
                    path = "$zipPath!/$entryPath",
                    name = safeName,
                    size = key.length,
                    modified = key.mtime,
                )
                val entry = archiveEntries(input, key).firstOrNull { !it.isDir && it.raw == entryPath }
                    ?: error(AppStrings.get(R.string.err_zip_entry_missing))
                checkZipPreviewSize(entry.size)
                previewCache.load(cached, entry.size, protect = input.file) { temp ->
                    val ctx = currentCoroutineContext()
                    extractPreview(input.file, entryPath, temp, input.openChannel) { ctx.ensureActive() }
                }
            }
        }

    suspend fun loadCategorySummaries(): List<CategorySummary> = withContext(Dispatchers.IO) {
        val counts = mutableMapOf<FileCategory, Int>()
        val sizes = mutableMapOf<FileCategory, Long>()
        visitFiles(summaryOnly = true) { _, _, cat, size, _, _ ->
            counts[cat] = (counts[cat] ?: 0) + 1
            sizes[cat] = (sizes[cat] ?: 0L) + size
            true
        }
        FileCategory.browseCategories.map { CategorySummary(it, counts[it] ?: 0, sizes[it] ?: 0L) }
    }

    suspend fun loadFilesByCategory(category: FileCategory?, query: String = ""): List<FileItem> =
        withContext(Dispatchers.IO) {
            mutableListOf<FileItem>().also { out ->
                visitFiles(category, query.trim()) { path, name, cat, size, modified, mime ->
                    out.add(
                        FileItem(
                            path = path,
                            name = name,
                            isDirectory = false,
                            sizeBytes = size,
                            lastModifiedMs = modified,
                            category = cat,
                            mimeType = mime ?: guessMimeType(name),
                        ),
                    )
                    true
                }
            }
        }

    suspend fun loadRecentFiles(limit: Int = 10): List<FileItem> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val result = RecentFiles(limit)
        visitFiles(recent = true, recentMediaLimit = limit, indexed = hasAllFilesAccess()) {
                path, name, cat, size, modified, mime ->
            result.offer(modified) {
                FileItem(
                    path = path,
                    name = name,
                    isDirectory = false,
                    sizeBytes = size,
                    lastModifiedMs = modified,
                    category = cat,
                    mimeType = mime ?: guessMimeType(name),
                )
            }
            true
        }
        result.newestFirst()
    }

    internal fun isBrowsablePath(file: File): Boolean {
        val target = file.canonicalFile.toPath()
        return searchableVolumeRoots().any { target.startsWith(it.canonicalFile.toPath()) }
    }

    private fun searchableVolumeRoots(): List<File> = if (!hasAllFilesAccess()) {
        listOf(File(primaryRootPath()))
    } else {
        getStorageVolumes().map { File(it.rootPath) }
            .distinctBy { it.absolutePath }
            .ifEmpty { listOf(File(primaryRootPath())) }
    }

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
        fun matches(name: String, cat: FileCategory) =
            !name.startsWith('.') &&
                name.contains(query, ignoreCase = true) &&
                (category == null || cat == category)
        if (!indexed) {
            LocalFileCatalogWalker.walkRoots(listOf(File(primaryRootPath())), { !job.isActive }) { f, cat ->
                job.ensureActive()
                if (!matches(f.name, cat)) {
                    true
                } else {
                    visit(f.absolutePath, f.name, cat, f.length(), f.lastModified(), null)
                }
            }
            return
        }
        val queryMedia = category == null || !LocalFileCatalogWalker.isNonMediaCategory(category)
        val walkNonMedia = category == null || LocalFileCatalogWalker.isNonMediaCategory(category)
        if (queryMedia) {
            val cols = arrayOf(
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MIME_TYPE,
            )
            val projection = if (summaryOnly) cols.take(3).toTypedArray() else cols
            val sort = if (recent) "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC" else null
            var seen = 0
            try {
                context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    projection,
                    null,
                    null,
                    sort,
                )?.use { c ->
                    while (c.moveToNext()) {
                        job.ensureActive()
                        val path = c.getString(0) ?: continue
                        val name = c.getString(1)?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/')
                        val cat = FileCategory.fromFileName(name, false)
                        val skipNonMedia = walkNonMedia && LocalFileCatalogWalker.isNonMediaCategory(cat)
                        if (skipNonMedia || !matches(name, cat) || !File(path).isFile) continue
                        val mod = if (summaryOnly) 0L else c.getLong(3) * 1000L
                        val mime = if (summaryOnly) null else c.getString(4)
                        if (!visit(path, name, cat, c.getLong(2), mod, mime)) return
                        if (recent && ++seen >= recentMediaLimit) break
                    }
                }
            } catch (_: SecurityException) {
                // Storage permission revoked mid-query.
            } catch (_: SQLException) {
                // Ignore provider query error and continue with non-media walk.
            }
        }
        if (walkNonMedia) {
            LocalFileCatalogWalker.walkRoots(searchableVolumeRoots(), { !job.isActive }) { f, cat ->
                job.ensureActive()
                if (!LocalFileCatalogWalker.isNonMediaCategory(cat) || !matches(f.name, cat)) {
                    true
                } else {
                    val mod = if (summaryOnly) 0L else f.lastModified()
                    visit(f.absolutePath, f.name, cat, f.length(), mod, null)
                }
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
        val pending = ArrayDeque<File>().apply { add(root) }
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val file = pending.removeLast()
            try {
                if (Files.isSymbolicLink(file.toPath())) continue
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
                // Skip unreadable entries during scan.
            } catch (_: InvalidPathException) {
                // Skip malformed paths during scan.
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

    suspend fun createFolder(parentPath: String, name: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = name.trim()
                require(validLeaf(clean)) { AppStrings.get(R.string.err_empty_name) }
                File(parentPath, clean).also {
                    require(!it.exists()) { AppStrings.get(R.string.err_folder_exists) }
                    check(it.mkdirs()) { AppStrings.get(R.string.err_create_folder_failed) }
                }
            }
        }

    suspend fun createTextFile(parentPath: String, name: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = name.trim()
                require(validLeaf(clean)) { AppStrings.get(R.string.err_empty_name) }
                File(parentPath, clean).also {
                    require(!it.exists()) { AppStrings.get(R.string.err_file_exists) }
                    check(it.createNewFile()) { AppStrings.get(R.string.err_create_file_failed) }
                }
            }
        }

    suspend fun rename(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(path)
            val clean = newName.trim()
            require(clean.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            require(validLeaf(clean))
            val dest = File(src.parentFile, clean)
            val caseOnly = src.name.equals(clean, ignoreCase = true) &&
                !Files.isSymbolicLink(dest.toPath()) &&
                !Files.isSymbolicLink(src.toPath()) &&
                src.parentFile?.list()?.let { clean !in it } == true &&
                runCatching { Files.isSameFile(src.toPath(), dest.toPath()) }.getOrDefault(false)
            require(Files.notExists(dest.toPath(), NOFOLLOW_LINKS) || caseOnly) {
                AppStrings.get(R.string.err_target_name_exists)
            }
            check(src.renameTo(dest)) { AppStrings.get(R.string.err_rename_failed) }
            dest
        }
    }

    data class DeleteOutcome(
        val deletedPaths: List<String>,
        val failedPaths: List<String>,
        val missingPaths: List<String> = emptyList(),
    )

    suspend fun deleteScanned(items: List<FileItem>, kind: StorageInsightKind): DeleteOutcome =
        withContext(Dispatchers.IO) {
            val deleted = mutableListOf<String>()
            val skipped = mutableListOf<String>()
            for (item in items) {
                currentCoroutineContext().ensureActive()
                val ok = runCatching { StorageScanPruner.deleteIfUnchanged(item, kind) }
                    .getOrDefault(false)
                if (ok) deleted.add(item.path) else skipped.add(item.path)
            }
            DeleteOutcome(deleted, skipped)
        }

    suspend fun deleteCategoryFiles(paths: List<String>, results: List<FileItem>): DeleteOutcome =
        withContext(Dispatchers.IO) {
            val requested = paths.toSet()
            val selected = results.asSequence().filter { it.path in requested }.associateBy { it.path }
            val (deleted, skipped) = requested.partition { path ->
                currentCoroutineContext().ensureActive()
                val item = selected[path] ?: return@partition false
                if (item.isDirectory || item.isRemoteSmb || item.isVirtualZipEntry) return@partition false
                runCatching {
                    val attrs = Files.readAttributes(File(path).toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                    if (!attrs.isRegularFile || attrs.size() != item.sizeBytes) return@runCatching false
                    // MediaStore reports modification times in whole seconds.
                    val modified = attrs.lastModifiedTime().toMillis()
                    if (modified != item.lastModifiedMs &&
                        !(item.category in LocalFileCatalogWalker.MEDIA_STORE_CATEGORIES &&
                            item.lastModifiedMs == modified / 1000L * 1000L)
                    ) return@runCatching false
                    // Unlike the directory browser, category results never authorize recursive removal.
                    Files.delete(File(path).toPath())
                    true
                }.getOrDefault(false)
            }
            val missing = skipped.filter { it in selected && Files.notExists(File(it).toPath(), NOFOLLOW_LINKS) }
            DeleteOutcome(deleted, skipped, missing)
        }

    suspend fun deletePaths(paths: List<String>): DeleteOutcome = withContext(Dispatchers.IO) {
        val (deleted, failed) = paths.partition { runCatching { deleteTreeNoFollow(File(it)) }.isSuccess }
        DeleteOutcome(deleted, failed)
    }

    suspend fun notifyMediaStoreDeleted(paths: List<String>) = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext
        val uri = MediaStore.Files.getContentUri("external")
        paths.forEach { p ->
            runCatching {
                context.contentResolver.delete(uri, "${MediaStore.Files.FileColumns.DATA} = ?", arrayOf(p))
            }
        }
        runCatching { MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null) }
    }

    suspend fun readExif(path: String): ExifMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            val exif = ExifInterface(path)
            val entries = buildList {
                val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                if (w > 0 && h > 0) add(AppStrings.get(R.string.exif_resolution) to "$w × $h")
                fun tag(k: String, resId: Int, fmt: (String) -> String = { it }) {
                    exif.getAttribute(k)?.let { add(AppStrings.get(resId) to fmt(it)) }
                }
                tag(ExifInterface.TAG_MAKE, R.string.exif_make)
                tag(ExifInterface.TAG_MODEL, R.string.exif_model)
                tag(ExifInterface.TAG_F_NUMBER, R.string.exif_aperture) { "f/$it" }
                tag(ExifInterface.TAG_EXPOSURE_TIME, R.string.exif_exposure) { "${it}s" }
                exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { add("ISO" to it) }
                tag(ExifInterface.TAG_FOCAL_LENGTH, R.string.exif_focal_length)
                tag(ExifInterface.TAG_DATETIME_ORIGINAL, R.string.exif_date_taken)
            }
            entries.takeIf { it.isNotEmpty() }?.let(::ExifMetadata)
        }.getOrNull()
    }

    suspend fun readMediaMetadata(path: String): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(path)
                    buildList {
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull()
                            ?.let {
                                add(AppStrings.get(R.string.media_meta_duration) to FileFormatters.formatDuration(it))
                            }
                        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                        val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                        if (!w.isNullOrBlank() && !h.isNullOrBlank()) {
                            add(AppStrings.get(R.string.exif_resolution) to "$w × $h")
                        }
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                            ?.toLongOrNull()
                            ?.let { add(AppStrings.get(R.string.media_meta_bitrate) to "${it / 1000} kbps") }
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                            ?.takeIf { it.isNotBlank() }
                            ?.let { add(AppStrings.get(R.string.media_meta_artist) to it) }
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                            ?.takeIf { it.isNotBlank() }
                            ?.let { add(AppStrings.get(R.string.media_meta_album) to it) }
                    }
                } finally {
                    r.release()
                }
            }.getOrDefault(emptyList())
        }

    private fun readPackageInfo(path: String, flags: Int) = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageArchiveInfo(
                path,
                PackageManager.PackageInfoFlags.of(flags.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(path, flags)
        }
    }.getOrNull()

    suspend fun prepareApk(item: FileItem): FileItem = if (!FileCategory.isApk1FileName(item.name)) {
        item
    } else {
        item.copy(path = previewCache.stageApk(File(item.path)).absolutePath)
    }

    internal suspend fun <T> withSplitPackage(item: FileItem, block: suspend (SplitPackage, ApkMetadata) -> T): T =
        SplitPackage.useArchive(context, File(item.path)) { set ->
            val meta = readApkInfo(set.files.first().absolutePath, set) ?: error("Invalid base APK")
            block(set, meta)
        }

    internal suspend fun readApkInfo(path: String, set: SplitPackage? = null): ApkMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            val sigFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val info = set?.info ?: readPackageInfo(path, PackageManager.GET_PERMISSIONS or sigFlag)
                ?: readPackageInfo(path, PackageManager.GET_PERMISSIONS)
                ?: return@runCatching null
            val appInfo = info.applicationInfo?.apply {
                sourceDir = path
                publicSourceDir = path
            }
            val label = runCatching { appInfo?.let { context.packageManager.getApplicationLabel(it).toString() } }.getOrNull()
                ?: info.packageName
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            val apkFile = File(path)
            val snapshot = if (set == null) ApkArchiveInspector.inspectArchive(apkFile) else null
            val certs = ApkAnalyzer.extractCertificates(info)
                .ifEmpty { ApkAnalyzer.readJarFallbackCertificates(apkFile) }
            ApkMetadata(
                appName = label,
                packageName = info.packageName,
                versionName = info.versionName ?: AppStrings.get(R.string.common_unknown),
                versionCode = versionCode,
                minSdk = appInfo?.minSdkVersion ?: 0,
                targetSdk = appInfo?.targetSdkVersion ?: 0,
                abis = set?.abis ?: snapshot?.abis.orEmpty(),
                sha256 = snapshot?.fileSha256.orEmpty(),
                installedCompare = ApkAnalyzer.compareWithInstalled(
                    context = context,
                    packageName = info.packageName,
                    apkVersionCode = versionCode,
                    apkCerts = certs,
                ),
                permissions = info.requestedPermissions?.toList().orEmpty(),
            )
        }.getOrNull()
    }

    suspend fun analyzeApk(path: String): ApkAnalysisReport = ApkAnalyzer.analyze(context, path)

    data class DetectedRootManager(val packageName: String, val label: String)
    enum class ModuleLaunchResult { LAUNCHED_DIRECT, LAUNCHED_CHOOSER, FAILED }

    private fun fileUri(file: File) =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun detectInstalledRootManagers(): List<DetectedRootManager> = runCatching {
        val pm = context.packageManager
        val dummyUri = fileUri(File(context.cacheDir, "dummy.zip"))
        val found = linkedMapOf<String, DetectedRootManager>()
        for (known in RootModuleInspector.KNOWN_MANAGERS) {
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(dummyUri, "application/zip")
                setPackage(known.packageName)
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                setPackage(known.packageName)
            }
            if (view.resolveActivity(pm) != null || send.resolveActivity(pm) != null) {
                found.putIfAbsent(known.packageName, DetectedRootManager(known.packageName, known.label))
            }
        }
        val probe = Intent(Intent.ACTION_VIEW).apply { setDataAndType(dummyUri, "application/zip") }
        for (info in pm.queryIntentActivities(probe, 0)) {
            val pkg = info.activityInfo.packageName
            if (pkg in found) continue
            val labelText = info.loadLabel(pm).toString()
            val matched = RootModuleInspector.KNOWN_MANAGERS.firstOrNull {
                pkg.lowercase().contains(it.keyword) || labelText.lowercase().contains(it.keyword)
            }
            if (matched != null) {
                found[pkg] = DetectedRootManager(pkg, labelText.ifBlank { matched.label })
            }
        }
        found.values.toList()
    }.getOrDefault(emptyList())

    fun openModuleWithManager(path: String, targetPackage: String? = null): ModuleLaunchResult = runCatching {
        val uri = fileUri(File(path))
        val pm = context.packageManager
        fun viewIntent(pkg: String? = null) = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/zip")
            if (pkg != null) setPackage(pkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        fun sendIntent(pkg: String? = null) = Intent(Intent.ACTION_SEND).apply {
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
                viewIntent(pkg).takeIf { it.resolveActivity(pm) != null }?.let {
                    context.startActivity(it)
                    return@runCatching ModuleLaunchResult.LAUNCHED_DIRECT
                }
                sendIntent(pkg).takeIf { it.resolveActivity(pm) != null }?.let {
                    context.startActivity(it)
                    return@runCatching ModuleLaunchResult.LAUNCHED_DIRECT
                }
            }
        }
        val chooser = Intent.createChooser(viewIntent(), AppStrings.get(R.string.chooser_install_module))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        ModuleLaunchResult.LAUNCHED_CHOOSER
    }.getOrDefault(ModuleLaunchResult.FAILED)

    fun openWithExternalApp(path: String): Boolean = runCatching {
        val file = File(path)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri(file), guessMimeType(file.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, AppStrings.get(R.string.chooser_open_with))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

    fun shareFiles(paths: List<String>): Boolean = runCatching {
        val files = paths.map(::File)
        // Never send a partial selection if a file disappeared or a folder slipped through.
        if (files.any { !it.isFile }) return@runCatching false
        val uris = files.mapTo(ArrayList(), ::fileUri)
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
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val chooser = Intent.createChooser(intent, AppStrings.get(R.string.chooser_share))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

    fun installApk(path: String): Boolean = runCatching {
        val file = File(path)
        if (!file.isFile) return@runCatching false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri(file), "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.onFailure {
        Log.e("OrigamiInstall", "installApk failed for $path", it)
    }.getOrDefault(false)

    val previewCache by lazy { PreviewCache(File(context.cacheDir, "remote_preview")) }

    fun guessMimeType(name: String): String {
        val ext = FileCategory.extensionOf(name)
        return guessCanonicalMimeType(name) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }
}
