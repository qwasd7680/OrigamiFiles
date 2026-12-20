package com.origami.files.data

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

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
            "m4a" to "audio/mp4",
            "wav" to "audio/wav",
            "ogg" to "audio/ogg",
            "opus" to "audio/opus",
            "aac" to "audio/aac",
            "wma" to "audio/x-ms-wma",
            // Archives & APK
            "zip" to "application/zip",
            "rar" to "application/vnd.rar",
            "7z" to "application/x-7z-compressed",
            "tar" to "application/x-tar",
            "gz" to "application/gzip",
            "apk" to "application/vnd.android.package-archive",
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

        fun guessCanonicalMimeType(name: String): String? {
            val ext = name.substringAfterLast('.', "").lowercase()
            return CANONICAL_MIME_MAP[ext]
        }
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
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
                    label = "内部存储",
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
                                label = "外部存储 ${idx + 1}",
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
            File(root, "文档").mkdirs()
            File(root, "代码笔记").mkdirs()
            File(root, "下载").mkdirs()
            File(root, "文档/欢迎使用 Origami Files.md").writeText(
                """
                # Origami Files

                欢迎体验 **Origami Files** — 一款融合 Material You 动态取色、Material 3 Expressive 形状动效与 iOS 式连续圆角的 Android 文件管理器。

                ## 核心特性
                - 多格式预览：图片缩放、视频/音频波形播放、PDF 分页、代码高亮、ZIP 虚拟浏览、APK 信息解析
                - 便当式仪表盘首页：可编辑排序卡片，形状变形扫描按钮
                - 液态玻璃悬浮导航：支持 无 / 标准 / 超高 三档切换
                - 4 种配色风格：鲜明 / 沉浸 / 柔和 / 单色 + 纯黑 OLED 模式

                提示：在“设置”中授予所有文件访问权限后即可浏览完整设备存储。
                """.trimIndent(),
            )
            File(root, "代码笔记/ThemeSample.kt").writeText(
                """
                package com.origami.files.demo

                import androidx.compose.runtime.Composable

                // 示例 Kotlin 文件：展示代码高亮与行号功能
                data class OrigamiFile(
                    val name: String,
                    val sizeBytes: Long,
                    val isFolder: Boolean = false,
                )

                fun formatSummary(items: List<OrigamiFile>): String {
                    val total = items.sumOf { it.sizeBytes }
                    return "共 ${'$'}{items.size} 项，总计 ${'$'}total 字节"
                }
                """.trimIndent(),
            )
            File(root, "代码笔记/config.json").writeText(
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
            val sampleZip = File(root, "下载/示例压缩包.zip")
            ZipOutputStream(BufferedOutputStream(FileOutputStream(sampleZip))).use { zos ->
                zos.putNextEntry(ZipEntry("说明.txt"))
                zos.write("这是一个内置的示例 ZIP 文件，支持直接作为虚拟文件夹浏览与解压。\n".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("notes/design.md"))
                zos.write("# 设计语言\n连续曲率圆角 + 弹簧动效 + 动态取色\n".toByteArray())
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
            val files = dir.listFiles() ?: return@runCatching emptyList()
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
            ZipFile(zipFile).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name.trimStart('/')
                    if (!name.startsWith(normalizedPrefix) || name == normalizedPrefix) continue
                    val remainder = name.removePrefix(normalizedPrefix)
                    val slashIdx = remainder.indexOf('/')
                    if (slashIdx >= 0) {
                        val folderName = remainder.substring(0, slashIdx)
                        if (folderName.isNotEmpty()) {
                            val existing = folders[folderName] ?: 0L
                            folders[folderName] = maxOf(existing, entry.time)
                        }
                    } else if (remainder.isNotEmpty() && !entry.isDirectory) {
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
                                zipEntryPath = name,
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
                val safeName = entryPath.substringAfterLast('/')
                val outDir = File(context.cacheDir, "zip_preview").apply { mkdirs() }
                val outFile = File(outDir, safeName)
                ZipFile(File(zipPath)).use { zf ->
                    val entry = zf.getEntry(entryPath) ?: error("压缩包条目不存在")
                    zf.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
                outFile
            }
        }

    suspend fun loadCategorySummaries(): List<CategorySummary> = withContext(Dispatchers.IO) {
        val counts = mutableMapOf<FileCategory, Int>()
        val sizes = mutableMapOf<FileCategory, Long>()

        if (hasAllFilesAccess()) {
            queryFilesFromMediaStore(null, maxCount = 5000).forEach { item ->
                counts[item.category] = (counts[item.category] ?: 0) + 1
                sizes[item.category] = (sizes[item.category] ?: 0L) + item.sizeBytes
            }
        } else {
            val root = File(primaryRootPath())
            root.walkTopDown().maxDepth(4).forEach { file ->
                if (file.isFile && !file.name.startsWith(".")) {
                    val cat = FileCategory.fromFileName(file.name, false)
                    counts[cat] = (counts[cat] ?: 0) + 1
                    sizes[cat] = (sizes[cat] ?: 0L) + file.length()
                }
            }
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
        maxCount: Int = 300,
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val q = query.trim().lowercase()
        val items = if (hasAllFilesAccess()) {
            queryFilesFromMediaStore(category, maxCount = maxCount * 2)
        } else {
            val root = File(primaryRootPath())
            root.walkTopDown().maxDepth(5)
                .filter { it.isFile && !it.name.startsWith(".") }
                .map { file ->
                    FileItem(
                        path = file.absolutePath,
                        name = file.name,
                        isDirectory = false,
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        category = FileCategory.fromFileName(file.name, false),
                        mimeType = guessMimeType(file.name),
                    )
                }
                .toList()
        }
        items.filter { item ->
            (category == null || item.category == category) &&
                (q.isEmpty() || item.name.lowercase().contains(q))
        }
            .sortedByDescending { it.lastModifiedMs }
            .take(maxCount)
    }

    suspend fun loadRecentFiles(limit: Int = 10): List<FileItem> = withContext(Dispatchers.IO) {
        loadFilesByCategory(category = null, maxCount = limit)
    }

    private fun queryFilesFromMediaStore(category: FileCategory?, maxCount: Int): List<FileItem> {
        val results = mutableListOf<FileItem>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE,
        )
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                "${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

                while (cursor.moveToNext() && results.size < maxCount) {
                    val path = cursor.getString(dataCol) ?: continue
                    val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                    if (name.startsWith(".")) continue
                    val cat = FileCategory.fromFileName(name, false)
                    if (category != null && cat != category) continue
                    // Skip stale MediaStore ghost records whose backing file no longer exists
                    if (hasAllFilesAccess() && !File(path).exists()) continue
                    val size = cursor.getLong(sizeCol)
                    val modified = cursor.getLong(modCol) * 1000L
                    val mime = cursor.getString(mimeCol) ?: guessMimeType(name)
                    results.add(
                        FileItem(
                            path = path,
                            name = name,
                            isDirectory = false,
                            sizeBytes = size,
                            lastModifiedMs = modified,
                            category = cat,
                            mimeType = mime,
                        ),
                    )
                }
            }
        }
        return results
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
        val largeThreshold = 50L * 1024L * 1024L

        runCatching {
            root.walkTopDown().maxDepth(6).onEnter { dir ->
                dir.canRead() && (dir.name != "Android" || dir.parentFile == root)
            }.forEach { file ->
                if (file.isDirectory) {
                    if (file != root && file.canRead() && (file.list()?.isEmpty() == true)) {
                        emptyFolders++
                    }
                } else {
                    val len = file.length()
                    val lower = file.name.lowercase()
                    val isLarge = len >= largeThreshold
                    val isTemp = lower.endsWith(".tmp") || lower.endsWith(".log") || lower.endsWith(".bak") || lower.endsWith(".cache")
                    val isApk = lower.endsWith(".apk")
                    if (isLarge || isTemp || isApk) {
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
                        if (isTemp) {
                            cleanableList.add(item)
                            tempCount++
                            tempBytes += len
                        } else if (isApk) {
                            cleanableList.add(item)
                            apkCount++
                            apkBytes += len
                        }
                    }
                }
            }
        }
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
            val target = File(parentPath, name.trim())
            require(name.isNotBlank()) { "名称不能为空" }
            require(!target.exists()) { "同名文件夹已存在" }
            check(target.mkdirs()) { "创建文件夹失败" }
            target
        }
    }

    suspend fun createTextFile(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = name.trim()
            require(clean.isNotBlank()) { "名称不能为空" }
            val target = File(parentPath, clean)
            require(!target.exists()) { "同名文件已存在" }
            check(target.createNewFile()) { "创建文件失败" }
            target
        }
    }

    suspend fun rename(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(path)
            val clean = newName.trim()
            require(clean.isNotBlank()) { "名称不能为空" }
            val dest = File(src.parentFile, clean)
            require(!dest.exists()) { "目标名称已存在" }
            check(src.renameTo(dest)) { "重命名失败" }
            dest
        }
    }

    data class DeleteOutcome(
        val deletedPaths: List<String>,
        val failedPaths: List<String>,
    )

    suspend fun deletePaths(paths: List<String>): DeleteOutcome = withContext(Dispatchers.IO) {
        val deleted = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (p in paths) {
            val f = File(p)
            if (!f.exists()) {
                // Already absent on disk; still treat as deleted so stale MediaStore records get cleaned
                deleted.add(p)
            } else if (runCatching { f.deleteRecursively() }.getOrDefault(false) && !f.exists()) {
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

    fun calculateTotalSize(paths: List<String>): Long {
        var total = 0L
        for (p in paths) {
            val f = File(p)
            if (f.isDirectory) {
                f.walkTopDown().forEach { if (it.isFile) total += it.length() }
            } else if (f.isFile) {
                total += f.length()
            }
        }
        return total
    }

    fun uniqueTarget(parent: File, desiredName: String): File {
        var candidate = File(parent, desiredName)
        if (!candidate.exists()) return candidate
        val dot = desiredName.lastIndexOf('.')
        val base = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(parent, "$base ($index)$ext")
            index++
        }
        return candidate
    }

    fun copyFileRecursive(
        src: File,
        dest: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        if (isCancelled()) return
        if (src.isDirectory) {
            dest.mkdirs()
            src.listFiles()?.forEach { child ->
                copyFileRecursive(child, File(dest, child.name), onBytes, isCancelled)
            }
        } else {
            dest.parentFile?.mkdirs()
            val buf = ByteArray(64 * 1024)
            BufferedInputStream(FileInputStream(src)).use { input ->
                BufferedOutputStream(FileOutputStream(dest)).use { output ->
                    while (!isCancelled()) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        onBytes(read.toLong())
                    }
                }
            }
        }
    }

    fun compressPathsToZip(
        paths: List<String>,
        outputZip: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        val buf = ByteArray(64 * 1024)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            fun add(file: File, base: String) {
                if (isCancelled()) return
                val entryName = if (base.isEmpty()) file.name else "$base/${file.name}"
                if (file.isDirectory) {
                    val children = file.listFiles().orEmpty()
                    if (children.isEmpty()) {
                        zos.putNextEntry(ZipEntry("$entryName/"))
                        zos.closeEntry()
                    } else {
                        children.forEach { add(it, entryName) }
                    }
                } else {
                    zos.putNextEntry(ZipEntry(entryName))
                    BufferedInputStream(FileInputStream(file)).use { input ->
                        while (!isCancelled()) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            zos.write(buf, 0, read)
                            onBytes(read.toLong())
                        }
                    }
                    zos.closeEntry()
                }
            }
            paths.map(::File).filter(File::exists).forEach { add(it, "") }
        }
    }

    fun extractZipArchive(
        zipFile: File,
        destDir: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ) {
        destDir.mkdirs()
        val destCanonical = destDir.canonicalPath
        val buf = ByteArray(64 * 1024)
        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements() && !isCancelled()) {
                val entry = entries.nextElement()
                val out = File(destDir, entry.name)
                if (!out.canonicalPath.startsWith(destCanonical)) continue // Zip Slip guard
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    zf.getInputStream(entry).use { input ->
                        BufferedOutputStream(FileOutputStream(out)).use { output ->
                            while (!isCancelled()) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                onBytes(read.toLong())
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun computeMd5(path: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(64 * 1024)
            FileInputStream(File(path)).use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    }

    suspend fun readExif(path: String): ExifMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            val exif = ExifInterface(path)
            val entries = buildList {
                val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                if (w > 0 && h > 0) add("分辨率" to "$w × $h")
                exif.getAttribute(ExifInterface.TAG_MAKE)?.let { add("设备制造商" to it) }
                exif.getAttribute(ExifInterface.TAG_MODEL)?.let { add("设备型号" to it) }
                exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { add("光圈" to "f/$it") }
                exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.let { add("曝光时间" to "${it}s") }
                exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { add("ISO" to it) }
                exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { add("焦距" to it) }
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { add("拍摄时间" to it) }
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
                        ?.toLongOrNull()?.let { add("时长" to FileFormatters.formatDuration(it)) }
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    if (!w.isNullOrBlank() && !h.isNullOrBlank()) add("分辨率" to "$w × $h")
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toLongOrNull()?.let { add("码率" to "${it / 1000} kbps") }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { it.isNotBlank() }?.let { add("艺术家" to it) }
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.takeIf { it.isNotBlank() }?.let { add("专辑" to it) }
                }
            } finally {
                retriever.release()
            }
        }.getOrDefault(emptyList())
    }

    suspend fun readApkInfo(path: String): ApkMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            val pm = context.packageManager
            val flags = PackageManager.GET_PERMISSIONS
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(path, flags)
            } ?: return@runCatching null
            val appInfo = info.applicationInfo?.apply {
                sourceDir = path
                publicSourceDir = path
            }
            val label = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: info.packageName
            ApkMetadata(
                appName = label,
                packageName = info.packageName,
                versionName = info.versionName ?: "未知",
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong(),
                minSdk = appInfo?.minSdkVersion ?: 0,
                permissions = info.requestedPermissions?.toList().orEmpty(),
            )
        }.getOrNull()
    }

    fun openWithExternalApp(path: String): Boolean = runCatching {
        val file = File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = guessMimeType(file.name)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "打开方式").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun shareFiles(paths: List<String>): Boolean = runCatching {
        val uris = ArrayList(
            paths.mapNotNull { p ->
                val f = File(p)
                if (f.isFile) FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f) else null
            },
        )
        if (uris.isEmpty()) return@runCatching false
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = guessMimeType(paths.first())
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
        context.startActivity(Intent.createChooser(intent, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun installApk(path: String): Boolean = runCatching {
        val file = File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun remotePreviewCacheFile(
        connectionId: String,
        remotePath: String,
        fileName: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
    ): File {
        val rawKey = "$connectionId|$remotePath|$sizeBytes|$lastModifiedMs"
        val hash = MessageDigest.getInstance("MD5")
            .digest(rawKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        val safeName = fileName.replace('/', '_').replace('\\', '_').ifBlank { "file" }
        val dir = File(File(context.cacheDir, "remote_preview"), hash).apply { mkdirs() }
        return File(dir, safeName)
    }

    fun trimRemotePreviewCache(maxTotalBytes: Long = 200L * 1024L * 1024L) {
        val root = File(context.cacheDir, "remote_preview")
        if (!root.exists()) return
        val files = root.walkTopDown().filter { it.isFile }.toList()
        var total = files.sumOf { it.length() }
        if (total <= maxTotalBytes) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total <= maxTotalBytes) return
            val len = f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) {
                total -= len
                val parent = f.parentFile
                if (parent != null && parent != root && parent.list().isNullOrEmpty()) {
                    parent.delete()
                }
            }
        }
    }

    fun guessMimeType(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        guessCanonicalMimeType(name)?.let { return it }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }
}
