package com.origami.files.data.nearby

import com.origami.files.data.StagedOutput
import com.origami.files.data.validLeaf
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ShareIssue {
    PERMISSION, BLUETOOTH_OFF, WIFI_OFF, LOCATION_OFF, NO_BLUETOOTH, NO_WIFI, DISCOVERY,
    BUSY, CONNECTION, TIMEOUT, WRONG_DEVICE, INVALID_FILE, TOO_MANY, NO_SPACE, DECLINED,
    CORRUPT, SAVE_FAILED, DISCONNECTED, UNSUPPORTED,
}

internal class ShareFailure(val issue: ShareIssue) : IOException(issue.name)

internal data class SharedFile(val name: String, val size: Long)
internal class SendSource(val file: SharedFile, val verify: () -> Unit = {}, val open: () -> InputStream)
internal data class ShareOffer(val device: String, val files: List<SharedFile>) {
    val totalBytes: Long

    init {
        if (files.size !in 1..MAX_SHARE_FILES) throw ShareFailure(ShareIssue.TOO_MANY)
        if (!safeText(device, 96)) throw ShareFailure(ShareIssue.INVALID_FILE)
        var total = 0L
        for ((name, size) in files) {
            if (!validLeaf(name) || !safeText(name, MAX_NAME_BYTES) || size !in 0..(Long.MAX_VALUE - total)) {
                throw ShareFailure(ShareIssue.INVALID_FILE)
            }
            total += size
        }
        totalBytes = total
    }
}

internal const val MAX_SHARE_FILES = 256
private const val MAX_NAME_BYTES = 255
private const val BUFFER_SIZE = 128 * 1024
private const val TURBO_BLOCK_SIZE = 512 * 1024
private const val TURBO_BLOCKS = 3
private const val VERSION = 0x4F465301 // OFS, wire format version 1
private const val ACCEPT = 1
private const val DECLINE = 2
private const val NO_SPACE = 3
private const val SAVED = 4
private const val PENDING = 5
private const val COMPLETE = 6
private const val PREFIX_READY = 7
private const val MAX_RECONNECTS = 2

internal fun safeText(value: String, maxBytes: Int): Boolean =
    value.isNotBlank() && value.length <= maxBytes && value.toByteArray().size <= maxBytes &&
        value.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }

private fun DataOutputStream.writeText(value: String) {
    val bytes = value.toByteArray()
    writeShort(bytes.size)
    write(bytes)
}

private fun DataInputStream.readText(max: Int): String {
    val length = readUnsignedShort()
    if (length !in 1..max) throw ShareFailure(ShareIssue.INVALID_FILE)
    return ByteArray(length).also { readFully(it) }.decodeToString(throwOnInvalidSequence = true)
}

/**
 * One offer per share. Old peers use the original v1 framing. Only negotiated, accepted
 * transfers receive an in-memory ticket for reconnecting to the same TLS endpoint.
 */
