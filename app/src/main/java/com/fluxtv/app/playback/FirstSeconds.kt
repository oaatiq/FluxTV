package com.fluxtv.app.playback

/**
 * What the first seconds of a channel brought from the provider, as FluxPlayerController's check for
 * a provider that answers and then sends nothing reads them (startNoDataWatch).
 */
internal enum class FirstSeconds {
    /** No answer yet: the connection is still being made, or failing. */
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

        /** [answers]: how many times the provider answered yes since the start; [bytes]: what came after. */
        fun of(answers: Int, bytes: Long): FirstSeconds = when {
            bytes >= SOMETHING_BYTES -> SENDING
            answers <= 0 -> NO_ANSWER
            else -> SILENT
        }
    }
}
