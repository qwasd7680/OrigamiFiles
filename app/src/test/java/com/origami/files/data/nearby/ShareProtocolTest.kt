package com.origami.files.data.nearby

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShareProtocolTest {
    @get:Rule val temp = TemporaryFolder()

    private fun source(name: String, bytes: ByteArray) =
        SendSource(SharedFile(name, bytes.size.toLong())) { bytes.inputStream() }

    @Test fun encryptedBatchWaitsForConsentUsesUniqueNamesAndChecksEachFile() = runBlocking {
        val root = temp.newFolder()
        val previous = File(receiveDirectory(root, true), "音乐.aac").apply { writeText("keep") }
        val payload = ByteArray(524_319) { (it % 251).toByte() }
        val original = temp.newFile("多语言📄.txt").apply { writeText("文件内容") }
        val sources = listOf(source(previous.name, payload), source(previous.name, ByteArray(0))) +
            localSources(listOf(original.absolutePath))
        val opened = AtomicBoolean(false)
        val identity = ReceiveIdentity.create()
        val saved = mutableListOf<File>()
        var sent = 0L
        var received = 0L
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { listener ->
            val senderWaiting = CompletableDeferred<String>()
            val receiver = async(Dispatchers.IO) {
                listener.accept().whileOpen { raw ->
                    identity.tls.handshake(raw, sending = false).use { socket ->
                        ShareProtocol(socket.inputStream, socket.outputStream).receive(
                            root, 34,
                            approve = { offer, code ->
                                assertEquals("Tester", offer.device)
                                assertEquals(sources.map { it.file }, offer.files)
                                assertEquals("000034", code)
                                assertEquals(code, withTimeout(5_000) { senderWaiting.await() })
                                assertFalse(opened.get())
                                assertEquals(listOf(previous), previous.parentFile!!.listFiles()!!.toList())
                                true
                            },
                            onStart = {},
                            onBytes = { _, delta -> received += delta },
                            onSaved = { saved.add(it) },
                        )
                    }
                }
            }
            val sender = async(Dispatchers.IO) {
                Socket(loopback, listener.localPort).whileOpen { raw ->
                    senderTls(identity.id).handshake(raw, sending = true).use { socket ->
                        ShareProtocol(socket.inputStream, socket.outputStream).send(
                            "Tester", sources.map { src ->
                                SendSource(src.file) { opened.set(true); src.open() }
                            },
                            onWaiting = { senderWaiting.complete(it) },
                            onStart = { assertFalse(opened.get()) },
                            onBytes = { _, delta -> sent += delta },
                        )
                    }
                }
            }
            withTimeout(15_000) { sender.await(); receiver.await() }
        }
        assertEquals(payload.size + original.length(), sent)
        assertEquals(sent, received)
        assertEquals("keep", previous.readText())
        assertEquals(listOf("音乐 (1).aac", "音乐 (2).aac", original.name), saved.map { it.name })
        assertArrayEquals(payload, saved.first().readBytes())
        assertEquals(0L, saved[1].length())
        assertEquals(original.readText(), saved.last().readText())
        assertEquals(4, previous.parentFile!!.listFiles()!!.size)
    }

    @Test fun aDifferentReceiverCannotReadTheOffer() = runBlocking {
        val selected = ReceiveIdentity.create()
        val wrong = ReceiveIdentity.create()
        assertTrue(selected.id.isShareService())
        assertNotEquals(selected.id.shareServiceName(), wrong.id.shareServiceName())
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { listener ->
            val server = async(Dispatchers.IO) {
                listener.accept().use {
                    runCatching { wrong.tls.handshake(it, sending = false) }.isFailure
                }
            }
            Socket(loopback, listener.localPort).use {
                assertThrows(SSLException::class.java) { senderTls(selected.id).handshake(it, sending = true) }
            }
            assertTrue(withTimeout(5_000) { server.await() })
        }
    }

    @Test fun senderNeverOpensADeclinedFileOrReportsSuccessBeforeCommit() {
        val data = ByteArrayOutputStream().apply {
            DataOutputStream(this).run { writeInt(0x4F465301); writeInt(123456); writeByte(2) }
        }.toByteArray()
        val opened = AtomicBoolean()
        val file = SendSource(SharedFile("example", 2)) { opened.set(true); byteArrayOf(4, 5).inputStream() }
        fun attempt() = runBlocking {
            ShareProtocol(data.inputStream(), ByteArrayOutputStream()).send("A", listOf(file), {}, {}, { _, _ -> })
        }
        assertEquals(ShareIssue.DECLINED, assertThrows(ShareFailure::class.java) { attempt() }.issue)
        assertFalse(opened.get())
        data[data.lastIndex] = 1
        assertThrows(IOException::class.java) { attempt() }
        assertTrue(opened.get())
    }

    @Test fun receiverNoticesAClosedConnectionDuringReview() = runTest {
        val root = temp.newFolder()
        val truncated = packet("name", 4, byteArrayOf(), byteArrayOf())
        val input = ByteArrayInputStream(truncated)
        val received = runCatching {
            ShareProtocol(input, ByteArrayOutputStream()).receive(
                root, 8, { _, _ -> delay(30_000); true }, { error("Disconnected sender") }, { _, _ -> }, {},
            )
        }
        assertTrue(received.exceptionOrNull() is IOException)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun waitingAllowsHeartbeatsButDoesNotSendFileBytes() {
        val packet = ByteArrayOutputStream().apply {
            DataOutputStream(this).run {
                writeInt(0x4F465301)
                writeInt(12)
                write(byteArrayOf(5, 5, 2))
            }
        }
        val response = ByteArrayOutputStream()
        val source = SendSource(SharedFile("test", 4)) { error("File opened without acceptance") }
        val error = assertThrows(ShareFailure::class.java) {
            runBlocking {
                ShareProtocol(packet.toByteArray().inputStream(), response).send("Tester", listOf(source), {}, {}, { _, _ -> })
            }
        }
        assertEquals(ShareIssue.DECLINED, error.issue)
        assertEquals(listOf<Byte>(5, 5), response.toByteArray().takeLast(2))
    }

    @Test fun changingTheSourceBeforeOrDuringSendingIsDetected() {
        val input = temp.newFile("draft.txt").apply { writeText("old") }
        val file = localSources(listOf(input.path)).single()
        input.writeText("changed")
        assertThrows(ShareFailure::class.java) { file.open().close() }
        assertThrows(ShareFailure::class.java) { file.verify() }
        assertThrows(ShareFailure::class.java) { localSources(listOf(temp.root.path)) }
    }

    private fun packet(name: String, size: Long, payload: ByteArray, digest: ByteArray = ByteArray(32)): ByteArray =
        ByteArrayOutputStream().also {
            DataOutputStream(it).apply {
                writeInt(0x4F465301)
                writeUTF("Device")
                writeInt(1)
                writeUTF(name)
                writeLong(size)
                write(payload)
                write(digest)
            }
        }.toByteArray()

    private fun receive(
        root: File,
        packet: ByteArray,
        approve: Boolean = true,
        progress: (Int, Long) -> Unit = { _, _ -> },
    ) = runBlocking {
        ShareProtocol(ByteArrayInputStream(packet), ByteArrayOutputStream()).receive(
            root, 0, { _, _ -> approve }, {}, progress, {},
        )
    }

    @Test fun invalidNamesHugeSizesAndRefusalsDoNotCreateFiles() {
        val root = temp.newFolder()
        for (name in listOf("..", "../x", "/escape", "dir\\file", " ", "x\n", "\u202eabc", "a".repeat(256))) {
            assertThrows(IOException::class.java) { receive(root, packet(name, 0, byteArrayOf())) }
        }
        for (size in listOf(-1L, Long.MAX_VALUE)) {
            assertThrows(ShareFailure::class.java) { receive(root, packet("x", size, byteArrayOf())) }
        }
        assertThrows(ShareFailure::class.java) { receive(root, packet("x", 0, byteArrayOf()), false) }
        assertThrows(ShareFailure::class.java) {
            ShareOffer("test", listOf(SharedFile("a", Long.MAX_VALUE), SharedFile("b", 1)))
        }
        assertThrows(ShareFailure::class.java) { ShareOffer("test", List(257) { SharedFile("test", 1) }) }
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun interruptedOrCorruptPayloadIsDiscarded() {
        val root = temp.newFolder()
        val bytes = "Test".toByteArray()
        for (size in listOf(4L, 4096L)) {
            assertThrows(IOException::class.java) { receive(root, packet("saved", size, bytes)) }
            assertTrue(receiveDirectory(root).listFiles()!!.isEmpty())
        }
        receive(root, packet("saved", 4, bytes, MessageDigest.getInstance("SHA-256").digest(bytes)))
        assertArrayEquals(bytes, File(receiveDirectory(root), "saved").readBytes())
    }

    @Test fun turboNeverPublishesCorruptShortOrCancelledFiles() {
        val root = temp.newFolder()
        val payload = ByteArray(2 * 1024 * 1024 + 17) { (it % 251).toByte() }
        val size = payload.size.toLong()
        val hash = MessageDigest.getInstance("SHA-256").digest(payload)
        for (invalid in listOf(packet("test", size, payload), packet("test", size + 1024, payload, hash))) {
            val failure = assertThrows(ShareFailure::class.java) { receive(root, invalid) }
            assertEquals(ShareIssue.CORRUPT, failure.issue)
            assertTrue(receiveDirectory(root).listFiles()!!.isEmpty())
        }
        val valid = packet("test", size, payload, hash)
        assertThrows(CancellationException::class.java) {
            receive(root, valid) { _, _ -> throw CancellationException() }
        }
        assertTrue(receiveDirectory(root).listFiles()!!.isEmpty())
        var transferred = 0L
        receive(root, valid) { _, bytes -> transferred += bytes }
        assertEquals(size, transferred)
        assertArrayEquals(payload, File(receiveDirectory(root), "test").readBytes())
    }

    @Test fun cancellationInterruptsBlockedSocketInsteadOfWaitingForTimeout() = runBlocking {
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { server ->
            Socket(loopback, server.localPort).use {
                val socket = server.accept()
                val ready = CompletableDeferred<Unit>()
                val job = launch(Dispatchers.IO) {
                    socket.whileOpen { channel ->
                        ready.complete(Unit)
                        channel.inputStream.read()
                    }
                }
                ready.await()
                withTimeout(3_000) { job.cancelAndJoin() }
                assertTrue(job.isCancelled)
                assertTrue(socket.isClosed)
            }
        }
    }

    @Test fun discoveryOnlyUsesTheLocalWifiSubnetAndBoundedLabels() {
        fun ip(s: String) = InetAddress.getByName(s) as Inet4Address
        val own = ip("192.168.5.3")
        assertTrue(sameWifiSubnet(own, ip("192.168.5.4"), 24))
        assertFalse(sameWifiSubnet(own, ip("192.168.6.3"), 24))
        assertFalse(sameWifiSubnet(own, own, 24))
        assertFalse(sameWifiSubnet(own, ip("192.168.5.255"), 24))
        assertFalse(sameWifiSubnet(own, ip("192.168.5.0"), 24))
        assertFalse(sameWifiSubnet(own, ip("127.0.0.1"), 24))
        assertFalse(sameWifiSubnet(own, ip("8.8.8.8"), 1))
        val name = deviceLabel("Origami📲📲📲📲")
        assertTrue(name.toByteArray().size <= 13)
        assertEquals(name, name.toByteArray().decodeToString())
    }

    @Test fun serviceResponseMustMatchAReadyPeerBeforeConnecting() = runTest {
        val target = CompletableDeferred("selected")
        var calls = 0
        val ready = awaitDirectPeer(target) { address ->
            assertEquals("selected", address)
            ++calls >= 3
        }
        assertEquals("selected", ready)
        assertEquals(3, calls)
        assertEquals(null, awaitDirectPeer(target) { false })
        assertEquals(null, awaitDirectPeer(CompletableDeferred()) { error("No matching service") })
    }

    @Test fun discoveryHasBoundedFreshWindowsAndNeverRepeatsAnInvitation() = runTest {
        var attempts = 0
        discoverDirectReceiver { ++attempts == 2 }
        assertEquals(2, attempts)

        attempts = 0
        val windows = mutableListOf<Long>()
        val missing = runCatching { discoverDirectReceiver { window -> attempts++; windows.add(window); false } }
        assertEquals(ShareIssue.DISCOVERY, (missing.exceptionOrNull() as ShareFailure).issue)
        assertEquals(3, attempts)
        assertEquals(24_800L, windows.sum() + 650L * (attempts - 1))

        attempts = 0
        val declined = runCatching {
            discoverDirectReceiver { attempts++; throw ShareFailure(ShareIssue.DECLINED) }
        }
        assertEquals(ShareIssue.DECLINED, (declined.exceptionOrNull() as ShareFailure).issue)
        assertEquals(1, attempts)

        attempts = 0
        val pendingRetry = launch(start = CoroutineStart.UNDISPATCHED) {
            discoverDirectReceiver { attempts++; false }
        }
        pendingRetry.cancelAndJoin()
        assertEquals(1, attempts)
    }

    @Test fun onlyTheExactLiveBleSessionCanExtendDiscovery() = runTest {
        val selected = SharePeer(UUID.randomUUID(), "Phone")
        val sameLabel = selected.copy(id = UUID(selected.id.mostSignificantBits xor 1L, selected.id.leastSignificantBits))
        assertEquals(selected.shortId, sameLabel.shortId)
        assertFalse(flowOf(sameLabel).stillAdvertises(selected.id))
        assertFalse(flow { emit(sameLabel); awaitCancellation() }.stillAdvertises(selected.id))
        assertTrue(flowOf(sameLabel, selected).stillAdvertises(selected.id))
        for (lan in listOf(false, true)) {
            var scans = 0
            var checks = 0
            var attempts = 0
            discoverDirectReceiver(
                stillVisible = { scans++; true },
                recheckLan = { checks++; lan },
            ) { ++attempts == 4 }
            assertEquals(1, scans)
            assertEquals(1, checks)
            assertEquals(if (lan) 3 else 4, attempts)
        }
        var bounded = 0
        val exhausted = runCatching {
            discoverDirectReceiver(stillVisible = { true }) { bounded++; false }
        }
        assertEquals(ShareIssue.DISCOVERY, (exhausted.exceptionOrNull() as ShareFailure).issue)
        assertEquals(4, bounded)
    }

    @Test fun aFailedOrRejectedInvitationNeverRestartsDiscovery() = runTest {
        for (reason in listOf(ShareIssue.DECLINED, ShareIssue.CONNECTION, ShareIssue.TIMEOUT)) {
            var attempts = 0
            val stopped = runCatching {
                discoverDirectReceiver(stillVisible = { error("Do not scan after requesting a connection") }) {
                    attempts++
                    throw ShareFailure(reason)
                }
            }
            assertEquals(reason, (stopped.exceptionOrNull() as ShareFailure).issue)
            assertEquals(1, attempts)
        }
    }
}
