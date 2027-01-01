package com.origami.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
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
import com.origami.files.data.ipa.decodeIpaIcon
import com.origami.files.ui.theme.FileCategory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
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
    fun cacheKey(): String =
        "rmthumb:${protocol.uriScheme}:${category.name}:$connectionId:$remotePath:$source:$sizeBytes:$lastModifiedMs"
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
    fun cacheKey(): String = "${protocol.uriScheme}:$connectionId:$remotePath:$maxDimensionPx:$version"

    companion object {
        const val THUMB_MAX_DIM_PX = 240
        const val PREVIEW_MAX_DIM_PX = 2048

        fun thumbCacheKey(
            connectionId: String,
            remotePath: String,
            lastModifiedMs: Long,
            protocol: RemoteProtocol = RemoteProtocol.SMB,
        ) = "${protocol.uriScheme}:$connectionId:$remotePath:$THUMB_MAX_DIM_PX::0:$lastModifiedMs"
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

data class RemoteHttpImageRequest(val url: String, val maxDimensionPx: Int = 640) {
    fun cacheKey(): String = "httpimg:$maxDimensionPx:$url"
}

class SmbImageKeyer : Keyer<SmbImageRequest> {
    override fun key(data: SmbImageRequest, options: Options) = data.cacheKey()
}

class RootImageKeyer : Keyer<RootImageRequest> {
    override fun key(data: RootImageRequest, options: Options) = data.cacheKey()
}

class RemoteHttpImageKeyer : Keyer<RemoteHttpImageRequest> {
    override fun key(data: RemoteHttpImageRequest, options: Options) = data.cacheKey()
}

class MultiFormatThumbKeyer : Keyer<MultiFormatThumbRequest> {
    override fun key(data: MultiFormatThumbRequest, options: Options) = data.cacheKey()
}

class RemoteMediaThumbKeyer : Keyer<RemoteMediaThumbRequest> {
    override fun key(data: RemoteMediaThumbRequest, options: Options) = data.cacheKey()
}

internal fun isJpegHeader(bytes: ByteArray): Boolean =
    bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()

internal fun calculateInSampleSize(srcWidth: Int, srcHeight: Int, maxDimensionPx: Int): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || maxDimensionPx <= 0) return 1
    var sampleSize = 1
    val maxSrc = maxOf(srcWidth, srcHeight)
    while (maxSrc / (sampleSize * 2) >= maxDimensionPx) sampleSize *= 2
    if (maxSrc / sampleSize > (maxDimensionPx * 3) / 2) sampleSize *= 2
    return sampleSize
}

private fun applyExifOrientation(raw: Bitmap, orientation: Int): Bitmap {
    val m = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
        else -> return raw
    }
    return runCatching {
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
            if (it !== raw) raw.recycle()
        }
    }.getOrDefault(raw)
}

private fun decodeWithImageDecoder(bytes: ByteArray, maxDimensionPx: Int): Bitmap? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    return runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val maxSide = maxOf(info.size.width, info.size.height)
            if (maxSide > maxDimensionPx && maxSide > 0) {
                val scale = maxDimensionPx.toFloat() / maxSide
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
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
        val thumb = exif.thumbnailBytes?.takeIf { it.isNotEmpty() } ?: return@runCatching null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val bmp = BitmapFactory.decodeByteArray(thumb, 0, thumb.size, opts) ?: return@runCatching null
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
    if (!preferRgb565 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        decodeWithImageDecoder(bytes, maxDimensionPx)?.let { return it }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val opts = BitmapFactory.Options().apply {
        inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
        inPreferredConfig = if (preferRgb565 && isJpegHeader(bytes)) {
            Bitmap.Config.RGB_565
        } else {
            Bitmap.Config.ARGB_8888
        }
    }
    val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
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
        return ImageFetchResult(bmp.asImage(), isSampled = true, dataSource = DataSource.NETWORK)
    }

    class Factory(private val remoteFiles: RemoteFiles) : Fetcher.Factory<SmbImageRequest> {
        override fun create(data: SmbImageRequest, options: Options, imageLoader: ImageLoader) =
            SmbImageFetcher(remoteFiles[data.protocol], data)
    }
}

