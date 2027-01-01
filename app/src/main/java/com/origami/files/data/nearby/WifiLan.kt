@file:Suppress("DEPRECATION") // NSD listener APIs shared with Android 9.

package com.origami.files.data.nearby

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal const val SHARE_DNS_TYPE = "_origamifs._tcp"

/** Optional fast path for devices already on one WLAN. Never use cellular, a VPN or an off-link host. */
internal class WifiLan private constructor(
    private val nsd: NsdManager,
    private val network: Network,
    private val address: Inet4Address,
    private val prefixLength: Int,
) {
    companion object {
        fun active(context: Context): WifiLan? {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val network = manager.activeNetwork ?: return null
            val caps = manager.getNetworkCapabilities(network) ?: return null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            ) return null
            val link = manager.getLinkProperties(network)?.linkAddresses?.firstOrNull {
                it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 1..30
            } ?: return null
            val nsd = context.getSystemService(NsdManager::class.java) ?: return null
            return WifiLan(nsd, network, link.address as Inet4Address, link.prefixLength)
        }
    }

    inner class Listener(private val id: UUID) : Closeable {
        private val name = id.shareServiceName()
        private val socket = ServerSocket()
        private var registered = false
        private val started = CompletableDeferred<Boolean>()
        private val registration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                started.complete(info.serviceName == name)
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { started.complete(false) }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }

        suspend fun start() {
            socket.bind(InetSocketAddress(address, 0), 2)
            socket.soTimeout = 500
            val info = NsdServiceInfo().apply {
                serviceName = name
                serviceType = SHARE_DNS_TYPE
                port = socket.localPort
                if (Build.VERSION.SDK_INT >= 33) network = this@WifiLan.network
            }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration)
            registered = true
            if (withTimeoutOrNull(4_000) { started.await() } != true) throw ShareFailure(ShareIssue.DISCOVERY)
        }

        fun poll(): Socket? {
            val peer = try {
                socket.accept()
            } catch (_: SocketTimeoutException) {
                return null
            }
            // A multicast announcement alone is not enough to claim a session. Ignore
            // unrelated local connections without stopping the Bluetooth advertisement.
            try {
                if (isNeighbour(peer.inetAddress as? Inet4Address)) {
                    peer.soTimeout = 2_000
                    val preface = DataInputStream(peer.getInputStream())
                    if (UUID(preface.readLong(), preface.readLong()) == id) return peer
                }
            } catch (_: IOException) {
                // The peer left before identifying the selected BLE service.
            }
            runCatching { peer.close() }
            return null
        }

        fun stopAdvertising() {
            if (!registered) return
            registered = false
            runCatching { nsd.unregisterService(registration) }
        }

        override fun close() {
            stopAdvertising()
            runCatching { socket.close() }
        }
    }

    private fun endpoint(info: NsdServiceInfo, name: String): InetSocketAddress? {
        if (info.serviceName != name || info.port !in 1024..65535) return null
        if (Build.VERSION.SDK_INT >= 33 && info.network != null && info.network != network) return null
        val hosts = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
        val host = hosts.filterIsInstance<Inet4Address>().firstOrNull(::isNeighbour) ?: return null
        return InetSocketAddress(host, info.port)
    }

    /** On recent Android versions query the exact BLE-selected service on this Wi-Fi network.
     * A first answer can be IPv6-only, so keep listening until its on-link IPv4 address arrives. */
    suspend fun find(name: String): InetSocketAddress? = withTimeoutOrNull(4_500) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                // Some providers accept the callback but never deliver an IPv4 answer.
                // Reserve part of the same discovery budget for a browse/resolve pass.
                findKnownService(name)?.let { return@withTimeoutOrNull it }
            } catch (_: IllegalArgumentException) {
                // Some network service implementations require a prior discovery result.
            } catch (_: UnsupportedOperationException) {
                // Fall back to browse and resolve on vendor stacks without this callback.
            } catch (_: ShareFailure) {
                // Callback registration failed before any result.
            }
        }
        findLegacy(name)
    }

    @RequiresApi(34)
    private suspend fun findKnownService(name: String): InetSocketAddress? {
        val found = CompletableDeferred<InetSocketAddress?>()
        val service = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SHARE_DNS_TYPE
            network = this@WifiLan.network
        }
        val listener = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                found.completeExceptionally(ShareFailure(ShareIssue.DISCOVERY))
            }
            override fun onServiceInfoCallbackUnregistered() = Unit
            override fun onServiceLost() = Unit
            override fun onServiceUpdated(info: NsdServiceInfo) {
                endpoint(info, name)?.let { found.complete(it) }
            }
        }
        nsd.registerServiceInfoCallback(service, { it.run() }, listener)
        return try {
            withTimeoutOrNull(2_000) { found.await() }
        } finally {
            found.cancel()
            runCatching { nsd.unregisterServiceInfoCallback(listener) }
        }
    }

    private suspend fun findLegacy(name: String): InetSocketAddress? {
        val found = CompletableDeferred<NsdServiceInfo?>()
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceName == name) found.complete(info)
            }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { found.complete(null) }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                nsd.discoverServices(SHARE_DNS_TYPE, NsdManager.PROTOCOL_DNS_SD, network, { it.run() }, discovery)
            } else {
                nsd.discoverServices(SHARE_DNS_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
            }
            val info = found.await() ?: return null
            return retryUntilReady(1_600) {
                val answer = CompletableDeferred<InetSocketAddress?>()
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(service: NsdServiceInfo, error: Int) { answer.complete(null) }
                    override fun onServiceResolved(service: NsdServiceInfo) {
                        answer.complete(endpoint(service, name))
                    }
                })
                answer.await()
            }
        } finally {
            found.cancel()
            runCatching { nsd.stopServiceDiscovery(discovery) }
        }
    }

    fun connect(address: InetSocketAddress, id: UUID, timeoutMs: Int): Socket {
        val peer = network.socketFactory.createSocket()
        try {
            peer.connect(address, timeoutMs)
            DataOutputStream(peer.getOutputStream()).apply {
                writeLong(id.mostSignificantBits)
                writeLong(id.leastSignificantBits)
                flush()
            }
            return peer
        } catch (e: Exception) {
            peer.close()
            throw e
        }
    }

    private fun isNeighbour(host: Inet4Address?): Boolean =
        host != null && sameWifiSubnet(address, host, prefixLength)
}

// IpPrefix(InetAddress, prefixLength) isn't public until Android 13.
internal fun sameWifiSubnet(local: Inet4Address, peer: Inet4Address, prefix: Int): Boolean {
    if (prefix !in 1..30 || local == peer || !peer.isSiteLocalAddress) return false
    val mask = -1 shl (32 - prefix)
    val own = ByteBuffer.wrap(local.address).int
    val target = ByteBuffer.wrap(peer.address).int
    val host = target and mask.inv()
    return (own and mask) == (target and mask) && host != 0 && host != mask.inv()
}
