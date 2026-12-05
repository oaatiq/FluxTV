package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.settings.SavedPlaylist
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Preferences → When MotionTV opens: the channel opened on, and what Settings says about it. */
class StartChannelTest {

    private fun channel(number: Int) =
        Channel(stableId = "id$number", number = number, name = "Channel $number", url = "http://example.test/$number.ts")

    // Numbers with a gap, as a refresh leaves them when the provider drops a channel.
    private val channels = listOf(channel(1), channel(2), channel(5), channel(7))

    @Test
    fun withNoChannelChosenTheLastOneWatchedOpens() {
        assertEquals("id5", startChannelOf(channels, lastId = "id5", chosenId = null)?.stableId)
    }

    @Test
    fun theChosenChannelOpensRatherThanTheLastOne() {
        assertEquals("id2", startChannelOf(channels, lastId = "id5", chosenId = "id2")?.stableId)
    }

    @Test
    fun aChosenChannelTheLineupHasNotLeavesTheLastOne() {
        // Gone from the playlist, or not a favorite with only favorites shown.
        assertEquals("id5", startChannelOf(channels, lastId = "id5", chosenId = "gone")?.stableId)
    }

    @Test
    fun withNeitherTheFirstChannelOpens() {
        assertEquals("id1", startChannelOf(channels, lastId = null, chosenId = null)?.stableId)
        assertEquals("id1", startChannelOf(channels, lastId = "gone", chosenId = "gone too")?.stableId)
    }

    @Test
    fun noChannelsOpenNothing() {
        assertNull(startChannelOf(emptyList(), lastId = "id5", chosenId = "id2"))
    }

    @Test
    fun settingsSaysWhereTheChosenChannelStands() {
        val favorites = channels.filter { it.number <= 2 }
        assertEquals(StartChannelState.LAST_CHANNEL, startChannelState(false, "id2", channels, channels))
        assertEquals(StartChannelState.NONE_CHOSEN, startChannelState(true, null, channels, channels))
        assertEquals(StartChannelState.CHOSEN, startChannelState(true, "id2", channels, favorites))
        assertEquals(StartChannelState.NOT_SHOWN, startChannelState(true, "id5", channels, favorites))
        assertEquals(StartChannelState.GONE, startChannelState(true, "gone", channels, channels))
    }

    @Test
    fun nothingIsSaidAgainstTheChosenChannelWhileTheChannelsLoad() {
        assertEquals(StartChannelState.CHOSEN, startChannelState(true, "id2", emptyList(), emptyList()))
    }

    @Test
    fun aChosenChannelStartsWithTheOneOnNow() {
        assertEquals("id7", firstChoiceOf(channels, currentId = "id7", lastId = "id5")?.stableId)
        // The one on now not among those shown: the last one watched, else the first.
        assertEquals("id5", firstChoiceOf(channels, currentId = "gone", lastId = "id5")?.stableId)
        assertEquals("id1", firstChoiceOf(channels, currentId = null, lastId = null)?.stableId)
        assertNull(firstChoiceOf(emptyList(), currentId = "id7", lastId = "id5"))
    }

    @Test
    fun aNumberTypedInTheListGoesToItsChannelOrTheNextOne() {
        assertEquals("id5", channelAtNumber(channels, "5")?.stableId)
        assertEquals("id5", channelAtNumber(channels, "3")?.stableId)
        assertEquals("id1", channelAtNumber(channels, "0")?.stableId)
        assertEquals("id7", channelAtNumber(channels, "70")?.stableId)
        assertNull(channelAtNumber(channels, ""))
        assertNull(channelAtNumber(emptyList(), "5"))
    }

    @Test
    fun playlistsSavedBeforeTheSettingReadWithNoChannelChosen() {
        val json = Json { ignoreUnknownKeys = true }
        val saved = """{"id":"p1","name":"Home","url":"http://example.test/list.m3u","lastChannelStableId":"id5"}"""
        val playlist = json.decodeFromString<SavedPlaylist>(saved)
        assertNull(playlist.startChannelStableId)
        assertEquals("id5", playlist.lastChannelStableId)
        val chosen = playlist.copy(startChannelStableId = "id2")
        assertEquals(chosen, json.decodeFromString<SavedPlaylist>(json.encodeToString(chosen)))
    }
}
