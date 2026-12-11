package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.common.util.Util
import java.util.Locale

/**
 * How the sound leaves FluxTV, from the sound output Media3 opens for a channel (AudioSink's
 * AudioTrackConfig), in words for the history and the Diagnostics page: "PCM, 48 kHz, 2 channels"
 * for sound decoded here, "AC-3 passed through undecoded, 48 kHz, 6 channels" for sound sent as it
 * came to the TV set or an amplifier, which decodes it. A channel whose sound goes wrong on one TV
 * and not on another is often one passed through on one and decoded on the other.
 */
object SoundOutput {

    /** Sound sent on undecoded, for the TV set or an amplifier to decode: not PCM, nor handed to Android's offload. */
    fun passedThrough(encoding: Int, offload: Boolean): Boolean = !offload && !Util.isEncodingLinearPcm(encoding)

    fun describe(encoding: Int, sampleRate: Int, channelMask: Int, offload: Boolean, tunneling: Boolean): String {
        val pcm = Util.isEncodingLinearPcm(encoding)
        val how = when {
            pcm -> "PCM"
            offload -> "${encodingName(encoding)} decoded by the device's sound processor (offload)"
            else -> "${encodingName(encoding)} passed through undecoded"
        }
        // An output channel mask (AudioFormat.CHANNEL_OUT_…) has one bit per loudspeaker.
        val channels = Integer.bitCount(channelMask)
        return listOfNotNull(
            how,
            sampleRate.takeIf { it > 0 }?.let { "${kiloHertz(it)} kHz" },
            when {
                channels == 1 -> "1 channel"
                channels > 1 -> "$channels channels"
                else -> null
            },
            "tunneled".takeIf { tunneling }
        ).joinToString(", ")
    }

    private fun encodingName(encoding: Int): String = when (encoding) {
        C.ENCODING_AC3 -> "AC-3"
        C.ENCODING_E_AC3 -> "E-AC-3"
        C.ENCODING_E_AC3_JOC -> "E-AC-3 (Atmos)"
        C.ENCODING_AC4 -> "AC-4"
        C.ENCODING_DTS -> "DTS"
        C.ENCODING_DTS_HD -> "DTS-HD"
        C.ENCODING_DTS_UHD_P2 -> "DTS:X"
        C.ENCODING_DOLBY_TRUEHD -> "Dolby TrueHD"
        C.ENCODING_MP3 -> "MP3"
        C.ENCODING_AAC_LC, C.ENCODING_AAC_HE_V1, C.ENCODING_AAC_HE_V2, C.ENCODING_AAC_XHE, C.ENCODING_AAC_ELD,
        C.ENCODING_AAC_ER_BSAC -> "AAC"
        C.ENCODING_OPUS -> "Opus"
        else -> "Encoding $encoding"
    }

    /** 48000 as "48", 44100 as "44.1". */
    private fun kiloHertz(rate: Int): String =
        if (rate % 1000 == 0) (rate / 1000).toString() else String.format(Locale.ROOT, "%.1f", rate / 1000.0)
}
