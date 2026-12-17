# FluxTV

A deliberately simple, senior-friendly **IPTV player for Android TV**, which also runs on **Android
phones and tablets**, worked by touch there (see [On a phone or tablet](#on-a-phone-or-tablet)). Its
whole identity is *"turn on → watch TV."* Once an administrator has configured a playlist, the Viewer only ever deals
with **channels, favorites, volume, and programmes** — never M3U, HLS, bitrate, codecs, buffers,
FPS, servers or URLs.

Built for the person who will get the phone call when something stops working: reliability,
recovery, adaptation and buffering are engineered so the Viewer rarely has to do anything.

> This implements the *FluxTV: Basic Product & System Requirements Specification*. See
> [REQUIREMENTS.md](REQUIREMENTS.md) for a clause-by-clause map from each `REQ-*` to its code.

## Tech stack

- **Kotlin**, single-activity **Jetpack Compose** (with `androidx.tv:tv-material`) for the 10-foot UI,
  and a touch layout of its own for phones and tablets
- **Media3 / ExoPlayer** for playback, adaptive streaming, buffering, recovery and diagnostics, with
  its FFmpeg extension for sound formats the TV cannot decode, over the same **OkHttp** client the
  playlist downloads use
- **DataStore** (settings/favorites) + a JSON playlist cache — no database, so config survives
  restarts and app updates with zero migration risk
- **WorkManager** for unattended periodic playlist refresh and update checks
- **ZXing** (core only) to draw the QR code a phone scans to send a playlist to the TV
- No Hilt/Room/KSP — a tiny manual DI container keeps the build simple and robust

Targets: `minSdk 24` (Android 7) · `targetSdk 34` (36 in the Google Play edition) · `compileSdk 35`.

## Build

Prerequisites:
- **JDK 17+** (the Android Gradle Plugin requires it). A JDK 21 is already used by the build scripts
  below. Android Studio's bundled JDK also works.
- **Android SDK** with platform 35 and build-tools 35 (already present on the dev machine; otherwise
  install via Android Studio > SDK Manager, or set `sdk.dir` in `local.properties`).

```bash
# from the project root
./gradlew :app:assembleDebug
```

On Windows where `JAVA_HOME` points at an older JDK, point Gradle at JDK 17+ for the build:

```bash
JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot" ./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

For day-to-day use on the TV build the **release** variant instead. It is much smoother (on the MiTV,
about 40% less frame time when scrolling the channel list) and Android compiles it ahead of time when
it is installed:

```bash
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the debug key (see `app/build.gradle.kts`), so it updates an existing
debug install in place and keeps your settings. It is not debuggable, so `adb shell run-as` won't work on it.
To sign with a keystore of its own instead, set `FLUXTV_KEYSTORE` (and `FLUXTV_KEYSTORE_PASSWORD`,
`FLUXTV_KEY_ALIAS`, `FLUXTV_KEY_PASSWORD`, or the matching `-Pfluxtv.…` properties); it must hold the
key the TVs' FluxTV is signed with, or they cannot update to it (see [Updates](#updates)).

**A build for TVs that already updated from a release** must be signed the way releases are: a TV
that installed one carries the release key, and Android then refuses builds signed with a debug key.
Sign the release APK with the release key and its key lineage:

```bash
FLUXTV_KEYSTORE=/path/to/fluxtv-release.p12 FLUXTV_KEYSTORE_PASSWORD=… tools/sign_release.sh app/build/outputs/apk/release/app-release.apk
```

**Version numbers.** The build number (`versionCode`) is the number of commits up to the one built,
so every later commit builds a higher one; that is how a TV knows a build is newer than its own. The
version name is `fluxtv.versionName` in `gradle.properties` followed by it (`1.2.117`), or what
`-PversionName=1.2.0` says. A shallow clone counts too few commits: fetch the whole history
(`git fetch --unshallow`) before building a release. `-PversionCode=…` overrides the count.

The release build also goes through R8, which shrinks and optimizes the code. Class names are left
as they are, so crashes in `adb logcat` read the same as in a debug build. R8 removes code it cannot
see being used, so anything Android or Shizuku creates by name needs a rule in `app/proguard-rules.pro`
(the Shizuku wake helper has one). After changing those rules, or adding a library that loads classes
by name, check a release build on the TV: a channel plays, Settings opens, and with Shizuku running,
**Settings → Preferences** reaches *Shizuku helper active*. `tools/power-cycle-test.sh` covers the
standby cases.

### Install on an Android TV box

```bash
adb connect <tv-ip>:5555        # or plug in over USB
adb install -r app/build/outputs/apk/release/app-release.apk
```

FluxTV then appears in the Android TV launcher's apps row (it registers a `LEANBACK_LAUNCHER`
entry). You can watch/operate it from a dev machine with `scrcpy`.

### Install on a phone or tablet

The same APK installs on a phone (Android 7 or newer): copy it over and open it, or with USB debugging
on, `adb install -r app/build/outputs/apk/release/app-release.apk`. FluxTV appears among the phone's
apps.

## First run

1. Launch FluxTV. With no playlist configured it opens **Settings → Playlists** automatically, headed
   *Welcome to FluxTV*.
2. Choose **Use your phone** (marked *Easiest*) and scan the QR code with the phone's camera. The
   phone opens a page from the TV itself (nothing to install): paste the provider's **M3U link**,
   press **Send to TV**, and both the phone and the TV say whether it worked. The phone has to be on
   the same Wi-Fi as the TV. Without a phone, **A link** takes the link (or a local file path) from
   the remote or a keyboard, and has a **Use sample test playlist** button for a quick public test
   feed. A provider that gave a **server address, user name and password** instead of a link is
   added with **A login**, on the TV or on the phone page (see
   [Signing in to a provider](#signing-in-to-a-provider)). Without a provider yet, **No provider
   yet? Try the demo channels** adds the sample playlist in one press.
3. Once the first playlist has loaded, TV starts by itself: the card that says what it brought counts
   down five seconds (*TV starts in 5 s*, over a filling bar), with **Watch now** to go at once and,
   for a login, **Films** and **Series** to go straight to those. To stay in Settings instead, press
   Back or move off **Watch now** with the remote, or tap **Stay in Settings** on a phone. From now
   on, launching goes straight to live TV on the last channel, with no phone needed.

### Quick setup (MotionTV)

MotionTV opens its first run on a quick setup of its own instead of Settings, so that someone who has
what their provider sent is watching a channel within a couple of minutes, with as few choices on the
way as possible. It counts three steps at the top (*Step 1 of 3*): add the TV service, its channels
load, TV starts.

- **On a TV** the phone's QR code is on screen at once, beside three numbered steps (scan the code,
  paste what the provider sent, press **Send to TV**): there is no "phone or remote?" to answer
  first. The phone page opens on one box for the provider's **whole message**, read for a link or a
  server address, user name and password, whichever it holds (see
  [Adding channels from a phone](#adding-channels-from-a-phone)). **Use the remote instead** offers
  the two things a provider sends as large cards, **A user name and password** (focused first) and
  **A link**, each a single short form, and **No provider yet** for the demo channels.
- **On a phone or tablet** the first thing is **Paste what your provider sent**: one tap reads the
  copied message, shows what it found (*Found your provider's sign-in*, with the server and user
  name, or *Found a playlist link*) and **Add and start watching** adds it. Part of a sign-in opens
  the sign-in form with what was found filled in. Typing either, **Send it from another phone** and
  the demo channels are under it.
- While the channels load, the screen says so (with the count as it goes); once they have, **All
  set!** counts the live channels (with *Films* and *Series* for a sign-in) and TV starts by itself
  after five seconds, as after a first playlist in Settings. **Watch live TV now** goes at once.
- What it leaves out, a name for the playlist, a playlist file, the player name a provider wants,
  favorites, categories and playback preferences, is in Settings, whenever it is wanted. **More
  options in Settings** opens Settings → Playlists from the quick setup; Back from Settings comes
  back to it while there is still no playlist.
- Back steps back a screen; on the first screen it leaves MotionTV. A sign-in that was refused comes
  back as it was typed, with the reason and *Nothing was changed*.

The quick setup appears only while there is no playlist and no PIN: once a PIN is set, Settings and
its PIN come first, as before. It is `BuildConfig.QUICK_SETUP` (`true` for the `play` build type,
`false` for FluxTV, whose first run is as described above).

If the playlist cannot be loaded and none was saved before (the TV started before its network was
up, or the provider is down), TV shows *Can't load the channels* and FluxTV keeps trying: as soon as
the network is back, and otherwise at growing intervals up to every 15 minutes. TV starts on its own
when the channels arrive. Meanwhile OK opens Settings, to check the playlist.

HTTP (cleartext) playlists and streams are allowed, since IPTV feeds are frequently plain HTTP.
Channels can be HLS, DASH or plain MPEG-TS over HTTP, as long as they are not DRM-protected. An
HLS channel whose address does not end in `.m3u8` plays too: one ending in `.m3u` is opened as HLS
straight away, and when the player cannot tell another stream's format, FluxTV tries it once as HLS.
What such a channel turned out to be is remembered, also after FluxTV is closed, so it opens the
right way from its first try the next time.
The playlist itself can be `.m3u` or `.m3u8` either way. Headers written after a `|` in a channel's
address, as in playlists made for Kodi (`http://…|User-Agent=…&Referer=…`), are sent as headers.
Sound in AC-3, E-AC-3, MP2 or DTS plays on TVs without a decoder of their own for it (FFmpeg). A
channel in a format FluxTV has no player for (RTSP, Smooth Streaming) shows *Unable to play this
channel* rather than closing the app.

## Start when the TV turns on

By default FluxTV starts itself, straight into live TV, whenever the TV comes on. Turn it off in
**Settings → Preferences → Start FluxTV when the TV turns on**.

**Android 10 and newer need one permission.** Those versions refuse to let an app open itself while
none of it is on screen, which is exactly what starting after a boot or a wake asks for, and the
platform's documented exemption is "Display over other apps". FluxTV asks for it in the manifest so
it appears in that screen's list, never draws an overlay with it, and leaves the decision to the
administrator: when it is missing, **Settings → Preferences** offers **Allow FluxTV to open itself**
right under the toggle, which opens Android's screen for it. By adb instead:

```bash
adb shell appops set com.fluxtv.app SYSTEM_ALERT_WINDOW allow
```

Android 9 and older (e.g. the MiTV) never blocked it and need nothing extra. Android may also let a
start through on its own when FluxTV still owns a task on the Recents screen, so it can work without
the permission — the `[wake]`/`[boot]` lines in the Diagnostics history say whether it actually did.

A TV turns on in two different ways, and FluxTV covers both:

- **A real boot** (power loss, restart). Android sends `BOOT_COMPLETED`, which `BootReceiver` picks
  up from the manifest even when FluxTV is not running.
- **Waking from standby**, which is what the remote's power button actually does: it suspends the TV
  rather than switching it off, so no boot signal follows and the TV simply shows whatever it had on
  screen before. `StandbyWatcher` listens for the wake (`ACTION_SCREEN_ON`) and brings FluxTV to the
  front. Android only delivers that signal to receivers registered in code, so this half works while
  FluxTV's process is alive — Android normally keeps it cached through a standby — and the wake of a
  TV that killed the process in the meantime goes unheard. The `[wake]` lines in **Settings →
  Diagnostics → History** record each screen-off and wake, and what FluxTV did about it.

Because waking the TV is treated as turning it on, FluxTV also comes to the front when the TV wakes
while another app was left on screen. Turn the preference off if that is not what you want.

To see how long it took, open **Settings → Diagnostics → History**: after a boot-start there are three
`[boot]` lines (boot signal, FluxTV on screen, picture playing), each with the seconds since the TV
powered on, so the gaps between them are the start-up delay. The first line also says where the
start-up time went (process start, app init, setting read).

**Start-up speed.** Android gives the boot signal to every app in turn, so FluxTV's receiver asks for
the highest allowed priority. On the MiTV that moved the launch from 82–88 s to 54–61 s after power-on
(picture playing at 64–70 s instead of 91–104 s). A sideloaded *debug* APK is otherwise run uncompiled
(`status=run-from-apk`), which makes the first seconds after boot slower; after each `adb install` of a
debug build you can compile it on the TV (saved about 5 s of process start-up there). A release build
is compiled when it is installed, so it doesn't need this:

```bash
adb shell cmd package compile -m speed -f com.fluxtv.app
```

### Which channel it opens on (MotionTV)

FluxTV opens on the last channel watched. MotionTV leaves the choice to the administrator:
**Settings → Preferences → Opens on** (*When MotionTV opens*) is **Last channel**, the default and
what FluxTV does, or **A chosen channel**, the same one every time, for a household that always
starts on the same channel.

- **◀ ▶** switch between the two. *A chosen channel* takes the channel on now, and the line names it
  (*Opens on 2 Big Buck Bunny*), so most of the time that is all there is to do.
- **OK** opens the list of channels to choose another: it starts on the one chosen (✓; ▶ marks the one
  on now), **▲ ▼** move, a **number typed on the remote** goes to that channel (or the next one
  there is), **OK** chooses it, and **Back** leaves the choice as it was. On a phone, Preferences has
  **Last channel** and **A chosen channel**, and **Change** opens the list, with *Find a channel*.
- **Opening** is a start (from the home screen, or by itself when the TV turns on), opening it again
  from its icon while it is in the background, and on a TV, waking from standby, which is how most
  TVs turn on. Coming back from Settings, from another app by Back or the recent apps, or a phone's
  screen coming back on, goes on with the channel that was on; after standby or Home, **◀** goes back
  to it. Putting another playlist in use opens on its last channel.
- Each playlist keeps its own chosen channel, as it keeps its favorites. If the chosen channel is not
  among those TV shows (only favorites shown, and it is not one) or the provider removed it,
  MotionTV opens on the last channel, and Preferences says why under *Opens on*.
- **The TV never wakes in Settings.** Settings left open when the TV goes into standby closes, and
  so does Settings left open behind another app when the TV turns on: whoever turns the TV on finds
  a channel playing (the one *Opens on* says), not a screen they may not know how to leave, and a
  Settings PIN is asked again next time. While there is nothing to watch yet, Settings stays, as it
  is where channels are added.

FluxTV, from GitHub, has no such setting and opens on the last channel, as it always has
(`BuildConfig.CHOSEN_START_CHANNEL`, true in the `play` build type only); it also wakes in Settings
when Settings was left open (`BuildConfig.CLOSE_SETTINGS_ON_STANDBY`, likewise MotionTV's only).

### After a force-stop

Force-stopping FluxTV (Settings → Apps → Force stop) leaves it in Android's *stopped* state, and that
state is not cleared by a reboot: the app gets no boot signal, has no process to hear a wake, and a
wake from standby does not send Home either, so nothing inside FluxTV can bring it back. Only a
process that is not FluxTV's can, and FluxTV uses one when [Shizuku](https://shizuku.rikka.app/) is
running on the TV: it asks Shizuku to run a small helper (`WakeDaemon`) in a process of its own, as
the shell user. A force-stop of FluxTV does not touch that process. It checks the screen state twice a
second, and when the TV wakes while FluxTV has no process it starts FluxTV the way `adb shell am start`
does. While FluxTV is running, `StandbyWatcher` does this and the helper stays out of the way.
**Settings → Preferences** shows *Allow FluxTV to use Shizuku* (once, in Shizuku's own dialog) and then
*Shizuku helper active*; the Diagnostics history records `Shizuku helper running` and, after a wake
that needed it, `The TV woke while FluxTV was not running: the Shizuku helper started it`.

The helper lives as long as Shizuku does. On a TV that is not rooted, Shizuku has to be started again
after each restart (Android 9: from a computer over adb), and until then a force-stopped FluxTV stays
off, through a restart too, until someone opens it. FluxTV starts the helper again as soon as it runs
with Shizuku up, and an app update replaces it, so the helper never runs old code. If Shizuku shows
FluxTV as not allowed after an update, switch it off and on in Shizuku's list (or press the Settings
button again). Without Shizuku, FluxTV behaves exactly as before.

FluxTV deliberately does not register as the TV's Home app, although Android starts the Home app at
boot and on the Home key, which would also bring a stopped app back: as the Home app it could not be
left, because Back and *Exit FluxTV* would just start it again. Tried on the MiTV, and given up.

Another app that starts itself at power-on can still cover FluxTV a few seconds after it comes up (on
the MiTV, AT4K's boot receiver did, once FluxTV was the Home app). Nothing in FluxTV fights that, but
if it happens before FluxTV has tuned its first channel, FluxTV waits and tunes once it is back on
screen instead of playing behind the other app.
Force-stopping the other app keeps it from receiving the boot signal until someone opens it by hand;
Android 9 does not let the shell disable just its receiver.

## Standby and the picture

Going into standby takes the video surface away from FluxTV, and a decoder that was playing cannot be
relied on to move onto the new surface the TV builds on wake: many TV decoders accept it and never
produce another frame, which looks like a channel playing with a black screen. So FluxTV stops
playback when it leaves the screen and re-tunes the channel once it is back with a surface of its
own, which builds a fresh decoder and rejoins the live edge — a live stream has moved on during a
standby anyway. The same applies on the way back from Settings and from another app. Expect the
couple of seconds a normal channel change takes, with the channel banner while it loads.

A prompt or another app's see-through screen opened over FluxTV is not leaving the screen: the
picture still shows, so on a TV the channel plays on under it. Android's "Start recording or
casting?" when someone asks to see the TV's screen is one, "Allow USB debugging?" another; either
used to freeze the channel until someone answered it with the remote. On a phone such a screen
still pauses the channel.

## When a channel stops

Every problem that keeps a channel from playing normally is shown on screen for as long as it lasts,
with a picture that can be understood without reading, and goes away by itself once the channel plays
again. FluxTV fixes what it can by itself; nothing asks the Viewer to choose anything. The same three
signs are used throughout: **three slowly moving dots** mean "wait, FluxTV is on it", an **icon**
says why (the table further down), and a few plain words say it for those who read.

| What happens | What the screen shows | What FluxTV does |
|---|---|---|
| A channel takes more than 1.5 s to start, or stops to load for more than 1.5 s | The moving dots, in the middle | Waits; starts it again after 15 s (start) or 8 s (stall). A stall that is filling up again by then is waited out, for up to 30 s |
| FluxTV is trying the channel again | Icon + dots + *Connection interrupted. Trying again…* (or *No network connection.*, *Channel temporarily unavailable.*) | Tries again, with growing pauses, about 45 s in all; about 3 s for a channel the provider says it does not have (HTTP 404 or 410) |
| Those tries did not bring it back | The full *Reconnecting…* screen (below) | Tries again every 30 s, for as long as the channel is on screen |
| The network is gone, while the channel still plays what it buffered | *No network connection*, crossed-out Wi-Fi, top right | Starts the channel again the moment the network is back |
| The channel keeps stopping to load (3 times in 2 minutes) | *Slow connection*, faint Wi-Fi, top right | Lowers the picture quality by itself; the notice goes after 2 minutes without a stop |
| The picture freezes while the sound plays on | The dots while the picture restarts; if it keeps freezing, *The picture has stopped.* with a paused TV | Restarts the picture at once 3 times, then every 30 s while it stays stopped. A busy box that is only falling behind (dropping frames, not frozen) is left to catch up instead of restarted |
| The TV cannot show this channel's picture | *Sound only.* with a loudspeaker | Nothing can: the sound plays on |
| Another app took the sound and paused the channel | *Paused.* with the pause sign, and **OK Play** | OK plays it again |

A lost or slow connection also shows in the channel list, under its title, and a lost network on the
start-up screen. Both follow what Android reports; a channel whose data keeps arriving although
Android reports no network does not show it, as a TV can report that wrongly.

Each try asks the provider for the channel once. A provider that answers that it does not have the
channel, or refuses it, is not asked again in the same moment: the answer would be the same, and
some providers block an account that opens connection after connection. (A channel sent as HLS or
DASH still has a missing segment fetched again at once, as it is usually there a moment later.)

If the channel still does not come back (about 45 s), a calm full screen takes over, made
to be understood without reading: the channel's **logo and number**, the same **slowly moving
dots**, and one word, *Reconnecting…*. There is nothing to choose: FluxTV keeps bringing the channel
back by itself, and the picture simply returns. OK tries again at once; ▲ ▼ change channel as always.

For whoever looks after the TV, the reason is in small print at the bottom, with an icon:

| Icon | Reason |
|---|---|
| Wi-Fi crossed out | No network connection |
| Faint Wi-Fi | The connection to the channel keeps failing (server not answering, or too slow) |
| Padlock | The provider refused the channel: often another TV on the same subscription, or an ended subscription |
| Magnifier | The provider does not have the channel (moved, or removed from the playlist) |
| TV | This TV's decoder failed, perhaps only for now |
| "i" | Temporarily unavailable: the provider is not sending it |

The same icons go with the message while FluxTV is still trying again, before this screen.

A channel this TV cannot play at all (protected, or in a format it cannot decode) shows a
**crossed-out TV** and "▲ ▼ Change channel" instead of the dots: nothing will bring it back.
**Settings → Diagnostics → History** has the details, such as the HTTP status the provider answered.

## Remote control

| Button | In TV (watching) | In the channel list |
|---|---|---|
| **▲ / Channel +** | Next channel | — |
| **▼ / Channel −** | Previous channel | — |
| **◀ ▶** | **◀** Back to the channel watched before, as **Last channel** does (the channel banner while there is none yet); **▶** Show the channel banner, as **Info** does | **◀** moves from the channels to the categories, and from the categories to **⚙ Settings**; **▶** goes back |
| **▲ ▼** | — | Move through the channels, or through the categories (the channels on the right follow) |
| **OK** | Open the channel list (with no channels yet: open **Settings**) | Watch the highlighted channel; on a category, open its channels; on ⚙, open **Settings** |
| **Hold OK (2s)** | Open **Settings**: a ring fills around ⚙ while OK is held (*Keep holding OK for Settings*), then says *Let go of OK to open Settings* | — |
| **OK (long-press on a row)** | — | Add/remove favorite ★; a message at the top says which |
| **Back** | Show the channel list (the current channel's category, e.g. Maroc) | Step up: channels → categories (or ⚙) → leave FluxTV |
| **0–9** | Go directly to a channel number: the channel's logo and name show as the digits are typed (or *No channel 55*) | Same |
| **Last channel** (on remotes that have it) | Back to the channel watched before; again to return (as **◀**) | Same |
| **Info / Guide** (on remotes that have it) | Show the channel banner with what is on now and next; again to hide it (as **▶**) | — |
| **Volume** | Standard TV volume | Standard TV volume |
| **MENU / SETTINGS** | Open **Settings** | — |

The channel list has two columns: **categories** on the left (Favorites and All channels first, then the
playlist's own groups with their channel counts) and the **channels** of the highlighted category on the
right. It opens on the category of the channel you are watching, with that channel selected. Above
the categories (▲ from the first one) is **Find a channel**: OK opens the TV's keyboard, and the
channels column lists, as each letter is typed, every channel whose name holds it (case and accents
ignored) or whose number starts with it; ▶ goes into them, ◀ back to the field, and Back clears the
search. A letter typed on a keyboard anywhere in the list starts a search too. When the
channels of a category start with its name, as many providers name them (*|FR| DISNEYPLUS EVENTS
01*, *02*…), the list leaves that start out and shows what tells them apart (*01*, *02*…), which a long
name would otherwise lose to the *…* at its end; the category's name is at the top. Most of them
starting so is enough: a title the provider puts first (*##### DISNEYPLUS EVENTS #####*) or a name
written a little otherwise (without the first *|*, in other capitals) stays as it is, or loses the same
start, and no longer keeps all the others whole. A country's or a language's code counts as said by
a category that names it: under *ARAB| MOROCCO المغرب*, *|MA| POP CHOUMICHA* is *Pop Choumicha*.
The label a provider puts before a name (*|MA|*, *FR|*, *AR:*) that the category does not say is a
small badge before it, as on posters, and so is the one before a category's name (*ARAB*, then
*Rotana روتانا*). Names written all in capitals read in ordinary ones (*POP MASRAHIYAT* is
*Pop Masrahiyat*), initials and codes kept (*MBC*, *HD*, *2M*, *beIN*): **Preferences → Tidy
capitals** turns it off. A name still too long for the list, whatever its
playlist and the text size, can be read whole: once the remote has rested on its row for a second, it
slides to the left to show its end and comes round to its beginning, three times with a pause
between them, then rests at its beginning until the row has the focus again (a name in Arabic or
Hebrew letters slides the other way, from its beginning at the right). Its edges fade rather than cut
letters in half. A row a held ▼ passes over does not move. On a phone, nothing in the list slides: a
long name goes on to a second line, and the channel playing's name is whole in the heading above the
list, where what is on now slides when too long. The time is at
the top right of the list. At the far left of the list is **⚙ Settings**: from the categories, press
**◀** once more.

**Large playlists** (20 000 channels and more) scroll as smoothly as small ones. A held **▲ ▼** moves
the list one row per frame the TV draws: where the TV is slower than the remote's repeats, the extra
repeats are dropped instead of queuing, so the list stops as soon as the arrow is let go. *Find a
channel* searches in the background: the list keeps answering while the letters are typed, and lists
*Looking for…* until the first answer comes. What is on now is looked up once per channel, not again
each time its row scrolls back into sight. The same goes for the phone's list and search.

**Settings with any remote.** Hold OK and MENU open Settings, but a TV's own remote often sends
neither: when an Android TV box is worked with the TV's remote through HDMI-CEC (an LG or Samsung
remote, among others), the TV keeps the MENU or ⚙ key for its own menu, and holding a key can reach
FluxTV as several short presses. **OK, ◀, ◀, OK** — open the list, go to the categories, then to ⚙ —
uses only the arrows and OK, which every remote sends, and takes the same four presses from any
category.

**Every remote has what the others' extra keys do.** Many remotes have no Last channel, Info or Guide
key. So while watching, **◀** goes back to the channel watched before (and again, back
again) and **▶** shows the banner with what is on now and next, without changing channel. Before any
channel change, there is no channel to go back to: **◀** shows the banner then, so that the key is
never seen to do nothing. Typed channel numbers show where they lead as each digit comes: the
channel's logo and name under the number, and *OK to watch*; or *No channel 55*, at once, while one
more digit can still lead to a channel. After 2.5 s without a digit, or with OK, the channel shown
is the one that plays.

**Holding OK shows what it does.** After a moment, a ring around ⚙ fills over the rest of the two
seconds, with *Keep holding OK for Settings*; once it is full, *Let go of OK to open Settings*, and
Settings opens when OK is let go (not as the ring fills, so that the rest of the hold does not press
what has the focus in Settings). Let go sooner, OK is an ordinary press: the channel list. A plain
press never shows the ring. While there are no channels to list (*Loading channels…*, *Can't load the channels*, *No
channels yet*), the screen shows **Open Settings** and OK opens it.

Back takes two presses: watching → the channel list → leave FluxTV (◀ in the list is what reaches
the categories and Settings). The last channel (one watched for a few seconds) is remembered, so the next launch resumes
it. Choosing the channel that is already playing just closes the list, plays it on if something
had paused it, and shows its banner, so it is also a way to see what is on. **Home** also leaves (the app stays in the background), and **Settings** (⚙ in the
channel list, hold OK, or MENU) has **Exit FluxTV**. Accidental repeated presses are debounced to one action per press.

## On a phone or tablet

FluxTV recognises a phone or tablet by itself (a device that is not a TV and has a touchscreen; a TV
box without a touchscreen is always treated as a TV) and lays Easy Mode out for touch. The channels,
favorites, programme guide, text size and Settings are the same as on the TV.

**Held upright**, the picture is at the top. Under it are the channel playing (number, logo, name,
and what is on now and next with a progress bar) and a ★ for the favorites; below them is the
channel list, always on screen: **tap a channel to watch it**. Swipe the picture up or down to
change channel. ⚙
Settings is in the top right corner of the picture. Sideways, the picture and its player controls
stay on the left and the category/channel browser stays on the right. The channel list starts in the
category of the channel playing. **All categories**
opens a searchable list of full-width category rows; the category being browsed is marked. Each
category's channels have their own search (by name, accents ignored, or by number) and a category
switcher with Previous and Next arrows in the playlist's order. Tap its center category name (marked
with a down chevron) to open the category list; selecting a row opens that category's channels. The
arrows stop at the ends. Search and category navigation do not change playback; only tapping a
channel does, and its visible row says **Playing**. Back closes search, then returns to the category
list. Each category remembers its
unfiltered scroll position, and a channel search does not carry into another category. When the
channels a search finds are not all in the category browsed, **N more in all channels** under them
opens the same search in All channels.

**Larger controls (MotionTV only).** The ★ sits beside the channel's name. Channel and category
rows in the list are taller, with larger names and numbers. Sideways, Previous and Next, Pause,
**Channels** and the ★ are larger. FluxTV from GitHub keeps its sizes.

**Where the buttons lead (MotionTV only).** In landscape fullscreen, Previous and Next name the
channel they lead to, *1 · World News*: the one a swipe would play, in the order of the channel
numbers (only the favorites, while only they are shown), going round at either end. Where the number
and name do not fit, the name shows alone, in slightly smaller text if need be. After a channel change,
**Back to** and the channel watched before show at the bottom left of the picture: a tap goes back
to it, as ◀ does on a TV, and the button then names the other one. Sideways, the names are under ‹
and ›, and Back to is at the top beside the clock. FluxTV from GitHub has neither.

**Sideways**, the picture and its player controls are on the left, with the category and channel
browser on the right. The player strip shows the channel number, name and category/language badge,
Previous, Play/Pause, Next, Favorite and Fullscreen. The browser remains available while playback
continues; selecting a channel is what changes playback. **Fullscreen** hides the browser and expands
the picture. A tap shows the fullscreen controls for eight seconds after the last touch: **‹ Previous**,
**Channels** and **Next ›** in the middle, with Settings and the button back to the split layout at the
top. **Channels** returns to the same category and scroll position. A channel change shows its
banner, as on the TV.

| Gesture | Does |
|---|---|
| **Tap a channel** | Watch it (the one already playing: show what is on, and play on if it was paused) |
| **Swipe up / down on the picture** | Next / previous channel (like ▲ / ▼ on the remote) |
| **Press and hold a channel** | Add it to the favorites, or take it out; a message says which |
| **Tap the picture** (sideways fullscreen) | Show or hide the controls |
| **Back** | Close search, return to categories, then leave fullscreen (back upright if it was entered upright, else to the split layout); finally leave FluxTV (MotionTV first shrinks the picture into its small player, below) |

The full-screen button turns the screen at once, whichever way the phone is held. With auto-rotate
on, the phone takes over again once it is held the new way; with the rotation locked, the screen
stays as the button left it, so full screen works with the lock on too.
A tablet (or an unfolded foldable) is never turned by FluxTV, as Android 16 no longer lets an app
turn a large screen and Google Play asks apps not to: it shows the screen as it is held. Upright, it
has no full-screen button; held sideways, the full-screen button there gives the picture the whole
screen, and a film plays the way the tablet is held.

**Pausing.** Sideways, **Pause** sits between Previous and Channels while the channel plays. Paused,
the picture shows the large **Play** button, which goes on from that moment while the provider still
has it, and from the live picture otherwise, or after a pause of more than 30 minutes. Another channel
or Try again plays live. A TV has no pause: the remote's keys are all taken while watching.

**The small player (MotionTV only).** Back on the picture, or the **⌄** button at its top left (in
the controls when sideways), shrinks it, in a quarter of a second, into a small player in a bottom
corner, and the channel list takes the whole screen under a *Channels* heading with ⚙ Settings, with
more channels in sight. Sideways it works the same way, with Find, the categories and ⚙ on one
line, so that more channels fit in the height. The channel plays on without a break: it is the same
video view, only drawn smaller, so nothing reconnects, buffers or goes black. Scroll and search the
list freely: nothing changes channel until one is tapped, and a channel tapped plays in the small
player, which stays small.

| On the small player | Does |
|---|---|
| **Tap** | Make the picture big again, on the channel playing (so does tapping that channel in the list) |
| **Swipe up / down** | Next / previous channel, as on the big picture |
| **Drag sideways** | Move it to the other bottom corner (a quick flick is enough); it stays there, also when the phone turns |
| **×** | Close it: the channel stops, and stays stopped until a channel is tapped in the list |
| **Play** (after Android paused the channel) | Play it again |

Swiping down never closes it, as that is the previous channel. **Back** from the small player leaves
MotionTV, which stops the channel; **Home** from it goes into the small window below. FluxTV from
GitHub has no small player, and neither edition has one on a TV.

**In a small window (MotionTV only).** Leave MotionTV while a channel plays (Home, the recent apps,
another app) and the channel keeps playing in a small picture-in-picture window over the other
apps, on Android 8 and newer. It is moved, resized and closed like any such window; a tap on it shows
Android's buttons for it, with MotionTV's **Previous** and **Next** channel (and **Play** once
Android paused the channel for another app's sound), and the middle one brings MotionTV back full
screen, as it was. The window shows the picture alone; the dots while a channel starts, an icon when
it cannot play, and the channel's name for a moment after a change. Closing it stops the channel, as
leaving always did. Leaving from Settings, or with a channel that failed or that Android paused,
stops it as before, and **Back** still leaves without a window (from the small player). Home from the
small player goes into the window too, and the window comes back full screen with the picture big.
With the screen off, the channel
stops (or plays its sound on, with **Keep playing with the screen off**) and comes back in the window
once the phone is unlocked. Android's own setting (Settings → Apps → MotionTV → Picture-in-picture)
turns the window off. FluxTV from GitHub has no window, and neither edition has one on a TV.

What a phone does differently from a TV:

- **It never opens by itself.** Starting when the TV turns on (after a boot, or a wake from standby)
  and the Shizuku helper are for TVs only: on a phone FluxTV opens when it is opened, and its boot
  receiver is switched off.
- **Unplugged headphones pause the channel** instead of playing it out loud; a large **Play** button
  starts it again, as it does after another app took the sound. A phone call pauses it and it plays
  on afterwards. (A TV never pauses for the sound output: losing HDMI counts as the same thing.)
- **Settings** is reached with the ⚙ button (behind the PIN, if one is set), has a **Back** button at
  the top of each screen, and lays its buttons out on more lines where the screen is narrow. A
  playlist is added with **A link**, whose **Paste** finds the link in whatever was copied with it,
  or **A login**, where the provider's whole message can be pasted (see
  [Signing in to a provider](#signing-in-to-a-provider)); **Send it from another phone** shows the
  QR code for another phone to send either, as to a TV. **Start FluxTV when the TV turns on** and
  **Match TV refresh rate** are left out.
- The status bar shows while the phone is upright and hides sideways, and the screen stays on while
  FluxTV is open, as on the TV.

## Banner, programme guide and clock

Each channel change shows a banner at the bottom with the channel's number, logo, name and category.
When there is a programme guide, the banner also has two lines, **Now** (with when it started and
when it ends, and a thin bar under it for how much of it has gone) and **Next** (with when it
starts), and stays on a little longer (7 s instead of 4.5 s) to be read.
A large clock with the day and date shows at the top right together with the banner. **▶** on any
remote, and the Info or Guide key on remotes that have one, show the banner again without changing
channel. On MotionTV the banner also says, at its right, which channel **◀** goes back to
(*◀ Back to* over *1 · World News*), from the first channel change on.

The guide is the XMLTV file the playlist names in its first line (`#EXTM3U url-tvg="…"`, or
`x-tvg-url`), or the link set for the playlist in **Settings → Playlists → (playlist) → Programme
guide**, which comes first. Gzipped guides (`.xml.gz`) are fine. FluxTV fetches it in the
background about 20 seconds after the first channel plays, so it never holds up the picture, then
again when it is 12 hours old (it checks every hour), and when the playlist in use or its guide link
changes. It keeps only what the banner needs, the playlist's channels from 3 hours ago to 36 hours
ahead, titles only, and saves that, so the banner has it right after a restart. A guide that cannot
be fetched leaves the last one in place, and it is tried again an hour later. When a playlist
refresh brings channels the guide was not cut down for, the guide is fetched again at the next hourly
look, so new channels get their programmes too. Titles written with HTML names for letters
(`M&eacute;t&eacute;o`), as some generated guides have them, show as letters (`Météo`).

A channel is found in the guide by its `tvg-id` (with or without the feed iptv-org guides add:
`AlAoula.ma` finds `AlAoula.ma@SD`, while an exact id always wins, so `2MMonde.ma` never gets the
`2MMonde.ma@Plus1` feed's times), else by its name, else by its `tvg-name`:
`FR: TF1 HD`, `FR - TF1 HD`, `|FR| TF1`, `TF1 (backup)` and a guide's `TF1` all match, because a
short country tag in front, bracketed notes, words like HD/FHD/4K, accents, spaces and punctuation
are left out of the comparison. A playlist whose guide is in another time zone can say so with
`tvg-shift` (in hours, on a channel or on the `#EXTM3U` line for all of them), and the guide's
times are moved by it. A programme with titles in several
languages shows the one in the TV's language. **Settings → Playlists → (playlist)** says how many
channels have Now and Next and when the guide was fetched, or why it could not be; the Diagnostics
history has a `[guide]` line for each fetch (never the link, which can hold the account details).

The channel list shows what is on now after each channel name, in smaller grey letters on the same
line, so rows keep their height and a long title is cut short before the name is. Channels the guide
does not have show their name alone, as before. **Settings → Preferences → Show what is on in the
channel list** turns this off.

This is deliberately not a guide grid (see Non-goals): the Viewer gets what is on, without a new
screen to learn. A missing, old or unreachable guide never holds up or stops a channel: the banner
and the list simply leave the programme out.

## Text size

**Settings → Preferences → Text size on TV** makes all the text the Viewer sees, the banner, clock,
channel list and messages, 25% (**Large**) or 50% (**Extra large**) larger than **Normal**. The
channel list's panel and columns widen with it, so names keep as much of their length as they can.
Settings itself keeps its normal size, since the administrator uses it; the line under the choices
shows a channel name at the chosen size. Even at **Normal**, the smaller words on a TV, the key hints
at the bottom of the screens, the channel counts, the names under the rail's buttons and the films'
titles under their posters, are large enough to read from across the room.

## Even volume between channels

Channels are broadcast at very different loudness, so without help the Viewer turns the volume up on
one channel and down on the next. **Settings → Preferences → Even out the volume between channels**
(on by default) brings quiet channels up by as much as 10 dB and loud ones down by as much as 12 dB.
It follows each channel's level over a few seconds, so the sound inside a programme keeps its shape;
after a channel change it adapts faster for a few seconds, starting no louder than the new channel
itself (a quiet channel's boost is not carried onto the next one). Silence is not turned up, and a
limiter keeps the result under full scale; it looks 10 ms ahead, so it turns a loud moment down
smoothly instead of with a click. Switching it off or on takes effect at once.

It works on the sound FluxTV decodes (on the TV's own decoders or FFmpeg). Sound the TV passes
through undecoded to an amplifier or soundbar (AC-3 over HDMI, say) cannot be levelled.
**Settings → Diagnostics → Volume levelling** shows the gain it is applying to the channel playing,
or says that it is off or not possible for this sound.

## Administrator / Settings

Reached only by a deliberate step — **⚙ Settings** at the far left of the channel list (OK, ◀, ◀, OK),
**hold OK**, or the **MENU** button — so watching and changing channels never lead into it by
themselves; the ⚙ works with every remote (see [Settings with any remote](#remote-control)).
Optionally protect it with a **PIN** (Preferences).

On a TV, Settings opens on a menu down the left of the screen — the five sections below, then
**Back to TV** and **Exit FluxTV** under a line — and a panel on the right about the line the remote
is on: what that section is for and where things stand (the playlist in use and its channels, the
favorites, the preferences, the last channel's decoding, the version and whether it is up to date).
**▲ ▼** move through the menu, one line at a time; **OK** or **▶** opens a section; **Back** returns to
TV. Each section says where it is above its title (*Settings ›*, or *Settings › Playlists ›*) and what
Back does at its foot, and Back returns to the menu with the section just left in focus. The time is
at the top right, as in the channel list.

**Preferences** on a TV is laid out the same way: the settings down the left, each with its state
(On / Off and a switch, the option chosen, or the value), and on the right a panel about the one the
remote is on — what it does, its options, and the field of a setting that is typed. **OK** switches a
setting on or off; **◀ ▶** (or OK) step through the options of a choice (on MotionTV's *Opens on*,
OK opens the list of channels instead); **OK** or **▶** on *Player name* or *Settings PIN* goes into
the panel to type it, and **◀** or **Back** comes back to the list. A permission that *Start with
the TV* still needs is said under its name, and its button is in the panel (**▶**). Sections:

- **Playlists** — add a playlist by what the provider gave (**A link** or **A login**, typed or sent
  from a phone), see the saved ones with the one in use marked **IN USE** and how each login's
  subscription stands, and open one to **Use this playlist**, refresh it, rename it, change its link,
  set its programme guide link, or delete it. See [Playlists](#playlists) below.
- **Channels & favorites** — curate favorites (OK toggles ★) and **Show only favorite channels**, the
  one place it is set, so a 2,000-channel subscription can show your grandfather just the handful he
  watches. Favorites
  belong to the playlist in use; a playlist with none shows all its channels even in favorites-only
  mode, rather than nothing.
- **Preferences** — text size on TV (Normal / Large / Extra large), tidy capitals in channel names,
  even volume between channels, max quality (Auto / 720p / 1080p), refresh-rate matching (switching it off puts
  the TV back in its own mode at once), on MotionTV the channel it opens on
  ([Which channel it opens on](#which-channel-it-opens-on-motiontv)), auto-refresh interval, the **player
  name** sent to the provider (User-Agent: some providers only serve players they know; empty means
  `FluxTV/1.0`; it is used for every saved playlist), and the Settings PIN.
- **Diagnostics** — live stream health and a persisted event history for troubleshooting: channel
  reachability, resolution, frame rate, **hardware vs software decoding**, codecs, bitrate,
  bandwidth, buffered duration, dropped frames, buffering events, recoveries, channel startup
  time (until the channel is ready to play) and the volume levelling gain. On MotionTV, **Time to
  picture** is how long the last channel took to show its first picture after it was chosen and,
  once three channel changes have been timed, what is typical of the last twenty (the middle one, so
  that one slow channel does not make the rest look slow); the history has a *Picture in … ms* line
  for each. If FluxTV ever closes by itself, the next start adds a *crash*
  line saying what failed and where; a picture that froze while the sound played on is restarted
  and noted under *decoder*. Each *error* line says what caused it: the HTTP status the provider
  answered (`HTTP 403 Forbidden`: refused, often another TV on the same subscription; `HTTP 404`:
  no such channel; `HTTP 5xx`: the provider's server failing), or what failed underneath, such as
  a certificate the TV does not trust or a server name that does not resolve. *recovery* lines show
  the healing behind the error screen: each background try (with a new player and connections),
  each playlist reload it asked for, and *playing again after N background tries* once it worked.
  The version of FluxTV running is at the top.
- **Updates** — the version running and the newest one, what the updater is doing, **Check for
  updates** and **Install now**, how updates install on this TV and what it still needs for that
  (with the button to allow it), **Update FluxTV automatically** (on by default), and the update
  address. See [Updates](#updates).

## Playlists

FluxTV keeps any number of saved playlists, each with a name the administrator chooses, and shows the
channels of **one** of them, the one in use. Channels of different playlists are never combined, and
everything about choosing between them lives in **Settings → Playlists**: Easy Mode never shows a
playlist name, link or choice, and the Viewer is never asked to pick one, unless the administrator
lets them (below, *Letting viewers switch*).

**Settings → Playlists** first asks *What did your provider give you?*, in the words providers use,
each with an example of what it looks like in their message:

- **A link** (`M3U`) brings live TV. **A login** (`Xtream`: a server, a user name and a password)
  brings live TV, films and series. *Got both? Choose A login: it also brings films and series.*
- On a TV, **Use your phone** comes first, marked *Easiest*, and has the focus: typing a link with a
  remote is the slowest way. On a phone, **A link** and **A login** are two tiles side by side, one
  above the other as full-width rows when the phone's text is large, and **Send it from another
  phone** is under them.
- **Saved playlists** says what each one is (*Xtream login · 28 channels*, *M3U link*, *File on this
  device*), marks the one in use **IN USE** with when it was last updated (*Updated today 04:38*, with
  **Refresh** beside it on a phone), and under a login, how its subscription stands, from what the
  provider last said: *Active until 12 Mar 2027*, or from a week before its end a warning, in words
  and the warning colour (*Ends in 5 days*, *Ends tomorrow*). One that has ended, was stopped by the
  provider or whose sign-in is no longer accepted is a warning too. What the provider said is kept
  with the playlist each time it is added, put in use, refreshed, or its screen opened, so the list
  asks no provider when it opens.
- **After adding**, a card says what the new playlist brought (*28 channels*, and for a login *Films*
  and *Series*), with **Use this playlist** (with a remote, it has the focus) and **Not now**. One that
  could not be added says why, in the warning colour, and that nothing was changed. The very first
  playlist is in use already, so its card has **Watch now** instead and starts TV by itself after five
  seconds (see [First run](#first-run)), wherever it was added from: typed, signed in, the demo, or
  sent from a phone.

- **Adding never switches.** A new playlist is checked (downloaded and read) and saved only if it
  works; a link that does not work changes nothing and gets a plain-language reason. It is not put in
  use either, except the very first playlist, which has nothing to replace. Switching is always the
  administrator's explicit **Use this playlist**.
- **Switching is checked first.** **Use this playlist** loads the playlist before it replaces
  anything; if it cannot be loaded, the playlist in use stays as it was. Once it loads, a card says
  *Now using “…”* with what it brought, and TV starts by itself after five seconds, on that
  playlist's own last channel, or its first: **Watch now** goes at once, **Films** and **Series** go
  straight to those for a login, and Back, moving off **Watch now** with a remote, or **Stay in
  Settings** on a phone stays.
- **One step from the list.** Under each saved playlist not in use is **Use this playlist** (with a
  remote, ▼ from the playlist), which says *Loading the channels…* while it loads; a switch is ⚙ →
  **Playlists** → **Use this playlist**. Opening a playlist gives its own screen, to refresh, rename,
  change or delete it.
- **Each playlist keeps its own** favorites and last channel, so switching away and back finds them
  as they were. The playlist in use is remembered across restarts, and only it is refreshed.
- **Channel numbers stay put.** A refresh keeps each channel's number, favorite and last-channel
  mark; channels the provider adds get the next numbers after the last one, and removed ones go
  without moving the others. This holds when the provider moves to another server too, within the
  same link or through **Change link**: a channel it still has is recognised by its name and its
  address apart from the server (`http://server:port`), or else by its name and category, or else, for
  a channel the provider renamed, by the same address under its new name. The HD, FHD and SD versions
  of a channel that share one guide id each keep their own, whatever order the provider lists them
  in, and one left out for a while does not hand its favorite to another. A new link to a list that
  is mostly another one starts again at #1.
- **A refresh never trades the channels for something that is not the playlist.** A line that is not
  a stream's address is not a channel, so a web page or a message a server sends in its place ("Account
  expired") loads nothing and the channels stay. A list that lacks more than a third of the channels
  there are (of 20 or more) is held back too: a server can send part of its list as if it were all.
  It is put in use once a refresh an hour or more later brings the same list, which the next
  scheduled refresh does, or at once with **Refresh now**.
- **Every refresh is in Diagnostics' history**, the scheduled ones too: how many channels, how many
  new and gone, or why nothing changed. Settings → **Playlists** says beside *Updated* when a later
  refresh failed or was held back (*last update failed today 09:12*), and **Refresh now** says what
  it changed (*Loaded 5,012 channels. 3 new, 2 gone.*). Starting FluxTV again does not download the
  playlist while the saved one is younger than the refresh interval: **Refresh now** does.
- **The playlist in use cannot be deleted**: put another one in use first.
- Playback trouble never switches playlists by itself; FluxTV keeps retrying the one in use. A
  channel the provider keeps refusing or no longer has does get the playlist in use reloaded (at
  most every 30 minutes), in case the provider moved it to a new address or renewed its token.
- Updating from a version with a single playlist keeps it, as the first saved playlist and the one in
  use, with its favorites and last channel.

### Letting viewers switch

A household with two or more playlists (a main package and a sports one, say) can let whoever is
watching choose between them without Settings: **Settings → Playlists → Let viewers switch
playlists**, shown once there are two or more, and off until it is turned on.

- **Where.** On a TV, **Playlists** is on the rail at the left of the channel list, under ⚙ Settings
  (◀ from the categories, then ▼). On a phone, a **Playlists** chip starts the row of categories.
- **What the Viewer sees.** A panel, *Choose what to watch*, with the playlists by the names given in
  Settings (so name them for the Viewer: *Sports*, *Family*), each with what it brings, *Live TV* or
  *Live TV, films and series*, and the one on TV marked *Watching now*. Never a link, a server, a user
  name or "M3U". With a remote, the focus starts on the one on TV; Back closes it.
- **Choosing one** says *Loading…* on its row, then the panel closes, TV goes on with that playlist's
  own last channel (or its first), and *Now watching “Sports”* shows for a moment. As in Settings, it
  replaces the one on TV only once it has loaded: one that cannot be loaded says *“Sports” could not
  be loaded just now. Still watching “Main”.*, and nothing changes; why is in **Settings →
  Diagnostics → History**.
- Turning it off takes Playlists away again; the PIN, if one is set, still guards Settings itself.

### Signing in to a provider

Many IPTV providers run their service on an Xtream Codes panel (or one that copies its interface) and
give their customers a server address, a user name and a password for apps, rather than a link.
**Settings → Playlists → A login** takes those three, as does the phone page. The server can be
typed as the provider wrote it: `provider.example:8080` will do, `http://` is assumed, and a whole
`get.php` link pasted there signs in on its own. On a phone, **Paste what your provider sent** takes
the provider's whole message instead (e-mail, SMS or chat, with its stars, emoji and quotes): the
server, user name and password are found in it, by their labels in English, French, Spanish, German
or Arabic (*Username:*, *Mot de passe :*, *Servidor:*, *كلمة المرور:*…) or in a `get.php` or
`xmltv.php` link, and filled in, saying which were found and which are left to type, with **Undo**.
A paste never signs in by itself: **Sign in and add** does. On **A link**, a provider's `get.php`
link is recognised as a login, which also brings films and series. The account is saved as its
playlist link (`http://server:port/get.php?username=…&password=…&type=m3u_plus&output=ts`), so from
then on it is a playlist like any other: it can be put in use, refreshed, renamed or deleted.

- **Live channels in the channel list.** The channels are read through the panel's player interface
  (`player_api.php`), which lists the live channels apart from the films and series. The panel's M3U
  playlist lists every film and every episode as a channel too, which makes a large account's
  playlist many times the size, too much for some TV boxes, and fills the channel list with things
  that are not channels. Channels the provider marks as adult are left out.
- **The same channels as the M3U link.** Each channel has the name, category, logo, guide id and
  address (`/live/user/password/id.ts`) the panel's M3U gives it, so a channel is the same channel
  either way: its number, favorite and last-channel mark carry over. A provider's `get.php` link added
  as a playlist, before this version or now, is read this way too; at its next refresh it loses its
  films, series and adult channels and keeps its other channels as they were. Channels come as
  MPEG-TS, which FluxTV is tuned for, unless the link asks for HLS (`output=m3u8`) or the account
  only allows HLS.
- **The programme guide comes with it**: the account's own (`xmltv.php`), with nothing to set. A
  guide link set in **Programme guide** still comes first.
- **Panels that differ.** A server without the player interface, or whose interface fails or lists no
  live channels, is read through its M3U playlist instead, without the films and series. Numbers that
  come as text, missing values and a byte order mark before the JSON are all read as meant.
- **How the account stands.** The playlist's screen in Settings shows the server and the user name,
  never the password, and asks the provider about the account each time it opens: *Subscription active
  until 12 March 2027. Up to 2 screens at once (1 in use now).* **Change sign-in** takes a new server,
  user name or password, kept only once the channels load.
- **Plain reasons.** When an account cannot be used, adding, switching and refreshing say why, in
  the provider's terms where it gives them: the user name and password were not accepted, the
  subscription ended on a date, the provider stopped the account (*Banned*, *Disabled*), the server
  could not be reached, there is no TV service at that address (often a missing `:8080`), or the
  account has no live channels. A refresh that fails this way keeps the channels there are.

### Films and series (Movies, Series)

An account with a provider also has its films and series. They are not channels, and they get a
place of their own: **Movies** and **Series**, under Settings in the rail at the left of the TV's
channel list (◀ from the categories, then ▼), and first in the phone's row of categories. Only a
playlist that is an account (signed in, or a `get.php` link) has them.

- **Browse.** The provider's categories at the left, the films or series of the one picked as
  posters, and **Continue watching** first once something has been
  started. The search field goes through the whole catalogue, ignoring case and accents. When no
  name holds what was typed, the names close to it are shown instead, under *Close to “…”*: a
  word with a letter wrong, missing, one too many or two swapped (*the crownd* finds *The Crown*);
  one letter in a word of four to seven, two in a longer one, none in a shorter word or a number.
  Movies and Series switch with one press at the top; Back returns to live TV.
- **Categories on a phone.** The category browsed sits between ‹ and ›, for the one before and
  after it, as the channels' does; tapping its name opens the list of all of them, in the posters'
  place, with **Search categories** at its top. A provider can have hundreds, and the row of chips
  that was there showed only the first few. Tapping one shows its posters; Back, or the arrow at the
  top, goes back to the grid as it was.
- **Posters on a TV.** Two rows show whole, as many posters across as the screen holds (five on a
  1280×720 TV), each with one line of title; the line under the grid gives the whole title, its
  year and rating, and what the keys do. ▲ ▼ move a row at a time, **CH+ CH−** (Page up, Page down)
  two rows; ▶ from the categories goes to the top row's first poster. The categories' column is
  wider, and a long name goes on to a second line rather than being cut.
- **Order.** Above a category's posters (▲ from its first row on a TV): the provider's order,
  newest first, A–Z, by year or top rated, the next one at each press; kept for next time.
- **Languages.** The label a provider starts a name with (*|FR|*, *|MULTI|*, *[EN]*) shows as a
  small badge on the poster instead of in its title, and not at all in a category with the same
  label. **Languages**, at the top (on a phone, first in the list of categories), lists the languages the categories
  have, with how many each: one turned off leaves out its categories, films and series, in the
  lists and in search, so a film the provider has in five languages shows once or twice.
- **Search on a TV.** The keyboard's Search key moves to the first poster found; Back clears the
  search and goes back to the poster, or the category, it was started from.
- **Continue watching.** OK plays on at once, a film from where it was stopped, a series from the
  episode to watch next; holding OK opens its page (on a phone: a tap, and a long press).
- **Series with no episodes.** A series whose page the provider gives without an episode, found as
  the page is read (also when it is read ahead, the remote resting on its poster), is dimmed and
  marked *No episodes*, then and the next times.
- **One category at a time.** A large account lists tens of thousands of films, tens of megabytes
  at once, too slow over a weak line and too large for some TV boxes. So a category is read when it
  is opened and kept for three hours; a search reads the whole list as it arrives, keeping only what
  matches (at most 300). Films and episodes the provider marks as adult are left out.
- **Nothing read for nothing.** A read nobody wants any more (another category, the search typed
  on, Back, or leaving Movies) stops its download at once rather than reading on to its end, so
  moving through categories or typing a title does not leave downloads running against a film that
  starts next, or against a provider that limits how often it is asked. A search is kept for three
  hours too, and one that adds to the words of a search that found everything there was (fewer than
  300) is looked for in what that one found, without asking the provider: typing "star", then
  "star wars", reads the catalogue once.
- **Kept within bounds.** What is kept is counted by the films, series and episodes it holds, at
  most 20 000 (5 000 on a box whose apps get 192 MB or less), the one used longest ago going first:
  a few large categories no longer take tens of megabytes beside a playing film's buffer. On such a
  box, starting a film also lets go of all but the list of categories; what is on screen stays.
- **When the network drops**, nothing has to be pressed. A category, a search or a page that could
  not be read is asked for again after 2 and 5 s without a word; then the screen says why, beside
  moving dots (*No network connection. FluxTV carries on by itself once it is back.*, or that the
  provider's server is not answering), and it is asked for again every 30 s, and at once when the
  network comes back, while FluxTV is on screen. A provider that refuses the account, or does not
  have what was asked for, is not asked again: the screen says so. A poster or a channel logo that
  could not be loaded loads again once the network is back.
- **A film's page**: poster, year, length, rating, genre, plot, director and cast, and **Play**, or
  **Resume from 12:34** and **Play from the start** once it was watched for more than 30 s.
  **Remove from Continue watching** takes it off that list.
- **A series' page**: its seasons, and each season's episodes, with how much of each was watched.
  It opens on the episode to watch next: the one stopped in, or the one after the last finished.
  An episode plays on into the next, across seasons. Episodes go by their own names, without the
  series' name, the S01E03 or the file name a provider repeats in them: *Episode 3* when nothing
  else is left.
- **The player** has FluxTV's own controls, large and named as the rest of the TV's screens, for
  the remote and for touch: any arrow or OK shows them, on **Play/Pause**; the time bar with the time
  gone and the length in large figures (◀ ▶ on it move 10 s at a time, and the film goes there
  once the presses stop); **Back 10 s** and **Forward 30 s**; **Previous** and **Next** episode; and
  **Sound & subtitles**, when the film has more than one of either, a list named by language (*Off*
  for no subtitles). The media keys of a remote (play/pause, fast forward, rewind, next, previous)
  work with the controls hidden. They hide 5 s after the last key while the film plays, and stay
  while it is paused. Back closes the list, then leaves the film. On a phone it turns the screen
  sideways, and a tap shows or hides the controls.
- **Up next.** In an episode's last 15 s, a card at the bottom right says which episode comes next
  and in how many seconds (*Starts in 12 seconds*), so it does not start without a word. It starts
  by itself as before; **Next** starts it at once, and **Back** stops before it.
- **Quick to start and to seek.** A film starts once 1 s is in, as a seek does; the last seconds
  played stay in memory where there is room (below), so 10 s back is instant; a seek lands on a
  keyframe within 2 s, with no decoding up to the exact frame; files without an index (MPEG-TS) can
  be seeked in by their bitrate. Its sound in the device's own language comes first. The TV's refresh
  rate follows the film's frame rate, as for channels (Preferences): a 24 fps film on a TV left at
  60 Hz judders.
- **Within the memory there is.** The buffer is capped at a quarter of the memory apps get, as live
  TV's, on every device. What was played counts against that cap too, so the last seconds are kept
  only as long as a third of the cap holds them at 25 Mbit/s, 15 s at most: a high-bitrate film's
  last 15 s took nearly the whole cap on a box that gives apps 192 MB, and left a second or two ahead.
  Where that is under 10 s, as wherever apps get less than about 360 MB (256 MB is common on phones),
  none are kept and all of the cap is for what comes next; 10 s back then reads from the provider
  again, a second or so.
- **One screen at a time.** Live TV is stopped, not paused, when Movies or Series opens: a paused
  live stream keeps its connection to the provider, and an account that allows one screen would
  then refuse the film. The channel is tuned again on the way back. The film player has its own
  player, built when a film starts and released when it is left, so the two never hold a decoder at
  once. A panel takes a few seconds to count a closed connection off, so a film it refuses as busy
  (403, 429, 458, 509) is asked for again after 1.5, 3, 5 and 8 s before the player gives up, never
  at once: the live channel just stopped, or the film's own connection before a seek, is what it
  was still counting. A paused film lets go of its connection too, so that it does not keep another
  screen out: leaving FluxTV (Home, standby) stops the film where it is, and coming back shows it
  again, paused there; a pause of more than a minute closes the connection, the picture kept on
  screen. **Play** goes on from the same place. A shorter pause goes on at once from what is buffered.
- **When the connection drops**, the film starts again by itself where it stopped, "Reconnecting…"
  on screen meanwhile: after 2, 4, 8 and then 15 s, six tries in all, and at once when the network
  comes back. Without a network it waits for it, without using up its tries, and it tries only
  while FluxTV is on screen. A server error (5xx) is tried again the same way; 30 s of playing gives
  back every try. While the film plays on from what it has loaded, *No network connection* shows at
  the top right, as for live TV. A film that stops to load says why in the middle after 8 s, beside
  moving dots (*No network connection. The film goes on once it is back.*, or *Waiting for the
  provider…*), rather than a spinner alone, and one that has loaded nothing more for 28 s is
  reconnected, as a try.
- **Where it got to** is saved every 10 s, on pause and on leaving, in a file of its own
  (`watch_progress.json`), for the last 300 films and episodes, apart for each playlist; deleting a
  playlist deletes its history. The last 5 % (at least 30 s) counts as watched: the credits.
- **A film cut off before its end** is not counted as watched. A panel that sends a film without
  saying its size, then closes the connection, makes the player see the end of the file. One that
  ends more than 10 s short of its length (or an episode that moves on to the next one that early)
  starts again where it stopped, as when the connection drops. If it ends at the same place again,
  the file does end there (a length worked out from the bitrate can be wrong), and it is left be.
- **When it does not play** after that, the player says why in plain words (the provider does not
  have it, refused it, the connection was lost, the device cannot play the format), with **Try
  again** and **Back**, and Diagnostics has the details. When what failed was the connection, the
  provider's server, or a provider still counting another screen (403, 429, 458, 509: the one the
  Wi-Fi dropped, often), the film goes on trying behind that screen, the dots beside the words:
  every 30 s (every minute for a provider counting screens), and at once when the network comes
  back, for as long as it is on screen; it then plays on from where it stopped. A panel that sends a film's `.mp4` address on to an HLS
  stream is noticed: the film is opened again as HLS.

### Adding channels from a phone

**Use your phone** (on a phone or tablet, **Send it from another phone**) shows a QR code. While that
screen is open, FluxTV answers on the home network at `http://<tv-address>:8790/<code>` (another port
if 8790 is taken), and that address is what the QR code holds. Without a camera, or from a computer,
the screen says to type only the TV's address and port, such as `192.168.1.20:8790`: that page asks
for the TV's four-digit code, which the screen shows beside the TV's name, and leads on to the same
page as the QR code. The page
names the TV and shows a four-digit TV code that the TV screen also shows, so it is clear which TV
the link goes to. It then asks **What did your provider send you?**, as the TV does and with the
TV's icons, as two cards of equal size: **A user name and password** (the key, *XTREAM*: live TV,
films and series) and **A playlist link** (the chain link, *M3U*: live TV), each with what it looks
like in a provider's message. A card opens its form, which names the way chosen beside its icon and
has **Change** to go back: the server address, user name and password, which the TV gets as the
account's playlist link (see [Signing in to a provider](#signing-in-to-a-provider)), or the
**Playlist link**; each with an optional **Name**, and **Send to TV**. The TV then checks it and
both screens say how it went; on the phone, what did not work comes back in its form to be
corrected.

On MotionTV ([Quick setup](#quick-setup-motiontv)) a third card is under the two, **Not sure
which? Paste their whole message**, for the message as it came (an e-mail, WhatsApp or text):
**Send to TV** sends the account's link when the message has one, a sign-in when it holds a server
address, user name and password, or else the playlist link in it. A message that holds only part of
a sign-in comes back as the sign-in form with what was found filled in (*Found the user name and
password. Type the server address.*). There is no name to choose there (it can be given in Settings
later).

The phone page is a setup session, not a service that is always on:

- It answers only while the QR screen is open in Settings (behind the PIN, if one is set), or while
  MotionTV's quick setup is on a TV's screen (on a phone, its *Send it from another phone* screen).
  Leaving that screen, the TV going to standby or another app taking over ends it, as do 15 minutes.
  A new session has a new address.
- Every address it answers starts with a random 12-character code that only the QR code carries, so
  a device on the network that has not scanned the TV's screen gets nothing.
- The TV's address alone asks for the four-digit code on the TV's screen and shows nothing else.
  Five wrong codes end the session (the TV then offers a new code), so no one on the network can
  find the code by trying.
- The link travels over the home network as plain HTTP, the way most IPTV playlists are fetched
  anyway. The page is not cached, and FluxTV logs playlist names, never links.

## Updates

FluxTV updates itself. Nobody in front of the TV has to do anything, and on most TVs nobody is asked
anything either: a new version is found, downloaded and checked in the background, installed while
nobody watches, and FluxTV comes back by itself on the new version, with its playlists, favorites,
channel numbers and settings as they were.

### How an update goes

1. **Looking.** A minute and a half after FluxTV starts, and every 6 hours in the background (also
   while the TV is in standby), FluxTV reads the `update.json` of the newest release and compares
   the build number there with its own. By default that is
   `https://github.com/oaatiq/FluxTV/releases/latest/download/update.json`, which GitHub always
   serves from the newest release; **Settings → Updates → Update address** points a TV elsewhere.
2. **Downloading.** A newer build is downloaded at once, in the background. While a channel plays,
   the download takes at most 15% of the line (as the player measures it), so the picture never
   stalls for it; off screen it goes at full speed. A download cut short goes on from where it
   stopped. A phone on mobile data waits for Wi-Fi.
3. **Checking.** The file must have the size and SHA-256 the release states, be FluxTV, be the build
   announced and newer than the one installed, and be signed with the same key as the FluxTV on the
   TV. It is checked again just before it is installed. A file that fails is never installed.
4. **Installing**, at a moment nobody is watching:
   - as soon as FluxTV is off screen: the TV in standby (the remote's power button), Home, another
     app — the moment the update is ready, or the moment FluxTV leaves the screen;
   - when FluxTV starts (after the TV was switched off at the plug), before the first channel;
   - on a TV that never leaves FluxTV, in the night (3:00–5:00) once the update has waited a day, or
     at any hour after three days.

   While it installs with FluxTV on screen, a calm screen shows an arrow coming down into a tray,
   the same slowly moving dots as everywhere else ("wait, FluxTV is on it") and *Updating FluxTV…*;
   the keys do nothing but the volume. Some seconds later FluxTV is back, on the same channel.
5. **Afterwards.** The new version writes `[update] Updated from 1.1.64 (build 64) to 1.2.0 (build
   70), silently, by Android` in **Settings → Diagnostics → History**, and **Settings → Updates** and
   **Diagnostics** show the new version.

**Settings and data are kept.** Android replaces an app in place and keeps all of its data: the
playlists, favorites, last channels and preferences (DataStore), the saved channels and programme
guide. FluxTV only ever installs builds of itself signed with its own key, the one kind Android
installs over it; anything else could only be installed by removing FluxTV first, which would lose
all that, and FluxTV never does it.

**A failed update changes nothing.** Android installs an update in one step or not at all: a failed
installation leaves the FluxTV that was there, working, with everything set in it. FluxTV tries
again later, 30 minutes, 2 hours, 6 hours and then a day after each failure. A build Android can
never install here (signed with another key, older, made for a newer Android) is not tried again by
itself; a newer build or **Install now** is. Each step and each failure has an `[update]` line in the
history, also written to logcat (`adb logcat -s FluxTV:I`), so an update can be followed over adb
while nobody can open Settings.

### Silent installation: what each Android allows

| Device | How updates install | What it needs, once |
|---|---|---|
| Any Android 7+, with [Shizuku](https://shizuku.rikka.app/) running | **Silently**, on every version: FluxTV's Shizuku helper installs it as `adb install` does, and starts FluxTV again | FluxTV allowed in Shizuku (**Settings → Updates** or **Preferences**) |
| Android 12 and newer | **Silently**: Android installs an app's own update without asking | *Install unknown apps* allowed for FluxTV |
| Android 8 to 11, no Shizuku | Android asks *Install / Cancel* before each installation. FluxTV shows the question when it starts, at most once a day | *Install unknown apps* allowed for FluxTV |
| Android 7, no Shizuku | The same question | *Unknown sources* on (it is, where FluxTV was installed from a file) |

Why it is so:

- An ordinary app can only install apps through Android's installer, and that asks the user, with
  one exception: since **Android 12** an app may update **itself** without a question
  (`PackageInstaller.SessionParams.setRequireUserAction(USER_ACTION_NOT_REQUIRED)`), when it may
  install apps at all (*Install unknown apps*), declares `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, and
  targets a recent Android: API 29 on Android 12, 30 on 13, 31 on 14, 33 on 15, **34 on 16** and 35 on
  17. FluxTV targets 34, which is enough up to Android 16: raise `targetSdk` to 35 before TVs move to
  Android 17. If Android asks anyway, FluxTV notices, drops that attempt (it never leaves a question
  on screen at night or in standby) and shows the question the next time it starts.
- The shell user, the one `adb` works as, may install apps without asking, on every version. Shizuku
  runs FluxTV's existing helper (the one that starts FluxTV after a force-stop) as that user, so
  where Shizuku runs, the helper installs the update and starts FluxTV again.
- Looked at and not used: making FluxTV the device owner (silent installs, but only on a device set
  up without any account, by `adb shell dpm set-device-owner`, and it locks the TV down); a system
  app (only for the TV's maker); `su` on a rooted box (a root manager asks on screen and can say no).
  On a rooted box, Shizuku can start itself with root at every boot, which gives the helper with
  nothing more to do.

**Setting a TV up, once.** By remote: **Settings → Updates** says how updates install there and, if
something is missing, offers the button that opens Android's screen for it (*Allow FluxTV to install
updates*, *Allow FluxTV to use Shizuku*). By adb, which also works where a TV's settings do not have
those screens:

```bash
adb shell appops set com.fluxtv.app REQUEST_INSTALL_PACKAGES allow
```

An update installed while FluxTV is on screen closes it, and Android 10 and newer let FluxTV start
itself again only with *Display over other apps*, the permission starting with the TV already needs
([Start when the TV turns on](#start-when-the-tv-turns-on)); the Shizuku helper does not need it.
Without it, updates are installed only while FluxTV is off screen, never on screen:

```bash
adb shell appops set com.fluxtv.app SYSTEM_ALERT_WINDOW allow
```

For example, a **Raspberry Pi 5 with LineageOS 23 (Android 16)** and no Shizuku: updates install
silently by Android. Give FluxTV both permissions above once (the two `appops` commands, as
LineageOS's TV settings may not show those screens), and **Settings → Updates** reads *Silently: this
Android version installs FluxTV's own updates without asking anyone*.

**The first version with updates is installed by hand**, with adb as before: a FluxTV from before
cannot update itself. Earlier builds were all build 1, so this one, built on the same machine (the
same key), installs over them as an update and keeps their settings. From then on each TV updates
itself.

### Publishing a release

Every FluxTV looks at the newest release of this repository, so publishing one is all it takes:

1. **Once:** add the repository secrets `FLUXTV_KEYSTORE_BASE64` (the release keystore,
   base64-encoded) and `FLUXTV_KEYSTORE_PASSWORD` (Settings → Secrets and variables → Actions). The
   key alias defaults to `fluxtv-release`; `FLUXTV_KEY_ALIAS` and `FLUXTV_KEY_PASSWORD` override it.
   The workflow signs with that key and the key lineage in `signing/fluxtv.lineage`
   (`tools/sign_release.sh`): APK Signature Scheme v3 key rotation, which lets a release update a
   FluxTV signed with any earlier key in the chain, the debug keys the TVs were first set up with,
   and keep its settings. It works from Android 9. Only the v3 signature is written (v1 and v2 cannot
   carry the lineage), so Android 7 and 8 cannot install a release, and its `update.json` says
   Android 9 (`minSdk` 28) so FluxTV there does not try. Android installs an update only when its key is the same or one the lineage
   proves it took over from, so the workflow stops without the keystore, and checks that the APK
   carries the v3 signature. Optionally, the repository variable `FLUXTV_CERT_SHA256` (the
   certificate digest `apksigner verify --print-certs` prints) makes it check the exact certificate
   too. Keep that keystore and its password safe and backed up: losing either means TVs can no
   longer be updated without reinstalling FluxTV, and whoever has them can sign builds the TVs accept.
2. **Each release:** tag a commit and push the tag:

   ```bash
   git tag v1.2.0
   ```

   ```bash
   git push origin v1.2.0
   ```

   The *Release* workflow (`.github/workflows/release.yml`) runs the tests, builds and signs the
   release APK, and publishes a GitHub release `v1.2.0` with `FluxTV-1.2.0.apk` and its
   `update.json`. TVs find it within 6 hours, or at once with **Settings → Updates → Check for
   updates**. It can also be started from the Actions tab with a version name.

Without GitHub Actions, build and describe the release on the dev machine, then upload both files to
a GitHub release named `v1.2.0` (the asset names must stay `FluxTV-1.2.0.apk` and `update.json`):

```bash
./gradlew :app:assembleRelease -PversionName=1.2.0
```

```bash
cp app/build/outputs/apk/release/app-release.apk FluxTV-1.2.0.apk
```

```bash
python3 tools/make_update_manifest.py FluxTV-1.2.0.apk --metadata app/build/outputs/apk/release/output-metadata.json --url https://github.com/oaatiq/FluxTV/releases/download/v1.2.0/FluxTV-1.2.0.apk
```

Any web server the TVs reach works as well: put the APK and an `update.json` made without `--url`
(the APK is then found next to it) in one folder, and set that `update.json`'s address in
**Settings → Updates → Update address**.

### Limits

- A build that crashes at start cannot be taken back by itself: Android does not let an app go back
  to an older build without removing it, which would lose its data. Publishing a fixed build is the
  way out; the background job that installs it runs apart from the screen, so a build whose screen
  crashes still gets it.
- On Android 8 to 11 without Shizuku, someone has to answer Android's question (FluxTV asks it when
  it starts, at most once a day). Shizuku removes the question.
- Without *Display over other apps* (and without Shizuku), Android 10+ installs updates only while
  FluxTV is off screen, so a TV that is never put into standby nor switched off waits for the
  administrator's **Install now**.
- The download needs the release's address to be reachable from the TV; a private repository is
  not. Point the update address at a web server the TVs reach instead.

## Google Play edition (MotionTV)

FluxTV is published on Google Play as **MotionTV** (`io.github.oaatiq.motiontv`): Play already lists
another company's "FluxTV" under `com.fluxtv.app`. It is a separate app that installs beside FluxTV,
never over it, so the TVs above keep their FluxTV and its GitHub updates.

It is the `play` build type (`./gradlew :app:bundlePlay`, or the *Play bundle* workflow on GitHub),
with its own manifest and resources in `app/src/play`: no self-updates (Google Play updates it),
no Shizuku helper, no wake listener service, a sample playlist of openly licensed streams, and
`targetSdk` 36. Its first run is a quick setup rather than Settings
([Quick setup](#quick-setup-motiontv)). It can open on a chosen channel rather than the last one
([Which channel it opens on](#which-channel-it-opens-on-motiontv)). On phones and tablets it
adds a small player and a picture-in-picture window ([On a phone or tablet](#on-a-phone-or-tablet)). The name it shows
comes from `AppName`. [play/README.md](play/README.md) has the listing, graphics, privacy policy and the
publishing steps, with how to give testers an Xtream test account; [play/TESTING.md](play/TESTING.md) is
the guide for the testers themselves.

## Acceptance testing

**The Grandfather Test (§27).** Without any explanation, a first-time user should be able to: turn
on and see TV; go to the next/previous channel; find a channel; adjust volume; see the other
channels in the current category (Back); and keep watching after a brief network interruption.

**Banner, guide and clock.** With a playlist that names a guide (or a guide link set for it), change
channel about a minute after FluxTV starts: the banner shows Now and Next with their times, and the
clock and date show at the top right. Press ▶ or Info (or choose the channel already playing in the
list) to see the banner again; ▶ again hides it. Press ◀: the channel watched before comes back, and
◀ again returns. On MotionTV, the first banner after starting has no *◀ Back to*; after a channel
change, the banner names the channel before at its right, and after ◀ it names the other one; a name
too long for it ends in …, and at Extra large text the banner still fits. Type a channel number: its logo and name show under the digits before it plays; a
number no channel has says *No channel* at once. Hold OK: after a moment a ring fills around ⚙, then
says to let go, and Settings opens when OK is let go; a plain press of OK still opens the channel
list, with no ring. In the channel list, hold OK on a channel: a message at the top says it was added
to (or removed from) Favorites. Open the channel list: channels in the guide show their current programme
after the name; the others show the name alone. With the guide link set to an address that does
not answer, channels change as quickly as without a guide. **Settings → Playlists → (playlist)** says how many channels have Now and
Next.

**Text size.** Switch **Text size on TV** to Extra large, go back to TV, and open the channel list:
names, numbers and categories are all larger, and the list is wider.

**Even volume.** Change between a quiet channel and a loud one: after a few seconds both play at
about the same volume. **Settings → Diagnostics → Volume levelling** shows a positive gain on the
quiet one and a negative gain on the loud one.

**Multiple playlists.** Save two playlists, put the second in use in **Settings → Playlists**, then
restart FluxTV (or the TV). TV comes back on the second playlist's channels, on its last channel,
with no playlist prompt or choice anywhere outside Settings. Turn on **Let viewers switch
playlists**: the channel list has **Playlists** (on the rail on a TV, the first chip on a phone), and
choosing the first playlist there brings its channels back, on its last channel, with *Now watching*
and its name for a moment. Point one at a link that does not load: choosing it says it could not be
loaded, and TV stays on the playlist it was on.

**Every streaming problem on screen.** While a channel plays, unplug the TV's network cable (or switch
off the Wi-Fi router): within a few seconds *No network connection* shows at the top right while the
picture plays on, then the dots and *No network connection.* in the middle once the buffer runs out,
then the *Reconnecting…* screen. Plug it back in: the channel comes back by itself and every notice
goes. Do the same during a film (Movies): the same two notices, then the film goes on by itself
where it stopped; and in Movies itself, the categories and posters fill in by themselves. Limit the TV's bandwidth below the channel's (a router's QoS setting): the dots show at each
stop, and *Slow connection* after the third within two minutes. Tune a channel whose picture the TV
cannot decode: *Sound only.* **Settings → Diagnostics → History** has a `[network]` line for each loss
and return, and a `[buffering]` line when the slow connection is shown.

**Settings with any remote.** With a remote that has no MENU key (or the TV's own remote through
HDMI-CEC), press OK, ◀, ◀: the hint under the list reads *OK: open Settings* and ⚙ is highlighted; OK
opens Settings (the PIN first, if one is set), and **Back to TV** returns to the channel. From ⚙, ▶
goes back to the categories, and ▲ ▼ stay on ⚙. Holding ◀ in the channels stops at the categories.
Then point the playlist at a link that does not load and restart FluxTV: *Can't load the channels*
shows **Open Settings**, and OK opens it.

**Hardware decoding (REQ-HW-007).** For each reference stream, confirm in **Settings → Diagnostics**
that *Decoding* reads **Hardware (…)**, not merely that hardware was available. Any hardware→software
fallback is recorded in the diagnostics **History**.

**Power off / on from the remote.** The remote's power button suspends the TV rather than switching
it off, which is a different path from a restart and has to be tested on the device itself. Both
cases below end in **Settings → Diagnostics → History**, where `[wake]` and `[standby]` lines record
what FluxTV saw and did.

1. *Picture comes back.* While watching, power off, wait ~30 s, power on. Expect the channel banner
   and a picture within the few seconds a channel change takes — sound without a picture is the
   failure this is testing for. The history should show `[standby] FluxTV left the screen` and then
   a fresh `[startup] Preparing …`.
2. *FluxTV comes back on its own.* Press Home so another app is on screen, then power off, wait
   ~30 s, power on. Expect FluxTV on screen by itself. The history should show
   `[wake] SCREEN_ON: bringing FluxTV to the front` followed by `[wake] SCREEN_ON: FluxTV is on
   screen`. `FluxTV did not come up` instead means Android refused the start: grant the permission
   above. No `[wake]` line at all means the TV never announced the wake to the app (or its process
   had been killed), which the app cannot work around.

`tools/power-cycle-test.sh` runs both cases over adb from a machine on the same network as the TV,
and prints the evidence for each (focused app, the `FluxTV` logcat lines, any self-start Android
refused, and the tail of the diagnostics history):

```bash
tools/power-cycle-test.sh 192.168.2.135                        # adb over the network
tools/power-cycle-test.sh <serial> --install app-debug.apk --grant
```

It uses `KEYCODE_SLEEP`/`KEYCODE_WAKEUP`, which is the same screen-off/screen-on the power button
goes through and is quicker to repeat than the remote. A box that leaves the network while suspended
cannot be woken over adb at all: the script says so, waits for the power button on the remote, and
carries on when the box answers again — and a vendor's deeper standby is worth one pass with the
remote regardless. Case 1 ends in "look at the TV", because no adb command can see a picture.

So that both cases can be followed from outside the app — they happen while nobody can open
Settings — the `[boot]`, `[wake]` and `[standby]` history lines are also written to logcat under the
tag `FluxTV` (`adb logcat -s FluxTV:I`). Playback lines are not: those carry the channel URL, and a
playlist URL can carry credentials.

Devices: Xiaomi MiTV (MStar, Android 9) and MINIX NEO U8K-ULTRA (Amlogic S928X-K, Android 11 AOSP —
the Android version that needs the permission above).

**Updates.** Install a build numbered below the next release (for a test, `./gradlew
:app:assembleRelease -PversionCode=60`), publish a release (or serve one from the dev machine: run
`tools/make_update_manifest.py` on a higher-numbered APK without `--url`, then `python3 -m http.server`
in its folder, and set `http://<computer>:8000/update.json` as the update address), and open
**Settings → Updates**:

1. *A newer build is found:* **Check for updates** shows it as *Newest*.
2. *It downloads by itself:* the screen counts the download up, then says it is downloaded and
   checked; the history has `Found…`, `Downloading…` and `…downloaded and checked`. Cut the network
   during the download and bring it back: it goes on from where it stopped.
3. *It installs as silently as the TV allows:* **Settings → Updates** says how. Put the TV into
   standby with the remote: the history (or `adb logcat -s FluxTV:I`) shows `Installing…`, and the
   installation happens with nobody asked (Shizuku or Android 12+). Or switch the TV off at the
   plug and on: *Updating FluxTV…*, then FluxTV comes back by itself on its channel.
4. *Data is kept:* the playlists, favorites, channel numbers, text size and PIN are as before.
5. *A failed update leaves FluxTV working:* publish a build signed with another key: it is refused
   before installing (*not signed with this FluxTV's key*), never tried again by itself, and FluxTV
   plays on. An `update.json` with a wrong SHA-256: *damaged*, fetched again later.
6. *The new version is reported:* **Settings → Updates** and **Diagnostics** show the new version,
   and the history has `Updated from … to …`.

**Phone.** Install on a phone and open FluxTV: it opens on the phone layout, never the TV's. Upright,
tap channels in the list, swipe up and down on the picture (a brief, dismissible hint explains this),
and press and hold a channel to make it a
favorite (the message says so, and Favorites lists it). Type part of a name in *Find a channel*. Turn
the phone sideways: the picture fills the screen and a tap shows the controls, whose **Channels**
opens the list. With the rotation lock on, the full-screen button still turns it sideways and back.
Unplug headphones while a channel plays: it pauses and offers Play. Lock and unlock the phone, and
restart it: FluxTV does not open by itself. On a TV, everything above is as before: the remote's
controls, starting when the TV turns on, and refresh-rate matching.

**Phone, MotionTV's small window.** With a channel playing, go Home: the picture shrinks into a small
window that keeps playing. Tap it: **Next** changes the channel there (its name shows for a moment),
and the middle button brings MotionTV back full screen on that channel without restarting it. Turn
the screen off and unlock: the channel comes back in the window. Close the window: the channel stops
(Diagnostics: *left the screen*). From Settings, or after **Back**, Home leaves with no window. On a
TV (or an emulator without a touchscreen) Home leaves as before, with no window.

**Phone, MotionTV's small player.** With a channel playing upright, press Back: in a quarter of a
second the picture shrinks into the bottom-right corner and the list takes the screen, the picture
and sound going on without a break (Diagnostics: no new *Preparing* line). Tap the small player to
make it big again, then the **⌄** at the top left of the picture: the same. The docked player stays
outside the scrolling list. Swipe up and down on the small player: the next and previous channel play in it,
with their name on it for a moment, and ▶ follows in the list. Drag it slowly to the left and let
go: it settles in the bottom-left corner, and swipes there still change channel; flick it back to
the right, even a short way: it goes to the right corner. Tap another channel: it plays in the small
player. Its visible row says **Playing**, and the docked player does not cover the last row. Tap the
small player (or the channel playing, in the list): the picture grows back to its
place without restarting. Press ×: the small player slides away and the channel stops (Diagnostics:
*The small player was closed*); go Home and come back, or open Settings and leave it: it stays
stopped until a channel is tapped. Sideways, and turning the phone while it is small: the same,
category browser and its channel lists remain available, the **⌄** among the controls a tap on the
picture shows, and the small player staying in the corner it was dragged to. Home from
the small player: the small window. Back from it: MotionTV leaves. On a TV (or an emulator without a
touchscreen), Back opens the channel list as before, and there is no ⌄.

**Phone, MotionTV's larger controls.** Upright, Previous and Next fill the row under the channel
playing, with its ★ beside its name. The channel and category rows are taller, with larger text.
Search and category navigation work the same as above. On a 360 dp wide phone, and with **Text size**
at Extra large, Previous and Next stay whole and two channels show under the list controls. Sideways,
**Channels** opens the same category and channel browser. FluxTV from GitHub keeps its sizes.

**Phone, MotionTV's Previous, Next and Back to.** Upright, on channel 2, Previous and Next name
channels 1 and 3 under their word (*1 · World News*); on the first channel, Previous names the last.
Press Next: the channel it named plays, and **Back to** with the name of channel 2 shows at the
bottom left of the picture. Tap it: channel 2 comes back, and the button names the other one. After
starting, there is no Back to until the channel changes; the small player has none. On a 360 × 640 dp
phone with **Text size** at Extra large, a name that does not fit loses its number first, then ends
in …, and two channels still show under the categories. Sideways, a tap: the names under ‹ and ›,
and Back to beside the clock, all on screen at Extra large too (640 × 360 dp). **Settings →
Diagnostics → Time to picture**: a time in ms for the last
channel, and after three changes, *typically … (last N channels)*. FluxTV from GitHub: Previous and
Next without names, no Back to, and no Time to picture.

**MotionTV, which channel it opens on.** In **Settings → Preferences**, go to **Opens on** and press
▶: the line names the channel on now, and the panel says *Always* that channel under *A chosen
channel*. Press OK: the list of channels starts on it (✓); type another channel's number: the focus
goes to that channel; OK: Preferences comes back with **Opens on** in focus, naming it. Leave
Settings, watch another channel, then press Home and open MotionTV from its icon, turn the TV off and
on with the remote, and restart the TV: each time MotionTV opens on the chosen channel, and after the
first two ◀ goes back to the one watched before. Open Settings and leave it, or go Home and come back
from the recent apps: the channel watched stays. Open Settings, turn the TV off with the remote and
on again: the chosen channel plays, and Settings is closed. Turn on **Show only favorite channels**
with the chosen channel not a favorite: **Opens on** says *Not a favorite*, and MotionTV opens on the
last channel. Back on **Last channel**, it opens on the last channel watched, as FluxTV does. On a phone,
**When MotionTV opens** in Preferences: **A chosen channel**, then **Change** opens the list with
*Find a channel*; leave MotionTV with Back and open it from its icon: the chosen channel plays.

**An Xtream account.** A provider whose server runs an Xtream Codes panel gives a server address, user
name and password, or an M3U link of the form
`http://server:port/get.php?username=…&password=…&type=m3u_plus&output=ts`; FluxTV takes either (see
[Signing in to a provider](#signing-in-to-a-provider)). To try one without a subscription,
`tools/mock_xtream_server.py` pretends to be such a panel on the computer (Python, nothing to
install) and prints the sign-in to use (user name and password `demo`); its channels are the public
test streams:

```bash
python3 tools/mock_xtream_server.py
```

Sign in with **A login**: the playlist's screen says *Subscription
active until …* with one screen at a time, TV has the live channels without the panel's films and
series, and the guide loads with nothing to set. **Movies** has the Blender Foundation's open films
in three categories, as MP4 files to seek in, and under *Test cases* one sent on to HLS from its
`.mp4` address; **Series** has *Open Movie Shorts*, two seasons of them. Watch a film for a minute,
go Back: *Resume from …* and Continue watching; play an episode to its end: the next starts, and the
series opens on it next time. A wrong password is refused, in those words, and
nothing is saved. The account allows one screen, as most subscriptions do: change channel quickly,
and the panel may still count the channel just left and refuse the next one (HTTP 403) for a moment;
FluxTV tries it again by itself, and the Diagnostics history shows the refusal. `--expires-in-days -1`
(a subscription that ended yesterday) or `--status Banned` (or `Disabled`) makes adding the account,
or refreshing it, say so, and the playlist's screen too. `--status Expired` alone leaves the end date
a year off, as a panel may when an account is ended by hand: the message then gives no date. The
*Test cases* category has a channel the provider does not have, one it refuses, one slow to start
and one that stops every 30 s.

The unit tests read such panels as they come (`app/src/test/…/data/xtream`). `MockPanelTest` signs in
to running mock panels too, and checks that the live channels are exactly the ones the panel's M3U
lists; it is skipped unless they are named:

```bash
python3 tools/mock_xtream_server.py --port 18080 &
python3 tools/mock_xtream_server.py --port 18081 --status Expired &
python3 tools/mock_xtream_server.py --port 18082 --status Banned &
python3 tools/mock_xtream_server.py --port 18083 --legacy-urls &
XTREAM_MOCK_URL=http://127.0.0.1:18080 XTREAM_MOCK_EXPIRED_URL=http://127.0.0.1:18081 \
  XTREAM_MOCK_BANNED_URL=http://127.0.0.1:18082 XTREAM_MOCK_LEGACY_URL=http://127.0.0.1:18083 \
  ./gradlew :app:testDebugUnitTest --tests '*MockPanelTest' --rerun
```

**A channel's own timestamps.** `TsFixtureTest` reads real MPEG-TS files, muxed by ffmpeg, through
Media3's own `TsExtractor`, as a channel is read (under Robolectric, whose first run downloads the
Android classes it needs): a working channel; one whose sound is stamped 78 s before its picture, as
M24 Maroc's was; both again on a time base 1000 s on, as from a provider that restarts its encoder;
and with TS packets lost on the way. It checks where each sound and picture sample ends up.
`tools/make_ts_fixtures.py` makes the files in `app/src/test/resources/ts` again (needs ffmpeg):

```bash
python3 tools/make_ts_fixtures.py
```

## Project structure

```
app/src/main/java/com/fluxtv/app/
├─ data/            M3U parsing, settings (DataStore), JSON cache, repository, programme guide (XMLTV),
│                   and xtream/: signing in to a provider's Xtream Codes panel, its live channels,
│                   films and series; library/: how far each film and episode was watched
├─ playback/        ExoPlayer setup, recovery, error mapping, network & frame-rate, volume levelling,
│                   diagnostics
├─ setup/           the phone page behind the QR code (a small web server, during setup only)
├─ ui/
│  ├─ easymode/     fullscreen player + overlays (channel list, number entry, recovery, banner, clock,
│  │                StreamNotices for every streaming problem); TouchEasyModeScreen is the phone and
│  │                tablet layout
│  ├─ admin/        PIN gate + playlists (QR code, saved list) / channels / preferences / diagnostics /
│  │                updates
│  ├─ library/      Movies and Series: the poster grid, a film's and a series' page, the film player
│  ├─ components/   large-type, high-contrast, focusable TV widgets
│  └─ AppViewModel  the Easy Mode state machine (STARTING → WATCHING ⇄ CHANNEL LIST)
├─ update/          FluxTV's own updates: release description, download, checks, when and how to
│                   install (Shizuku helper or Android's installer), the background job
├─ work/            WorkManager periodic refresh
├─ DeviceKind       TV or phone/tablet, which decides the layout and whether FluxTV starts by itself
├─ PictureInPicture MotionTV's small window on a phone: when it opens, its shape and its buttons
└─ MainActivity     central remote-key handling + fullscreen + frame-rate matching; orientation and
                    system bars on a phone
```

The launcher artwork in `app/src/main/res` — the TV home-screen tile (banner) and the app icon — is
built from `art/fluxtv-logo.webp` by `tools/make_launcher_art.py`. It shows only on the TV's home
screen and in app lists, never inside FluxTV.

`app/src/play` holds what the Google Play edition, MotionTV, has of its own (manifest, name, banner),
and `play/` its store listing; `tools/make_play_art.py` builds its banner and listing graphics.

## Non-goals (V1)

No VOD/series/movie library, DVR/recording, cloud accounts, social features, multiple profiles,
themes/skins, complex EPG grids, or Viewer-facing codec/resolution/buffer knobs. These must never
compromise Easy Mode.

## License

Copyright © 2026 Oussama AATIQ. FluxTV and MotionTV are free software under the
[GNU General Public License v3.0](LICENSE) or any later version. It has to be: the FFmpeg sound
decoder it includes (Jellyfin's `media3-ffmpeg-decoder`) is GPL v3, so the whole app is.

The names **FluxTV** and **MotionTV**, and their icons and graphics, are trademarks and are not
covered by the GPL. A modified version needs its own name, icon and application ID.
[NOTICE](NOTICE) has the trademark terms and the licenses of the libraries the app includes.
