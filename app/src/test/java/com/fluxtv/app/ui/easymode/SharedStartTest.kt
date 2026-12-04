package com.fluxtv.app.ui.easymode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which names a category's channel list shows, without the start they share with its heading. */
class SharedStartTest {

    @Test
    fun theCategorysNameGoesAndWhatTellsTheChannelsApartStays() {
        val names = listOf("|FR| DISNEYPLUS EVENTS 01", "|FR| DISNEYPLUS EVENTS 02", "|FR| DISNEYPLUS EVENTS 10")
        assertEquals(listOf("01", "02", "10"), withoutSharedStart(names, "FR| DISNEYPLUS EVENTS"))
    }

    @Test
    fun anEventsNameAfterTheNumberStays() {
        val names = listOf("|FR| DISNEYPLUS EVENTS 01 : NBA Lakers - Celtics", "|FR| DISNEYPLUS EVENTS 02")
        assertEquals(listOf("01 : NBA Lakers - Celtics", "02"), withoutSharedStart(names, "FR| DISNEYPLUS EVENTS"))
    }

    @Test
    fun aWordIsNeverCutInTwo() {
        // "BEIN SPORTS 1" is how "1 HD" and "10 HD" start alike: the cut goes back to the space.
        val names = listOf("AR: BEIN SPORTS 1 HD", "AR: BEIN SPORTS 10 HD", "AR: BEIN SPORTS 2 HD")
        assertEquals(listOf("1 HD", "10 HD", "2 HD"), withoutSharedStart(names, "ARAB| BEIN SPORTS"))
    }

    @Test
    fun onlyThePartTheHeadingSaysGoes() {
        val names = listOf("FR| BEIN SPORTS 1", "FR| BEIN SPORTS 2", "FR| CANAL+ SPORT")
        assertEquals(listOf("BEIN SPORTS 1", "BEIN SPORTS 2", "CANAL+ SPORT"), withoutSharedStart(names, "FR| SPORTS"))
        val bein = listOf("FR| BEIN SPORTS 1", "FR| BEIN SPORTS 2")
        assertEquals(listOf("BEIN SPORTS 1", "BEIN SPORTS 2"), withoutSharedStart(bein, "FR| SPORTS"))
    }

    @Test
    fun aStartTheHeadingDoesNotSayStays() {
        val names = listOf("TF1 HD", "TF1 Séries Films")
        assertSame(names, withoutSharedStart(names, "FR| TNT"))
    }

    @Test
    fun accentsAndCaseDoNotMatter() {
        val names = listOf("Séries 1", "Séries 2")
        assertEquals(listOf("1", "2"), withoutSharedStart(names, "FR| SERIES"))
    }

    @Test
    fun noNameIsLeftEmpty() {
        val names = listOf("FR| SPORTS", "FR| SPORTS HD")
        assertEquals(listOf("SPORTS", "SPORTS HD"), withoutSharedStart(names, "FR| SPORTS"))
        // Each name loses as much as leaves it something to read: "EVENTS" stays where only "|" follows.
        val signs = listOf("FR| EVENTS |", "FR| EVENTS 2")
        assertEquals(listOf("EVENTS |", "2"), withoutSharedStart(signs, "FR| EVENTS"))
    }

    private val events = (1..16).map { "|FR| DISNEYPLUS EVENTS %02d".format(it) }
    private val numbers = (1..16).map { "%02d".format(it) }

    @Test
    fun aTitleAtTheTopDoesNotKeepTheOtherNamesWhole() {
        val names = listOf("##### DISNEYPLUS EVENTS #####") + events
        assertEquals(listOf("##### DISNEYPLUS EVENTS #####") + numbers, withoutSharedStart(names, "FR| DISNEYPLUS EVENTS"))
    }

    @Test
    fun oneNameWrittenOtherwiseLosesTheSameStart() {
        val heading = "FR| DISNEYPLUS EVENTS"
        for (odd in listOf("FR| DISNEYPLUS EVENTS 16", "|FR| DisneyPlus Events 16", "|FR|  DISNEYPLUS EVENTS 16", "|FR|DISNEYPLUS EVENTS 16")) {
            assertEquals(odd, numbers, withoutSharedStart(events.dropLast(1) + odd, heading))
        }
    }

