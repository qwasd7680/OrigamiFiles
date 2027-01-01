package com.origami.files.data.archive

import com.origami.files.R
import com.origami.files.data.validLeaf
import com.origami.files.i18n.AppStrings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import org.apache.commons.compress.archivers.zip.ZipSplitReadOnlySeekableByteChannel
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel

internal val rarPartName = Regex("""(?i)(?:(.*)\.)?part([0-9]+)\.rar""")
private val legacySuffix = Regex("""[r-z][0-9]{2}""", RegexOption.IGNORE_CASE)

private fun validSet(condition: Boolean) {
    check(condition) { AppStrings.get(R.string.archive_invalid_volumes) }
}

/** Native RAR volumes carry separate headers, unlike byte-split .rar.001 files. */
private fun rarVolumeNames(selected: String, names: Sequence<String>): List<String> {
    val part = rarPartName.matchEntire(selected)
    val stem = selected.substringBeforeLast('.')
    val ordered = sortedMapOf<Int, String>()
    for (name in names) {
        val index = if (part != null) {
            val match = rarPartName.matchEntire(name) ?: continue
            if (match.groupValues[1] != part.groupValues[1]) continue
            match.groupValues[2].toIntOrNull() ?: 0
        } else {
            if (name.substringBeforeLast('.') != stem) continue
            val suffix = name.substringAfterLast('.').lowercase()
            when {
                suffix == "rar" -> 1
                legacySuffix.matches(suffix) -> (suffix[0] - 'r') * 100 + suffix.drop(1).toInt() + 2
                else -> continue
            }
        }
        validSet(index in 1..10_000 && validLeaf(name) && ordered.put(index, name) == null)
    }
    // A same-stem split ZIP (or a subtitle .s01) does not belong to a
    // legacy RAR set unless the preceding bank of RAR volumes is present.
    if (part == null) {
        for (bank in 1..8) {
            val first = 2 + bank * 100
            if (first - 1 !in ordered) {
                ordered.tailMap(first).clear()
                break
            }
        }
    }
    validSet(ordered.isNotEmpty() && selected in ordered.values && ordered.lastKey() == ordered.size)
    return ordered.values.toList()
}

internal fun ArchiveFormat.looksForVolumes(name: String): Boolean =
    split || (this == ArchiveFormat.RAR && !name.endsWith(".cbr", ignoreCase = true))

/** Validate the whole set before reading or publishing anything. */
internal fun archiveVolumes(first: File): List<File> {
    val format = ArchiveFormat.fromName(first.name)
    if (format?.looksForVolumes(first.name) != true) return listOf(first)
    val dir = requireNotNull(first.absoluteFile.parentFile)
    val prefix = if (format == ArchiveFormat.RAR) rarPartName.matchEntire(first.name)?.groupValues?.get(1)
        ?: first.nameWithoutExtension else "${first.nameWithoutExtension}."
    val names = dir.list { _, name -> name.startsWith(prefix) }
        ?: error(AppStrings.get(R.string.err_dir_unreadable))
    return archiveVolumeNames(first.name, names.asSequence()).map { File(dir, it) }.also { volumes ->
        check(volumes.all { Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }) {
            AppStrings.get(R.string.archive_invalid_volumes)
        }
    }
}

internal fun archiveVolumeNames(first: String, names: Sequence<String>): List<String> {
    if (ArchiveFormat.fromName(first) == ArchiveFormat.RAR) return rarVolumeNames(first, names)
    val diskZip = ArchiveFormat.fromName(first) == ArchiveFormat.ZIP_DISKS
    val prefix = first.substringBeforeLast('.') + "."
    val parts = sortedMapOf<Int, String>()
    val last = mutableListOf<String>()
    val width = if (diskZip) 2 else 3
    for (name in names) {
        if (!name.startsWith(prefix)) continue
        val suffix = name.removePrefix(prefix)
        if (diskZip && suffix.equals("zip", ignoreCase = true)) last += name
        if (diskZip && !suffix.startsWith('z', ignoreCase = true)) continue
        val digits = if (diskZip) suffix.drop(1) else suffix
        if (digits.length < width || digits.any { it !in '0'..'9' }) continue
        val index = digits.toIntOrNull() ?: continue
        if (index == 0 || digits != index.toString().padStart(width, '0')) continue
        check(parts.put(index, name) == null && parts.size <= 256) {
            AppStrings.get(R.string.archive_invalid_volumes)
        }
    }
    check(parts[1] == first && parts.lastKey() == parts.size && (!diskZip || last.size == 1)) {
        AppStrings.get(R.string.archive_invalid_volumes)
    }
    return parts.values + last
}

/** Byte splits form one stream. Traditional .z01 sets need disk-relative ZIP offsets. */
internal fun openArchiveChannel(first: File): SeekableByteChannel {
    return openVolumeChannels(first.name, archiveVolumes(first)) { Files.newByteChannel(it.toPath(), NOFOLLOW_LINKS) }
}

internal fun ArchiveSource.openChannel(): SeekableByteChannel =
    openVolumeChannels(file.name, volumes) { Files.newByteChannel(it.file.toPath(), NOFOLLOW_LINKS) }

internal fun <T> openVolumeChannels(
    name: String,
    parts: List<T>,
    open: (T) -> SeekableByteChannel,
): SeekableByteChannel {
    if (ArchiveFormat.fromName(name) == ArchiveFormat.RAR && (parts.size > 1 || rarPartName.matches(name))) {
        return RarVolumeChannel(parts.size) { i -> open(parts[i]) }
    }
    if (parts.size == 1) return open(parts.single())
    val channels = mutableListOf<SeekableByteChannel>()
    try {
        parts.forEach { channels += open(it) }
        return if (ArchiveFormat.fromName(name) == ArchiveFormat.ZIP_DISKS) {
            ZipSplitReadOnlySeekableByteChannel(channels)
        } else {
            MultiReadOnlySeekableByteChannel(channels)
        }
    } catch (e: Exception) {
        channels.forEach { runCatching { it.close() } }
        throw e
    }
}

/**
 * A decoder can ignore trailing data. Before consuming numbered volumes, require
 * the logical end of the archive to be the end of the last selected file. An
 * unrelated .002 beside an already complete .001 must never be truncated.
 * Native disk ZIPs are checked by HatchZip against their recorded disk numbers.
 */
internal fun ArchiveSource.validateSplitEnd() {
    if (volumes.size <= 1) return
    val message = { AppStrings.get(R.string.archive_invalid_volumes) }
    check(volumes.all { it.size > 0L }, message)
    if (format == ArchiveFormat.ZIP_DISKS) return
    openArchiveChannel(file).use { channel ->
        val size = channel.size()
        fun read(start: Long, length: Int): ByteBuffer {
            val buffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
            channel.position(start)
            while (buffer.hasRemaining()) check(channel.read(buffer) > 0, message)
            return buffer
        }
        when (format) {
            ArchiveFormat.SEVEN_Z_PARTS -> {
                check(size >= 32, message)
                val header = read(0, 32)
                val offset = header.getLong(12)
                val length = header.getLong(20)
                check(offset in 0..(size - 32) && length == size - 32 - offset, message)
            }
            ArchiveFormat.ZIP_PARTS -> {
                val length = minOf(22L + 65535L, size).toInt()
                val tail = read(size - length, length)
                check((0..(length - 22)).any { i ->
                    tail.getInt(i) == 0x06054b50 && (tail.getShort(i + 20).toInt() and 0xffff) == length - i - 22
                }, message)
            }
            else -> error(message())
        }
    }
}
