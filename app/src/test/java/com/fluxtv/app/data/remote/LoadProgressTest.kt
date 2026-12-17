package com.fluxtv.app.data.remote

import com.fluxtv.app.data.m3u.M3uEntry
import com.fluxtv.app.data.m3u.M3uParser
import org.junit.Assert.assertEquals
import org.junit.Test

class LoadProgressTest {

    private var clockMs = 1_000L
    private val steps = ArrayList<LoadStep>()
    private val progress = LoadProgress({ steps += it }, intervalMs = 150, nowMs = { clockMs })

    @Test
    fun aNewStepIsPassedAtOnce() {
        progress.step(LoadStep.SigningIn)
        progress.step(LoadStep.Categories)
        progress.step(LoadStep.Channels(0))
        assertEquals(listOf(LoadStep.SigningIn, LoadStep.Categories, LoadStep.Channels(0)), steps)
    }

    @Test
    fun theCountIsPassedAtMostEveryInterval() {
        progress.channels(1) // the first is passed: nothing has been said yet
        for (n in 2..100) progress.channels(n) // all within the same moment
        clockMs += 149
        progress.channels(101)
        clockMs += 1
        progress.channels(102)
        assertEquals(listOf(LoadStep.Channels(1), LoadStep.Channels(102)), steps)
    }

    @Test
    fun aStepRestartsTheInterval() {
        progress.step(LoadStep.Channels(0))
        progress.channels(1)
        clockMs += 150
        progress.channels(2)
        assertEquals(listOf(LoadStep.Channels(0), LoadStep.Channels(2)), steps)
    }

    @Test
    fun theFilmsAndSeriesAfterTheChannelsAreSaidToBeSkipped() {
        val counter = LoadProgress({ steps += it }, intervalMs = 0).entryCounter { !it.url.contains("/movie/") }
        counter(entry("/live/1.ts"))
        counter(entry("/live/2.ts"))
        counter(entry("/movie/1.mp4"))
        counter(entry("/movie/2.mp4")) // said once, not for every film
        counter(entry("/live/3.ts")) // a channel among them still counts, under the same words
        assertEquals(
            listOf(LoadStep.Channels(1), LoadStep.Channels(2), LoadStep.SkippingFilms(2), LoadStep.SkippingFilms(3)),
            steps
        )
    }

    @Test
    fun theSkippingIsSaidAtOnceWhateverTheInterval() {
        val counter = progress.entryCounter { !it.url.contains("/movie/") }
        counter(entry("/live/1.ts"))
        counter(entry("/live/2.ts")) // within the interval: not passed
        counter(entry("/movie/1.mp4"))
        assertEquals(listOf(LoadStep.Channels(1), LoadStep.SkippingFilms(2)), steps)
    }

    @Test
    fun aPlaylistWithNothingToSkipOnlyCounts() {
        val counter = LoadProgress({ steps += it }, intervalMs = 0).entryCounter()
        repeat(3) { counter(entry("/movie/$it.mp4")) }
        assertEquals((1..3).map { LoadStep.Channels(it) }, steps)
    }

    private fun entry(path: String) = M3uEntry(path, "http://p.example$path")

    @Test
    fun noneTellsNobody() {
        LoadProgress.NONE.step(LoadStep.SigningIn)
        LoadProgress.NONE.channels(5)
        // Nothing to see, and nothing thrown.
    }

    @Test
    fun theParserHandsOverEachEntryAsItIsRead() {
        val playlist = """
            #EXTM3U
            #EXTINF:-1 group-title="News",One
            http://a.example/1.ts
            #EXTINF:-1,Two
            http://a.example/2.ts
            not a channel line, and no link either
            udp://@239.0.0.1:1234
        """.trimIndent()
        val seen = ArrayList<String>()
        val parsed = M3uParser.parse(playlist.reader().buffered()) { seen += it.name }
        assertEquals(parsed.entries.map { it.name }, seen)
        // A line that is no address is not an entry, and is not counted as one.
        assertEquals(listOf("One", "Two", "udp://@239.0.0.1:1234"), seen)
    }
}
