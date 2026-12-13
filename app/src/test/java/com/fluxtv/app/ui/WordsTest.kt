package com.fluxtv.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {
    @Test
    fun oneChannelIsSingular() {
        assertEquals("1 channel", channelsText(1))
    }

    @Test
    fun otherCountsArePlural() {
        assertEquals("0 channels", channelsText(0))
        assertEquals("2 channels", channelsText(2))
        assertEquals("46 channels", channelsText(46))
    }
}
