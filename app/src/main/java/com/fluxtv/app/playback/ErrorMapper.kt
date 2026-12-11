package com.fluxtv.app.playback

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import com.fluxtv.app.AppName
import com.fluxtv.app.thisDevice

enum class ErrorKind { NETWORK, SOURCE, DECODER, SOUND_OUTPUT, DRM, NO_NETWORK, UNKNOWN }

/**
 * Why a channel could not be brought back, as the recovery screen says it: [title] and [hint] in
 * the Viewer's words, so the screen tells a TV that has no network from a provider that refuses the
 * channel or a TV that cannot decode it; until these, every case read "This channel is temporarily
 * unavailable." [healing]: FluxTV goes on trying to bring the channel back in the background; false
 * for what no retry helps: a channel this TV cannot play at all, or only the sound of.
 *
 * [notOn]: the provider has said the channel is not there for now (an error status, or an answer
 * with nothing after it), so waiting a few seconds more does not bring it. The screen says so,
 * still, with no moving dots, and offers the way to another channel (NotOnWayOut); FluxTV goes on
 * checking in the background and shows the channel once it is back. The moving dots are kept for
 * what waiting does fix: a connection that fails or no network.
 *
 * [STREAM] and [OTHER] blame no one they cannot name: a stream that comes in and does not play may
 * be the provider's fault or this TV's, and an error Media3 does not name is neither known to be.
 * Before them, every such case said the provider was not sending the channel, and marked it not on.
 *
 * The last four are about a channel that does play, but not fully, said while they last and never
 * on the recovery screen: [FROZEN], [SOUND_ONLY] and [PAUSED] in the middle of the picture, and
 * [NO_SOUND] in a corner, where it does not cover the picture it is about.
 *
 * Their words call the device by [thisDevice] ("this TV", "this phone"), known before anything plays.
 */
enum class PlaybackProblem(
    val title: String,
    val hint: String,
    val healing: Boolean = true,
    val notOn: Boolean = false
) {
    NO_NETWORK(
        "No network connection.",
        "Check this $thisDevice's internet connection. The channel comes back on its own when it returns."
    ),
    CONNECTION(
        "The connection to this channel keeps failing.",
        "The provider's server is not answering, or the connection is too slow. ${AppName} keeps trying."
    ),
    // Its hint blames nothing the answer does not name: a 403 is the same for an ended subscription,
    // a screen limit reached, a channel outside the package and a network the provider does not
    // serve. More is said only when known: the provider's answer names its screen limit
    // (ErrorMapper.limitReported), or the account's sign-in says how it stands (PlaybackStatus.hint).
    REFUSED(
        "The provider refused this channel.",
        "It did not say why: the subscription, this channel or this network may be the cause. ${AppName} keeps trying."
    ),
    GONE(
        "The provider does not have this channel.",
        "It may have moved, or been removed from the playlist. ${AppName} keeps checking.",
        notOn = true
    ),
    UNAVAILABLE(
        "This channel is not on right now.",
        "The provider is not sending it. ${AppName} keeps checking, and shows it as soon as it is back.",
        notOn = true
    ),
    CANNOT_PLAY(
        "This $thisDevice can't play this channel.",
        "It is protected, or in a format this $thisDevice cannot decode.",
        healing = false
    ),
    DECODER(
        "This $thisDevice could not play this channel.",
        "Its decoder may only be busy for now. ${AppName} keeps trying."
    ),
    SOUND_DECODER(
        "This $thisDevice could not decode this channel's sound.",
        "Its sound decoder may only be busy for now. ${AppName} keeps trying."
    ),
    SOUND_OUTPUT(
        "This $thisDevice's sound did not start.",
        "Its sound output may only be busy for now. ${AppName} keeps trying."
    ),
    STREAM(
        "This channel comes in, but does not play.",
        "The provider's stream may have a fault, or this $thisDevice cannot play it. ${AppName} keeps trying."
    ),
    OTHER(
        "This channel stopped playing.",
        "${AppName} keeps trying."
    ),
    FROZEN(
        "The picture has stopped.",
        "The sound plays on. ${AppName} restarts the picture by itself."
    ),
    SOUND_ONLY(
        "Sound only.",
        "This $thisDevice can't show the picture of this channel.",
        healing = false
    ),
    PAUSED(
        "Paused.",
        "Another app took the sound.",
        healing = false
    ),
    NO_SOUND(
        "No sound.",
        "The picture plays without sound: no sound track was found, or this $thisDevice cannot decode it.",
        healing = false
    )
}

