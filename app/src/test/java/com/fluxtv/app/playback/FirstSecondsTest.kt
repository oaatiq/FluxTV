package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FirstSecondsTest {

    @Test
    fun anAnswerWithNothingAfterItIsSilent() {
        assertEquals(FirstSeconds.SILENT, FirstSeconds.of(answers = 1, bytes = 0))
        // A few packets, or a playlist, are not a channel.
        assertEquals(FirstSeconds.SILENT, FirstSeconds.of(answers = 2, bytes = 188L * 10))
    }

    @Test
    fun anythingWorthTheNameIsSending() {
        assertEquals(FirstSeconds.SENDING, FirstSeconds.of(answers = 1, bytes = FirstSeconds.SOMETHING_BYTES))
        assertEquals(FirstSeconds.SENDING, FirstSeconds.of(answers = 1, bytes = 2_000_000))
    }

    @Test
    fun noAnswerIsLeftToTheConnectionsOwnTimeouts() {
        assertEquals(FirstSeconds.NO_ANSWER, FirstSeconds.of(answers = 0, bytes = 0))
    }

    @Test
    fun aLittleThenNothingMoreHasStopped() {
        // A panel's last seconds of a channel whose source is down: one picture's worth, then nothing.
        assertEquals(FirstSeconds.STOPPED, FirstSeconds.of(answers = 1, bytes = 180_000, latestBytes = 0))
        assertEquals(
            FirstSeconds.STOPPED,
            FirstSeconds.of(answers = 1, bytes = 180_000, latestBytes = FirstSeconds.SOMETHING_BYTES - 1)
        )
    }

    @Test
    fun aStreamStillComingInIsSending() {
        assertEquals(
            FirstSeconds.SENDING,
            FirstSeconds.of(answers = 1, bytes = 2_000_000, latestBytes = FirstSeconds.SOMETHING_BYTES)
        )
        // Nothing at all is silent, however the latest seconds read.
        assertEquals(FirstSeconds.SILENT, FirstSeconds.of(answers = 1, bytes = 100, latestBytes = 0))
    }

    @Test
    fun aStreamThatStopsIsToldFromTheEndOfTheWindow() {
        val watch = FirstSecondsWatch(windowMs = 6_000, oneStream = true, answers = 0, bytes = 0)
        // Answered at once, and 180 KB in the first second, then nothing.
        assertNull(watch.look(1_000, answersNow = 1, bytesNow = 180_000))
        for (at in 2_000L..5_000L step 1_000L) assertNull(watch.look(at, answersNow = 1, bytesNow = 180_000))
        assertEquals(FirstSeconds.STOPPED, watch.look(6_000, answersNow = 1, bytesNow = 180_000))
    }

    @Test
    fun aStreamThatKeepsComingIsLeftToStart() {
        val watch = FirstSecondsWatch(windowMs = 6_000, oneStream = true, answers = 0, bytes = 0)
        // About 2 Mbit/s: a slow start, but one on its way.
        for (second in 1L..15L) assertNull(watch.look(second * 1_000, answersNow = 1, bytesNow = second * 250_000))
    }

    @Test
    fun aStopAfterTheWindowIsToldAsSoonAsItHasLastedLongEnough() {
        val watch = FirstSecondsWatch(windowMs = 6_000, oneStream = true, answers = 0, bytes = 0)
        // A late answer at 7 s, a little, then nothing: told 4 s after the last of it came in.
        for (at in 1_000L..6_000L step 1_000L) assertNull(watch.look(at, answersNow = 0, bytesNow = 0))
        assertNull(watch.look(7_000, answersNow = 1, bytesNow = 90_000))
        for (at in 8_000L..10_000L step 1_000L) assertNull(watch.look(at, answersNow = 1, bytesNow = 90_000))
        assertEquals(FirstSeconds.STOPPED, watch.look(11_000, answersNow = 1, bytesNow = 90_000))
    }

    @Test
    fun silenceIsJudgedOnceAtTheEndOfTheWindow() {
        val watch = FirstSecondsWatch(windowMs = 6_000, oneStream = true, answers = 0, bytes = 0)
        for (at in 1_000L..5_000L step 1_000L) assertNull(watch.look(at, answersNow = 1, bytesNow = 0))
        assertEquals(FirstSeconds.SILENT, watch.look(6_000, answersNow = 1, bytesNow = 0))

        // An answer that comes only after the window is given its own seconds, by the watchdog.
        val late = FirstSecondsWatch(windowMs = 6_000, oneStream = true, answers = 0, bytes = 0)
        for (at in 1_000L..6_000L step 1_000L) assertNull(late.look(at, answersNow = 0, bytesNow = 0))
        assertNull(late.look(7_000, answersNow = 1, bytesNow = 0))
    }

    @Test
    fun hlsIsNeverToldStopped() {
        // HLS comes in requests with pauses between them.
        val watch = FirstSecondsWatch(windowMs = 6_000, oneStream = false, answers = 0, bytes = 0)
        assertNull(watch.look(1_000, answersNow = 2, bytesNow = 180_000))
        for (at in 2_000L..15_000L step 1_000L) assertNull(watch.look(at, answersNow = 2, bytesNow = 180_000))
    }

    @Test
    fun whatCountsFromTheStartOfTheWatch() {
        // Counted by the player since it was made: only what came after this start is this start's.
        val watch = FirstSecondsWatch(windowMs = 6_000, oneStream = true, answers = 5, bytes = 40_000_000)
        for (at in 1_000L..5_000L step 1_000L) assertNull(watch.look(at, answersNow = 6, bytesNow = 40_000_000))
        assertEquals(FirstSeconds.SILENT, watch.look(6_000, answersNow = 6, bytesNow = 40_000_000))
    }

    @Test
    fun amountsReadAsTheHistoryWritesThem() {
        assertEquals("0 KB", dataAmount(0))
        assertEquals("175 KB", dataAmount(180_000))
        assertEquals("1023 KB", dataAmount(1024L * 1024L - 1))
        assertEquals("1.0 MB", dataAmount(1024L * 1024L))
        assertEquals("2.4 MB", dataAmount(2_500_000))
    }
}
