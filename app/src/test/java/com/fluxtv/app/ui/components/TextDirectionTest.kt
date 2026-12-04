package com.fluxtv.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which channel names slide from the right ([InTextDirection]): those whose first letter is written so. */
class TextDirectionTest {

    @Test
    fun theFirstLetterSaysWhichWayTheLineGoes() {
        assertTrue(startsRightToLeft("الجزيرة مباشر HD"))
        assertTrue(startsRightToLeft("  01 - قناة"))
        assertTrue(startsRightToLeft("ערוץ 11"))
        assertFalse(startsRightToLeft("AR: الجزيرة"))
        assertFalse(startsRightToLeft("|FR| DISNEYPLUS EVENTS 01"))
        assertFalse(startsRightToLeft("01 : 20:00"))
        assertFalse(startsRightToLeft(""))
    }
}
