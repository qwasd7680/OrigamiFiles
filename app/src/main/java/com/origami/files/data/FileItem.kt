package com.origami.files.data

import androidx.compose.runtime.Immutable
import com.origami.files.ui.theme.FileCategory

enum class SortField(val label: String) {
    NAME("名称"),
    DATE("修改时间"),
    SIZE("大小"),
    TYPE("类型"),
}

@Immutable
data class FileItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val category: FileCategory = FileCategory.fromFileName(name, isDirectory),
    val childCount: Int? = null,
    val mimeType: String? = null,
    val durationMs: Long? = null,
    val isVirtualZipEntry: Boolean = false,
    val zipContainerPath: String? = null,
    val zipEntryPath: String? = null,
    val isRemoteSmb: Boolean = false,
    val remoteProtocol: RemoteProtocol? = null,
    val remoteSource: String = "",
    val smbConnectionId: String? = null,
    val smbRelativePath: String? = null,
    val isRootProtected: Boolean = false,
    val permissions: String? = null,
) {
    val extension: String
        get() = if (isDirectory) "" else name.substringAfterLast('.', "").lowercase()

    val isHidden: Boolean
        get() = name.startsWith(".")

    val isArchive: Boolean
        get() = !isDirectory && extension == "zip"
}

@Immutable
data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val rootPath: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val isPrimary: Boolean = true,
    val isRemovable: Boolean = false,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val usedPercent: Int get() = (usedFraction * 100f).toInt()
    val isLowSpace: Boolean get() = totalBytes > 0L && (freeBytes.toFloat() / totalBytes.toFloat()) < 0.10f
}

@Immutable
data class CategorySummary(
    val category: FileCategory,
    val count: Int,
    val totalBytes: Long,
)

enum class StorageInsightKind(val title: String) {
    LARGE_FILES("大文件 (>50MB)"),
    CLEANABLE("可清理 / 安装包"),
}

@Immutable
data class StorageScanResult(
    val largeFilesCount: Int = 0,
    val largeFilesBytes: Long = 0L,
    val tempFilesCount: Int = 0,
    val tempFilesBytes: Long = 0L,
    val apkCount: Int = 0,
    val apkBytes: Long = 0L,
    val emptyFoldersCount: Int = 0,
    val largeFiles: List<FileItem> = emptyList(),
    val cleanableFiles: List<FileItem> = emptyList(),
    val scannedAtMs: Long = 0L,
) {
    val reclaimableBytes: Long get() = tempFilesBytes + apkBytes
}

enum class ClipboardMode {
    COPY,
    MOVE,
}

@Immutable
data class ClipboardState(
    val mode: ClipboardMode,
    val paths: List<String>,
)

enum class TransferType(val label: String) {
    COPY("复制"),
    MOVE("移动"),
    COMPRESS("压缩"),
    EXTRACT("解压"),
    DOWNLOAD("下载"),
    DELETE("删除"),
}

enum class TransferStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Immutable
data class TransferTask(
    val id: String,
    val title: String,
    val type: TransferType,
    val category: FileCategory,
    val bytesProcessed: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: TransferStatus = TransferStatus.RUNNING,
    val errorMessage: String? = null,
) {
    val active: Boolean get() = status == TransferStatus.RUNNING || status == TransferStatus.QUEUED
    val progress: Float
        get() = if (totalBytes > 0L) (bytesProcessed.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val progressPercent: Int
        get() = (progress * 100f).toInt().coerceIn(0, 100)
    val etaSeconds: Long
        get() = if (speedBytesPerSec > 0L && totalBytes > bytesProcessed) {
            (totalBytes - bytesProcessed) / speedBytesPerSec
        } else 0L
}

enum class BannerTone {
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
}

@Immutable
data class AppBannerMessage(
    val id: Long,
    val message: String,
    val tone: BannerTone = BannerTone.INFO,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

@Immutable
data class ExifMetadata(
    val entries: List<Pair<String, String>>,
)

@Immutable
data class ApkMetadata(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val permissions: List<String>,
)

internal fun List<FileItem>.matchingNames(query: String): List<FileItem> {
    val filter = query.trim()
    return if (filter.isEmpty()) this else filter { it.name.contains(filter, ignoreCase = true) }
}
