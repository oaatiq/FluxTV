package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private val numbered = UiState(channels = listOf(1, 10, 11, 100, 101, 25).map { channel(it, "Ch $it") })

    @Test
    fun aNumberNoLongerOneStartsWithIsDecidedAtOnce() {
        assertTrue(numbered.numberEntryDecided("25"))
        assertTrue(numbered.numberEntryDecided("11"))
        assertTrue(numbered.numberEntryDecided("100"))
        assertTrue(numbered.numberEntryDecided("101"))
    }

    @Test
    fun aNumberALongerOneStartsWithWaitsForMoreDigits() {
        assertFalse(numbered.numberEntryDecided("1"))
        assertFalse(numbered.numberEntryDecided("10"))
        // 2 is no channel yet 25 starts with it.
        assertFalse(numbered.numberEntryDecided("2"))
    }

    @Test
    fun aNumberNoChannelHasOrALeadingZeroWaits() {
        assertFalse(numbered.numberEntryDecided("3"))
        assertFalse(numbered.numberEntryDecided("250"))
        assertFalse(numbered.numberEntryDecided("0"))
        assertFalse(numbered.numberEntryDecided("025"))
        assertFalse(numbered.numberEntryDecided(""))
    }

    @Test
    fun numbersAreTheChannelsOwnNotTheirPlaceInTheList() {
        // Gaps: 3 and 4 do not exist, so nothing can follow "5"; "2" has no longer number after it.
        val state = UiState(channels = channels)
        assertTrue(state.numberEntryDecided("5"))
        assertTrue(state.numberEntryDecided("2"))
        assertFalse(state.numberEntryDecided("3"))
    }

    @Test
    fun withOnlyFavoritesShownAHiddenLongerNumberStillWaits() {
        // 10 is not a favorite, but number entry still reaches it, so "1" must wait for it.
        val state = numbered.copy(favorites = setOf("id1"), favoritesOnly = true)
        assertFalse(state.numberEntryDecided("1"))
        assertTrue(state.numberEntryDecided("25"))
    }

    @Test
    fun aNumberALongerOneFollowsWaitsPastItsOwnLastDigit() {
        // MTV-018: with 1234 and 12345 in the list, the fourth digit cannot commit the prefix any
        // more; it still waits, and the fifth — where no longer number can follow — tunes 12345.
        val state = UiState(channels = listOf(1234, 12345).map { channel(it, "Ch $it") })
        assertFalse(state.numberEntryDecided("1234"))
        assertTrue(state.numberEntryDecided("12345"))
    }

    @Test
    fun theWidestNumberTheAllocatorHandsOutIsStillTypedInFull() {
        // The entry cap and the allocator's cap are one policy (MTV-018): all six digits of 999999
        // reach the channel, a seventh is no longer number and no channel — not a shorter one.
        val state = UiState(channels = listOf(999_999, 99_999).map { channel(it, "Ch $it") })
        assertTrue(state.numberEntryDecided("999999"))
        assertTrue(state.channelNumbered(999_999)?.name == "Ch 999999")
        assertFalse(state.numberEntryDecided("9999990"))
    }
}
