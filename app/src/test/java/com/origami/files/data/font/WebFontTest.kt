package com.origami.files.data.font

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WebFontTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(data: ByteArray) = tmp.newFile().apply { writeBytes(data) }

    @Test fun collectionDirectoriesUseAbsoluteOffsetsAndSharedTables() {
        val bytes = ByteBuffer.allocate(82)
            .putInt(0x74746366).putInt(0x10000).putInt(2).putInt(20).putInt(48)
        repeat(2) {
            bytes.putInt(0x10000).putShort(1).putShort(16).putInt(0)
            bytes.putInt(0x6d617870).putInt(0).putInt(76).putInt(6)
        }
        bytes.putInt(0x10000).putShort(501)
        RandomAccessFile(file(bytes.array()), "r").use { font ->
            val offsets = FontInspector.faceOffsets(font)
            assertEquals(listOf(20L, 48L), offsets)
            offsets.forEach { assertEquals(501, FontInspector.read(font, Locale.ENGLISH, it).glyphCount) }
        }
    }

    @Test fun rejectsInvalidCollectionHeadersBeforeAllocatingFaces() {
        for ((count, offset) in listOf(0 to 16, -1 to 16, 999999 to 16, 1 to 4, 1 to -1, 1 to 58)) {
            val bad = ByteBuffer.allocate(64).putInt(0x74746366).putInt(0x10000).putInt(count).putInt(offset)
            RandomAccessFile(file(bad.array()), "r").use { font ->
                assertThrows(IllegalArgumentException::class.java) { FontInspector.faceOffsets(font) }
            }
        }
    }

    private val original = ByteArray(307_201) { (it % 13).toByte() }
    private fun woff(): ByteBuffer {
        val compressed = ByteArrayOutputStream().also { dest ->
            DeflaterOutputStream(dest).use { it.write(original) }
        }.toByteArray()
        val header = 44 + 2 * 20
        // The two directories are sorted by tag, the physical tables are in reverse order.
        val data = ByteBuffer.allocate((header + 8 + compressed.size + 3) and -4)
        data.putInt(0x774f4646).putInt(0x10000).putInt(data.capacity()).putShort(2).putShort(0)
        data.putInt(44 + 8 + ((original.size + 3) and -4)).position(44)
        data.putInt(0x61626364).putInt(header + 8).putInt(compressed.size).putInt(original.size).putInt(1)
        data.putInt(0x6d617870).putInt(header).putInt(6).putInt(6).putInt(2)
        data.putInt(0x10000).putShort(321).putShort(0).put(compressed)
        return data
    }

    @Test fun expandsCompressedAndRawWoffTablesAndCleansUpTheSnapshot() = runBlocking {
        val root = tmp.newFolder()
        val source = file(woff().array())
        WebFontDecoder.use(source, root) { decoded ->
            assertEquals(52 + original.size + 3L, decoded.length())
            RandomAccessFile(decoded, "r").use { input ->
                assertEquals(321, FontInspector.read(input, Locale.US).glyphCount)
                input.seek(20)
                assertEquals(52, input.readInt())
                input.seek(52)
                assertArrayEquals(original, ByteArray(original.size).also(input::readFully))
            }
        }
        assertTrue(root.listFiles()!!.isEmpty())
        assertTrue(source.exists())
    }

    @Test fun rejectsOverlapsAndOversizeOrInconsistentLengthsWithoutLeavingFiles() {
        val root = tmp.newFolder()
        for (bad in listOf(
            woff().putInt(48, 84),
            woff().putInt(48, -4),
            woff().putInt(16, Int.MAX_VALUE),
            woff().putInt(56, original.size + 1),
            woff().putInt(52, 1),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { WebFontDecoder.use(file(bad.array()), root) { error("Invalid WOFF opened") } }
            }
            assertTrue(root.listFiles()!!.isEmpty())
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { WebFontDecoder.use(file(woff().array()), root) { throw CancellationException() } }
        }
        assertTrue(root.listFiles()!!.isEmpty())
    }
}
