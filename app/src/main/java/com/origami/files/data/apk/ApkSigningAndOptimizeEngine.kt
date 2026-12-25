package com.origami.files.data.apk

import com.reandroid.archive.writer.ApkFileWriter
import com.reandroid.archive.ArchiveFile
import com.android.apksig.ApkSigner
import com.reandroid.apk.ApkModule
import com.reandroid.archive.InputSource
import com.reandroid.archive.writer.ZipAligner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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

/**
 * APK signing (v1/v2/v3 via Google `apksig`), zipalign (4-byte resources + 4KB/16KB `.so` page
 * alignment), ABI stripping, and compression optimization engine.
 */
object ApkSigningAndOptimizeEngine {

    private val ALREADY_COMPRESSED_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "avif",
        "mp3", "ogg", "oga", "aac", "m4a", "flac", "opus", "wav",
        "mp4", "mkv", "webm", "mov", "3gp",
        "zip", "gz", "bz2", "xz", "7z", "rar", "zst", "br",
        "woff", "woff2", "ttf", "otf",
        "so", "arsc",
    )

    private val COMPRESSIBLE_EXTENSIONS = setOf(
        "dex", "xml", "json", "txt", "properties", "version", "html", "htm",
        "css", "js", "svg", "csv", "tsv", "proto", "bin", "dat", "cfg", "conf",
        "ini", "yml", "yaml", "md", "mf",
    )

    fun isOldSignatureEntry(path: String): Boolean {
        if (!path.startsWith("META-INF/", ignoreCase = true)) return false
        val rel = path.substring("META-INF/".length)
        if ('/' in rel) return false
        val upper = rel.uppercase(Locale.ROOT)
        return upper == "MANIFEST.MF" ||
            upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC")
    }

    fun isRemovableDebugMetadata(path: String): Boolean {
        val lower = path.lowercase(Locale.ROOT)
        return lower == "debugprobeskt.bin" ||
            lower == "kotlin-tooling-metadata.json" ||
            lower.startsWith("meta-inf/com/android/build/gradle/") ||
            lower.endsWith("/.ds_store") ||
            lower == ".ds_store" ||
            lower.endsWith("/thumbs.db") ||
            lower == "thumbs.db"
    }

    fun buildZipAligner(pageAlignmentBytes: Int): ZipAligner {
        val pageAlign = if (pageAlignmentBytes >= 16384) 16384 else 4096
        return ZipAligner().apply {
            setDefaultAlignment(4)
            setFileAlignment(ZipAligner.PREDICATE_NATIVE_LIBS, pageAlign)
            setFileAlignment({ name -> name.equals("resources.arsc", ignoreCase = true) }, 4)
        }
    }

    /**
     * Generates a non-colliding sibling output file (e.g., `app_signed.apk`, `app_signed (2).apk`).
     */
    fun buildOutputFile(targetDir: File, baseName: String, suffix: String): File {
        targetDir.mkdirs()
        val cleanBase = baseName
            .removeSuffix(".apk.1")
            .removeSuffix(".APK.1")
            .removeSuffix(".apk")
            .removeSuffix(".APK")
            .ifBlank { "output" }
        var candidate = File(targetDir, "${cleanBase}_${suffix}.apk")
        var counter = 2
        while (candidate.exists()) {
            candidate = File(targetDir, "${cleanBase}_${suffix} ($counter).apk")
            counter++
        }
        return candidate
    }

    /**
     * Aligns and signs an APK using Google's official `apksig` (`ApkSigner`).
     */
    suspend fun signApk(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found: ${inputApk.absolutePath}" }
            require(options.enableV1 || options.enableV2 || options.enableV3) {
                "At least one signing scheme (v1, v2, or v3) must be enabled"
            }
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val alignedTemp = File.createTempFile(".origami_align_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_sign_", ".tmp", outputApk.parentFile)
            try {
                // Clean old JAR signatures and page-align uncompressed entries first
                prepareCleanAlignedApk(inputApk, alignedTemp, options.pageAlignmentBytes)
                val minSdk = detectMinSdkSafe(alignedTemp)
                runApkSigner(
                    inputApk = alignedTemp,
                    outputApk = signedTemp,
                    signingKey = signingKey,
                    options = options,
                    minSdkVersion = minSdk,
                )
                atomicMove(signedTemp, outputApk)
                val activeSchemes = buildList {
                    if (options.enableV1) add("v1")
                    if (options.enableV2) add("v2")
                    if (options.enableV3) add("v3")
                }.joinToString(" + ")
                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    detailLines = listOf(
                        activeSchemes,
                        signingKey.profileName,
                    ),
                )
            } finally {
                alignedTemp.delete()
                signedTemp.delete()
            }
        }
    }

    /**
     * Optimizes an APK: strips unselected ABIs, optionally removes non-essential build metadata,
     * normalizes compression (keeping `resources.arsc` & `.so` uncompressed for Android 11+ / 15+),
     * zipaligns (4B + 4KB/16KB page alignment), and signs with the chosen certificate.
     */
    suspend fun optimizeApk(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkOptimizeOptions,
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found: ${inputApk.absolutePath}" }
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val workTemp = File.createTempFile(".origami_opt_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_optsign_", ".tmp", outputApk.parentFile)
            var removedAbiFiles = 0
            var removedMetaFiles = 0
            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    module.setApkSignatureBlock(null)
                    val map = module.zipEntryMap
                    val toRemove = mutableListOf<String>()

                    for (source in map.listInputSources()) {
                        val path = source.alias
                        if (isOldSignatureEntry(path)) {
                            toRemove += path
                            continue
                        }
                        if (options.stripDebugMetadata && isRemovableDebugMetadata(path)) {
                            toRemove += path
                            removedMetaFiles++
                            continue
                        }
                        if (options.keepAbis.isNotEmpty() && path.startsWith("lib/")) {
                            val parts = path.split('/')
                            if (parts.size >= 3 && parts[1] !in options.keepAbis) {
                                toRemove += path
                                removedAbiFiles++
                                continue
                            }
                        }
                        // Normalize compression policy safely
                        applyCompressionPolicy(source, options.recompressEntries)
                    }
                    toRemove.forEach { map.remove(it) }
                    map.autoSortApkFiles()
                    writeAlignedModule(module, workTemp, options.pageAlignmentBytes)
                }

                val minSdk = detectMinSdkSafe(workTemp)
                runApkSigner(
                    inputApk = workTemp,
                    outputApk = signedTemp,
                    signingKey = signingKey,
                    options = options.signOptions.copy(pageAlignmentBytes = options.pageAlignmentBytes),
                    minSdkVersion = minSdk,
                )
                atomicMove(signedTemp, outputApk)
                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    primaryCount = removedAbiFiles,
                    secondaryCount = removedMetaFiles,
                )
            } finally {
                workTemp.delete()
                signedTemp.delete()
            }
        }
    }

    internal fun writeAlignedModule(
        module: ApkModule,
        targetApk: File,
        pageAlignmentBytes: Int,
    ) {
        // Strip stale JAR signature files & old APK Sig Block before writing
        module.setApkSignatureBlock(null)
        val map = module.zipEntryMap
        val staleSigs = map.listInputSources()
            .map { it.alias }
            .filter(::isOldSignatureEntry)
        staleSigs.forEach { map.remove(it) }

        // Android 11+ requires resources.arsc to be STORED (uncompressed) and 4-byte aligned
        map.getInputSource("resources.arsc")?.let { arsc ->
            arsc.setMethod(ZipEntry.STORED)
        }
        val expected = map.listInputSources().map { it.alias }
        map.autoSortApkFiles()
        check(map.size() == expected.size && expected.all { map.getInputSource(it) != null }) {
            "ZIP entries changed during sorting"
        }
        module.createApkFileWriter(targetApk).use { writer ->
            writer.setZipAligner(buildZipAligner(pageAlignmentBytes))
            writer.setApkSignatureBlock(null)
            writer.write()
        }
    }

    internal fun runApkSigner(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkSignOptions,
        minSdkVersion: Int? = null,
    ) {
        val signerConfig = ApkSigner.SignerConfig.Builder(
            "CERT",
            signingKey.privateKey,
            signingKey.certificates,
        ).build()

        val pageAlign = if (options.pageAlignmentBytes >= 16384) 16384 else 4096
        val builder = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setCreatedBy("Origami Files")
            .setV1SigningEnabled(options.enableV1)
            .setV2SigningEnabled(options.enableV2)
            .setV3SigningEnabled(options.enableV3)
            .setV4SigningEnabled(false)
            .setDebuggableApkPermitted(true)
            .setAlignmentPreserved(true)
            .setLibraryPageAlignmentBytes(pageAlign)

        // Setting minSdkVersion ensures v1/v2/v3 signing succeeds cleanly even if manifest has no uses-sdk
        if (minSdkVersion != null && minSdkVersion > 0) {
            builder.setMinSdkVersion(minSdkVersion)
        }
        builder.build().sign()
    }

    internal fun detectMinSdkSafe(apkFile: File): Int? = runCatching {
        ApkModule.loadApkFile(apkFile).use { module ->
            module.setLoadDefaultFramework(false)
            if (module.hasAndroidManifestBlock()) {
                module.androidManifestBlock?.minSdkVersion?.takeIf { it > 0 }
            } else {
                null
            }
        }
    }.getOrNull() ?: 26

    private fun prepareCleanAlignedApk(inputApk: File, alignedOut: File, pageAlignmentBytes: Int) {
        // Use ApkModule so stale META-INF signature entries are removed and resources.arsc / .so are aligned
        val module = try {
            ApkModule.loadApkFile(inputApk)
        } catch (_: java.io.IOException) {
            ArchiveFile(inputApk).use { archive ->
                val sources = archive.inputSources.filterNot { isOldSignatureEntry(it.alias) }
                ApkFileWriter(alignedOut, sources.toTypedArray()).use { writer ->
                    writer.setZipAligner(buildZipAligner(pageAlignmentBytes))
                    writer.setApkSignatureBlock(null)
                    writer.write()
                }
            }
            return
        }
        module.use {
            it.setLoadDefaultFramework(false)
            writeAlignedModule(it, alignedOut, pageAlignmentBytes)
        }
    }

    private fun applyCompressionPolicy(source: InputSource, recompress: Boolean) {
        val path = source.alias
        if (path.equals("resources.arsc", ignoreCase = true)) {
            source.setMethod(ZipEntry.STORED)
            return
        }
        if (path.startsWith("lib/") && path.endsWith(".so", ignoreCase = true)) {
            // Preserve uncompressed `.so` for direct mmap on modern Android
            if (source.method == ZipEntry.STORED) {
                source.setMethod(ZipEntry.STORED)
            }
            return
        }
        if (!recompress) return
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        when {
            ext in ALREADY_COMPRESSED_EXTENSIONS -> Unit // keep existing storage method
            ext in COMPRESSIBLE_EXTENSIONS -> source.setMethod(ZipEntry.DEFLATED)
        }
    }

    internal fun atomicMove(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        runCatching {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }.onFailure {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }
}
