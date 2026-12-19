package com.fluxtv.app.data.m3u

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    // As a provider's get.php lists them: the channels, then the account's films and episodes.
    private val getPhp = """
        #EXTM3U
        #EXTINF:-1 tvg-id="news.fr" group-title="FR | News",France Info
        http://p.example/live/u/p/1.ts
        #EXTINF:-1 tvg-id="news.fr" group-title="FR | News",France Info HD
        http://p.example/live/u/p/2.ts
        #EXTINF:-1 group-title="Films | Action",Heat (1995)
        http://p.example/movie/u/p/10.mp4
        #EXTINF:-1 group-title="Séries | Drame",The Wire S01 E01
        http://p.example/series/u/p/20.mkv
        #EXTINF:-1 group-title="FR | News",LCI
        http://p.example/live/u/p/3.ts
    """.trimIndent()

    private fun isChannel(entry: M3uEntry) = "/live/" in entry.url

    @Test
    fun entriesNotKeptAreLeftOutButStillHandedOver() {
        val seen = ArrayList<String>()
        val parsed = M3uParser.parse(getPhp.reader().buffered(), keep = ::isChannel) { seen += it.name }
        assertEquals(listOf("France Info", "France Info HD", "LCI"), parsed.entries.map { it.name })
        assertEquals(listOf("France Info", "France Info HD", "Heat (1995)", "The Wire S01 E01", "LCI"), seen)
    }

    @Test
    fun keptEntriesShareTheTextTheyHaveInCommon() {
        val entries = M3uParser.parse(getPhp.reader().buffered(), keep = ::isChannel).entries
        assertSame(entries[0].group, entries[1].group)
        assertSame(entries[0].group, entries[2].group)
        assertSame(entries[0].tvgId, entries[1].tvgId)
    }

    @Test
    fun everythingIsKeptUnlessToldOtherwise() {
        val parsed = M3uParser.parse(getPhp.reader().buffered())
        assertEquals(5, parsed.entries.size)
        assertEquals("Films | Action", parsed.entries[2].group)
    }

    private fun parse(text: String) = M3uParser.parse(text.reader().buffered())

    @Test
    fun aWebPageSentInPlaceOfThePlaylistHasNoChannels() {
        val page = """
            <!DOCTYPE html>
            <html>
            <head><title>Service Unavailable</title></head>
            <body><h1>Down for maintenance</h1></body>
            </html>
        """.trimIndent()
        val parsed = parse(page)
        assertEquals(emptyList<M3uEntry>(), parsed.entries)
        assertEquals(5, parsed.notAddresses)
    }

    @Test
    fun aMessageOrAnErrorSentInPlaceOfThePlaylistHasNoChannels() {
        for (answer in listOf("Account expired", "{\"user_info\":{\"auth\":0}}", "Error: invalid token", "http://")) {
            val parsed = parse(answer)
            assertEquals(answer, 0, parsed.entries.size)
            assertEquals(answer, 1, parsed.notAddresses)
        }
    }

    @Test
    fun aLineThatIsNoAddressLeavesTheEntryItFollowsToTheNextAddress() {
        val parsed = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="one.fr" group-title="News",One
            (stream offline)
            http://a.example/1.ts
            """.trimIndent()
        )
        assertEquals(1, parsed.entries.size)
        assertEquals("One", parsed.entries[0].name)
        assertEquals("one.fr", parsed.entries[0].tvgId)
        assertEquals("http://a.example/1.ts", parsed.entries[0].url)
        assertEquals(1, parsed.notAddresses)
    }

    /** A broken record's VLC options must not pass to the next record (MTV-020). */
    @Test
    fun aRecordWithOutAnAddressLeavesItsVlcOptionsBehind() {
        val parsed = parse(
            """
            #EXTM3U
            #EXTINF:-1,Agent
            #EXTVLCOPT:http-user-agent=abandoned/1.0
            #EXTVLCOPT:http-referrer=http://gone.example/
            #EXTINF:-1,Fresh
            http://a.example/2.ts
            """.trimIndent()
        )
        assertEquals(1, parsed.entries.size)
        assertEquals("Fresh", parsed.entries[0].name)
        assertEquals(null, parsed.entries[0].userAgent)
        assertEquals(null, parsed.entries[0].referer)
    }

    /** Options before the address still belong to their own record: harmless text changes nothing. */
    @Test
    fun aRecordKeepsItsOwnOptionsAcrossHarmlessTextBetweenItAndItsAddress() {
        val parsed = parse(
            """
            #EXTM3U
            #EXTINF:-1,Agent
            #EXTVLCOPT:http-user-agent=own/2.0
            #EXTVLCOPT:http-referrer=http://own.example/
            (stream offline)
            #EXTGRP:Agents
            http://a.example/3.ts
            """.trimIndent()
        )
        assertEquals(1, parsed.entries.size)
        assertEquals("own/2.0", parsed.entries[0].userAgent)
        assertEquals("http://own.example/", parsed.entries[0].referer)
        assertEquals("Agents", parsed.entries[0].group)
    }

    /** A record with no options of its own stays clean after one that had them. */
    @Test
    fun aRecordAfterOneWithOptionsStaysCleanWhenItHasNoneOfItsOwn() {
        val parsed = parse(
            """
            #EXTM3U
            #EXTINF:-1,Agent
            #EXTVLCOPT:http-user-agent=own/2.0
            http://a.example/3.ts
            #EXTINF:-1,Plain
            http://a.example/4.ts
            """.trimIndent()
        )
        assertEquals(2, parsed.entries.size)
        assertEquals("own/2.0", parsed.entries[0].userAgent)
        assertEquals(null, parsed.entries[1].userAgent)
        assertEquals(null, parsed.entries[1].referer)
    }

    @Test
    fun everyKindOfStreamAddressIsAChannel() {
        val addresses = listOf(
            "http://a.example/1.ts",
            "HTTPS://a.example/2.m3u8",
            "rtmp://a.example/live/3 live=1",
            "rtsp://a.example:554/4",
            "udp://@239.0.0.1:1234",
            "rtp://239.0.0.2:5000",
            "srt://a.example:9000",
            "file:///sdcard/Movies/5.ts",
            "file:/sdcard/Movies/6.ts",
            "content://com.example.files/7",
            "/storage/emulated/0/8.ts"
        )
        val parsed = parse("#EXTM3U\n" + addresses.joinToString("\n") { "#EXTINF:-1,$it\n$it" })
        assertEquals(addresses, parsed.entries.map { it.url })
        assertEquals(0, parsed.notAddresses)
    }

    @Test
    fun aProviderNumberThatIsNoneOrNonsenseIsNotAChannelNumber() {
        // 0 and negatives are the provider's "none" (MTV-017); blanks and text are no number at all.
        for (no in listOf("-1", "0", "-100", "", "1e2", "one")) {
            val parsed = parse("#EXTM3U\n#EXTINF:-1 tvg-chno=\"$no\",One\nhttp://a.example/1.ts")
            assertEquals("One", parsed.entries[0].name)
            assertEquals(null, parsed.entries[0].tvgChno)
        }
        val parsed = parse(
            """
            #EXTM3U
            #EXTINF:-1 tvg-chno="5",Five
            http://a.example/1.ts
            #EXTINF:-1 tvg-chno="+5 ",SignedFive
            http://a.example/2.ts
            #EXTINF:-1 tvg-chno="2147483648",PastInt
            http://a.example/3.ts
            """.trimIndent()
        )
        assertEquals(5, parsed.entries[0].tvgChno)
        assertEquals(5, parsed.entries[1].tvgChno)
        assertEquals(null, parsed.entries[2].tvgChno)
    }

    @Test
    fun whatIsAndIsNotAStreamAddress() {
        for (yes in listOf("http://a", "a+b.c-d://x", "file:x", "content:x", "/x")) {
            assertTrue(yes, M3uParser.isStreamAddress(yes))
        }
        for (no in listOf("", "x", "<html>", "{}", "Error: x", "C:\\video.ts", "1http://a", "ht tp://a", "http:/a", "http://", ":x", "files:x")) {
            assertFalse(no, M3uParser.isStreamAddress(no))
        }
    }
}
