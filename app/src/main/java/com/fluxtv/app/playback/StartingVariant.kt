package com.fluxtv.app.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelectionUtil
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.io.InputStream

/**
 * An HLS channel's master playlist with the quality the player will start with listed first, so that
 * its playlist is the first one asked for.
 *
 * Media3 asks for the playlist of the quality listed first as soon as it has read the master
 * playlist, before it chooses a quality by the measured speed; when it chooses another, that one's
 * playlist is asked for only after the first has come. Where the quality listed first is not the
 * one chosen (a lower one, often), a start waits for a playlist it does not use. In the starts of
 * 2026-12-14 (an Android phone, three HLS channels through a redirect) the playlist after the
 * master playlist took 103 to 180 ms, and the next was asked for only once it had come: Télé Maroc
 * asked for one at 1,852 ms, then for two more at 1,988 ms, most likely the quality it played and
 * its sound's.
 *
 * The quality moved to the top is the one Media3 itself would choose ([startingIndex]): the same
 * rules as its track selector and adaptive selection, on the same settings ([selector]), the same
 * speed estimate ([speed]) and what this device's video decoder can play ([videoDecoder]). Where
 * the outcome is not certain the master playlist is left as it came, so a guess can never add a
 * request where the first quality listed was the right one. Nothing else in it changes: every
 * quality is still there, for Media3 to change to as the speed changes, and nothing more is asked of
 * the provider.
 */
