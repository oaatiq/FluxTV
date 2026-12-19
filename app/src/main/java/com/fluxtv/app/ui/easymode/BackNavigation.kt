package com.fluxtv.app.ui.easymode

import com.fluxtv.app.ui.EasyOverlay

/**
 * What Back does in Easy Mode, worked out as data so it can be tested without a screen: "More"
 * beside the channels closes first, the channel list is the last stop and Back leaves the app
 * there, any other overlay just closes, and on the picture Back opens the list. But a configured
 * TV that starts offline reaches Easy Mode with no channels at all: there is no list to open, and
 * Back that answers with nothing leaves the Viewer stuck, so it leaves the app like the list's
 * Back does.
 */
internal enum class BackAction { CLOSE_MORE, EXIT, CLOSE_OVERLAY, OPEN_LIST, EXIT_EMPTY }

/** The one thing Back does in Easy Mode for [overlay], [listMore] and whether channels exist. */
internal fun backAction(overlay: EasyOverlay, listMore: Boolean, hasChannels: Boolean): BackAction = when {
    overlay == EasyOverlay.CHANNEL_LIST && listMore -> BackAction.CLOSE_MORE
    overlay == EasyOverlay.CHANNEL_LIST -> BackAction.EXIT
    overlay != EasyOverlay.NONE -> BackAction.CLOSE_OVERLAY
    hasChannels -> BackAction.OPEN_LIST
    else -> BackAction.EXIT_EMPTY
}