    @Test
    fun aNameThatIsTheCategorysOwnShowsWhatItCan() {
        val names = events + "|FR| DISNEYPLUS EVENTS"
        assertEquals(numbers + "EVENTS", withoutSharedStart(names, "FR| DISNEYPLUS EVENTS"))
    }

    @Test
    fun aStartOnlyAFewNamesShareStays() {
        val names = listOf("FR| BEIN SPORTS 1", "FR| BEIN SPORTS 2", "BEIN SPORTS 3", "RMC SPORT 1", "RMC SPORT 2")
        assertSame(names, withoutSharedStart(names, "FR| BEIN SPORTS"))
    }

    @Test
    fun withoutAHeadingOrASecondNameNothingGoes() {
        val names = listOf("|FR| DISNEYPLUS EVENTS 01", "|FR| DISNEYPLUS EVENTS 02")
        assertSame(names, withoutSharedStart(names, null))
        assertSame(names, withoutSharedStart(names, " "))
        val one = listOf("|FR| DISNEYPLUS EVENTS 01")
        assertSame(one, withoutSharedStart(one, "FR| DISNEYPLUS EVENTS"))
    }

    @Test
    fun namesThatShareNothingStay() {
        val names = listOf("2M Monde", "Al Aoula", "Medi 1 TV")
        assertSame(names, withoutSharedStart(names, "Maroc"))
    }

    @Test
    fun aBrandThatBeginsAWordOfTheHeadingStays() {
        // "CINE" begins "CINEMA", but only a code of two or three letters stands for a word.
        val names = listOf("FR| CINE+ PREMIER HD", "FR| CINE+ FRISSON HD", "FR| CINE+ EMOTION", "FR| OCS MAX")
        assertEquals(listOf("CINE+ PREMIER HD", "CINE+ FRISSON HD", "CINE+ EMOTION", "OCS MAX"), withoutSharedStart(names, "FR| CINEMA"))
        val codes = listOf("MA| 2M", "MA| AL AOULA", "ESP: LA 1")
        assertEquals(listOf("2M", "AL AOULA", "ESP: LA 1"), withoutSharedStart(codes, "MAROC"))
        assertEquals(listOf("LA 1", "LA 2"), withoutSharedStart(listOf("ESP: LA 1", "ESP: LA 2"), "ESPANA"))
    }

    @Test
    fun aBrandFollowedByASignIsKeptWhole() {
        // "CANAL" is followed by "+", not by a space: the cut is after "CANAL+".
        val names = listOf("CANAL+ CINEMA", "CANAL+ SPORT")
        assertEquals(listOf("CINEMA", "SPORT"), withoutSharedStart(names, "FR| CANAL+"))
    }
    @Test
    fun aCountrysCodeGoesUnderItsName() {
        // "MA" is Morocco's code, though "MOROCCO" does not begin with it.
        val names = listOf("|MA| POP CHOUMICHA", "|MA| POP QURAAN MAHIR AL MUAIQLY", "|MA| POP QURAAN SAAD AL GHAMDI")
        assertEquals(
            listOf("POP CHOUMICHA", "POP QURAAN MAHIR AL MUAIQLY", "POP QURAAN SAAD AL GHAMDI"),
            withoutSharedStart(names, "ARAB| MOROCCO المغرب")
        )
        assertEquals(listOf("2M", "AL AOULA"), withoutSharedStart(listOf("MAR: 2M", "MAR: AL AOULA"), "Maroc"))
        assertEquals(listOf("ARD", "ZDF"), withoutSharedStart(listOf("DE| ARD", "DE| ZDF"), "ALLEMAGNE"))
        assertEquals(listOf("ARD", "ZDF"), withoutSharedStart(listOf("DE| ARD", "DE| ZDF"), "GERMAN"))
    }

    @Test
    fun aCodeTheHeadingDoesNotNameStays() {
        val names = listOf("|MA| 2M", "|MA| AL AOULA")
        assertSame(names, withoutSharedStart(names, "ARAB| EGYPT مصر"))
        assertTrue(codeSaid("ma", listOf("arab", "morocco")))
        assertFalse(codeSaid("eg", listOf("arab", "morocco")))
        assertFalse(codeSaid("pop", listOf("arab", "morocco")))
    }
}
