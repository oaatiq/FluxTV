package com.fluxtv.app.ui.easymode

import com.fluxtv.app.playback.NoSound
import com.fluxtv.app.playback.PlaybackPhase
import com.fluxtv.app.playback.PlaybackStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the corner of the picture says, for as long as it lasts. */
class ConnectionNoticeTest {

    @Test
    fun aPictureWithoutSoundIsSaidWithWhyWhileItPlays() {
        assertEquals(
            ConnectionNotice.NO_SOUND_TRACK,
            PlaybackStatus(phase = PlaybackPhase.PLAYING, noSound = NoSound.NO_TRACK).connectionNotice()
        )
        assertEquals(
            ConnectionNotice.SOUND_UNSUPPORTED,
            PlaybackStatus(phase = PlaybackPhase.PLAYING, noSound = NoSound.UNSUPPORTED).connectionNotice()
        )
        // Not over a start or a stall, which say their own.
        assertEquals(null, PlaybackStatus(phase = PlaybackPhase.BUFFERING, noSound = NoSound.UNSUPPORTED).connectionNotice())
        assertEquals(null, PlaybackStatus(phase = PlaybackPhase.PLAYING).connectionNotice())
    }

    @Test
    fun onlyTheConnectionsAreTheConnections() {
        // The channel list says those under its title, as why channels picked now may not start.
        assertEquals(
            listOf(ConnectionNotice.NO_NETWORK, ConnectionNotice.SLOW),
            ConnectionNotice.entries.filter { it.isConnection }
        )
    }

    @Test
    fun theConnectionComesFirst() {
        val playing = PlaybackStatus(phase = PlaybackPhase.PLAYING, noSound = NoSound.NO_TRACK)
        assertEquals(ConnectionNotice.NO_NETWORK, playing.copy(networkLost = true, slowConnection = true).connectionNotice())
        assertEquals(ConnectionNotice.SLOW, playing.copy(slowConnection = true).connectionNotice())
    }
}
