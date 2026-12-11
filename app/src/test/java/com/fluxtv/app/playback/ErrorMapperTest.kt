package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Who the screen blames for an error. Those of this TV, and those Media3 does not name, used to say
 * "This channel is not on right now. The provider is not sending it." and mark the channel not on.
 */
class ErrorMapperTest {

    private fun map(code: Int, hasNetwork: Boolean = true) =
        ErrorMapper.map(PlaybackException("test", null, code), hasNetwork)

    /** Every error code Media3 1.5.0 has for a player (the negative ones are a session's). */
    private val allCodes: List<Int> = PlaybackException::class.java.fields
        .filter { Modifier.isStatic(it.modifiers) && it.name.startsWith("ERROR_CODE_") && it.type == Int::class.javaPrimitiveType }
        .map { it.getInt(null) }
        .filter { it >= 1000 }

    @Test
    fun aSoundOutputThatWouldNotStartIsThisTvs() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED
        )) {
            val mapped = map(code)
            assertEquals(ErrorKind.SOUND_OUTPUT, mapped.kind)
            assertEquals(PlaybackProblem.SOUND_OUTPUT, mapped.problem)
            // One quiet retry (the controller's, as for a decoder), then the background tries.
            assertFalse(mapped.recoverable)
            assertTrue(mapped.keepTrying)
        }
    }

    @Test
    fun aDecoderAndroidTookBackIsTriedAgainLikeABusyOne() {
        val mapped = map(PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED)
        assertEquals(ErrorKind.DECODER, mapped.kind)
        assertEquals(PlaybackProblem.DECODER, mapped.problem)
        assertTrue(mapped.keepTrying)
    }

    @Test
    fun aDecoderThatFailedIsSaidAsTheSoundsOrThePictures() {
        fun renderer(mime: String, code: Int) = ErrorMapper.map(
            ExoPlaybackException.createForRenderer(
                RuntimeException("test"), "renderer", 1, Format.Builder().setSampleMimeType(mime).build(),
                C.FORMAT_HANDLED, false, code
            ),
            hasNetwork = true
        )
        for (code in listOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED
        )) {
            val sound = renderer(MimeTypes.AUDIO_AC3, code)
            assertEquals(PlaybackProblem.SOUND_DECODER, sound.problem)
            // Tried again as the picture's decoder is: once at once, then in the background.
            assertEquals(ErrorKind.DECODER, sound.kind)
            assertTrue(sound.keepTrying)
            assertEquals(PlaybackProblem.DECODER, renderer(MimeTypes.VIDEO_H264, code).problem)
        }
        // An error that names no renderer is not put on the sound.
        assertEquals(PlaybackProblem.DECODER, map(PlaybackException.ERROR_CODE_DECODING_FAILED).problem)
    }

    @Test
    fun anErrorMedia3DoesNotNameBlamesNoOne() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_UNSPECIFIED,
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
            PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED
        )) {
            val mapped = map(code)
            assertEquals(PlaybackProblem.OTHER, mapped.problem)
            assertEquals(ErrorMapper.NOT_PLAYING, mapped.userMessage)
            assertTrue(mapped.recoverable)
        }
    }

    @Test
    fun onlyTheProvidersAnswerOrItsStreamSaysTheChannelIsNotOn() {
        val providers = setOf(2, 3) // input and output (the provider's answer), parsing (its stream)
        for (code in allCodes) {
            val mapped = map(code)
            if (code / 1000 !in providers) {
                assertFalse("${mapped.technical} is not the provider's to answer for", mapped.problem.notOn)
            }
        }
        // And the 2000s that are this TV's own: no network, a connection that failed.
        assertFalse(map(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED).problem.notOn)
        assertFalse(map(PlaybackException.ERROR_CODE_IO_UNSPECIFIED).problem.notOn)
    }

    @Test
    fun aStreamThatWillNotReadIsStillTheProviders() {
        val mapped = map(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
        assertEquals(ErrorKind.SOURCE, mapped.kind)
        assertEquals(PlaybackProblem.UNAVAILABLE, mapped.problem)
    }

    @Test
    fun aConnectionThatFailsIsTheNetworksOrTheConnections() {
        val code = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        assertEquals(PlaybackProblem.NO_NETWORK, map(code, hasNetwork = false).problem)
        assertEquals(PlaybackProblem.CONNECTION, map(code, hasNetwork = true).problem)
        // A stream that answered proves the network, whatever Android says.
        assertEquals(PlaybackProblem.UNAVAILABLE, map(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, hasNetwork = false).problem)
    }

    @Test
    fun theHistoryNamesTheCode() {
        assertEquals("ERROR_CODE_AUDIO_TRACK_INIT_FAILED: test", map(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED).technical)
    }
}
