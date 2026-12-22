package com.example.core.hardware

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import com.example.core.domain.model.NetworkBadgeState
import com.example.core.domain.model.NetworkDiagnosticsReport
import com.example.core.domain.model.NetworkInterfaceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Collections

/**
 * Inspects strictly local network interfaces and OS connectivity state without
 * issuing any remote internet calls.
 */
class NetworkDiagnosticsSource(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    /** Observes active connectivity state for the Top App Bar badge. */
    fun observeBadgeState(): Flow<NetworkBadgeState> = callbackFlow {
        fun computeState(): NetworkBadgeState {
            val activeNetwork = connectivityManager.activeNetwork
                ?: return NetworkBadgeState.ZERO_NETWORK
            val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
                ?: return NetworkBadgeState.ZERO_NETWORK

            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val hasLocalTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

            return when {
                hasInternet -> NetworkBadgeState.CONNECTED
                hasLocalTransport -> NetworkBadgeState.LOCAL_LINK
                else -> NetworkBadgeState.ZERO_NETWORK
            }
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(computeState())
            }

            override fun onLost(network: Network) {
                trySend(computeState())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                trySend(computeState())
            }
        }

        trySend(computeState())
        runCatching { connectivityManager.registerDefaultNetworkCallback(callback) }

        awaitClose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }

    /** Enumerates active local IP interfaces and probes the default gateway if present. */
    suspend fun runDiagnostics(): NetworkDiagnosticsReport = withContext(Dispatchers.IO) {
        val activeNetwork = connectivityManager.activeNetwork
        val caps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }

        val transportLabel = when {
            caps == null -> "Offline (No active network)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Local Link"
        }

        val interfaces = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp }
                .mapNotNull { iface ->
                    val addrs = Collections.list(iface.inetAddresses)
                        .filterIsInstance<Inet4Address>()
                        .mapNotNull { it.hostAddress }
                    if (addrs.isEmpty()) return@mapNotNull null

                    NetworkInterfaceInfo(
                        name = iface.name,
                        displayName = iface.displayName,
                        addresses = addrs,
                        isUp = iface.isUp,
                        isLoopback = iface.isLoopback,
                    )
                }
                .sortedBy { it.isLoopback }
        }.getOrDefault(emptyList())

        val gateway = readDefaultGateway()
        val gatewayReachable = gateway?.let { addr ->
            runCatching { InetAddress.getByName(addr).isReachable(800) }.getOrDefault(false)
        }

        NetworkDiagnosticsReport(
            isOnline = caps != null,
            transportLabel = transportLabel,
            interfaces = interfaces,
            gatewayAddress = gateway,
            gatewayReachable = gatewayReachable,
            checkedAtMillis = System.currentTimeMillis(),
        )
    }

    @Suppress("DEPRECATION")
    private fun readDefaultGateway(): String? {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return null
        val dhcpInfo = runCatching { wifiManager.dhcpInfo }.getOrNull() ?: return null
        val gw = dhcpInfo.gateway
        if (gw == 0) return null

        return "${gw and 0xFF}.${gw shr 8 and 0xFF}.${gw shr 16 and 0xFF}.${gw shr 24 and 0xFF}"
    }
}
