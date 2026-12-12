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
 */
@UnstableApi
class BackgroundFlushAdapter(
    private val codec: MediaCodecAdapter,
    private val flusher: ExecutorService
) : MediaCodecAdapter {

    /** The flush under way, if any. Only the player's thread, which makes every call here, touches it. */
    private var flushing: Future<*>? = null

    /** [codec], once the flush under way has ended. */
    private fun settled(): MediaCodecAdapter {
        val flush = flushing ?: return codec
        flushing = null
        var interrupted = false
        try {
            while (true) {
                try {
                    flush.get()
                    break
                } catch (e: InterruptedException) {
                    // The decoder cannot be used before its flush ends: wait on, and pass the interrupt on after.
                    interrupted = true
                } catch (e: ExecutionException) {
                    throw e.cause as? RuntimeException ?: IllegalStateException(e.cause)
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
        return codec
    }

    override fun flush() {
        val codec = settled()
        flushing = flusher.submit { codec.flush() }
    }

    override fun release() {
        try {
            settled()
        } catch (_: RuntimeException) {
            // A decoder whose flush failed is released all the same.
        }
        codec.release()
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
     * the flush; it is left as it was until it is measured on a device.
     */
    class Factory(private val upstream: MediaCodecAdapter.Factory) : MediaCodecAdapter.Factory {
        override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
            val adapter = upstream.createAdapter(configuration)
            return if (adapter is SynchronousMediaCodecAdapter) BackgroundFlushAdapter(adapter, FLUSHER) else adapter
        }
    }

    companion object {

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
