package com.fluxtv.app.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    /** An HLS channel's playlists answered, its first piece of video still on its way. */
    @Test
    fun aRequestStillHeldIsAWaitForItsAnswerNotSilence() {
        assertEquals(FirstSeconds.NO_ANSWER, FirstSeconds.of(answers = 2, bytes = 1_400, awaiting = true))
        assertEquals(FirstSeconds.NO_ANSWER, FirstSeconds.of(answers = 1, bytes = 0, awaiting = true))
        // Nothing held: the same answers are silence.
        assertEquals(FirstSeconds.SILENT, FirstSeconds.of(answers = 2, bytes = 1_400, awaiting = false))
        // What came is the channel on its way, whatever is still held.
        assertEquals(FirstSeconds.SENDING, FirstSeconds.of(answers = 2, bytes = 900_000, awaiting = true))
    }

    /** A panel whose channel's source is down said yes and sent nothing: nothing for a format to fit. */
    @Test
    fun anAnswerWithNothingInItIsNotAFormatToTryAnotherWay() {
        val unrecognised = PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        assertTrue(FirstSeconds.answeredWithNothing(unrecognised, answers = 1, bytes = 0))
        // Media3 asked again by itself before it gave up: still nothing.
        assertTrue(FirstSeconds.answeredWithNothing(unrecognised, answers = 2, bytes = 0))
        // Opened as HLS, the same empty answer is no playlist.
        assertTrue(FirstSeconds.answeredWithNothing(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, answers = 1, bytes = 0))
        assertTrue(FirstSeconds.answeredWithNothing(PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED, answers = 1, bytes = 0))
    }

    @Test
    fun aFewBytesNoFormatFitsMayBeAPlaylistStill() {
        // An HLS playlist at an address that does not say so: the try as HLS is still wanted.
        assertFalse(FirstSeconds.answeredWithNothing(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, answers = 1, bytes = 412))
        assertFalse(FirstSeconds.answeredWithNothing(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, answers = 1, bytes = 1))
    }

    @Test
    fun withoutAnAnswerOrWithAnotherErrorItIsNot() {
        // No answer at all is a connection's matter, not the provider's word.
        assertFalse(FirstSeconds.answeredWithNothing(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, answers = 0, bytes = 0))
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_UNSPECIFIED
        )) {
            assertFalse("code $code", FirstSeconds.answeredWithNothing(code, answers = 1, bytes = 0))
        }
    }
}
