package com.fluxtv.app.playback

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the history and the Diagnostics page say where a channel's sound goes. */
class SoundOutputTest {

    // AudioFormat's output channel masks: front left and right, and 5.1.
    private val stereo = 0x4 or 0x8
    private val fivePointOne = 0xFC

    @Test
    fun soundDecodedHereIsPcm() {
        assertEquals("PCM, 48 kHz, 2 channels", SoundOutput.describe(C.ENCODING_PCM_16BIT, 48_000, stereo, offload = false, tunneling = false))
        assertEquals("PCM, 44.1 kHz, 1 channel", SoundOutput.describe(C.ENCODING_PCM_FLOAT, 44_100, 0x4, offload = false, tunneling = false))
        assertFalse(SoundOutput.passedThrough(C.ENCODING_PCM_16BIT, offload = false))
    }

    @Test
    fun soundSentOnUndecodedIsPassedThrough() {
        assertEquals(
            "AC-3 passed through undecoded, 48 kHz, 6 channels",
            SoundOutput.describe(C.ENCODING_AC3, 48_000, fivePointOne, offload = false, tunneling = false)
        )
        assertEquals(
            "E-AC-3 (Atmos) passed through undecoded, 48 kHz, 6 channels, tunneled",
            SoundOutput.describe(C.ENCODING_E_AC3_JOC, 48_000, fivePointOne, offload = false, tunneling = true)
        )
        assertTrue(SoundOutput.passedThrough(C.ENCODING_DTS, offload = false))
    }

    @Test
    fun offloadIsNotPassthrough() {
        assertEquals(
            "AAC decoded by the device's sound processor (offload), 48 kHz, 2 channels",
            SoundOutput.describe(C.ENCODING_AAC_LC, 48_000, stereo, offload = true, tunneling = false)
        )
        assertFalse(SoundOutput.passedThrough(C.ENCODING_AAC_LC, offload = true))
    }

    @Test
    fun whatIsNotKnownIsLeftOut() {
        assertEquals("Encoding 999 passed through undecoded", SoundOutput.describe(999, 0, 0, offload = false, tunneling = false))
    }
}
