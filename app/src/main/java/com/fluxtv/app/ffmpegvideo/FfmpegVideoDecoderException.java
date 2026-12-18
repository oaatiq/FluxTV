package com.fluxtv.app.ffmpegvideo;

import androidx.media3.decoder.DecoderException;

/** Thrown when an error occurs initializing or driving the MPEG-2 video decoder. */
public final class FfmpegVideoDecoderException extends DecoderException {

  /* package */ FfmpegVideoDecoderException(String message) {
    super(message);
  }

  /* package */ FfmpegVideoDecoderException(String message, Throwable cause) {
    super(message, cause);
  }
}
