package com.fluxtv.app.ui.easymode

import org.junit.Assert.assertEquals
import org.junit.Test

/** The phone's Previous and Next category arrows: the list's order, stopping at its ends. */
class CategoryStepsTest {

    private val keys = listOf("favorites", "all", "Morocco", "France", "Sports")

    @Test
    fun theArrowsFollowTheListsOrder() {
        assertEquals("all" to "France", neighborKeys(keys, "Morocco"))
        assertEquals("Morocco" to "Sports", neighborKeys(keys, "France"))
    }

    @Test
    fun theArrowsStopAtTheEndsRatherThanGoRound() {
        assertEquals(null to "all", neighborKeys(keys, "favorites"))
        assertEquals("France" to null, neighborKeys(keys, "Sports"))
        assertEquals(null to null, neighborKeys(listOf("Morocco"), "Morocco"))
    }

    @Test
    fun aCategoryNotInTheListHasNoNeighbours() {
        assertEquals(null to null, neighborKeys(keys, "Gone"))
        assertEquals(null to null, neighborKeys(emptyList(), "Morocco"))
    }
}
