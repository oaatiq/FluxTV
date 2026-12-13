package com.fluxtv.app.ui

/** A number of channels in words: "1 channel", "46 channels". */
fun channelsText(count: Int): String = if (count == 1) "1 channel" else "$count channels"
