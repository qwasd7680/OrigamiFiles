package com.origami.files.data

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.origami.files.R
import com.origami.files.data.archive.ArchiveFormat
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory

enum class SortField(@StringRes val labelRes: Int) {
    NAME(R.string.sort_name),
    DATE(R.string.sort_date),
    SIZE(R.string.sort_size),
    TYPE(R.string.sort_type);

    val label: String get() = AppStrings.get(labelRes)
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
    val isSymbolicLink: Boolean = false,
    val isRootProtected: Boolean = false,
    val permissions: String? = null,
    val mediaTitle: String? = null,
    val mediaArtist: String? = null,
    val mediaAlbum: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val copyright: String? = null,
) {
    val extension: String
        get() = if (isDirectory) "" else FileCategory.extensionOf(name)

    val isApkPackage: Boolean
        get() = !isDirectory && FileCategory.isApkPackageFileName(name)

    val isIpaPackage: Boolean
        get() = !isDirectory && name.endsWith(".ipa", ignoreCase = true)

    val canShareNearby: Boolean
        get() = !isDirectory && !isVirtualZipEntry && !isRemoteSmb && !isRootProtected && !isSymbolicLink

    val isSplitApkArchive: Boolean
        get() = !isDirectory && FileCategory.isSplitApkArchive(name)

    val isPreviewableFont: Boolean
        get() = !isDirectory && FileCategory.fromExtension(extension) == FileCategory.FONT

    val displayMediaTitle: String
        get() = mediaTitle?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.').ifBlank { name }

    val isHidden: Boolean
        get() = name.startsWith(".")

    val isArchive: Boolean
        get() = !isDirectory && ArchiveFormat.fromName(name) != null

    val isRemoteArchive: Boolean
        get() = isRemoteSmb && isArchive

    val sizeLabel: String
        get() = if (isVirtualZipEntry && sizeBytes < 0L) "—" else FileFormatters.formatBytes(sizeBytes)

    val canExtractHere: Boolean
        get() = isArchive && !isVirtualZipEntry && !isRemoteSmb && !isRootProtected && !isSymbolicLink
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

enum class StorageInsightKind(@StringRes val titleRes: Int) {
    LARGE_FILES(R.string.insight_large_files),
    CLEANABLE(R.string.insight_cleanable);

    val title: String get() = AppStrings.get(titleRes)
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
    val fromRoot: Boolean = false,
    val mode: ClipboardMode,
    val items: List<FileItem>,
) {
    val paths get() = items.map { it.path }
    val isRemote get() = items.first().isRemoteSmb

    fun alreadyAt(destination: String, connectionId: String?): Boolean {
        if (mode != ClipboardMode.MOVE || items.isEmpty()) return false
        return if (connectionId == null) {
            val parent = StorageScanPruner.normalizePath(destination)
            items.all { item ->
                val source = item.path.substringBeforeLast('/').ifEmpty { "/" }
                !item.isRemoteSmb && StorageScanPruner.normalizePath(source) == parent
            }
        } else {
            val parent = SmbPathUtils.normalize(destination)
            items.all {
                it.smbConnectionId == connectionId && it.smbRelativePath != null &&
                    SmbPathUtils.parentPath(it.smbRelativePath) == parent
            }
        }
    }
}

enum class TransferType(@StringRes val labelRes: Int) {
    COPY(R.string.transfer_copy),
    MOVE(R.string.transfer_move),
    COMPRESS(R.string.transfer_compress),
    EXTRACT(R.string.transfer_extract),
    DOWNLOAD(R.string.transfer_download),
    UPLOAD(R.string.transfer_upload),
    QUICK_SEND(R.string.nearby_send),
    QUICK_RECEIVE(R.string.nearby_receive),
    DELETE(R.string.transfer_delete);

    val label: String get() = AppStrings.get(labelRes)
}

enum class TransferStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

/** Published local output. Copies and archives reuse the download result surface. */
@Immutable
data class SavedDownload(
    val path: String,
    val isDirectory: Boolean,
    val itemCount: Int = 1,
    val pending: Boolean = true,
    val operation: TransferType = TransferType.DOWNLOAD,
    val renamedCount: Int = 0,
    val offerShare: Boolean = false,
) {
    val actionLabel: Int get() = when {
        offerShare -> R.string.common_share
        openParent -> R.string.transfer_open_location
        else -> R.string.download_open_now
    }

    val openParent: Boolean get() = operation == TransferType.COPY || operation == TransferType.MOVE

    fun openTarget(): SavedDownload {
        if (!openParent || itemCount > 1) return this
        return copy(path = java.io.File(path).parent ?: path, isDirectory = true)
    }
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
    val archivePath: String? = null,
    val inPlace: Boolean = false,
    val bytesFreed: Long = 0L,
    val downloadBatchId: String? = null,
    val savedDownload: SavedDownload? = null,
) {
    val active: Boolean get() = status == TransferStatus.RUNNING || status == TransferStatus.QUEUED
    val progress: Float
        get() = if (totalBytes > 0L) (bytesProcessed.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val progressPercent: Int
        get() = (progress * 100f).toInt().coerceIn(0, 100)
    val progressLabel: String
        get() = when {
            inPlace && totalBytes <= 0 -> AppStrings.get(R.string.archive_verifying)
            totalBytes <= 0 -> FileFormatters.formatBytes(bytesProcessed)
            else -> "$progressPercent%"
        }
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
    val targetSdk: Int = 0,
    val abis: List<String> = emptyList(),
    val installedCompare: ApkInstalledCompare = ApkInstalledCompare(ApkInstallRelation.NOT_INSTALLED),
    val permissions: List<String>,
    val sha256: String = "",
)

internal fun List<FileItem>.matchingNames(query: String): List<FileItem> {
    val filter = query.trim()
    return if (filter.isEmpty()) this else filter { it.name.contains(filter, ignoreCase = true) }
}
