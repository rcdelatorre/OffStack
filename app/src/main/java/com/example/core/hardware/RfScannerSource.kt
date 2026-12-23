package com.example.core.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.core.common.AppResult
import com.example.core.domain.model.MeshPeer
import com.example.core.domain.model.RadioType
import com.example.core.domain.model.RfSignal

/**
 * Interfaces with Android's [WifiManager] and [WifiP2pManager] for real local
 * RF surveys and Wi-Fi Direct peer discovery without cloud relays.
 */
class RfScannerSource(private val context: Context) {

    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val wifiP2pManager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var p2pChannel: WifiP2pManager.Channel? = null

    /** Returns true if required permissions for reading Wi-Fi scan results are granted. */
    fun hasRfScanPermission(): Boolean {
        val fineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

        val nearbyWifi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return fineLocation && nearbyWifi
    }

    /** Returns true when the device Wi-Fi radio is enabled. */
    fun isWifiEnabled(): Boolean {
        return runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)
    }

    /** Returns true if the device supports Wi-Fi Direct P2P discovery. */
    fun isWifiDirectSupported(): Boolean {
        return wifiP2pManager != null &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)
    }

    /** Performs a permission-checked Wi-Fi scan snapshot and maps results to [RfSignal]. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun scanWifiSignals(hiddenLabel: String): AppResult<List<RfSignal>> {
        if (!hasRfScanPermission()) {
            return AppResult.Error("Permission required to scan nearby RF signals.")
        }

        val manager = wifiManager ?: return AppResult.Error("Wi-Fi hardware unavailable.")
        if (!isWifiEnabled()) {
            return AppResult.Error("Wi-Fi radio is disabled.")
        }

        return try {
            // Trigger fresh scan when OS throttling permits; read latest cached results either way.
            runCatching { manager.startScan() }
            val results = manager.scanResults.orEmpty()
                .sortedByDescending { it.level }
                .map { result ->
                    val normalizedStrength = WifiManager.calculateSignalLevel(result.level, 100)
                        .coerceIn(0, 100)
                    val channel = frequencyToChannel(result.frequency)
                    val secured = result.capabilities.contains("WPA") ||
                        result.capabilities.contains("WEP") ||
                        result.capabilities.contains("SAE")

                    RfSignal(
                        id = result.BSSID ?: "${result.SSID}_${result.frequency}",
                        ssid = result.SSID.takeIf { !it.isNullOrBlank() } ?: hiddenLabel,
                        radioType = RadioType.WIFI,
                        channelLabel = if (channel > 0) "Ch $channel" else "${result.frequency} MHz",
                        rssiDbm = result.level,
                        strengthPercent = normalizedStrength,
                        isSecured = secured,
                        frequencyMhz = result.frequency,
                    )
                }

            AppResult.Success(results)
        } catch (throwable: Throwable) {
            AppResult.Error(throwable.localizedMessage ?: "Failed to read RF scan results.", throwable)
        }
    }

    /** Starts Wi-Fi Direct peer discovery and listens for group formation events. */
    @SuppressLint("MissingPermission")
    fun startPeerDiscovery(
        onPeersChanged: (List<MeshPeer>) -> Unit,
        onConnectionChanged: (isGroupOwner: Boolean, groupOwnerAddress: String?) -> Unit,
        onError: (String) -> Unit,
    ): BroadcastReceiver? {
        if (!isWifiDirectSupported()) {
            onError("Wi-Fi Direct is not supported on this hardware.")
            return null
        }

        if (!hasRfScanPermission()) {
            onError("Location and nearby Wi-Fi permissions are required.")
            return null
        }

        val manager = wifiP2pManager ?: return null
        val channel = p2pChannel ?: manager.initialize(context, Looper.getMainLooper(), null).also {
            p2pChannel = it
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        runCatching {
                            manager.requestPeers(channel) { list ->
                                val peers = list.deviceList.map { device ->
                                    MeshPeer(
                                        deviceName = device.deviceName.ifBlank { "Nearby Peer" },
                                        deviceAddress = device.deviceAddress,
                                        statusLabel = peerStatusToLabel(device.status),
                                    )
                                }
                                onPeersChanged(peers)
                            }
                        }
                    }

                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        runCatching {
                            manager.requestConnectionInfo(channel) { info ->
                                if (info != null && info.groupFormed) {
                                    onConnectionChanged(
                                        info.isGroupOwner,
                                        info.groupOwnerAddress?.hostAddress,
                                    )
                                } else {
                                    onConnectionChanged(false, null)
                                }
                            }
                        }
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        context.registerReceiver(receiver, filter)

        manager.discoverPeers(
            channel,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    // Wait for broadcast updates.
                }

                override fun onFailure(reason: Int) {
                    onError("Peer discovery failed (code $reason).")
                }
            },
        )

        return receiver
    }

    /** Initiates a Wi-Fi Direct P2P connection to the selected peer MAC address. */
    @SuppressLint("MissingPermission")
    fun connectToPeer(
        deviceAddress: String,
        onError: (String) -> Unit,
    ) {
        val manager = wifiP2pManager ?: run {
            onError("Wi-Fi Direct unavailable.")
            return
        }
        if (!hasRfScanPermission()) {
            onError("Nearby Wi-Fi permission required.")
            return
        }

        val channel = p2pChannel ?: manager.initialize(context, Looper.getMainLooper(), null).also {
            p2pChannel = it
        }

        val config = android.net.wifi.p2p.WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = android.net.wifi.WpsInfo.PBC
        }

        runCatching {
            manager.connect(
                channel,
                config,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        // Group info arrives via WIFI_P2P_CONNECTION_CHANGED_ACTION.
                    }

                    override fun onFailure(reason: Int) {
                        onError("Failed to connect to peer (code $reason).")
                    }
                },
            )
        }.onFailure { throwable ->
            onError(throwable.localizedMessage ?: "Unable to connect to peer.")
        }
    }

    /** Tears down the active Wi-Fi Direct group if one is formed. */
    fun disconnectPeer() {
        val manager = wifiP2pManager
        val channel = p2pChannel
        if (manager != null && channel != null) {
            runCatching { manager.removeGroup(channel, null) }
        }
    }

    /** Stops active Wi-Fi Direct discovery and safely unregisters its broadcast receiver. */
    fun stopPeerDiscovery(receiver: BroadcastReceiver?) {
        val manager = wifiP2pManager
        val channel = p2pChannel
        if (manager != null && channel != null) {
            runCatching { manager.stopPeerDiscovery(channel, null) }
        }
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
    }

    private fun frequencyToChannel(freqMhz: Int): Int {
        return when (freqMhz) {
            in 2412..2472 -> ((freqMhz - 2412) / 5) + 1
            2484 -> 14
            in 5170..5825 -> ((freqMhz - 5170) / 5) + 34
            else -> -1
        }
    }

    private fun peerStatusToLabel(status: Int): String {
        return when (status) {
            WifiP2pDevice.CONNECTED -> "Connected"
            WifiP2pDevice.INVITED -> "Invited"
            WifiP2pDevice.AVAILABLE -> "Available"
            WifiP2pDevice.UNAVAILABLE -> "Unavailable"
            else -> "Unknown"
        }
    }
}
