package com.origami.files.data.archive

import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.StagedOutput
import com.origami.files.data.StorageRepository
import com.origami.files.data.availableName
import com.origami.files.data.fileIdentity
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.zip.CRC32

internal data class ArchiveVolume(
    val file: File,
    val size: Long,
    private val modified: FileTime,
    private val key: Any,
)

/** A queued extraction must never remove a different file that later occupied the same path. */
@ConsistentCopyVisibility
internal data class ArchiveSource private constructor(val volumes: List<ArchiveVolume>) {
    val file = volumes.first().file
    val format = ArchiveFormat.fromName(file.name)
    val split = volumes.size > 1 || format?.split == true || (format == ArchiveFormat.RAR && rarPartName.matches(file.name))
    val destination = File(file.parentFile, ArchiveFormat.outputBaseName(file.name))

    fun nextDestination(): File {
        val parent = requireNotNull(file.parentFile)
        return File(parent, availableName(destination.name) { Files.exists(File(parent, it).toPath(), NOFOLLOW_LINKS) })
    }

    fun verify() {
        check(this == capture(file)) { AppStrings.get(R.string.err_source_changed, file.name) }
    }

    fun deleteIfUnchanged(): Boolean = runCatching {
        format != null && !split && this == capture(file) && file.delete()
    }.getOrDefault(false)

    companion object {
        fun capture(file: File) = ArchiveSource(archiveVolumes(file).map(::identify))

        private fun identify(file: File): ArchiveVolume {
            val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            check(attributes.isRegularFile) { AppStrings.get(R.string.err_file_unreadable, file.name) }
            return ArchiveVolume(file.absoluteFile, attributes.size(), attributes.lastModifiedTime(), attributes.fileIdentity(file))
        }
    }
}

/** A decoder writes only through this sink, including RAR's push-based API. */
private fun ArchiveMember.writeTo(
    file: File,
    write: (OutputStream) -> Unit,
    checkpoint: () -> Unit,
    checkSize: (Long) -> Unit,
    onBytes: (Long) -> Unit = {},
    sync: Boolean = false,
): Long {
    checkSize(size)
    var written = 0L
    val checksum = if (crc >= 0) CRC32() else null
    FileChannel.open(file.toPath(), CREATE_NEW, WRITE).use { channel ->
        val output = Channels.newOutputStream(channel).buffered(ARCHIVE_BUFFER_SIZE)
        write(object : OutputStream() {
            private val single = ByteArray(1)

            override fun write(b: Int) {
                single[0] = b.toByte()
                write(single, 0, 1)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                checkpoint()
                val next = Math.addExact(written, len.toLong())
                checkSize(next)
                check(size < 0 || next <= size) { AppStrings.get(R.string.err_file_size_mismatch) }
                output.write(b, off, len)
                checksum?.update(b, off, len)
                written = next
                onBytes(len.toLong())
            }
        })
        check(size < 0 || written == size) { AppStrings.get(R.string.err_file_incomplete_read) }
        check(checksum == null || checksum.value == crc) { AppStrings.get(R.string.err_zip_checksum) }
        output.flush()
        check(channel.size() == written) { AppStrings.get(R.string.err_incomplete_write) }
        if (sync) channel.force(true)
    }
    return written
}

internal fun extractArchive(
    source: ArchiveSource,
    destination: File,
    maxTotalBytes: Long,
    checkpoint: () -> Unit,
    onTotal: (Long) -> Unit,
    onBytes: (Long) -> Unit,
    sync: Boolean,
    password: String?,
): File = StagedOutput(destination).use { stage ->
    require(maxTotalBytes >= 0L)
    source.verify()
    val reader = ArchiveReader(source.file, password, checkpoint = checkpoint,
        openChannel = if (source.format?.container == Container.RAR) source::openChannel else null)
    val single = reader.format.container == Container.STREAM
    if (!single) check(stage.file.mkdir()) { AppStrings.get(R.string.err_cannot_create_extract_dir) }
    val base = stage.file.canonicalFile.toPath()
    var total = 0L
    val destinationSpace = stage.file.parentFile!!.usableSpace
    fun limit(previous: Long, more: Long) {
        if (more < 0) return // Check unknown sizes as bytes arrive.
        check(more <= maxTotalBytes - previous) {
            AppStrings.get(R.string.err_zip_total_limit, FileFormatters.formatBytes(maxTotalBytes))
        }
        check(destinationSpace <= 0 || more <= destinationSpace - previous) {
            AppStrings.get(R.string.err_zip_space, FileFormatters.formatBytes(previous + more),
                FileFormatters.formatBytes(destinationSpace))
        }
    }
    fun preflight(members: List<ArchiveMember>) {
        var declared = 0L
        for (entry in members) {
            if (entry.isDir || entry.size < 0) continue
            limit(declared, entry.size)
            declared += entry.size
        }
        onTotal(declared)
    }
    reader.scan(::preflight) { entry, write ->
        if (entry.norm.isEmpty()) return@scan true
        val path = if (single) base else base.resolve(entry.norm).normalize().also {
            require(it != base && it.startsWith(base) && it.toFile().canonicalFile.toPath().startsWith(base)) {
                AppStrings.get(R.string.err_zip_invalid_path)
            }
        }
        if (entry.isDir) {
            Files.createDirectories(path)
        } else {
            Files.createDirectories(path.parent)
            total += entry.writeTo(
                path.toFile(), write, checkpoint, { limit(total, it) }, onBytes, sync,
            )
        }
        true
    }
    source.verify()
    checkpoint()
    stage.publish()
}

internal fun extractPreview(
    source: File,
    rawName: String,
    target: File,
    openChannel: (() -> SeekableByteChannel)? = null,
    checkpoint: () -> Unit,
) {
    var found = false
    ArchiveReader(source, openChannel = openChannel, checkpoint = checkpoint).scan { entry, write ->
        if (entry.isDir || entry.raw != rawName) return@scan true
        entry.writeTo(target, write, checkpoint, StorageRepository::checkZipPreviewSize)
        found = true
        false
    }
    check(found) { AppStrings.get(R.string.err_zip_entry_missing) }
}