class RootImageFetcher(
    private val rootRepository: RootRepository,
    private val data: RootImageRequest,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val maxBytes = if (data.isThumbnail || data.maxDimensionPx <= 512) {
            24 * 1024 * 1024
        } else {
            64 * 1024 * 1024
        }
        val bytes = rootRepository.readFileBytes(data.path, maxBytes).getOrNull() ?: return null
        val bmp = decodeSampledBitmapWithExif(bytes, data.maxDimensionPx, preferRgb565 = data.isThumbnail)
            ?: return null
        return ImageFetchResult(bmp.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory(private val rootRepository: RootRepository) : Fetcher.Factory<RootImageRequest> {
        override fun create(data: RootImageRequest, options: Options, imageLoader: ImageLoader) =
            RootImageFetcher(rootRepository, data)
    }
}

class MultiFormatThumbnailFetcher(
    private val context: Context,
    private val data: MultiFormatThumbRequest,
) : Fetcher {
    companion object {
        private const val MAX_SIDECAR_BYTES = 8L * 1024 * 1024
        private val SIDECAR_NAMES = listOf("cover", "folder", "album", "front", "artwork")
        private val SIDECAR_EXTS = listOf("jpg", "jpeg", "png", "webp")
        private val sidecarLock = Any()
        private val sidecarDirCache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 128
        }
    }

    override suspend fun fetch(): FetchResult? {
        val file = File(data.path)
        if (!file.isFile) return null
        val bmp = when (data.category) {
            FileCategory.VIDEO -> decodeVideoFrame(data.path)
            FileCategory.AUDIO -> decodeAudioCover(file)
            FileCategory.PDF -> decodePdfFirstPage(file)
            FileCategory.APK -> if (file.extension.equals("ipa", ignoreCase = true)) {
                decodeIpaIcon(file)
            } else {
                decodeApkIcon(data.path)
            }
            else -> null
        } ?: return null
        return ImageFetchResult(bmp.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    private fun decodeVideoFrame(path: String): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(path)
            extractFirstNonBlackFrame(r)
        } finally {
            runCatching { r.release() }
        }
    }.getOrNull()

    private fun decodeAudioCover(file: File): Bitmap? = runCatching {
        runCatching { LocalFileByteSource(file).use { AudioTagReader.read(it).artworkBytes } }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { decodeSampledBitmapWithExif(it, 256)?.let { b -> return@runCatching b } }
        runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(file.path)
                r.embeddedPicture
            } finally {
                runCatching { r.release() }
            }
        }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { decodeSampledBitmapWithExif(it, 256)?.let { b -> return@runCatching b } }
        findLocalSidecarCover(file)?.let { cover ->
            runCatching {
                cover.takeIf { it.length() <= MAX_SIDECAR_BYTES }
                    ?.readBytes()
                    ?.let { decodeSampledBitmapWithExif(it, 256) }
            }.getOrNull()
        }
    }.getOrNull()

    private fun findLocalSidecarCover(audioFile: File): File? {
        val dir = audioFile.parentFile ?: return null
        val base = audioFile.nameWithoutExtension
        for (e in SIDECAR_EXTS) {
            File(dir, "$base.$e").takeIf { it.isFile && it.length() in 1..MAX_SIDECAR_BYTES }
                ?.let { return it }
        }
        val dirKey = dir.absolutePath
        synchronized(sidecarLock) {
            sidecarDirCache[dirKey]?.let { cached ->
                if (cached.isEmpty()) return null
                val f = File(cached)
                if (f.isFile && f.length() in 1..MAX_SIDECAR_BYTES) return f
                sidecarDirCache.remove(dirKey)
            }
        }
        val found = SIDECAR_NAMES.firstNotNullOfOrNull { n ->
            SIDECAR_EXTS.firstNotNullOfOrNull { e ->
                File(dir, "$n.$e").takeIf { it.isFile && it.length() in 1..MAX_SIDECAR_BYTES }
            }
        }
        synchronized(sidecarLock) { sidecarDirCache[dirKey] = found?.absolutePath.orEmpty() }
        return found
    }

    private fun decodePdfFirstPage(file: File): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount <= 0) return@runCatching null
                renderer.openPage(0).use { page ->
                    val scale = 320f / maxOf(page.width, page.height).coerceAtLeast(1)
                    createBitmap(
                        width = (page.width * scale).toInt().coerceAtLeast(1),
                        height = (page.height * scale).toInt().coerceAtLeast(1),
                        config = Bitmap.Config.ARGB_8888,
                    ).also {
                        it.eraseColor(Color.WHITE)
                        page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }.getOrNull()

    private fun decodeApkIcon(path: String): Bitmap? = runCatching {
        val pm = context.packageManager
        val appInfo = pm.getPackageArchiveInfo(path, 0)?.applicationInfo?.apply {
            sourceDir = path
            publicSourceDir = path
        } ?: return@runCatching null
        val d = pm.getApplicationIcon(appInfo)
        if (d is BitmapDrawable && d.bitmap != null) {
            d.bitmap
        } else {
            createBitmap(
                width = d.intrinsicWidth.takeIf { it > 0 } ?: 128,
                height = d.intrinsicHeight.takeIf { it > 0 } ?: 128,
                config = Bitmap.Config.ARGB_8888,
            ).also { bmp ->
                d.setBounds(0, 0, bmp.width, bmp.height)
                d.draw(Canvas(bmp))
            }
        }
    }.getOrNull()

    class Factory(private val context: Context) : Fetcher.Factory<MultiFormatThumbRequest> {
        override fun create(
            data: MultiFormatThumbRequest,
            options: Options,
            imageLoader: ImageLoader,
        ) = MultiFormatThumbnailFetcher(context, data)
    }
}

