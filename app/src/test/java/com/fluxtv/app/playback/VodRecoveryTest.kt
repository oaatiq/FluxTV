package com.fluxtv.app.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VodRecoveryTest {

    @Test
    fun aLostConnectionIsTriedAgain() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT
        )) {
            assertTrue("$code", VodRecovery.recoversFrom(code, null))
        }
    }

    @Test
    fun aServerFailingForAMomentIsTriedAgain() {
        for (status in listOf(408, 500, 502, 503, 504, 520)) {
            assertTrue("HTTP $status", VodRecovery.recoversFrom(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
    }

    @Test
    fun aRefusalOrAMissingFilmIsSaidOnScreen() {
        // 509 is a refusal ("maximum connections reached"), though a 5xx: the load policy has asked again.
        for (status in listOf(401, 402, 403, 404, 410, 429, 458, 509)) {
            assertFalse("HTTP $status", VodRecovery.recoversFrom(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
    }

    @Test
    fun whatTheDeviceCannotPlayIsSaidOnScreen() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        )) {
            assertFalse("$code", VodRecovery.recoversFrom(code, null))
        }
    }

    @Test
    fun theTriesGrowThenRunOut() {
        val policy = VodRecovery.newPolicy()
        val delays = ArrayList<Long>()
        while (policy.canRetry(PlaybackProblem.CONNECTION)) delays.add(policy.nextDelayMs())
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 15_000L, 15_000L, 15_000L), delays)
        policy.reset()
        assertTrue(policy.canRetry(PlaybackProblem.CONNECTION))
    }

    @Test
    fun aFilmCutOffWellBeforeItsLengthEndedEarly() {
        val length = 6_000_000L // 1 h 40 min
        assertTrue(VodRecovery.endedEarly(positionMs = 2_400_000L, durationMs = length, previousEndMs = null))
        // Even in the credits: what is left is still there to watch.
        assertTrue(VodRecovery.endedEarly(positionMs = length - 120_000L, durationMs = length, previousEndMs = null))
    }

    @Test
    fun aFilmThatEndsAtItsLengthCameToItsEnd() {
        val length = 6_000_000L
        assertFalse(VodRecovery.endedEarly(positionMs = length, durationMs = length, previousEndMs = null))
        // A length a few seconds off, as a container often gives it.
        assertFalse(VodRecovery.endedEarly(positionMs = length - 4_000L, durationMs = length, previousEndMs = null))
    }

    @Test
    fun withoutALengthAnEndIsAnEnd() {
        assertFalse(VodRecovery.endedEarly(positionMs = 60_000L, durationMs = 0L, previousEndMs = null))
    }

    @Test
    fun endingAgainWhereItEndedBeforeIsItsEnd() {
        // A length worked out from the bitrate, longer than the file: started again once, then let be.
        val length = 6_000_000L
        assertFalse(VodRecovery.endedEarly(positionMs = 5_400_500L, durationMs = length, previousEndMs = 5_400_000L))
        // Further on than the last time: the connection was cut off again, after playing on.
        assertTrue(VodRecovery.endedEarly(positionMs = 5_700_000L, durationMs = length, previousEndMs = 5_400_000L))
    }
}
