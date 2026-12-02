package com.fluxtv.app.playback

/**
 * Bounded exponential backoff for automatic recovery.
 *
 * Attempts are capped and delays grow, so recovery can never become an uncontrolled retry loop
 * (REQ-REC-002, REQ-REC-007, REQ-BUF-007). The counter is reset by the controller after a channel
 * has played stably for a while, restoring a full budget for genuinely new disturbances.
 *
 * A channel the provider says it does not have (HTTP 404 or 410, [PlaybackProblem.GONE]) gets only
 * [maxAttemptsWhenGone] of them, about 3 s: the answer is the same a few seconds later, so the
 * Reconnecting screen says so sooner, and its background tries then ask for the channel once every
 * 30 s rather than six more times in under a minute.
 */
class RecoveryPolicy(
    private val maxAttempts: Int = 6,
    private val baseDelayMs: Long = 1_000L,
    private val maxDelayMs: Long = 15_000L,
    private val maxAttemptsWhenGone: Int = 2
) {
    var attempt: Int = 0
        private set

    fun reset() {
        attempt = 0
    }

    /** Whether a quick retry is left for a channel that failed with [problem]. */
    fun canRetry(problem: PlaybackProblem): Boolean =
        attempt < if (problem == PlaybackProblem.GONE) maxAttemptsWhenGone else maxAttempts

    /** Returns the delay to wait before the next attempt and advances the counter. */
    fun nextDelayMs(): Long {
        val shift = attempt.coerceAtMost(4)
        val delay = (baseDelayMs shl shift).coerceAtMost(maxDelayMs)
        attempt++
        return delay
    }
}
