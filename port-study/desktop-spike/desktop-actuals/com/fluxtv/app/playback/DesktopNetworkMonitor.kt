package com.fluxtv.app.playback

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.NetworkInterface

enum class NetworkStatus { AVAILABLE, UNAVAILABLE }

/**
 * Desktop counterpart of NetworkMonitor.kt, with the same public surface. A desktop JVM has no
 * network callback like Android's ConnectivityManager, so this looks every 2 s for an interface that
 * is up, not loopback, and has an address; the set of such interfaces changing counts as a return
 * (Wi-Fi to Ethernet), as another network taking over does on Android.
 */
class NetworkMonitor(@Suppress("UNUSED_PARAMETER") context: Context) {
    private val _status = MutableStateFlow(currentStatus())
    val status: StateFlow<NetworkStatus> = _status.asStateFlow()
    private val _returns = MutableStateFlow(0)
    val returns: StateFlow<Int> = _returns.asStateFlow()
    @Volatile var onNetworkChanged: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var lastInterfaces = activeInterfaces()

    fun start() {
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                delay(2_000)
                val now = activeInterfaces()
                val was = _status.value
                _status.value = if (now.isEmpty()) NetworkStatus.UNAVAILABLE else NetworkStatus.AVAILABLE
                if (now.isNotEmpty() && (was == NetworkStatus.UNAVAILABLE || now != lastInterfaces)) {
                    _returns.value++
                    onNetworkChanged?.invoke()
                }
                lastInterfaces = now
            }
        }
    }

    fun stop() { job?.cancel(); job = null }
    fun hasNetwork(): Boolean = currentStatus() == NetworkStatus.AVAILABLE
    private fun currentStatus() = if (activeInterfaces().isEmpty()) NetworkStatus.UNAVAILABLE else NetworkStatus.AVAILABLE

    private fun activeInterfaces(): Set<String> = runCatching {
        NetworkInterface.networkInterfaces().filter { it.isUp && !it.isLoopback && !it.isVirtual && it.inetAddresses().findAny().isPresent }
            .map { it.name }.toList().toSet()
    }.getOrDefault(emptySet())
}
