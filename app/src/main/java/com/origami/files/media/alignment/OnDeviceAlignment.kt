package com.origami.files.media.alignment

import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import com.origami.files.data.ParsedLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal enum class AlignmentStage { IDLE, INSTALLING, ANALYZING, ALIGNED, UNMATCHED, FAILED, UNSUPPORTED }

internal object OnDeviceAlignment {
    private const val BASE = "https://github.com/cwuom/NeriPlayer/releases/download/lyric-alignment-v3/"
    private val serial = Mutex()
    private val network by lazy { OkHttpClient.Builder().callTimeout(2, TimeUnit.MINUTES).build() }

    // The stock 1.5.1 runtime can SIGILL on pre-LSE ARM64 processors.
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
            val digest = MessageDigest.getInstance("SHA-256")
            if (file.length() == bytes) {
                digest.update(file.readBytes())
                if (digest.digest().hex() == sha) return file
            }
            downloading()
            val request = Request.Builder().url(BASE + name).build()
            network.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Model download HTTP ${response.code}")
                val input = response.body?.byteStream() ?: throw IOException("Missing model data")
                return save(dir, input)
            }
        }

        suspend fun save(dir: File, input: InputStream): File {
            val job = currentCoroutineContext()
            val file = File(dir, name)
            val digest = MessageDigest.getInstance("SHA-256")
            val part = File(dir, "$name.part")
            try {
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                part.outputStream().use { output ->
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > bytes) throw IOException("Unexpected model size")
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                }
                if (total != bytes || digest.digest().hex() != sha) throw IOException("Invalid model file: $name")
                Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
                return file
            } finally {
                part.delete()
            }
        }
    }

    private val dictionary = Asset("nla-pron-v3.bin", 3989904, "4dc5fb94d7d2d56cf6fe17abac1a05d048e936a04ee8e3ca57706a7baae10c56")
    private val models = listOf(
        Asset("nla-t-v3.pte", 2335712, "ff71e346ac6749751fc7dc18c086ee539607a072d0087f95481d139e54ee41b8"),
        Asset("nla-c-v3.pte", 2335712, "e34ac3dc9b0362e92a8a64abd0c0177ca9998f1fc8bd5643eb527520b655029d"),
    )

    private val offline = Asset(
        "nla-offline-v3-arm64-v8a.zip", 12408203, "3699ea8ecf1d83b2e620d91fd89a41340dcd18da69cab879dffd51c2d9860f82"
    )

    // Only the three data files are imported. Never load executable code from a selected archive.
    suspend fun importOffline(context: Context, open: () -> InputStream?) = withContext(Dispatchers.IO) {
        serial.withLock {
            val archive = open()?.use { offline.save(context.cacheDir, it) } ?: throw IOException("Cannot read package")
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
        serial.withLock {
            if (!compatible || !LyricAlignNativeBridge.available) {
                stage(AlignmentStage.UNSUPPORTED)
                return@withLock null
            }
            if (lyrics.hasWordTiming || lyrics.lines.size !in 2..2000 ||
                lyrics.lines.sumOf { it.text.length.toLong() } > 50_000) return@withLock null
            if (!audio.isFile) throw IOException("Local track unavailable")
            val cache = AlignmentCache(context.cacheDir, audio, lyrics.lines)
            cache.read()?.let { return@withLock lyrics.withAlignment(it) }
            val dir = File(context.noBackupFilesDir, "nla-v3").apply { mkdirs() }
            val downloading = { stage(AlignmentStage.INSTALLING) }
            val plan = PronunciationTable.open(dictionary.install(dir, downloading)).use {
                planLyricAlignment(lyrics.lines, it)
            } ?: return@withLock null
            val files = models.map { it.install(dir, downloading) }
            stage(AlignmentStage.ANALYZING)
            val job = currentCoroutineContext()
            var opened: HeardSong? = null
            try {
                val song = TrackAudioDecoder().decode(audio, { rate ->
                    HeardSong(rate, files.size).also { opened = it }
                }) { job.ensureActive(); true } ?: throw IOException("Decoder unavailable")
                val layout = ScoreLayout(symbols = 127, voiced = true)
                files.forEachIndexed { index, file ->
                    job.ensureActive()
                    ExecuTorchPhonemeModel.load(file, layout).use { model ->
                        repeat(song.windows) { window ->
                            job.ensureActive()
                            model.listen(song, index, window)
                        }
                    }
                }
                job.ensureActive()
                val match = song.align(plan) ?: return@withLock null
                job.ensureActive()
                val result = lyrics.withAlignment(match) ?: return@withLock null
                try {
                    cache.write(match)
                } catch (error: IOException) {
                    Log.w("LyricAlignment", "Cannot cache timings", error)
                }
                result
            } finally {
                opened?.close()
            }
        }
    }
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
