package com.fluxtv.app.playback

import com.fluxtv.app.data.model.Channel

/** Coarse playback phase that drives everything the Viewer sees. */
enum class PlaybackPhase { IDLE, PREPARING, PLAYING, BUFFERING, RECOVERING, FAILED }

/**
 * Whether a phone keeps its screen on: while a channel plays or is on its way to it (starting,
 * stalled, reconnecting) and is not [paused]. With nothing tuned, a channel not on or not brought
 * back, or a pause, the phone's own timeout turns the screen off, which stops the channel and its
 * background tries (FluxPlayerController.onStop). MotionTV used to keep a phone's screen on for as
 * long as it was open: seen on a Galaxy A33 left with a channel not on, the screen stayed on and
 * the provider was asked for the channel every 30 s, on an account that allowed one connection.
 * A TV keeps its screen on throughout (MainActivity).
 */
fun keepsPhoneScreenOn(phase: PlaybackPhase, paused: Boolean): Boolean = !paused && when (phase) {
    PlaybackPhase.PREPARING, PlaybackPhase.PLAYING, PlaybackPhase.BUFFERING, PlaybackPhase.RECOVERING -> true
    PlaybackPhase.IDLE, PlaybackPhase.FAILED -> false
}

/**
 * Why a channel's picture plays without sound ([PlaybackStatus.noSound]), said in a corner while it
 * lasts. A sound decoder or sound output that fails is not among them: that stops the channel, and
 * the reconnecting screen says which ([PlaybackProblem.SOUND_DECODER], [PlaybackProblem.SOUND_OUTPUT]).
 */
enum class NoSound {
    /**
     * No sound track was found in the stream. That is what FluxTV found, not proof of what the
     * provider sent: a stream table or a sound type Media3 does not read looks the same.
     */
    NO_TRACK,

    /** Its sound is in a format this device has no decoder for. */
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
 * own hint ([hint]); null when it found nothing more, and again once a channel plays.
 * [limitReported]: the provider's refusal of this channel says its screen limit is reached
 * (ErrorMapper.limitReported), which comes first.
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
    val accountHint: String? = null,
    val limitReported: Boolean = false
) {
    /**
     * What the reconnecting screen says of [shown]: its own hint, or for a refusal what the provider
     * said: its answer naming its screen limit, or the account's state.
     */
    fun hint(shown: PlaybackProblem): String = when {
        shown != PlaybackProblem.REFUSED -> shown.hint
        limitReported -> ErrorMapper.SCREEN_LIMIT_HINT
        else -> accountHint ?: shown.hint
    }
}
