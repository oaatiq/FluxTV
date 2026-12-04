package com.fluxtv.app.ui.easymode

import com.fluxtv.app.data.xtream.TaggedName
import org.junit.Assert.assertEquals
import org.junit.Test

/** How channels' and categories' names are shown: the provider's label on a badge, capitals tidied. */
class ShownNamesTest {

    @Test
    fun theProvidersLabelsAreFound() {
        assertEquals(TaggedName("MA", "POP CHOUMICHA"), ProviderTag.split("|MA| POP CHOUMICHA"))
        assertEquals(TaggedName("ARAB", "ROTANA روتانا"), ProviderTag.split("ARAB| ROTANA روتانا"))
        assertEquals(TaggedName("FR", "TF1"), ProviderTag.split("FR| TF1"))
        assertEquals(TaggedName("AR", "BEIN SPORTS 1 HD"), ProviderTag.split("AR: BEIN SPORTS 1 HD"))
        assertEquals(TaggedName("AR-4K", "القدر"), ProviderTag.split("|AR-4K| القدر"))
        assertEquals(TaggedName("EN", "BBC One"), ProviderTag.split("[EN] BBC One"))
    }

    @Test
    fun aNameThatOnlyLooksLabelledStaysWhole() {
        assertEquals(TaggedName(null, "Love | Death"), ProviderTag.split("Love | Death"))
        assertEquals(TaggedName(null, "SPORTS | EVENTS"), ProviderTag.split("SPORTS | EVENTS"))
        assertEquals(TaggedName(null, "TF1: 20H"), ProviderTag.split("TF1: 20H"))
        assertEquals(TaggedName(null, "FR|"), ProviderTag.split("FR|"))
        assertEquals(TaggedName(null, "2M Monde"), ProviderTag.split("2M Monde"))
    }

    @Test
    fun theLabelIsABadgeUnlessTheHeadingSaysIt() {
        val all = NameShower(heading = null, tidy = false)
        assertEquals(ShownName("MA", "POP CHOUMICHA"), all.show("|MA| POP CHOUMICHA"))
        assertEquals(ShownName(null, "2M Monde"), all.show("2M Monde"))
        val morocco = NameShower(heading = "ARAB| MOROCCO المغرب", tidy = false)
        assertEquals(ShownName(null, "POP CHOUMICHA"), morocco.show("|MA| POP CHOUMICHA"))
        assertEquals(ShownName(null, "ROTANA"), morocco.show("ARAB| ROTANA"))
        assertEquals(ShownName("FR", "TV5"), morocco.show("FR| TV5"))
        // What the heading does not say about the label stays on the badge.
        assertEquals(ShownName("4K", "القدر"), NameShower("AR| SERIES", tidy = false).show("|AR-4K| القدر"))
    }

    @Test
    fun namesInCapitalsReadInOrdinaryOnes() {
        assertEquals("Pop Masrahiyat Telemaroc", tidyCapitals("POP MASRAHIYAT TELEMAROC"))
        assertEquals("Pop Quraan Mahir Al Muaiqly", tidyCapitals("POP QURAAN MAHIR AL MUAIQLY"))
        assertEquals("Rotana روتانا", tidyCapitals("ROTANA روتانا"))
        assertEquals("Morocco المغرب", tidyCapitals("MOROCCO المغرب"))
        assertEquals("Séries Films", tidyCapitals("SÉRIES FILMS"))
        assertEquals("L'Equipe", tidyCapitals("L'EQUIPE"))
        assertEquals("Al-Aoula Inter", tidyCapitals("AL-AOULA INTER"))
    }

    @Test
    fun initialsCodesAndBrandsKeepTheirCapitals() {
        assertEquals("MBC Drama HD", tidyCapitals("MBC DRAMA HD"))
        assertEquals("beIN Sports 1 FHD", tidyCapitals("BEIN SPORTS 1 FHD"))
        assertEquals("TF1 Séries Films", tidyCapitals("TF1 SÉRIES FILMS"))
        assertEquals("HBO Max Family USA", tidyCapitals("HBO MAX FAMILY USA"))
        assertEquals("Canal+ Sport 4K", tidyCapitals("CANAL+ SPORT 4K"))
        assertEquals("2M Monde", tidyCapitals("2M MONDE"))
    }

    @Test
    fun namesTheProviderWroteInCapitalsAndSmallLettersStay() {
        assertEquals("beIN SPORTS 1", tidyCapitals("beIN SPORTS 1"))
        assertEquals("TF1 Séries Films", tidyCapitals("TF1 Séries Films"))
        // No word of four letters: codes and initials only.
        assertEquals("MBC 1", tidyCapitals("MBC 1"))
        assertEquals("POP", tidyCapitals("POP"))
        assertEquals("الجزيرة", tidyCapitals("الجزيرة"))
        assertEquals("РОССИЯ 1", tidyCapitals("РОССИЯ 1"))
    }

    @Test
    fun tidyingIsTheViewersChoice() {
        assertEquals(ShownName(null, "Pop Choumicha"), NameShower("ARAB| MOROCCO", tidy = true).show("|MA| POP CHOUMICHA"))
        assertEquals(ShownName(null, "POP CHOUMICHA"), NameShower("ARAB| MOROCCO", tidy = false).show("|MA| POP CHOUMICHA"))
    }
}
