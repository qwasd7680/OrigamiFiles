package com.origami.files.data.archive

import com.origami.files.R
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.validLeaf
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.CRC32
import net.lingala.zip4j.ZipFile as PasswordZip
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile

internal class ArchivePasswordRequired(val incorrect: Boolean, cause: Throwable? = null) : IOException(
    AppStrings.get(if (incorrect) R.string.archive_wrong_password else R.string.archive_encrypted),
    cause,
)

/** Paths used for navigation and output are identical. A root marker has an empty path. */
internal class ArchiveMember(
    val raw: String,
    val isDir: Boolean,
    val size: Long,
    val time: Long,
    val crc: Long = -1,
) {
    val norm: String

    init {
        require(raw.length <= 4096) { AppStrings.get(R.string.err_zip_invalid_path) }
        check(!isDir || size <= 0) { AppStrings.get(R.string.err_zip_checksum) }
        val path = raw.replace('\\', '/')
        val parts = path.split('/').filter { it.isNotEmpty() && it != "." }
        require(
            !path.startsWith('/') && (parts.isNotEmpty() || isDir) &&
                parts.firstOrNull()?.getOrNull(1) != ':' &&
                parts.size <= 256 && parts.all(::validLeaf) && (isDir || !path.endsWith('/')),
        ) { AppStrings.get(R.string.err_zip_invalid_path) }
        norm = parts.joinToString("/") + if (isDir && parts.isNotEmpty()) "/" else ""
    }
}

internal const val MAX_MEMBERS = 100_000
private const val MAX_PATH_CHARS = 8 * 1024 * 1024

/** Inspect metadata only. An unreadable archive is not evidence that a password is required. */
internal fun ArchiveSource.requiresPassword(checkpoint: () -> Unit = {}): Boolean = catchingUnlessCancelled {
    checkpoint()
    when (format) {
        ArchiveFormat.ZIP -> ZipFile.builder().setFile(file).setIgnoreLocalFileHeader(true).get().use { zip ->
            zip.entries.asSequence().take(MAX_MEMBERS).any {
                checkpoint()
                it.generalPurposeBit.usesEncryption()
            }
        }
        ArchiveFormat.SEVEN_Z -> try {
            SevenZFile.builder().setFile(file).setMaxMemoryLimitKiB(DECODER_MEMORY_KIB).get().use { seven ->
                // Selecting an entry exposes its codecs even when the index is not encrypted.
                for (i in 0 until MAX_MEMBERS) {
                    checkpoint()
                    val entry = seven.nextEntry ?: break
                    if (entry.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true) {
                        return@use true
                    }
                }
                false
            }
        } catch (_: PasswordRequiredException) {
            true
        }
        ArchiveFormat.RAR, ArchiveFormat.RAR_PARTS -> openChannel().use { channel ->
            val rar = channel.openRar(null, checkpoint)
            rar.areHeadersLocked() || rar.entries.any {
                checkpoint()
                it.isEncrypted
            }
        }
        else -> false
    }
}.getOrDefault(false)

/** The body is usable only during the callback. Returning false stops a single-file preview. */
internal typealias MemberVisitor = (ArchiveMember, (OutputStream) -> Unit) -> Boolean

