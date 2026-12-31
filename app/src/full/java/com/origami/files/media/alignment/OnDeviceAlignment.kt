@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.media.alignment

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource
import com.origami.files.data.ParsedLyrics
import com.origami.files.media.MAX_TIMING_DURATION_MS
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

internal enum class AlignmentStage { IDLE, WAITING, INSTALLING, ANALYZING, ALIGNED, UNMATCHED, FAILED, UNSUPPORTED }

data class AlignmentStorageInfo(
    val supported: Boolean,
    val modelsInstalled: Boolean,
    val installedBytes: Long,
    val expectedModelBytes: Long,
    val cachedTracks: Int,
    val cacheBytes: Long,
    val activeAbi: String,
)

internal object OnDeviceAlignment {
    internal const val PREFS_NAME = "lyric_timing"
    internal const val PREF_AUTO = "auto"
    internal const val MAX_DURATION_MS = MAX_TIMING_DURATION_MS
    private const val BASE = "https://github.com/cwuom/NeriPlayer/releases/download/lyric-alignment-v3/"
    internal const val OFFLINE_PACKAGE_URL = "${BASE}nla-offline-v3-arm64-v8a.zip"
    internal const val UPSTREAM_RELEASE_URL = "https://github.com/cwuom/NeriPlayer/releases/tag/lyric-alignment-v3"
    private const val HASH_BUFFER_BYTES = 32 * 1024
    private val serial = Mutex()
    private val network by lazy { OkHttpClient.Builder().callTimeout(2, TimeUnit.MINUTES).build() }
    private val verifiedAssets = ConcurrentHashMap<String, Triple<Long, Long, String>>()

    private val compatible by lazy {
        Build.VERSION.SDK_INT >= 28 && Process.is64Bit() && when (Build.SUPPORTED_64_BIT_ABIS.firstOrNull()) {
            "x86_64" -> true
            "arm64-v8a" -> runCatching {
                val cores = File("/proc/cpuinfo").readLines().filter { it.startsWith("Features") }
                cores.isNotEmpty() && cores.all { line ->
                    val flags = line.substringAfter(':').trim().split(' ')
                    "atomics" in flags && ("sme2" !in flags || "sme" in flags)
                }
            }.getOrDefault(false)
            else -> false
        }
    }

    private class Asset(val name: String, val bytes: Long, val sha: String) {
        suspend fun install(dir: File, downloading: () -> Unit): File {
            val file = File(dir, name)
            val len = file.length()
            if (len == bytes) {
                val key = file.absolutePath
                val mtime = file.lastModified()
                if (verifiedAssets[key] == Triple(len, mtime, sha)) return file
                val computed = sha256File(file)
                if (computed == sha) {
                    verifiedAssets[key] = Triple(len, mtime, sha)
                    return file
                }
            }
            downloading()
            network.newCall(Request.Builder().url(BASE + name).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Model download HTTP ${resp.code}")
                return save(dir, resp.body?.byteStream() ?: throw IOException("Missing model data"))
            }
        }

        suspend fun save(dir: File, input: InputStream): File {
            val job = currentCoroutineContext()
            val file = File(dir, name)
            val digest = MessageDigest.getInstance("SHA-256")
            val part = File(dir, "$name.part")
            try {
                val buf = ByteArray(HASH_BUFFER_BYTES)
                var total = 0L
                part.outputStream().use { out ->
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > bytes) throw IOException("Unexpected model size")
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
                if (total != bytes || digest.digest().toHex() != sha) throw IOException("Invalid model file: $name")
                Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
                verifiedAssets[file.absolutePath] = Triple(total, file.lastModified(), sha)
                return file
            } finally {
                part.delete()
            }
        }
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(HASH_BUFFER_BYTES)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().toHex()
    }

