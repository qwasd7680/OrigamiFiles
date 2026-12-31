package com.origami.files.data.apk

import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig
import com.reandroid.apk.ApkModule
import com.reandroid.archive.ArchiveFile
import com.reandroid.archive.InputSource
import com.reandroid.archive.writer.ApkFileWriter
import com.reandroid.archive.writer.ZipAligner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.zip.ZipEntry

data class ApkSignOptions(
    val enableV1: Boolean = true,
    val enableV2: Boolean = true,
    val enableV3: Boolean = true,
    val pageAlignmentBytes: Int = 16384,
)

data class ApkOptimizeOptions(
    val keepAbis: Set<String> = emptySet(),
    val recompressEntries: Boolean = true,
    val stripDebugMetadata: Boolean = true,
    val pageAlignmentBytes: Int = 16384,
    val signOptions: ApkSignOptions = ApkSignOptions(),
)

data class ApkToolOutcome(
    val outputFile: File,
    val originalBytes: Long,
    val outputBytes: Long,
    val primaryCount: Int = 0,
    val secondaryCount: Int = 0,
    val detailLines: List<String> = emptyList(),
) {
    val savedBytes: Long get() = (originalBytes - outputBytes).coerceAtLeast(0L)
}

/** APK signing (v1/v2/v3 via Google `apksig`), zipalign, ABI stripping, and compression optimization engine. */
object ApkSigningAndOptimizeEngine {
    private val ALREADY_COMPRESSED_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "avif",
        "mp3", "ogg", "oga", "aac", "m4a", "flac", "opus", "wav",
        "mp4", "mkv", "webm", "mov", "3gp",
        "zip", "gz", "bz2", "xz", "7z", "rar", "zst", "br",
        "woff", "woff2", "ttf", "otf", "so", "arsc",
    )
    private val COMPRESSIBLE_EXTENSIONS = setOf(
        "dex", "xml", "json", "txt", "properties", "version",
        "html", "htm", "css", "js", "svg", "csv", "tsv",
        "proto", "bin", "dat", "cfg", "conf", "ini", "yml", "yaml", "md", "mf",
    )

    fun isOldSignatureEntry(path: String): Boolean {
        if (!path.startsWith("META-INF/", true)) return false
        val rel = path.substring("META-INF/".length)
        if ('/' in rel) return false
        val u = rel.uppercase(Locale.ROOT)
        return u == "MANIFEST.MF" || u.endsWith(".SF") || u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC")
    }

    fun isRemovableDebugMetadata(path: String): Boolean = path.lowercase(Locale.ROOT).let {
        it == "debugprobeskt.bin" ||
            it == "kotlin-tooling-metadata.json" ||
            it.startsWith("meta-inf/com/android/build/gradle/") ||
            it.endsWith("/.ds_store") ||
            it == ".ds_store" ||
            it.endsWith("/thumbs.db") ||
            it == "thumbs.db"
    }

    fun buildZipAligner(pageAlignmentBytes: Int): ZipAligner = ZipAligner().apply {
        setDefaultAlignment(4)
        setFileAlignment(ZipAligner.PREDICATE_NATIVE_LIBS, if (pageAlignmentBytes >= 16384) 16384 else 4096)
        setFileAlignment({ it.equals("resources.arsc", true) }, 4)
    }

    /** Generates a non-colliding sibling output file (e.g., `app_signed.apk`, `app_signed (2).apk`). */
    fun buildOutputFile(targetDir: File, baseName: String, suffix: String): File {
        targetDir.mkdirs()
        val clean = baseName
            .removeSuffix(".apk.1")
            .removeSuffix(".APK.1")
            .removeSuffix(".apk")
            .removeSuffix(".APK")
            .ifBlank { "output" }
        var candidate = File(targetDir, "${clean}_${suffix}.apk")
        var n = 2
        while (candidate.exists()) {
            candidate = File(targetDir, "${clean}_${suffix} (${n++}).apk")
        }
        return candidate
    }

    internal suspend fun runToOutputApk(
        inputApk: File,
        outputApk: File,
        suffix: String,
        pageAlignmentBytes: Int,
        signingKey: LoadedSigningKey,
        signOptions: ApkSignOptions,
        transform: suspend (ApkModule) -> ApkTransformPipeline.TransformStats,
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val outDir = outputApk.absoluteFile.parentFile ?: File(".")
            val res = ApkTransformPipeline.runModuleTransform(
                sourceApk = inputApk,
                outputDir = outDir,
                suffix = suffix,
                pageAlignmentBytes = pageAlignmentBytes,
                signingKey = signingKey,
                signOptions = signOptions,
                transform = transform,
            )
            if (res.outputFile.absolutePath != outputApk.absolutePath) {
                atomicMove(res.outputFile, outputApk)
                res.copy(outputFile = outputApk)
            } else {
                res
            }
        }
    }

    /** Aligns and signs an APK using Google's official `apksig` (`ApkSigner`). */
    suspend fun signApk(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        if (!inputApk.isFile) {
            return@withContext Result.failure(IllegalArgumentException("Input APK not found: ${inputApk.absolutePath}"))
        }
        if (!options.enableV1 && !options.enableV2 && !options.enableV3) {
            return@withContext Result.failure(
                IllegalArgumentException("At least one signing scheme (v1, v2, or v3) must be enabled"),
            )
        }
        val schemes = buildList {
            if (options.enableV1) add("v1")
            if (options.enableV2) add("v2")
            if (options.enableV3) add("v3")
        }.joinToString(" + ")
        val details = listOf(schemes, signingKey.profileName)
        val primary = runToOutputApk(
            inputApk = inputApk,
            outputApk = outputApk,
            suffix = "signed",
            pageAlignmentBytes = options.pageAlignmentBytes,
            signingKey = signingKey,
            signOptions = options,
        ) {
            ApkTransformPipeline.TransformStats(detailLines = details)
        }
        if (primary.isSuccess || primary.exceptionOrNull() !is IOException) return@withContext primary
        runCatching {
            val origBytes = inputApk.length()
            val outDir = outputApk.absoluteFile.parentFile?.apply { mkdirs() } ?: File(".")
            val alignedTmp = File.createTempFile(".origami_align_", ".tmp", outDir)
            val signedTmp = File.createTempFile(".origami_sign_", ".tmp", outDir)
            try {
                ArchiveFile(inputApk).use { arc ->
                    val srcs = arc.inputSources.filterNot { isOldSignatureEntry(it.alias) }.toTypedArray()
                    ApkFileWriter(alignedTmp, srcs).use { w ->
                        w.setZipAligner(buildZipAligner(options.pageAlignmentBytes))
                        w.setApkSignatureBlock(null)
                        w.write()
                    }
                }
                runApkSigner(
                    inputApk = alignedTmp,
                    outputApk = signedTmp,
                    signingKey = signingKey,
                    options = options,
                    minSdkVersion = detectMinSdkSafe(alignedTmp),
                )
                atomicMove(signedTmp, outputApk)
                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = origBytes,
                    outputBytes = outputApk.length(),
                    detailLines = details,
                )
            } finally {
                alignedTmp.delete()
                signedTmp.delete()
            }
        }
    }

    /** Strips unselected ABIs, removes build metadata, normalizes compression, zipaligns, and signs. */
    suspend fun optimizeApk(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkOptimizeOptions,
    ): Result<ApkToolOutcome> = runToOutputApk(
        inputApk = inputApk,
        outputApk = outputApk,
        suffix = "opt",
        pageAlignmentBytes = options.pageAlignmentBytes,
        signingKey = signingKey,
        signOptions = options.signOptions.copy(pageAlignmentBytes = options.pageAlignmentBytes),
    ) { module ->
        module.setApkSignatureBlock(null)
        val map = module.zipEntryMap
        val toRemove = mutableListOf<String>()
        var abiRm = 0
        var metaRm = 0
        for (src in map.listInputSources()) {
            val p = src.alias
            when {
                isOldSignatureEntry(p) -> toRemove += p
                options.stripDebugMetadata && isRemovableDebugMetadata(p) -> {
                    toRemove += p
                    metaRm++
                }
                options.keepAbis.isNotEmpty() &&
                    p.startsWith("lib/") &&
                    p.split('/').let { it.size >= 3 && it[1] !in options.keepAbis } -> {
                    toRemove += p
                    abiRm++
                }
                else -> applyCompressionPolicy(src, options.recompressEntries)
            }
        }
        toRemove.forEach(map::remove)
        map.autoSortApkFiles()
        ApkTransformPipeline.TransformStats(primaryCount = abiRm, secondaryCount = metaRm)
    }

    internal fun writeAlignedModule(module: ApkModule, targetApk: File, pageAlignmentBytes: Int) {
        module.setApkSignatureBlock(null)
        val map = module.zipEntryMap
        map.listInputSources().map { it.alias }.filter(::isOldSignatureEntry).forEach(map::remove)
        map.getInputSource("resources.arsc")?.setMethod(ZipEntry.STORED)
        val expected = map.listInputSources().map { it.alias }
        map.autoSortApkFiles()
        check(map.size() == expected.size && expected.all { map.getInputSource(it) != null }) {
            "ZIP entries changed during sorting"
        }
        module.createApkFileWriter(targetApk).use { w ->
            w.setZipAligner(buildZipAligner(pageAlignmentBytes))
            w.setApkSignatureBlock(null)
            w.write()
        }
    }

    internal fun runApkSigner(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkSignOptions,
        minSdkVersion: Int? = null,
    ) {
        val cfg = ApkSigner.SignerConfig.Builder(
            "CERT",
            KeyConfig.Jca(signingKey.privateKey),
            signingKey.certificates,
        ).build()
        val b = ApkSigner.Builder(listOf(cfg))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setCreatedBy("Origami Files")
            .setV1SigningEnabled(options.enableV1)
            .setV2SigningEnabled(options.enableV2)
            .setV3SigningEnabled(options.enableV3)
            .setV4SigningEnabled(false)
            .setDebuggableApkPermitted(true)
            .setAlignmentPreserved(true)
            .setLibraryPageAlignmentBytes(if (options.pageAlignmentBytes >= 16384) 16384 else 4096)
        if (minSdkVersion != null && minSdkVersion > 0) b.setMinSdkVersion(minSdkVersion)
        b.build().sign()
    }

    internal fun detectMinSdkSafe(apkFile: File): Int? = runCatching {
        ApkModule.loadApkFile(apkFile).use {
            it.setLoadDefaultFramework(false)
            ApkTransformPipeline.readMinSdkFromModule(it)
        }
    }.getOrNull() ?: 26

    private fun applyCompressionPolicy(src: InputSource, recompress: Boolean) {
        val p = src.alias
        if (p.equals("resources.arsc", true)) {
            src.setMethod(ZipEntry.STORED)
            return
        }
        if (p.startsWith("lib/") && p.endsWith(".so", true)) {
            if (src.method == ZipEntry.STORED) src.setMethod(ZipEntry.STORED)
            return
        }
        if (!recompress) return
        val ext = p.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in ALREADY_COMPRESSED_EXTENSIONS && ext in COMPRESSIBLE_EXTENSIONS) {
            src.setMethod(ZipEntry.DEFLATED)
        }
    }

    internal fun atomicMove(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        runCatching { Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            .onFailure {
                src.copyTo(dst, true)
                src.delete()
            }
    }
}
