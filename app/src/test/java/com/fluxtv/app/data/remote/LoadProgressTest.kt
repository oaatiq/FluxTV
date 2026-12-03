package com.fluxtv.app.data.remote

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
            not a channel line but a link all the same
        """.trimIndent()
        val seen = ArrayList<String>()
        val parsed = M3uParser.parse(playlist.reader().buffered()) { seen += it.name }
        assertEquals(parsed.entries.map { it.name }, seen)
        assertEquals(3, seen.size)
    }
}
