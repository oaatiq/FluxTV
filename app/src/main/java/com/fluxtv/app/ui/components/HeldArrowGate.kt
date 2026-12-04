package com.fluxtv.app.ui.components

/**
 * Lets a held arrow move the focus only as fast as the screen is drawn: one step per frame at most.
 *
 * A remote repeats a held arrow 20 to 30 times a second. Where a step takes longer than that to draw
 * (a TV's slow processor, a list of 20 000 channels whose rows come in with their logos), the repeats
 * queued up faster than they were drawn: the list went on moving for seconds after the arrow was let
 * go, and nothing else answered meanwhile, so FluxTV looked frozen. A repeat that comes before the
 * screen has drawn the last step is dropped; where drawing keeps up, which is most of the time, none
 * is. A press of its own always counts.
 *
 * [down] for each arrow going down; [drawn] once a frame has been drawn after a step it let through
 * (MainActivity asks the display for the next frame).
 */
class HeldArrowGate {
    private var waitingForFrame = false

    /** An arrow went down: true when it should move, false to drop it. [repeatCount]: 0 for a new press. */
    fun down(repeatCount: Int): Boolean {
        if (repeatCount > 0 && waitingForFrame) return false
        waitingForFrame = true
        return true
    }

    /** A frame has been drawn since the last step: the next repeat may move. */
    fun drawn() {
        waitingForFrame = false
    }
}
