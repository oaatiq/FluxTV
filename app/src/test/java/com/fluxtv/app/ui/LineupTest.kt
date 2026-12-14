package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class LineupTest {

    private fun channel(n: Int) = Channel(stableId = "id$n", number = n, name = "Channel $n", url = "http://example.test/$n")

    private val playlist = (1..2_000).map(::channel)

    @Test
    fun theFavoritesLineupIsWorkedOutOnceForTheSamePlaylistAndFavorites() {
        val favorites = setOf("id3", "id700")
        val state = UiState(channels = playlist, favorites = favorites, favoritesOnly = true)
        val first = state.lineup
        assertEquals(listOf("id3", "id700"), first.map { it.stableId })
        // The next state, after a step: the same lists, the same lineup, not filtered again.
        val next = state.copy(numberEntry = "7")
        assertSame(first, next.lineup)
    }

    @Test
    fun anotherPlaylistOrOtherFavoritesGiveTheirOwnLineup() {
        val favorites = setOf("id3")
        val state = UiState(channels = playlist, favorites = favorites, favoritesOnly = true)
        val first = state.lineup

        val more = state.copy(favorites = favorites + "id9")
        assertEquals(listOf("id3", "id9"), more.lineup.map { it.stableId })

        val refreshed = more.copy(channels = playlist.map { if (it.number == 9) it.copy(name = "Renamed") else it })
        assertEquals("Renamed", refreshed.lineup.last().name)
        assertNotSame(first, refreshed.lineup)
    }

    @Test
    fun withoutFavoritesOnlyOrWithNoneInThePlaylistItIsThePlaylist() {
        assertSame(playlist, UiState(channels = playlist, favorites = setOf("id3"), favoritesOnly = false).lineup)
        val none = UiState(channels = playlist, favorites = setOf("elsewhere"), favoritesOnly = true)
        assertSame(playlist, none.lineup)
        assertSame("kept too", playlist, none.copy(numberEntry = "1").lineup)
    }
}
