package com.fluxtv.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OkPressTest {

    private val hold = 500L

    @Test
    fun okLetGoAtOnceIsATap() {
        val ok = OkPress()
        assertTrue(ok.down(eventTime = 10_000, repeatCount = 0))
        assertEquals(OkRelease.TAP, ok.up(eventTime = 10_120, holdMillis = hold))
    }

    @Test
    fun okHeldForTheLongPressTimeIsAHold() {
        assertEquals("just short of it", OkRelease.TAP, pressedAt(10_000).up(10_499, hold))
        assertEquals("from the long-press time on", OkRelease.HOLD, pressedAt(10_000).up(10_500, hold))
    }

    private fun pressedAt(eventTime: Long) = OkPress().apply { down(eventTime, 0) }

    @Test
    fun theRepeatsOfAHeldKeyKeepTheFirstDownsTime() {
        val ok = OkPress()
        ok.down(10_000, 0)
        // Every 50 ms after the first 400: what a held key sends, each repeat a down of its own.
        for (i in 1..12) assertFalse("repeat $i", ok.down(10_400L + 50L * (i - 1), i))
        assertEquals(OkRelease.HOLD, ok.up(10_980, hold))
    }

    @Test
    fun aReleaseWhosePressWasNotSeenDoesNothing() {
        // The OK that opened the list: its release lands on the row the list put the focus on.
        assertNull(OkPress().up(10_000, hold))
    }

    @Test
    fun eachPressIsTimedOnItsOwn() {
        val ok = OkPress()
        ok.down(10_000, 0)
        assertEquals(OkRelease.HOLD, ok.up(11_000, hold))
        assertNull("the same release, again", ok.up(11_010, hold))
        ok.down(12_000, 0)
        assertEquals(OkRelease.TAP, ok.up(12_100, hold))
    }

    @Test
    fun aPressCancelledWhenTheFocusLeftIsForgotten() {
        val ok = OkPress()
        ok.down(10_000, 0)
        ok.cancel()
        assertNull(ok.up(11_000, hold))
    }
}
