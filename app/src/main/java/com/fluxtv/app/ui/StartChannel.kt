package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel

/*
 * Preferences → When MotionTV opens (BuildConfig.CHOSEN_START_CHANNEL, MotionTV only): the channel
 * shown each time the app opens. Last channel, the default, is how FluxTV has always started
 * (REQ-START-001); A chosen channel opens on the same one every time, for a household that always
 * starts on the same channel. Each playlist keeps its own chosen channel, as it keeps its favorites,
 * because a channel only means something within its playlist (REQ-PL-008).
 *
 * Opening is a start afresh (from the home screen, or by itself when the TV turns on) and, on a TV,
 * coming back from standby, which is how most TVs "turn on". Coming back from Settings or from
 * another app goes on with the channel left, as before.
 */

/** Where opening on a chosen channel stands, for Settings to say. */
enum class StartChannelState {
    /** Opening on the last channel watched, as chosen. */
    LAST_CHANNEL,

    /** Opening on the chosen channel. */
    CHOSEN,

    /** A chosen channel, but none chosen yet for the playlist in use: the last channel meanwhile. */
    NONE_CHOSEN,

    /** The chosen channel is not among those TV shows (favorites only): the last channel meanwhile. */
    NOT_SHOWN,

    /** The chosen channel is gone from the playlist: the last channel meanwhile. */
    GONE
}

/**
 * The channel to open on, of [lineup], the channels the Viewer may reach: [chosenId] when one is
 * chosen and the lineup has it, else the last one watched ([lastId]), else the first. Null for an
 * empty lineup.
 */
internal fun startChannelOf(lineup: List<Channel>, lastId: String?, chosenId: String?): Channel? {
    if (lineup.isEmpty()) return null
    if (chosenId != null) lineup.firstOrNull { it.stableId == chosenId }?.let { return it }
    return lineup.firstOrNull { it.stableId == lastId } ?: lineup.first()
}

/**
 * Where opening on [chosenId] stands ([openOnChosen]: A chosen channel is what was picked), given the
 * playlist's [channels] and the [lineup] of those TV shows. While the channels are still loading,
 * nothing is said against the channel chosen.
 */
internal fun startChannelState(
    openOnChosen: Boolean,
    chosenId: String?,
    channels: List<Channel>,
    lineup: List<Channel>
): StartChannelState = when {
    !openOnChosen -> StartChannelState.LAST_CHANNEL
    chosenId == null -> StartChannelState.NONE_CHOSEN
    channels.isEmpty() -> StartChannelState.CHOSEN
    lineup.any { it.stableId == chosenId } -> StartChannelState.CHOSEN
    channels.any { it.stableId == chosenId } -> StartChannelState.NOT_SHOWN
    else -> StartChannelState.GONE
}

/**
 * The channel A chosen channel starts with, when picked with none chosen yet: the one on now, which
 * is usually the one wanted, else the last one watched, else the first of the [lineup].
 */
internal fun firstChoiceOf(lineup: List<Channel>, currentId: String?, lastId: String?): Channel? =
    lineup.firstOrNull { it.stableId == currentId }
        ?: lineup.firstOrNull { it.stableId == lastId }
        ?: lineup.firstOrNull()

/**
 * Where a channel number typed on the remote leads in [lineup]: the channel with that number, else
 * the first one after it, else the last channel. Null for no digits or an empty lineup.
 */
internal fun channelAtNumber(lineup: List<Channel>, digits: String): Channel? {
    val number = digits.toIntOrNull() ?: return null
    if (lineup.isEmpty()) return null
    return lineup.firstOrNull { it.number == number }
        ?: lineup.firstOrNull { it.number > number }
        ?: lineup.last()
}
