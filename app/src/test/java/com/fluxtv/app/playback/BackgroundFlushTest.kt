package com.fluxtv.app.playback

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.PersistableBundle
import android.view.Surface
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class BackgroundFlushTest {

    private val flusher = Executors.newCachedThreadPool()

    @After
    fun stop() {
        flusher.shutdownNow()
    }

    /** A decoder whose flush takes until [letFlushEnd], and which says what it was asked, in order. */
    private class SlowCodec : MediaCodecAdapter {
        val calls: MutableList<String> = Collections.synchronizedList(ArrayList())
        val letFlushEnd = CountDownLatch(1)
        val flushing = CountDownLatch(1)
        var flushFails = false

        override fun flush() {
            flushing.countDown()
            letFlushEnd.await(5, TimeUnit.SECONDS)
            calls += "flush"
            if (flushFails) throw IllegalStateException("decoder in error")
        }

        override fun dequeueInputBufferIndex(): Int {
            calls += "dequeueInput"
            return 3
        }

        override fun release() {
            calls += "release"
        }

        override fun dequeueOutputBufferIndex(bufferInfo: MediaCodec.BufferInfo): Int = throw UnsupportedOperationException()
        override fun getOutputFormat(): MediaFormat = throw UnsupportedOperationException()
        override fun getInputBuffer(index: Int): ByteBuffer? = null
        override fun getOutputBuffer(index: Int): ByteBuffer? = null
        override fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int) {
            calls += "queueInput"
        }
        override fun queueSecureInputBuffer(index: Int, offset: Int, info: CryptoInfo, presentationTimeUs: Long, flags: Int) = Unit
        override fun releaseOutputBuffer(index: Int, render: Boolean) = Unit
        override fun releaseOutputBuffer(index: Int, renderTimeStampNs: Long) = Unit
        override fun setOnFrameRenderedListener(listener: MediaCodecAdapter.OnFrameRenderedListener, handler: Handler) = Unit
        override fun setOutputSurface(surface: Surface) = Unit
        override fun detachOutputSurface() = Unit
        override fun setParameters(params: Bundle) = Unit
        override fun setVideoScalingMode(scalingMode: Int) = Unit
        override fun needsReconfiguration(): Boolean = false
        override fun getMetrics(): PersistableBundle = throw UnsupportedOperationException()
    }

    @Test
    fun flushReturnsAtOnceAndTheNextCallWaitsForIt() {
        val codec = SlowCodec()
        val adapter = BackgroundFlushAdapter(codec, flusher)
        adapter.flush()
        assertTrue("the flush runs meanwhile", codec.flushing.await(5, TimeUnit.SECONDS))
        assertEquals("flush() returned before the decoder's flush ended", emptyList<String>(), codec.calls.toList())

        var index = -1
        val next = thread { index = adapter.dequeueInputBufferIndex() }
        next.join(200)
        assertTrue("the next call waits for the flush", next.isAlive)
        codec.letFlushEnd.countDown()
        next.join(5_000)
        assertEquals(3, index)
        assertEquals(listOf("flush", "dequeueInput"), codec.calls.toList())
    }

    @Test
    fun flushesFollowOneAnotherInOrder() {
        val codec = SlowCodec()
        codec.letFlushEnd.countDown()
        val adapter = BackgroundFlushAdapter(codec, flusher)
        adapter.flush()
        adapter.flush()
        adapter.queueInputBuffer(0, 0, 0, 0, 0)
        assertEquals(listOf("flush", "flush", "queueInput"), codec.calls.toList())
    }

    @Test
    fun aFailedFlushThrowsFromTheNextCall() {
        val codec = SlowCodec().apply { flushFails = true }
        codec.letFlushEnd.countDown()
        val adapter = BackgroundFlushAdapter(codec, flusher)
        adapter.flush()
        try {
            adapter.dequeueInputBufferIndex()
            fail("the flush's error is the next call's")
        } catch (e: IllegalStateException) {
            assertEquals("decoder in error", e.message)
        }
        // Once said, it is not said again.
        assertEquals(3, adapter.dequeueInputBufferIndex())
    }

    @Test
    fun releaseWaitsForTheFlushAndGoesAheadEvenIfItFailed() {
        val codec = SlowCodec().apply { flushFails = true }
        val adapter = BackgroundFlushAdapter(codec, flusher)
        adapter.flush()
        val releasing = thread { adapter.release() }
        releasing.join(200)
        assertTrue("release waits for the flush", releasing.isAlive)
        codec.letFlushEnd.countDown()
        releasing.join(5_000)
        assertEquals(listOf("flush", "release"), codec.calls.toList())
    }

    @Test
    fun aFlushThatDoesNotEndHasTheDecoderReleasedAllTheSame() {
        val codec = SlowCodec()
        val told = Collections.synchronizedList(ArrayList<Pair<String, Boolean>>())
        val adapter = BackgroundFlushAdapter(codec, flusher, "OMX.MS.AVC.Decoder", { name, anyway -> told += name to anyway }, slowFlushMs = 150)
        adapter.flush()
        assertTrue(codec.flushing.await(5, TimeUnit.SECONDS))
        val releasing = thread { adapter.release() }
        releasing.join(80)
        assertTrue("a release waits for the flush a while", releasing.isAlive)
        releasing.join(2_000)
        assertFalse("then lets the decoder go without it", releasing.isAlive)
        assertEquals(listOf("release"), codec.calls.toList())
        assertEquals(listOf("OMX.MS.AVC.Decoder" to true), told.toList())
        codec.letFlushEnd.countDown()
    }

    @Test
    fun aSlowFlushIsToldAndOtherCallsStillWaitForItsEnd() {
        val codec = SlowCodec()
        val told = Collections.synchronizedList(ArrayList<Pair<String, Boolean>>())
        val adapter = BackgroundFlushAdapter(codec, flusher, "OMX.MS.AVC.Decoder", { name, anyway -> told += name to anyway }, slowFlushMs = 100)
        adapter.flush()
        val next = thread { adapter.dequeueInputBufferIndex() }
        // After 100 ms, or however long a busy machine takes over them.
        val giveUpAt = System.nanoTime() + 10_000_000_000L
        while (told.isEmpty() && System.nanoTime() < giveUpAt) Thread.sleep(5)
        next.join(300)
        assertTrue("the decoder is not used before its flush ends", next.isAlive)
        assertEquals("told once", listOf("OMX.MS.AVC.Decoder" to false), told.toList())
        codec.letFlushEnd.countDown()
        next.join(5_000)
        assertEquals(listOf("flush", "dequeueInput"), codec.calls.toList())
        assertEquals(1, told.size)
    }

    @Test
    fun aFlushThatEndsInTimeIsNotTold() {
        val codec = SlowCodec()
        val told = Collections.synchronizedList(ArrayList<Pair<String, Boolean>>())
        val adapter = BackgroundFlushAdapter(codec, flusher, "c2.qti.avc.decoder", { name, anyway -> told += name to anyway }, slowFlushMs = 2_000)
        adapter.flush()
        val releasing = thread { adapter.release() }
        releasing.join(100)
        codec.letFlushEnd.countDown()
        releasing.join(5_000)
        assertEquals(listOf("flush", "release"), codec.calls.toList())
        assertEquals(emptyList<Pair<String, Boolean>>(), told.toList())
    }

    @Test
    fun aWaitInterruptedStillWaitsForTheFlush() {
        val codec = SlowCodec()
        val adapter = BackgroundFlushAdapter(codec, flusher)
        adapter.flush()
        var interruptedAfter = false
        val next = thread {
            adapter.dequeueInputBufferIndex()
            interruptedAfter = Thread.currentThread().isInterrupted
        }
        next.join(100)
        next.interrupt()
        next.join(100)
        assertTrue("an interrupt does not let the call through before the flush ends", next.isAlive)
        codec.letFlushEnd.countDown()
        next.join(5_000)
        assertEquals(listOf("flush", "dequeueInput"), codec.calls.toList())
        assertTrue("the interrupt is passed on", interruptedAfter)
    }

    @Test
    fun theFactoryLeavesOtherDecodersAsTheyAre() {
        val other = SlowCodec()
        val factory = BackgroundFlushAdapter.Factory(MediaCodecAdapter.Factory { other })
        assertSame(other, factory.createAdapter(configurationForTest()))
    }

    private fun configurationForTest(): MediaCodecAdapter.Configuration {
        // Only handed through: the factory under test never reads it.
        val constructor = MediaCodecAdapter.Configuration::class.java.declaredConstructors.first()
        constructor.isAccessible = true
        val args = constructor.parameterTypes.map { type ->
            when (type) {
                Int::class.javaPrimitiveType -> 0
                Boolean::class.javaPrimitiveType -> false
                else -> null
            }
        }
        return constructor.newInstance(*args.toTypedArray()) as MediaCodecAdapter.Configuration
    }
}
