package com.origami.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import com.origami.files.ui.theme.FileCategory
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer

data class MultiFormatThumbRequest(
    val path: String,
    val category: FileCategory,
    val lastModifiedMs: Long = 0L,
) {
    fun cacheKey(): String = "thumb:${category.name}:$path:$lastModifiedMs"
}

data class SmbImageRequest(
    val connectionId: String,
    val remotePath: String,
    val maxDimensionPx: Int = PREVIEW_MAX_DIM_PX,
    val lastModifiedMs: Long = 0L,
    val isThumbnail: Boolean = false,
    val priority: SmbReadPriority = SmbReadPriority.HIGH,
    val protocol: RemoteProtocol = RemoteProtocol.SMB,
) {
    // Exclude priority so a prefetched image immediately hits RAM cache when promoted to HIGH
    fun cacheKey(): String = "${protocol.uriScheme}:$connectionId:$remotePath:$maxDimensionPx:$lastModifiedMs"

    companion object {
        const val THUMB_MAX_DIM_PX = 240
        const val PREVIEW_MAX_DIM_PX = 2048

        fun thumbCacheKey(
            connectionId: String,
            remotePath: String,
            lastModifiedMs: Long,
            protocol: RemoteProtocol = RemoteProtocol.SMB,
        ): String = "${protocol.uriScheme}:$connectionId:$remotePath:$THUMB_MAX_DIM_PX:$lastModifiedMs"
    }
}

data class RootImageRequest(
    val path: String,
    val maxDimensionPx: Int = SmbImageRequest.PREVIEW_MAX_DIM_PX,
    val lastModifiedMs: Long = 0L,
    val isThumbnail: Boolean = false,
) {
    fun cacheKey(): String = "root:$path:$maxDimensionPx:$lastModifiedMs"
}

class SmbImageKeyer : Keyer<SmbImageRequest> {
    override fun key(data: SmbImageRequest, options: Options): String = data.cacheKey()
}

class RootImageKeyer : Keyer<RootImageRequest> {
    override fun key(data: RootImageRequest, options: Options): String = data.cacheKey()
}

class MultiFormatThumbKeyer : Keyer<MultiFormatThumbRequest> {
    override fun key(data: MultiFormatThumbRequest, options: Options): String = data.cacheKey()
}

internal fun isJpegHeader(bytes: ByteArray): Boolean =
    bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()

internal fun calculateInSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    maxDimensionPx: Int,
): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || maxDimensionPx <= 0) return 1
    var sampleSize = 1
    val maxSrc = maxOf(srcWidth, srcHeight)
    while (maxSrc / (sampleSize * 2) >= maxDimensionPx) {
        sampleSize *= 2
    }
    if (maxSrc / sampleSize > (maxDimensionPx * 3) / 2) {
        sampleSize *= 2
    }
    return sampleSize
}

private fun applyExifOrientation(raw: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        else -> return raw
    }
    return runCatching {
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        rotated
    }.getOrDefault(raw)
}

/**
 * Single-pass hardware-backed ImageDecoder (API 28+): decodes, downscales via IDCT,
 * and applies EXIF orientation natively with no intermediate full-size Bitmap copy.
 */
private fun decodeWithImageDecoder(
    bytes: ByteArray,
    maxDimensionPx: Int,
): Bitmap? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    return runCatching {
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val maxSide = maxOf(w, h)
            if (maxSide > maxDimensionPx && maxSide > 0) {
                val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
        }
    }.getOrNull()
}

internal fun decodeExifEmbeddedThumbnail(headerBytes: ByteArray): Bitmap? {
    if (!isJpegHeader(headerBytes)) return null
    return runCatching {
        val exif = ExifInterface(ByteArrayInputStream(headerBytes))
        val thumbBytes = exif.thumbnailBytes ?: return@runCatching null
        if (thumbBytes.isEmpty()) return@runCatching null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = BitmapFactory.decodeByteArray(thumbBytes, 0, thumbBytes.size, opts)
            ?: return@runCatching null
        if (bmp.width < 64 || bmp.height < 64) {
            bmp.recycle()
            return@runCatching null
        }
        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
        applyExifOrientation(bmp, orientation)
    }.getOrNull()
}

internal fun decodeSampledBitmapWithExif(
    bytes: ByteArray,
    maxDimensionPx: Int,
    preferRgb565: Boolean = false,
): Bitmap? {
    // Prefer native single-pass ImageDecoder (API 28+) for HD previews and non-RGB565 formats
    if (!preferRgb565 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        decodeWithImageDecoder(bytes, maxDimensionPx)?.let { return it }
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
    val useRgb565 = preferRgb565 && isJpegHeader(bytes)
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = if (useRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
    }
    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null

    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(bytes))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    return applyExifOrientation(raw, orientation)
}

