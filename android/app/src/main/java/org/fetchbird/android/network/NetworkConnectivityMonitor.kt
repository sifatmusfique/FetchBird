package org.fetchbird.android.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class NetworkStatus(
    val isConnected: Boolean = false,
    val isWifi: Boolean = false,
    val isMetered: Boolean = true,
    val isVpn: Boolean = false,
    val transportLabel: String = "OFFLINE",
    val displayLabel: String = "Offline"
)

class NetworkConnectivityMonitor(context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _status = MutableStateFlow(computeStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    private val _isConnected = MutableStateFlow(_status.value.isConnected)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refresh()
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) = refresh()
    }

    private var isMonitoring = false

    fun startMonitoring() {
        if (isMonitoring) return
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
            isMonitoring = true
        } catch (_: Exception) {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            try {
                connectivityManager.registerNetworkCallback(request, networkCallback)
                isMonitoring = true
            } catch (_: Exception) {}
        }
        refresh()
    }

    fun stopMonitoring() {
        if (!isMonitoring) return
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
            isMonitoring = false
        } catch (_: Exception) {}
    }

    fun refresh() {
        val next = computeStatus()
        _status.value = next
        _isConnected.value = next.isConnected
    }

    private fun computeStatus(): NetworkStatus {
        val activeNetwork = connectivityManager.activeNetwork ?: return NetworkStatus()
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return NetworkStatus()
        val hasNet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val label = when {
            !hasNet -> "OFFLINE"
            isWifi -> "NET_WIFI // UNMETERED"
            isEthernet -> "NET_ETH // DIRECT"
            isCellular -> "NET_CELL // METERED"
            else -> "NET_ACTIVE"
        }
        val friendlyLabel = when {
            !hasNet -> "Offline"
            isWifi -> "Wi-Fi connected"
            isEthernet -> "Ethernet connected"
            isCellular -> "Mobile data"
            else -> "Network connected"
        }
        return NetworkStatus(
            isConnected = hasNet,
            isWifi = isWifi || isEthernet,
            isMetered = isMetered,
            isVpn = isVpn,
            transportLabel = label,
            displayLabel = friendlyLabel
        )
    }
}
