package com.fluxtv.app.ui.easymode

import com.fluxtv.app.ui.EasyOverlay
import org.junit.Assert.assertEquals
import org.junit.Test

class BackNavigationTest {

    @Test
    fun moreBesideTheChannelsClosesBeforeAnythingElse() {
        assertEquals(BackAction.CLOSE_MORE, backAction(EasyOverlay.CHANNEL_LIST, listMore = true, hasChannels = true))
        assertEquals(BackAction.CLOSE_MORE, backAction(EasyOverlay.CHANNEL_LIST, listMore = true, hasChannels = false))
    }

    @Test
    fun theChannelListIsTheLastStopAndBackLeavesTheApp() {
        assertEquals(BackAction.EXIT, backAction(EasyOverlay.CHANNEL_LIST, listMore = false, hasChannels = true))
    }

    @Test
    fun anyOtherOverlayJustCloses() {
        assertEquals(BackAction.CLOSE_OVERLAY, backAction(EasyOverlay.NUMBER_ENTRY, listMore = false, hasChannels = true))
        assertEquals(BackAction.CLOSE_OVERLAY, backAction(EasyOverlay.PLAYLISTS, listMore = true, hasChannels = false))
    }

    @Test
    fun backOnThePictureOpensTheChannelListWhenThereIsOne() {
        assertEquals(BackAction.OPEN_LIST, backAction(EasyOverlay.NONE, listMore = false, hasChannels = true))
    }

    @Test
    fun backWithNoChannelsAndNoOverlayLeavesTheApp() {
        assertEquals(BackAction.EXIT_EMPTY, backAction(EasyOverlay.NONE, listMore = false, hasChannels = false))
    }
}
