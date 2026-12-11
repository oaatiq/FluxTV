package com.fluxtv.app.data.remote

import com.fluxtv.app.AppName
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** The name FluxTV gives providers' servers unless Preferences or the playlist gives another. */
const val DEFAULT_USER_AGENT = "${AppName}/1.0"

/**
 * [value] without what an HTTP header cannot carry. OkHttp refuses a request with a control
 * character or anything outside ASCII in a header, so one stray character, typed in Preferences or
 * written in a playlist, would fail every request it went with.
 */
fun headerValue(value: String): String = value.filter { it == '\t' || it in ' '..'~' }.trim()

/** Whether [name] can be an HTTP header name (letters, digits and the punctuation HTTP allows). */
fun isHeaderName(name: String): Boolean =
    name.isNotEmpty() && name.all { it in '!'..'~' && it !in "\"(),/:;<=>?@[\\]{}" }

/**
 * The settings every connection FluxTV makes starts from: playlist downloads and channels alike, so
 * they share one pool of connections and threads. The timeouts catch a connection that has stalled
 * without cutting short a long download or a live stream, which never ends. IPTV servers are often
 * old, so older TLS versions and cipher suites are accepted after the modern ones rather than
 * failing those servers' channels. A server's IPv4 addresses are tried before its IPv6 ones
 * ([Ipv4FirstDns]).
 */
fun newHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .retryOnConnectionFailure(true)
    .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
    .dns(Ipv4FirstDns)
    .build()

/**
 * Android's own lookup, with a server's IPv4 addresses first ([ipv4First]).
 *
 * OkHttp 4 tries a server's addresses one after the other, in the order the lookup gives them, and
 * Android gives IPv6 first wherever the network has IPv6. On a network whose IPv6 goes nowhere (a
 * router that hands out IPv6 its line does not carry), every new connection to a server with an
 * IPv6 address waited out the whole connect timeout, 15 s, before it tried IPv4: OkHttp 4 does not
 * remember a failed connect from one request to the next, and has no quicker switch. A channel's
 * start is given 15 s as well (FluxPlayerController.START_TIMEOUT_MS), so it was started over just
 * as IPv4 was being tried.
 *
 * Nearly every IPTV server has an IPv4 address, and a network whose IPv4 goes nowhere while its IPv6
 * works is rarer still. A server with only IPv6 is reached as before. Android gives no IPv4 address
 * where the network cannot reach one, and an IPv6-only network with 464XLAT reaches IPv4 too.
 */
object Ipv4FirstDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> = ipv4First(Dns.SYSTEM.lookup(hostname))
}

/** [addresses] with the IPv4 ones first, each kind in the order it was given. */
internal fun ipv4First(addresses: List<InetAddress>): List<InetAddress> = addresses.sortedBy { it is Inet6Address }
