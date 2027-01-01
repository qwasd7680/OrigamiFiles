@file:Suppress("DEPRECATION") // The address-based P2P config also works on Android 9.

package com.origami.files.data.nearby

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.Closeable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

// Android can report a DNS-SD service before updating the peers accepted by connect().
// Wait only for the address of the chosen service, within the same discovery deadline.
internal suspend fun awaitDirectPeer(
    serviceAddress: CompletableDeferred<String>,
    windowMs: Long = 12_000,
    listed: suspend (String) -> Boolean,
): String? = withTimeoutOrNull(windowMs) {
    val address = serviceAddress.await()
    while (!listed(address)) delay(350)
    address
}

internal fun matchesDirectRecord(domain: String, name: String, version: String?): Boolean =
    version == "1" && domain.trimEnd('.').equals("$name.$SHARE_DNS_TYPE.local", ignoreCase = true)

/** One Android Wi-Fi Direct channel per transfer. No reading or changing saved WLAN credentials. */
@SuppressLint("MissingPermission") // shareAdapter checks all runtime grants before setup.
internal class WifiDirect(private val context: Context) : Closeable {
    private val manager: WifiP2pManager
    private val channel: WifiP2pManager.Channel
    @Volatile private var disconnected = false
    private var discovering = false
    private var listening = false
    private var joining = false
    private var connected = false

