package com.fluxtv.app.data.m3u

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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
}
