package com.fluxtv.app.data.model

import com.fluxtv.app.util.hidePasswordsIn
import kotlinx.serialization.Serializable

/** Live technical snapshot of the current playback, shown only in the admin Diagnostics screen (§21). */
data class DiagnosticsSnapshot(
    val channelName: String? = null,
    /**
     * The channel's address with its password hidden (hidePassword), as the history has it. Only the
     * administrator's Diagnostics screen is for it, and it is never saved, but that screen is what
     * gets photographed and sent to whoever helps, and its PIN is optional. The password tells them
     * nothing; the server, port, user name and stream number, which do, all stay. The whole link is
     * in Settings → Playlists, and "Check this channel" opens the channel's own address, not this.
     */
    val channelUrl: String? = null,
    val reachable: Boolean? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val frameRate: Float = 0f,
    val videoBitrate: Int = 0,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val videoDecoder: String? = null,
    val hardwareDecoding: Boolean? = null,
    val bufferedMs: Long = 0L,
    val bandwidthBps: Long = 0L,
    val droppedFrames: Int = 0,
    val bufferingEvents: Int = 0,
    val recoveryCount: Int = 0,
    val startupTimeMs: Long = 0L,
    /** What Preferences → Even out the volume is doing to the channel playing: "Off", or its gain. */
    val volumeLevelling: String = "—",
    val playbackState: String = "IDLE"
)

/** A persisted diagnostic history entry (REQ-DIA-004: investigate intermittent problems). */
@Serializable
data class DiagnosticsEvent(
    val timestampMs: Long,
    val channelName: String?,
    val category: String,
    val message: String
) {
    /**
     * This event with the password of every address in it hidden (hidePasswordsIn), as the history
     * keeps it (REQ-SEC). Not only a channel's address holds one: so can an error's text, and the
     * channel's name, which is its address when the playlist gives it none.
     */
    fun withPasswordsHidden(): DiagnosticsEvent {
        val name = channelName?.let(::hidePasswordsIn)
        val text = hidePasswordsIn(message)
        return if (name == channelName && text == message) this else copy(channelName = name, message = text)
    }
}
