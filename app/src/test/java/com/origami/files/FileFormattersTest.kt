package com.origami.files

import com.origami.files.data.FileFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileFormattersTest {
    @Test
    fun formatsBytesAcrossUnits() {
        assertEquals("0 B", FileFormatters.formatBytes(0))
        assertEquals("512 B", FileFormatters.formatBytes(512))
        assertEquals("2 KB", FileFormatters.formatBytes(2048))
        assertEquals("1.5 MB", FileFormatters.formatBytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.0 GB", FileFormatters.formatBytes(2L * 1024L * 1024L * 1024L))
    }

    @Test
    fun middleEllipsisPreservesFileExtension() {
        val original = "very_long_vacation_video_from_kyoto_trip_2026.mp4"
        val truncated = FileFormatters.middleEllipsis(original, maxChars = 24)
        assertTrue("Expected extension preserved in $truncated", truncated.endsWith(".mp4"))
        assertTrue("Expected ellipsis in $truncated", truncated.contains("…"))
        assertTrue("Expected length <= 24, got ${truncated.length}", truncated.length <= 24)
    }

    @Test
    fun formatsDurations() {
        assertEquals("0:05", FileFormatters.formatDuration(5_000L))
        assertEquals("2:15", FileFormatters.formatDuration(135_000L))
        assertEquals("1:01:01", FileFormatters.formatDuration(3_661_000L))
    }
}
