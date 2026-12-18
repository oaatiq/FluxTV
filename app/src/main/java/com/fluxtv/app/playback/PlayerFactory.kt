package com.fluxtv.app.playback

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.DefaultMediaCodecAdapterFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import com.fluxtv.app.ffmpegvideo.FfmpegVideoRenderer
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Builds a reliability-tuned ExoPlayer.
 *
 * Buffering favors uninterrupted viewing over low latency (REQ-BUF-001/002): a large 30–60s buffer,
 * capped by size at a quarter of the app's heap ([bufferBytes]), with a short pre-roll (1.5 s) so
 * channels start fast (REQ-START-004).
 * Adaptive track selection is on by default and can be capped by the administrator (REQ-ADP).
 * Decoder fallback is enabled so one unsupported track doesn't kill playback (REQ-PLAY-003,
 * REQ-REL-004). The sound goes through [EvenVolumeAudioProcessor], which evens out the volume between
 * channels when Preferences has it on.
 */
object PlayerFactory {

    /**
     * At or below this Java heap per app (ActivityManager.memoryClass), memory is short: a film's
     * buffer keeps nothing played (VodPlayerFactory), and Movies and Series keep less of the
     * catalogue in memory.
     */
    const val LOW_MEMORY_HEAP_MB = 192

    /** How much a channel buffers again after a stall before it goes on (see the load control below). */
    const val BUFFER_AFTER_STALL_MS = 5_000

    data class Bundle(
        val player: ExoPlayer,
        val httpDataSourceFactory: OkHttpDataSource.Factory,
        val trackSelector: DefaultTrackSelector,
        val bandwidthMeter: DefaultBandwidthMeter,
        val channelSwitch: ChannelSwitchSignal,
        val evenVolume: EvenVolumeAudioProcessor,
        val received: ReceivedData,
        val calls: ChannelCalls
    )

    /**
     * Makes a channel's requests to the provider, through [client], and closes those of a load that
     * has been replaced ([closeOlder]). Media3 lets go of a replaced load by marking it cancelled,
     * which a request waiting on a provider that sends nothing only notices once its read times out,
     * 30 s later. Until then the provider counts the connection as a TV still watching: on a
     * subscription allowed one connection at a time, the next try at a channel that had gone silent
     * was refused (HTTP 403, 458 or 509), and the channel could not come back for those 30 s.
     * Closing the request ends the connection at once.
     *
     * It also tells which requests the provider has taken and not answered yet ([unansweredForMs]),
     * whether one made before a given moment is still open ([openFromBefore]), and tells [timeline]
     * how each went (Diagnostics' start steps, MotionTV).
     * [clock]: milliseconds, for how long they have waited.
     */
    class ChannelCalls(
        private val client: () -> OkHttpClient,
        private val clock: () -> Long = SystemClock::elapsedRealtime,
        private val timeline: StartTimeline? = null
    ) : Call.Factory {
        private val made = ArrayList<Pair<Int, WeakReference<Call>>>()
        private var load = 0

        /** Requests sent to the provider and not answered yet, with when each was sent; under made's lock. */
        private val unanswered = HashMap<Call, Long>()

        /** Requests started and not ended yet, answered or not, with when each started; under made's lock. */
        private val open = HashMap<Call, Long>()

        /** [client]'s client, and the same with [answers] told of every request ([watchedClient]). */
        private var base: OkHttpClient? = null
        private var watched: OkHttpClient? = null

        /**
         * Notes each request from when it has been sent until its answer's headers have come in, or
         * the request ends without them. A redirect is a second request in the same call, waited
         * for in its turn.
         */
        private val answers = object : EventListener() {
            override fun requestHeadersEnd(call: Call, request: Request) {
                synchronized(made) { unanswered[call] = clock() }
            }

            override fun responseHeadersStart(call: Call) = answered(call)
            override fun responseFailed(call: Call, ioe: IOException) = answered(call)

            override fun callEnd(call: Call) {
                answered(call)
                ended(call)
            }

            override fun callFailed(call: Call, ioe: IOException) {
                answered(call)
                ended(call)
                timeline?.failed(call, clock())
            }

            override fun canceled(call: Call) {
                answered(call)
                ended(call)
                timeline?.failed(call, clock())
            }

            override fun callStart(call: Call) {
                synchronized(made) { open[call] = clock() }
                // A channel playing asks for a playlist every few seconds: none of it once its start is told.
                val t = timeline?.takeUnless { it.told } ?: return
                val number = synchronized(made) { made.firstOrNull { it.second.get() === call }?.first } ?: return
                t.requestStarted(number, call, call.request().url.host, clock())
            }

            override fun dnsStart(call: Call, domainName: String) {
                timeline?.connecting(call, clock())
            }

            override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
                timeline?.connecting(call, clock())
            }

            override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) {
                timeline?.connected(call, clock())
            }

