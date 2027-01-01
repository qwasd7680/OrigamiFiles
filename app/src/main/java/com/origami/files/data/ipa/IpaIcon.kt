package com.origami.files.data.ipa

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.origami.files.data.calculateInSampleSize
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.math.abs

private const val MAX_SIDE = 1024
private const val CGBI = 0x43674249
private const val IHDR = 0x49484452
private const val IDAT = 0x49444154
private const val IEND = 0x49454e44

internal fun decodeIpaIcon(file: File): Bitmap? = runCatching {
    val bytes = readIpaIcon(file) ?: return null
    if (bytes.size >= 16 && ByteBuffer.wrap(bytes).getInt(12) == CGBI) {
        val icon = decodeCgbiIcon(bytes) ?: return null
        Bitmap.createBitmap(icon.colors, icon.width, icon.height, Bitmap.Config.ARGB_8888)
    } else {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..MAX_SIDE || options.outHeight !in 1..MAX_SIDE) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = calculateInSampleSize(options.outWidth, options.outHeight, 256)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}.getOrNull()

internal class IconPixels(val width: Int, val height: Int, val colors: IntArray)

/** Apple's optimized icons use raw DEFLATE and premultiplied BGR(A) scanlines. */
internal fun decodeCgbiIcon(bytes: ByteArray): IconPixels? = runCatching {
    val png = ByteBuffer.wrap(bytes)
    if (png.long != 0x89504e470d0a1a0aUL.toLong() || png.getInt(12) != CGBI) return null
    val compressed = ByteArrayOutputStream()
    val crc = CRC32()
    var width = 0
    var height = 0
    var channels = 0
    while (true) {
        val size = png.int
        val type = png.int
        if (size !in 0..(png.remaining() - 4)) return null
        val start = png.position()
        crc.reset()
        crc.update(bytes, start - 4, size + 4)
        if (crc.value.toInt() != png.getInt(start + size)) return null
        when (type) {
            IHDR -> {
                if (size != 13 || width != 0) return null
                width = png.int
                height = png.int
                if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE || png.get().toInt() != 8) return null
                channels = when (png.get().toInt()) {
                    2 -> 3
                    6 -> 4
                    else -> return null
                }
                if (png.short.toInt() != 0 || png.get().toInt() != 0) return null // Non-interlaced only.
            }
            IDAT -> compressed.write(bytes, start, size)
            IEND -> break
        }
        png.position(start + size + 4)
    }
    if (width == 0 || compressed.size() == 0) return null
    val inflater = Inflater(true)
    try {
        val stream = InflaterInputStream(compressed.toByteArray().inputStream(), inflater)
        DataInputStream(stream).use { it.readRows(width, height, channels) }
    } finally {
        inflater.end()
    }
}.getOrNull()

private fun DataInputStream.readRows(width: Int, height: Int, channels: Int): IconPixels? {
    val sample = calculateInSampleSize(width, height, 256)
    val outWidth = (width + sample - 1) / sample
    val outHeight = (height + sample - 1) / sample
    val colors = IntArray(outWidth * outHeight)
    var above = ByteArray(width * channels)
    var row = ByteArray(above.size)
    for (y in 0 until height) {
        val filter = readUnsignedByte()
        readFully(row)
        for (i in row.indices) {
            val left = if (i >= channels) row[i - channels].unsigned() else 0
            val up = above[i].unsigned()
            val predictor = when (filter) {
                0 -> 0
                1 -> left
                2 -> up
                3 -> (left + up) / 2
                4 -> paeth(left, up, if (i >= channels) above[i - channels].unsigned() else 0)
                else -> return null
            }
            row[i] = (row[i] + predictor).toByte()
        }
        if (y % sample == 0) {
            for (x in 0 until width step sample) {
                val i = x * channels
                val alpha = if (channels == 4) row[i + 3].unsigned() else 255
                if (alpha == 0) continue
                fun channel(offset: Int) = ((row[i + offset].unsigned() * 255 + alpha / 2) / alpha).coerceAtMost(255)
                colors[y / sample * outWidth + x / sample] =
                    (alpha shl 24) or (channel(2) shl 16) or (channel(1) shl 8) or channel(0)
            }
        }
        val old = above
        above = row
        row = old
    }
    if (read() != -1) return null
    return IconPixels(outWidth, outHeight, colors)
}

private fun Byte.unsigned() = toInt() and 0xff

private fun paeth(left: Int, up: Int, diagonal: Int): Int {
    val p = left + up - diagonal
    val a = abs(p - left)
    val b = abs(p - up)
    val c = abs(p - diagonal)
    return when {
        a <= b && a <= c -> left
        b <= c -> up
        else -> diagonal
    }
}
