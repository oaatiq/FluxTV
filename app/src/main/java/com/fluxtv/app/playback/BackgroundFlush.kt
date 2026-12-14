package com.fluxtv.app.playback

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.PersistableBundle
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.SynchronousMediaCodecAdapter
import java.nio.ByteBuffer
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * A video decoder that is emptied (flushed) on a thread of its own while the player goes on.
 *
 * On a channel change Media3 empties the video decoder before it prepares the next channel, on the
 * one thread that does both, so the next channel's first request waits for the flush. Measured
 * 2026-12-12: on the MiniX's Amlogic decoder that took 135–198 ms per switch, before anything was
 * asked of the provider; on the Infinix's MediaTek decoder about 1 ms.
 *
 * Here [flush] hands the flush to [flusher] and returns at once. The next call to the decoder,
 * whatever it is, first waits for the flush to end, so the decoder still gets its calls one at a
 * time and in the same order: only the wait moves, to when the decoder is next needed (on a
 * channel change, once the next channel's playlist is in). A flush that fails throws its error from
 * that next call, as flush() would have; [release] goes ahead regardless.
 *
 * Measured on the MiniX, 40 switches between Makkah Live and Tarab, half each way: the first
 * request went out after a median of 15 ms (11–38) instead of 63 ms (44–255). Switching to Makkah,
 * where the old flush was slow in 5 of 7 switches, the picture came after a median of 767 ms
 * instead of 976 and playing after 825 instead of 1121. Switching to Tarab nothing changed (its
 * flush was short). When the playlist comes in before the flush ends, the rest of the flush is
 * waited for then: only the part that overlaps the network is saved, never more time spent.
 *
 * A flush still under way after [slowFlushMs] (1 s, five times the slowest measured on the MiniX) is
 * told to [onSlowFlush], for Diagnostics: none is known to happen. Letting the decoder go ([release])
 * does not wait for it any longer then, and releases the decoder all the same: a flush that is only
 * slow does not hold up a stop (standby, Movies), a player built anew or a decoder replaced for the
 * next channel, the calls that come right after a flush there. A flush that is truly stuck keeps the
 * decoder all the same: Android's MediaCodec answers the flush and asks for the release, but on
 * Android 9 ACodec puts the release off until the flush ends (FlushingState defers kWhatShutdown).
 * Nor does the cap help a channel change that keeps the decoder: there the next call is the next
 * channel's (a buffer asked for), which waits in [settled], as Media3's own flush would have, as the
 * decoder cannot be used in the middle of one; it is told all the same.
 */
@UnstableApi
class BackgroundFlushAdapter(
    private val codec: MediaCodecAdapter,
    private val flusher: ExecutorService,
    private val decoderName: String = "",
    /** Told on the player's thread: the decoder's name, and whether it was released all the same. */
    private val onSlowFlush: (decoderName: String, releasedAnyway: Boolean) -> Unit = { _, _ -> },
    private val slowFlushMs: Long = SLOW_FLUSH_MS
) : MediaCodecAdapter {

    /** The flush under way, if any. Only the player's thread, which makes every call here, touches it. */
    private var flushing: Future<*>? = null

    /** [codec], once the flush under way has ended. */
    private fun settled(): MediaCodecAdapter {
        val flush = flushing ?: return codec
        flushing = null
        if (!ended(flush, slowFlushMs)) {
            onSlowFlush(decoderName, false)
            ended(flush, timeoutMs = null)
        }
        return codec
    }

    override fun flush() {
        val codec = settled()
        flushing = flusher.submit { codec.flush() }
    }

    override fun release() {
        val flush = flushing
        flushing = null
        try {
            if (flush != null && !ended(flush, slowFlushMs)) onSlowFlush(decoderName, true)
        } catch (_: RuntimeException) {
            // A decoder whose flush failed is released all the same.
        }
        codec.release()
    }

    /**
     * Waits for [flush] to end, for [timeoutMs] at most (null: for as long as it takes); false if it
     * is still under way then. A flush that failed throws its error. An interrupt does not cut the
     * wait short (the decoder cannot be used before its flush ends): it is passed on after.
     */
    private fun ended(flush: Future<*>, timeoutMs: Long?): Boolean {
        val deadline = timeoutMs?.let { System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(it) }
        var interrupted = false
        try {
            while (true) {
                try {
                    if (deadline == null) flush.get() else flush.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
                    return true
                } catch (e: InterruptedException) {
                    interrupted = true
                } catch (e: TimeoutException) {
                    return false
                } catch (e: ExecutionException) {
                    throw e.cause as? RuntimeException ?: IllegalStateException(e.cause)
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    override fun dequeueInputBufferIndex(): Int = settled().dequeueInputBufferIndex()

    override fun dequeueOutputBufferIndex(bufferInfo: MediaCodec.BufferInfo): Int =
        settled().dequeueOutputBufferIndex(bufferInfo)

    override fun getOutputFormat(): MediaFormat = settled().outputFormat

    override fun getInputBuffer(index: Int): ByteBuffer? = settled().getInputBuffer(index)

    override fun getOutputBuffer(index: Int): ByteBuffer? = settled().getOutputBuffer(index)

    override fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int) =
        settled().queueInputBuffer(index, offset, size, presentationTimeUs, flags)

    override fun queueSecureInputBuffer(index: Int, offset: Int, info: CryptoInfo, presentationTimeUs: Long, flags: Int) =
        settled().queueSecureInputBuffer(index, offset, info, presentationTimeUs, flags)

    override fun releaseOutputBuffer(index: Int, render: Boolean) = settled().releaseOutputBuffer(index, render)

    override fun releaseOutputBuffer(index: Int, renderTimeStampNs: Long) =
        settled().releaseOutputBuffer(index, renderTimeStampNs)

    override fun setOnFrameRenderedListener(listener: MediaCodecAdapter.OnFrameRenderedListener, handler: Handler) =
        settled().setOnFrameRenderedListener(listener, handler)

    override fun registerOnBufferAvailableListener(listener: MediaCodecAdapter.OnBufferAvailableListener): Boolean =
        settled().registerOnBufferAvailableListener(listener)

    override fun setOutputSurface(surface: Surface) = settled().setOutputSurface(surface)

    @RequiresApi(35)
    override fun detachOutputSurface() = settled().detachOutputSurface()

    override fun setParameters(params: Bundle) = settled().setParameters(params)

    override fun setVideoScalingMode(scalingMode: Int) = settled().setVideoScalingMode(scalingMode)

    override fun needsReconfiguration(): Boolean = settled().needsReconfiguration()

    @RequiresApi(26)
    override fun getMetrics(): PersistableBundle = settled().metrics

    /**
     * Makes the decoders [upstream] makes flush in the background ([BackgroundFlushAdapter]): only
     * Media3's synchronous ones, what Android 11 and older get, where the MiniX's slow flush was
     * measured. Android 12 on gets Media3's asynchronous adapter, with threads of its own around
     * the flush; it is left as it was until it is measured on a device. [onSlowFlush]: as the
     * adapter's.
     */
    class Factory(
        private val upstream: MediaCodecAdapter.Factory,
        private val onSlowFlush: (decoderName: String, releasedAnyway: Boolean) -> Unit = { _, _ -> }
    ) : MediaCodecAdapter.Factory {
        override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
            val adapter = upstream.createAdapter(configuration)
            return if (adapter is SynchronousMediaCodecAdapter) {
                BackgroundFlushAdapter(adapter, FLUSHER, configuration.codecInfo.name, onSlowFlush)
            } else {
                adapter
            }
        }
    }

    companion object {

        /** How long a flush may take before it is told, and before a release stops waiting for it. */
        const val SLOW_FLUSH_MS = 1_000L

        /**
         * Where flushes run: a thread for each flush under way, so that a decoder stuck in its
         * flush (a TV's media stack can hang) holds up only its own player, not the one built to
         * replace it. Idle threads end after a minute.
         */
        val FLUSHER: ExecutorService = Executors.newCachedThreadPool { work ->
            Thread(work, "MotionTV:DecoderFlush").apply { isDaemon = true }
        }
    }
}
