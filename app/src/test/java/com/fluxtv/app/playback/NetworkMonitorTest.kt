package com.fluxtv.app.playback

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager

/** Android 11 on some devices: asking for the default network or its capabilities throws. */
@Implements(ConnectivityManager::class)
class RefusingConnectivityManager : ShadowConnectivityManager() {

    @Implementation
    override fun getActiveNetwork(): Network? {
        if (refuseActive) throw SecurityException("Package android does not belong to 10123")
        return super.getActiveNetwork()
    }

    @Implementation
    override fun getNetworkCapabilities(network: Network?): NetworkCapabilities? {
        if (refuseCapabilities) throw SecurityException("Package android does not belong to 10123")
        return super.getNetworkCapabilities(network)
    }

    companion object {
        var refuseActive = false
        var refuseCapabilities = false
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], shadows = [RefusingConnectivityManager::class])
class NetworkMonitorTest {

    private val context = RuntimeEnvironment.getApplication()

    @After
    fun askAgain() {
        RefusingConnectivityManager.refuseActive = false
        RefusingConnectivityManager.refuseCapabilities = false
    }

    private fun callback(): ConnectivityManager.NetworkCallback =
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).networkCallbacks.single()

    @Test
    fun aNetworkAndroidWillNotDescribeIsTakenAsThereFromTheStart() {
        RefusingConnectivityManager.refuseCapabilities = true
        val monitor = NetworkMonitor(context)
        assertEquals(NetworkStatus.AVAILABLE, monitor.status.value)
        assertTrue(monitor.hasNetwork())

        RefusingConnectivityManager.refuseCapabilities = false
        RefusingConnectivityManager.refuseActive = true
        assertTrue("nor when it will not say which network is in use", NetworkMonitor(context).hasNetwork())
    }

    @Test
    fun aLossIsTakenAsSaidWhenAndroidWillNotSayWhatReplacedIt() {
        val monitor = NetworkMonitor(context).apply { start() }
        val network = context.getSystemService(ConnectivityManager::class.java).activeNetwork!!
        callback().onAvailable(network)
        assertEquals(NetworkStatus.AVAILABLE, monitor.status.value)

        val before = monitor.returns.value

        RefusingConnectivityManager.refuseActive = true
        RefusingConnectivityManager.refuseCapabilities = true
        callback().onLost(network)
        assertEquals(NetworkStatus.UNAVAILABLE, monitor.status.value)

        // Its return is told without asking Android anything.
        callback().onAvailable(network)
        assertEquals(NetworkStatus.AVAILABLE, monitor.status.value)
        assertEquals(before + 1, monitor.returns.value)
    }
}
