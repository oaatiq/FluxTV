package com.fluxtv.app.ui.easymode

import com.fluxtv.app.playback.PlaybackPhase
import com.fluxtv.app.playback.PlaybackStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the corner of the picture says, for as long as it lasts. */
class ConnectionNoticeTest {

    @Test
    fun aPictureWithoutItsSoundIsSaidWhileItPlays() {
        assertEquals(ConnectionNotice.NO_SOUND, PlaybackStatus(phase = PlaybackPhase.PLAYING, noSound = true).connectionNotice())
        // Not over a start or a stall, which say their own.
        assertEquals(null, PlaybackStatus(phase = PlaybackPhase.BUFFERING, noSound = true).connectionNotice())
        assertEquals(null, PlaybackStatus(phase = PlaybackPhase.PLAYING).connectionNotice())
    }

    @Test
    fun theConnectionComesFirst() {
        val playing = PlaybackStatus(phase = PlaybackPhase.PLAYING, noSound = true)
        assertEquals(ConnectionNotice.NO_NETWORK, playing.copy(networkLost = true, slowConnection = true).connectionNotice())
        assertEquals(ConnectionNotice.SLOW, playing.copy(slowConnection = true).connectionNotice())
    }
}
