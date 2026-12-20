package com.origami.files

import com.origami.files.data.SmbPathUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbPathTest {
    @Test
    fun normalizesAndConvertsSmbPaths() {
        assertEquals("Photos/2026/Kyoto", SmbPathUtils.normalize("""\Photos\\2026/Kyoto/"""))
        assertEquals("""Photos\2026\Kyoto""", SmbPathUtils.toSmbPath("Photos/2026/Kyoto"))
        assertEquals("Photos/2026/Kyoto/IMG_001.jpg", SmbPathUtils.childPath("Photos/2026/Kyoto", "IMG_001.jpg"))
        assertEquals("Photos/2026", SmbPathUtils.parentPath("Photos/2026/Kyoto"))
        assertEquals("", SmbPathUtils.parentPath("Photos"))
        assertEquals("", SmbPathUtils.normalize("/"))
    }

    @Test
    fun buildsBreadcrumbSegments() {
        val segs = SmbPathUtils.segments("Photos/2026/Summer")
        assertEquals(
            listOf(
                "Photos" to "Photos",
                "2026" to "Photos/2026",
                "Summer" to "Photos/2026/Summer",
            ),
            segs,
        )
        assertTrue(SmbPathUtils.segments("").isEmpty())
    }
}
