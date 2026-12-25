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
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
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
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class MultiFormatThumbRequest(
    val path: String,
    val category: FileCategory,
    val lastModifiedMs: Long = 0L,
) {
    fun cacheKey(): String = "thumb:${category.name}:$path:$lastModifiedMs"
}

data class RemoteMediaThumbRequest(
    val connectionId: String,
    val remotePath: String,
    val category: FileCategory,
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val protocol: RemoteProtocol = RemoteProtocol.SMB,
    val source: String = "",
) {
    fun cacheKey(): String = "rmthumb:${protocol.uriScheme}:${category.name}:$connectionId:$remotePath:$source:$sizeBytes:$lastModifiedMs"
}

data class SmbImageRequest(
    val connectionId: String,
    val remotePath: String,
    val maxDimensionPx: Int = PREVIEW_MAX_DIM_PX,
    val lastModifiedMs: Long = 0L,
    val isThumbnail: Boolean = false,
    val priority: SmbReadPriority = SmbReadPriority.HIGH,
    val protocol: RemoteProtocol = RemoteProtocol.SMB,
    val sizeBytes: Long = 0L,
    val source: String = "",
) {
    val version: String get() = "$source:$sizeBytes:$lastModifiedMs"

    // Exclude priority so a prefetched image immediately hits RAM cache when promoted to HIGH
    fun cacheKey(): String = "${protocol.uriScheme}:$connectionId:$remotePath:$maxDimensionPx:$version"

    companion object {
        const val THUMB_MAX_DIM_PX = 240
        const val PREVIEW_MAX_DIM_PX = 2048

        fun thumbCacheKey(
            connectionId: String,
            remotePath: String,
            lastModifiedMs: Long,
            protocol: RemoteProtocol = RemoteProtocol.SMB,
        ): String = "${protocol.uriScheme}:$connectionId:$remotePath:$THUMB_MAX_DIM_PX::0:$lastModifiedMs"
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

data class RemoteHttpImageRequest(
    val url: String,
    val maxDimensionPx: Int = 640,
) {
    fun cacheKey(): String = "httpimg:$maxDimensionPx:$url"
}

class SmbImageKeyer : Keyer<SmbImageRequest> {
    override fun key(data: SmbImageRequest, options: Options): String = data.cacheKey()
}

class RootImageKeyer : Keyer<RootImageRequest> {
    override fun key(data: RootImageRequest, options: Options): String = data.cacheKey()
}

class RemoteHttpImageKeyer : Keyer<RemoteHttpImageRequest> {
    override fun key(data: RemoteHttpImageRequest, options: Options): String = data.cacheKey()
}

class MultiFormatThumbKeyer : Keyer<MultiFormatThumbRequest> {
    override fun key(data: MultiFormatThumbRequest, options: Options): String = data.cacheKey()
}

class RemoteMediaThumbKeyer : Keyer<RemoteMediaThumbRequest> {
    override fun key(data: RemoteMediaThumbRequest, options: Options): String = data.cacheKey()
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
    private val repository: RemoteFileRepository,
    private val data: SmbImageRequest,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val bmp = if (data.isThumbnail) {
            repository.readImageThumbnailOrFull(
                connectionId = data.connectionId,
                remotePath = data.remotePath,
                version = data.version,
                tryDecodeHeader = ::decodeExifEmbeddedThumbnail,
                decodeFull = { decodeSampledBitmapWithExif(it, data.maxDimensionPx, preferRgb565 = true) },
            ).getOrNull()
        } else {
            val bytes = repository.readFileBytesInMemory(
                connectionId = data.connectionId,
                remotePath = data.remotePath,
                version = data.version,
                priority = data.priority,
            ).getOrNull() ?: return null
            decodeSampledBitmapWithExif(bytes, data.maxDimensionPx, preferRgb565 = false)
        } ?: return null

        return ImageFetchResult(
            image = bmp.asImage(),
            isSampled = true,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory(
        private val remoteFiles: RemoteFiles,
    ) : Fetcher.Factory<SmbImageRequest> {
        override fun create(
            data: SmbImageRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = SmbImageFetcher(remoteFiles[data.protocol], data)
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
            extractFirstNonBlackFrame(retriever)
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    private fun decodeAudioCover(path: String): Bitmap? = runCatching {
        val file = File(path)
        // 1. Pure-Kotlin header tag reader (supports FLAC / ALAC / M4A / MP3 / OGG / Opus)
        val tagArt = runCatching {
            LocalFileByteSource(file).use { src -> AudioTagReader.read(src).artworkBytes }
        }.getOrNull()
        if (tagArt != null && tagArt.isNotEmpty()) {
            decodeSampledBitmapWithExif(tagArt, 256, preferRgb565 = false)?.let { return@runCatching it }
        }
        // 2. Android MediaMetadataRetriever embedded picture
        val embedded = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(path)
                retriever.embeddedPicture
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()
        if (embedded != null && embedded.isNotEmpty()) {
            decodeSampledBitmapWithExif(embedded, 256, preferRgb565 = false)?.let { return@runCatching it }
        }
        // 3. Same-folder album cover art (cover.jpg, folder.jpg, album.jpg, front.jpg, <song>.jpg)
        findLocalSidecarCover(file)?.let { coverFile ->
            runCatching {
                val bytes = coverFile.readBytes()
                if (bytes.size <= 8 * 1024 * 1024) {
                    decodeSampledBitmapWithExif(bytes, 256, preferRgb565 = false)
                } else null
            }.getOrNull()
        }
    }.getOrNull()

    private fun findLocalSidecarCover(audioFile: File): File? {
        val dir = audioFile.parentFile ?: return null
        val base = audioFile.nameWithoutExtension
        val names = listOf(base, "cover", "folder", "album", "front", "artwork")
        val exts = listOf("jpg", "jpeg", "png", "webp")
        for (n in names) {
            for (e in exts) {
                val f = File(dir, "$n.$e")
                if (f.isFile && f.length() in 1..8 * 1024 * 1024) return f
            }
        }
        return null
    }

    private fun decodePdfFirstPage(file: File): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount <= 0) return@runCatching null
                renderer.openPage(0).use { page ->
                    val maxDim = 320
                    val scale = maxDim.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = createBitmap(w, h, Bitmap.Config.ARGB_8888)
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
        val bmp = createBitmap(w, h, Bitmap.Config.ARGB_8888)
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

internal fun extractFirstNonBlackFrame(retriever: MediaMetadataRetriever): Bitmap? {
    fun grab(timeUs: Long): Bitmap? = if (Build.VERSION.SDK_INT >= 27) {
        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 384, 216)
    } else {
        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }

    val first = grab(0L)
    if (first != null && !isNearlyBlackFrame(first)) return first
    val at1s = grab(1_000_000L)
    if (at1s != null && !isNearlyBlackFrame(at1s)) {
        first?.recycle()
        return at1s
    }
    val at3s = grab(3_000_000L)
    if (at3s != null) {
        first?.recycle()
        at1s?.recycle()
        return at3s
    }
    return first ?: at1s ?: runCatching { retriever.frameAtTime }.getOrNull()
}

private fun isNearlyBlackFrame(bmp: Bitmap): Boolean {
    val w = bmp.width
    val h = bmp.height
    if (w < 8 || h < 8) return false
    var samples = 0
    var dark = 0
    for (y in 1..4) {
        for (x in 1..4) {
            val px = bmp.getPixel((w * x) / 5, (h * y) / 5)
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            samples++
            if (r < 18 && g < 18 && b < 18) dark++
        }
    }
    return dark >= samples - 1
}

/**
 * Coordinates background remote video thumbnail probes with active ExoPlayer initialization
 * so MediaMetadataRetriever never competes with live playback for SMB bandwidth or decoders.
 */
object PlaybackProbeGate {
    private val initializing = MutableStateFlow(false)

    fun setInitializing(active: Boolean) {
        initializing.value = active
    }

    suspend fun awaitReady(timeoutMs: Long = 6_000L) {
        if (!initializing.value) return
        withTimeoutOrNull(timeoutMs) {
            initializing.first { !it }
        }
    }
}

/**
 * Persistent bounded JPEG disk cache for remote media thumbnails so revisiting a folder
 * loads covers instantaneously with zero SMB/FTP/SFTP requests.
 */
private class RemoteThumbDiskCache(context: Context) {
    private val dir = File(context.cacheDir, "origami_media_thumbs")
    private val maxFiles = 320

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
        return File(dir, "$hex.jpg")
    }

    fun get(key: String): Bitmap? = runCatching {
        val f = fileFor(key)
        if (!f.isFile || f.length() <= 0L) return null
        BitmapFactory.decodeFile(f.absolutePath)?.also {
            f.setLastModified(System.currentTimeMillis())
        }
    }.getOrNull()

    fun put(key: String, bitmap: Bitmap) {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val target = fileFor(key)
            val tmp = File.createTempFile("thumb-", ".tmp", dir)
            try {
                FileOutputStream(tmp).use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out))
                }
                java.nio.file.Files.move(tmp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } finally {
                tmp.delete()
            }
            pruneIfNeeded()
        }
    }

    private fun pruneIfNeeded() {
        val files = dir.listFiles { f -> f.isFile && f.extension == "jpg" } ?: return
        if (files.size <= maxFiles) return
        files.sortedBy { it.lastModified() }
            .take(files.size - maxFiles)
            .forEach { runCatching { it.delete() } }
    }
}

/**
 * Bounded single-handle random-access MediaDataSource for remote SMB / FTP / SFTP videos.
 * Reuses ONE open file handle with a 128 KB LRU block cache (no prefetch waste, no per-seek
 * CREATE/QUERY_INFO/CLOSE storm) and aborts immediately when scrolled away.
 */
private class RemoteMediaMetadataDataSource(
    private val repository: RemoteFileRepository,
    private val connectionId: String,
    private val remotePath: String,
    private val knownSize: Long,
    private val maxTotalBytesRead: Long = 8L * 1024L * 1024L,
) : MediaDataSource() {
    private val lock = Any()
    private val cancelled = AtomicBoolean(false)
    private val blockSize = 128 * 1024
    private val maxBlocks = 8 // max 1 MB RAM per active probe
    private val blocks = object : LinkedHashMap<Long, ByteArray>(maxBlocks + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean =
            size > maxBlocks
    }
    private var handle: RemoteRandomAccessHandle? = null
    private var totalReadBytes: Long = 0L
    private var resolvedSize: Long = knownSize
    @Volatile
    var hadTransportError: Boolean = false
        private set

    fun cancel() {
        cancelled.set(true)
    }

    private fun ensureHandleLocked(): RemoteRandomAccessHandle {
        handle?.let { return it }
        val opened = try {
            repository.openRandomAccessProbe(connectionId, remotePath, resolvedSize)
        } catch (t: Throwable) {
            hadTransportError = true
            throw t
        }
        if (resolvedSize <= 0L && opened.totalLength > 0L) {
            resolvedSize = opened.totalLength
        }
        handle = opened
        return opened
    }

    override fun getSize(): Long = synchronized(lock) {
        if (cancelled.get()) return@synchronized -1L
        if (resolvedSize > 0L) return@synchronized resolvedSize
        runCatching {
            ensureHandleLocked()
            resolvedSize
        }.getOrDefault(-1L)
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = synchronized(lock) {
        if (size <= 0 || cancelled.get()) return@synchronized -1
        if (resolvedSize > 0L && position >= resolvedSize) return@synchronized -1
        if (totalReadBytes >= maxTotalBytesRead) return@synchronized -1
        runCatching {
            val blockIndex = position / blockSize
            val offsetInBlock = (position % blockSize).toInt()
            var data = blocks[blockIndex]
            if (data == null) {
                val h = ensureHandleLocked()
                val blockStart = blockIndex * blockSize.toLong()
                val targetLen = if (resolvedSize > 0L) {
                    minOf(blockSize.toLong(), resolvedSize - blockStart).toInt()
                } else {
                    blockSize
                }
                if (targetLen <= 0) return@runCatching -1
                val buf = ByteArray(targetLen)
                var filled = 0
                while (filled < targetLen && !cancelled.get()) {
                    val read = try {
                        h.readAt(blockStart + filled, buf, filled, targetLen - filled)
                    } catch (t: Throwable) {
                        hadTransportError = true
                        throw t
                    }
                    if (read <= 0) break
                    filled += read
                }
                if (cancelled.get() || filled <= 0) return@runCatching -1
                data = if (filled == targetLen) buf else buf.copyOf(filled)
                blocks[blockIndex] = data
                totalReadBytes += filled.toLong()
            }
            if (offsetInBlock >= data.size) return@runCatching -1
            val toCopy = minOf(size, data.size - offsetInBlock)
            System.arraycopy(data, offsetInBlock, buffer, offset, toCopy)
            toCopy
        }.getOrDefault(-1)
    }

    override fun close() = synchronized(lock) {
        cancelled.set(true)
        handle?.let { runCatching { it.close() } }
        handle = null
        blocks.clear()
    }
}

class RemoteMediaThumbFetcher(
    private val context: Context,
    private val repository: RemoteFileRepository,
    private val data: RemoteMediaThumbRequest,
) : Fetcher {
    companion object {
        // With single-handle 128 KB reads and zero prefetch waste, 2 concurrent probes stay fast & light
        private val probeSemaphore = Semaphore(2)
        private val negativeCache: MutableSet<String> = Collections.synchronizedSet(
            Collections.newSetFromMap(
                object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
                        size > 256
                },
            ),
        )
        @Volatile
        private var diskCacheInstance: RemoteThumbDiskCache? = null

        fun clearNegativeCache(connectionId: String? = null) {
            if (connectionId == null) {
                negativeCache.clear()
                return
            }
            val needle = ":$connectionId:"
            synchronized(negativeCache) {
                negativeCache.removeAll { it.contains(needle) }
            }
        }

        private fun diskCache(context: Context): RemoteThumbDiskCache =
            diskCacheInstance ?: synchronized(this) {
                diskCacheInstance ?: RemoteThumbDiskCache(context.applicationContext).also {
                    diskCacheInstance = it
                }
            }
    }

    override suspend fun fetch(): FetchResult? {
        val key = data.cacheKey()
        if (negativeCache.contains(key)) return null

        val cache = diskCache(context)
        val cachedBmp = withContext(Dispatchers.IO) { cache.get(key) }
        if (cachedBmp != null) {
            return ImageFetchResult(
                image = cachedBmp.asImage(),
                isSampled = true,
                dataSource = DataSource.DISK,
            )
        }

        if (data.category == FileCategory.VIDEO) {
            PlaybackProbeGate.awaitReady()
        }
        return probeSemaphore.withPermit {
            currentCoroutineContext().ensureActive()
            val retryCached = withContext(Dispatchers.IO) { cache.get(key) }
            if (retryCached != null) {
                return@withPermit ImageFetchResult(
                    image = retryCached.asImage(),
                    isSampled = true,
                    dataSource = DataSource.DISK,
                )
            }
            if (negativeCache.contains(key)) return@withPermit null
            // Skip remote network probe immediately if server is known offline/unreachable
            if (repository.isRecentlyUnreachable(data.connectionId)) return@withPermit null

            val fetchResult = when (data.category) {
                FileCategory.AUDIO -> withContext(Dispatchers.IO) { fetchRemoteAudioCover() }
                FileCategory.VIDEO -> fetchRemoteVideoFrameCancellable()
                else -> Result.success(null)
            }
            val bmp = fetchResult.getOrNull()
            if (bmp == null) {
                // Only cache "no thumbnail" when the file was actually read without network/transport failure.
                // Never poison negativeCache when SMB/remote server is disconnected!
                if (data.sizeBytes > 0 && fetchResult.isSuccess && currentCoroutineContext().job.isActive && !repository.isRecentlyUnreachable(data.connectionId)) {
                    negativeCache.add(key)
                }
                return@withPermit null
            }
            withContext(Dispatchers.IO) { cache.put(key, bmp) }
            ImageFetchResult(
                image = bmp.asImage(),
                isSampled = true,
                dataSource = DataSource.NETWORK,
            )
        }
    }

    private fun fetchRemoteAudioCover(): Result<Bitmap?> = runCatching {
        RemoteRandomAccessByteSource(
            repository = repository,
            connectionId = data.connectionId,
            remotePath = data.remotePath,
            knownLength = data.sizeBytes,
        ).use { src ->
            val bytes = AudioTagReader.read(src).artworkBytes ?: return@use null
            if (bytes.isEmpty()) return@use null
            decodeSampledBitmapWithExif(bytes, 256, preferRgb565 = false)
        }
    }

    private suspend fun fetchRemoteVideoFrameCancellable(): Result<Bitmap?> {
        val ds = RemoteMediaMetadataDataSource(
            repository = repository,
            connectionId = data.connectionId,
            remotePath = data.remotePath,
            knownSize = data.sizeBytes,
        )
        val cancelReg = currentCoroutineContext().job.invokeOnCompletion { ds.cancel() }
        return try {
            withContext(Dispatchers.IO) {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(ds)
                        // Fast path: embedded cover attachment inside MKV/MP4 avoids decoding a frame
                        val embedded = runCatching { retriever.embeddedPicture }.getOrNull()
                        if (embedded != null && embedded.isNotEmpty()) {
                            decodeSampledBitmapWithExif(embedded, 320, preferRgb565 = true)?.let {
                                return@runCatching it
                            }
                        }
                        // At most 2 scaled frame grabs over SMB (0s, then 2s only if frame is nearly black)
                        fun grab(timeUs: Long): Bitmap? = if (Build.VERSION.SDK_INT >= 27) {
                            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
                        } else {
                            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }
                        val first = grab(0L)
                        if (first != null && !isNearlyBlackFrame(first)) return@runCatching first
                        val at2s = grab(2_000_000L)
                        if (at2s != null) {
                            first?.recycle()
                            return@runCatching at2s
                        }
                        first
                    } finally {
                        runCatching { retriever.release() }
                        runCatching { ds.close() }
                    }
                }.let { res ->
                    if (ds.hadTransportError) Result.failure(java.io.IOException("Remote probe transport error"))
                    else res
                }
            }
        } finally {
            cancelReg.dispose()
            ds.close()
        }
    }

    class Factory(
        private val context: Context,
        private val remoteFiles: RemoteFiles,
    ) : Fetcher.Factory<RemoteMediaThumbRequest> {
        override fun create(
            data: RemoteMediaThumbRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = RemoteMediaThumbFetcher(context, remoteFiles[data.protocol], data)
    }
}

