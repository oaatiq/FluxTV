package com.fluxtv.app.data.m3u

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class M3uParserTest {
    private fun parse(text: String): List<M3uEntry> =
        M3uParser.parse(BufferedReader(StringReader(text))).entries

    /** What the entry's identity is worked out from (ChannelRepository.stableId). */
    private val M3uEntry.identityName: String get() = idName ?: name

    private val channel = "http://tv.example:8080/live/alice/Sesame4242/101.ts"
    private val channelHidden = "http://tv.example:8080/live/alice/***/101.ts"

    @Test
    fun anEntryWithoutATitleIsNamedAfterItsAddressWithoutThePassword() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1,
            $channel
            #EXTINF:-1 tvg-id="" group-title="News",
            http://tv.example:8080/live/alice/Sesame4242/102.m3u8
            http://tv.example:8080/alice/Sesame4242/103
            http://tv.example:8080/movie/alice/Sesame4242/104.mkv
            http://tv.example:8080/get.php?username=alice&password=Sesame4242&type=m3u_plus&output=ts
            rtsp://alice:Sesame4242@cam.example:554/stream
            """.trimIndent()
        )
        assertEquals(
            listOf(
                channelHidden,
                "http://tv.example:8080/live/alice/***/102.m3u8",
                "http://tv.example:8080/alice/***/103",
                "http://tv.example:8080/movie/alice/***/104.mkv",
                "http://tv.example:8080/get.php?username=alice&password=***&type=m3u_plus&output=ts",
                "rtsp://alice:***@cam.example:554/stream"
            ),
            entries.map { it.name }
        )
        for (e in entries) assertFalse(e.name, "Sesame4242" in e.name)
        // The address itself is what plays: it keeps the password.
        assertEquals(channel, entries[0].url)
        assertEquals("News", entries[1].group)
    }

    @Test
    fun itsIdentityStillComesFromTheAddressAsItIs() {
        // As before the password was hidden from the name: favorites, numbers and the last channel
        // are stored under identities worked out from this.
        val entries = parse(
            """
            #EXTINF:-1,
            $channel
            http://tv.example:8080/alice/Sesame4242/103
            """.trimIndent()
        )
        assertEquals(listOf(channel, "http://tv.example:8080/alice/Sesame4242/103"), entries.map { it.identityName })
    }

    @Test
    fun aTitleThatIsAnAddressHasItsPasswordHiddenToo() {
        val entries = parse(
            """
            #EXTINF:-1,$channel
            $channel
            #EXTINF:-1,Sport (http://tv.example:8080/get.php?username=alice&password=Sesame4242)
            http://tv.example:8080/live/alice/Sesame4242/105.ts
            """.trimIndent()
        )
        assertEquals(
            listOf(channelHidden, "Sport (http://tv.example:8080/get.php?username=alice&password=***)"),
            entries.map { it.name }
        )
        assertEquals(
            listOf(channel, "Sport (http://tv.example:8080/get.php?username=alice&password=Sesame4242)"),
            entries.map { it.identityName }
        )
    }

    @Test
    fun titlesStayAsTheyAre() {
        val entries = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-name="BBC One HD" group-title="UK",BBC One
            $channel
            #EXTINF:-1 tvg-name="ITV 1",
            http://tv.example:8080/live/alice/Sesame4242/106.ts
            #EXTINF:-1 group-title="Sport",Sport 1, HD
            http://tv.example:8080/live/alice/Sesame4242/107.ts
            """.trimIndent()
        )
        assertEquals(listOf("BBC One", "ITV 1", "Sport 1, HD"), entries.map { it.name })
        // Identities and tvg-names as before.
        assertEquals(listOf("BBC One", "ITV 1", "HD"), entries.map { it.identityName })
        assertEquals(listOf("BBC One HD", null, null), entries.map { it.tvgName })
        assertNull(entries[0].idName)
    }

    @Test
    fun anAddressWithoutAPasswordIsTheNameAsItIs() {
        val addresses = listOf(
            "https://demo.example/hls/live/2000341/test/master.m3u8",
            "http://tv.example:8080/live/channel1/index.m3u8",
            "udp://@239.0.0.1:1234",
            "/storage/emulated/0/Movies/holiday.mp4"
        )
        val entries = parse(addresses.joinToString("\n") { "#EXTINF:-1,\n$it" })
        assertEquals(addresses, entries.map { it.name })
        for (e in entries) {
            // One string for both, as before: a long list of entries without titles takes no more memory.
            assertSame(e.url, e.name)
            assertNull(e.idName)
        }
    }

    @Test
    fun aSavedChannelGetsTheNameTheParserGivesNow() {
        val addresses = listOf(
            channel,
            "http://tv.example:8080/alice/Sesame4242/103",
            "http://tv.example:8080/get.php?username=alice&password=Sesame4242",
            "http:/tv.example/live/alice/Sesame4242/108.ts",
            "https://demo.example/hls/live/2000341/test/master.m3u8"
        )
        val parsed = parse(addresses.joinToString("\n")).map { it.name }
        // Saved by an earlier version, a channel without a title is named after its address as it is.
        assertEquals(parsed, addresses.map { M3uParser.shownName(it, it) })
        // Saved since, its name comes back the same.
        assertEquals(parsed, parsed.indices.map { M3uParser.shownName(parsed[it], addresses[it]) })
        assertEquals("http:/tv.example/live/alice/***/108.ts", parsed[3])
        assertEquals("BBC One", M3uParser.shownName("BBC One", channel))
    }
}
