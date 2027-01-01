package com.origami.files.data.nearby

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLProtocolException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShareRecoveryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun twoTlsInterruptionsResumeOneOfferWithoutDoubleCountingOrPublishingTwice() = runBlocking {
        val bytes = ByteArray(5 * 1024 * 1024 + 47) { (it % 251).toByte() }
        val identity = ReceiveIdentity.create()
        val host = InetAddress.getLoopbackAddress()
        val saved = mutableListOf<File>()
        val starts = AtomicInteger()
        val opened = IntArray(3)
        val parts = listOf("before".toByteArray(), bytes, ByteArray(0))
        val sources = parts.mapIndexed { index, part ->
            SendSource(SharedFile("file$index", part.size.toLong())) {
                opened[index]++
                part.inputStream()
            }
        }
        var sent = 0L
        var received = 0L
        var approvals = 0
        val senderEvents = mutableListOf<Boolean>()
        val receiverEvents = mutableListOf<Boolean>()
        ServerSocket(0, 1, host).use { server ->
            server.soTimeout = 5_000
            val receiver = async(Dispatchers.IO) {
                var raw = server.accept()
                fun accept(): SSLSocket = identity.tls.handshake(raw, false).apply { soTimeout = 5_000 }
                var tls = accept()
                try {
                    val protocol = ShareProtocol(tls.inputStream, tls.outputStream, reconnect = {
                        raw.close()
                        raw = server.accept()
                        tls = accept()
                        ShareStreams(tls.inputStream, tls.outputStream)
                    })
                    protocol.onRecovery = { receiverEvents.add(it) }
                    var cut = false
                    protocol.receive(
                        temp.root, 12, approve = { _, _ -> approvals++; true },
                        onStart = { starts.incrementAndGet() },
                        onBytes = { index, count ->
                            received += count
                            if (index == 1 && !cut) {
                                cut = true
                                raw.close() // Drop a partially received payload.
                            }
                        },
                        onSaved = {
                            saved.add(it)
                            if (saved.size == 2) raw.close() // Drop SAVED after atomic publication.
                        },
                    )
                } finally {
                    tls.close()
                    raw.close()
                }
            }
            val sender = async(Dispatchers.IO) {
                val context = senderTls(identity.id)
                fun dial() = context.handshake(Socket(host, server.localPort), true).apply { soTimeout = 5_000 }
                var tls = dial()
                try {
                    val protocol = ShareProtocol(tls.inputStream, tls.outputStream, reconnect = {
                        tls.close()
                        tls = dial()
                        ShareStreams(tls.inputStream, tls.outputStream)
                    })
                    protocol.onRecovery = { senderEvents.add(it) }
                    protocol.send("Phone", sources, { assertEquals("000012", it) },
                        onStart = { starts.incrementAndGet() },
                        onBytes = { _, count -> assertTrue(count >= 0); sent += count },
                    )
                } finally {
                    tls.close()
                }
            }
            withTimeout(20_000) { sender.await(); receiver.await() }
        }
        assertEquals(1, approvals)
        assertEquals(2, starts.get())
        assertEquals(listOf(true, false, true, false), senderEvents)
        assertEquals(senderEvents, receiverEvents)
        assertEquals(parts.sumOf { it.size.toLong() }, sent)
        assertEquals(sent, received)
        assertEquals(listOf(1, 2, 1), opened.toList())
        assertEquals(sources.map { it.file.name }, saved.map { it.name })
        assertEquals(3, receiveDirectory(temp.root).listFiles()!!.size)
        parts.zip(saved).forEach { (part, file) -> assertArrayEquals(part, file.readBytes()) }
    }

    private fun packet(body: DataOutputStream.() -> Unit) = ByteArrayOutputStream().apply {
        DataOutputStream(this).apply(body).flush()
    }.toByteArray()

    private fun offer(bytes: ByteArray = ByteArray(0)) = packet {
        writeInt(0x4F465301)
        writeUTF("Device")
        writeInt(1)
        writeUTF("file")
        writeLong(4)
        write(bytes)
    }

    private fun accepted() = packet {
        writeInt(0x4F465301)
        writeInt(1234)
        writeByte(1)
        write(ByteArray(32) { 7 })
    }

    @Test fun unknownTicketCannotObtainPositionAndPartialOutputIsDiscarded() {
        val reply = ByteArrayOutputStream()
        val first = ByteArrayOutputStream()
        val protocol = ShareProtocol(offer(byteArrayOf(1)).inputStream(), first, reconnect = {
            val wrong = first.toByteArray().takeLast(32).toByteArray()
            wrong[0] = wrong[0].inc()
            ShareStreams(wrong.inputStream(), reply)
        })
        val error = assertThrows(ShareFailure::class.java) {
            runBlocking { protocol.receive(temp.root, 8, { _, _ -> true }, {}, { _, _ -> }, { error("saved") }) }
        }
        assertEquals(ShareIssue.WRONG_DEVICE, error.issue)
        assertEquals(0, reply.size())
        assertTrue(receiveDirectory(temp.root).listFiles()!!.isEmpty())
    }

    @Test fun invalidPositionDoesNotReopenOrDiscloseAnotherSource() {
        for ((index, position) in listOf(0 to -1L, 0 to 5L, 1 to 1L, 2 to 0L)) {
            var opens = 0
            val source = SendSource(SharedFile("file", 4)) { opens++; ByteArray(4).inputStream() }
            val protocol = ShareProtocol(accepted().inputStream(), ByteArrayOutputStream(), reconnect = {
                ShareStreams(packet { writeInt(index); writeLong(position) }.inputStream(), ByteArrayOutputStream())
            })
            val error = assertThrows(ShareFailure::class.java) {
                runBlocking { protocol.send("A", listOf(source), {}, {}, { _, _ -> }) }
            }
            assertEquals(ShareIssue.CORRUPT, error.issue)
            assertEquals(1, opens)
        }
    }

    @Test fun resumedSenderTransmitsOnlyTheMissingSuffixAndTheFullHash() = runBlocking {
        val data = ByteArray(73) { it.toByte() }
        val source = SendSource(SharedFile("doc", data.size.toLong())) { data.inputStream() }
        val replay = ByteArrayOutputStream()
        val protocol = ShareProtocol(accepted().inputStream(), ByteArrayOutputStream(), reconnect = {
            ShareStreams(packet { writeInt(0); writeLong(36); writeByte(4) }.inputStream(), replay)
        })
        var sent = 0L
        protocol.send("Phone", listOf(source), {}, {}, { _, count -> sent += count })
        assertEquals(data.size.toLong(), sent)
        val expected = packet {
            write(ByteArray(32) { 7 })
            writeByte(7) // Prefix hashed.
            write(data, 36, data.size - 36)
            write(MessageDigest.getInstance("SHA-256").digest(data))
            writeByte(6) // All receipts received.
        }
        assertArrayEquals(expected, replay.toByteArray())
    }

    @Test fun digestInterruptedAfterAllBytesCanResumeButCannotBypassVerification() {
        val data = byteArrayOf(3, 1, 4, 1)
        val expected = MessageDigest.getInstance("SHA-256").digest(data)
        for (valid in listOf(false, true)) {
            val root = temp.newFolder()
            val first = ByteArrayOutputStream()
            val reply = ByteArrayOutputStream()
            val protocol = ShareProtocol(offer(data).inputStream(), first, reconnect = {
                val continuation = packet {
                    write(first.toByteArray().takeLast(32).toByteArray())
                    writeByte(5) // Re-hashing a slow document.
                    writeByte(7)
                    write(if (valid) expected else ByteArray(32))
                    writeByte(6)
                }
                ShareStreams(continuation.inputStream(), reply)
            })
            var progress = 0L
            val result = runCatching {
                runBlocking { protocol.receive(root, 4, { _, _ -> true }, {}, { _, n -> progress += n }, {}) }
            }
            assertEquals(4, progress)
            assertArrayEquals(packet { writeInt(0); writeLong(4) }, reply.toByteArray().copyOf(12))
            val files = receiveDirectory(root).listFiles()!!
            if (valid) {
                result.getOrThrow()
                assertArrayEquals(data, files.single().readBytes())
            } else {
                assertEquals(ShareIssue.CORRUPT, (result.exceptionOrNull() as ShareFailure).issue)
                assertTrue(files.isEmpty())
            }
        }
    }

    @Test fun losingTheFinalConfirmationCannotUndoASuccessfulReceive() = runBlocking {
        val data = byteArrayOf(1, 2, 3, 4)
        val packet = offer(data + MessageDigest.getInstance("SHA-256").digest(data))
        val saved = mutableListOf<File>()
        val protocol = ShareProtocol(packet.inputStream(), ByteArrayOutputStream(), reconnect = {
            throw ShareFailure(ShareIssue.DISCONNECTED)
        })
        protocol.receive(temp.root, 4, { _, _ -> true }, {}, { _, _ -> }, { saved.add(it) })
        assertArrayEquals(data, saved.single().readBytes())
        assertEquals(1, receiveDirectory(temp.root).listFiles()!!.size)
    }

    @Test fun reconnectsHaveABatchLimitAndCancellationIsImmediate() {
        val source = SendSource(SharedFile("file", 1)) { ByteArray(1).inputStream() }
        var reconnects = 0
        fun send(cancel: Boolean) = runBlocking {
            val protocol = ShareProtocol(accepted().inputStream(), ByteArrayOutputStream(), reconnect = {
                reconnects++
                ShareStreams(packet { writeInt(0); writeLong(0) }.inputStream(), ByteArrayOutputStream())
            })
            protocol.send("A", listOf(source), {}, {}, { _, _ -> if (cancel) throw CancellationException() })
        }
        assertThrows(CancellationException::class.java) { send(true) }
        assertEquals(0, reconnects)
        assertThrows(EOFException::class.java) { send(false) }
        assertEquals(2, reconnects)
    }

    @Test fun corruptContentDeclineAndSourceFailureNeverReconnect() {
        val data = ByteArray(4)
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        digest[0] = digest[0].inc()
        fun receive(approve: Boolean) = runBlocking {
            val protocol = ShareProtocol(offer(data + digest).inputStream(), ByteArrayOutputStream(),
                reconnect = { error("Unexpected reconnect") })
            protocol.receive(temp.root, 0, { _, _ -> approve }, {}, { _, _ -> }, { error("Unexpected save") })
        }
        assertEquals(ShareIssue.DECLINED, assertThrows(ShareFailure::class.java) { receive(false) }.issue)
        assertEquals(ShareIssue.CORRUPT, assertThrows(ShareFailure::class.java) { receive(true) }.issue)
        assertTrue(receiveDirectory(temp.root).listFiles()!!.isEmpty())
        val source = SendSource(SharedFile("file", 1)) { throw IOException() }
        val error = assertThrows(ShareFailure::class.java) {
            runBlocking {
                ShareProtocol(accepted().inputStream(), ByteArrayOutputStream(), reconnect = { error("Unexpected reconnect") })
                    .send("Phone", listOf(source), {}, {}, { _, _ -> })
            }
        }
        assertEquals(ShareIssue.INVALID_FILE, error.issue)
    }

    @Test fun onlyTemporaryLinkFailuresAndMatchingDnsRecordsAreEligible() {
        assertTrue(SocketException().isLinkLoss())
        assertTrue(SocketTimeoutException().isLinkLoss())
        assertTrue(EOFException().isLinkLoss())
        assertFalse(ShareFailure(ShareIssue.DECLINED).isLinkLoss())
        assertFalse(SSLHandshakeException("failed").isLinkLoss())
        assertFalse(SSLException("unclassified TLS error").isLinkLoss())
        assertTrue(SSLException(SocketException()).isLinkLoss())
        assertFalse(IOException(CertificateException()).isLinkLoss())
        assertFalse(IOException(SSLProtocolException("failed")).isLinkLoss())
        assertTrue(matchesDirectRecord("sample._origamifs._tcp.local.", "sample", "1"))
        assertTrue(matchesDirectRecord("Sample._ORIGAMIFS._TCP.local", "sample", "1"))
        assertFalse(matchesDirectRecord("other._origamifs._tcp.local", "sample", "1"))
        assertFalse(matchesDirectRecord("sample._origamifs._tcp.local", "sample", null))
        assertFalse(matchesDirectRecord("sample._origamifs._tcp.local.invalid", "sample", "1"))
    }

    @Test fun connectionBackoffIsBoundedAndStopsOnSuccessOrCancellation() = runTest {
        var attempts = 0
        assertEquals("ok", retryUntilReady(5_000) {
            assertTrue(it in 1..1_500)
            if (++attempts == 3) "ok" else null
        })
        assertEquals(3, attempts)
        attempts = 0
        assertEquals(null, retryUntilReady<Unit>(500) { attempts++; null })
        assertTrue(attempts in 1..3)
        attempts = 0
        val cancelled = runCatching { retryUntilReady<Unit>(5_000) { attempts++; throw CancellationException() } }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(1, attempts)
    }
}
