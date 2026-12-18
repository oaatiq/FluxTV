package com.fluxtv.app.playback

import com.fluxtv.app.playback.BootTimeline.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BootStepsTest {

    private val timeline = BootTimeline()

    /** A whole cold start, with the wait for the video surface the longest. */
    private fun coldStart() {
        timeline.mark(Phase.PROCESS, 10_000)
        timeline.mark(Phase.APP_CREATE, 10_120)
        timeline.mark(Phase.APP_READY, 10_180)
        timeline.mark(Phase.ACTIVITY, 10_400)
        timeline.mark(Phase.FIRST_FRAME, 10_900)
        timeline.mark(Phase.SETTINGS, 10_950)
        timeline.mark(Phase.CACHE_READ, 11_300)
        timeline.mark(Phase.SORTED, 11_340)
        timeline.mark(Phase.START_CHANNEL, 11_360)
        timeline.mark(Phase.SURFACE, 12_100)
        timeline.mark(Phase.TUNE, 12_110)
        timeline.mark(Phase.HANDED_OVER, 12_150)
        timeline.mark(Phase.PICTURE, 13_000)
        timeline.mark(Phase.PLAYING, 13_050)
    }

    @Test
    fun eachPhaseIsTimedFromTheProcessStartInOrder() {
        coldStart()
        assertEquals(
            "Boot steps: process 0 ms · app 120 ms · app ready 180 ms · activity 400 ms · " +
                "first frame 900 ms · settings 950 ms · cache read 1300 ms · sorted 1340 ms · " +
                "start channel 1360 ms · surface 2100 ms · tune 2110 ms · handed over 2150 ms · " +
                "picture 3000 ms · playing 3050 ms · longest wait handed over → picture 850 ms",
            timeline.takeLine(needPicture = true)
        )
    }

    @Test
    fun theLongestWaitIsBetweenPhasesInTheOrderTheyHappened() {
        timeline.mark(Phase.PROCESS, 1_000)
        timeline.mark(Phase.ACTIVITY, 1_200)
        // The surface came before the playlist was read: the wait is from it, not from "sorted".
        timeline.mark(Phase.SURFACE, 1_300)
        timeline.mark(Phase.CACHE_READ, 4_300)
        timeline.mark(Phase.TUNE, 4_400)
        timeline.mark(Phase.PLAYING, 5_000)
        val line = timeline.takeLine(needPicture = false)!!
        assertTrue(line, line.endsWith(" · longest wait surface → cache read 3000 ms"))
    }

    @Test
    fun onlyTheFirstTimeAPhaseIsReachedCounts() {
        timeline.mark(Phase.PROCESS, 1_000)
        timeline.mark(Phase.TUNE, 2_000)
        timeline.mark(Phase.TUNE, 2_500)
        timeline.mark(Phase.PLAYING, 3_000)
        val line = timeline.takeLine(needPicture = false)!!
        assertTrue(line, " · tune 1000 ms · " in line)
    }

    @Test
    fun aPhaseNotReachedIsADash() {
        timeline.mark(Phase.PROCESS, 1_000)
        timeline.mark(Phase.TUNE, 2_000)
        timeline.mark(Phase.PLAYING, 3_000)
        val line = timeline.takeLine(needPicture = false)!!
        assertTrue(line, " · first frame — · " in line)
        assertTrue(line, " · picture — · " in line)
    }

    @Test
    fun noTimeIsNoTime() {
        timeline.mark(Phase.PROCESS, 0)
        timeline.mark(Phase.APP_CREATE, -5)
        timeline.mark(Phase.ACTIVITY, 1_000)
        timeline.mark(Phase.PLAYING, 1_500)
        val line = timeline.takeLine(needPicture = false)!!
        assertTrue(line, line.startsWith("Boot steps: process — · app — · app ready — · activity 0 ms"))
    }

    @Test
    fun withoutTheProcessStartTimesAreFromTheAppsStart() {
        timeline.mark(Phase.APP_CREATE, 5_000)
        timeline.mark(Phase.ACTIVITY, 5_300)
        timeline.mark(Phase.PLAYING, 7_000)
        val line = timeline.takeLine(needPicture = false)!!
        assertTrue(line, line.startsWith("Boot steps: process — · app 0 ms · app ready — · activity 300 ms"))
    }

    @Test
    fun nothingIsToldBeforeTheFirstChannelPlays() {
        timeline.mark(Phase.PROCESS, 1_000)
        timeline.mark(Phase.TUNE, 2_000)
        timeline.mark(Phase.PICTURE, 2_800)
        assertNull(timeline.takeLine(needPicture = true))
        assertNull(timeline.takeLine(needPicture = false))
        assertFalse(timeline.told)
    }

    @Test
    fun aChannelWithAPictureIsToldOnceItsPictureIsIn() {
        timeline.mark(Phase.PROCESS, 1_000)
        timeline.mark(Phase.TUNE, 2_000)
        timeline.mark(Phase.PLAYING, 2_900)
        assertNull("playing, but the picture is not in yet", timeline.takeLine(needPicture = true))
        timeline.mark(Phase.PICTURE, 3_100)
        assertNotNull(timeline.takeLine(needPicture = true))
    }

    @Test
    fun aChannelLeftBeforeItsPictureIsToldWithoutIt() {
        timeline.mark(Phase.PROCESS, 1_000)
        timeline.mark(Phase.TUNE, 2_000)
        timeline.mark(Phase.PLAYING, 2_900)
        val line = timeline.takeLine(needPicture = false)!!
        assertTrue(line, " · picture — · playing 1900 ms" in line)
    }

    @Test
    fun theStartIsToldOnceAndNothingIsMarkedAfter() {
        coldStart()
        val first = timeline.takeLine(needPicture = true)
        assertNotNull(first)
        assertTrue(timeline.told)
        assertNull("told once per process", timeline.takeLine(needPicture = true))
        timeline.mark(Phase.FIRST_FRAME, 10_500)
        assertEquals("a mark after it was told changes nothing", first, timeline.line())
    }

    @Test
    fun theLineHoldsNoAddress() {
        coldStart()
        val line = timeline.takeLine(needPicture = true)!!
        assertFalse(line, "://" in line)
        assertFalse(line, "http" in line)
    }
}