    private val dictionary = Asset(
        name = "nla-pron-v3.bin",
        bytes = 3989904,
        sha = "4dc5fb94d7d2d56cf6fe17abac1a05d048e936a04ee8e3ca57706a7baae10c56",
    )
    private val models = listOf(
        Asset(
            name = "nla-t-v3.pte",
            bytes = 2335712,
            sha = "ff71e346ac6749751fc7dc18c086ee539607a072d0087f95481d139e54ee41b8",
        ),
        Asset(
            name = "nla-c-v3.pte",
            bytes = 2335712,
            sha = "e34ac3dc9b0362e92a8a64abd0c0177ca9998f1fc8bd5643eb527520b655029d",
        ),
    )
    private val offline = Asset(
        name = "nla-offline-v3-arm64-v8a.zip",
        bytes = 12408203,
        sha = "3699ea8ecf1d83b2e620d91fd89a41340dcd18da69cab879dffd51c2d9860f82",
    )
    private val allAssets: List<Asset> = listOf(dictionary) + models
    internal val expectedModelBytes: Long = allAssets.sumOf { it.bytes }

    fun isSupported(): Boolean = compatible && LyricAlignNativeBridge.available

    fun inspect(context: Context): AlignmentStorageInfo {
        val modelDir = File(context.noBackupFilesDir, "nla-v3")
        var installedCount = 0
        var installedBytes = 0L
        for (asset in allAssets) {
            val f = File(modelDir, asset.name)
            if (f.isFile) {
                val len = f.length()
                installedBytes += len
                if (len == asset.bytes) installedCount++
            }
        }
        val cacheFiles = File(context.cacheDir, "lyric-timings")
            .listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".tmp") }
            .orEmpty()
        val abi = Build.SUPPORTED_64_BIT_ABIS.firstOrNull().orEmpty()
            .ifBlank { Build.SUPPORTED_ABIS.firstOrNull().orEmpty() }
            .ifBlank { "unknown" }
        return AlignmentStorageInfo(
            supported = isSupported(),
            modelsInstalled = installedCount == allAssets.size,
            installedBytes = installedBytes,
            expectedModelBytes = expectedModelBytes,
            cachedTracks = cacheFiles.size,
            cacheBytes = cacheFiles.sumOf { it.length() },
            activeAbi = abi,
        )
    }

    suspend fun downloadModels(
        context: Context,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        serial.withLock {
            val dir = File(context.noBackupFilesDir, "nla-v3").apply { mkdirs() }
            onProgress(0, allAssets.size)
            allAssets.forEachIndexed { i, asset ->
                asset.install(dir) {}
                onProgress(i + 1, allAssets.size)
            }
        }
    }

    suspend fun deleteModels(context: Context) = withContext(Dispatchers.IO) {
        serial.withLock {
            File(context.noBackupFilesDir, "nla-v3").listFiles()?.forEach {
                if (it.isFile) {
                    verifiedAssets.remove(it.absolutePath)
                    it.delete()
                }
            }
        }
    }

    suspend fun clearCache(context: Context): Int = withContext(Dispatchers.IO) {
        serial.withLock {
            var removed = 0
            File(context.cacheDir, "lyric-timings").listFiles()?.forEach { f ->
                if (f.isFile && f.delete() && !f.name.endsWith(".tmp")) removed++
            }
            File(context.cacheDir, "nla-remote-tmp").listFiles()?.forEach { if (it.isFile) it.delete() }
            removed
        }
    }

    suspend fun importOffline(context: Context, open: () -> InputStream?) = withContext(Dispatchers.IO) {
        serial.withLock {
            val archive = open()?.use { offline.save(context.cacheDir, it) }
                ?: throw IOException("Cannot read package")
            try {
                val dir = File(context.noBackupFilesDir, "nla-v3").apply { mkdirs() }
                ZipFile(archive).use { zip ->
                    for (asset in models + dictionary) {
                        val entry = zip.getEntry(asset.name) ?: throw IOException("Missing model")
                        zip.getInputStream(entry).use { asset.save(dir, it) }
                    }
                }
            } finally {
                archive.delete()
            }
        }
    }

    suspend fun align(
        context: Context,
        audio: File,
        lyrics: ParsedLyrics,
        stage: (AlignmentStage) -> Unit,
    ): ParsedLyrics? = withContext(Dispatchers.IO) {
        if (!supported(lyrics, stage)) return@withContext null
        if (!audio.isFile) throw IOException("Local track unavailable")
        val cache = AlignmentCache(context.cacheDir, audio, lyrics.lines)
        cache.read()?.let { return@withContext lyrics.withAlignment(it) }
        analyze(context, cache, FileDataSource(), Uri.fromFile(audio), lyrics, stage)
    }

    suspend fun alignRemote(
        context: Context,
        audio: RemoteAlignmentAudio,
        lyrics: ParsedLyrics,
        stage: (AlignmentStage) -> Unit,
    ): ParsedLyrics? = withContext(Dispatchers.IO) {
        if (!supported(lyrics, stage)) return@withContext null
        val cache = AlignmentCache(context.cacheDir, audio.identity, lyrics.lines)
        cache.read()?.let { return@withContext lyrics.withAlignment(it) }
        stage(AlignmentStage.WAITING)
        audio.withAudio(context.cacheDir) { source, uri ->
            analyze(context, cache, source, uri, lyrics, stage, audio)
        }
    }

    private fun supported(lyrics: ParsedLyrics, stage: (AlignmentStage) -> Unit): Boolean {
        if (!compatible || !LyricAlignNativeBridge.available) {
            stage(AlignmentStage.UNSUPPORTED)
            return false
        }
        return !lyrics.hasWordTiming &&
            lyrics.lines.size in 2..2000 &&
            lyrics.lines.sumOf { it.text.length.toLong() } <= 50_000
    }

    private suspend fun analyze(
        context: Context,
        cache: AlignmentCache,
        source: DataSource,
        uri: Uri,
        lyrics: ParsedLyrics,
        stage: (AlignmentStage) -> Unit,
        remote: RemoteAlignmentAudio? = null,
    ): ParsedLyrics? = serial.withLock {
        val dir = File(context.noBackupFilesDir, "nla-v3").apply { mkdirs() }
        val downloading = { stage(AlignmentStage.INSTALLING) }
        val plan = PronunciationTable.open(dictionary.install(dir, downloading)).use {
            planLyricAlignment(lyrics.lines, it)
        } ?: return@withLock null
        val files = models.map { it.install(dir, downloading) }
        suspend fun yieldToPlayback() {
            if (remote != null && !remote.ready) {
                stage(AlignmentStage.WAITING)
                while (!remote.ready) delay(250)
                stage(AlignmentStage.ANALYZING)
            }
        }
        yieldToPlayback()
        stage(AlignmentStage.ANALYZING)
        val job = currentCoroutineContext()
        var opened: HeardSong? = null
        try {
            val song = withBackgroundPriority {
                TrackAudioDecoder().decode(
                    source,
                    uri,
                    { rate -> HeardSong(rate, files.size).also { opened = it } },
                ) {
                    job.ensureActive()
                    true
                }
            } ?: throw IOException("Decoder unavailable")
            val layout = ScoreLayout(symbols = 127, voiced = true)
            files.forEachIndexed { index, file ->
                job.ensureActive()
                ExecuTorchPhonemeModel.load(file, layout).use { model ->
                    repeat(song.windows) { w ->
                        job.ensureActive()
                        yieldToPlayback()
                        withBackgroundPriority { model.listen(song, index, w) }
                    }
                }
            }
            job.ensureActive()
            val match = withBackgroundPriority { song.align(plan) } ?: return@withLock null
            job.ensureActive()
            val result = lyrics.withAlignment(match) ?: return@withLock null
            try {
                cache.write(match)
            } catch (e: IOException) {
                Log.w("LyricAlignment", "Cannot cache timings", e)
            }
            result
        } finally {
            opened?.close()
        }
    }

    private inline fun <T> withBackgroundPriority(block: () -> T): T {
        val tid = runCatching { Process.myTid() }.getOrNull()
        val prev = tid?.let { runCatching { Process.getThreadPriority(it) }.getOrNull() }
        if (tid != null) runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        return try {
            block()
        } finally {
            if (prev != null) runCatching { Process.setThreadPriority(prev) }
        }
    }
}

private fun ByteArray.toHex(): String = buildString(size * 2) {
    val digits = "0123456789abcdef"
    for (b in this@toHex) {
        val v = b.toInt() and 0xFF
        append(digits[v ushr 4])
        append(digits[v and 0x0F])
    }
}
