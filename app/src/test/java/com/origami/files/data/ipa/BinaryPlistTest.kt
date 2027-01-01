package com.origami.files.data.ipa

import java.nio.ByteBuffer
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BinaryPlistTest {
    @Test fun readsPlistlibInfoWithUnicodeAndNestedIcons() {
        // Produced with Python plistlib.dumps(..., fmt=plistlib.FMT_BINARY).
        val input = Base64.getDecoder().decode(
            "YnBsaXN0MDDUAQIDBAUGBw5fEBNDRkJ1bmRsZURpc3BsYXlOYW1lXxASQ0ZCdW5kbGVJZGVudGlmaWVy" +
                "XUNGQnVuZGxlSWNvbnNWVmFsdWVzZWKYfrgAINg93MRfEBNjb20uZXhhbXBsZS5vcmlnYW1p0QgJXxAT" +
                "Q0ZCdW5kbGVQcmltYXJ5SWNvbtEKC18QEUNGQnVuZGxlSWNvbkZpbGVzogwNVEljb25XSWNvbkAyeKcP" +
                "EBESExQVCAkQ/xP/////////+CM/9AAAAAAAADNBws9OwAAAAEMA/wgIESc8SlFccnWLjqKlqrK6u7y+" +
                "x9DZAAAAAAAAAQEAAAAAAAAAFgAAAAAAAAAAAAAAAAAAAN0=",
        )
        val info = readBinaryPlist(input)
        assertEquals("折纸 📄", info["CFBundleDisplayName"])
        assertEquals("com.example.origami", info["CFBundleIdentifier"])
        val icons = info["CFBundleIcons"] as Map<*, *>
        val primary = icons["CFBundlePrimaryIcon"] as Map<*, *>
        assertEquals(listOf("Icon", "Icon@2x"), primary["CFBundleIconFiles"])
        val values = info["Values"] as List<*>
        assertEquals(listOf(false, true, 255L, -8L, 1.25, "2021-01-01T00:00:00Z"), values.dropLast(1))
        assertArrayEquals(byteArrayOf(0, -1, 8), values.last() as ByteArray)
    }

    // Two-byte offsets and references, with the root dictionary at the end.
    private fun dictionary(value: ByteArray): ByteArray {
        val table = 8 + 2 + value.size + 5
        return ByteBuffer.allocate(table + 6 + 32).apply {
            put("bplist00".toByteArray())
            put(0x51).put('k'.code.toByte()).put(value)
            put(0xd1.toByte()).putShort(0).putShort(1)
            putShort(8).putShort(10).putShort((table - 5).toShort())
            put(ByteArray(6)).put(2).put(2).putLong(3).putLong(2).putLong(table.toLong())
        }.array()
    }

    @Test fun acceptsSharedReferencesButRejectsCyclesAndMissingObjects() {
        val repeated = dictionary(byteArrayOf(0xa2.toByte(), 0, 0, 0, 0))
        assertEquals(listOf("k", "k"), readBinaryPlist(repeated)["k"])
        for (ref in listOf(1, 2, 3)) {
            val bad = dictionary(byteArrayOf(0xa1.toByte(), 0, ref.toByte()))
            assertThrows(IllegalArgumentException::class.java) { readBinaryPlist(bad) }
        }
    }

    @Test fun rejectsInvalidOffsetsAndOversizedLengthsBeforeAllocation() {
        val huge = dictionary(ByteBuffer.allocate(10).put(0x4f).put(0x13).putLong(Long.MAX_VALUE).array())
        val badTable = dictionary(byteArrayOf(0x08)).apply { this[lastIndex] = 0 }
        val badOffset = dictionary(byteArrayOf(0x08)).apply { this[size - 38] = 1 }
        val badCount = dictionary(byteArrayOf(0x08)).apply { this[size - 24] = 1 }
        for (bad in listOf(huge, badTable, badOffset, badCount, ByteArray(0))) {
            assertThrows(IllegalArgumentException::class.java) { readBinaryPlist(bad) }
        }
    }
}