private fun grabScaledFrame(retriever: MediaMetadataRetriever, timeUs: Long, w: Int, h: Int): Bitmap? =
    if (Build.VERSION.SDK_INT >= 27) {
        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
    } else {
        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }

internal fun extractFirstNonBlackFrame(retriever: MediaMetadataRetriever): Bitmap? {
    val first = grabScaledFrame(retriever, 0L, 384, 216)
    if (first != null && !isNearlyBlackFrame(first)) return first
    val at1s = grabScaledFrame(retriever, 1_000_000L, 384, 216)
    if (at1s != null && !isNearlyBlackFrame(at1s)) {
        first?.recycle()
        return at1s
    }
    val at3s = grabScaledFrame(retriever, 3_000_000L, 384, 216)
    if (at3s != null) {
        first?.recycle()
        at1s?.recycle()
        return at3s
    }
    return first ?: at1s ?: runCatching { retriever.frameAtTime }.getOrNull()
}

private fun isNearlyBlackFrame(bmp: Bitmap): Boolean {
    if (bmp.width < 8 || bmp.height < 8) return false
    var dark = 0
    for (y in 1..4) {
        for (x in 1..4) {
            val px = bmp.getPixel((bmp.width * x) / 5, (bmp.height * y) / 5)
            if (Color.red(px) < 18 && Color.green(px) < 18 && Color.blue(px) < 18) dark++
        }
    }
    return dark >= 15
}

/** Coordinates background remote video thumbnail probes with active ExoPlayer initialization. */
object PlaybackProbeGate {
    private val initializing = MutableStateFlow(false)

    fun setInitializing(active: Boolean) {
        initializing.value = active
    }

    suspend fun awaitReady(timeoutMs: Long = 6_000L) {
        if (initializing.value) {
            withTimeoutOrNull(timeoutMs) { initializing.first { !it } }
        }
    }
}

