package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether a channel that stays buffering is waiting on the connection or has what it needs and does
 * not play, and what the history says of it.
 */
class StallReadingTest {

    @Test
    fun plentyLoadedAndNotPlayingIsNotTheConnection() {
        // As M24 Maroc was before its sound was put in step: its first picture, never any sound.
        val m24 = StallReading(waitedMs = 15_000, bufferedMs = 12_300, receivedBytes = 1_900_000, picturesShown = 1, soundBuffers = 0)
        assertTrue(m24.dataDoesNotPlay)
        assertEquals("12.3 s loaded, 1.9 MB in over the 15 s waited, 1 picture shown, no sound decoded", m24.describe())
    }

    @Test
    fun littleLoadedIsTheConnection() {
        val slow = StallReading(waitedMs = 8_000, bufferedMs = 400, receivedBytes = 35_000, picturesShown = 900, soundBuffers = 1_700)
        assertFalse(slow.dataDoesNotPlay)
        assertEquals("0.4 s loaded, 35 KB in over the 8 s waited, 900 pictures shown, sound decoded", slow.describe())
    }

    @Test
    fun theLineBetweenIsWhatThePlayerNeedsAfterAStall() {
        assertFalse(StallReading(8_000, PlayerFactory.BUFFER_AFTER_STALL_MS - 1L, 0, null, null).dataDoesNotPlay)
        assertTrue(StallReading(8_000, PlayerFactory.BUFFER_AFTER_STALL_MS.toLong(), 0, null, null).dataDoesNotPlay)
    }

    @Test
    fun decodersNotStartedAreSaid() {
        assertEquals(
            "0.0 s loaded, 0 bytes in over the 15 s waited, no picture decoder, no sound decoder",
            StallReading(15_000, 0, 0, null, null).describe()
        )
    }
}
