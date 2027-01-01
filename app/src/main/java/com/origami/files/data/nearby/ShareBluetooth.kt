package com.origami.files.data.nearby

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.ParcelUuid
import java.io.Closeable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withTimeout

internal data class ShareSupport(val canSend: Boolean = true, val canReceive: Boolean = true) {
    val available: Boolean get() = canSend || canReceive
    fun allows(sending: Boolean) = if (sending) canSend else canReceive

    companion object {
        val None = ShareSupport(canSend = false, canReceive = false)
    }
}

// Both routes need BLE and WLAN. Wi-Fi Direct is optional on a shared WLAN.
internal fun hasShareRadios(ble: Boolean, wifi: Boolean, wifiDirect: Boolean) = ble && (wifi || wifiDirect)

@SuppressLint("MissingPermission") // A restricted capability query is unknown, not missing hardware.
internal fun Context.detectShareSupport(previous: ShareSupport): ShareSupport {
    val pm = packageManager
    val available = hasShareRadios(
        ble = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE),
        wifi = pm.hasSystemFeature(PackageManager.FEATURE_WIFI),
        wifiDirect = pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
    )
    if (!available || applicationContext.getSystemService(WifiManager::class.java) == null) return ShareSupport.None
    return try {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return ShareSupport.None
        // Android returns null scanners and advertisers when Bluetooth is switched off.
        // Preserve the last known capabilities in that case and when permission is pending.
        if (!adapter.isEnabled) return previous
        val detected = ShareSupport(
            canSend = previous.canSend && adapter.bluetoothLeScanner != null,
            canReceive = previous.canReceive && adapter.isMultipleAdvertisementSupported && adapter.bluetoothLeAdvertiser != null,
        )
        if (adapter.isEnabled) detected else previous
    } catch (_: SecurityException) {
        previous
    } catch (_: IllegalStateException) {
        previous
    }
}

internal fun sharePermissions(sending: Boolean, sdk: Int = Build.VERSION.SDK_INT): List<String> = buildList {
    if (sdk >= 31) {
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(if (sending) Manifest.permission.BLUETOOTH_SCAN else Manifest.permission.BLUETOOTH_ADVERTISE)
    }
    if (sdk >= 33) {
        add(Manifest.permission.NEARBY_WIFI_DEVICES)
    } else {
        // Android 12 requires coarse and fine location in the same permission request.
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
    }
}

internal fun deviceLabel(model: String): String {
    var name = model.trim().take(13)
    // A legacy scan response holds 31 bytes, including 18 bytes for the service data header.
    while (name.isNotEmpty() && (name.last().isHighSurrogate() || name.toByteArray().size > 13)) {
        name = name.dropLast(1)
    }
    return name.takeIf { safeText(it, 13) } ?: "Android"
}

internal fun Context.locationEnabled() = getSystemService(LocationManager::class.java)?.isLocationEnabled == true

@SuppressLint("MissingPermission") // Runtime permissions are checked just before the radio operations.
internal fun Context.shareAdapter(sending: Boolean): BluetoothAdapter {
    if (sharePermissions(sending).any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
        throw ShareFailure(ShareIssue.PERMISSION)
    }
    val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        ?: throw ShareFailure(ShareIssue.NO_BLUETOOTH)
    if (!adapter.isEnabled) throw ShareFailure(ShareIssue.BLUETOOTH_OFF)
    val wifi = applicationContext.getSystemService(WifiManager::class.java)
        ?: throw ShareFailure(ShareIssue.NO_WIFI)
    if (!wifi.isWifiEnabled) throw ShareFailure(ShareIssue.WIFI_OFF)
    if (Build.VERSION.SDK_INT < 31 && sending && !locationEnabled()) {
        throw ShareFailure(ShareIssue.LOCATION_OFF)
    }
    return adapter
}

private val modelKey = ParcelUuid(SHARE_SERVICE)

@SuppressLint("MissingPermission")
internal fun Context.scanReceivers(): Flow<SharePeer> = callbackFlow {
    val scanner = shareAdapter(sending = true).bluetoothLeScanner ?: throw ShareFailure(ShareIssue.NO_BLUETOOTH)
    val filter = ScanFilter.Builder().setServiceUuid(modelKey, ParcelUuid(SHARE_SERVICE_MASK)).build()
    val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
    val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val record = result.scanRecord ?: return
            val uuid = record.serviceUuids?.firstOrNull { it.uuid.isShareService() }?.uuid ?: return
            val model = record.getServiceData(modelKey)?.decodeToString()?.takeIf { safeText(it, 13) }
            trySend(SharePeer(uuid, model.orEmpty()))
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) =
            results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }

        override fun onScanFailed(errorCode: Int) {
            val issue = if (errorCode == SCAN_FAILED_FEATURE_UNSUPPORTED) ShareIssue.UNSUPPORTED else ShareIssue.DISCOVERY
            close(ShareFailure(issue))
        }
    }
    scanner.startScan(listOf(filter), settings, callback)
    awaitClose { runCatching { scanner.stopScan(callback) } }
}

@SuppressLint("MissingPermission")
internal suspend fun Context.advertiseReceiver(peer: SharePeer): Closeable {
    val advertiser = shareAdapter(sending = false).bluetoothLeAdvertiser ?: throw ShareFailure(ShareIssue.NO_BLUETOOTH)
    val ready = CompletableDeferred<Unit>()
    val callback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            if (!ready.complete(Unit)) runCatching { advertiser.stopAdvertising(this) }
        }
        override fun onStartFailure(errorCode: Int) {
            val issue = if (errorCode == ADVERTISE_FAILED_FEATURE_UNSUPPORTED) ShareIssue.UNSUPPORTED else ShareIssue.DISCOVERY
            ready.completeExceptionally(ShareFailure(issue))
        }
    }
    val settings = AdvertiseSettings.Builder()
        .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
        .setConnectable(false)
        .build()
    val payload = AdvertiseData.Builder().addServiceUuid(ParcelUuid(peer.id)).build()
    val response = AdvertiseData.Builder().addServiceData(modelKey, peer.model.toByteArray()).build()
    val handle = Closeable {
        ready.cancel()
        runCatching { advertiser.stopAdvertising(callback) }
    }
    try {
        advertiser.startAdvertising(settings, payload, response, callback)
        withTimeout(8_000) { ready.await() }
        return handle
    } catch (e: Exception) {
        handle.close()
        throw e
    }
}
