package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel

/**
 * The channel [direction] steps from the one with [currentId] in [lineup], round from the last to the
 * first and back: where Next (+1) and Previous (-1) go, as CH+ and CH− and a swipe on the picture do.
 * The first of the lineup when the channel on now is not in it (none yet, or not a favorite while
 * only favorites are shown). Null for an empty lineup.
 *
 * One reckoning for the change and for its button: MotionTV's Previous and Next name the channel
 * they go to ([com.fluxtv.app.BuildConfig.NAMED_CHANNEL_BUTTONS]), and must go to the one they name.
 */
internal fun stepFrom(lineup: List<Channel>, currentId: String?, direction: Int): Channel? {
    if (lineup.isEmpty()) return null
    val index = lineup.indexOfFirst { it.stableId == currentId }
    if (index < 0) return lineup.first()
    return lineup[((index + direction) % lineup.size + lineup.size) % lineup.size]
}
