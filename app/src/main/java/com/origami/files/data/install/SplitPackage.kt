package com.origami.files.data.install

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.os.StatFs
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class SplitPackage(
    val info: PackageInfo,
    val files: List<File>,
    val splitNames: List<String>,
    val abis: List<String>,
    val obbs: ObbRequest?,
) {
    companion object {
        private fun cache(context: Context) = File(context.cacheDir, "split_installs")

        fun removeStale(context: Context) {
            cache(context).listFiles()?.forEach {
                if (it.lastModified() < System.currentTimeMillis() - 60 * 60 * 1000L) it.deleteRecursively()
            }
        }

        /** The preview owns its private snapshot until submission or dismissal, including cancellation. */
        suspend fun <T> useArchive(context: Context, source: File, block: suspend (SplitPackage) -> T): T =
            withContext(Dispatchers.IO) {
                val root = cache(context).apply { mkdirs() }
                val dir = Files.createTempDirectory(root.toPath(), "set-").toFile()
                try {
                    val pm = context.packageManager
                    val config = Resources.getSystem().configuration
                    val device = InstallDevice(
                        sdk = Build.VERSION.SDK_INT,
                        abis = Build.SUPPORTED_ABIS.toList(),
                        density = context.resources.displayMetrics.densityDpi,
                        languages = (0 until config.locales.size()).map { config.locales[it].language }.toSet(),
                        hasFeature = pm::hasSystemFeature,
                    )
                    val job = currentCoroutineContext()
                    val extracted = SplitArchive.extract(source, dir, device, StatFs(dir.path).availableBytes) {
                        job.ensureActive()
                    }
                    // Android's cluster parser requires one base and consistent package, version,
                    // signing certificates and unique split names. It also resolves localized labels.
                    val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
                    @Suppress("DEPRECATION")
                    val info = pm.getPackageArchiveInfo(dir.absolutePath, flags) ?: invalid()
                    val app = info.applicationInfo ?: invalid()
                    val base = File(app.sourceDir ?: invalid())
                    val splits = app.splitSourceDirs.orEmpty().map(::File)
                    val names = info.splitNames.orEmpty().toList()
                    if (names.size != splits.size || (splits + base).toSet() != extracted.files.toSet()) invalid()
                    val indices = SplitArchive.selectSplits(names, device)
                    val files = listOf(base) + indices.map { splits[it] }
                    val abis = files.flatMap { file ->
                        job.ensureActive()
                        ZipFile(file).use { apk ->
                            apk.entries().asSequence().map { it.name }
                                .filter { it.startsWith("lib/") && it.endsWith(".so") }
                                .map { it.substringAfter('/').substringBefore('/') }.distinct().toList()
                        }
                    }.distinct()
                    job.ensureActive()
                    val obbs = if (extracted.hasObb) {
                        val parts = ObbArchive.plan(source, info.packageName)
                        if (parts.sumOf { it.size } + files.sumOf { it.length() } > StatFs(dir.path).availableBytes) {
                            throw SplitArchiveException(SplitIssue.SPACE)
                        }
                        ObbRequest(
                            path = source.absolutePath,
                            packageName = info.packageName,
                            version = info.longVersionCode,
                            signer = ObbArchive.signer(info.signingInfo?.apkContentsSigners.orEmpty().map { it.toByteArray() }),
                            parts = parts,
                        )
                    } else null
                    block(SplitPackage(info, files, indices.map { names[it] }, abis, obbs))
                } finally {
                    dir.deleteRecursively()
                }
            }

        private fun invalid(): Nothing = throw SplitArchiveException(SplitIssue.INVALID)
    }
}