internal class ArchiveReader(
    private val source: File,
    private val password: String? = null,
    private val locale: Locale = AppStrings.activeLocale(),
    private val openChannel: (() -> SeekableByteChannel)? = null,
    private val checkpoint: () -> Unit,
) {
    // APK, split APK and IPA browsers also use this reader with an explicit ZIP container.
    val format = ArchiveFormat.fromName(source.name) ?: ArchiveFormat.ZIP
    private val buffer = ByteArray(ARCHIVE_BUFFER_SIZE)

    fun index(): List<ArchiveMember> {
        var result = emptyList<ArchiveMember>()
        scan({ result = it }, null)
        return result
    }

    /** Verify every member before the first irreversible cut of a fresh ZIP. */
    fun verifyZip(maxBytes: Long) {
        check(format.container == Container.ZIP)
        var remaining = maxBytes
        scan { entry, write ->
            if (!entry.isDir) {
                val checksum = CRC32()
                var size = 0L
                write(object : OutputStream() {
                    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        size += len
                        remaining -= len
                        check(remaining >= 0 && size <= entry.size) { AppStrings.get(R.string.err_file_size_mismatch) }
                        checksum.update(b, off, len)
                    }
                })
                check(size == entry.size && (entry.crc < 0 || checksum.value == entry.crc)) {
                    AppStrings.get(R.string.err_zip_checksum)
                }
            }
            true
        }
    }

    /** Seekable formats announce all sizes before writing. A TAR is visited in a single pass. */
    fun scan(onIndex: (List<ArchiveMember>) -> Unit = {}, visit: MemberVisitor?) {
        var count = 0
        var pathChars = 0
        fun record(member: ArchiveMember): ArchiveMember {
            checkpoint()
            check(++count <= MAX_MEMBERS && member.raw.length <= MAX_PATH_CHARS - pathChars) {
                AppStrings.get(R.string.archive_too_many_entries)
            }
            pathChars += member.raw.length
            return member
        }

        checkpoint()
        try {
            if (password != null && format == ArchiveFormat.ZIP) {
                readPasswordZip(password, ::record, onIndex, visit)
                return
            }
            when (format.container) {
                Container.ZIP -> (openChannel?.invoke() ?: openArchiveChannel(source)).use { channel ->
                    // The central directory is enough to list a remote ZIP. Only fetch a
                    // local header when getInputStream needs that particular member.
                    val reader = ZipFile.builder().setSeekableByteChannel(channel)
                        .setIgnoreLocalFileHeader(openChannel != null)
                    reader.get().use { zip ->
                        val entries = zip.entries.asSequence().toList()
                        val members = entries.map { e ->
                            check(format == ArchiveFormat.ZIP_DISKS || e.diskNumberStart == 0L) {
                                AppStrings.get(R.string.archive_invalid_volumes)
                            }
                            check(!e.generalPurposeBit.usesEncryption()) { AppStrings.get(R.string.archive_encrypted) }
                            requireRegular(e.unixMode)
                            record(ArchiveMember(zipName(e), e.isDirectory, e.size, e.time, e.crc))
                        }
                        onIndex(members)
                        if (visit != null) for ((i, entry) in entries.withIndex()) {
                            checkpoint()
                            if (!visit(members[i]) { out ->
                                zip.getInputStream(entry).use { copy(it, out) }
                            }) break
                        }
                    }
                }
                Container.SEVEN_Z -> (openChannel?.invoke() ?: openArchiveChannel(source)).use { channel ->
                    SevenZFile.builder().setSeekableByteChannel(channel).setPassword(password)
                        .setMaxMemoryLimitKiB(DECODER_MEMORY_KIB).get().use { seven ->
                            val members = seven.entries.map { e ->
                                check(!e.isAntiItem) { AppStrings.get(R.string.archive_special_entry) }
                                if (e.hasWindowsAttributes && e.windowsAttributes and 0x8000 != 0) {
                                    requireRegular(e.windowsAttributes ushr 16)
                                }
                                val time = if (e.hasLastModifiedDate) e.lastModifiedTime.toMillis() else 0L
                                record(ArchiveMember(
                                    e.name ?: ArchiveFormat.outputBaseName(source.name), e.isDirectory, e.size, time,
                                    if (e.hasCrc) e.crcValue else -1,
                                ))
                            }
                            onIndex(members)
                            if (visit != null) for (member in members) {
                                checkpoint()
                                checkNotNull(seven.nextEntry) { AppStrings.get(R.string.err_file_incomplete_read) }
                                if (!visit(member) { out ->
                                    while (true) {
                                        checkpoint()
                                        val n = seven.read(buffer)
                                        if (n < 0) break
                                        out.write(buffer, 0, n)
                                    }
                                }) break
                            }
                        }
                }
                Container.RAR -> (openChannel?.invoke() ?: openArchiveChannel(source)).use { channel ->
                    val rar = channel.openRar(password, checkpoint)
                    rar.maxDictionarySize = DECODER_MEMORY_KIB * 1024L
                    check(!rar.areHeadersLocked()) { AppStrings.get(R.string.archive_encrypted) }
                    val members = rar.entries.map { e ->
                        check(!e.isRedirect) { AppStrings.get(R.string.archive_special_entry) }
                        requireRegular(e.unixMode)
                        check(!e.isEncrypted || password != null) { AppStrings.get(R.string.archive_encrypted) }
                        record(ArchiveMember(e.name, e.isDirectory, e.unpackedSize, e.modifiedTimeMillis))
                    }
                    onIndex(members)
                    if (visit != null) for ((i, entry) in rar.entries.withIndex()) {
                        checkpoint()
                        if (!visit(members[i]) { out -> rar.extract(entry, out) }) break
                    }
                }
                Container.TAR, Container.STREAM -> source.inputStream().buffered(ARCHIVE_BUFFER_SIZE).use { raw ->
                    format.codec.decode(raw).use { decoded ->
                        if (format.container == Container.STREAM) {
                            val name = ArchiveFormat.outputBaseName(source.name)
                            val member = record(ArchiveMember(name, false, -1, source.lastModified()))
                            if (visit == null) decoded.read() // Validate the header without expanding the whole file.
                            onIndex(listOf(member))
                            visit?.invoke(member) { out -> copy(decoded, out) }
                        } else {
                            val members = mutableListOf<ArchiveMember>()
                            readTar(decoded) { member, body ->
                                record(member)
                                if (visit != null) visit(member, body) else members.add(member)
                            }
                            if (visit == null) onIndex(members)
                        }
                    }
                }
            }
        } catch (e: PasswordRequiredException) {
            throw ArchivePasswordRequired(incorrect = false, cause = e)
        } catch (e: IOException) {
            checkpoint() // A decoder may wrap a cancellation from its output stream.
            throw e
        }
    }

    // Older ZIPs from Windows can omit both the UTF-8 flag and the Unicode
    // extra field. Only fall back when the original name is not valid UTF-8.
    private fun zipName(entry: ZipArchiveEntry): String {
        val name = entry.name
        if (entry.nameSource != ZipArchiveEntry.NameSource.NAME || ('?' !in name && '\uFFFD' !in name)) return name
        val bytes = entry.rawName ?: return name
        if (bytes.toString(Charsets.UTF_8).toByteArray().contentEquals(bytes)) return name
        val fallback = when (locale.language) {
            "zh" -> if (locale.country in setOf("TW", "HK", "MO")) "Big5" else "GB18030"
            "ja" -> "Shift_JIS"
            else -> "IBM437"
        }
        val charset = runCatching { Charset.forName(fallback) }.getOrNull() ?: return name
        return bytes.toString(charset).takeIf { it.toByteArray(charset).contentEquals(bytes) } ?: name
    }

    private fun readPasswordZip(
        password: String,
        record: (ArchiveMember) -> ArchiveMember,
        onIndex: (List<ArchiveMember>) -> Unit,
        visit: MemberVisitor?,
    ) {
        val chars = password.toCharArray()
        try {
            PasswordZip(source, chars).use { zip ->
                check(!zip.isSplitArchive) { AppStrings.get(R.string.archive_invalid_volumes) }
                val entries = zip.fileHeaders
                val members = entries.map { e ->
                    if (e.versionMadeBy ushr 8 == 3) {
                        requireRegular((e.externalFileAttributes[3].toInt() and 0xff) shl 8)
                    }
                    // WinZip AES AE-2 uses the authentication tag checked by zip4j instead of CRC32.
                    val crc = if (e.encryptionMethod == EncryptionMethod.AES) -1L else e.crc
                    record(ArchiveMember(e.fileName, e.isDirectory, e.uncompressedSize, e.lastModifiedTimeEpoch, crc))
                }
                onIndex(members)
                if (visit != null) for ((i, entry) in entries.withIndex()) {
                    checkpoint()
                    if (!visit(members[i]) { out -> zip.getInputStream(entry).use { copy(it, out) } }) break
                }
            }
        } catch (e: ZipException) {
            if (e.type == ZipException.Type.WRONG_PASSWORD) throw ArchivePasswordRequired(incorrect = true)
            throw e
        } finally {
            chars.fill('\u0000')
        }
    }

    private fun requireRegular(mode: Int) {
        val type = mode and 0xf000
        check(type == 0 || type == 0x8000 || type == 0x4000) { AppStrings.get(R.string.archive_special_entry) }
    }

    private fun copy(input: InputStream, output: OutputStream) {
        while (true) {
            checkpoint()
            val n = input.read(buffer)
            if (n < 0) break
            output.write(buffer, 0, n)
        }
    }

    private fun readTar(decoded: InputStream, visit: MemberVisitor) {
        val input = TarInput(decoded, checkpoint)
        // Use a single record as block size. Check the end markers and drain the outer
        // stream to verify its trailer, including a gzip CRC after the last TAR member.
        val tar = object : TarArchiveInputStream(input, 512, Charsets.UTF_8.name()) {
            override fun readRecord(): ByteArray {
                val record = super.readRecord() ?: throw IOException(AppStrings.get(R.string.err_file_incomplete_read))
                if (isAtEOF && !isEOFRecord(record)) throw IOException(AppStrings.get(R.string.err_zip_checksum))
                return record
            }
        }
        while (true) {
            checkpoint()
            val entry = tar.nextEntry ?: break
            check(entry.isCheckSumOK) { AppStrings.get(R.string.err_zip_checksum) }
            when (entry.linkFlag) {
                TarConstants.LF_NORMAL, TarConstants.LF_OLDNORM, TarConstants.LF_DIR -> Unit
                else -> error(AppStrings.get(R.string.archive_special_entry))
            }
            val member = ArchiveMember(entry.name, entry.isDirectory, entry.realSize, entry.lastModifiedTime.toMillis())
            input.allowPayload(member.size)
            if (!visit(member) { out -> copy(tar, out) }) return
        }
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            check((0 until n).all { buffer[it] == 0.toByte() }) { AppStrings.get(R.string.err_zip_checksum) }
        }
    }
}

/** Charge headers and padding against a metadata budget, independently of file payloads. */
private class TarInput(input: InputStream, private val checkpoint: () -> Unit) : FilterInputStream(input) {
    private var left = 64L * 1024 * 1024
    private val skipBuffer = ByteArray(ARCHIVE_BUFFER_SIZE)

    fun allowPayload(bytes: Long) {
        check(bytes >= 0) { AppStrings.get(R.string.err_file_size_mismatch) }
        left += minOf(bytes, Long.MAX_VALUE - left)
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        checkpoint()
        val count = super.read(b, off, len)
        if (count > 0) left -= count
        check(left >= 0) { AppStrings.get(R.string.archive_tar_limit) }
        return count
    }

    override fun read(): Int = if (read(skipBuffer, 0, 1) < 0) -1 else skipBuffer[0].toInt() and 255

    override fun skip(n: Long): Long {
        var skipped = 0L
        while (skipped < n) {
            val count = read(skipBuffer, 0, minOf(skipBuffer.size.toLong(), n - skipped).toInt())
            if (count <= 0) break
            skipped += count
        }
        return skipped
    }
}
