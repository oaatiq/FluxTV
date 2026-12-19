package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryPolicyTest {

    /** The quick retries [problem] gets, and their pauses; [answered]: said with an HTTP status. */
    private fun pauses(problem: PlaybackProblem, answered: Boolean = false): List<Long> {
        val policy = RecoveryPolicy()
        val out = ArrayList<Long>()
        while (policy.canRetry(problem, answered)) out.add(policy.nextDelayMs())
        return out
    }

    @Test
    fun mostProblemsGetSixQuickRetriesWithGrowingPauses() {
        val expected = listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L)
        assertEquals(expected, pauses(PlaybackProblem.CONNECTION))
        assertEquals(expected, pauses(PlaybackProblem.REFUSED))
        assertEquals(expected, pauses(PlaybackProblem.UNAVAILABLE))
    }

    @Test
    fun aChannelTheProviderDoesNotHaveGetsTwo() {
        assertEquals(listOf(1_000L, 2_000L), pauses(PlaybackProblem.GONE))
    }

    @Test
    fun aChannelTheProviderCannotSendNowGetsTwo() {
        // HTTP 503 and the like: the screen says the channel is not on about 3 s after the tune.
        assertEquals(listOf(1_000L, 2_000L), pauses(PlaybackProblem.UNAVAILABLE, answered = true))
    }

    @Test
    fun aStreamThatCameAndDidNotPlayGetsTwo() {
        // Each try waits up to 15 s for it; the same stream a moment later is made the same way.
        assertEquals(listOf(1_000L, 2_000L), pauses(PlaybackProblem.STREAM))
        // What no one is known to be at fault for keeps all six.
        assertEquals(6, pauses(PlaybackProblem.OTHER).size)
    }

    @Test
    fun aRefusalKeepsAllSix() {
        // Another TV on the same subscription may only be letting go of its connection.
        assertEquals(6, pauses(PlaybackProblem.REFUSED, answered = true).size)
        assertEquals(6, pauses(PlaybackProblem.CONNECTION, answered = true).size)
    }

    @Test
    fun anAttemptMadeAtOnceCountsAndTheNextWaitsAsAfterAPause() {
        val policy = RecoveryPolicy()
        policy.countImmediate()
        assertEquals(1, policy.attempt)
        val rest = ArrayList<Long>()
        while (policy.canRetry(PlaybackProblem.CONNECTION)) rest.add(policy.nextDelayMs())
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 15_000L, 15_000L), rest)
    }

    @Test
    fun retriesSpentOnAnotherProblemCountForAMissingChannel() {
        val policy = RecoveryPolicy()
        repeat(3) { policy.nextDelayMs() }
        assertFalse(policy.canRetry(PlaybackProblem.GONE))
        assertTrue(policy.canRetry(PlaybackProblem.CONNECTION))
        policy.reset()
        assertTrue(policy.canRetry(PlaybackProblem.GONE))
    }

    @Test
    fun aHealingPhaseKeepsNoQuickRetriesWhicheverProblemFollows() {
        // Three 503s spend the answered budget; the background's first round then failing as a
        // refusal (403, a larger allowance) must not reopen quick retries (MTV-022).
        val policy = RecoveryPolicy()
        repeat(2) { policy.nextDelayMs() }
        assertFalse(policy.canRetry(PlaybackProblem.UNAVAILABLE, answered = true))
        policy.parkForHealing()
        assertFalse(policy.canRetry(PlaybackProblem.REFUSED))
        assertFalse(policy.canRetry(PlaybackProblem.REFUSED, answered = true))
        assertFalse(policy.canRetry(PlaybackProblem.CONNECTION))
        assertFalse(policy.canRetry(PlaybackProblem.CONNECTION, answered = true))
        assertFalse(policy.canRetry(PlaybackProblem.GONE))
        assertFalse(policy.canRetry(PlaybackProblem.STREAM))
        assertFalse(policy.canRetry(PlaybackProblem.UNAVAILABLE, answered = true))
        // Only a reset that means to restore the budget does: a new tune, Try again, the network
        // back, or playback stable again for a while.
        policy.reset()
        assertTrue(policy.canRetry(PlaybackProblem.REFUSED))
    }

    @Test
    fun aChannelABackgroundRoundBroughtBackGetsOneQuickRetryWhateverStopsIt() {
        for (problem in PlaybackProblem.entries) {
            val policy = RecoveryPolicy()
            policy.parkForHealing()
            policy.healed()
            assertTrue("$problem", policy.canRetry(problem, answered = true))
            assertEquals("a quick one", 1_000L, policy.nextDelayMs())
            assertFalse("and no more of them", policy.canRetry(problem, answered = true))
            // The next round that brings it back gives one again, not two.
            policy.parkForHealing()
            policy.healed()
            policy.nextDelayMs()
            assertFalse(policy.canRetry(problem))
        }
    }

    @Test
    fun theQuickRetryOfAChannelBroughtBackGoesWithTheRoundAndWithTheWholeBudget() {
        val policy = RecoveryPolicy()
        policy.parkForHealing()
        policy.healed()
        policy.parkForHealing()
        assertFalse("a round that fails has none", policy.canRetry(PlaybackProblem.CONNECTION))
        policy.healed()
        policy.reset()
        val pauses = ArrayList<Long>()
        while (policy.canRetry(PlaybackProblem.CONNECTION)) pauses.add(policy.nextDelayMs())
        assertEquals("steady again: the six, and not one more", listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L), pauses)
    }
}
