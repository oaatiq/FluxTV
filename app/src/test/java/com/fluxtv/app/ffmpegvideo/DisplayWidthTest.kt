package com.fluxtv.app.ffmpegvideo

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayWidthTest {

    /** 2M: 720 stored pixels flagged 16:9 anamorphic. */
    private val par169 = (16f * 576f) / (9f * 720f)

    @Test
    fun anamorphicWidthIsFoldedIntoTheDisplayWidth() {
        assertEquals(1024, FfmpegVideoDecoder.displayWidth(720, par169))
    }

    @Test
    fun squarePixelsKeepTheStoredWidth() {
        assertEquals(720, FfmpegVideoDecoder.displayWidth(720, 1f))
        assertEquals(1920, FfmpegVideoDecoder.displayWidth(1920, 1f))
    }

    @Test
    fun unusableRatiosKeepTheStoredWidth() {
        assertEquals(720, FfmpegVideoDecoder.displayWidth(720, 0f))
        assertEquals(720, FfmpegVideoDecoder.displayWidth(720, -1.5f))
        assertEquals(720, FfmpegVideoDecoder.displayWidth(720, Float.NaN))
        assertEquals(720, FfmpegVideoDecoder.displayWidth(720, Float.POSITIVE_INFINITY))
    }

    @Test
    fun nonPositiveWidthsAreLeftAlone() {
        assertEquals(0, FfmpegVideoDecoder.displayWidth(0, par169))
        assertEquals(-5, FfmpegVideoDecoder.displayWidth(-5, par169))
    }

    @Test
    fun ntscAndPalWidePatternsRoundPredictably() {
        // NTSC anamorphic 704 wide: (16*480)/(9*704) -> 704 * 1.2121... = 853.33 -> 853.
        val ntsc = (16f * 480f) / (9f * 704f)
        assertEquals(853, FfmpegVideoDecoder.displayWidth(704, ntsc))
        // PAL 704: (16*576)/(9*704) -> 704 * 1.4545... = 1024.
        val pal = (16f * 576f) / (9f * 704f)
        assertEquals(1024, FfmpegVideoDecoder.displayWidth(704, pal))
    }
}