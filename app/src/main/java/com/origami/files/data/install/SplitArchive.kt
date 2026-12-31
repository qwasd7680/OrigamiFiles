package com.origami.files.data.install

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal enum class SplitIssue { INVALID, INCOMPATIBLE, UNSUPPORTED, TOO_LARGE, SPACE, OBB }

internal class SplitArchiveException(val issue: SplitIssue) : IOException(issue.name)

internal data class ExtractedSet(val files: List<File>, val hasObb: Boolean)

/** Untrusted archive names never become filesystem paths or PackageInstaller session names. */
internal object SplitArchive {
    const val MAX_PARTS = 512
    const val MAX_BYTES = 4L * 1024 * 1024 * 1024
    private const val MAX_TOC = 4L * 1024 * 1024
    private val densities = mapOf(
        "ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240,
        "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640,
    )
    private val abis = setOf("armeabi", "armeabi_v7a", "arm64_v8a", "x86", "x86_64", "mips", "mips64", "riscv64")

    fun extract(
        source: File,
        directory: File,
        device: InstallDevice,
        availableBytes: Long = Long.MAX_VALUE,
        checkActive: () -> Unit,
    ): ExtractedSet =
        ZipFile(source).use { zip ->
            val apks = linkedMapOf<String, ZipEntry>()
            var toc: ZipEntry? = null
            var hasObb = false
            if (zip.size() > 16_384) fail(SplitIssue.TOO_LARGE)
            for (entry in zip.entries()) {
                checkActive()
                if (entry.isDirectory) continue
                val name = entry.name
                when {
                    name == "toc.pb" -> {
                        if (toc != null) fail()
                        toc = entry
                    }
                    name.endsWith(".obb", true) && !name.startsWith("__MACOSX/") -> hasObb = true
                    name.endsWith(".apk", true) && !name.startsWith("__MACOSX/") -> {
                        if (name.startsWith('/') || '\\' in name || ".." in name.split('/') ||
                            apks.put(name, entry) != null
                        ) fail()
                    }
                }
            }
            val selected = if (toc != null) {
                if (toc.size !in 1L..MAX_TOC) fail()
                val bytes = java.io.ByteArrayOutputStream(toc.size.toInt())
                copyEntry(zip, toc, bytes, checkActive)
                val paths = device.select(BundleTable.decode(bytes.toByteArray()))
                if (paths.distinct().size != paths.size) fail()
                paths.map { apks[it] ?: fail() }
            } else {
                apks.values.toList()
            }
            if (selected.isEmpty()) fail()
            if (selected.size > MAX_PARTS) fail(SplitIssue.TOO_LARGE)
            var total = 0L
            for (entry in selected) {
                if (entry.size <= 0) fail()
                if (entry.size > MAX_BYTES - total) fail(SplitIssue.TOO_LARGE)
                total += entry.size
            }
            if (total > availableBytes) fail(SplitIssue.SPACE)
            val files = selected.mapIndexed { index, entry ->
                val file = File(directory, "part-$index.apk")
                file.outputStream().buffered().use { copyEntry(zip, entry, it, checkActive) }
                file
            }
            ExtractedSet(files, hasObb)
        }

    internal fun copyEntry(zip: ZipFile, entry: ZipEntry, output: OutputStream, checkActive: () -> Unit) {
        val buffer = ByteArray(64 * 1024)
        val crc = CRC32()
        var remaining = entry.size
        zip.getInputStream(entry).use { input ->
            while (true) {
                checkActive()
                val n = input.read(buffer)
                if (n == -1) break
                if (n > remaining) fail()
                crc.update(buffer, 0, n)
                output.write(buffer, 0, n)
                remaining -= n
            }
        }
        if (remaining != 0L || crc.value != entry.crc) fail()
    }

    // SAI, XAPK and APKM can rename files arbitrarily. Use the platform-parsed split IDs.
    // Keep language and feature splits from a device export, including any fallback languages.
    fun selectSplits(names: List<String>, device: InstallDevice): List<Int> {
        val labels = names.map { name ->
            when {
                name.startsWith("config.") -> name.removePrefix("config.")
                else -> name.substringAfterLast(".config.", "")
            }.lowercase().replace('-', '_')
        }
        val abi = device.abis.map { it.replace('-', '_') }.firstOrNull { it in labels }
        if (abi == null && labels.any { it in abis }) fail(SplitIssue.INCOMPATIBLE)
        val bestByModule = names.indices.groupBy { names[it].substringBeforeLast("config.", "") }
            .mapValues { (_, indices) -> device.bestDensity(indices.mapNotNull { densities[labels[it]] }) }
        return names.indices.filter { index ->
            val label = labels[index]
            when (label) {
                in abis -> label == abi
                in densities -> densities[label] == bestByModule[names[index].substringBeforeLast("config.", "")]
                else -> true
            }
        }
    }

    private fun fail(issue: SplitIssue = SplitIssue.INVALID): Nothing = throw SplitArchiveException(issue)
}
