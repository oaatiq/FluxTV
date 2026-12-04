package com.fluxtv.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeTitlesTest {
    private fun shown(title: String, series: String, number: Int) = EpisodeTitles.shown(title, series, number)

    @Test fun nameThatOnlyRepeatsSeriesAndNumbersLeavesNothing() {
        assertNull(shown("The CrownS01E01", "The Crown", 1))
        assertNull(shown("The Crown S01E01", "|MULTI| The Crown", 1))
        assertNull(shown("La Casa de Papel S02 E05", "La Casa de Papel", 5))
        assertNull(shown("Breaking Bad 1x03", "Breaking Bad", 3))
        assertNull(shown("Dark (2017) S01E01", "Dark", 1))
        assertNull(shown("|FR| Lupin - S01.E04", "|FR| Lupin (2021)", 4))
        assertNull(shown("Episode 4", "Anything", 4))
        assertNull(shown("Lupin", "Lupin", 2))
        // A file's name, seen on a real account.
        assertNull(shown("EN-Veliaht-Crown-Prince-2025-TR-S1E1", "|EN| Crown Prince", 1))
        assertNull(shown("the.crown.s01e03", "The Crown", 3))
    }

    @Test fun longerNamesKeepWhatTheyAdd() {
        assertEquals("Hyde Park Corner", shown("|EN| The Crown - S01E02 - Hyde Park Corner", "|MULTI| The Crown", 2))
        assertEquals("The Dundies", shown("The Office (US) - S02E01 - The Dundies", "The Office (US)", 1))
        assertEquals("Le Retour", shown("S01E07 - Le Retour", "Lupin", 7))
        assertEquals("Winter Is Coming", shown("E01 - Winter Is Coming", "Game of Thrones", 1))
        assertEquals("Ozymandias", shown("Breaking Bad - Season 5 Episode 14 - Ozymandias", "Breaking Bad", 14))
    }

    @Test fun realNamesAreLeftAlone() {
        assertEquals("Pilot", shown("Pilot", "Breaking Bad", 1))
        assertEquals("1984", shown("1984", "Some Series", 3))
        assertEquals(
            "Chapter One: The Vanishing of Will Byers",
            shown("Chapter One: The Vanishing of Will Byers", "Stranger Things", 1)
        )
        // Another episode's number in the name is not this one's: kept.
        assertEquals("Part E2", shown("Part E2", "Series", 1))
        // Joined words that are not the series' name: a title.
        assertEquals("Back-to-School", shown("Back-to-School", "Bluey", 4))
    }

    @Test fun unknownNumberStillDropsSeasonAndEpisode() {
        assertNull(shown("The Crown S01E00", "The Crown", 0))
    }
}
