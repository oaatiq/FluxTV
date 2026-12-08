package com.fluxtv.app.data.m3u

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    // As iptv-org and most generated playlists start: the guide in x-tvg-url, a tvg-id on each channel.
    @Test
    fun theGuideIsReadFromXTvgUrlAndEachChannelKeepsItsTvgId() {
        val playlist = """
            #EXTM3U x-tvg-url="https://guide.example/ma.xml.gz"
            #EXTINF:-1 tvg-id="AlAoula.ma@SD" tvg-logo="https://logo.example/a.png" group-title="General",Al Aoula (480p)
            https://stream.example/aoula.m3u8
            #EXTINF:-1 tvg-id="" group-title="General",No Guide Id
            https://stream.example/other.m3u8
        """.trimIndent()
        val parsed = M3uParser.parse(playlist.reader().buffered())
        assertEquals(listOf("https://guide.example/ma.xml.gz"), parsed.guideUrls)
        assertEquals("AlAoula.ma@SD", parsed.entries[0].tvgId)
        assertNull(parsed.entries[1].tvgId)
    }

    @Test
    fun everyGuideTheHeaderNamesIsKeptOnceInOrder() {
        val playlist = """
            #EXTM3U url-tvg="https://a.example/1.xml, https://a.example/2.xml" X-TVG-URL="https://a.example/2.xml"
            #EXTINF:-1 tvg-id="one.fr",One
            http://s.example/1.ts
            #EXTM3U tvg-url="https://a.example/3.xml"
            #EXTINF:-1 tvg-id="two.fr",Two
            http://s.example/2.ts
        """.trimIndent()
        val parsed = M3uParser.parse(playlist.reader().buffered())
        assertEquals(
            listOf("https://a.example/1.xml", "https://a.example/2.xml", "https://a.example/3.xml"),
            parsed.guideUrls
        )
        assertEquals(listOf("one.fr", "two.fr"), parsed.entries.map { it.tvgId })
    }

    @Test
    fun aPlaylistWithoutAGuideNamesNone() {
        assertTrue(M3uParser.parse(getPhp.reader().buffered()).guideUrls.isEmpty())
    }

    @Test
    fun theHeadersTvgShiftMovesEveryChannelWithoutOneOfItsOwn() {
        val playlist = """
            #EXTM3U x-tvg-url="https://guide.example/g.xml" tvg-shift="+1"
            #EXTINF:-1 tvg-id="a.fr",A
            http://s.example/a.ts
            #EXTINF:-1 tvg-id="b.fr" tvg-shift="-2",B
            http://s.example/b.ts
        """.trimIndent()
        val parsed = M3uParser.parse(playlist.reader().buffered())
        assertEquals(listOf(60, -120), parsed.entries.map { it.guideShiftMin })
    }
}
