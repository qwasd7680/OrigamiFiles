package com.origami.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import com.origami.files.ui.theme.FileCategory
import java.io.ByteArrayInputStream
import java.io.File

data class MultiFormatThumbRequest(
    val path: String,
    val category: FileCategory,
)

data class SmbImageRequest(
    val connectionId: String,
    val remotePath: String,
    val maxDimensionPx: Int = 2560,
)

data class RootImageRequest(
    val path: String,
    val maxDimensionPx: Int = 2560,
)

internal fun decodeSampledBitmapWithExif(
    bytes: ByteArray,
    maxDimensionPx: Int,
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (
        bounds.outWidth / sampleSize > maxDimensionPx * 2 ||
        bounds.outHeight / sampleSize > maxDimensionPx * 2
    ) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null

    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(bytes))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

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
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    }.getOrDefault(raw)
}

class SmbImageFetcher(
    private val smbRepository: SmbRepository,
    private val data: SmbImageRequest,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val bytes = smbRepository.readFileBytesInMemory(
            connectionId = data.connectionId,
            remotePath = data.remotePath,
            maxBytes = if (data.maxDimensionPx <= 512) 24 * 1024 * 1024 else 64 * 1024 * 1024,
        ).getOrNull() ?: return null
        val bmp = decodeSampledBitmapWithExif(bytes, data.maxDimensionPx) ?: return null
        return ImageFetchResult(
            image = bmp.asImage(),
            isSampled = true,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory(private val smbRepository: SmbRepository) : Fetcher.Factory<SmbImageRequest> {
        override fun create(
            data: SmbImageRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = SmbImageFetcher(smbRepository, data)
    }
}

class RootImageFetcher(
    private val rootRepository: RootRepository,
    private val data: RootImageRequest,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val bytes = rootRepository.readFileBytes(
            path = data.path,
            maxBytes = if (data.maxDimensionPx <= 512) 24 * 1024 * 1024 else 64 * 1024 * 1024,
        ).getOrNull() ?: return null
        val bmp = decodeSampledBitmapWithExif(bytes, data.maxDimensionPx) ?: return null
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
        rootRepository: RootRepository,
    ): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(SmbImageFetcher.Factory(smbRepository))
            add(RootImageFetcher.Factory(rootRepository))
            add(MultiFormatThumbnailFetcher.Factory(context))
        }
        .build()
}
