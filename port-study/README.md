# Porting FluxTV to the desktop or the web: a study

What it would take to bring the working Android version of FluxTV to a computer, as a desktop program
(a Windows `.exe`/`.msi`, and the same for macOS and Linux) or as a web page. It rests on measurements
rather than estimates where it could. FluxTV's own code was compiled and tested for a desktop computer,
two of its screens were drawn there, and the two candidate players were made to play IPTV-style channels.
Everything here can be run again (see [Run it again](#run-it-again)). Nothing in `app/` was changed.

## The short answer

- **Desktop: yes, and most of FluxTV comes along.** Build it with Kotlin and **Compose Multiplatform for
  Desktop**, sharing code with the Android app, and play through **libmpv** (mpv's engine) in place of
  ExoPlayer.
  - **Moves unchanged:** 42% of FluxTV's code (12,517 of 29,794 lines) already compiles for a desktop
    computer, with the Android app untouched. 244 of the app's own unit tests pass there. That code is
    the playlists, Xtream sign-in, films and series, the programme guide, settings, the recovery and
    update rules, and half of the screens.
  - **Adapted:** another 37% is reusable code that waits on the desktop shell, mostly screens that are
    plain Compose but go through `AppViewModel`.
  - **Rewritten:** the player engine (13%).
  - **Dropped or replaced:** what only an Android TV needs (8%), such as starting at boot, Shizuku and
    APK updates.
- **The player is the real work, and libmpv clears it.** In the probe it played raw MPEG-TS over HTTP and
  HLS, decoded **AC-3 and MP2 sound**, sent the provider's `User-Agent` and `Referer` **on every HLS
  segment**, and reported the provider's **403 and 404** answers, which FluxTV needs for "refused" vs
  "gone". Its pictures can be drawn under Compose, so FluxTV's overlays keep working.
- **Web: not as a page that talks to providers.** The browser probe failed every IPTV-specific test:
  - **Requests blocked:** providers send no CORS headers, so the page could not even read the channel
    list.
  - **Headers ignored:** the `User-Agent` and `Referer` FluxTV sets were replaced by the browser's own.
  - **Silent sound:** AC-3, E-AC-3 and MP2 sound did not decode, so an AC-3 channel played **with no
    sound**.
  - **Raw channels refused:** a raw `.ts` channel would not play at all.

  A web version is only possible with a FluxTV **server** in between (on a PC or NAS at home), which is
  a second product. It could come after the desktop one, reusing the same core.
- **Electron or Tauri: no.** They would mean rewriting 30,000 lines of Kotlin in JavaScript and still
  hitting the browser's sound gaps, so mpv would be needed anyway.

Estimated effort for the desktop version: **9 to 16 weeks** for one experienced Kotlin developer
([plan](#plan-and-effort)). The largest risk, and the reason for the spread, is how smoothly the video
draws under FluxTV's overlays on modest PCs. That is the first thing to measure.

## The version studied

`main` at `33c2cee` (FluxTV 1.2.x). It has 104 Kotlin files with 29,794 lines in `app/src/main/java`,
and 38 unit-test files. The study was made one commit earlier, at `f80be9f`; the spike was run again on
`33c2cee` and the figures here are that run's. Kotlin 2.0.21, Jetpack Compose
1.7 (BOM 2024.09.03), Media3 1.5.0.

## How much of FluxTV is Android

Every source file, sorted by what a desktop port does with it:

| | What | Files | Lines | Share |
|---|---|---:|---:|---:|
| A | **Compiles and passes its tests on a desktop JVM, unchanged**: `data/` (M3U, Xtream, guide, settings, caches, watch progress), recovery and update rules, `LibraryModel`, the UI's pure logic | 47 | 8,104 | 27% |
| B | **Compose UI that compiles for desktop unchanged**: theme, components, channel list, Settings layout, stream notices, start-up screens | 12 | 3,214 | 11% |
| C | **Compiles with mechanical edits**: Coil 2→3 imports (`NetworkImage`, `Reconnecting`), one constant moved (`Overlays`), and the pure top parts of `AppViewModel.kt` and `ErrorMapper.kt` | 5 | 1,199 | 4% |
| D | **Reusable, waiting on the desktop shell**: `AppViewModel` itself, the screens that go through it (Settings, playlists, Easy Mode, Movies & Series), `MainActivity`'s key handling, the phone setup page, the update checks | 13 | 10,998 | 37% |
| E | **Player engine, adapt or rewrite**: `FluxPlayerController`, the player factories, error policies, the film player and its controls | 11 | 3,884 | 13% |
| F | **Android-only, dropped or replaced by a small desktop equivalent**: boot and wake receivers, Shizuku, the wake daemon, screen-off service, picture-in-picture, APK installing, WorkManager jobs, frame-rate switching, `NetworkMonitor` | 18 | 2,395 | 8% |

Two things make the port much easier than its size suggests:

1. **The UI is plain Compose, not Android Views.** `androidx.tv:tv-material` appears in one file
   (`Theme.kt`, for `MaterialTheme` and `darkColorScheme`); every screen is built from Compose
   foundation, which Compose Multiplatform has on the desktop too. The remote-control focus handling,
   `onPreviewKeyEvent`, `LazyColumn`s and animations are all common Compose.
2. **The data layer touches Android in only a few places**: `Context.filesDir`, `AtomicFile`,
   `android.util.Xml`, `Uri.parse`, a thread priority, a log line and the DataStore file delegate. Each
   has a direct desktop equivalent.

## What the desktop spike shows

[`desktop-spike/`](desktop-spike) is a Gradle build outside FluxTV's own. It compiles `app/src` files
**in place**, for a desktop JVM with no Android SDK, and runs `app/src/test` against them.

### The core: 223 tests pass

The 47 files in group A compile as they are. All **223 tests** of them pass on the desktop JVM, none
skipped. That includes `MockPanelTest`, whose 8 tests sign in over HTTP to the repository's own mock
Xtream panel (`tools/mock_xtream_server.py`), as active, expired, banned and legacy-address accounts.

What stands in for Android ([`desktop-spike/desktop-actuals`](desktop-spike/desktop-actuals), 11 small
files) is what a real port puts behind an interface or Kotlin `expect`/`actual`:

| Android | On the desktop |
|---|---|
| `Context.filesDir`, `cacheDir` | The app's data folder (`%APPDATA%\FluxTV`, `~/.fluxtv`) |
| `android.util.AtomicFile` | Write a sibling file, then an atomic move |
| `android.util.Xml.newPullParser()` | KXml2, the same pull parser Android ships |
| `preferencesDataStore` (Android-only delegate) | `datastore-preferences-core`, the multiplatform DataStore Android already runs |
| `NetworkMonitor` (Android's `ConnectivityManager`) | A desktop version with the same `StateFlow`s that watches the network interfaces |
| `Uri.parse`, `Log`, `SystemClock`, `Process` priority, `BuildConfig` | `java.net.URI`, stderr, `System.nanoTime`, nothing, constants |
| `thisDevice` ("this TV", "this phone") | "this computer" |

`ErrorMapper.kt` mixes pure types (`PlaybackProblem`, `MappedError`) with Media3 mapping code. The spike
copies the pure part out at build time, which stands in for splitting the file in two.

### The UI: 15 screens' files compile, 21 tests pass, and they draw

The spike's `ui-desktop` module adds Compose Multiplatform 1.7.3 (the release matching the app's
Compose 1.7). Files and tests:
- **Compiled:** the 12 UI files of group B as they are, and the 5 of group C with edits that
  [`ui-desktop/build.gradle.kts`](desktop-spike/ui-desktop/build.gradle.kts) writes out (`portTransforms`).
- **Tested:** **21 tests** pass, covering the logic that lives in UI files: `ShownNames` (tidied
  capitals, provider labels), `ChannelSearchIndex`, load progress text, text direction and channel
  numbering.

Here is FluxTV's own channel list and recovery screen, drawn by Compose for Desktop at 1920×1080 (TV
density). The playlist went through FluxTV's own `M3uParser`. The provider labels (`UK|`) became
badges, and the vector icons are the app's own Android drawables, read as they are:

![FluxTV's channel list, drawn by Compose for Desktop](images/desktop-channel-list.png)

![FluxTV's Reconnecting screen, drawn by Compose for Desktop](images/desktop-reconnecting.png)

What stands in for the UI's Android parts (10 files):

| Android | On the desktop |
|---|---|
| `BackHandler` (activity-compose) | A back stack that Escape (or a mouse's Back button) reaches; recent Compose Multiplatform versions have back handling of their own |
| `KeyEvent.nativeKeyEvent.repeatCount`, `eventTime`, `unicodeChar` (used for "hold OK", and typing to search) | Read off AWT's key event. AWT has no repeat count, so a key pressed again before it was let go counts as a repeat |
| `painterResource(R.drawable.x)` | The same vector XML files through Compose for Desktop's loader (in a port: Compose Multiplatform resources) |
| `tv-material`'s `MaterialTheme` | Compose Material 3, which has the same two names |
| `LocalContext`, `android.text.format.DateFormat` | The data folder; Java's localized date patterns |
| Coil 2 (`coil.*`) | Coil 3 (`coil3.*`), multiplatform: an import change |

### What the spike does not show

`AppViewModel` (1,619 lines past its state types) and the screens that take it are not compiled for
the desktop yet. It reaches every service in `AppContainer`, including the player, the updater, the
phone setup server and WorkManager. Its own logic is plain Kotlin coroutines and `StateFlow`s, and its
Android uses are few: `AndroidViewModel`, the memory class, the power manager and one `Uri`. It moves
once those services have desktop versions, which is phases 1 and 2 of the [plan](#plan-and-effort).
No video plays in a Compose window in the spike; the player probe below covers playback separately.

## Playback: the part that has to be rebuilt

ExoPlayer (Media3) exists only on Android, so the desktop needs another engine underneath. What sits
on top of it carries over:
- **The controller logic is engine-neutral.** In `FluxPlayerController` (961 lines of code, 1,468
  with comments), **118 lines** call ExoPlayer, through 11 callbacks (`onPlaybackStateChanged`,
  `onPlayerError`, `onDroppedVideoFrames`, `onVideoDecoderInitialized`, `onTracksChanged`, …). The
  rest is the reliability logic the README describes under "When a channel stops": retries, healing
  rounds, stall and frozen-picture watchdogs, refused/gone handling.
- **Its public face is plain `StateFlow`s**, which the screens already read.
- **The port path:** put a small engine interface under the controller, keep the controller, and give
  it a Media3 engine on Android and an mpv engine on the desktop.

### The candidates

| | libmpv | libVLC (vlcj) | JavaFX Media | Platform players (Media Foundation, GStreamer, AVPlayer) | A browser (MSE) |
|---|---|---|---|---|---|
| Raw MPEG-TS over HTTP (Xtream's `ts` output) | **Yes** (probed) | Yes | No | Varies | Not in `<video>` (probed); hls.js/mpegts.js can transmux |
| HLS, DASH | **Yes** (probed HLS) | Yes | HLS only | Varies | Yes with a JS player |
| AC-3, E-AC-3, MP2, DTS sound | **Yes** (probed AC-3, MP2) | Yes | No | Varies by OS | **No** (probed: silent) |
| `User-Agent`/`Referer` on every request, HLS segments too | **Yes** (probed) | Yes | No | Not reliably | **No** (probed) |
| Provider's HTTP status visible (403 vs 404) | **Yes** (probed) | Partly | No | No | No |
| Loudness levelling | **Yes**, FFmpeg filters (probed) | Yes | No | No | Web Audio |
| Licence (FluxTV is GPL v3) | GPL v2+/LGPL: compatible | vlcj GPL v3, libVLC LGPL: compatible | GPL+CE | — | — |

libmpv is the best fit. It is FFmpeg underneath, so it plays what FluxTV's FFmpeg extension does on
Android and more. Every option is a string. Its properties and events carry what the recovery logic
reads. vlcj is the fallback if libmpv disappoints.

### The libmpv probe

[`player-probes/`](player-probes) makes test channels with FFmpeg: H.264 720p25, with AC-3 or MP2
sound, as raw MPEG-TS and as HLS. A stand-in provider ([`provider.py`](player-probes/provider.py))
serves them with no CORS headers. It answers 403 to any client without the right `User-Agent` and
`Referer` (as providers that check them do) and 404 for a removed channel. A 146-line Kotlin program
([`MpvProbe.kt`](player-probes/mpv-probe/src/main/kotlin/MpvProbe.kt)) then plays them through libmpv
0.37 from the JVM, with JNA. It draws the picture with **mpv's software render API into a memory
buffer**, which is what Compose would draw, under FluxTV's overlays.

| Channel | Result |
|---|---|
| Raw `.ts`, AC-3 sound | Plays: 1280×720 H.264, **AC-3 decoded** (48 kHz stereo, sound written and non-silent), 5–9 s buffered, 0 dropped frames, the even-volume filter (`dynaudnorm`) in the chain |
| Raw `.ts`, MP2 sound | Plays, **MP2 decoded** |
| HLS, AC-3 sound | Plays. The provider's log shows `User-Agent: FluxTV-Test/1.0` and the `Referer` on the playlist **and on all 6 segments** |
| No headers | `END_FILE (loading failed)`, and the log says `HTTP error 403 Forbidden` |
| Removed channel | `END_FILE (loading failed)`, and the log says `HTTP error 404 Not Found` |

A frame from the buffer (frame 76 at 3.04 s of the HLS channel):

![A frame libmpv decoded into a memory buffer](images/mpv-frame-hls-ac3.png)

One caveat. mpv logged audio/video desynchronisation warnings during the probe, which renders on a
polling loop without hardware decoding in a container with no GPU or sound card, and writes the sound
to a file. A real engine renders on mpv's update callback in a thread of its own. This is not a finding
about mpv, but render timing is the first thing phase 2 measures on real PCs.

### From ExoPlayer to mpv

| What `FluxPlayerController` uses now | mpv |
|---|---|
| `onPlaybackStateChanged` (buffering, ready, ended), `onPlayWhenReadyChanged` | Events `START_FILE`, `FILE_LOADED`, `PLAYBACK_RESTART`, `END_FILE`; properties `paused-for-cache`, `core-idle`, `pause` |
| `onPlayerError`, `ChannelLoadErrorPolicy` (HTTP status decides the retry) | `END_FILE` with its error, the `http: HTTP error NNN` log message; FFmpeg's `reconnect`, `reconnect_on_http_error` through `stream-lavf-o` |
| `onDroppedVideoFrames`, frozen-picture watch | `frame-drop-count`, `decoder-frame-drop-count`, `estimated-frame-number` against `time-pos` |
| `onVideoDecoderInitialized`, `onVideoSizeChanged`, format changes, `onTracksChanged` | `hwdec-current`, `video-codec`, `video-params`, `container-fps`, `audio-codec-name`, `track-list` |
| `onBandwidthEstimate`, buffered duration | `cache-speed`, `demuxer-cache-duration`, `demuxer-cache-state` |
| Buffer 30–60 s, short pre-roll | `cache`, `cache-secs`, `demuxer-max-bytes`, `demuxer-readahead-secs` |
| Maximum picture height (Settings) | `hls-bitrate`, or choosing the variant from `track-list` |
| Headers from the playlist (`|User-Agent=…&Referer=…`), user agent from Preferences | `user-agent`, `referrer`, `http-header-fields` |
| `EvenVolumeAudioProcessor` + `LoudnessLeveler` | `af=lavfi=[dynaudnorm…]` or `loudnorm` (tuned to sound like the Android levelling) |
| FFmpeg audio extension (AC-3, E-AC-3, MP2, DTS) | Built in |
| Try once as HLS when the format is unknown | FFmpeg probes the format itself; the retry is not needed |

### Drawing video under FluxTV's overlays

On Android the picture is a `SurfaceView` under the Compose overlays: channel list, banner, notices,
recovery screen. The desktop has three ways to do the same:

1. **Software rendering into a Compose image** (what the probe did): mpv writes RGB frames into a buffer,
   which Compose draws like any image. The overlays just work. It costs CPU for the colour conversion
   and copy (with hardware decoding in copy-back mode). Start here, and measure 1080p50 on the oldest PC
   FluxTV should run on.
2. **A native video window** (mpv's `wid` in a `SwingPanel`): hardware decoding straight to the
   screen, the cheapest. Compose cannot draw over a native window except with Compose's experimental
   "interop blending", so the overlays would need that, or a transparent window of their own above the
   video.
3. **Shared GPU textures** (mpv's OpenGL render API with Compose's Skia surface). The fastest with
   overlays, but Compose draws through Direct3D on Windows and Metal on macOS, so this is the most work.

## The web: what the browser probe found

The same stand-in provider, opened from a page on another origin (as a hosted FluxTV page would be) in
Chromium 158 ([`web/index.html`](player-probes/web/index.html)):

| Test | Result |
|---|---|
| Read the channel (`fetch`) | **Blocked**: the provider sends no CORS headers (`Failed to fetch`). The Xtream sign-in, the playlist and the guide fail the same way |
| Set `User-Agent` and `Referer` (to an address that allows CORS) | **Ignored**: the provider received the browser's own `User-Agent` and the page's address as `Referer`, so a provider that checks them answers 403 |
| `<video>` with the HLS channel, H.264 + AC-3 (Chromium plays HLS itself now) | **Picture with no sound**: 78 video frames, **0 bytes of sound decoded** |
| `<video>` with the raw `.ts` channel | **Does not play** (media error 4), even with the provider's checks off |
| Media Source Extensions: AC-3, E-AC-3, MP2 | **Not supported**. HEVC: not supported in this container, which has no hardware decoder (Chrome needs one) |
| MSE: MPEG-TS, H.264, AAC | Supported (MPEG-TS varies by browser and build) |

Three more limits the probe did not need to show:
- **Mixed content:** a page served over HTTPS cannot play plain-HTTP streams. Browsers upgrade or block
  such media, and most IPTV is plain HTTP.
- **Background work:** a page cannot refresh playlists in the background or start with the TV.
- **Storage:** the large film and series catalogues have to fit the browser's storage quota.

### What would make a web version possible

A FluxTV **server** between the browser and the provider. It would sign in, read playlists and guides,
and **relay each channel**, re-muxing raw TS to HLS and turning AC-3 or MP2 sound into AAC with FFmpeg.
The browser page would then only talk to that server, on its own origin. The JVM core this study
compiled would run there unchanged; the phone setup page already shows FluxTV can serve HTTP.

But this is a second product, with its own costs:
- **Hosting:** someone has to run it, on a PC or NAS at home.
- **CPU:** converting sound costs CPU on every channel watched.
- **Providers:** they see one client.
- **Never public:** run as a public service, it would be re-broadcasting providers' streams, so it
  should only ever be self-hosted.

Compose for Web (Kotlin/Wasm) is still Beta. It would also need the core rewritten without
`java.io`, OkHttp and KXml (Ktor, kotlinx-io, an XML library), so even the server route would more
likely use a plain web UI. Desktop first; the server later, if there is a real need for it.

### Electron or Tauri

Both draw with web technology, so FluxTV's Kotlin UI and logic (30,000 lines, with their tests) would be
rewritten in JavaScript or TypeScript. Their Chromium (Electron) or the system's web view (Tauri) has the
same sound gaps as the browser above. Electron's Node side could fix CORS and headers, but AC-3 and MP2
would still need mpv through a native add-on. That adds up to more work than the Kotlin route, for a
worse result.

## Recommended architecture

```
:core      Kotlin/JVM library, used by both apps: data/ (M3U, Xtream, guide, settings, caches),
           recovery and update rules, LibraryModel; platform needs behind small interfaces
:player    the engine interface + FluxPlayerController's logic (engine-neutral)
:ui        Compose Multiplatform (Android + desktop): screens, components, AppViewModel
:app       Android, as today: Media3 engine, services, receivers, Shizuku, APK updates
:desktop   Windows/macOS/Linux: mpv engine, window and keys, start with the computer, updates, packaging
```

- **`:core` stays a plain Kotlin/JVM library** (not a full multiplatform one): Android uses it as it is.
  It must keep to what Android 7 (minSdk 24) offers. For example, `java.nio.file` arrives only with
  API 26, which is why `AtomicFile` stays behind an interface.
- **The platform seams are those the spike found:** files, atomic writes, XML parser, network watching,
  device name, monotonic clock, key-event details, resources, image loading (Coil 3), background jobs,
  updates.
- **Upgrade Compose before porting.** Compose 1.7 / Kotlin 2.0.21 matched the spike; a desktop target
  should start on current Compose Multiplatform (1.13 on Maven Central today). That means first moving
  the Android app to the matching Jetpack Compose and Kotlin, as its own step, tested on the TVs.

## Android features on a computer

| FluxTV on Android | On the desktop |
|---|---|
| Start when the TV turns on (boot receiver, standby watcher, Shizuku wake helper) | "Start FluxTV with Windows" (a login item), optional; the rest is not needed |
| Re-tune after standby | Re-tune after the computer wakes from sleep (the same re-tune path) |
| The remote | The keyboard: arrows, Enter = OK, Esc/Backspace = Back, Page Up/Down = Channel ±, digits, holding Enter = Settings, F11 = full screen. Media keys need a global key hook, as AWT does not reliably deliver them |
| Touch layout on phones | The mouse works in both layouts (Compose's `clickable`). The TV layout suits a full-screen PC by the TV; the touch layout is the better start for a window on a desk |
| Phone setup page and QR code | Works as it is (plain `ServerSocket`), with the computer's address from its network interfaces. Windows asks once to allow it through the firewall |
| Updates (APK, Android's installer, Shizuku) | Download the new installer, check it and run it. `UpdateInfo`, `UpdatePolicy` and `UpdateDownloader` already pass their tests on the desktop. The installer should be code-signed, or Windows SmartScreen warns |
| WorkManager playlist refresh and update checks | A coroutine timer while FluxTV runs |
| Picture-in-picture (MotionTV) | A small always-on-top window, later |
| Screen-off playback, frame-rate switching | Not needed (switching the display mode can come later) |
| FFmpeg sound decoder | Inside mpv |
| Diagnostics history, crash notes | The same files, in the app's data folder |

## Plan and effort

For one experienced Kotlin developer; the ranges are wide on purpose.

| Phase | What comes out of it | Estimate |
|---|---|---|
| 0. Restructure | `:core`, `:player`, `:ui` split out of `app/`. The Android app behaves exactly as before, its tests green, checked on the TVs | 1–2 weeks |
| 1. Desktop shell, no video | Window, keys, settings, playlists (M3U and Xtream), channel list, guide, Settings screens | 1–2 weeks |
| 2. Live TV on libmpv | The mpv engine under `FluxPlayerController`, drawing under the overlays, the "When a channel stops" table passing on the desktop | 3–5 weeks |
| 3. Films and series | The film player and its controls on mpv: seek, sound and subtitle tracks, resume | 2–3 weeks |
| 4. Packaging and updates | `.msi`/`.exe` with its own Java runtime and libmpv (Compose's `nativeDistributions`), code signing, updates, start with Windows | 1–2 weeks |
| 5. Testing | The README's acceptance list adapted for a PC, on Windows 10 and 11, including a modest PC | 1–2 weeks |
| | **Total** | **9–16 weeks** |

macOS and Linux builds come from the same code. They add packaging (and notarisation on macOS) and
testing, about 1–2 weeks each.

## Risks and open questions

- **Video drawing cost.** Software rendering under the overlays may be too heavy for low-end PCs at
  1080p50; the native window with interop blending is the fallback. Measure in phase 2's first week.
- **Keys.** Repeat detection for "hold OK" on AWT, and media keys, need care. A PC remote that sends
  keyboard keys works once they are mapped.
- **Distributing mpv on Windows.** libmpv builds come from third parties (for example the widely used
  `mpv-winbuild` builds). As FluxTV is GPL, the source of the mpv and FFmpeg build it ships must be on
  offer too.
- **Installer size.** The Java runtime and libmpv make the download much larger than the APK. This was
  not measured; expect tens of megabytes.
- **Questions for the owner:**
  - Who is the desktop version for: a PC by the TV, in full screen with a remote or keyboard, or a
    window on a desk?
  - Windows only, or macOS and Linux too?
  - Is a web version a must, and if so, who would run its server?

## Run it again

From the repository root, on Linux, macOS or Windows (Git Bash):

```bash
# The core and UI on a desktop JVM: 244 of the app's tests, then the two screens to PNG
# (needs a JDK 17+ and python3; no Android SDK)
port-study/desktop-spike/run.sh

# The players: libmpv from the JVM, then Chromium
# (needs ffmpeg, python3, libmpv 2, and Node.js with Playwright for the web part)
port-study/player-probes/run.sh
```

Both use the repository's own Gradle wrapper. Neither touches FluxTV's build: `settings.gradle.kts` still
includes `:app` alone, and the release workflows are unchanged.

## Sources

- Compose Multiplatform 1.9.0 moved web to Beta: [JetBrains blog, September 2025](https://blog.jetbrains.com/kotlin/2025/09/compose-multiplatform-1-9-0-compose-for-web-beta/); current status: [Stability of supported platforms](https://kotlinlang.org/docs/multiplatform/supported-platforms.html); 1.10: [JetBrains blog, January 2026](https://blog.jetbrains.com/kotlin/2026/01/compose-multiplatform-1-10-0/)
- Desktop players for Compose: [ComposeMediaPlayer](https://github.com/kdroidFilter/ComposeMediaPlayer) (Media Foundation, GStreamer, AVPlayer), [mpv_kmp](https://github.com/guyuuan/mpv_kmp/wiki) (libmpv bindings), [KMediaPlayer](https://github.com/SuvioMedia/KMediaPlayer/wiki), [vlcj on GitHub](https://www.github.com/topics/vlcj), and a discussion of vlcj's licence on [Kotlin Slack](https://slack-chats.kotlinlang.org/t/26847690/is-there-a-media-player-library-for-jvm-desktop-with-a-licen)
- AC-3 and E-AC-3 in Chromium depend on build flags: [enable-chromium-ac3-ec3-system-decoding](https://github.com/cjw1115/enable-chromium-ac3-ec3-system-decoding), [Chromium change re-adding AC-3/E-AC-3 demuxing](https://chromium.googlesource.com/chromium/src/media/+/7fd7d00440d6cb22549bcfb8b03794745bed6e53%5E!)
- CORS for players: [mpegts.js on CORS](https://github.com/xqq/mpegts.js/blob/HEAD/docs/cors.md), [Dolby OptiView on CORS](https://optiview.dolby.com/docs/theoplayer/knowledge-base/cors/introduction/); a relay that adds CORS: [hls-proxy](https://npmjs.com/package/@warren-bank/hls-proxy)
- Everything marked "probed" or measured above comes from the spike and probes in this folder.
