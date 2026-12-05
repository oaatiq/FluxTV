import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.awt.image.BufferedImage
import java.io.File
import java.io.RandomAccessFile
import javax.imageio.ImageIO
import kotlin.math.sqrt

/*
 * Plays the stand-in provider's channels (provider.py) through libmpv from the JVM, as a desktop FluxTV
 * would: a raw MPEG-TS channel with AC-3 sound, one with MP2 sound, an HLS channel, a channel asked for
 * without the provider's User-Agent and Referer (403), and one the provider no longer has (404).
 * Renders the picture with mpv's software render API into a memory buffer (what Compose would draw, with
 * FluxTV's overlays on top), writes the decoded sound to a WAV file, and prints what an engine would
 * read: events, codecs, buffer, dropped frames, and the provider's HTTP answer. Run by ../run.sh.
 */

/** The slice of libmpv's C API (client.h, render.h) a FluxTV player engine would use. */
@Suppress("FunctionName")
interface Mpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_set_option_string(ctx: Pointer, name: String, value: String): Int
    fun mpv_command(ctx: Pointer, args: Array<String?>): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(p: Pointer)
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_request_log_messages(ctx: Pointer, level: String): Int
    fun mpv_error_string(error: Int): String
    fun mpv_terminate_destroy(ctx: Pointer)
    fun mpv_render_context_create(out: PointerByReference, mpv: Pointer, params: Pointer): Int
    fun mpv_render_context_update(ctx: Pointer): Long
    fun mpv_render_context_render(ctx: Pointer, params: Pointer): Int
    fun mpv_render_context_free(ctx: Pointer)
}
val mpv: Mpv = Native.load("mpv", Mpv::class.java)

// render.h parameter ids and client.h event ids
const val API_TYPE = 1; const val SW_SIZE = 17; const val SW_FORMAT = 18; const val SW_STRIDE = 19; const val SW_POINTER = 20
const val EV_LOG = 2; const val EV_START = 6; const val EV_END = 7; const val EV_LOADED = 8
const val EV_VIDEO = 17; const val EV_AUDIO = 18; const val EV_RESTART = 21
val endReasons = mapOf(0 to "eof", 2 to "stop", 3 to "quit", 4 to "error", 5 to "redirect")

/** A null-terminated mpv_render_param array: { int type; void* data } pairs, 16 bytes each on 64-bit. */
fun params(vararg p: Pair<Int, Pointer?>): Memory = Memory(16L * (p.size + 1)).apply {
    clear(); p.forEachIndexed { i, (type, data) -> setInt(i * 16L, type); setPointer(i * 16L + 8, data) }
}
fun cString(s: String) = Memory(s.length + 1L).apply { setString(0, s) }

class Case(val name: String, val url: String, val headers: Boolean, val evenVolume: Boolean = false)

fun main(args: Array<String>) {
    val base = args[0]; val out = File(args[1]).apply { mkdirs() }
    val cases = listOf(
        Case("ts-ac3", "$base/live/ch1.ts", headers = true, evenVolume = true),
        Case("ts-mp2", "$base/live/ch2.ts", headers = true),
        Case("hls-ac3", "$base/hls/index.m3u8", headers = true),
        Case("no-headers", "$base/live/ch1.ts", headers = false),
        Case("gone", "$base/live/gone.ts", headers = true)
    )
    println("libmpv " + prop(null, "mpv-version"))
    for (c in cases) run(c, out)
}

fun prop(ctx: Pointer?, name: String): String? {
    if (ctx == null) { val c = mpv.mpv_create()!!; mpv.mpv_initialize(c); return prop(c, name).also { mpv.mpv_terminate_destroy(c) } }
    val p = mpv.mpv_get_property_string(ctx, name) ?: return null
    return p.getString(0).also { mpv.mpv_free(p) }
}

