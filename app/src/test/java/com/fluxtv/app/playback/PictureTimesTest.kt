package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Test

/** MotionTV's Diagnostics: how long channels take to show their picture, and what is typical. */
class PictureTimesTest {

    @Test
    fun noneIsZero() {
        val times = PictureTimes()
        assertEquals(0, times.count)
        assertEquals(0L, times.typical)
    }

    @Test
    fun typicalIsTheMiddleOneNotTheAverage() {
        val times = PictureTimes()
        listOf(900L, 1_100L, 9_000L).forEach(times::add)
        // One channel slow to answer does not make the others look slow.
        assertEquals(1_100L, times.typical)
    }

    @Test
    fun anEvenCountTakesHalfWayBetweenTheMiddleTwo() {
        val times = PictureTimes()
        listOf(1_400L, 800L, 1_000L, 5_000L).forEach(times::add)
        assertEquals(1_200L, times.typical)
    }

    @Test
    fun onlyTheLastOnesAreKept() {
        val times = PictureTimes(kept = 3)
        listOf(10_000L, 10_000L, 1_000L, 1_200L, 1_100L).forEach(times::add)
        assertEquals(3, times.count)
        assertEquals(1_100L, times.typical)
    }
}
