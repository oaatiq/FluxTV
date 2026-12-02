package com.fluxtv.app.playback

import android.app.ActivityManager
import android.content.Context
import android.os.LocaleList
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * The player for films and episodes (Movies, Series), apart from live TV's: one is built when a film
 * starts and released when it is left, while live TV is stopped, so the two never hold a decoder or a
 * connection to the provider at the same time.
 *
 * Like live TV's: the same HTTP client, FFmpeg for the sound formats the device has no decoder of its
 * own for (AC-3, E-AC-3 and DTS are common in films), the buffer capped by size on low-memory boxes,
 * and the picture height Preferences allows. Unlike it: a provider busy with the account is asked
 * again a few times, with pauses, before the film fails ([VodLoadErrorPolicy]), as nothing else would
 * ask again; and the player keeps its place to be seeked in (10 s back, 30 s forward), quickly: the
 * last 15 s stay in memory, and a seek lands on a nearby keyframe. The sound in the device's own
 * language comes first when a film has several.
 */
object VodPlayerFactory {

    const val SEEK_BACK_MS = 10_000L
    const val SEEK_FORWARD_MS = 30_000L
    private const val BACK_BUFFER_MS = 15_000
    private const val SEEK_TOLERANCE_US = 2_000_000L

    fun create(
        context: Context,
        httpClient: () -> OkHttpClient,
        userAgent: String,
        maxVideoHeight: Int,
        pauseOnNoisyAudio: Boolean
    ): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            // Starts once 1 s is in, after a seek too; after a stall it waits for 2.5 s, so a weak line
            // does not stall again straight away. 30 to 60 s ahead, as live TV.
            .setBufferDurationsMs(30_000, 60_000, 1_000, 2_500)
            // The last 15 s stay in memory: 10 s back is instant, without asking the provider again.
            .setBackBuffer(BACK_BUFFER_MS, /* retainBackBufferFromKeyframe = */ true)
            .apply {
                val heapMb = context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 0
                if (heapMb in 1..PlayerFactory.LOW_MEMORY_HEAP_MB) {
                    setTargetBufferBytes(heapMb / 4 * 1024 * 1024)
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

        val renderers = DefaultRenderersFactory(context)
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
