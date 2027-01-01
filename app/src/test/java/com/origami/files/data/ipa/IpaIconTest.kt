package com.origami.files.data.ipa

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IpaIconTest {
    @Test
    fun `unfilters Apple icons and converts premultiplied BGRA to ARGB`() {
        val rows = byteArrayOf(
            1, 0, 0, -128, -128, 0, 0, -128, -128, // Sub: half-transparent red, transparent.
            2, -1, 0, -128, 127, 0, -1, 0, -1, // Up: blue, green.
            4, 0, 0, 0, 0, 0, 0, 0, 0, // Paeth: copy previous row.
        )
        val icon = decodeCgbiIcon(cgbi(2, 3, 6, rows))!!
        assertEquals(2, icon.width)
        assertEquals(3, icon.height)
        val blue = 0xff0000ff.toInt()
        val green = 0xff00ff00.toInt()
        assertArrayEquals(intArrayOf(0x80ff0000.toInt(), 0, blue, green, blue, green), icon.colors)
    }

    @Test
    fun `accepts opaque BGR icons and rejects oversized or malformed data`() {
        val pixel = byteArrayOf(0, 1, 2, 3)
        val valid = cgbi(1, 1, 2, pixel)
        val icon = decodeCgbiIcon(valid)
        assertNotNull(icon)
        assertEquals(0xff030201.toInt(), icon!!.colors.single())
        assertNull(decodeCgbiIcon(cgbi(Int.MAX_VALUE, 1, 2, pixel)))
        assertNull(decodeCgbiIcon(cgbi(1, 1, 2, byteArrayOf(5, 1, 2, 3))))
        assertNull(decodeCgbiIcon(cgbi(1, 1, 2, pixel + pixel)))
        assertNull(decodeCgbiIcon(valid.copyOf(valid.size - 1)))
        assertNull(decodeCgbiIcon(ByteArray(0)))
    }

    private fun cgbi(width: Int, height: Int, colorType: Int, rows: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        val png = DataOutputStream(output)
        fun chunk(name: String, data: ByteArray) {
            val bytes = name.toByteArray() + data
            png.writeInt(data.size)
            png.write(bytes)
            png.writeInt(CRC32().apply { update(bytes) }.value.toInt())
        }
        png.writeLong(0x89504e470d0a1a0aUL.toLong())
        chunk("CgBI", byteArrayOf(0x50, 0, 0x20, 2))
        chunk("IHDR", ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(colorType.toByte()).array())
        val deflater = Deflater(1, true)
        val compressed = ByteArrayOutputStream()
        try {
            DeflaterOutputStream(compressed, deflater).use { it.write(rows) }
        } finally {
            deflater.end()
        }
        val data = compressed.toByteArray()
        chunk("IDAT", data.copyOfRange(0, 2))
        chunk("IDAT", data.copyOfRange(2, data.size))
        chunk("IEND", byteArrayOf())
        return output.toByteArray()
    }
}
