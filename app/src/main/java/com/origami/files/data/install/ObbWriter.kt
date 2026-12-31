package com.origami.files.data.install

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.zip.CRC32
import java.util.zip.CheckedOutputStream

internal object ObbWriter {
    /** Stage the complete set before publishing any file, including on signed app updates. */
    fun write(
        storage: File,
        packageName: String,
        parts: List<ObbPart>,
        copy: (Int, OutputStream) -> Unit,
    ) {
        ObbArchive.validate(packageName, parts)
        var directory = storage.canonicalFile
        for (component in listOf("Android", "obb", packageName)) {
            val child = File(directory, component)
            if (!child.isDirectory && !child.mkdir() && !child.isDirectory) throw IOException("Cannot create OBB directory")
            if (Files.isSymbolicLink(child.toPath()) || child.canonicalFile != child) throw IOException("Unsafe OBB directory")
            directory = child
        }

        val staged = mutableListOf<File>()
        val targets = parts.map { part -> File(directory, part.name) }
        val backups = linkedMapOf<File, File>()
        val published = mutableListOf<File>()
        try {
            parts.forEachIndexed { index, part ->
                val temp = File.createTempFile(".origami-obb-", ".tmp", directory)
                staged += temp
                val crc = CRC32()
                temp.outputStream().use { file ->
                    val checked = CheckedOutputStream(file, crc)
                    copy(index, checked)
                    file.fd.sync()
                }
                if (temp.length() != part.size || crc.value != part.crc) throw IOException("OBB integrity check failed")
            }

            targets.forEachIndexed { index, target ->
                if (Files.exists(target.toPath(), NOFOLLOW_LINKS)) {
                    if (!Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) throw IOException("Unsafe OBB destination")
                    val backup = File(directory, staged[index].name + ".bak")
                    move(target, backup)
                    backups[target] = backup
                }
                move(staged[index], target)
                published += target
            }
        } catch (e: Exception) {
            published.asReversed().forEach { it.delete() }
            // Keep a backup on disk if restoring it also fails.
            backups.forEach { (target, backup) -> runCatching { move(backup, target) } }
            throw e
        } finally {
            staged.forEach { it.delete() }
        }
        backups.values.forEach { it.delete() }
    }

    private fun move(source: File, destination: File) {
        Files.move(source.toPath(), destination.toPath(), ATOMIC_MOVE)
    }
}
