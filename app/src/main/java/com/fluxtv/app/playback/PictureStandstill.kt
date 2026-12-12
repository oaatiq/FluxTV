package com.fluxtv.app.playback

/**
 * A channel's picture standing still while the channel plays on, as the frozen-picture watch measures
 * it (FluxPlayerController.startFrozenPictureWatch), and what is to be done about it ([verdict]).
 *
 * [framesShown]: the frames the video decoder has put on screen since the channel was handed to the
 * player, the very first ones and those before a stall included. [stillForMs]: how long no new one has
 * come; [playedOnMs]: how far playback moved on meanwhile; [droppedMeanwhile]: the frames the renderer
 * dropped meanwhile for arriving too late to show.
 *
 * Frames used to be counted only from the watch's first look, two seconds into the picture, and
 * afresh after every stall, and a stop counted only after 50 of them; the "no picture" rule wanted
 * none ever. A picture that stopped within about four seconds of starting, or of coming back from a
 * stall, met neither, and stayed frozen under its sound until the next channel change. Counted from
 * the load, it is caught: after [FROZEN_PICTURE_MS] once [MIN_FRAMES_BEFORE_FREEZE] frames had come,
 * after the longer [NO_PICTURE_MS] when fewer had.
 *
 * The 50 frames were meant to leave a radio station's still image alone. Media3 never plays on with
 * such a picture: its video renderer is ready only while it has a frame queued for the decoder or one
 * decoded and waiting for its time, and a picture track that brings nothing new stops the player to
 * load (STATE_BUFFERING), which the watch does not look at. So a picture standing still while the
 * channel plays is frames coming in and not being shown. The longer wait for a picture with few
 * frames is for a slow slideshow, one frame every several seconds.
 */
internal data class PictureStandstill(
    val framesShown: Int,
    val stillForMs: Long,
    val playedOnMs: Long,
    val droppedMeanwhile: Int
) {
    enum class Verdict {
        /** Moving, or not still for long enough yet. */
        WAIT,

        /** Sound for a good while and not a single frame: the picture has nowhere to go (a lost surface). */
        NO_PICTURE,

        /**
         * The decoder is alive, only behind: frames reach the renderer and are dropped for arriving too
         * late (a box with no power to spare), which a restart would only make worse.
         */
        BEHIND,

        /** The decoder has stopped putting out pictures: it is to be let go and the channel started again. */
        FROZEN
    }

    val verdict: Verdict
        get() {
            if (framesShown == 0) {
                return if (stood(NO_PICTURE_MS)) Verdict.NO_PICTURE else Verdict.WAIT
            }
            val needed = if (framesShown >= MIN_FRAMES_BEFORE_FREEZE) FROZEN_PICTURE_MS else NO_PICTURE_MS
            return when {
                !stood(needed) -> Verdict.WAIT
                droppedMeanwhile >= MIN_DROPPED_FRAMES_FOR_LATENESS -> Verdict.BEHIND
                else -> Verdict.FROZEN
            }
        }

    /** Still for [ms], while playback moved on by most of it (a pause or a stall is no freeze). */
    private fun stood(ms: Long) = stillForMs >= ms && playedOnMs >= ms * 2 / 3

    companion object {
        /** How long a picture that had come in steadily may stand still. */
        const val FROZEN_PICTURE_MS = 6_000L

        /** Frames that make a picture one that had come in steadily (2 s at 25 fps). */
        const val MIN_FRAMES_BEFORE_FREEZE = 50

        /**
         * How long sound may play with no picture at all, or with one that had shown fewer than
         * [MIN_FRAMES_BEFORE_FREEZE] frames, before something is done about it.
         */
        const val NO_PICTURE_MS = 10_000L

        /**
         * Frames dropped for lateness within a freeze window that mean the decoder is alive but
         * behind — a box too busy to keep up — rather than stuck. At or above this, the picture is
         * left to catch up instead of being restarted; a stuck decoder emits, and so drops, nothing.
         * Low because a busy decoder drops many frames in a [FROZEN_PICTURE_MS] window while a stuck
         * one drops essentially none, so the two are far apart.
         */
        const val MIN_DROPPED_FRAMES_FOR_LATENESS = 3
    }
}