/** Bounded synchronized JPEG disk cache with in-memory LRU count/size tracking (no full dir scan per write). */
private class RemoteThumbDiskCache(
    context: Context,
    private val maxFiles: Int = 320,
    private val maxBytes: Long = 64L * 1024 * 1024,
) {
    private val dir = File(context.cacheDir, "origami_media_thumbs")
    private val entries = LinkedHashMap<String, Long>(64, 0.75f, true)
    private var totalBytes = 0L
    private var loaded = false

    @Synchronized fun invalidateIndex() {
        loaded = false
        entries.clear()
        totalBytes = 0L
    }

    private fun nameFor(key: String) = "${AtomicPersistence.sha256Hex(key.toByteArray(Charsets.UTF_8))}.jpg"

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        entries.clear()
        totalBytes = 0L
        dir.listFiles { f -> f.isFile && f.extension == "jpg" }
            ?.sortedBy { it.lastModified() }
            ?.forEach { f ->
                val len = f.length()
                entries[f.name] = len
                totalBytes += len
            }
    }

    fun get(key: String): Bitmap? = runCatching {
        val name = nameFor(key)
        val f = synchronized(this) {
            ensureLoaded()
            if (name !in entries) return null
            File(dir, name)
        }
        val bmp = if (f.isFile && f.length() > 0L) BitmapFactory.decodeFile(f.absolutePath) else null
        synchronized(this) {
            if (bmp == null) {
                entries.remove(name)?.let { totalBytes -= it }
            } else {
                entries[name]
                f.setLastModified(System.currentTimeMillis())
            }
        }
        bmp
    }.getOrNull()

    fun put(key: String, bitmap: Bitmap) {
        runCatching {
            val name = nameFor(key)
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, name)
            val tmp = File.createTempFile("thumb-", ".tmp", dir)
            val written = try {
                FileOutputStream(tmp).use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it)) }
                val len = tmp.length()
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                len
            } finally {
                tmp.delete()
            }
            synchronized(this) {
                ensureLoaded()
                entries.put(name, written)?.let { totalBytes -= it }
                totalBytes += written
                val it = entries.iterator()
                while ((entries.size > maxFiles || totalBytes > maxBytes) && it.hasNext()) {
                    val eldest = it.next()
                    it.remove()
                    totalBytes -= eldest.value
                    runCatching { File(dir, eldest.key).delete() }
                }
            }
        }
    }
}

