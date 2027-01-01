package com.origami.files.data.archive

import com.github.luben.zstd.ZstdInputStream
import com.github.luben.zstd.ZstdOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorInputStream
import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorOutputStream
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.LZMAInputStream
import org.tukaani.xz.XZInputStream
import org.tukaani.xz.XZOutputStream

internal const val ARCHIVE_BUFFER_SIZE = 64 * 1024
internal const val DECODER_MEMORY_KIB = 96 * 1024

internal fun Codec.decode(input: InputStream): InputStream = when (this) {
    Codec.NONE -> input
    Codec.GZIP -> GzipCompressorInputStream.builder().setInputStream(input).setDecompressConcatenated(true).get()
    Codec.BZIP2 -> BZip2CompressorInputStream(input, true)
    Codec.XZ -> XZInputStream(input, DECODER_MEMORY_KIB)
    Codec.ZSTD -> ZstdInputStream(input).setLongMax(26)
    Codec.LZ4 -> FramedLZ4CompressorInputStream(input, true)
    Codec.LZMA -> LZMAInputStream(input, DECODER_MEMORY_KIB)
}

private fun Codec.encode(output: OutputStream): OutputStream = when (this) {
    Codec.NONE -> output
    Codec.GZIP -> GZIPOutputStream(output, ARCHIVE_BUFFER_SIZE)
    Codec.BZIP2 -> BZip2CompressorOutputStream(output)
    Codec.XZ -> XZOutputStream(output, LZMA2Options(1))
    Codec.ZSTD -> ZstdOutputStream(output).setChecksum(true)
    Codec.LZ4 -> FramedLZ4CompressorOutputStream(output)
    Codec.LZMA -> error("Read-only codec")
}

internal fun interface ArchiveWriter {
    fun add(name: String, source: File, body: (OutputStream) -> Unit)
}

/** Writers only receive entries from LocalTransfers' verified, cancellable file walk. */
internal fun writeArchive(target: File, format: ArchiveFormat, write: (ArchiveWriter) -> Unit) {
    require(format in ArchiveFormat.writable)
    when (format.container) {
        Container.ZIP -> ZipOutputStream(target.outputStream().buffered()).use { zip ->
            write { name, file, body ->
                zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
                body(zip)
                zip.closeEntry()
            }
        }
        Container.SEVEN_Z -> SevenZOutputFile(target).use { seven ->
            seven.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, LZMA2Options(1))))
            val output = object : OutputStream() {
                override fun write(b: Int) = seven.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) = seven.write(b, off, len)
            }
            write { name, file, body ->
                seven.putArchiveEntry(seven.createArchiveEntry(file, name))
                body(output)
                seven.closeArchiveEntry()
            }
        }
        Container.TAR -> target.outputStream().buffered(ARCHIVE_BUFFER_SIZE).use { raw ->
            TarArchiveOutputStream(format.codec.encode(raw), Charsets.UTF_8.name()).use { tar ->
                tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                tar.setAddPaxHeadersForNonAsciiNames(true)
                write { name, file, body ->
                    tar.putArchiveEntry(TarArchiveEntry(name).apply {
                        size = if (name.endsWith('/')) 0 else file.length()
                        setModTime(file.lastModified())
                    })
                    body(tar)
                    tar.closeArchiveEntry()
                }
            }
        }
        else -> error("Read-only format")
    }
}
