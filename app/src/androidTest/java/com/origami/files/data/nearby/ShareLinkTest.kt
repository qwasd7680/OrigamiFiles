package com.origami.files.data.nearby

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Exercise the platform TLS provider including ALPN, real socket loss and re-pinning. */
class ShareLinkTest {
    @Test fun androidTlsResumesAfterSocketLossAndALostFinalReceipt() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val root = Files.createTempDirectory(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.toPath(), "share-link-",
        ).toFile()
        try {
            runBlocking {
                val host = InetAddress.getLoopbackAddress()
                val identity = ReceiveIdentity.create()
                val bytes = ByteArray(4 * 1024 * 1024 + 47) { (it % 251).toByte() }
                val saved = mutableListOf<File>()
                var approvals = 0
                var cuts = 0
                var dials = 0
                var sent = 0L
                var received = 0L
                ServerSocket(0, 1, host).use { server ->
                    server.soTimeout = 8_000
                    val receiver = async(Dispatchers.IO) {
                        val link = ShareLink(server.accept(), identity.tls, false, { server.accept() }, ShareTrace(false))
                        link.whileOpen {
                            link.open().receive(
                                root, 87, approve = { _, _ -> approvals++; true }, onStart = {},
                                onBytes = { _, count ->
                                    received += count
                                    if (cuts == 0 && received > 0) {
                                        cuts++
                                        link.interrupt()
                                    }
                                },
                                onSaved = {
                                    saved.add(it)
                                    cuts++
                                    link.interrupt()
                                },
                            )
                            link.finish()
                        }
                    }
                    val sender = async(Dispatchers.IO) {
                        fun dial() = Socket(host, server.localPort).also { dials++ }
                        val link = ShareLink(dial(), senderTls(identity.id), true, { dial() }, ShareTrace(true))
                        link.whileOpen {
                            val file = SendSource(SharedFile("sample", bytes.size.toLong())) { bytes.inputStream() }
                            link.open().send("Phone", listOf(file), { assertEquals("000087", it) }, {},
                                onBytes = { _, count -> sent += count },
                            )
                            link.finish()
                        }
                    }
                    withTimeout(45_000) { sender.await(); receiver.await() }
                }
                assertEquals(2, cuts)
                assertEquals(3, dials)
                assertEquals(1, approvals)
                assertEquals(bytes.size.toLong(), sent)
                assertEquals(sent, received)
                assertEquals(1, receiveDirectory(root).listFiles()?.size)
                assertArrayEquals(bytes, saved.single().readBytes())
            }
        } finally {
            assertTrue(root.deleteRecursively())
        }
    }
}
