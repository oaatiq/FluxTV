package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which channel a number typed with the remote shows as it is typed, and tunes to with OK. */
class ChannelNumberedTest {

    private fun channel(number: Int, name: String) =
        Channel(stableId = "id$number", number = number, name = name, url = "http://example.test/$number.ts")

    // Numbers with a gap, as a refresh leaves them when the provider drops a channel.
    private val channels = listOf(channel(1, "Al Aoula"), channel(2, "2M Monde"), channel(5, "Medi 1 TV"))

    @Test
    fun aNumberLeadsToItsChannel() {
        val state = UiState(channels = channels)
        assertEquals("2M Monde", state.channelNumbered(2)?.name)
        assertEquals("Medi 1 TV", state.channelNumbered(5)?.name)
    }

    @Test
    fun aNumberNoChannelHasLeadsNowhere() {
        val state = UiState(channels = channels)
        assertNull(state.channelNumbered(3))
        assertNull(state.channelNumbered(0))
        assertNull(state.channelNumbered(55))
    }

    @Test
    fun withOnlyFavoritesShownAnotherChannelIsStillReachedByItsNumber() {
        val state = UiState(channels = channels, favorites = setOf("id1"), favoritesOnly = true)
        assertEquals("Al Aoula", state.channelNumbered(1)?.name)
        assertEquals("Medi 1 TV", state.channelNumbered(5)?.name)
    }
}
