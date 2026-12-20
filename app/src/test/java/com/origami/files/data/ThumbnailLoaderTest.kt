package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThumbnailLoaderTest {

    @Test
    fun `calculateInSampleSize picks tight power of two for thumbnail and preview`() {
        assertEquals(16, calculateInSampleSize(4000, 3000, 240))
        assertEquals(2, calculateInSampleSize(4000, 3000, 2048))
        assertEquals(1, calculateInSampleSize(1920, 1080, 2048))
        assertEquals(1, calculateInSampleSize(0, 0, 240))
        assertEquals(1, calculateInSampleSize(1000, 1000, 0))
    }

    @Test
    fun `SmbImageRequest cacheKey ignores priority and distinguishes size and mtime`() {
        val high = SmbImageRequest(
            connectionId = "nas1",
            remotePath = "/photos/1.jpg",
            maxDimensionPx = SmbImageRequest.PREVIEW_MAX_DIM_PX,
            lastModifiedMs = 12345L,
            priority = SmbReadPriority.HIGH,
        )
        val prefetch = high.copy(priority = SmbReadPriority.PREFETCH)
        val thumb = high.copy(maxDimensionPx = SmbImageRequest.THUMB_MAX_DIM_PX, isThumbnail = true)
        val modified = high.copy(lastModifiedMs = 99999L)

        assertEquals(high.cacheKey(), prefetch.cacheKey())
        assertNotEquals(high.cacheKey(), thumb.cacheKey())
        assertNotEquals(high.cacheKey(), modified.cacheKey())
        assertEquals(
            thumb.cacheKey(),
            SmbImageRequest.thumbCacheKey("nas1", "/photos/1.jpg", 12345L),
        )
    }

    @Test
    fun `isJpegHeader detects JPEG magic bytes and rejects PNG or short arrays`() {
        assertTrue(isJpegHeader(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte())))
        assertFalse(isJpegHeader(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        assertFalse(isJpegHeader(byteArrayOf()))
        assertFalse(isJpegHeader(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }
}