fun run(c: Case, out: File) {
    val ctx = mpv.mpv_create()!!
    val wav = File(out, "${c.name}.wav")
    val options = buildMap {
        put("vo", "libmpv"); put("ao", "pcm"); put("ao-pcm-file", wav.path); put("hwdec", "no"); put("ytdl", "no")
        // FluxTV's live buffering and reconnecting, said as mpv options
        put("cache", "yes"); put("cache-secs", "30"); put("demuxer-max-bytes", "64MiB"); put("network-timeout", "10")
        if (c.headers) { put("user-agent", "FluxTV-Test/1.0"); put("referrer", "http://panel.example/") }
        if (c.evenVolume) put("af", "lavfi=[dynaudnorm=f=250:g=15]")   // "Even volume between channels"
    }
    options.forEach { (k, v) -> check(mpv.mpv_set_option_string(ctx, k, v) == 0) { "option $k=$v refused" } }
    mpv.mpv_request_log_messages(ctx, "warn")
    check(mpv.mpv_initialize(ctx) == 0)

    // Software rendering into a buffer: frames become pixels that Compose can draw, with overlays on top.
    val rctxRef = PointerByReference()
    check(mpv.mpv_render_context_create(rctxRef, ctx, params(API_TYPE to cString("sw"))) == 0) { "sw render context" }
    val rctx = rctxRef.value
    val w = 640; val h = 360; val stride = w * 4L
    val size = Memory(8).apply { setInt(0, w); setInt(4, h) }
    val strideMem = Memory(8).apply { setLong(0, stride) }
    val pixels = Memory(stride * h)
    val renderParams = params(SW_SIZE to size, SW_FORMAT to cString("rgb0"), SW_STRIDE to strideMem, SW_POINTER to pixels)

    mpv.mpv_command(ctx, arrayOf("loadfile", c.url))
    val events = mutableListOf<String>(); val logs = mutableListOf<String>()
    var frames = 0; var started = 0L; var ended = false; var snapshot: Map<String, String?> = emptyMap()
    val t0 = System.currentTimeMillis()
    while (System.currentTimeMillis() - t0 < 7_000 && !ended) {
        while (true) {
            val e = mpv.mpv_wait_event(ctx, 0.0); val id = e.getInt(0); if (id == 0) break
            when (id) {
                EV_LOG -> { val m = e.getPointer(16); logs += m.getPointer(16).getString(0).trim() }
                EV_END -> { val d = e.getPointer(16); val r = d.getInt(0)
                    events += "END_FILE(${endReasons[r]}" + (if (r == 4) ": " + mpv.mpv_error_string(d.getInt(4)) else "") + ")"; ended = true }
                EV_START -> events += "START_FILE"; EV_LOADED -> events += "FILE_LOADED"
                EV_VIDEO -> events += "VIDEO_RECONFIG"; EV_AUDIO -> events += "AUDIO_RECONFIG"
                EV_RESTART -> { events += "PLAYBACK_RESTART"; if (started == 0L) started = System.currentTimeMillis() }
            }
        }
        if (mpv.mpv_render_context_update(rctx) and 1L != 0L) { mpv.mpv_render_context_render(rctx, renderParams); frames++ }
        if (started != 0L && System.currentTimeMillis() - started > 3_000 && snapshot.isEmpty()) {
            snapshot = listOf("file-format", "video-codec", "video-params/w", "video-params/h", "container-fps", "audio-codec-name",
                "audio-params/samplerate", "audio-params/channel-count", "demuxer-cache-duration", "frame-drop-count", "af")
                .associateWith { prop(ctx, it) }
            break
        }
        Thread.sleep(5)
    }
    if (frames > 0) {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) {
            val o = y * stride + x * 4
            img.setRGB(x, y, ((pixels.getByte(o).toInt() and 255) shl 16) or ((pixels.getByte(o + 1).toInt() and 255) shl 8) or (pixels.getByte(o + 2).toInt() and 255))
        }
        ImageIO.write(img, "png", File(out, "${c.name}.png"))
    }
    mpv.mpv_render_context_free(rctx); mpv.mpv_terminate_destroy(ctx)
    println("\n== ${c.name}  (${c.url.substringAfter("//").substringAfter("/")}, headers=${c.headers})")
    println("   events: ${events.distinct().joinToString(" → ")}")
    println("   frames rendered to buffer: $frames" + if (started != 0L) ", first picture after ${started - t0} ms" else "")
    snapshot.forEach { (k, v) -> println("   %-28s %s".format(k, v)) }
    if (wav.exists() && wav.length() > 44) println("   decoded sound (PCM written): ${wav.length() / 1024} KiB, RMS level %.3f".format(rms(wav)))
    logs.filter { it.isNotBlank() }.distinct().take(4).forEach { println("   log: $it") }
}

/** Loudness of a 16-bit PCM WAV file: 0 is silence. */
fun rms(f: File): Double = RandomAccessFile(f, "r").use { r ->
    val b = ByteArray((r.length() - 44).toInt().coerceAtMost(4_000_000)); r.seek(44); r.readFully(b)
    var sum = 0.0; var n = 0
    for (i in 0 until b.size - 1 step 2) { val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 255)).toShort() / 32768.0; sum += s * s; n++ }
    if (n == 0) 0.0 else sqrt(sum / n)
}
