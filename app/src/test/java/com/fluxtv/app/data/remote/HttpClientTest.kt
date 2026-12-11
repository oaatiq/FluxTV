package com.fluxtv.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet6Address
import java.net.InetAddress

class HttpClientTest {

    private fun v4(last: Int) = InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, last.toByte()))

    private fun v6(last: Int) = InetAddress.getByAddress(ByteArray(16).also {
        it[0] = 0x20
        it[1] = 0x01
        it[2] = 0x0d
        it[3] = 0xb8.toByte()
        it[15] = last.toByte()
    })

    @Test
    fun ipv4AddressesComeFirstEachKindInItsOwnOrder() {
        val given = listOf(v6(1), v6(2), v4(1), v6(3), v4(2))
        assertEquals(listOf(v4(1), v4(2), v6(1), v6(2), v6(3)), ipv4First(given))
    }

    @Test
    fun aServerWithOneKindOfAddressKeepsItsOrder() {
        assertEquals(listOf(v6(2), v6(1)), ipv4First(listOf(v6(2), v6(1))))
        assertEquals(listOf(v4(2), v4(1)), ipv4First(listOf(v4(2), v4(1))))
        assertEquals(emptyList<InetAddress>(), ipv4First(emptyList()))
    }

    @Test
    fun everyClientLooksUpWithIpv4First() {
        val client = newHttpClient()
        assertSame(Ipv4FirstDns, client.dns)
        // The clients made for longer downloads start from it (newBuilder), and keep its lookup.
        assertSame(Ipv4FirstDns, client.newBuilder().build().dns)
    }

    @Test
    fun theSystemLookupIsUsedWithIpv4First() {
        // "localhost" is answered by the hosts file, not the network.
        val found = Ipv4FirstDns.lookup("localhost")
        assertTrue(found.isNotEmpty())
        val firstV6 = found.indexOfFirst { it is Inet6Address }
        assertTrue(firstV6 == -1 || found.drop(firstV6).all { it is Inet6Address })
    }
}
