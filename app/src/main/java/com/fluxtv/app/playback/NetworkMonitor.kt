package com.fluxtv.app.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class NetworkStatus { AVAILABLE, UNAVAILABLE }

/**
 * Tracks default-network availability so FluxTV can distinguish "no connectivity" from a failing
 * individual channel (REQ-NET-002) and retry automatically when the network returns (REQ-NET-004).
 *
 * [returns] counts the times a network came back, or another one took over (a phone's Wi-Fi gone and
 * its mobile data in its place): whatever failed meanwhile (the films' catalogue, a poster, the guide)
 * tries again when it goes up, rather than at its next scheduled look. [onNetworkChanged] is told at
 * the same moment, for the connections kept open on the network that is gone to be let go.
 */
class NetworkMonitor(context: Context) {

    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private val _status = MutableStateFlow(currentStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    private val _returns = MutableStateFlow(0)
    val returns: StateFlow<Int> = _returns.asStateFlow()

    /**
     * Counts only the times another network took over while one was up: a phone's mobile data in
     * place of a Wi-Fi that stopped carrying data. [status] stays [NetworkStatus.AVAILABLE] all
     * through, so nothing that follows it sees the change (FluxPlayerController.networkSwitched).
     */
    private val _switches = MutableStateFlow(0)
    val switches: StateFlow<Int> = _switches.asStateFlow()

    /** Called on Android's network thread when a network comes back or another takes over. */
    @Volatile
    var onNetworkChanged: (() -> Unit)? = null

    /** The default network Android last gave, null while it gives none. */
    @Volatile
    private var defaultNetwork: Network? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasAvailable = _status.value == NetworkStatus.AVAILABLE
            val previous = defaultNetwork
            defaultNetwork = network
            _status.value = NetworkStatus.AVAILABLE
            // The first network given on registering is the one FluxTV started with, not a return.
            val switched = wasAvailable && previous != null && previous != network
            if (!wasAvailable || switched) {
                onNetworkChanged?.let { runCatching(it) }
                _returns.update { it + 1 }
                if (switched) _switches.update { it + 1 }
            }
        }

        override fun onLost(network: Network) {
            if (network == defaultNetwork) defaultNetwork = null
            // Asked straight after the loss, some devices still give the lost network as the active
            // one, with its capabilities, for a moment: the loss then went unsaid, and the network
            // coming back was no change to act on. A replacement already in place is another network.
            // Not told which (see [currentStatus]): the loss is taken as said, and a network coming
            // back is told by [onAvailable], which asks Android nothing.
            val active = try {
                cm?.activeNetwork
            } catch (_: RuntimeException) {
                null
            }
            _status.value = if (active == null || active == network) NetworkStatus.UNAVAILABLE else currentStatus()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && _status.value != NetworkStatus.AVAILABLE) {
                onAvailable(network)
            }
        }
    }

    fun start() {
        try {
            cm?.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        try {
            cm?.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }

    fun hasNetwork(): Boolean = currentStatus() == NetworkStatus.AVAILABLE

    /**
     * The default network's status as Android tells it now. On Android 11, some devices throw a
     * SecurityException when asked (WorkManager guards the same two calls), from FluxTV's start
     * (this monitor is built then) as much as later: not told, the network is taken as there, so that
     * nothing is held back as offline; whatever is tried then says for itself whether it went.
     */
    private fun currentStatus(): NetworkStatus {
        val manager = cm ?: return NetworkStatus.UNAVAILABLE
        return try {
            val network = manager.activeNetwork ?: return NetworkStatus.UNAVAILABLE
            val caps = manager.getNetworkCapabilities(network) ?: return NetworkStatus.UNAVAILABLE
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) NetworkStatus.AVAILABLE else NetworkStatus.UNAVAILABLE
        } catch (_: RuntimeException) {
            NetworkStatus.AVAILABLE
        }
    }
}
