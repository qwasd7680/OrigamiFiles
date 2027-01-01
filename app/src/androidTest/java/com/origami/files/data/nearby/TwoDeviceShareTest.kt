package com.origami.files.data.nearby

import android.os.Build
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in test for a second device on the same WLAN. Grant nearby permissions, open
 * Receive files on the peer, and pass its displayed four-character ID as origamiReceiver.
 * Compare the confirmation code shown in the test runner before accepting on the peer.
 * Only synthetic bytes are sent. This test never reads a file or selects a random peer.
 */
class TwoDeviceShareTest {
    @Test fun interruptSenderAndResumeOnTheSelectedReceiver() {
        val shortId = InstrumentationRegistry.getArguments().getString("origamiReceiver").orEmpty()
        assumeTrue(shortId.matches(Regex("[0-9A-F]{4}")) && Build.VERSION.SDK_INT >= 29)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        runBlocking(Dispatchers.IO) {
            val peer = withTimeout(25_000) { context.scanReceivers().first { it.shortId == shortId } }
            val lan = requireNotNull(WifiLan.active(context))
            val endpoint = requireNotNull(lan.find(peer.id.shareServiceName()))
            var dials = 0
            fun dial(): Socket {
                dials++
                return lan.connect(endpoint, peer.id, 3_000)
            }
            val link = ShareLink(dial(), senderTls(peer.id), true, { dial() }, ShareTrace(true))
            val data = ByteArray(8 * 1024 * 1024 + 47) { (it % 251).toByte() }
            val file = SendSource(SharedFile("ResumeTest.bin", data.size.toLong())) { data.inputStream() }
            var progress = 0L
            var approvals = 0
            var offers = 0
            link.whileOpen {
                link.open().send(
                    "Origami Test", listOf(file),
                    onWaiting = { code ->
                        offers++
                        // Deliver the code only to the invoking test runner, never to Logcat.
                        instrumentation.sendStatus(1, Bundle().apply { putString("stream", "Confirm $code\n") })
                    },
                    onStart = { approvals++ },
                    onBytes = { _, delta ->
                        progress += delta
                        if (progress == 1_572_864L) link.interrupt()
                    },
                )
                link.finish()
            }
            assertEquals(1, offers)
            assertEquals(1, approvals)
            assertEquals(2, dials)
            assertEquals(data.size.toLong(), progress)
        }
    }
}
