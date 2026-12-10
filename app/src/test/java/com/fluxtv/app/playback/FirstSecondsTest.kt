package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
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
}