            override fun connectFailed(
                call: Call,
                inetSocketAddress: InetSocketAddress,
                proxy: Proxy,
                protocol: Protocol?,
                ioe: IOException
            ) {
                timeline?.connected(call, clock())
            }

            override fun responseHeadersEnd(call: Call, response: Response) {
                val url = response.request.url
                timeline?.answered(call, clock(), response.code, url.host, response.header("Content-Type"), url.encodedPath)
            }

            private fun answered(call: Call) {
                synchronized(made) { unanswered.remove(call) }
            }

            private fun ended(call: Call) {
                synchronized(made) { open.remove(call) }
            }
        }

        override fun newCall(request: Request): Call {
            val call = watchedClient().newCall(request)
            synchronized(made) {
                made.removeAll { it.second.get() == null }
                made.add(load to WeakReference(call))
            }
            return call
        }

        /**
         * How long the newest load's oldest unanswered request has waited for the provider's answer,
         * or null when none is waiting. A provider answers within a second or a few; one that holds
         * a request is starting the channel's source for its first viewer, or about to answer that
         * it has nothing (FluxPlayerController.startBufferingWatchdog waits for that answer).
         */
        fun unansweredForMs(): Long? = synchronized(made) {
            made.asSequence()
                .filter { it.first == load }
                .mapNotNull { (_, call) -> call.get()?.let(unanswered::get) }
                .minOrNull()
                ?.let { clock() - it }
        }

        /**
         * Whether a request of the newest load that started before [timeMs] ([clock]'s time) is still
         * open: waiting for its answer, or with its answer not read to the end. A plain stream is one
         * such request for as long as it plays; an HLS or DASH channel makes one for each segment and
         * playlist, a separate sound track's beside the picture's. The controller asks after a stop to
         * load that came soon after Android moved to another network: a request from before the move
         * is most likely stuck on the network that stopped carrying data
         * (FluxPlayerController.stalledOnOldNetwork).
         */
        fun openFromBefore(timeMs: Long): Boolean = synchronized(made) {
            made.any { (number, call) -> number == load && call.get()?.let(open::get)?.let { it < timeMs } == true }
        }

        /** The client to make requests with: built again only when [client] gives another. */
        private fun watchedClient(): OkHttpClient {
            val current = client()
            synchronized(made) {
                if (current !== base || watched == null) {
                    base = current
                    // It shares the connections and threads of the one it is built from.
                    watched = current.newBuilder().eventListener(answers).build()
                }
                return watched!!
            }
        }

        /** The requests made from now on are a new load's; its number, for [closeOlder]. */
        fun nextLoad(): Int = synchronized(made) { ++load }

        /**
         * Closes the requests of the loads before [load]. Called once the player has been handed what
         * replaces them, so that it has let go of them before their reads fail.
         */
        fun closeOlder(load: Int) {
            val older = ArrayList<Call>()
            synchronized(made) {
                val each = made.iterator()
                while (each.hasNext()) {
                    val (number, call) = each.next()
                    if (number < load) {
                        call.get()?.let(older::add)
                        each.remove()
                    }
                }
            }
            older.forEach { it.cancel() }
        }

        /** Closes every request made so far, once the player has stopped or been released. */
        fun closeAll() = closeOlder(nextLoad())
    }

    /**
     * What has come in from the provider: how many times it answered a request for the channel
     * ([opened], counted once its HTTP headers say yes; an error status is not counted) and the bytes
     * after those answers ([bytes]). The controller compares them over a channel's first seconds to
     * tell a provider that answers and then sends nothing from one that sends slowly
     * (FluxPlayerController.startNoDataWatch). Counted on Media3's loading threads.
     */
    class ReceivedData(
        private val timeline: StartTimeline? = null,
        private val clock: () -> Long = SystemClock::elapsedRealtime
    ) : TransferListener {
        private val answers = AtomicInteger()
        private val received = AtomicLong()

        val opened: Int get() = answers.get()
        val bytes: Long get() = received.get()

        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            if (isNetwork) answers.incrementAndGet()
        }

        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (!isNetwork) return
            received.addAndGet(bytesTransferred.toLong())
            // A volatile read per chunk once the start's first media bytes are in (MotionTV only).
            val t = timeline ?: return
            if (!t.bytesSeen) t.bytesIn(clock())
        }

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }

    /**
     * How much a channel's buffer may hold where apps get [heapMb] MB of Java heap, where the buffer is
     * kept: a quarter of it, on every device. Null when the heap is not known (0): Media3's own cap
     * then, about 140 MB.
     *
     * The cap wins over the 30 s the buffer otherwise keeps at least. Kept by time alone, as it used
     * to be above 192 MB, a high-bitrate channel could fill whatever 30 s took: about 190 MB at
     * 50 Mbit/s, more than a 256 MB heap has beside the rest of FluxTV, enough to close the app for
     * want of memory. A quarter of a 256 MB heap still holds 30 s of anything up to about 17 Mbit/s
     * (any HD channel); a 4K one gets less time ahead, rather than a crash.
     */
    internal fun bufferBytes(heapMb: Int): Int? = if (heapMb > 0) heapMb / 4 * 1024 * 1024 else null

    /**
     * [httpClient]: the client the playlist downloads use too (see AppContainer).
     * [pauseOnNoisyAudio]: pause when the sound loses its output (headphones unplugged); phones only.
     * [onSoundRealigned]: a plain MPEG-TS channel's sound was stamped this far from its picture
     * (microseconds, negative: behind) and is played in step with it, or 0 once it is stamped in step
     * again (see [FollowingReader]). Called on Media3's loading thread.
     * [remembered]: the master playlists of the channels played last, answered from memory when one
     * of them is opened again ([RememberedPlaylists]). [timeline]: told how each request of a start
     * went, for Diagnostics; null where Diagnostics do not show it. [channelStarted]: whether the
     * channel last handed to the player has played since ([ChannelLoadErrorPolicy]); asked on
     * Media3's loading thread.
     */
    fun create(
        context: Context,
        maxVideoHeight: Int,
        pauseOnNoisyAudio: Boolean,
        httpClient: () -> OkHttpClient,
        remembered: RememberedPlaylists,
        timeline: StartTimeline? = null,
        channelStarted: () -> Boolean = { true },
        /** A video decoder's flush outlasted [BackgroundFlushAdapter.SLOW_FLUSH_MS] (on the player's thread). */
        onSlowFlush: (decoderName: String, releasedAnyway: Boolean) -> Unit = { _, _ -> },
        onSoundRealigned: (Long) -> Unit = {}
    ): Bundle {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 60_000,
                // A channel starts once 1.5 s is in. At 2.5 s, one the server sends at the live rate
                // (plain MPEG-TS) took up to a second longer to start. After a stall it waits for 5 s,
                // so a weak connection does not stall again straight away.
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ BUFFER_AFTER_STALL_MS
            )
            .apply {
                // The buffer is held on the app's Java heap: the size cap wins over the time.
                bufferBytes(context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 0)
                    ?.let { setTargetBufferBytes(it) }
                setPrioritizeTimeOverSizeThresholds(false)
            }
            .build()

        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .apply { if (maxVideoHeight > 0) setMaxVideoSize(Int.MAX_VALUE, maxVideoHeight) }
                    .build()
            )
        }

        val bandwidthMeter = DefaultBandwidthMeter.Builder(context).build()

        // Channels go through the same OkHttp client as the playlist: one pool of connections to the
        // provider, and its timeouts (15 s to connect, 30 s between reads). Redirects between http and
        // https are followed, as before. The client is asked for at the first request, which Media3
        // makes on its loading thread, so a first tune does not build it on the main thread.
        val received = ReceivedData(timeline)
        val calls = ChannelCalls(httpClient, timeline = timeline)
        val httpDataSourceFactory = OkHttpDataSource.Factory(calls)
            .setUserAgent(DEFAULT_USER_AGENT)
            .setTransferListener(received)

        val dataSourceFactory = DefaultDataSource.Factory(context, RememberingDataSource.Factory(httpDataSourceFactory, remembered))
        // A plain stream the provider answers with an error is not asked for again at once by Media3,
        // nor an HLS playlist before the channel plays: the controller's retries, with their pauses,
        // are the only ones (ChannelLoadErrorPolicy).
        // Plain MPEG-TS whose sound is stamped far from its picture is put back in step
        // (LiveExtractorsFactory); HLS and DASH keep Media3's own extractors.
        // An HLS channel's master playlist lists the quality the player will start with first
        // (StartingVariant), so its playlist is the first asked for.
        val errorPolicy = ChannelLoadErrorPolicy(remembered::copyOnTrial, channelStarted)
        val startingVariant = StartingVariant(selector = { trackSelector.parameters }, speed = { bandwidthMeter.bitrateEstimate })
        val mediaSourceFactory = ChannelMediaSourceFactory(
            others = DefaultMediaSourceFactory(dataSourceFactory, LiveExtractorsFactory(onSoundRealigned))
                .setLoadErrorHandlingPolicy(errorPolicy),
            hls = HlsMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .setPlaylistParserFactory(startingVariant.parserFactory())
        )

        val channelSwitch = ChannelSwitchSignal()
        val evenVolume = EvenVolumeAudioProcessor()
        // Extension renderers on: FFmpeg decodes the sound formats the TV has no decoder of its own
        // for (AC-3, E-AC-3, MP2, DTS), which played with picture and no sound. A format the TV can
        // decode, or pass through to the TV set or an amplifier, still goes to the TV, which comes first.
        val renderersFactory = FreshCodecOnChannelSwitchRenderersFactory(context, channelSwitch, evenVolume, onSlowFlush)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setMediaSourceFactory(mediaSourceFactory)
            // Off on a TV, on purpose. Android counts HDMI among the outputs whose loss makes audio
            // "noisy", so on a TV box, switching the TV off or to another input could pause live TV,
            // which then stayed frozen with nothing on screen to start it again. On a phone, unplugged
            // headphones pause it rather than play it out loud, and the screen offers Play.
            .setHandleAudioBecomingNoisy(pauseOnNoisyAudio)
            .build()
            .apply {
                setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
                setWakeMode(C.WAKE_MODE_NETWORK)
                setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ true)
            }
        // What the video decoder can play, for StartingVariant: asked for on Media3's loading
        // thread, which the renderer's answer allows (it only reads what the device's decoders are).
        startingVariant.videoDecoder = (0 until player.rendererCount)
            .firstOrNull { player.getRendererType(it) == C.TRACK_TYPE_VIDEO }
            ?.let { player.getRenderer(it).capabilities }

        return Bundle(player, httpDataSourceFactory, trackSelector, bandwidthMeter, channelSwitch, evenVolume, received, calls)
    }
}

