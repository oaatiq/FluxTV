package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
