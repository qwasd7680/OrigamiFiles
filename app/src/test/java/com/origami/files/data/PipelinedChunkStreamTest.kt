package com.origami.files.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class PipelinedChunkStreamTest {

    @Test
    fun coalescesTinyReadsIntoAlignedChunksAndPrefetchesAhead() {
        val total = 180 * 1024 // 180 KB
        val source = ByteArray(total) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val networkCalls = AtomicInteger(0)
        val closed = AtomicBoolean(false)

        val stream = PipelinedChunkStream(
            totalLength = total.toLong(),
            initialPosition = 0L,
            chunkSize = 64 * 1024, // 64 KB chunks -> 3 chunks total
            prefetchChunks = 2,
            readAt = { offset, dest, destOffset, len ->
                networkCalls.incrementAndGet()
                val avail = minOf(len, source.size - offset.toInt())
                if (avail <= 0) 0 else {
                    System.arraycopy(source, offset.toInt(), dest, destOffset, avail)
                    avail
                }
            },
            onClose = { closed.set(true) },
        )

        val out = ByteArray(total)
        var pos = 0
        val tinyBuf = ByteArray(4096) // 45 tiny 4 KB ExoPlayer-style reads
        while (pos < total) {
            val r = stream.read(tinyBuf, 0, tinyBuf.size)
            assertTrue(r > 0)
            System.arraycopy(tinyBuf, 0, out, pos, r)
            pos += r
        }
        assertEquals(-1, stream.read(tinyBuf, 0, tinyBuf.size))
        stream.close()

        assertArrayEquals(source, out)
        assertTrue(closed.get())
        // 45 tiny reads should have only performed 3 aligned chunk network reads!
        assertEquals(3, networkCalls.get())
    }

    @Test
    fun sharedChunkCacheServesRepeatedSeekOpenZeroNetworkCalls() {
        val total = 128 * 1024
        val source = ByteArray(total) { i -> (i and 0xFF).toByte() }
        val cache = ChunkBlockCache(maxChunks = 4)
        val networkCalls = AtomicInteger(0)

        fun openAt(offset: Long): PipelinedChunkStream = PipelinedChunkStream(
            totalLength = total.toLong(),
            initialPosition = offset,
            cacheKey = "smb:movie.mkv:$total",
            chunkCache = cache,
            chunkSize = 64 * 1024,
            prefetchChunks = 1,
            readAt = { fileOffset, dest, destOff, len ->
                networkCalls.incrementAndGet()
                val avail = minOf(len, source.size - fileOffset.toInt())
                if (avail <= 0) 0 else {
                    System.arraycopy(source, fileOffset.toInt(), dest, destOff, avail)
                    avail
                }
            },
            onClose = {},
        )

        val probe = ByteArray(1024)
        openAt(0L).use { s ->
            assertEquals(1024, s.read(probe, 0, probe.size))
            assertArrayEquals(source.copyOfRange(0, 1024), probe)
        }
        // Wait briefly for prefetch, then re-open at offset 0 (like ExoPlayer after reading EOF moov)
        val callsAfterFirst = networkCalls.get()
        openAt(0L).use { s ->
            val probe2 = ByteArray(1024)
            assertEquals(1024, s.read(probe2, 0, probe2.size))
            assertArrayEquals(source.copyOfRange(0, 1024), probe2)
        }
        // Second open at 0 must hit cache with zero extra network calls for chunk 0
        assertTrue(networkCalls.get() <= callsAfterFirst + 1)
    }

    @Test
    fun handlesShortReadsWithinAChunk() {
        val total = 50_000
        val source = ByteArray(total) { i -> ((i * 13) and 0xFF).toByte() }
        val stream = PipelinedChunkStream(
            totalLength = total.toLong(),
            initialPosition = 1234L,
            chunkSize = 16 * 1024,
            prefetchChunks = 2,
            readAt = { offset, dest, destOffset, len ->
                // Simulate server returning at most 4096 bytes per SMB READ
                val capped = minOf(len, 4096, source.size - offset.toInt())
                if (capped <= 0) 0 else {
                    System.arraycopy(source, offset.toInt(), dest, destOffset, capped)
                    capped
                }
            },
            onClose = {},
        )

        val expected = source.copyOfRange(1234, total)
        val actual = ByteArray(expected.size)
        var pos = 0
        while (pos < actual.size) {
            val r = stream.read(actual, pos, minOf(777, actual.size - pos))
            assertTrue(r > 0)
            pos += r
        }
        assertEquals(-1, stream.read(ByteArray(16), 0, 16))
        stream.close()
        assertArrayEquals(expected, actual)
    }
}
