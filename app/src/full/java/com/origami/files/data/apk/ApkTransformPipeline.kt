package com.origami.files.data.apk

import com.reandroid.apk.ApkModule
import java.io.File

/**
 * Shared transform pipeline eliminating duplicated temp-file -> ApkModule -> minSdk ->
 * write -> sign -> atomicMove -> cleanup pipelines across APK engines.
 */
internal object ApkTransformPipeline {
    // The editor only works on the input APK's resources. The bundled ARSCLib
    // excludes platform framework APKs, so disable lookup before reading any table.
    fun openModule(file: File): ApkModule = ApkModule.loadApkFile(file).apply {
        setLoadDefaultFramework(false)
    }

    fun readMinSdkFromModule(module: ApkModule): Int = runCatching {
        if (module.hasAndroidManifest()) {
            module.androidManifest?.minSdkVersion?.takeIf { it > 0 }
        } else {
            null
        }
    }.getOrNull() ?: 26

    data class TransformStats(
        val primaryCount: Int = 0,
        val secondaryCount: Int = 0,
        val detailLines: List<String> = emptyList(),
    )

    suspend fun runModuleTransform(
        sourceApk: File,
        outputDir: File,
        suffix: String,
        pageAlignmentBytes: Int,
        signingKey: LoadedSigningKey?,
        signOptions: ApkSignOptions?,
        transform: suspend (ApkModule) -> TransformStats,
    ): ApkToolOutcome {
        require(sourceApk.isFile) { "Source APK not found: ${sourceApk.absolutePath}" }
        outputDir.mkdirs()
        val beforeBytes = sourceApk.length()
        val outFile = ApkSigningAndOptimizeEngine.buildOutputFile(outputDir, sourceApk.name, suffix)
        val workTemp = File.createTempFile("apk_work_", ".apk", outputDir)
        val signedTemp = File.createTempFile("apk_signed_", ".apk", outputDir)
        try {
            val minSdk: Int
            val stats = openModule(sourceApk).use { module ->
                minSdk = readMinSdkFromModule(module)
                transform(module).also {
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp, pageAlignmentBytes)
                }
            }
            val finalTemp = if (signingKey != null && signOptions != null) {
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signingKey, signOptions, minSdk)
                signedTemp
            } else {
                workTemp
            }
            ApkSigningAndOptimizeEngine.atomicMove(finalTemp, outFile)
            return ApkToolOutcome(
                outputFile = outFile,
                originalBytes = beforeBytes,
                outputBytes = outFile.length(),
                primaryCount = stats.primaryCount,
                secondaryCount = stats.secondaryCount,
                detailLines = stats.detailLines,
            )
        } finally {
            workTemp.delete()
            signedTemp.delete()
        }
    }
}