class SmbImageFetcher(
    private val smbRepository: SmbRepository,
    private val ftpSftpRepository: FtpSftpRepository,
    private val data: SmbImageRequest,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val isSmb = data.protocol == RemoteProtocol.SMB
        val bmp = if (data.isThumbnail) {
            val res = if (isSmb) {
                smbRepository.readImageThumbnailOrFull(
                    connectionId = data.connectionId,
                    remotePath = data.remotePath,
                    maxHeaderBytes = 64 * 1024,
                    maxFullBytes = 16 * 1024 * 1024,
                    tryDecodeHeader = { headerBytes -> decodeExifEmbeddedThumbnail(headerBytes) },
                    decodeFull = { fullBytes ->
                        decodeSampledBitmapWithExif(
                            bytes = fullBytes,
                            maxDimensionPx = data.maxDimensionPx,
                            preferRgb565 = true,
                        )
                    },
                )
            } else {
                ftpSftpRepository.readImageThumbnailOrFull(
                    connectionId = data.connectionId,
                    remotePath = data.remotePath,
                    maxHeaderBytes = 64 * 1024,
                    maxFullBytes = 16 * 1024 * 1024,
                    tryDecodeHeader = { headerBytes -> decodeExifEmbeddedThumbnail(headerBytes) },
                    decodeFull = { fullBytes ->
                        decodeSampledBitmapWithExif(
                            bytes = fullBytes,
                            maxDimensionPx = data.maxDimensionPx,
                            preferRgb565 = true,
                        )
                    },
                )
            }
            res.getOrNull()
        } else {
            val bytes = if (isSmb) {
                smbRepository.readFileBytesInMemory(
                    connectionId = data.connectionId,
                    remotePath = data.remotePath,
                    maxBytes = 64 * 1024 * 1024,
                    priority = data.priority,
                )
            } else {
                ftpSftpRepository.readFileBytesInMemory(
                    connectionId = data.connectionId,
                    remotePath = data.remotePath,
                    maxBytes = 64 * 1024 * 1024,
                    priority = data.priority,
                )
            }.getOrNull() ?: return null
            decodeSampledBitmapWithExif(
                bytes = bytes,
                maxDimensionPx = data.maxDimensionPx,
                preferRgb565 = false,
            )
        } ?: return null

        return ImageFetchResult(
            image = bmp.asImage(),
            isSampled = true,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory(
        private val smbRepository: SmbRepository,
        private val ftpSftpRepository: FtpSftpRepository,
    ) : Fetcher.Factory<SmbImageRequest> {
        override fun create(
            data: SmbImageRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = SmbImageFetcher(smbRepository, ftpSftpRepository, data)
    }
}

class RootImageFetcher(
    private val rootRepository: RootRepository,
    private val data: RootImageRequest,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val bytes = rootRepository.readFileBytes(
            path = data.path,
            maxBytes = if (data.isThumbnail || data.maxDimensionPx <= 512) 24 * 1024 * 1024 else 64 * 1024 * 1024,
        ).getOrNull() ?: return null
        val bmp = decodeSampledBitmapWithExif(
            bytes = bytes,
            maxDimensionPx = data.maxDimensionPx,
            preferRgb565 = data.isThumbnail,
        ) ?: return null
        return ImageFetchResult(
            image = bmp.asImage(),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    class Factory(private val rootRepository: RootRepository) : Fetcher.Factory<RootImageRequest> {
        override fun create(
            data: RootImageRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = RootImageFetcher(rootRepository, data)
    }
}

class MultiFormatThumbnailFetcher(
    private val context: Context,
    private val data: MultiFormatThumbRequest,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val file = File(data.path)
        if (!file.exists() || !file.isFile) return null
        val bitmap: Bitmap = when (data.category) {
            FileCategory.VIDEO -> decodeVideoFrame(data.path)
            FileCategory.AUDIO -> decodeAudioCover(data.path)
            FileCategory.PDF -> decodePdfFirstPage(file)
            FileCategory.APK -> decodeApkIcon(data.path)
            else -> return null
        } ?: return null

        return ImageFetchResult(
            image = bitmap.asImage(),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    private fun decodeVideoFrame(path: String): Bitmap? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
        } finally {
            retriever.release()
        }
    }.getOrNull()

    private fun decodeAudioCover(path: String): Bitmap? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            val bytes = retriever.embeddedPicture ?: return@runCatching null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } finally {
            retriever.release()
        }
    }.getOrNull()

    private fun decodePdfFirstPage(file: File): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount <= 0) return@runCatching null
                renderer.openPage(0).use { page ->
                    val maxDim = 320
                    val scale = maxDim.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }.getOrNull()

    private fun decodeApkIcon(path: String): Bitmap? = runCatching {
        val pm = context.packageManager
        val pkgInfo = pm.getPackageArchiveInfo(path, 0) ?: return@runCatching null
        val appInfo = pkgInfo.applicationInfo?.apply {
            sourceDir = path
            publicSourceDir = path
        } ?: return@runCatching null
        drawableToBitmap(pm.getApplicationIcon(appInfo))
    }.getOrNull()

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 128
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        return bmp
    }

    class Factory(private val context: Context) : Fetcher.Factory<MultiFormatThumbRequest> {
        override fun create(
            data: MultiFormatThumbRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = MultiFormatThumbnailFetcher(context, data)
    }
}

object OrigamiImageLoader {
    fun create(
        context: Context,
        smbRepository: SmbRepository,
        ftpSftpRepository: FtpSftpRepository,
        rootRepository: RootRepository,
    ): ImageLoader = ImageLoader.Builder(context)
        .memoryCache {
            MemoryCache.Builder()
                .maxSizePercent(context, 0.25)
                .build()
        }
        .components {
            add(SmbImageKeyer())
            add(RootImageKeyer())
            add(MultiFormatThumbKeyer())
            add(SmbImageFetcher.Factory(smbRepository, ftpSftpRepository))
            add(RootImageFetcher.Factory(rootRepository))
            add(MultiFormatThumbnailFetcher.Factory(context))
        }
        .build()
}
