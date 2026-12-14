package com.fluxtv.app.playback

import androidx.media3.common.PlaybackException

/**
 * What the first seconds of a channel brought from the provider, as FluxPlayerController's check for
 * a provider that answers and then sends nothing reads them (startNoDataWatch).
 */
internal enum class FirstSeconds {
    /**
     * No answer yet: the connection is still being made, or failing, or the provider is holding a
     * request of the channel's ([of]).
     */
    NO_ANSWER,

    /** The provider answered and is sending, if slowly: the channel is on its way. */
    SENDING,

    /** The provider answered and has sent next to nothing since: it is not sending the channel. */
    SILENT;

    companion object {
        /**
         * Less than this in all the seconds watched is nothing: a few MPEG-TS packets (188 bytes
         * each) or a playlist, not a channel. A radio channel at 32 kbit/s sends it in a second.
         */
        const val SOMETHING_BYTES = 4_096L

        /**
         * [answers]: how many times the provider answered yes since the start; [bytes]: what came
         * after; [awaiting]: whether a request of the channel is still waiting for its answer.
         *
         * Answers alone do not make an answer with nothing after it. An HLS channel asks for its
         * playlists first, a few hundred bytes each, and then for its first piece of video: a
         * provider still holding that request has not said it sends nothing, it has not answered it
         * yet. That is a wait for the answer, as for a request not answered at all.
         */
        fun of(answers: Int, bytes: Long, awaiting: Boolean = false): FirstSeconds = when {
            bytes >= SOMETHING_BYTES -> SENDING
            answers <= 0 || awaiting -> NO_ANSWER
            else -> SILENT
        }

        /**
         * Whether a load the player could read nothing of ([errorCode]: no format it knows, or not
         * an HLS playlist) was an answer with nothing in it: the provider said yes ([answers] since
         * the load began) and sent not one byte after ([bytes]). IPTV panels answer that way for a
         * channel whose source is down, one seen after holding the request for 20 s. There is no
         * format to try another way then (HLS, or the address as it is), and no connection at fault:
         * the provider is not sending the channel. A few bytes no format fits are not that: an HLS
         * playlist served at an address that does not say so is a few hundred bytes.
         */
        fun answeredWithNothing(errorCode: Int, answers: Int, bytes: Long): Boolean =
            answers > 0 && bytes == 0L && errorCode in UNREADABLE

        /** What the player says when it finds nothing it can read in what came. */
        private val UNREADABLE = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
        )
    }
}
