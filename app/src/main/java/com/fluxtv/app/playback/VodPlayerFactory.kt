package com.fluxtv.app.playback

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.LocaleList
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import com.fluxtv.app.ffmpegvideo.FfmpegVideoRenderer
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * The player for films and episodes (Movies, Series), apart from live TV's: one is built when a film
 * starts and released when it is left, while live TV is stopped, so the two never hold a decoder or a
 * connection to the provider at the same time.
 *
 * Like live TV's: the same HTTP client, FFmpeg for the sound formats the device has no decoder of its
 * own for (AC-3, E-AC-3 and DTS are common in films), the buffer capped at a quarter of the heap, and
 * the picture height Preferences allows, and an MStar TV's decoder not kept for a picture of another
 * size ([FilmVideoRenderer]). Unlike it: a provider busy with the account is asked again a
 * few times, with pauses, before the film fails ([VodLoadErrorPolicy]), as nothing else would ask
 * again; and the player keeps its place to be seeked in (10 s back, 30 s forward), quickly: the last
 * seconds played stay in memory where the heap has room for them ([bufferPlan]), and a seek lands on
 * a nearby keyframe. The sound in the device's own language comes first when a film has several.
 */
object VodPlayerFactory {

    const val SEEK_BACK_MS = 10_000L
    const val SEEK_FORWARD_MS = 30_000L
    private const val BACK_BUFFER_MS = 15_000
    private const val SEEK_TOLERANCE_US = 2_000_000L

    /** A high-bitrate film, 25 Mbit/s, in bytes a second: what [bufferPlan] sizes what was played by. */
    private const val HIGH_BITRATE_BYTES_PER_S = 25_000_000L / 8

    /**
     * How much a film keeps in memory: [targetBytes] at most (null: Media3's own cap, about 140 MB),
     * of which the last [backBufferMs] played.
     */
    internal data class BufferPlan(val targetBytes: Int?, val backBufferMs: Int)

    /**
     * The [BufferPlan] for a device whose apps get [heapMb] MB of Java heap (0: not known), where the
     * buffer is held.
     *
     * The buffer is capped at a quarter of the heap on every device, as live TV's
     * ([PlayerFactory.bufferBytes]). Above [PlayerFactory.LOW_MEMORY_HEAP_MB] it used to be capped by
     * Media3 alone, at about 140 MB: more than half of a 256 MB heap, beside the rest of FluxTV.
     *
     * What was played counts against the cap too, and is kept by time, not by size: the higher the
     * film's bitrate, the more of the cap its last seconds take, and the less is left ahead. A
     * high-bitrate film's last 15 s (about 45 MB at 25 Mbit/s) took nearly all of the 48 MB a 192 MB
     * box allows, which left a second or two ahead, and a stall at the least hiccup on the line; last
     * seconds that take the whole cap leave no room to load more, and Media3 gives the film up as
     * stuck ("Playback stuck buffering and not loading"). So they are kept only as long as a third
     * of the cap holds at 25 Mbit/s (a film up to 75 Mbit/s then still has room ahead), 15 s at
     * most. Shorter than 10 s back ([SEEK_BACK_MS]) they would not make it instant and would only
     * take room: none are kept then, and 10 s back asks the provider again, a second or so. That is
     * every heap below about 360 MB (256 MB: a 64 MB cap, whose third holds 7 s); 384 MB keeps about
     * 11 s, 512 MB about 14 s, and more the whole 15 s.
     */
    internal fun bufferPlan(heapMb: Int): BufferPlan {
        val cap = PlayerFactory.bufferBytes(heapMb) ?: return BufferPlan(targetBytes = null, backBufferMs = BACK_BUFFER_MS)
        val backMs = (cap / 3L * 1000 / HIGH_BITRATE_BYTES_PER_S).coerceAtMost(BACK_BUFFER_MS.toLong()).toInt()
        return BufferPlan(targetBytes = cap, backBufferMs = if (backMs >= SEEK_BACK_MS) backMs else 0)
    }