    init {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)) {
            throw ShareFailure(ShareIssue.NO_WIFI)
        }
        if (!context.locationEnabled()) throw ShareFailure(ShareIssue.LOCATION_OFF)
        manager = context.getSystemService(WifiP2pManager::class.java) ?: throw ShareFailure(ShareIssue.NO_WIFI)
        channel = manager.initialize(context, context.mainLooper) { disconnected = true }
            ?: throw ShareFailure(ShareIssue.NO_WIFI)
    }

    private suspend fun request(retryBusy: Boolean = true, start: (WifiP2pManager.ActionListener) -> Unit) {
        // A previous channel may still be tearing down. Only retry setup commands, never
        // connect(), which can show a system invitation on the other phone.
        withTimeout(8_000) {
            repeat(if (retryBusy) 3 else 1) { attempt ->
                if (disconnected) throw ShareFailure(ShareIssue.DISCONNECTED)
                val result = CompletableDeferred<Int?>()
                start(object : WifiP2pManager.ActionListener {
                    override fun onSuccess() { result.complete(null) }
                    override fun onFailure(reason: Int) { result.complete(reason) }
                })
                when (result.await()) {
                    null -> return@withTimeout
                    WifiP2pManager.BUSY -> {
                        if (!retryBusy || attempt == 2) throw ShareFailure(ShareIssue.BUSY)
                        delay(250L shl attempt)
                    }
                    WifiP2pManager.P2P_UNSUPPORTED -> throw ShareFailure(ShareIssue.NO_WIFI)
                    else -> throw ShareFailure(ShareIssue.CONNECTION)
                }
            }
        }
    }

    private suspend fun info(): WifiP2pInfo {
        if (disconnected) throw ShareFailure(ShareIssue.DISCONNECTED)
        val result = CompletableDeferred<WifiP2pInfo>()
        manager.requestConnectionInfo(channel) { result.complete(it ?: WifiP2pInfo()) }
        return withTimeoutOrNull(5_000) { result.await() } ?: throw ShareFailure(ShareIssue.TIMEOUT)
    }

    private suspend fun awaitIdle() {
        val idle = retryUntilReady(1_800) { if (info().groupFormed) null else Unit }
        if (idle == null) throw ShareFailure(ShareIssue.BUSY)
    }

    suspend fun advertise(name: String, trace: ShareTrace) {
        awaitIdle()
        val service = WifiP2pDnsSdServiceInfo.newInstance(name, SHARE_DNS_TYPE, mapOf("v" to "1"))
        request { manager.addLocalService(channel, service, it) }
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                // Only the sender needs to scan. A receiver that stays on its listen
                // channel is easier to find than two devices hopping channels together.
                request { manager.startListening(channel, it) }
                listening = true
                trace.mark("direct.listen")
                return
            } catch (_: ShareFailure) {
                // Older vendor firmware may expose the API but not extended listen.
            } catch (_: UnsupportedOperationException) {
                // Use legacy discovery below.
            }
        }
        discovering = true
        request { manager.discoverPeers(channel, it) }
        trace.mark("direct.legacy")
    }

    private suspend fun listed(address: String): Boolean {
        if (disconnected) throw ShareFailure(ShareIssue.DISCONNECTED)
        val result = CompletableDeferred<Boolean>()
        manager.requestPeers(channel) { peers ->
            result.complete(peers.deviceList.any { it.deviceAddress.equals(address, ignoreCase = true) })
        }
        return result.await()
    }

    // Retire our DNS-SD requests before provisioning. Calling stopPeerDiscovery()
    // here also flushes the peer table on some devices. Let connect() stop the scan.
    private suspend fun prepareInvitation(address: String, trace: ShareTrace): Boolean {
        try {
            withTimeoutOrNull(1_000) {
                request(retryBusy = false) { manager.clearServiceRequests(channel, it) }
            }
        } catch (error: ShareFailure) {
            if (disconnected) throw error
            trace.mark("direct.clearRequests", error)
        }
        // Do not reuse a service response if its peer disappeared during the handoff.
        delay(200)
        return withTimeoutOrNull(1_200) {
            while (!listed(address)) delay(150)
            true
        } ?: false
    }

    // Newer Android versions can tell us that group negotiation has already ended.
    // Observe only the creation started in this window, not older group removals.
    @RequiresApi(35)
    private fun watchCreation(failed: CompletableDeferred<ShareIssue>, trace: ShareTrace): Closeable? {
        val listener = object : WifiP2pManager.WifiP2pListener {
            private var creating = false
            override fun onGroupCreating() { creating = true }
            override fun onGroupNegotiationRejectedByUser() {
                if (creating) failed.complete(ShareIssue.DECLINED)
            }
            override fun onGroupCreationFailed(reason: Int) {
                if (!creating) return
                trace.mark("direct.groupFailed.$reason")
                failed.complete(when (reason) {
                    WifiP2pManager.GROUP_CREATION_FAILURE_REASON_USER_REJECTED -> ShareIssue.DECLINED
                    WifiP2pManager.GROUP_CREATION_FAILURE_REASON_TIMED_OUT -> ShareIssue.TIMEOUT
                    else -> ShareIssue.CONNECTION
                })
            }
        }
        return try {
            manager.registerWifiP2pListener(context.mainExecutor, listener)
            Closeable { runCatching { manager.unregisterWifiP2pListener(listener) } }
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            // Devices without this optional callback still use requestConnectionInfo.
            null
        }
    }

    /** Null means no matching peer was ready yet. No connection was requested. */
    suspend fun connect(name: String, trace: ShareTrace, windowMs: Long, onRequested: () -> Unit): WifiP2pInfo? {
        awaitIdle()
        val target = CompletableDeferred<String>()
        manager.setDnsSdResponseListeners(channel, { service, _, device ->
            if (service.equals(name, true) && !device?.deviceAddress.isNullOrBlank()) {
                if (target.complete(device.deviceAddress)) trace.mark("direct.ptr")
            }
        }, { domain, record, device ->
            if (matchesDirectRecord(domain.orEmpty(), name, record?.get("v")) && !device?.deviceAddress.isNullOrBlank()) {
                if (target.complete(device.deviceAddress)) trace.mark("direct.txt")
            }
        })
        // The BLE selection already gives us the exact instance name. Ask for both that
        // service's TXT record and the type's PTR, since a peer may answer only one.
        val type = WifiP2pDnsSdServiceRequest.newInstance(SHARE_DNS_TYPE)
        request { manager.addServiceRequest(channel, type, it) }
        val instance = WifiP2pDnsSdServiceRequest.newInstance(name, SHARE_DNS_TYPE)
        try {
            request { manager.addServiceRequest(channel, instance, it) }
        } catch (_: ShareFailure) {
            // A single-request implementation can still use the registered PTR query.
        }
        discovering = true
        request { manager.discoverServices(channel, it) }
        val address = coroutineScope {
            val refresh = launch {
                delay(5_500)
                if (windowMs > 8_000 && !target.isCompleted && !disconnected) {
                    trace.mark("direct.refresh")
                    // Refresh the same search without throwing away a late peer-list update.
                    manager.discoverServices(channel, null)
                }
            }
            try {
                awaitDirectPeer(target, windowMs, ::listed)
            } finally {
                refresh.cancel()
            }
        } ?: run {
            trace.mark(if (target.isCompleted) "direct.peerMissing" else "direct.recordMissing")
            return null
        }
        if (!prepareInvitation(address, trace)) {
            trace.mark("direct.peerLost")
            return null
        }
        val config = WifiP2pConfig().apply {
            deviceAddress = address
            wps.setup = WpsInfo.PBC
            groupOwnerIntent = 0
        }
        val failed = CompletableDeferred<ShareIssue>()
        val watcher = if (Build.VERSION.SDK_INT >= 35) watchCreation(failed, trace) else null
        return try {
            joining = true
            request(retryBusy = false) { manager.connect(channel, config, it) }
            trace.mark("direct.requested")
            onRequested()
            withTimeout(60_000) {
                var group = pollGroup()
                while (group == null) {
                    withTimeoutOrNull(500) { failed.await() }?.let { issue ->
                        joining = false
                        throw ShareFailure(issue)
                    }
                    group = pollGroup()
                }
                group
            }
        } finally {
            watcher?.close()
            failed.cancel()
        }
    }

    // A formed group may not have an IPv4 owner address yet while DHCP is running.
    suspend fun pollGroup(): WifiP2pInfo? {
        val info = info()
        if (!info.groupFormed || info.groupOwnerAddress == null) return null
        discovering = false
        return info
    }

    fun markConnected() {
        connected = true
        listening = false
        runCatching { manager.clearLocalServices(channel, null) }
        runCatching { manager.clearServiceRequests(channel, null) }
    }

    override fun close() {
        // Merely opening Receive must never tear down a pre-existing P2P group.
        if (connected) runCatching { manager.removeGroup(channel, null) }
        else if (joining) runCatching { manager.cancelConnect(channel, null) }
        if (listening && Build.VERSION.SDK_INT >= 33) runCatching { manager.stopListening(channel, null) }
        if (discovering) runCatching { manager.stopPeerDiscovery(channel, null) }
        runCatching { channel.close() }
    }
}