/** Bounded single-handle random-access MediaDataSource for remote SMB/FTP/SFTP videos. */
private class RemoteMediaMetadataDataSource(
    private val repository: RemoteFileRepository,
    private val connectionId: String,
    private val remotePath: String,
    knownSize: Long,
    private val maxTotalBytesRead: Long = 8L * 1024 * 1024,
) : MediaDataSource() {
    private val lock = Any()
    private val cancelled = AtomicBoolean(false)
    private val blockSize = 128 * 1024
    private val blocks = object : LinkedHashMap<Long, ByteArray>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?) = size > 8
    }
    private var handle: RemoteRandomAccessHandle? = null
    private var totalReadBytes = 0L
    private var resolvedSize = knownSize

    @Volatile
    var hadTransportError = false
        private set

    fun cancel() {
        cancelled.set(true)
    }

    private fun ensureHandleLocked(): RemoteRandomAccessHandle = handle ?: try {
        repository.openRandomAccessProbe(connectionId, remotePath, resolvedSize).also {
            if (resolvedSize <= 0L && it.totalLength > 0L) resolvedSize = it.totalLength
            handle = it
        }
    } catch (t: Throwable) {
        hadTransportError = true
        throw t
    }

    override fun getSize(): Long = synchronized(lock) {
        if (cancelled.get()) return@synchronized -1L
        if (resolvedSize > 0L) return@synchronized resolvedSize
        runCatching {
            ensureHandleLocked()
            resolvedSize
        }.getOrDefault(-1L)
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
        synchronized(lock) {
            val outOfRange = size <= 0 ||
                cancelled.get() ||
                (resolvedSize > 0L && position >= resolvedSize) ||
                totalReadBytes >= maxTotalBytesRead
            if (outOfRange) return@synchronized -1
            runCatching {
                val blockIndex = position / blockSize
                val inBlock = (position % blockSize).toInt()
                var data = blocks[blockIndex]
                if (data == null) {
                    val h = ensureHandleLocked()
                    val start = blockIndex * blockSize.toLong()
                    val targetLen = if (resolvedSize > 0L) {
                        minOf(blockSize.toLong(), resolvedSize - start).toInt()
                    } else {
                        blockSize
                    }
                    if (targetLen <= 0) return@runCatching -1
                    val buf = ByteArray(targetLen)
                    var filled = 0
                    while (filled < targetLen && !cancelled.get()) {
                        val read = try {
                            h.readAt(start + filled, buf, filled, targetLen - filled)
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
                if (inBlock >= data.size) return@runCatching -1
                minOf(size, data.size - inBlock).also {
                    System.arraycopy(data, inBlock, buffer, offset, it)
                }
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
        private val probeSemaphore = Semaphore(2)
        private val negativeCache: MutableSet<String> = Collections.synchronizedSet(
            Collections.newSetFromMap(
                object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) =
                        size > 256
                },
            ),
        )

        @Volatile
        private var diskCacheInstance: RemoteThumbDiskCache? = null

        internal fun invalidateDiskIndex() {
            diskCacheInstance?.invalidateIndex()
            clearNegativeCache()
        }

        fun clearNegativeCache(connectionId: String? = null) {
            if (connectionId == null) {
                negativeCache.clear()
                return
            }
            synchronized(negativeCache) { negativeCache.removeAll { it.contains(":$connectionId:") } }
        }

        private fun diskCache(context: Context) = diskCacheInstance ?: synchronized(this) {
            diskCacheInstance ?: RemoteThumbDiskCache(context.applicationContext).also {
                diskCacheInstance = it
            }
        }
    }

    override suspend fun fetch(): FetchResult? {
        val key = data.cacheKey()
        if (key in negativeCache) return null
        val cache = diskCache(context)
        withContext(Dispatchers.IO) { cache.get(key) }?.let {
            return ImageFetchResult(it.asImage(), isSampled = true, dataSource = DataSource.DISK)
        }
        if (data.category == FileCategory.VIDEO) PlaybackProbeGate.awaitReady()
        return probeSemaphore.withPermit {
            currentCoroutineContext().ensureActive()
            withContext(Dispatchers.IO) { cache.get(key) }?.let {
                return@withPermit ImageFetchResult(it.asImage(), isSampled = true, dataSource = DataSource.DISK)
            }
            if (key in negativeCache || repository.isRecentlyUnreachable(data.connectionId)) {
                return@withPermit null
            }
            val res = when (data.category) {
                FileCategory.AUDIO -> withContext(Dispatchers.IO) { fetchRemoteAudioCover() }
                FileCategory.VIDEO -> fetchRemoteVideoFrameCancellable()
                else -> Result.success(null)
            }
            val bmp = res.getOrNull() ?: run {
                val shouldCacheMiss = data.sizeBytes > 0 &&
                    res.isSuccess &&
                    currentCoroutineContext().job.isActive &&
                    !repository.isRecentlyUnreachable(data.connectionId)
                if (shouldCacheMiss) negativeCache.add(key)
                return@withPermit null
            }
            withContext(Dispatchers.IO) { cache.put(key, bmp) }
            ImageFetchResult(bmp.asImage(), isSampled = true, dataSource = DataSource.NETWORK)
        }
    }

    private fun fetchRemoteAudioCover(): Result<Bitmap?> = runCatching {
        RemoteRandomAccessByteSource(
            repository = repository,
            connectionId = data.connectionId,
            remotePath = data.remotePath,
            knownLength = data.sizeBytes,
        ).use { src ->
            AudioTagReader.read(src).artworkBytes
                ?.takeIf { it.isNotEmpty() }
                ?.let { decodeSampledBitmapWithExif(it, 256) }
        }
    }

    private suspend fun fetchRemoteVideoFrameCancellable(): Result<Bitmap?> {
        val ds = RemoteMediaMetadataDataSource(
            repository = repository,
            connectionId = data.connectionId,
            remotePath = data.remotePath,
            knownSize = data.sizeBytes,
        )
        val reg = currentCoroutineContext().job.invokeOnCompletion { ds.cancel() }
        return try {
            withContext(Dispatchers.IO) {
                runCatching {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(ds)
                        runCatching { r.embeddedPicture }.getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let {
                                decodeSampledBitmapWithExif(it, 320, preferRgb565 = true)
                                    ?.let { b -> return@runCatching b }
                            }
                        val first = grabScaledFrame(r, 0L, 320, 180)
                        if (first != null && !isNearlyBlackFrame(first)) return@runCatching first
                        grabScaledFrame(r, 2_000_000L, 320, 180)?.also { first?.recycle() } ?: first
                    } finally {
                        runCatching { r.release() }
                        runCatching { ds.close() }
                    }
                }.let {
                    if (ds.hadTransportError) Result.failure(IOException("Remote probe transport error")) else it
                }
            }
        } finally {
            reg.dispose()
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
        ) = RemoteMediaThumbFetcher(context, remoteFiles[data.protocol], data)
    }
}

class RemoteHttpImageFetcher(
    private val context: Context,
    private val data: RemoteHttpImageRequest,
) : Fetcher {
    companion object {
        private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
        private const val MAX_DISK_CACHE_BYTES = 96L * 1024 * 1024
        private const val USER_AGENT = "OrigamiFiles/1.3.1 (https://github.com/qwasd7680/OrigamiFiles)"
        private val httpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }
        private var cache: ArtworkDiskCache? = null

        private fun cacheDir(context: Context) = File(context.cacheDir, "video_artwork")

        private fun cacheFile(context: Context, url: String): File {
            val hash = AtomicPersistence.sha256Hex(url.toByteArray(Charsets.UTF_8)).take(32)
            return File(cacheDir(context), "$hash.img")
        }

        @Synchronized
        private fun diskCache(context: Context) =
            cache ?: ArtworkDiskCache(cacheDir(context), MAX_DISK_CACHE_BYTES).also { cache = it }

        fun clearDiskCache(context: Context) {
            runCatching { diskCache(context).clear() }
        }

        @Synchronized internal fun invalidateDiskIndex() {
            cache?.invalidateIndex()
        }
    }

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val url = data.url.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return@withContext null
        }
        val file = cacheFile(context, url)
        if (file.isFile && file.length() > 0L) {
            runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { bytes ->
                decodeSampledBitmapWithExif(bytes, data.maxDimensionPx)?.let { bmp ->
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
        val reg = currentCoroutineContext().job.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { resp ->
                val body = (if (resp.isSuccessful) resp.body else null) ?: return@withContext null
                if (body.contentLength() > MAX_IMAGE_BYTES) return@withContext null
                val bytes = body.byteStream().use {
                    RemoteProtocolCommon.readBoundedBytes(it, MAX_IMAGE_BYTES + 1)
                }?.takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES } ?: return@withContext null
                val bmp = decodeSampledBitmapWithExif(bytes, data.maxDimensionPx)
                    ?: return@withContext null
                currentCoroutineContext().ensureActive()
                runCatching { diskCache(context).put(file, bytes) }
                ImageFetchResult(
                    image = bmp.asImage(),
                    isSampled = true,
                    dataSource = DataSource.NETWORK,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            reg.dispose()
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<RemoteHttpImageRequest> {
        override fun create(
            data: RemoteHttpImageRequest,
            options: Options,
            imageLoader: ImageLoader,
        ) = RemoteHttpImageFetcher(context.applicationContext, data)
    }
}

object OrigamiImageLoader {
    fun create(context: Context, remoteFiles: RemoteFiles, rootRepository: RootRepository): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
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
