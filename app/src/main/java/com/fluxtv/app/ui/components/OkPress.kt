package com.fluxtv.app.ui.components

/** What a press of OK on a remote was, told on letting go. */
enum class OkRelease { TAP, HOLD }

/**
 * OK on a remote, let go at once or held, for a control with a second action under a held OK
 * ("Hold OK: favorite"). Compose 1.7's combinedClickable knows a long press only from a touch screen:
 * on a remote, a held OK was a click like any other.
 *
 * Both are told on letting go, so whatever the first opens gets none of the rest of the hold. The
 * times are the key events' own (uptime, ms), so a slow frame between the press and its handling
 * does not stretch a tap into a hold. The press is timed from its first event: a remote whose
 * driver repeats a held key gives every repeat, and then the release, a later down time.
 */
class OkPress {
    private var downAt = NOT_DOWN

    /**
     * OK went down at [eventTime]: true for a new press; the repeats of a held key ([repeatCount] > 0)
     * change nothing.
     */
    fun down(eventTime: Long, repeatCount: Int): Boolean {
        if (repeatCount != 0) return false
        downAt = eventTime
        return true
    }

    /**
     * OK let go at [eventTime]: [OkRelease.HOLD] once held for [holdMillis] or longer, else
     * [OkRelease.TAP]; null for a release whose press this control never saw, such as the OK that
     * opened the list it is in.
     */
    fun up(eventTime: Long, holdMillis: Long): OkRelease? {
        val since = downAt
        downAt = NOT_DOWN
        if (since == NOT_DOWN) return null
        return if (eventTime - since >= holdMillis) OkRelease.HOLD else OkRelease.TAP
    }

    /** The focus left in the middle of a press: its release, wherever it lands, is not this control's. */
    fun cancel() {
        downAt = NOT_DOWN
    }

    private companion object {
        const val NOT_DOWN = Long.MIN_VALUE
    }
}
