package com.origami.files.data.apk

import com.origami.files.data.FileFormatters
import com.reandroid.apk.ApkModule
import java.io.File

/**
 * Shared transform pipeline eliminating the 7 duplicated temp-file -> ApkModule -> minSdk ->
 * write -> sign -> atomicMove -> cleanup pipelines across APK engines.
 */
internal object ApkTransformPipeline {
    fun readMinSdkFromModule(module: ApkModule): Int = runCatching {
        val manifest = module.androidManifest
        manifest?.minSdkVersion?.takeIf { it in 1..64 } ?: 21
    }.getOrDefault(21)

    suspend fun runModuleTransform(
        sourceApk: File,
        outputDir: File,
        suffix: String,
        signOptions: ApkSignOptions?,
        onProgress: (String) -> Unit,
        transform: (ApkModule, MutableList<String>) -> List<String>,
    ): ApkToolOutcome {
        require(sourceApk.isFile) { "Source APK not found: ${sourceApk.absolutePath}" }
        outputDir.mkdirs()
        val beforeBytes = sourceApk.length()
        val outFile = ApkSigningAndOptimizeEngine.buildOutputFile(outputDir, sourceApk.name, suffix)
        val workTemp = File.createTempFile("apk_work_", ".apk", outputDir)
        val signedTemp = File.createTempFile("apk_signed_", ".apk", outputDir)
        val notes = mutableListOf<String>()
        try {
            onProgress("Loading APK...")
            val minSdk: Int
            val details = ApkModule.loadApkFile(sourceApk).use { module ->
                minSdk = readMinSdkFromModule(module)
                transform(module, notes).also {
                    onProgress("Writing APK...")
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp)
                }
            }
            val finalTemp = if (signOptions != null) {
                onProgress("Signing APK...")
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signOptions, minSdk)
                signedTemp
            } else {
                workTemp
            }
            ApkSigningAndOptimizeEngine.atomicMove(finalTemp, outFile)
            val afterBytes = outFile.length()
            val delta = afterBytes - beforeBytes
            val summary = if (delta != 0L) {
                "${FileFormatters.formatBytes(beforeBytes)} → ${FileFormatters.formatBytes(afterBytes)}"
            } else {
                FileFormatters.formatBytes(afterBytes)
            }
            return ApkToolOutcome(
                outputFile = outFile,
                summary = summary,
                beforeBytes = beforeBytes,
                afterBytes = afterBytes,
                details = details + notes,
            )
        } finally {
            workTemp.delete()
            signedTemp.delete()
        }
    }
}