/**
 * [recoverable]: retried at once, a few times (RecoveryPolicy). [keepTrying]: once those retries are
 * used up, or for an error not retried at once, worth trying again in the background, a round at a
 * time, until the channel plays: the cause may go away by itself. [answered]: the provider answered
 * with an HTTP status, which a few seconds seldom change (RecoveryPolicy.canRetry).
 */
data class MappedError(
    val kind: ErrorKind,
    val userMessage: String,
    val recoverable: Boolean,
    val technical: String,
    val problem: PlaybackProblem,
    val keepTrying: Boolean = recoverable,
    val answered: Boolean = false
)

/**
 * Translates a technical [PlaybackException] into the Viewer-facing message table from §20.
 * The raw technical string is preserved separately for the admin Diagnostics screen only.
 */
object ErrorMapper {

    const val CONNECTION_INTERRUPTED = "Connection interrupted. Trying again…"
    const val CHANNEL_UNAVAILABLE = "The channel is not coming through. Trying again…"
    const val CANNOT_PLAY = "Unable to play this channel."
    const val NO_NETWORK = "No network connection."

    /** While a channel is retried for what is neither the connection's fault nor known to be the provider's. */
    const val NOT_PLAYING = "The channel is not playing. Trying again…"

    /**
     * HTTP answers with which a provider refuses this TV rather than the channel being missing:
     * wrong or expired credentials (401, 402), a ban or too many TVs on one subscription (403, 429,
     * and 458 and 509, which some IPTV panels send for "maximum connections reached").
     */
    val REFUSED_STATUSES = setOf(401, 402, 403, 429, 458, 509)

    /** HTTP answers with which a provider says it does not have the channel (at this address). */
    val GONE_STATUSES = setOf(404, 410)

    /** The message Media3 gives every source error; it says nothing the error code does not. */
    private const val GENERIC_SOURCE_MESSAGE = "Source error"

    /** Errors where nothing came back from the server: the ones a missing network causes. */
    private val CONNECTION_ERRORS = setOf(
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT
    )