/**
 * [others] for every channel but HLS ones, which [hls] opens: DefaultMediaSourceFactory has no way to
 * give its HLS factory a playlist parser (StartingVariant). [hls] is the one DefaultMediaSourceFactory
 * would make, on the same data sources and with the same error policy; its own defaults are those
 * DefaultMediaSourceFactory gives it (subtitles parsed as the pieces are read, with the default
 * parsers). The channel's items carry nothing else DefaultMediaSourceFactory would act on (no
 * subtitles of their own, clipping or ads).
 */
internal class ChannelMediaSourceFactory(
    private val others: DefaultMediaSourceFactory,
    private val hls: HlsMediaSource.Factory
) : MediaSource.Factory {

    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory = apply {
        others.setDrmSessionManagerProvider(drmSessionManagerProvider)
        hls.setDrmSessionManagerProvider(drmSessionManagerProvider)
    }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory = apply {
        others.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        hls.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
    }

    override fun getSupportedTypes(): IntArray = others.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val item = mediaItem.localConfiguration ?: return others.createMediaSource(mediaItem)
        return if (Util.inferContentTypeForUriAndMimeType(item.uri, item.mimeType) == C.CONTENT_TYPE_HLS) {
            hls.createMediaSource(mediaItem)
        } else {
            others.createMediaSource(mediaItem)
        }
    }
}

