package com.fluxtv.app.data.model

import kotlinx.serialization.Serializable

/** Live technical snapshot of the current playback, shown only in the admin Diagnostics screen (§21). */
data class DiagnosticsSnapshot(
    val channelName: String? = null,
    val channelUrl: String? = null,
    val reachable: Boolean? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val frameRate: Float = 0f,
    /** Whether [frameRate] was measured from the picture, the stream not saying it (FrameRateEstimator). */
    val frameRateMeasured: Boolean = false,
    val videoBitrate: Int = 0,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val videoDecoder: String? = null,
    val hardwareDecoding: Boolean? = null,
    /** [videoDecoder] was kept from the channel before (Media3 reused it), not started for this one. */
    val videoDecoderKept: Boolean = false,
    /** The sound's decoder; null when there is none, the sound being passed through (see [soundOutput]). */
    val audioDecoder: String? = null,
    /** [audioDecoder] was kept from the channel before, as [videoDecoderKept]. */
    val audioDecoderKept: Boolean = false,
    /** How the sound leaves FluxTV: "PCM, 48 kHz, 2 channels", "AC-3 passed through undecoded…" (SoundOutput). */
    val soundOutput: String? = null,
    /** The sound is passed through undecoded, so it has no decoder here. */
    val soundPassedThrough: Boolean = false,
    val bufferedMs: Long = 0L,
    val bandwidthBps: Long = 0L,
    val droppedFrames: Int = 0,
    val bufferingEvents: Int = 0,
    val recoveryCount: Int = 0,
    val startupTimeMs: Long = 0L,
    /**
     * How long the channel took to show its first picture after it was asked for (MotionTV): usually
     * a little less than [startupTimeMs], the picture showing still before it plays on; more with a
     * decoder slow to start. 0 until the picture shows.
     */
    val pictureTimeMs: Long = 0L,
    /** What is typical of the last channels tuned ([pictureTimesCounted] of them): see PictureTimes. */
    val typicalPictureTimeMs: Long = 0L,
    val pictureTimesCounted: Int = 0,
    /**
     * The last start, step by step (MotionTV): each request to the provider until it answered with
     * video, then the first picture and playing, as lines of what and how long (StartSteps.rows).
     */
    val startSteps: List<Pair<String, String>> = emptyList(),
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
)