    fun map(error: PlaybackException, hasNetwork: Boolean): MappedError {
        val technical = technicalText(error)

        // Only an error where the server never answered can be the missing network's doing. One that
        // did answer (an HTTP status, a stream that would not read) proves the network works, so
        // it is reported for what it is even when Android says there is no network.
        if (!hasNetwork && error.errorCode in CONNECTION_ERRORS) {
            return MappedError(ErrorKind.NO_NETWORK, NO_NETWORK, recoverable = true, technical, PlaybackProblem.NO_NETWORK)
        }

        return when (error.errorCode) {
            in CONNECTION_ERRORS ->
                MappedError(ErrorKind.NETWORK, CONNECTION_INTERRUPTED, recoverable = true, technical, PlaybackProblem.CONNECTION)

            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
                val problem = when (httpStatus(error)) {
                    in REFUSED_STATUSES -> PlaybackProblem.REFUSED
                    in GONE_STATUSES -> PlaybackProblem.GONE
                    else -> PlaybackProblem.UNAVAILABLE
                }
                MappedError(ErrorKind.SOURCE, CHANNEL_UNAVAILABLE, recoverable = true, technical, problem, answered = true)
            }

            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                MappedError(ErrorKind.SOURCE, CHANNEL_UNAVAILABLE, recoverable = true, technical, PlaybackProblem.UNAVAILABLE)

            // A decoder that would not start, or stopped mid-stream, may only have been busy: still
            // held by what used it last, after a wake or a quick zap. Tried again in the background.
            // Android taking the decoder back for another app is the same: it is free again later.
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> {
                // Said as the sound's when the sound's decoder failed: the picture's may be fine.
                val problem = if (fromSound(error)) PlaybackProblem.SOUND_DECODER else PlaybackProblem.DECODER
                MappedError(ErrorKind.DECODER, CANNOT_PLAY, recoverable = false, technical, problem, keepTrying = true)
            }

            // The TV's sound output would not open, or stopped taking sound: often held for a moment
            // by the TV set or an amplifier while the HDMI sound is set up again. Not the provider's.
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED ->
                MappedError(ErrorKind.SOUND_OUTPUT, CANNOT_PLAY, recoverable = false, technical, PlaybackProblem.SOUND_OUTPUT, keepTrying = true)

            // A format this TV has no decoder for, or beyond what its decoder can do: it will not
            // play however often it is tried.
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                MappedError(ErrorKind.DECODER, CANNOT_PLAY, recoverable = false, technical, PlaybackProblem.CANNOT_PLAY)

            // FluxTV has no DRM, so a protected channel will not play however often it is retried;
            // these used to fall through to "temporarily unavailable" and be retried forever.
            PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
            PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
            PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
            PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
            PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
            PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
            PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED ->
                MappedError(ErrorKind.DRM, CANNOT_PLAY, recoverable = false, technical, PlaybackProblem.CANNOT_PLAY)

            // What Media3 does not name (1000), its own checks failing (1004), the picture's
            // processing: nothing says the provider is not sending the channel, so it is not said.
            else ->
                MappedError(ErrorKind.UNKNOWN, NOT_PLAYING, recoverable = true, technical, PlaybackProblem.OTHER)
        }
    }

    /**
     * The error for the Diagnostics history, with what caused it. Media3 calls every network and
     * stream error just "Source error", so the history used to read "ERROR_CODE_IO_BAD_HTTP_STATUS:
     * Source error", which does not tell a refusal (403) from a missing channel (404) or a failing
     * server (5xx). It now reads "ERROR_CODE_IO_BAD_HTTP_STATUS: HTTP 403 Forbidden", and for other
     * errors names the exception underneath: a certificate the TV does not trust, a name that does
     * not resolve, a timeout.
     */
    fun technicalText(error: PlaybackException): String {
        val detail = listOfNotNull(
            error.message?.trim()?.takeUnless { it.isEmpty() || it == GENERIC_SOURCE_MESSAGE },
            causeDetail(error)
        ).joinToString(" — ")
        return if (detail.isEmpty()) error.errorCodeName else "${error.errorCodeName}: $detail"
    }

    /** Whether [error] is the sound renderer's: what it was rendering is a sound format. */
    fun fromSound(error: PlaybackException): Boolean =
        MimeTypes.isAudio((error as? ExoPlaybackException)?.rendererFormat?.sampleMimeType)

    /** Said of a refusal whose answer names the provider's screen (connection) limit. */
    val SCREEN_LIMIT_HINT = "The provider says the subscription's screen limit is reached. ${AppName} keeps trying."

    /**
     * Whether the provider's answer itself says its screen (connection) limit is reached: its status
     * line, or the start of what it sent with it, names it ("Max connections reached", "Too many
     * connections"). Only then is a refusal said to be that: FluxTV sets no limit of its own, and a
     * refusal alone does not tell it from the rest.
     */
    fun limitReported(error: PlaybackException): Boolean {
        val http = causes(error).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull() ?: return false
        val body = http.responseBody.copyOf(minOf(http.responseBody.size, 512)).toString(Charsets.UTF_8)
        return listOfNotNull(http.responseMessage, body).any { SCREEN_LIMIT_WORDS.containsMatchIn(it) }
    }

    private val SCREEN_LIMIT_WORDS = Regex(
        "(?i)max(imum)?[ _-]*(connections?|streams?|screens?|devices?)|too many (connections|streams|screens|devices)|" +
            "connections? limit|(connection|stream|screen|device)s? (limit )?(reached|exceeded)"
    )

    /** The status a server answered with, when that is what failed. */
    fun httpStatus(error: PlaybackException): Int? =
        causes(error).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode

    private fun causeDetail(error: PlaybackException): String? {
        val chain = causes(error)
        chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.let { http ->
            val reason = http.responseMessage?.trim().orEmpty()
            return if (reason.isEmpty()) "HTTP ${http.responseCode}" else "HTTP ${http.responseCode} $reason"
        }
        // Media3's own data source exceptions only wrap the one that says what happened.
        val cause = chain.firstOrNull { !(it is DataSourceException && it.cause != null) } ?: return null
        val message = cause.message?.trim().orEmpty()
        val name = cause.javaClass.simpleName.ifEmpty { cause.javaClass.name }
        return if (message.isEmpty()) name else "$name: $message"
    }

    /** The causes behind [error], outermost first, each once. */
    private fun causes(error: Throwable): List<Throwable> {
        val chain = ArrayList<Throwable>()
        var cause = error.cause
        while (cause != null && cause !in chain) {
            chain.add(cause)
            cause = cause.cause
        }
        return chain
    }
}