/**
 * Raised by [FluxPlayerController] when it loads a new channel and cleared once playback is ready, so
 * the video renderer can tell a channel switch from an in-stream (adaptive bitrate) resolution change.
 */
class ChannelSwitchSignal {
    @Volatile
    var pending = false
}

/**
 * Why a channel switch has the video renderer build a new decoder in place of [decoderName]: a
 * [DecoderReuseEvaluation] discard reason, or null to keep it as ExoPlayer would.
 *
 * - An MStar decoder ([keepsLastChannelsScaling]) when the new channel's picture has another size:
 *   kept, it shows the new channel at the last one's scaling, zoomed in when the new one is smaller.
 *   Same-size zaps keep it.
 * - A software decoder, whatever the size: usually the fallback after the hardware one failed to
 *   start (often because it was still busy); kept, it would decode every channel after it on the CPU.
 *   A new channel builds a fresh one, which tries hardware first. Where a format only has a software
 *   decoder, that costs one decoder start per zap.
 */
internal fun freshDecoderReason(
    decoderName: String,
    softwareOnly: Boolean,
    oldWidth: Int,
    oldHeight: Int,
    newWidth: Int,
    newHeight: Int
): Int? = scalingDiscardReason(decoderName, oldWidth, oldHeight, newWidth, newHeight)
    ?: if (softwareOnly) DecoderReuseEvaluation.DISCARD_REASON_APP_OVERRIDE else null

