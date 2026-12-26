package com.origami.files.data

/** Optional observer for audio playback. Never opens a stream or performs disk I/O. */
fun interface PlaybackByteCapture {
    fun accept(position: Long, buffer: ByteArray, offset: Int, length: Int)
}

internal data class CapturedSpan(val start: Int, val end: Int)

internal class CapturedPartialBlock(
    val data: ByteArray,
    val spans: List<CapturedSpan>,
)

/**
 * FTP, SFTP and WebDAV bypass PipelinedChunkStream. Retain aligned blocks in the same bounded
 * playback LRU, tracking exact covered byte spans per partial block so extractor seeks
 * (e.g. M4A moov at EOF or OGG duration probes) can assemble complete blocks without ever
 * splicing unverified gaps. Never opens a stream or performs disk I/O.
 */
internal class StreamBlockCapture(
    private val cache: ChunkBlockCache,
    private val key: String,
    private val totalBytes: Long,
    private val blockSize: Int = PipelinedChunkStream.DEFAULT_CHUNK_SIZE,
    private val maxPartialBlocks: Int = DEFAULT_MAX_PARTIAL_BLOCKS,
) : PlaybackByteCapture {

    private class PartialBlock(val size: Int) {
        val data = ByteArray(size)
        val spans = ArrayList<CapturedSpan>(4)
        var coveredBytes = 0
            private set

        fun record(from: Int, to: Int): Int {
            if (from >= to) return 0
            var mergedStart = from
            var mergedEnd = to
            var firstOverlap = -1
            var lastOverlap = -1
            var removedBytes = 0
            for (i in spans.indices) {
                val s = spans[i]
                if (s.end < mergedStart) continue
                if (s.start > mergedEnd) break
                if (firstOverlap < 0) firstOverlap = i
                lastOverlap = i
                mergedStart = minOf(mergedStart, s.start)
                mergedEnd = maxOf(mergedEnd, s.end)
                removedBytes += s.end - s.start
            }
            val added = (mergedEnd - mergedStart) - removedBytes
            if (firstOverlap < 0) {
                val insertAt = spans.indexOfFirst { it.start > mergedStart }.let { if (it < 0) spans.size else it }
                spans.add(insertAt, CapturedSpan(mergedStart, mergedEnd))
            } else {
                spans[firstOverlap] = CapturedSpan(mergedStart, mergedEnd)
                for (i in lastOverlap downTo firstOverlap + 1) {
                    spans.removeAt(i)
                }
            }
            coveredBytes += added
            return added
        }

        val isComplete: Boolean
            get() = spans.size == 1 && spans[0].start == 0 && spans[0].end == size

        fun snapshot(): CapturedPartialBlock = CapturedPartialBlock(
            data = data.copyOf(),
            spans = spans.toList(),
        )
    }

    private val lock = Any()
    private val partials = object : LinkedHashMap<Long, PartialBlock>(maxPartialBlocks + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, PartialBlock>?): Boolean =
            size > maxPartialBlocks
    }
    private var totalObservedNewBytes = 0L

    val observedBytes: Long
        get() = synchronized(lock) { totalObservedNewBytes }

    fun partialSignature(): Long = synchronized(lock) {
        var partialBytes = 0L
        for (block in partials.values) partialBytes += block.coveredBytes
        partials.size.toLong() * 1_000_000_007L + partialBytes * 31L + totalObservedNewBytes
    }

    fun partialSnapshot(): Map<Long, CapturedPartialBlock> = synchronized(lock) {
        if (partials.isEmpty()) return emptyMap()
        val out = HashMap<Long, CapturedPartialBlock>(partials.size)
        for ((index, block) in partials) {
            if (block.spans.isNotEmpty()) out[index] = block.snapshot()
        }
        out
    }

    override fun accept(position: Long, buffer: ByteArray, offset: Int, length: Int) {
        if (length <= 0 || position < 0L || position >= totalBytes) return
        val end = minOf(totalBytes, position + length.toLong())
        var pos = position
        synchronized(lock) {
            while (pos < end) {
                val index = pos / blockSize.toLong()
                val blockStart = index * blockSize.toLong()
                val expectedSize = minOf(blockSize.toLong(), totalBytes - blockStart).toInt()
                val within = (pos - blockStart).toInt()
                val count = minOf(end - pos, (expectedSize - within).toLong()).toInt()
                if (cache.contains(key, index)) {
                    partials.remove(index)
                    pos += count
                    continue
                }
                val block = partials.getOrPut(index) { PartialBlock(expectedSize) }
                val srcOffset = offset + (pos - position).toInt()
                buffer.copyInto(block.data, within, srcOffset, srcOffset + count)
                totalObservedNewBytes += block.record(within, within + count)
                if (block.isComplete) {
                    partials.remove(index)
                    cache.put(key, index, block.data)
                }
                pos += count
            }
        }
    }

    companion object {
        internal const val DEFAULT_MAX_PARTIAL_BLOCKS = 4
    }
}
