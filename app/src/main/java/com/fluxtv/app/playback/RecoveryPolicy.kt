package com.fluxtv.app.playback

/**
 * Bounded exponential backoff for automatic recovery.
 *
 * Attempts are capped and delays grow, so recovery can never become an uncontrolled retry loop
 * (REQ-REC-002, REQ-REC-007, REQ-BUF-007). The counter is reset by the controller after a channel
 * has played stably for a while, restoring a full budget for genuinely new disturbances.
 *
 * A channel the provider has answered for gets only [maxAttemptsWhenAnswered] of them, about 3 s:
 * that it does not have it (HTTP 404 or 410, [PlaybackProblem.GONE]), or that it cannot send it now
 * (503 and the like: [PlaybackProblem.UNAVAILABLE], `answered`). The answer is the same a few
 * seconds later, so the screen says so within seconds rather than showing "wait" for over a minute,
 * and its background tries then ask for the channel once every 30 s rather than six more times in
 * under a minute. A refusal (401, 403, 458…) keeps all six: another TV on the same subscription may
 * only be letting go of its connection.
 *
 * A stream that came in and did not play ([PlaybackProblem.STREAM]) gets as few as an answer does:
 * each try waits up to 15 s for it, and the same stream a few seconds later is made the same way.
 */
class RecoveryPolicy(
    private val maxAttempts: Int = 6,
    private val baseDelayMs: Long = 1_000L,
    private val maxDelayMs: Long = 15_000L,
    private val maxAttemptsWhenAnswered: Int = 2
) {
    var attempt: Int = 0
        private set

    /** One quick retry on top of what [attempt] leaves, see [healed]. */
    private var oneMore = false

    fun reset() {
        attempt = 0
        oneMore = false
    }

    /**
     * Parks the quick budget while background healing is the active phase: a round that fails is
     * scheduled as the background's own next round, not as a new series of quick retries, however
     * the failure is classed (MTV-022). One try every 30 s stays the cadence until something meant
     * to restore the budget does ([reset]): a new tune, the Viewer's Try again, the network coming
     * back, or playback stable again for a while.
     */
    fun parkForHealing() {
        attempt = maxAttempts
        oneMore = false
    }

    /**
     * A background round has the channel playing again. The budget stays spent until it has played
     * stably for a while ([reset]), but for one quick retry: a provider that is only just back can
     * drop the channel again within seconds, and the screen then said for another 30 s that it was
     * not on. One alone: a channel that plays for a moment at each connection is then asked for twice
     * a round, and not seven times.
     */
    fun healed() {
        oneMore = true
    }

    /**
     * Whether a quick retry is left for a channel that failed with [problem]; [answered]: the
     * provider said so with an HTTP status.
     */
    fun canRetry(problem: PlaybackProblem, answered: Boolean = false): Boolean {
        if (oneMore) return true
        val short = problem == PlaybackProblem.GONE || problem == PlaybackProblem.STREAM ||
            (answered && problem == PlaybackProblem.UNAVAILABLE)
        return attempt < if (short) maxAttemptsWhenAnswered else maxAttempts
    }

    /**
     * Counts an attempt made at once, with no pause (a stream that ended after playing steadily is
     * connected again straight away): one after it waits as the one after a pause would.
     */
    fun countImmediate() {
        attempt++
    }

    /** Returns the delay to wait before the next attempt and advances the counter. */
    fun nextDelayMs(): Long {
        if (oneMore) {
            oneMore = false
            return baseDelayMs
        }
        val shift = attempt.coerceAtMost(4)
        val delay = (baseDelayMs shl shift).coerceAtMost(maxDelayMs)
        attempt++
        return delay
    }
}
