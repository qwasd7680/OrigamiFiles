package com.origami.files.data.ipa

import java.math.BigInteger
import java.nio.ByteBuffer
import java.time.Instant
import kotlin.math.roundToLong

private const val MAX_BYTES = 4 * 1024 * 1024
private const val MAX_OBJECTS = 32_768

private fun ByteBuffer.number(width: Int): Long {
    var value = 0L
    repeat(width) { value = (value shl 8) or (get().toLong() and 0xff) }
    return value
}

/** Decodes a bplist00 dictionary. Limit the expanded tree too, as object references can repeat. */
internal fun readBinaryPlist(bytes: ByteArray): Map<String, Any?> {
    require(bytes.size in 42..MAX_BYTES && String(bytes, 0, 8, Charsets.US_ASCII) == "bplist00")
    val trailer = ByteBuffer.wrap(bytes, bytes.size - 26, 26)
    val offsetWidth = trailer.get().toInt()
    val refWidth = trailer.get().toInt()
    val count = trailer.long
    val root = trailer.long
    val table = trailer.long
    require(offsetWidth in 1..8 && refWidth in 1..8 && count in 1..MAX_OBJECTS.toLong())
    require(root in 0 until count && table >= 9 && table == bytes.size - 32 - count * offsetWidth)
    val directory = ByteBuffer.wrap(bytes, table.toInt(), count.toInt() * offsetWidth)
    val offsets = IntArray(count.toInt()) {
        directory.number(offsetWidth).also { require(it in 8 until table) }.toInt()
    }

    var remainingObjects = MAX_OBJECTS - 1
    var remainingBytes = MAX_BYTES
    fun value(index: Int, depth: Int): Any? {
        require(depth <= 32)
        val start = offsets[index]
        val input = ByteBuffer.wrap(bytes, start, table.toInt() - start)
        val tag = input.get().toInt() and 0xff
        val type = tag ushr 4
        val size = tag and 0xf
        when (tag) {
            0x00 -> return null
            0x08 -> return false
            0x09 -> return true
            in 0x10..0x13 -> return input.number(1 shl size)
            0x14 -> return BigInteger(ByteArray(16).also { input.get(it) })
            0x22 -> return input.float.toDouble()
            0x23 -> return input.double
            0x33 -> {
                val seconds = input.double
                require(seconds.isFinite())
                return Instant.ofEpochSecond(978307200L).plusMillis((seconds * 1000).roundToLong()).toString()
            }
            in 0x80..0x8f -> return BigInteger(1, ByteArray(size + 1).also { input.get(it) })
        }
        val length = if (size < 15) size else {
            val marker = input.get().toInt()
            require(marker in 0x10..0x13)
            input.number(1 shl (marker and 0xf)).also { require(it in 0..MAX_BYTES.toLong()) }.toInt()
        }
        if (type in 4..7) {
            val n = if (type == 6) length * 2 else length
            require(n <= input.remaining() && n <= remainingBytes)
            remainingBytes -= n
            return when (type) {
                4 -> ByteArray(n).also { input.get(it) }
                5 -> String(bytes, input.position(), n, Charsets.US_ASCII)
                6 -> String(bytes, input.position(), n, Charsets.UTF_16BE)
                else -> String(bytes, input.position(), n, Charsets.UTF_8)
            }
        }

        require(type in 0xa..0xd)
        val refs = if (type == 0xd) length * 2 else length
        require(refs <= remainingObjects && refs * refWidth <= input.remaining())
        remainingObjects -= refs
        fun child(): Any? {
            val ref = input.number(refWidth)
            require(ref in 0 until count)
            return value(ref.toInt(), depth + 1)
        }
        if (type != 0xd) return List(length) { child() }
        // Dictionaries store all key references before all value references.
        val keys = List(length) { requireNotNull(child() as? String) }
        return keys.associateWith { child() }.also { require(it.size == length) }
    }

    @Suppress("UNCHECKED_CAST")
    return requireNotNull(value(root.toInt(), 0) as? Map<String, Any?>)
}
