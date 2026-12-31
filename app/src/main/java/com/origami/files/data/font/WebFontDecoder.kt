package com.origami.files.data.font

import com.github.khoben.libwoff2dec.Woff2Decoder
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Inflater
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Decode only the font data. Never extract optional metadata or private blocks from a web font. */
internal object WebFontDecoder {
    private const val WOFF = 0x774f4646
    private const val WOFF2 = 0x774f4632
    private const val MAX_BYTES = 128L * 1024 * 1024
    private const val MAX_WOFF2_INPUT = 32L * 1024 * 1024

    /** A web font snapshot lives only for the preview, including retries and cancellation. */
    suspend fun <T> use(source: File, cacheDir: File, block: suspend (File) -> T): T {
        val magic = RandomAccessFile(source, "r").use { it.readInt() }
        if (magic != WOFF && magic != WOFF2) return block(source)
        val target = File.createTempFile("font-", ".sfnt", cacheDir)
        try {
            RandomAccessFile(source, "r").use { file ->
                val job = currentCoroutineContext()
                if (magic == WOFF) decodeWoff(file, target) { job.ensureActive() }
                else decodeWoff2(file, target) { job.ensureActive() }
                job.ensureActive()
            }
            return block(target)
        } finally {
            target.delete()
        }
    }

    private data class Table(
        val tag: Int,
        val offset: Int,
        val compressed: Int,
        val length: Int,
        val checksum: Int,
        var outputOffset: Int = 0,
    )

    // WOFF 1.0 stores the original sfnt tables individually, optionally compressed with zlib.
    internal fun decodeWoff(file: RandomAccessFile, target: File, checkActive: () -> Unit = {}) {
        val bytes = file.length()
        require(bytes in 44..MAX_BYTES && file.readInt() == WOFF)
        val flavor = file.readInt()
        require(file.readInt().toLong() == bytes)
        val count = file.readUnsignedShort()
        require(count in 1..4095 && file.readUnsignedShort() == 0)
        val expected = file.readInt().toLong()
        require(expected in 12..MAX_BYTES)
        file.seek(44)
        val tables = List(count) {
            Table(file.readInt(), file.readInt(), file.readInt(), file.readInt(), file.readInt())
        }
        require(tables.map { it.tag }.distinct().size == count)
        val physical = tables.sortedBy { it.offset }
        var inputEnd = 44L + 20L * count
        var outputEnd = 12L + 16L * count
        for (table in physical) {
            require(table.offset >= inputEnd && table.offset % 4 == 0 && table.compressed in 0..table.length)
            inputEnd = table.offset.toLong() + table.compressed
            require(inputEnd <= bytes)
            table.outputOffset = outputEnd.toInt()
            outputEnd += (table.length + 3L) and -4L
            require(outputEnd <= expected)
        }
        require(outputEnd == expected)
        target.outputStream().buffered().let(::DataOutputStream).use { out ->
            val power = Integer.highestOneBit(count)
            out.writeInt(flavor)
            out.writeShort(count)
            out.writeShort(16 * power)
            out.writeShort(Integer.numberOfTrailingZeros(power))
            out.writeShort(16 * (count - power))
            for (table in tables.sortedBy { it.tag.toUInt() }) {
                out.writeInt(table.tag)
                out.writeInt(table.checksum)
                out.writeInt(table.outputOffset)
                out.writeInt(table.length)
            }
            val input = ByteArray(32 * 1024)
            val output = ByteArray(input.size)
            for (table in physical) {
                file.seek(table.offset.toLong())
                val inflater = if (table.length == table.compressed) null else Inflater()
                var remaining = table.compressed
                var written = 0
                try {
                    while (remaining > 0) {
                        checkActive()
                        val size = minOf(input.size, remaining)
                        file.readFully(input, 0, size)
                        remaining -= size
                        if (inflater == null) {
                            out.write(input, 0, size)
                            written += size
                        } else {
                            inflater.setInput(input, 0, size)
                            while (!inflater.needsInput() && !inflater.finished()) {
                                checkActive()
                                val n = inflater.inflate(output)
                                require(n > 0 || inflater.finished() || inflater.needsInput())
                                require(n <= table.length - written)
                                out.write(output, 0, n)
                                written += n
                            }
                            require(!inflater.finished() || (inflater.remaining == 0 && remaining == 0))
                        }
                    }
                    require(written == table.length && (inflater == null || inflater.finished()))
                } finally {
                    inflater?.end()
                }
                repeat((4 - table.length % 4) % 4) { out.writeByte(0) }
            }
        }
    }

    private fun decodeWoff2(file: RandomAccessFile, target: File, checkActive: () -> Unit) {
        val length = file.length()
        require(length in 48..MAX_WOFF2_INPUT && file.readInt() == WOFF2)
        file.readInt() // flavor, possibly a collection
        require(file.readInt().toLong() == length && file.readUnsignedShort() in 1..4095)
        file.readUnsignedShort()
        // A WOFF2 decoder can change table sizes when rebuilding the glyph and location tables.
        require(file.readInt().toLong() in 12..MAX_BYTES && file.readInt().toLong() in 1..length - 48)
        // Give the native decoder a bounded snapshot, including for mutable files and non-BMP paths.
        val snapshot = File.createTempFile("webfont-", ".woff2", target.parentFile)
        try {
            file.seek(0)
            snapshot.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var left = length
                while (left > 0) {
                    checkActive()
                    val size = minOf(left, buffer.size.toLong()).toInt()
                    file.readFully(buffer, 0, size)
                    out.write(buffer, 0, size)
                    left -= size
                }
            }
            val decoded = try {
                Woff2Decoder.decodeFile(snapshot.path, target.path)
            } catch (e: LinkageError) {
                throw IllegalStateException("WOFF2 decoder unavailable", e)
            }
            require(decoded && target.length() in 12..MAX_BYTES)
        } finally {
            snapshot.delete()
        }
    }
}
