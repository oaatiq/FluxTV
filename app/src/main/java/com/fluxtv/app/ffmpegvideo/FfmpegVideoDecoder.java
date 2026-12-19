package com.fluxtv.app.ffmpegvideo;

import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import java.nio.ByteBuffer;

/** MPEG-2 video decoder backed by the bundled FFmpeg build (software). */
@UnstableApi
public final class FfmpegVideoDecoder
    extends SimpleDecoder<DecoderInputBuffer, VideoDecoderOutputBuffer, FfmpegVideoDecoderException> {

  // Codes returned from the videoDecode JNI function.
  private static final int NO_ERROR = 0;
  private static final int DECODE_ERROR = -1;

  private final long nativeContext;

  @Nullable private ByteBuffer lastSupplementalData;

  private volatile @C.VideoOutputMode int outputMode;

  /**
   * Creates an MPEG-2 video decoder.
   *
   * @param numInputBuffers The number of input buffers.
   * @param numOutputBuffers The number of output buffers.
   * @param initialInputBufferSize The initial size of each input buffer.
   * @param cryptoConfig The {@link CryptoConfig} object required for decoding encrypted content.
   *     May be null and can be ignored if decoder does not handle encrypted content.
   * @param threads Number of threads FFmpeg will use to decode.
   * @throws FfmpegVideoDecoderException Thrown if an exception occurs when initializing the
   *     decoder.
   */
  public FfmpegVideoDecoder(
      int numInputBuffers,
      int numOutputBuffers,
      int initialInputBufferSize,
      @Nullable CryptoConfig cryptoConfig,
      int threads)
      throws FfmpegVideoDecoderException {
    super(new DecoderInputBuffer[numInputBuffers], new VideoDecoderOutputBuffer[numOutputBuffers]);
    if (!FfmpegVideoLibrary.isAvailable()) {
      throw new FfmpegVideoDecoderException("Failed to load decoder native libraries.");
    }
    if (cryptoConfig != null) {
      throw new FfmpegVideoDecoderException("MPEG-2 decoder does not support secure decode.");
    }
    nativeContext = videoInit(threads);
    if (nativeContext == 0) {
      throw new FfmpegVideoDecoderException("Failed to initialize decoder");
    }
    setInitialInputBufferSize(initialInputBufferSize);
  }

  @Override
  public String getName() {
    return "ffmpegMpeg2" + FfmpegVideoLibrary.getVersion();
  }

  @Override
  protected DecoderInputBuffer createInputBuffer() {
    return new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT);
  }

  @Override
  protected VideoDecoderOutputBuffer createOutputBuffer() {
    return new VideoDecoderOutputBuffer(this::releaseOutputBuffer);
  }

  @Override
  protected void releaseOutputBuffer(VideoDecoderOutputBuffer outputBuffer) {
    // Only a frame decoded for the surface is kept by the native side, whatever the mode is by now;
    // a skipped one never is.
    if (outputBuffer.mode == C.VIDEO_OUTPUT_MODE_SURFACE_YUV && !outputBuffer.shouldBeSkipped) {
      videoReleaseFrame(nativeContext, outputBuffer);
    }
    super.releaseOutputBuffer(outputBuffer);
  }

  @Override
  protected FfmpegVideoDecoderException createUnexpectedDecodeException(Throwable error) {
    return new FfmpegVideoDecoderException("Unexpected decode error", error);
  }

  @Override
  @Nullable
  protected FfmpegVideoDecoderException decode(
      DecoderInputBuffer inputBuffer, VideoDecoderOutputBuffer outputBuffer, boolean reset) {
    if (reset) {
      // After a jump, the pictures FFmpeg holds and decodes the next ones from are of another place.
      videoFlush(nativeContext);
      if (lastSupplementalData != null) {
        // Don't propagate supplemental data across calls to flush the decoder.
        lastSupplementalData.clear();
      }
    }

    ByteBuffer inputData = Util.castNonNull(inputBuffer.data);
    int inputSize = inputData.limit();
    if (inputBuffer.isEncrypted()) {
      return new FfmpegVideoDecoderException("MPEG-2 decoder does not support DRM.");
    }
    long result = videoDecode(nativeContext, inputData, inputSize, inputBuffer.timeUs);
    if (result != NO_ERROR) {
      return new FfmpegVideoDecoderException(
          "Decode error: " + videoGetErrorMessage(nativeContext));
    }

    if (inputBuffer.hasSupplementalData()) {
      ByteBuffer supplementalData = Util.castNonNull(inputBuffer.supplementalData);
      int size = supplementalData.remaining();
      if (size > 0) {
        if (lastSupplementalData == null || lastSupplementalData.capacity() < size) {
          lastSupplementalData = ByteBuffer.allocate(size);
        } else {
          lastSupplementalData.clear();
        }
        lastSupplementalData.put(supplementalData);
        lastSupplementalData.flip();
      }
    }

    // The picture that comes out now, if one does, is not the one that went in, and has a time of
    // its own: an I or P picture comes out once the next of them has gone in, after the B pictures
    // shown before it. Given the time of what went in, it came after them on screen as well, and
    // they were too late to be shown: two pictures in three were lost on a channel with B pictures.
    long timeUs = videoGetFrameTimeUs(nativeContext);
    if (timeUs == C.TIME_UNSET) {
      outputBuffer.shouldBeSkipped = true;
      return null;
    }
    if (outputBuffer.shouldBeSkipped || !isAtLeastOutputStartTimeUs(timeUs)) {
      // Decoded only on the way to where playback starts. Left with the native side, it would come
      // out in place of the next one, every picture from then on late, until those waiting took up
      // all its room and playback failed.
      videoDropFrame(nativeContext);
      outputBuffer.shouldBeSkipped = true;
      return null;
    }
    outputBuffer.init(timeUs, outputMode, lastSupplementalData);
    int getFrameResult = videoGetFrame(nativeContext, outputBuffer);
    if (getFrameResult == 1) {
      outputBuffer.shouldBeSkipped = true;
      return null;
    } else if (getFrameResult == -1) {
      return new FfmpegVideoDecoderException("Buffer initialization failed.");
    }
    outputBuffer.format = inputBuffer.format;
    // DecoderVideoRenderer reports the frame's raw pixel size with square pixels and ignores
    // the format's ratio, so reinstate the anamorphic display width the extractor parsed
    // (e.g. 720x576 flagged 16:9 -> 1024x576) by folding the ratio into width. Scaling only
    // while the frame width still matches the declared format width keeps this idempotent
    // across frames, whatever the native layer does to the width field.
    if (outputBuffer.format != null
        && outputBuffer.width == outputBuffer.format.width) {
      outputBuffer.width =
          displayWidth(outputBuffer.width, outputBuffer.format.pixelWidthHeightRatio);
    }
    return null;
  }

  /**
   * Returns the display width for [width] stored pixels with [pixelWidthHeightRatio], keeping
   * the stored width when the ratio is square or unusable.
   */
  static int displayWidth(int width, float pixelWidthHeightRatio) {
    if (width <= 0
        || !Float.isFinite(pixelWidthHeightRatio)
        || pixelWidthHeightRatio <= 0f
        || pixelWidthHeightRatio == 1f) {
      return width;
    }
    return Math.round(width * pixelWidthHeightRatio);
  }

  @Override
  public void release() {
    super.release();
    lastSupplementalData = null;
    videoClose(nativeContext);
  }

  /**
   * Sets the output mode for frames rendered by the decoder.
   *
   * @param outputMode The output mode.
   */
  public void setOutputMode(@C.VideoOutputMode int outputMode) {
    this.outputMode = outputMode;
  }

  /** Renders the outputBuffer to the surface. Used with OUTPUT_MODE_SURFACE_YUV only. */
  public void renderToSurface(VideoDecoderOutputBuffer outputBuffer, Surface surface)
      throws FfmpegVideoDecoderException {
    int getFrameResult = videoRenderFrame(nativeContext, surface, outputBuffer);
    if (getFrameResult == -1) {
      throw new FfmpegVideoDecoderException("Buffer render failed.");
    }
  }

  private native long videoInit(int threads);

  private native long videoClose(long context);

  private native long videoDecode(long context, ByteBuffer encoded, int length, long timeUs);

  /** The time of the picture {@link #videoGetFrame} gives next; {@link C#TIME_UNSET}: none. */
  private native long videoGetFrameTimeUs(long context);

  private native void videoDropFrame(long context);

  private native int videoGetFrame(long context, VideoDecoderOutputBuffer outputBuffer);

  private native int videoRenderFrame(
      long context, Surface surface, VideoDecoderOutputBuffer outputBuffer);

  private native void videoReleaseFrame(long context, VideoDecoderOutputBuffer outputBuffer);

  private native void videoFlush(long context);

  private native int videoGetErrorCode(long context);

  private native String videoGetErrorMessage(long context);
}
