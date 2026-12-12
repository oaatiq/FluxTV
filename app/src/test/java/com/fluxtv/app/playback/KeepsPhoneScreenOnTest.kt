package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class KeepsPhoneScreenOnTest {

    @Test
    fun aChannelPlayingOrOnItsWayKeepsTheScreenOn() {
        for (phase in listOf(PlaybackPhase.PREPARING, PlaybackPhase.PLAYING, PlaybackPhase.BUFFERING, PlaybackPhase.RECOVERING)) {
            assertEquals(phase.name, true, keepsPhoneScreenOn(phase, paused = false))
        }
    }

    @Test
    fun nothingTunedOrAChannelNotOnLetsTheScreenGoOff() {
        assertEquals(false, keepsPhoneScreenOn(PlaybackPhase.IDLE, paused = false))
        assertEquals(false, keepsPhoneScreenOn(PlaybackPhase.FAILED, paused = false))
    }

    @Test
    fun aPauseLetsTheScreenGoOffWhateverThePhase() {
        for (phase in PlaybackPhase.entries) {
            assertEquals(phase.name, false, keepsPhoneScreenOn(phase, paused = true))
        }
    }
}