class RemoteHttpImageFetcher(
    private val context: Context,
    private val data: RemoteHttpImageRequest,
) : Fetcher {
    companion object {
        private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
        private const val MAX_DISK_CACHE_BYTES = 96L * 1024L * 1024L
        private const val USER_AGENT = "OrigamiFiles/1.3.1 (https://github.com/qwasd7680/OrigamiFiles)"

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        private fun cacheDir(context: Context): File = File(context.cacheDir, "video_artwork")

        private fun cacheFile(context: Context, url: String): File {
            val md = MessageDigest.getInstance("SHA-256")
            val hash = md.digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
            return File(cacheDir(context), "$hash.img")
        }

        private var cache: ArtworkDiskCache? = null

        @Synchronized
        private fun diskCache(context: Context): ArtworkDiskCache =
            cache ?: ArtworkDiskCache(cacheDir(context), MAX_DISK_CACHE_BYTES).also { cache = it }

        fun clearDiskCache(context: Context) {
            runCatching { diskCache(context).clear() }
        }
    }

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val url = data.url.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return@withContext null
        }
        val file = cacheFile(context, url)
        if (file.exists() && file.length() > 0L) {
            val cachedBytes = runCatching { file.readBytes() }.getOrNull()
            if (cachedBytes != null && cachedBytes.isNotEmpty()) {
                val bmp = decodeSampledBitmapWithExif(cachedBytes, data.maxDimensionPx, preferRgb565 = false)
                if (bmp != null) {
                    runCatching { file.setLastModified(System.currentTimeMillis()) }
                    return@withContext ImageFetchResult(
                        image = bmp.asImage(),
                        isSampled = true,
                        dataSource = DataSource.DISK,
                    )
                }
            }
        }

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "image/*,*/*;q=0.8")
            .build()
        val call = httpClient.newCall(req)
        val cancelReg = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                val contentLen = body.contentLength()
                if (contentLen > MAX_IMAGE_BYTES) return@withContext null
                val bytes = body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        total += read
                        if (total > MAX_IMAGE_BYTES) return@use null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                } ?: return@withContext null
                if (bytes.isEmpty()) return@withContext null
                val bmp = decodeSampledBitmapWithExif(bytes, data.maxDimensionPx, preferRgb565 = false)
                    ?: return@withContext null
                currentCoroutineContext().ensureActive()
                runCatching { diskCache(context).put(file, bytes) }
                ImageFetchResult(
                    image = bmp.asImage(),
                    isSampled = true,
                    dataSource = DataSource.NETWORK,
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            cancelReg.dispose()
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<RemoteHttpImageRequest> {
        override fun create(
            data: RemoteHttpImageRequest,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = RemoteHttpImageFetcher(context.applicationContext, data)
    }
}

object OrigamiImageLoader {
    fun create(
        context: Context,
        remoteFiles: RemoteFiles,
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
            add(RemoteHttpImageKeyer())
            add(MultiFormatThumbKeyer())
            add(RemoteMediaThumbKeyer())
            add(SmbImageFetcher.Factory(remoteFiles))
            add(RootImageFetcher.Factory(rootRepository))
            add(RemoteHttpImageFetcher.Factory(context))
            add(MultiFormatThumbnailFetcher.Factory(context))
            add(RemoteMediaThumbFetcher.Factory(context, remoteFiles))
        }
        .build()
}
