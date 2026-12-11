package com.fluxtv.app.playback

import com.fluxtv.app.data.model.Channel

/** Coarse playback phase that drives everything the Viewer sees. */
enum class PlaybackPhase { IDLE, PREPARING, PLAYING, BUFFERING, RECOVERING, FAILED }

/**
 * Why a channel's picture plays without sound ([PlaybackStatus.noSound]), said in a corner while it
 * lasts. A sound decoder or sound output that fails is not among them: that stops the channel, and
 * the reconnecting screen says which ([PlaybackProblem.SOUND_DECODER], [PlaybackProblem.SOUND_OUTPUT]).
 */
enum class NoSound {
    /** Media3 found no sound track in the stream (none of a kind it recognises): the provider's. */
    NO_TRACK,

    /** Its sound is in a format this TV has no decoder for. */
    UNSUPPORTED
}

/**
 * What the Easy Mode UI needs to know about playback.
 *
 * [userMessage] is already a simple, non-technical sentence (§20) or null when nothing should be
 * shown. [showRecoveryPrompt] is true only after automatic recovery has been exhausted (REQ-REC-005).
 * [problem] says why, while FluxTV retries and on the prompt: for the icon beside the message and
 * the prompt's reason.
 *
 * The rest is what can go wrong while a channel plays at all, each shown on screen for as long as it
 * lasts and gone again by itself: [networkLost], Android reports no network (the channel may still
 * be playing what it buffered); [slowConnection], the channel keeps stopping to load;
 * [pictureProblem], the sound plays but the picture does not ([PlaybackProblem.FROZEN],
 * [PlaybackProblem.SOUND_ONLY]); and [noSound], the picture plays without sound, and why.
 *
 * [notOn]: the channels (stable ids) found not on in the last few minutes ([PlaybackProblem.notOn]),
 * which the screen of one does not offer as the way out of another.
 *
 * [accountHint]: what the playlist reload a refused channel asked for found about the account (the
 * subscription ended, every screen it allows in use…), said in place of [PlaybackProblem.REFUSED]'s
 * guess ([hint]); null when it found nothing more, and again once a channel plays.
 */
data class PlaybackStatus(
    val phase: PlaybackPhase = PlaybackPhase.IDLE,
    val channel: Channel? = null,
    val userMessage: String? = null,
    val showRecoveryPrompt: Boolean = false,
    val recoveryAttempt: Int = 0,
    val problem: PlaybackProblem? = null,
    val networkLost: Boolean = false,
    val slowConnection: Boolean = false,
    val pictureProblem: PlaybackProblem? = null,
    val noSound: NoSound? = null,
    val notOn: Set<String> = emptySet(),
    val accountHint: String? = null
) {
    /** What the reconnecting screen says of [shown]: its own hint, or for a refusal what the account says. */
    fun hint(shown: PlaybackProblem): String =
        accountHint?.takeIf { shown == PlaybackProblem.REFUSED } ?: shown.hint
}