class StartingVariant(
    private val selector: () -> DefaultTrackSelector.Parameters,
    private val speed: () -> Long
) {
    /** The video renderer's capabilities, once the player is built; nothing is moved before. */
    @Volatile
    var videoDecoder: RendererCapabilities? = null

    /** [playlist] with the quality Media3 will start with first, or as it is. */
    fun firstChosen(playlist: HlsMultivariantPlaylist): HlsMultivariantPlaylist {
        val decoder = videoDecoder ?: return playlist
        val index = runCatching {
            startingIndex(playlist, selector(), speed()) { decoder.supportsFormat(it) }
        }.getOrNull() ?: return playlist
        return if (index > 0) withFirst(playlist, index) else playlist
    }

    /** The HLS playlist parsers of a channel, with [firstChosen] applied to its master playlist. */
    fun parserFactory(): HlsPlaylistParserFactory = object : HlsPlaylistParserFactory {
        private val parsers = DefaultHlsPlaylistParserFactory()

        override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> {
            val parser = parsers.createPlaylistParser()
            return ParsingLoadable.Parser { uri: Uri, input: InputStream ->
                when (val playlist = parser.parse(uri, input)) {
                    is HlsMultivariantPlaylist -> firstChosen(playlist)
                    else -> playlist
                }
            }
        }

        override fun createPlaylistParser(
            multivariantPlaylist: HlsMultivariantPlaylist,
            previousMediaPlaylist: HlsMediaPlaylist?
        ): ParsingLoadable.Parser<HlsPlaylist> = parsers.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist)
    }

    companion object {
        /** A quality whose bitrate is this close to the speed it is weighed against could go either way. */
        internal const val TOO_CLOSE = 0.05f

        /** The share of a picture's size a quality must fill to count as filling the screen (Media3's). */
        private const val FILLS_SCREEN = 0.98f

        /** A frame rate the track selector counts as known and smooth (Media3's). */
        private const val MIN_REASONABLE_FRAME_RATE = 10f

        /**
         * The index in [playlist]'s variants of the quality Media3 will start with, given the track
         * selector's [params], the speed estimate [bitsPerSecond] and the video decoder's [support]
         * of a format; null where that is not certain.
         *
         * Media3 (1.5) keeps the variants with video. Its track selector (DefaultTrackSelector) makes
         * the ones this device decodes, that fit the screen and the size limit, and that it can change
         * between, one adaptive selection; its AdaptiveTrackSelection then starts with the highest
         * bitrate at most 0.7 of the estimate, or the lowest. Left to Media3 (null): a playlist with
         * a quality without video, without a size, of another codec or of I-frames only; frame rates
         * or roles told for some qualities and not others; codecs that keep Media3 from preparing
         * from the master playlist alone; sound that can change quality, which takes its share of
         * the speed; settings that choose otherwise (sound only, fixed or preferred tracks, least
         * sizes); qualities this device plays but cannot change between, or on decoders of different
         * kinds; and a bitrate within [TOO_CLOSE] of what is weighed.
         */
        internal fun startingIndex(
            playlist: HlsMultivariantPlaylist,
            params: DefaultTrackSelector.Parameters,
            bitsPerSecond: Long,
            support: (Format) -> Int
        ): Int? {
            val variants = playlist.variants
            if (variants.size < 2 || !followsBandwidth(params)) return null
            val audioNames = playlist.audios.map { it.name }
            if (audioNames.size != audioNames.toSet().size) return null
            val formats = variants.map { video(it.format, audioRenditions = playlist.audios.isNotEmpty()) ?: return null }
            if (formats.map { it.sampleMimeType }.toSet().size != 1) return null
            // The track selector weighs a known frame rate and the role before the limits: told for
            // some qualities and not others, a quality over the limits could win.
            if (formats.map { it.frameRate >= MIN_REASONABLE_FRAME_RATE }.toSet().size != 1) return null
            if (formats.map { it.roleFlags }.toSet().size != 1) return null

            val retain = pixelsToRetain(formats, params)
            val supports = formats.map(support)
            val required = if (params.allowVideoNonSeamlessAdaptiveness) {
                RendererCapabilities.ADAPTIVE_NOT_SEAMLESS or RendererCapabilities.ADAPTIVE_SEAMLESS
            } else {
                RendererCapabilities.ADAPTIVE_SEAMLESS
            }
            val playable = formats.indices.filter {
                RendererCapabilities.getFormatSupport(supports[it]) == C.FORMAT_HANDLED && withinLimits(formats[it], params, retain)
            }
            if (playable.isEmpty()) return null
            if (playable.size == 1) return playable[0]
            // Several: one adaptive selection, if Media3 may change between all of them.
            if (playable.any { (supports[it] and required) == 0 }) return null
            val decoders = playable.map {
                RendererCapabilities.getDecoderSupport(supports[it]) to RendererCapabilities.getHardwareAccelerationSupport(supports[it])
            }
            if (decoders.toSet().size != 1) return null

            // As AdaptiveTrackSelection weighs it, at normal speed: the bandwidth fraction of the estimate.
            val weighed = (bitsPerSecond * AdaptiveTrackSelection.DEFAULT_BANDWIDTH_FRACTION).toLong()
            if (playable.any { kotlin.math.abs(formats[it].bitrate - weighed) <= weighed * TOO_CLOSE }) return null
            // Highest bitrate first, the earlier listed first among equals, as Media3 sorts them.
            val byBitrate = playable.sortedByDescending { formats[it].bitrate }
            return byBitrate.firstOrNull { formats[it].bitrate <= weighed } ?: byBitrate.last()
        }

        /** Settings under which the track selector chooses by more than the speed and the screen. */
        private fun followsBandwidth(params: DefaultTrackSelector.Parameters): Boolean =
            params.overrides.isEmpty() &&
                C.TRACK_TYPE_VIDEO !in params.disabledTrackTypes &&
                !params.forceLowestBitrate &&
                !params.forceHighestSupportedBitrate &&
                params.preferredVideoMimeTypes.isEmpty() &&
                params.preferredVideoRoleFlags == 0 &&
                params.minVideoWidth <= 0 &&
                params.minVideoHeight <= 0 &&
                params.minVideoFrameRate <= 0 &&
                params.minVideoBitrate <= 0

        /**
         * The video format Media3 makes of a variant (HlsMediaPeriod.deriveVideoFormat), or null for
         * one this does not weigh: no single video codec, no size or bitrate, or codecs that keep
         * Media3 from preparing from the master playlist alone, whichever variant comes first.
         */
        private fun video(variant: Format, audioRenditions: Boolean): Format? {
            val codecs = variant.codecs ?: return null
            if (Util.getCodecCountOfType(codecs, C.TRACK_TYPE_VIDEO) != 1) return null
            val audioCodecs = Util.getCodecCountOfType(codecs, C.TRACK_TYPE_AUDIO)
            if (audioCodecs > 1 || (audioCodecs == 0 && audioRenditions)) return null
            if (variant.width <= 0 || variant.height <= 0 || variant.bitrate == Format.NO_VALUE) return null
            if ((variant.roleFlags and C.ROLE_FLAG_TRICK_PLAY) != 0) return null
            val videoCodecs = Util.getCodecsOfType(codecs, C.TRACK_TYPE_VIDEO) ?: return null
            return Format.Builder()
                .setId(variant.id)
                .setContainerMimeType(variant.containerMimeType)
                .setSampleMimeType(MimeTypes.getMediaMimeType(videoCodecs) ?: return null)
                .setCodecs(videoCodecs)
                .setAverageBitrate(variant.averageBitrate)
                .setPeakBitrate(variant.peakBitrate)
                .setWidth(variant.width)
                .setHeight(variant.height)
                .setFrameRate(variant.frameRate)
                .setSelectionFlags(variant.selectionFlags)
                .setRoleFlags(variant.roleFlags)
                .build()
        }

        /**
         * The most pixels a quality may have for the screen (DefaultTrackSelector's): those of the
         * smallest that fills it, all of them when none does or the screen is not known.
         */
        private fun pixelsToRetain(formats: List<Format>, params: DefaultTrackSelector.Parameters): Int {
            if (params.viewportWidth == Int.MAX_VALUE || params.viewportHeight == Int.MAX_VALUE) return Int.MAX_VALUE
            var retain = Int.MAX_VALUE
            for (format in formats) {
                val fit = TrackSelectionUtil.getMaxVideoSizeInViewport(
                    params.viewportOrientationMayChange, params.viewportWidth, params.viewportHeight, format.width, format.height
                )
                val pixels = format.width * format.height
                if (format.width >= (fit.x * FILLS_SCREEN).toInt() && format.height >= (fit.y * FILLS_SCREEN).toInt() && pixels < retain) {
                    retain = pixels
                }
            }
            return retain
        }

        private fun withinLimits(format: Format, params: DefaultTrackSelector.Parameters, retain: Int): Boolean =
            (retain == Int.MAX_VALUE || format.width * format.height <= retain) &&
                format.width <= params.maxVideoWidth &&
                format.height <= params.maxVideoHeight &&
                (format.frameRate == Format.NO_VALUE.toFloat() || format.frameRate <= params.maxVideoFrameRate) &&
                format.bitrate <= params.maxVideoBitrate

        /** [playlist] with its variant [index] first, the others after it in their order. */
        internal fun withFirst(playlist: HlsMultivariantPlaylist, index: Int): HlsMultivariantPlaylist {
            val variants = playlist.variants
            val reordered = listOf(variants[index]) + variants.filterIndexed { i, _ -> i != index }
            return HlsMultivariantPlaylist(
                playlist.baseUri,
                playlist.tags,
                reordered,
                playlist.videos,
                playlist.audios,
                playlist.subtitles,
                playlist.closedCaptions,
                playlist.muxedAudioFormat,
                playlist.muxedCaptionFormats,
                playlist.hasIndependentSegments,
                playlist.variableDefinitions,
                playlist.sessionKeyDrmInitData
            )
        }
    }
}