    fun create(
        context: Context,
        httpClient: () -> OkHttpClient,
        userAgent: String,
        maxVideoHeight: Int,
        pauseOnNoisyAudio: Boolean
    ): ExoPlayer {
        val plan = bufferPlan(context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 0)
        val loadControl = DefaultLoadControl.Builder()
            // Starts once 1 s is in, after a seek too; after a stall it waits for 2.5 s, so a weak line
            // does not stall again straight away. 30 to 60 s ahead, as live TV.
            .setBufferDurationsMs(30_000, 60_000, 1_000, 2_500)
            .setBackBuffer(plan.backBufferMs, /* retainBackBufferFromKeyframe = */ true)
            .apply {
                plan.targetBytes?.let {
                    setTargetBufferBytes(it)
                    setPrioritizeTimeOverSizeThresholds(false)
                }
            }
            .build()

        val languages = LocaleList.getDefault().let { list -> (0 until list.size()).map { list[it].language } }.distinct()
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguages(*languages.toTypedArray())
                    .apply { if (maxVideoHeight > 0) setMaxVideoSize(Int.MAX_VALUE, maxVideoHeight) }
                    .build()
            )
        }

        val http = OkHttpDataSource.Factory(Call.Factory { httpClient().newCall(it) }).setUserAgent(userAgent)
        // A file without an index (MPEG-TS, some MKV) can still be seeked in, by its bitrate.
        val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http), extractors)
            .setLoadErrorHandlingPolicy(VodLoadErrorPolicy())

        val renderers = FilmRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        return ExoPlayer.Builder(context, renderers)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(mediaSourceFactory)
            .setSeekBackIncrementMs(SEEK_BACK_MS)
            .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
            .setHandleAudioBecomingNoisy(pauseOnNoisyAudio)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true
            )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                // A seek lands on a keyframe within 2 s of where it was asked for, which needs no
                // decoding up to the exact frame: quick, where the exact frame would not be seen.
                setSeekParameters(SeekParameters(SEEK_TOLERANCE_US, SEEK_TOLERANCE_US))
                setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            }
    }
}

/**
 * Media3's renderers for films, but for the video renderer ([FilmVideoRenderer]). The MediaCodec
 * renderer is followed by an FFmpeg one, which claims MPEG-2 video only; the track selector picks
 * the MediaCodec renderer wherever the device has a decoder for the format, and this bundled
 * software decoder only where it has none.
 */
internal class FilmRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        out.add(
            FilmVideoRenderer(
                context, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback,
                eventHandler, eventListener
            )
        )
        // The bundled FFmpeg software decoder, for MPEG-2 video where the device has no hardware
        // decoder for it (the MediaCodec renderer above claims the format first when it has).
        out.add(
            FfmpegVideoRenderer(
                allowedVideoJoiningTimeMs,
                eventHandler,
                eventListener,
                DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
            )
        )
    }
}

/**
 * Media3's video renderer, but for the decoder of an MStar TV ([keepsLastChannelsScaling]): it is not
 * kept for the next film or episode when that one's picture has another size ([NextStream]). Kept,
 * it shows the next one at the last one's scaling, zoomed in when the next one is smaller, as it did
 * live TV's channels (PlayerFactory replaces it on a channel switch). Media3 builds a new decoder for a
 * larger picture by itself. A change of quality inside one film's stream is left to Media3, as on live
 * TV.
 */
internal class FilmVideoRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    allowedJoiningTimeMs: Long,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: VideoRendererEventListener
) : MediaCodecVideoRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    allowedJoiningTimeMs,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
) {
    private val nextStream = NextStream()

    override fun onStreamChanged(
        formats: Array<out Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId
    ) {
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
        nextStream.began()
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? =
        try {
            super.onInputFormatChanged(formatHolder)
        } finally {
            nextStream.formatRead()
        }

    override fun canReuseCodec(codecInfo: MediaCodecInfo, oldFormat: Format, newFormat: Format): DecoderReuseEvaluation {
        val evaluation = super.canReuseCodec(codecInfo, oldFormat, newFormat)
        if (evaluation.result == DecoderReuseEvaluation.REUSE_RESULT_NO) return evaluation
        val discardReason = nextStream.discardReason(codecInfo.name, oldFormat, newFormat) ?: return evaluation
        return DecoderReuseEvaluation(codecInfo.name, oldFormat, newFormat, DecoderReuseEvaluation.REUSE_RESULT_NO, discardReason)
    }
}

/**
 * Whether the video renderer is at the first picture format of a new stream, the next film or
 * episode, rather than at a change of quality inside one: Media3 tells the renderer of the new stream
 * ([began]) before it reads that stream's first format ([formatRead]), whatever it is. The playback
 * thread uses it.
 */
internal class NextStream {
    private var pending = false

    fun began() {
        pending = true
    }

    fun formatRead() {
        pending = false
    }

    /** Why the decoder of [decoderName] goes for [new] after [old] ([scalingDiscardReason]); null to keep it. */
    fun discardReason(decoderName: String, old: Format, new: Format): Int? =
        if (pending) scalingDiscardReason(decoderName, old.width, old.height, new.width, new.height) else null
}
