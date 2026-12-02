package com.fluxtv.app.ui.library

import com.fluxtv.app.AppName
import com.fluxtv.app.data.xtream.LibraryProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogueHealingTest {

    @Test
    fun onlyWhatPassesByItselfIsTriedAgain() {
        assertTrue(LibraryModel.heals(LibraryProblem.UNREACHABLE))
        assertTrue(LibraryModel.heals(LibraryProblem.BUSY))
        assertFalse(LibraryModel.heals(LibraryProblem.REFUSED))
        assertFalse(LibraryModel.heals(LibraryProblem.NOT_OFFERED))
        assertFalse(LibraryModel.heals(LibraryProblem.NOT_FOUND))
    }

    @Test
    fun twoQuickUnseenTriesThenOneEveryHalfMinute() {
        assertEquals(listOf(2_000L, 5_000L, 30_000L, 30_000L, 30_000L), (1..5).map { LibraryModel.retryDelayMs(it) })
    }

    @Test
    fun theScreenSaysWhyAndThatNothingNeedsDoing() {
        val offline = LibraryModel.healingMessage(LibraryProblem.UNREACHABLE, offline = true)
        assertTrue(offline, offline.startsWith("No network connection."))
        for (problem in listOf(LibraryProblem.UNREACHABLE, LibraryProblem.BUSY)) {
            val message = LibraryModel.healingMessage(problem, offline = false)
            assertTrue(message, message.endsWith("$AppName keeps trying by itself."))
        }
        assertTrue(LibraryModel.healingMessage(LibraryProblem.BUSY, offline = false).contains("not answering"))
    }
}
