package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where Previous and Next go, which MotionTV's buttons name before they are pressed. */
class ChannelStepsTest {

    private fun channel(number: Int) =
        Channel(stableId = "id$number", number = number, name = "Channel $number", url = "http://example.test/$number.ts")

    // Numbers with a gap, as a refresh leaves them when the provider drops a channel.
    private val lineup = listOf(channel(1), channel(2), channel(5), channel(7))

    @Test
    fun nextAndPreviousAreTheNeighbours() {
        assertEquals("id5", stepFrom(lineup, "id2", 1)?.stableId)
        assertEquals("id1", stepFrom(lineup, "id2", -1)?.stableId)
    }

    @Test
    fun theyGoRoundAtEitherEnd() {
        assertEquals("id1", stepFrom(lineup, "id7", 1)?.stableId)
        assertEquals("id7", stepFrom(lineup, "id1", -1)?.stableId)
    }

    @Test
    fun aChannelNotInTheLineupStepsToTheFirst() {
        // None playing yet, or one that is not a favorite while only favorites are shown.
        assertEquals("id1", stepFrom(lineup, null, 1)?.stableId)
        assertEquals("id1", stepFrom(lineup, "gone", -1)?.stableId)
    }

    @Test
    fun aSingleChannelStepsToItself() {
        assertEquals("id2", stepFrom(listOf(channel(2)), "id2", 1)?.stableId)
    }

    @Test
    fun noChannelsGoNowhere() {
        assertNull(stepFrom(emptyList(), "id2", 1))
    }

    // ---- a channel key held down (HeldZapPace) ----

    /** The times of the steps a key held [holdMs] makes, its repeats coming every [repeatMs]. */
    private fun heldSteps(holdMs: Long, repeatMs: Long): List<Long> {
        val pace = HeldZapPace()
        pace.pressed(0L)
        val steps = ArrayList<Long>()
        var t = repeatMs
        while (t <= holdMs) {
            if (pace.repeat(t)) steps += t
            t += repeatMs
        }
        return steps
    }

    @Test
    fun aKeyHeldUnderTwoSecondsStepsNoFurther() {
        assertEquals(emptyList<Long>(), heldSteps(1_990L, 33L))
    }

    @Test
    fun heldOnItStepsTwiceASecondThenFiveThenTen() {
        val steps = heldSteps(10_000L, 33L)
        // Half a second apart from 2 s, a fifth from 4 s, a tenth from 6 s, within a repeat.
        assertEquals(4, steps.count { it < 4_000L })
        assertTrue(steps.count { it in 4_000L until 6_000L } in 9..11)
        assertTrue(steps.count { it in 6_000L..10_000L } in 38..42)
        assertTrue(steps.first() in 2_000L..2_033L)
    }

    @Test
    fun theSameHoldStepsAsFastWhateverTheRemotesRepeats() {
        val quick = heldSteps(10_000L, 25L).size
        val usual = heldSteps(10_000L, 50L).size
        assertTrue("$quick and $usual", kotlin.math.abs(quick - usual) <= 2)
        assertTrue(usual in 52..56)
    }

    @Test
    fun aSlowRemoteGetsOneStepPerRepeatAtMost() {
        // An IR remote repeating every 108 ms: at the fastest pace every repeat steps, never two.
        val steps = heldSteps(10_000L, 108L)
        val gaps = steps.zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { it >= 108L })
        assertTrue(steps.count { it >= 6_000L } >= 36)
    }

    @Test
    fun aLateRepeatDoesNotBringABurstAfterIt() {
        val pace = HeldZapPace()
        pace.pressed(0L)
        var t = 0L
        while (t < 6_500L) { t += 33L; pace.repeat(t) }
        // The screen held back the repeats for half a second (HeldArrowGate drops them).
        t += 500L
        assertTrue(pace.repeat(t))
        // The ones after it keep at least half a step apart, not one to each repeat.
        assertFalse(pace.repeat(t + 33L))
    }

    @Test
    fun theBannerLeavesOutNowAndNextFromFourSeconds() {
        val pace = HeldZapPace()
        pace.pressed(1_000L)
        assertFalse(pace.fast(4_999L))
        assertTrue(pace.fast(5_000L))
    }
}
