package com.origami.files.data.nearby

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Locale
import java.util.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SecureTurboTest {
    @get:Rule val temp = TemporaryFolder()

    private fun fixture(length: Int): File = temp.newFile().apply {
        val random = Random(6304)
        val block = ByteArray(128 * 1024)
        outputStream().use { stream ->
            var left = length
            while (left > 0) {
                random.nextBytes(block)
                val n = minOf(left, block.size)
                stream.write(block, 0, n)
                left -= n
            }
        }
    }

    private fun digest(file: File): ByteArray = file.inputStream().use { input ->
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            hash.update(buffer, 0, n)
        }
        hash.digest()
    }

    // End-to-end, including both file streams, TLS, both digests, atomic publication and
    // final acknowledgement. Exclude discovery, TLS setup, consent and the independent check.
    private suspend fun transfer(files: List<File>): Double = coroutineScope {
        val sources = localSources(files.map { it.path })
        val identity = ReceiveIdentity.create()
        val loopback = InetAddress.getLoopbackAddress()
        val saved = mutableListOf<File>()
        var sent = 0L
        var received = 0L
        val seconds = ServerSocket(0, 1, loopback).use { server ->
            server.soTimeout = 10_000
            val receiver = async(Dispatchers.IO) {
                server.accept().whileOpen { raw ->
                    identity.tls.handshake(raw, sending = false).use { socket ->
                        ShareProtocol(socket.inputStream, socket.outputStream).receive(
                            temp.root, 42,
                            approve = { offer, code ->
                                assertEquals("000042", code)
                                assertEquals(sources.map { it.file }, offer.files)
                                true
                            },
                            onStart = {},
                            onBytes = { _, chunk -> received += chunk },
                            onSaved = { saved.add(it) },
                        )
                    }
                }
            }
            val sender = async(Dispatchers.IO) {
                Socket(loopback, server.localPort).whileOpen { raw ->
                    senderTls(identity.id).handshake(raw, sending = true).use { socket ->
                        var start = 0L
                        ShareProtocol(socket.inputStream, socket.outputStream).send(
                            "Phone", sources, onWaiting = {},
                            onStart = { start = System.nanoTime() },
                            onBytes = { _, chunk -> sent += chunk },
                        )
                        (System.nanoTime() - start) / 1e9
                    }
                }
            }
            withTimeout(90_000) { sender.await().also { receiver.await() } }
        }
        assertEquals(files.sumOf { it.length() }, sent)
        assertEquals(sent, received)
        assertEquals(files.map { it.name }, saved.map { it.name })
        for ((original, result) in files.zip(saved)) {
            assertArrayEquals(digest(original), digest(result))
            assertTrue(result.delete())
        }
        seconds
    }

    @Test fun encryptedBatchCoversEmptySmallAndMultipleBlockBoundaries() = runBlocking {
        val files = listOf(0, 1, 31, 524_287, 524_288, 524_289, 1_048_576, 3_145_747, 0, 1_065_009).map(::fixture)
        assertTrue(transfer(files) > 0)
    }

    // Set ORIGAMI_SHARE_BENCHMARK=1 and run testLiteDebugUnitTest --tests '*SecureTurboTest' --rerun.
    // The larger workload is opt-in so normal test runs do not write gigabytes to disk.
    @Test fun measureUncappedTransfers() = runBlocking {
        val bench = System.getenv("ORIGAMI_SHARE_BENCHMARK") == "1"
        val mib = if (bench) 256 else 2
        val rounds = if (bench) 10 else 1
        if (bench) {
            val warmup = listOf(fixture(64 * 1024 * 1024))
            repeat(3) { transfer(warmup) }
        }
        val files = listOf(fixture(mib * 1024 * 1024))
        repeat(rounds) { round ->
            val seconds = transfer(files)
            println(String.format(Locale.ROOT, "SHARE_BENCH,%d,%d,%.6f,%.3f", round + 1, mib, seconds, mib / seconds))
        }
    }
}