/**
 * Why the next stream (a channel, a film, an episode) has the video renderer build a new decoder in
 * place of [decoderName] for a picture of another size: an MStar decoder ([keepsLastChannelsScaling])
 * would show it at the last one's scaling. Null to keep it as ExoPlayer would.
 */
internal fun scalingDiscardReason(decoderName: String, oldWidth: Int, oldHeight: Int, newWidth: Int, newHeight: Int): Int? =
    if (keepsLastChannelsScaling(decoderName) && (oldWidth != newWidth || oldHeight != newHeight)) {
        DecoderReuseEvaluation.DISCARD_REASON_VIDEO_RESOLUTION_CHANGED
    } else {
        null
    }

/**
 * MStar's TV decoders (`OMX.MS.…`, the MiTV's OMX.MS.AVC.Decoder) keep the output scaling of the
 * picture size they started with when they are kept for a picture of another size. Every other
 * decoder is trusted with a new size, as ExoPlayer trusts it when a stream changes quality.
 */
internal fun keepsLastChannelsScaling(decoderName: String): Boolean =
    decoderName.startsWith("OMX.MS.", ignoreCase = true)

/**
 * A channel switch keeps the video decoder, as ExoPlayer does, a new picture size included; only the
 * decoders [freshDecoderReason] names are replaced. A new decoder costs time on every zap that has
 * one, and on some TVs a hardware decoder asked for right after the last one was let go is still
 * busy, which leaves the channel on a software decoder. Resolution changes inside one stream are left
 * to ExoPlayer.
 *
 * The MediaCodec renderer is followed by an FFmpeg one, which claims MPEG-2 video only. The track
 * selector picks the MediaCodec renderer first wherever the TV has a decoder for the format, and
 * this bundled software decoder only where it has none (some sets have no MPEG-2 decoder of their
 * own).
 *
 * Its audio sink is the default one with [evenVolume] added to the sound's path, for the TV's own
 * decoders and FFmpeg alike.
 */
private class FreshCodecOnChannelSwitchRenderersFactory(
    context: Context,
    private val channelSwitch: ChannelSwitchSignal,
    private val evenVolume: EvenVolumeAudioProcessor,
    private val onSlowFlush: (decoderName: String, releasedAnyway: Boolean) -> Unit
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(evenVolume))
        .build()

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
            object : MediaCodecVideoRenderer(
                context,
                // The decoder is emptied on a channel change without holding up the next channel.
                BackgroundFlushAdapter.Factory(DefaultMediaCodecAdapterFactory(context), onSlowFlush),
                mediaCodecSelector,
                allowedVideoJoiningTimeMs,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
            ) {
                override fun canReuseCodec(
                    codecInfo: MediaCodecInfo,
                    oldFormat: Format,
                    newFormat: Format
                ): DecoderReuseEvaluation {
                    val evaluation = super.canReuseCodec(codecInfo, oldFormat, newFormat)
                    if (!channelSwitch.pending || evaluation.result == DecoderReuseEvaluation.REUSE_RESULT_NO) {
                        return evaluation
                    }
                    val discardReason = freshDecoderReason(
                        codecInfo.name,
                        codecInfo.softwareOnly,
                        oldFormat.width,
                        oldFormat.height,
                        newFormat.width,
                        newFormat.height
                    ) ?: return evaluation
                    return DecoderReuseEvaluation(
                        codecInfo.name,
                        oldFormat,
                        newFormat,
                        DecoderReuseEvaluation.REUSE_RESULT_NO,
                        discardReason
                    )
                }
            }
        )
        // The bundled FFmpeg software decoder, for MPEG-2 video where the TV has no hardware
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
