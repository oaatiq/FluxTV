package com.fluxtv.app.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageTagsTest {
    @Test fun splitsTheLabelsProvidersUse() {
        assertEquals(TaggedName("MULTI", "Girls Incarcerated"), LanguageTags.split("|MULTI| Girls Incarcerated"))
        assertEquals(TaggedName("FR", "Chespirito : sans le vouloir - 4K"), LanguageTags.split("|FR| Chespirito : sans le vouloir - 4K"))
        assertEquals(TaggedName("AR-4K", "القدر"), LanguageTags.split("|AR-4K| القدر"))
        assertEquals(TaggedName("EN", "The Office"), LanguageTags.split("[EN] The Office"))
        assertEquals(TaggedName("AR", "TURKISH SERIES مسلسلات تركية"), LanguageTags.split("|AR| TURKISH SERIES مسلسلات تركية"))
        assertEquals(TaggedName("FR", "Lupin"), LanguageTags.split("  | FR |Lupin "))
    }

    @Test fun namesWithoutALabelStayWhole() {
        assertEquals(TaggedName(null, "RAMADANK SHOWS 2026"), LanguageTags.split("RAMADANK SHOWS 2026"))
        assertEquals(TaggedName(null, "Love | Death"), LanguageTags.split("Love | Death"))
        // Only a label, or signs where the label would be: nothing to take apart.
        assertEquals(TaggedName(null, "|FR|"), LanguageTags.split("|FR|"))
        assertEquals(TaggedName(null, "|2024| Best of"), LanguageTags.split("|2024| Best of"))
    }

    @Test fun theLanguageIsTheLabelsFirstWord() {
        assertEquals("AR", TaggedName("AR-4K", "x").language)
        assertEquals("MULTI", TaggedName("MULTI", "x").language)
        assertEquals("FR", TaggedName("fr", "x").language)
        assertNull(TaggedName("4K", "x").language)
        assertNull(TaggedName("HEVC", "x").language)
        assertNull(TaggedName(null, "x").language)
    }

    @Test fun badgesReadPlainly() {
        assertEquals("AR 4K", LanguageTags.badge("AR-4K"))
        assertEquals("MULTI", LanguageTags.badge("Multi"))
    }

    @Test fun hiddenLanguagesTakeTheirNamesWithThem() {
        val hidden = setOf("FR", "IT")
        assertTrue(LanguageTags.isHidden("|FR| The Crown", hidden))
        assertTrue(LanguageTags.isHidden("|IT| The Crown", hidden))
        assertFalse(LanguageTags.isHidden("|EN| The Crown", hidden))
        assertFalse(LanguageTags.isHidden("The Crown", hidden))
        assertFalse(LanguageTags.isHidden("|4K| The Crown", setOf("4K")))
        assertFalse(LanguageTags.isHidden("|FR| The Crown", emptySet()))
    }

    @Test fun languagesInAreCountedMostUsedFirst() {
        val names = listOf("|FR| SERIES", "|FR| HBO", "|EN| HBO", "|AR| SERIES", "|AR-4K| SHAHID", "|AR| ANIME", "RAMADANK SHOWS", "|4K| X")
        assertEquals(listOf("AR" to 3, "FR" to 2, "EN" to 1), LanguageTags.languagesIn(names))
    }
}