internal class ShareProtocol(
    input: InputStream,
    output: OutputStream,
    private val reconnect: (suspend () -> ShareStreams)? = null,
    private val trace: ShareTrace? = null,
) {
    private var reader = DataInputStream(input.buffered(BUFFER_SIZE))
    private var writer = DataOutputStream(output.buffered(BUFFER_SIZE))
    private val ticket = if (reconnect != null) ByteArray(32) else null
    private var reconnects = 0
    var onRecovery: (Boolean) -> Unit = {}
    private val blocks = List(TURBO_BLOCKS) { lazy(LazyThreadSafetyMode.NONE) { ByteArray(TURBO_BLOCK_SIZE) } }
    @Volatile var lastActivity = System.nanoTime()
        private set

    private fun active() { lastActivity = System.nanoTime() }

    // Only socket operations can cause a recovery. Never retry an invalid source,
    // rejected offer, storage failure, integrity error or explicit cancellation.
    private class LinkLost(val error: IOException) : IOException(error)

    private inline fun <T> wire(block: () -> T): T = try {
        block().also { active() }
    } catch (error: IOException) {
        if (error is ShareFailure) throw error
        throw LinkLost(error)
    }

    private suspend fun restore(lost: LinkLost, exchange: (ByteArray) -> Unit) {
        currentCoroutineContext().ensureActive()
        if (reconnect == null || ticket == null || reconnects >= MAX_RECONNECTS || !lost.error.isLinkLoss()) {
            throw lost.error
        }
        reconnects++
        trace?.mark("transfer.reconnect", lost.error)
        onRecovery(true)
        try {
            active()
            val streams = reconnect()
            currentCoroutineContext().ensureActive()
            reader = DataInputStream(streams.input.buffered(BUFFER_SIZE))
            writer = DataOutputStream(streams.output.buffered(BUFFER_SIZE))
            exchange(ticket)
            active()
            trace?.mark("transfer.resumed")
        } finally {
            onRecovery(false)
        }
    }

    private suspend fun reportPosition(lost: LinkLost, index: Int, written: Long) {
        restore(lost) { proof ->
            val presented = ByteArray(proof.size).also { reader.readFully(it) }
            if (!MessageDigest.isEqual(proof, presented)) throw ShareFailure(ShareIssue.WRONG_DEVICE)
            writer.writeInt(index)
            writer.writeLong(written)
            writer.flush()
        }
    }

    suspend fun send(
        device: String,
        sources: List<SendSource>,
        onWaiting: (String) -> Unit,
        onStart: (ShareOffer) -> Unit,
        onBytes: (Int, Long) -> Unit,
    ) {
        val offer = ShareOffer(device, sources.map { it.file })
        writer.writeInt(VERSION)
        writer.writeText(device)
        writer.writeInt(offer.files.size)
        for (file in offer.files) {
            writer.writeText(file.name)
            writer.writeLong(file.size)
        }
        writer.flush()
        trace?.mark("offer.sent")
        if (reader.readInt() != VERSION) throw ShareFailure(ShareIssue.CONNECTION)
        val code = reader.readInt()
        if (code !in 0..999_999) throw ShareFailure(ShareIssue.CONNECTION)
        onWaiting(code.toString().padStart(6, '0'))
        var pings = 0
        while (true) {
            when (reader.readUnsignedByte()) {
                ACCEPT -> break
                DECLINE -> throw ShareFailure(ShareIssue.DECLINED)
                NO_SPACE -> throw ShareFailure(ShareIssue.NO_SPACE)
                PENDING -> {
                    if (++pings > 32) throw ShareFailure(ShareIssue.TIMEOUT)
                    writer.writeByte(PENDING)
                    writer.flush()
                    active()
                }
                else -> throw ShareFailure(ShareIssue.CONNECTION)
            }
        }
        try {
            if (ticket != null) reader.readFully(ticket)
            active()
            trace?.mark("offer.accepted")
            onStart(offer)
            for ((index, source) in sources.withIndex()) {
                sendFile(index, source) { onBytes(index, it) }
            }
            if (ticket != null) {
                // All SAVED receipts are in. Let the recipient close without a race
                // between group teardown and delivery of its last acknowledgement.
                try {
                    writer.writeByte(COMPLETE)
                    writer.flush()
                } catch (_: IOException) {
                    currentCoroutineContext().ensureActive()
                }
            }
        } finally {
            ticket?.fill(0)
        }
    }

    private suspend fun sendFile(index: Int, source: SendSource, progress: (Long) -> Unit) {
        val size = source.file.size
        var offset = 0L
        var credited = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            var position = offset
            var awaitingReceipt = false
            try {
                val hash = MessageDigest.getInstance("SHA-256")
                source.open().use { stream ->
                    // Re-read the prefix locally so even a non-seekable document provider
                    // can resume. The final digest still covers the entire source.
                    if (offset > 0) hashPrefix(stream, offset, hash)
                    copyPipelined(stream, writer, size - offset, true, hash) { delta ->
                        position += delta
                        if (position > credited || size == 0L) {
                            progress(position - credited)
                            credited = position
                        }
                    }
                    if (stream.read() != -1) throw ShareFailure(ShareIssue.INVALID_FILE)
                    source.verify()
                }
                wire {
                    awaitingReceipt = true
                    writer.write(hash.digest())
                    writer.flush()
                    if (reader.readUnsignedByte() != SAVED) throw ShareFailure(ShareIssue.CORRUPT)
                }
                return
            } catch (lost: LinkLost) {
                var committed = false
                restore(lost) { proof ->
                    writer.write(proof)
                    writer.flush()
                    val next = reader.readInt()
                    val written = reader.readLong()
                    // The last TLS write can reach the receiver before returning locally.
                    val limit = position + minOf(size - position, TURBO_BLOCK_SIZE.toLong())
                    when {
                        next == index + 1 && awaitingReceipt && written == 0L -> committed = true
                        next == index && written in offset..limit -> offset = written
                        else -> throw ShareFailure(ShareIssue.CORRUPT)
                    }
                }
                if (committed) return
                if (offset > credited) {
                    progress(offset - credited)
                    credited = offset
                }
            } catch (e: IOException) {
                if (e is ShareFailure || awaitingReceipt) throw e
                throw ShareFailure(ShareIssue.INVALID_FILE)
            }
        }
    }

    private suspend fun hashPrefix(input: InputStream, size: Long, hash: MessageDigest) {
        var left = size
        var ping = System.nanoTime()
        while (left > 0) {
            currentCoroutineContext().ensureActive()
            val buffer = blocks.first().value
            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (n <= 0) throw ShareFailure(ShareIssue.INVALID_FILE)
            hash.update(buffer, 0, n)
            left -= n
            active()
            // A long prefix on a slow document provider can exceed the socket timeout.
            if (lastActivity - ping > 2_500_000_000L) {
                wire { writer.writeByte(PENDING); writer.flush() }
                ping = lastActivity
            }
        }
        wire { writer.writeByte(PREFIX_READY); writer.flush() }
    }

    private fun awaitPrefix() = wire {
        var pings = 0
        while (true) {
            when (reader.readUnsignedByte()) {
                PREFIX_READY -> break
                PENDING -> {
                    if (++pings > 480) throw ShareFailure(ShareIssue.TIMEOUT)
                    active()
                }
                else -> throw ShareFailure(ShareIssue.CORRUPT)
            }
        }
    }

    suspend fun receive(
        root: File,
        code: Int,
        approve: suspend (ShareOffer, String) -> Boolean,
        onStart: (ShareOffer) -> Unit,
        onBytes: (Int, Long) -> Unit,
        onSaved: (File) -> Unit,
    ) {
        if (reader.readInt() != VERSION) throw ShareFailure(ShareIssue.CONNECTION)
        val device = reader.readText(96)
        val count = reader.readInt()
        if (count !in 1..MAX_SHARE_FILES) throw ShareFailure(ShareIssue.TOO_MANY)
        val offer = ShareOffer(device, List(count) { SharedFile(reader.readText(MAX_NAME_BYTES), reader.readLong()) })
        trace?.mark("offer.received")
        writer.writeInt(VERSION)
        writer.writeInt(code)
        writer.flush()
        if (offer.totalBytes > root.usableSpace) {
            writer.writeByte(NO_SPACE)
            writer.flush()
            throw ShareFailure(ShareIssue.NO_SPACE)
        }
        // Detect a sender dismissing its sheet while the recipient reviews the offer.
        val accepted = coroutineScope {
            val response = async(start = CoroutineStart.UNDISPATCHED) {
                approve(offer, code.toString().padStart(6, '0'))
            }
            while (!response.isCompleted) {
                if (withTimeoutOrNull(2_500) { response.await() } != null) break
                writer.writeByte(PENDING)
                writer.flush()
                if (reader.readUnsignedByte() != PENDING) throw ShareFailure(ShareIssue.CONNECTION)
                active()
            }
            response.await()
        }
        if (!accepted) {
            writer.writeByte(DECLINE)
            writer.flush()
            throw ShareFailure(ShareIssue.DECLINED)
        }
        currentCoroutineContext().ensureActive()
        val destination = receiveDirectory(root, create = true)
        onStart(offer)
        try {
            writer.writeByte(ACCEPT)
            if (ticket != null) {
                SecureRandom().nextBytes(ticket)
                writer.write(ticket)
            }
            writer.flush()
            active()
            trace?.mark("offer.accepted")
            for ((index, file) in offer.files.withIndex()) {
                currentCoroutineContext().ensureActive()
                onSaved(receiveFile(destination, file, index) { onBytes(index, it) })
                try {
                    wire {
                        writer.writeByte(SAVED)
                        writer.flush()
                        if (ticket != null && index == offer.files.lastIndex && reader.readUnsignedByte() != COMPLETE) {
                            throw ShareFailure(ShareIssue.CONNECTION)
                        }
                    }
                } catch (lost: LinkLost) {
                    // The move has already committed. Do not publish a second copy
                    // if the connection dropped while delivering the receipt.
                    try {
                        reportPosition(lost, index + 1, 0)
                    } catch (error: IOException) {
                        currentCoroutineContext().ensureActive()
                        val closed = if (error is ShareFailure) {
                            error.issue == ShareIssue.DISCONNECTED || error.issue == ShareIssue.CONNECTION
                        } else error.isLinkLoss()
                        if (index != offer.files.lastIndex || !closed) throw error
                        // Every file is verified and published locally. A vanished sender
                        // cannot undo a successful receive or justify a duplicate batch.
                        trace?.mark("transfer.savedWithoutReceipt", error)
                    }
                }
            }
        } finally {
            ticket?.fill(0)
        }
    }

    private suspend fun receiveFile(
        destination: File,
        file: SharedFile,
        index: Int,
        progress: (Long) -> Unit,
    ): File {
        val hash = MessageDigest.getInstance("SHA-256")
        val expected = ByteArray(32)
        var written = 0L
        val stage = try {
            StagedOutput(File(destination, file.name))
        } catch (_: IOException) {
            throw ShareFailure(ShareIssue.SAVE_FAILED)
        }
        return stage.use {
            val output = try {
                stage.file.outputStream()
            } catch (_: IOException) {
                throw ShareFailure(ShareIssue.SAVE_FAILED)
            }
            output.use {
                while (true) {
                    try {
                        if (written > 0) awaitPrefix()
                        copyPipelined(reader, output, file.size - written, false, hash) { delta ->
                            written += delta
                            progress(delta)
                        }
                        wire { reader.readFully(expected) }
                        break
                    } catch (lost: LinkLost) {
                        reportPosition(lost, index, written)
                    } catch (e: IOException) {
                        if (e is ShareFailure) throw e
                        throw ShareFailure(ShareIssue.SAVE_FAILED)
                    }
                }
            }
            if (!MessageDigest.isEqual(expected, hash.digest()) || stage.file.length() != file.size) {
                throw ShareFailure(ShareIssue.CORRUPT)
            }
            currentCoroutineContext().ensureActive()
            try {
                stage.publish()
            } catch (_: IOException) {
                throw ShareFailure(ShareIssue.SAVE_FAILED)
            }
        }
    }

    /**
     * The file side computes the same ordered digest while the socket side handles TLS.
     * Each block moves from free to producer to ready to consumer and back to free.
     * Allocate up to three blocks (1.5 MiB total) on demand and reuse them across the batch.
     * This is local to one endpoint and adds no bytes to the wire format.
     */
    private suspend fun copyPipelined(
        input: InputStream,
        output: OutputStream,
        size: Long,
        sending: Boolean,
        hash: MessageDigest,
        onBytes: (Long) -> Unit,
    ): Unit = coroutineScope {
        if (size == 0L) {
            onBytes(0L)
            return@coroutineScope
        }
        val slots = minOf(blocks.size.toLong(), 1 + (size - 1) / TURBO_BLOCK_SIZE).toInt()
        val free = Channel<ByteArray>(slots)
        val ready = Channel<ByteArray>(slots)
        repeat(slots) { free.trySend(blocks[it].value) }
        // A single block fits in the queue without a context switch.
        val start = if (slots == 1) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT
        val producer = launch(Dispatchers.IO, start = start) {
            var left = size
            try {
                while (left > 0) {
                    val block = free.receive()
                    val count = minOf(left, block.size.toLong()).toInt()
                    var offset = 0
                    // TLS can return short records. Coalesce them, stopping before the digest.
                    while (offset < count) {
                        ensureActive()
                        val n = if (sending) {
                            input.read(block, offset, count - offset)
                        } else wire {
                            input.read(block, offset, count - offset).also {
                                if (it < 0 && ticket != null) throw EOFException()
                            }
                        }
                        if (n <= 0) throw ShareFailure(if (sending) ShareIssue.INVALID_FILE else ShareIssue.CORRUPT)
                        offset += n
                    }
                    if (sending) hash.update(block, 0, count)
                    ready.send(block)
                    left -= count
                }
            } finally {
                ready.close()
            }
        }
        try {
            var left = size
            for (block in ready) {
                ensureActive()
                val count = minOf(left, block.size.toLong()).toInt()
                if (sending) {
                    wire { output.write(block, 0, count) }
                } else {
                    output.write(block, 0, count)
                    hash.update(block, 0, count)
                }
                free.trySend(block)
                left -= count
                active()
                onBytes(count.toLong())
            }
            producer.join()
            ensureActive()
            if (left != 0L) throw ShareFailure(ShareIssue.CORRUPT)
        } catch (error: Throwable) {
            // A full disk or a failed write must also wake a pending read on the other stage.
            producer.cancel()
            runCatching { input.close() }
            throw error
        }
    }
}

internal fun receiveDirectory(root: File, create: Boolean = false): File {
    var parent = root
    for (name in listOf("Download", "Origami Files")) {
        val next = File(parent, name)
        if (create) {
            next.mkdir()
            if (!Files.isDirectory(next.toPath(), NOFOLLOW_LINKS) || next.canonicalFile.parentFile != parent.canonicalFile) {
                throw ShareFailure(ShareIssue.SAVE_FAILED)
            }
        }
        parent = next
    }
    return parent
}
