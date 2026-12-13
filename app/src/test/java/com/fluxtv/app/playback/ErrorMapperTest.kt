package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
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

    /** No DataSpec: Android's Uri cannot be made in a unit test, and the mapper reads none. */
    @Suppress("UNCHECKED_CAST")
    private fun <T> none(): T = null as T

    /** A refusal as Media3 reports it, with the provider's status line and what it sent. */
    private fun refusal(status: Int, message: String?, body: String = ""): PlaybackException {
        val http = HttpDataSource.InvalidResponseCodeException(
            status, message, null, emptyMap(), none<DataSpec>(), body.toByteArray()
        )
        return PlaybackException("Source error", http, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
    }

    @Test
    fun aScreenLimitIsSaidOnlyWhenTheProviderSaysIt() {
        for ((message, body) in listOf(
            "Max Connections Reached" to "",
            "Forbidden" to "max_connections reached",
            null to "<html>Too many connections for this line</html>",
            "Connection limit reached" to "",
            "Forbidden" to "Maximum streams exceeded"
        )) {
            assertTrue("$message / $body", ErrorMapper.limitReported(refusal(403, message, body)))
        }
        // A refusal that names no limit, whatever its status: none is assumed.
        for ((status, message) in listOf(403 to "Forbidden", 401 to "Unauthorized", 429 to "Too Many Requests", 458 to null, 509 to null)) {
            assertFalse("$status $message", ErrorMapper.limitReported(refusal(status, message)))
            assertEquals(PlaybackProblem.REFUSED, ErrorMapper.map(refusal(status, message), hasNetwork = true).problem)
        }
        // No answer at all: nothing said.
        assertFalse(ErrorMapper.limitReported(PlaybackException("x", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)))
    }

    @Test
    fun aChannelTheProviderDoesNotHaveIsSaidAsGone() {
        for ((status, message) in listOf(404 to "Not Found", 410 to "Gone")) {
            val mapped = ErrorMapper.map(refusal(status, message), hasNetwork = true)
            assertEquals("$status", PlaybackProblem.GONE, mapped.problem)
            assertTrue(mapped.problem.notOn)
            assertEquals(ErrorKind.SOURCE, mapped.kind)
            assertTrue(mapped.answered)
        }
    }

    /**
     * Any other status says the channel is not on: the provider answered, and not with a refusal or
     * a missing channel. On 2026-12-13 a channel whose source was down got 409 Conflict (MiTV), and
     * 503 from the PC; a provider that sends 409 for "already in use" would be said wrongly, and
     * one such answer would show it.
     */
    @Test
    fun anyOtherStatusSaysTheChannelIsNotOn() {
        for ((status, message) in listOf(
            409 to "Conflict",
            500 to "Internal Server Error",
            502 to "Bad Gateway",
            503 to "Service Unavailable",
            504 to "Gateway Timeout",
            520 to null
        )) {
            val mapped = ErrorMapper.map(refusal(status, message), hasNetwork = true)
            assertEquals("$status", PlaybackProblem.UNAVAILABLE, mapped.problem)
            assertTrue(mapped.problem.notOn)
            assertEquals(ErrorKind.SOURCE, mapped.kind)
            assertEquals(ErrorMapper.CHANNEL_UNAVAILABLE, mapped.userMessage)
            assertTrue(mapped.recoverable)
            assertTrue(mapped.answered)
            // An answer proves the network, whatever Android says.
            assertEquals(PlaybackProblem.UNAVAILABLE, ErrorMapper.map(refusal(status, message), hasNetwork = false).problem)
        }
        assertEquals("ERROR_CODE_IO_BAD_HTTP_STATUS: HTTP 409 Conflict", ErrorMapper.map(refusal(409, "Conflict"), true).technical)
        assertEquals("ERROR_CODE_IO_BAD_HTTP_STATUS: HTTP 520", ErrorMapper.map(refusal(520, null), true).technical)
    }

    @Test
    fun aProtectedChannelOrAFormatThisDeviceCannotDecodeIsNotTriedAgain() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
        )) {
            val mapped = map(code)
            assertEquals(mapped.technical, PlaybackProblem.CANNOT_PLAY, mapped.problem)
            assertEquals(ErrorKind.DECODER, mapped.kind)
            assertFalse(mapped.recoverable)
            assertFalse(mapped.keepTrying)
        }
        val drm = allCodes.filter { it / 1000 == 6 }
        assertTrue("Media3 has DRM codes", drm.size >= 9)
        for (code in drm) {
            val mapped = map(code)
            assertEquals(mapped.technical, PlaybackProblem.CANNOT_PLAY, mapped.problem)
            assertEquals(ErrorKind.DRM, mapped.kind)
            assertFalse(mapped.recoverable)
            assertFalse(mapped.keepTrying)
            assertFalse(mapped.problem.healing)
        }
    }

    @Test
    fun theProvidersAnswerIsFoundDeeperInTheCauses() {
        val http = HttpDataSource.InvalidResponseCodeException(
            403, "Forbidden", null, emptyMap(), none<DataSpec>(), "Max connections reached".toByteArray()
        )
        val error = PlaybackException(
            "Source error",
            RuntimeException("outer", java.io.IOException("inner", http)),
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        )
        assertEquals(403, ErrorMapper.httpStatus(error))
        assertEquals(PlaybackProblem.REFUSED, ErrorMapper.map(error, hasNetwork = true).problem)
        assertTrue(ErrorMapper.limitReported(error))
        assertEquals("ERROR_CODE_IO_BAD_HTTP_STATUS: HTTP 403 Forbidden", ErrorMapper.technicalText(error))

        // A bad status with no answer to read: said as not on, not as a refusal it cannot show.
        val noAnswer = PlaybackException("Source error", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        assertEquals(null, ErrorMapper.httpStatus(noAnswer))
        assertEquals(PlaybackProblem.UNAVAILABLE, ErrorMapper.map(noAnswer, hasNetwork = true).problem)
    }

    @Test
    fun causesThatLoopAreReadOnce() {
        val a = RuntimeException("a")
        val b = RuntimeException("b")
        a.initCause(b)
        b.initCause(a)
        val error = PlaybackException("Source error", a, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        val mapped = ErrorMapper.map(error, hasNetwork = true)
        assertEquals(PlaybackProblem.CONNECTION, mapped.problem)
        assertEquals("ERROR_CODE_IO_UNSPECIFIED: RuntimeException: a", mapped.technical)
        assertEquals(null, ErrorMapper.httpStatus(error))
        assertFalse(ErrorMapper.limitReported(error))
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
