package com.fluxtv.app.ffmpegvideo;

import androidx.media3.common.C;
import androidx.media3.common.MediaLibraryInfo;
import androidx.media3.common.util.LibraryLoader;
import androidx.media3.common.util.UnstableApi;

/**
 * Configures and queries the FluxTV MPEG-2 decoder's native library
 * (libfluxffmpeg.so, arm64-v8a).
 */
@UnstableApi
public final class FfmpegVideoLibrary {

  static {
    MediaLibraryInfo.registerModule("fluxtv.decoder.ffmpegvideo");
  }

  private static final LibraryLoader LOADER =
      new LibraryLoader("fluxffmpeg") {
        @Override
        protected void loadLibrary(String name) {
          System.loadLibrary(name);
        }
      };

  private FfmpegVideoLibrary() {}

  /** Returns whether the underlying library is available, loading it if necessary. */
  public static boolean isAvailable() {
    return LOADER.isAvailable();
  }

  /** Returns the version of the underlying library if available, or null otherwise. */
  @androidx.annotation.Nullable
  public static String getVersion() {
    return isAvailable() ? ffmpegGetVersion() : null;
  }

  /** Returns whether the library has an MPEG-2 video decoder. */
  public static boolean hasMpeg2Decoder() {
    return isAvailable() && ffmpegHasDecoder();
  }

  /**
   * Returns whether the library supports the given {@link C.CryptoType}; decryption is not
   * supported.
   */
  public static boolean supportsCryptoType(@C.CryptoType int cryptoType) {
    return cryptoType == C.CRYPTO_TYPE_NONE;
  }

  private static native String ffmpegGetVersion();

  private static native boolean ffmpegHasDecoder();
}
