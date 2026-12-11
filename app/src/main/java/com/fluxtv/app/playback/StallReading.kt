package com.fluxtv.app.playback

import java.util.Locale

/**
 * What a channel that stays buffering has to show for it when the watchdog stops waiting
 * (FluxPlayerController.startBufferingWatchdog): how much of it is loaded ahead, what came from the
 * provider during the wait, and what the decoders made of it. It goes to the history, and it says
 * whom the screen holds to be at fault.
 *
 * A player still buffering with [PlayerFactory.BUFFER_AFTER_STALL_MS] or more loaded has more than it
 * needs to play on, and more still than it needs to start: the connection has done its part, and it
 * is what came that does not play ([dataDoesNotPlay]). M24 Maroc was that (see FollowingReader): its
 * sound stamped 78 s before its picture, the sound decoder never had anything to play, and the
 * channel was reconnected for ever as a failing connection, under "Connection interrupted".
 *
 * [picturesShown] and [soundBuffers]: what the video decoder has put on screen and the sound decoder
 * handed on since they were started, null for one that has not been started.
 */
internal data class StallReading(
    val waitedMs: Long,
    val bufferedMs: Long,
    val receivedBytes: Long,
    val picturesShown: Int?,
    val soundBuffers: Int?
) {
    val dataDoesNotPlay: Boolean get() = bufferedMs >= PlayerFactory.BUFFER_AFTER_STALL_MS

    /** For the history: "12.3 s loaded, 1.9 MB in over the 15 s waited, 1 picture shown, no sound decoded". */
    fun describe(): String = listOf(
        String.format(Locale.ROOT, "%.1f s loaded", bufferedMs / 1000.0),
        "${amount(receivedBytes)} in over the ${waitedMs / 1000} s waited",
        when (picturesShown) {
            null -> "no picture decoder"
            1 -> "1 picture shown"
            else -> "$picturesShown pictures shown"
        },
        when (soundBuffers) {
            null -> "no sound decoder"
            0 -> "no sound decoded"
            else -> "sound decoded"
        }
    ).joinToString(", ")

    private fun amount(bytes: Long): String = when {
        bytes >= 1_000_000 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1e6)
        bytes >= 1_000 -> "${bytes / 1_000} KB"
        else -> "$bytes bytes"
    }
}
