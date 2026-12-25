package com.origami.files

import com.origami.files.data.RootRepository
import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootParserTest {
    @Test
    fun parsesFullTimeAndShortToyboxLsOutput() {
        val sample = """
            total 16
            drwxr-xr-x  2 root  root   4096 2026-12-20 10:20:30.000000000 +0800 .
            drwxr-xr-x  5 root  root   4096 2026-12-20 10:20:30.000000000 +0800 ..
            drwxrwx--x  3 root  root   4096 2026-12-20 11:00:00.000000000 +0800 app data
            -rw-r--r--  1 root  root  12345 2026-12-20 12:34:56 +0800 build.prop
            -rw-------  1 root  root     42 2026-12-20 12:34:56 +0800 .hidden
            lrwxrwxrwx  1 root  root     11 2026-12-20 12:34:56 +0800 sdcard -> /storage/self/primary
            -rw-r--r--  1 u0_a1 u0_a1  8888 2026-12-20 09:15 cat photo.jpg
        """.trimIndent()

        val visible = RootRepository.parseLsOutput(sample, "/", showHidden = false, directoryLinks = setOf("sdcard"))
        assertEquals(4, visible.size)

        val dir = visible.first { it.name == "app data" }
        assertTrue(dir.isDirectory)
        assertEquals("/app data", dir.path)
        assertTrue(dir.isRootProtected)
        assertEquals("drwxrwx--x", dir.permissions)

        val prop = visible.first { it.name == "build.prop" }
        assertFalse(prop.isDirectory)
        assertEquals(12345L, prop.sizeBytes)

        val link = visible.first { it.name == "sdcard" }
        assertTrue(link.isDirectory)
        assertFalse(RootRepository.parseLsOutput(sample, "/", false).first { it.name == "sdcard" }.isDirectory)
        assertEquals("/sdcard", link.path)

        val img = visible.first { it.name == "cat photo.jpg" }
        assertEquals(FileCategory.IMAGE, img.category)
        assertEquals(8888L, img.sizeBytes)

        val withHidden = RootRepository.parseLsOutput(sample, "/", showHidden = true)
        assertEquals(5, withHidden.size)
        assertTrue(withHidden.any { it.name == ".hidden" })
    }

    @Test
    fun shellQuoteEscapesSingleQuotesAndSpaces() {
        assertEquals("'/data/my folder/it'\"'\"'s file.txt'", RootRepository.shellQuote("/data/my folder/it's file.txt"))
    }
}
