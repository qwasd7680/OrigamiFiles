package com.origami.files.data.archive

import be.stef.rar.RarArchive
import be.stef.rar4.Rar4HeaderParser
import be.stef.rar4.blocks.Rar4EndBlock
import be.stef.rar4.blocks.Rar4FileBlock
import be.stef.rar5.Rar5Reader
import be.stef.rar5.blocks.Rar5EndBlock
import be.stef.rar5.blocks.Rar5FileBlock
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

internal fun SeekableByteChannel.openRar(password: String?, checkpoint: () -> Unit): RarArchive =
    if (this is RarVolumeChannel) archive(password, checkpoint) else {
        try {
            RarArchive.open(this, password)
        } catch (failure: IOException) {
            if (failure.message != "Multi-volume RAR archive") throw failure
            throw IOException(AppStrings.get(R.string.archive_invalid_volumes), failure)
        }
    }

private fun requireVolume(valid: Boolean) {
    if (!valid) throw IOException(AppStrings.get(R.string.archive_invalid_volumes))
}

/**
 * A virtual stream of packed file extents. Volume headers, recovery data and
 * padding are never fed into the decoder. Only one volume stays open at a time.
 */
internal class RarVolumeChannel(
    private val count: Int,
    private val open: (Int) -> SeekableByteChannel,
) : SeekableByteChannel {
    private data class Extent(val volume: Int, val offset: Long, val start: Long, val end: Long)

    private class Part(val old: Rar4FileBlock? = null, val modern: Rar5FileBlock? = null) {
        val entry: RarArchive.Entry = if (old != null) RarArchive.Entry.fromPart(old)
            else RarArchive.Entry.fromPart(requireNotNull(modern))
        val offset = old?.dataStart ?: modern!!.dataStart
        val end = old?.dataEnd ?: modern!!.dataEnd
        val previous = old?.isContinuedFromPrev ?: modern!!.isPreviousVolume
        val next = old?.isContinuedToNext ?: modern!!.isNextVolume
        val method = old?.compressionMethod ?: modern!!.compressionMethod

        fun matches(other: Part): Boolean = entry.name == other.entry.name &&
            entry.unpackedSize == other.entry.unpackedSize && entry.isEncrypted == other.entry.isEncrypted &&
            method == other.method && (old != null) == (other.old != null)

        fun finish(start: Long, end: Long, tail: Part): RarArchive.Entry {
            if (old != null) old.joinParts(start, end, requireNotNull(tail.old))
            else modern!!.joinParts(start, end, requireNotNull(tail.modern))
            return entry
        }
    }

    private val extents = ArrayList<Extent>()
    private var length = 0L
    private var cursor = 0L
    private var closed = false
    private var current = -1
    private var channel: SeekableByteChannel? = null
    private var checkActive: () -> Unit = {}

    internal fun archive(password: String?, checkpoint: () -> Unit): RarArchive {
        check(!closed && extents.isEmpty())
        checkActive = checkpoint
        val entries = ArrayList<RarArchive.Entry>()
        var rar5: Boolean? = null
        var head: Part? = null
        var start = 0L
        for (index in 0 until count) {
            checkpoint()
            open(index).use { input ->
                val fileLength = input.size()
                requireVolume(fileLength > 0L)
                val v5 = Rar5Reader(password)
                val is5 = v5.read(input)
                requireVolume(rar5 == null || is5 == rar5)
                rar5 = is5
                val last = index == count - 1
                val pieces: List<Part>
                if (is5) {
                    if (v5.hasEncryptedHeaders() && password == null) {
                        return RarArchive.fromParts(this, null, true, emptyList())
                    }
                    val main = v5.mainArchive
                    val end = v5.blocks.lastOrNull() as? Rar5EndBlock
                    requireVolume(main != null && (main.isVolume || count == 1) &&
                        main.volumeNumber == index.toLong() && (index == 0 || main.hasVolumeNumber()))
                    requireVolume(end != null && end.hasMoreVolumes() == !last)
                    pieces = v5.fileBlocks.map { Part(modern = it) }
                } else {
                    val v4 = Rar4HeaderParser()
                    val ok = v4.parse(input, password)
                    if (v4.hasEncryptedHeaders() && password == null) {
                        return RarArchive.fromParts(this, null, true, emptyList())
                    }
                    val end = v4.blocks.lastOrNull() as? Rar4EndBlock
                    requireVolume(ok && v4.mainBlock != null && (v4.isVolume || count == 1))
                    requireVolume(end != null && (end.flags and 1 != 0) == !last &&
                        (end.volumeIndex < 0 || end.volumeIndex == index) &&
                        (index == 0 || !v4.mainBlock.isFirstVolume))
                    pieces = v4.fileBlocks.map { Part(old = it) }
                }
                requireVolume(head == null || pieces.isNotEmpty())
                for ((i, piece) in pieces.withIndex()) {
                    checkpoint()
                    requireVolume(piece.offset >= 0 && piece.end in piece.offset..fileLength)
                    requireVolume(!piece.previous || i == 0)
                    requireVolume(!piece.next || i == pieces.lastIndex)
                    requireVolume(!piece.entry.isDirectory || !piece.previous && !piece.next)
                    val mode = piece.entry.unixMode and 0xf000
                    check(!piece.entry.isRedirect && (mode == 0 || mode == 0x8000 || mode == 0x4000)) {
                        AppStrings.get(R.string.archive_special_entry)
                    }
                    val pending = head
                    if (pending == null) {
                        requireVolume(!piece.previous)
                        check(entries.size < MAX_MEMBERS) { AppStrings.get(R.string.archive_too_many_entries) }
                        head = piece
                        start = length
                    } else requireVolume(piece.previous && pending.matches(piece))
                    val extentEnd = Math.addExact(length, piece.end - piece.offset)
                    if (length < extentEnd) extents += Extent(index, piece.offset, length, extentEnd)
                    length = extentEnd
                    if (!piece.next) {
                        entries.add(checkNotNull(head).finish(start, length, piece))
                        head = null
                    }
                }
            }
        }
        requireVolume(head == null)
        return RarArchive.fromParts(this, password, false, entries)
    }

    private fun checkOpen() { if (closed) throw ClosedChannelException() }

    override fun read(dst: ByteBuffer): Int {
        checkOpen()
        checkActive()
        if (!dst.hasRemaining()) return 0
        if (cursor >= length) return -1
        val found = extents.binarySearch { extent ->
            when {
                cursor >= extent.end -> -1
                cursor < extent.start -> 1
                else -> 0
            }
        }
        requireVolume(found >= 0)
        val span = extents[found]
        if (current != span.volume) {
            channel?.close()
            channel = open(span.volume)
            current = span.volume
        }
        val input = checkNotNull(channel)
        input.position(span.offset + (cursor - span.start))
        val limit = dst.limit()
        try {
            dst.limit(dst.position() + minOf(dst.remaining().toLong(), span.end - cursor).toInt())
            val n = input.read(dst)
            if (n <= 0) throw EOFException(AppStrings.get(R.string.err_file_incomplete_read))
            cursor += n
            return n
        } finally {
            dst.limit(limit)
        }
    }

    override fun position(): Long { checkOpen(); return cursor }
    override fun position(newPosition: Long): SeekableByteChannel {
        checkOpen()
        require(newPosition >= 0)
        cursor = newPosition
        return this
    }

    override fun size(): Long { checkOpen(); return length }
    override fun isOpen() = !closed
    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()
    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()
    override fun close() {
        if (closed) return
        closed = true
        channel?.close()
        channel = null
    }
}
