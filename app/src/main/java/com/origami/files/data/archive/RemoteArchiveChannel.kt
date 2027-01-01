package com.origami.files.data.archive

import com.origami.files.R
import com.origami.files.data.RemoteRandomAccessHandle
import com.origami.files.i18n.AppStrings
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

/**
 * A read-only view of one server file. Archive readers seek backwards looking for
 * signatures and make many tiny reads, so cache an aligned window, not the whole file.
 * Split sets open a handle only for volumes actually touched by the reader.
 */
internal class RemoteArchiveChannel(
    private val expectedSize: Long,
    private val checkpoint: () -> Unit,
    private val open: () -> RemoteRandomAccessHandle,
) : SeekableByteChannel {
    private var handle: RemoteRandomAccessHandle? = null
    private var closed = false
    private var cursor = 0L
    private val page by lazy { ByteArray(64 * 1024) }
    private var start = -1L
    private var count = 0

    private fun checkOpen() {
        if (closed) throw ClosedChannelException()
    }

    private fun source(): RemoteRandomAccessHandle {
        handle?.let { return it }
        checkpoint()
        val created = open()
        try {
            val actual = created.totalLength
            check(actual > 0 || expectedSize > 0) { AppStrings.get(R.string.err_file_incomplete_read) }
            check(actual <= 0 || expectedSize <= 0 || actual == expectedSize) {
                AppStrings.get(R.string.err_file_size_mismatch)
            }
        } catch (error: Throwable) {
            runCatching { created.close() }
            throw error
        }
        handle = created
        return created
    }

    override fun read(dst: ByteBuffer): Int {
        checkOpen()
        if (!dst.hasRemaining()) return 0
        val length = size()
        if (cursor >= length) return -1
        val before = dst.position()
        while (dst.hasRemaining() && cursor < length) {
            checkpoint()
            if (start < 0 || cursor < start || cursor - start >= count) {
                val offset = cursor - cursor % page.size
                val limit = minOf(page.size.toLong(), length - offset).toInt()
                val reader = source()
                count = 0
                var read = 0
                while (read < limit) {
                    checkpoint()
                    val n = reader.readAt(offset + read, page, read, limit - read)
                    if (n <= 0) throw EOFException(AppStrings.get(R.string.err_file_incomplete_read))
                    read += n
                }
                start = offset
                count = read
            }
            val from = (cursor - start).toInt()
            val n = minOf(dst.remaining(), count - from)
            dst.put(page, from, n)
            cursor += n
        }
        return dst.position() - before
    }

    override fun position(): Long {
        checkOpen()
        return cursor
    }

    override fun position(newPosition: Long): SeekableByteChannel {
        checkOpen()
        require(newPosition >= 0)
        cursor = newPosition
        return this
    }

    override fun size(): Long {
        checkOpen()
        return if (expectedSize > 0) expectedSize else source().totalLength
    }

    override fun isOpen(): Boolean = !closed
    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()
    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()

    override fun close() {
        if (closed) return
        closed = true
        handle?.close()
        handle = null
    }
}
