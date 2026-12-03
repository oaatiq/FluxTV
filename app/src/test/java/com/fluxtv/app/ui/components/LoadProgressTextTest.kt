package com.fluxtv.app.ui.components

import com.fluxtv.app.data.remote.LoadStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LoadProgressTextTest {

    @Test
    fun eachStepHasItsWords() {
        assertEquals("Checking the playlist…", loadStepLabel(null, "Checking the playlist…"))
        assertEquals("Signing in…", loadStepLabel(LoadStep.SigningIn, "x"))
        assertEquals("Getting the categories…", loadStepLabel(LoadStep.Categories, "x"))
        assertEquals("Connecting to the provider…", loadStepLabel(LoadStep.Connecting, "x"))
        assertEquals("Loading channels…", loadStepLabel(LoadStep.Channels(12), "x"))
        assertEquals("Skipping films and series…", loadStepLabel(LoadStep.SkippingFilms(12), "x"))
    }

    @Test
    fun theChannelsAreCountedInTheTvsLanguage() {
        assertNull(loadStepCount(LoadStep.SigningIn, Locale.US))
        assertNull("no count before the first channel", loadStepCount(LoadStep.Channels(0), Locale.US))
        assertEquals("1 channel so far", loadStepCount(LoadStep.Channels(1), Locale.US))
        assertEquals("12,480 channels so far", loadStepCount(LoadStep.Channels(12_480), Locale.US))
        assertEquals("12,480 channels", loadStepCount(LoadStep.Saving(12_480), Locale.US))
        assertEquals("8,214 channels", loadStepCount(LoadStep.SkippingFilms(8_214), Locale.US))
        assertEquals("12.480 channels so far", loadStepCount(LoadStep.Channels(12_480), Locale.GERMANY))
    }

    @Test
    fun theShortFormGivesTheCountOnceThereIsOne() {
        assertEquals("Loading…", loadingShort(null, Locale.US))
        assertEquals("Loading…", loadingShort(LoadStep.SigningIn, Locale.US))
        assertEquals("Loading…", loadingShort(LoadStep.Channels(0), Locale.US))
        assertEquals("Loading… 8,214", loadingShort(LoadStep.Channels(8_214), Locale.US))
    }
}
