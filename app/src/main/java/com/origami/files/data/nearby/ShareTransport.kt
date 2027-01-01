package com.origami.files.data.nearby

import android.content.Context
import android.net.wifi.p2p.WifiP2pInfo
import android.os.Build
import com.origami.files.data.catchingUnlessCancelled
import java.io.Closeable
import java.io.IOException
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import javax.net.ssl.SSLContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ShareRoute { LAN, DIRECT }
internal enum class ConnectStep { DISCOVERY, RECONFIRMED, INVITATION, ESTABLISHING }
internal typealias ShareConnection = suspend (ShareProtocol, ShareRoute) -> Unit

internal interface ShareTransport {
    val model: String
    fun support(previous: ShareSupport): ShareSupport = previous
    fun scan(): Flow<SharePeer>
    suspend fun send(peer: SharePeer, step: (ConnectStep) -> Unit, connected: ShareConnection)
    suspend fun receive(ready: (SharePeer, Boolean) -> Unit, connected: ShareConnection)
}

// Some stacks do not query a cached peer again after a missed DNS-SD reply.
// Give each pass a fresh channel and keep the 24.8 s initial search budget.
// Only a missing record or a vanished peer can return false, never an invitation.
internal suspend fun discoverDirectReceiver(
    stillVisible: suspend () -> Boolean = { false },
    recheckLan: suspend () -> Boolean = { false },
    attempt: suspend (windowMs: Long) -> Boolean,
) {
    val windows = longArrayOf(6_500, 6_500, 10_500)
    for ((index, window) in windows.withIndex()) {
        if (index > 0) delay(650)
        if (attempt(window)) return
    }
    // A fresh advertisement with the same certificate pin means the selected
    // receive session is still open. Never guess from the model or short code.
    if (stillVisible() && (recheckLan() || attempt(10_500))) return
    throw ShareFailure(ShareIssue.DISCOVERY)
}

internal suspend fun Flow<SharePeer>.stillAdvertises(selected: UUID): Boolean =
    withTimeoutOrNull(2_500) { firstOrNull { it.id == selected } != null } == true

/** Closing the underlying descriptor interrupts even a write blocked in the TLS socket. */
internal suspend fun <T : Closeable, R> T.whileOpen(block: suspend (T) -> R): R = coroutineScope {
    val closer = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            runCatching { this@whileOpen.close() }
        }
    }
    try {
        block(this@whileOpen)
    } catch (error: IOException) {
        // A cancelled read/write wakes up with SocketException when the closer runs.
        // Keep real I/O errors, but propagate cancellation as cancellation.
        currentCoroutineContext().ensureActive()
        throw error
    } finally {
        closer.cancel()
    }
}

internal class AndroidShareTransport(private val app: Context) : ShareTransport {
    override val model = deviceLabel(Build.MODEL)
    override fun support(previous: ShareSupport) = app.detectShareSupport(previous)
    override fun scan(): Flow<SharePeer> = app.scanReceivers()

    override suspend fun send(peer: SharePeer, step: (ConnectStep) -> Unit, connected: ShareConnection) {
        val trace = ShareTrace(sending = true)
        app.shareAdapter(sending = true)
        val name = peer.id.shareServiceName()
        val tls = senderTls(peer.id)
        suspend fun overLan(recheck: Boolean): Boolean {
            val lan = WifiLan.active(app) ?: return false
            trace.mark("lan.resolve")
            val address = catchingUnlessCancelled {
                if (recheck) withTimeoutOrNull(1_800) { lan.find(name) } else lan.find(name)
            }.onFailure { trace.mark("lan.resolve", it) }.getOrNull()
            if (address != null) {
                trace.mark("lan.connect")
                suspend fun dial(budget: Int) = retryUntilReady(budget) { timeout ->
                    try {
                        lan.connect(address, peer.id, timeout)
                    } catch (e: IOException) {
                        trace.mark("lan.connect", e)
                        null
                    }
                }
                val socket = dial(if (recheck) 1_500 else 3_500)
                if (socket != null) {
                    step(ConnectStep.ESTABLISHING)
                    exchange(socket, tls, true, ShareRoute.LAN, trace, connected) {
                        dial(8_000) ?: throw ShareFailure(ShareIssue.DISCONNECTED)
                    }
                    return true
                }
            }
            trace.mark("lan.unavailable")
            return false
        }
        if (overLan(recheck = false)) return
        currentCoroutineContext().ensureActive()
        discoverDirectReceiver(
            stillVisible = { scan().stillAdvertises(peer.id) },
            recheckLan = {
                step(ConnectStep.RECONFIRMED)
                trace.mark("ble.reconfirmed")
                overLan(recheck = true)
            },
        ) { window ->
            trace.mark("direct.discover")
            WifiDirect(app).use { direct ->
                val group = direct.connect(name, trace, window) { step(ConnectStep.INVITATION) } ?: return@use false
                direct.markConnected()
                step(ConnectStep.ESTABLISHING)
                trace.mark("direct.group")
                withDirectSocket(group, peer.id) { socket, reopen ->
                    exchange(socket, tls, true, ShareRoute.DIRECT, trace, connected, reopen)
                }
                true
            }
        }
    }

