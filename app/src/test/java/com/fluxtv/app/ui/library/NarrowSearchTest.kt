package com.fluxtv.app.ui.library

import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.XtreamLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NarrowSearchTest {

    private fun film(name: String) = LibraryItem(LibraryKind.MOVIES, name, name, null, null, null, null, "mp4", 0)

    private val starFilms = listOf(film("Star Wars"), film("Lone Star"), film("Star Wars: Épisode II"), film("Stardust"))
    private val star = CompleteSearch(LibraryKind.MOVIES, XtreamLibrary.searchKey("star"), starFilms)

    private fun names(items: List<LibraryItem>?) = items?.map { it.name }

    @Test
    fun moreOfTheSameWordsAreLookedForInWhatWasFound() {
        assertEquals(
            listOf("Star Wars", "Star Wars: Épisode II"),
            names(LibraryModel.narrowSearch(star, LibraryKind.MOVIES, XtreamLibrary.searchKey("Star W")))
        )
        // Ignoring case and accents, as the provider's catalogue is searched.
        assertEquals(
            listOf("Star Wars: Épisode II"),
            names(LibraryModel.narrowSearch(star, LibraryKind.MOVIES, XtreamLibrary.searchKey("STAR WARS: EPISODE")))
        )
        assertEquals(emptyList<String>(), names(LibraryModel.narrowSearch(star, LibraryKind.MOVIES, XtreamLibrary.searchKey("stargate"))))
    }

    @Test
    fun otherWordsAskTheProvider() {
        // Fewer letters, or others: what they find need not be among what was found.
        assertNull(LibraryModel.narrowSearch(star, LibraryKind.MOVIES, XtreamLibrary.searchKey("sta")))
        assertNull(LibraryModel.narrowSearch(star, LibraryKind.MOVIES, XtreamLibrary.searchKey("moon")))
        // Series are another catalogue.
        assertNull(LibraryModel.narrowSearch(star, LibraryKind.SERIES, XtreamLibrary.searchKey("star wars")))
        assertNull(LibraryModel.narrowSearch(null, LibraryKind.MOVIES, XtreamLibrary.searchKey("star wars")))
    }
}
