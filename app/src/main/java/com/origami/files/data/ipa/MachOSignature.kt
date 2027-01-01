package com.origami.files.data.ipa

import com.origami.files.data.ApkCertificateInfo
import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

internal enum class IpaSignature { SIGNED, AD_HOC, UNSIGNED, UNKNOWN }

internal data class IpaSigningInfo(
    val status: IpaSignature,
    val certificates: List<ApkCertificateInfo> = emptyList(),
)

/** Extracts embedded signer details without checking trust or code integrity. */
internal fun inspectMachOSignature(
    input: InputStream,
    size: Long,
    ensureActive: () -> Unit = {},
): IpaSigningInfo = try {
    require(size in 28L..512L * 1024 * 1024)
    val reader = MachOReader(DataInputStream(input), ensureActive)
    val status = reader.inspect(size)
    IpaSigningInfo(status, if (status == IpaSignature.SIGNED) reader.certificates.values.toList() else emptyList())
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    IpaSigningInfo(IpaSignature.UNKNOWN)
}

private const val LC_CODE_SIGNATURE = 0x1d
private const val CS_ADHOC = 0x2
private const val CSSLOT_SIGNATURE = 0x10000
private const val MAX_CMS_BYTES = 1024 * 1024

private class MachOReader(private val input: DataInputStream, private val ensureActive: () -> Unit) {
    val certificates = linkedMapOf<String, ApkCertificateInfo>()
    private var position = 0L
    private val scratch = ByteArray(32 * 1024)

    // ZIP entries are forward-only. Discard the executable body in fixed-size chunks.
    private fun read(offset: Long, length: Int): ByteBuffer {
        require(offset >= position)
        ensureActive()
        while (position < offset) {
            val chunk = minOf(offset - position, scratch.size.toLong()).toInt()
            input.readFully(scratch, 0, chunk)
            position += chunk
            ensureActive()
        }
        position += length
        return ByteBuffer.wrap(ByteArray(length).also(input::readFully))
    }

    fun inspect(size: Long): IpaSignature {
        val header = read(0, 8)
        val magic = header.int.toUInt()
        val width = when (magic) {
            0xcafebabeu -> 20
            0xcafebabfu -> 32
            else -> return thin(0, size, magic)
        }
        val count = header.int
        require(count in 1..16)
        val table = read(8, count * width)
        val slices = List(count) { i ->
            table.position(i * width + 8)
            if (width == 32) table.long to table.long else table.int.toLong() to table.int.toLong()
        }.sortedBy { it.first }
        var end = position
        val statuses = slices.map { (start, length) ->
            require(start in end..size && length in 28..size - start)
            end = start + length
            thin(start, length, read(start, 4).int.toUInt())
        }
        return statuses.distinct().singleOrNull() ?: IpaSignature.UNKNOWN
    }

    private fun thin(start: Long, size: Long, magic: UInt): IpaSignature {
        val order = when (magic) {
            0xcefaedfeu, 0xcffaedfeu -> ByteOrder.LITTLE_ENDIAN
            0xfeedfaceu, 0xfeedfacfu -> ByteOrder.BIG_ENDIAN
            else -> return IpaSignature.UNKNOWN
        }
        val headerSize = if (magic == 0xcffaedfeu || magic == 0xfeedfacfu) 32 else 28
        require(size >= headerSize)
        val header = read(start + 12, headerSize - 12).order(order)
        require(header.int == 2) // MH_EXECUTE
        val count = header.int
        val bytes = header.int
        require(bytes in 0..1024 * 1024 && bytes + headerSize <= size && count in 0..bytes / 8)
        val commands = read(start + headerSize, bytes).order(order)
        var offset = 0
        var length = 0
        repeat(count) {
            require(commands.remaining() >= 8)
            val at = commands.position()
            val command = commands.int
            val width = commands.int
            require(width in 8..bytes - at && width % 4 == 0)
            if (command == LC_CODE_SIGNATURE) {
                require(width == 16 && offset == 0)
                offset = commands.int
                length = commands.int
                require(offset >= headerSize + bytes && length in 12..size - offset)
            }
            commands.position(at + width)
        }
        require(!commands.hasRemaining())
        return if (offset == 0) IpaSignature.UNSIGNED else signature(start + offset, length)
    }

    // Apple CS_SuperBlob and its indexed sub-blobs are always big-endian.
    private fun signature(start: Long, size: Int): IpaSignature {
        val header = read(start, 12)
        require(header.int.toUInt() == 0xfade0cc0u)
        val length = header.int
        val count = header.int
        require(count in 1..64 && length in 12 + count * 8..size)
        val index = read(start + 12, count * 8)
        val slots = List(count) { index.int to index.int }.sortedBy { it.second }
        require(slots.distinctBy { it.first }.size == count)
        var end = 12 + count * 8
        var flags: Int? = null
        var cms: ByteArray? = null
        for ((type, offset) in slots) {
            require(offset in end..length - 8)
            val blob = read(start + offset, 8)
            val magic = blob.int.toUInt()
            val bytes = blob.int
            require(bytes in 8..length - offset)
            end = offset + bytes
            when (type) {
                0 -> {
                    require(magic == 0xfade0c02u && bytes >= 44)
                    flags = read(start + offset + 12, 4).int
                }
                CSSLOT_SIGNATURE -> {
                    require(magic == 0xfade0b01u && bytes - 8 <= MAX_CMS_BYTES)
                    // Ad hoc signatures can include an empty CMS wrapper.
                    if (bytes > 8) cms = read(start + offset + 8, bytes - 8).array()
                }
            }
        }
        read(start + length, 0) // Reject a truncated final blob.
        if (flags == null) return IpaSignature.UNKNOWN
        if (flags and CS_ADHOC != 0) return IpaSignature.AD_HOC
        val signed = readSignerCertificates(cms ?: return IpaSignature.UNKNOWN)
        signed.certificates.forEach { certificates[it.sha256] = it }
        return signed.status
    }
}
