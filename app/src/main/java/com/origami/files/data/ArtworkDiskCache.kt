package com.origami.files.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Track writes in-process and enumerate the directory only on startup and eviction. */
internal class ArtworkDiskCache(private val directory: File, private val maxBytes: Long) {
    private var estimatedBytes: Long? = null

    @Synchronized
    fun clear() {
        estimatedBytes = null
        directory.listFiles()?.forEach { it.delete() }
    }

    @Synchronized
    fun put(target: File, bytes: ByteArray) {
        directory.mkdirs()
        val size = estimatedBytes ?: directory.listFiles().orEmpty().sumOf { it.length() }
        val previous = target.length()
        val tmp = File(directory, "${target.name}.tmp")
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            tmp.delete()
        }
        estimatedBytes = size - previous + bytes.size
        if (size - previous + bytes.size <= maxBytes) return

        val entries = directory.listFiles()?.map { Triple(it, it.length(), it.lastModified()) } ?: return
        var total = entries.sumOf { it.second }
        if (total > maxBytes) {
            for ((file, length) in entries.sortedBy { it.third }) {
                if (total <= maxBytes * 3 / 4) break
                if (file.delete()) total -= length
            }
        }
        estimatedBytes = total
    }
}