    override suspend fun receive(ready: (SharePeer, Boolean) -> Unit, connected: ShareConnection) {
        val trace = ShareTrace(sending = false)
        app.shareAdapter(sending = false)
        val identity = ReceiveIdentity.create()
        val name = identity.id.shareServiceName()
        var direct: WifiDirect? = null
        var lan: WifiLan.Listener? = null
        var accepted: Socket? = null
        try {
            lan = WifiLan.active(app)?.Listener(identity.id)
            if (catchingUnlessCancelled { lan?.start() }.onFailure { trace.mark("lan.publish", it) }.isFailure) {
                lan?.close()
                lan = null
            }
            try {
                direct = WifiDirect(app)
                direct.advertise(name, trace)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                trace.mark("direct.publish", error)
                direct?.close()
                direct = null
                if (lan == null) throw error
            }

            val peer = SharePeer(identity.id, model)
            var group: WifiP2pInfo? = null
            app.advertiseReceiver(peer).use {
                trace.mark("ble.ready")
                ready(peer, direct != null)
                withTimeout(120_000) {
                    while (accepted == null && group == null) {
                        currentCoroutineContext().ensureActive()
                        accepted = lan?.poll()
                        if (accepted == null) group = direct?.pollGroup()
                        if (lan == null && group == null) delay(500)
                    }
                }
            }
            lan?.stopAdvertising()
            val socket = accepted
            if (socket != null) {
                direct?.close()
                direct = null
                val listener = requireNotNull(lan)
                exchange(socket, identity.tls, false, ShareRoute.LAN, trace, connected) {
                    retryUntilReady(8_000) { listener.poll() } ?: throw ShareFailure(ShareIssue.DISCONNECTED)
                }
            } else {
                lan?.close()
                lan = null
                trace.mark("direct.group")
                withDirectSocket(requireNotNull(group), identity.id) { peerSocket, reopen ->
                    exchange(peerSocket, identity.tls, false, ShareRoute.DIRECT, trace, { protocol, route ->
                        direct?.markConnected()
                        connected(protocol, route)
                    }, reopen)
                }
            }
        } finally {
            runCatching { accepted?.close() }
            lan?.close()
            direct?.close()
        }
    }

    private suspend fun withDirectSocket(
        group: WifiP2pInfo,
        id: UUID,
        block: suspend (Socket, suspend () -> Socket) -> Unit,
    ) {
        val port = 49152 + (id.leastSignificantBits.toInt() and 0x3fff)
        val endpoint = InetSocketAddress(group.groupOwnerAddress, port)
        if (group.isGroupOwner) {
            ServerSocket().whileOpen { server ->
                server.reuseAddress = true
                retryUntilReady(3_000) {
                    try {
                        server.bind(endpoint, 2)
                    } catch (_: BindException) {
                        null
                    }
                } ?: throw ShareFailure(ShareIssue.CONNECTION)
                server.soTimeout = 20_000
                val first = server.accept()
                server.soTimeout = 8_000
                block(first) { server.accept() }
            }
        } else {
            // The group client can get DHCP before the owner has begun listening.
            suspend fun dial(budget: Int) = retryUntilReady(budget) { timeout ->
                Socket().let { candidate ->
                    try {
                        candidate.connect(endpoint, timeout)
                        candidate
                    } catch (_: IOException) {
                        candidate.close()
                        null
                    }
                }
            } ?: throw ShareFailure(ShareIssue.CONNECTION)
            block(dial(18_000)) { dial(8_000) }
        }
    }

    private suspend fun exchange(
        socket: Socket,
        context: SSLContext,
        sending: Boolean,
        route: ShareRoute,
        trace: ShareTrace,
        connected: ShareConnection,
        reopen: suspend () -> Socket,
    ) {
        trace.mark("$route.tcp")
        val link = ShareLink(socket, context, sending, reopen, trace)
        link.whileOpen {
            val protocol = link.open()
            coroutineScope {
                val watchdog = launch {
                    while (true) {
                        // Wake a blocked writer close to the peer's read timeout. Both
                        // sides must still be inside the same reconnect window.
                        delay(2_000)
                        if (System.nanoTime() - protocol.lastActivity > 35_000_000_000L) {
                            trace.mark("socket.stalled")
                            link.interrupt()
                        }
                    }
                }
                try {
                    connected(protocol, route)
                    trace.mark("complete")
                } catch (error: Exception) {
                    trace.mark("stopped", error)
                    throw error
                } finally {
                    watchdog.cancel()
                    link.finish()
                }
            }
        }
    }
}
