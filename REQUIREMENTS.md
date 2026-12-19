# FluxTV — Requirements traceability

How each requirement in the *FluxTV: Basic Product & System Requirements Specification* (plus the
added **Hardware resource utilization**, **Smartphone playlist setup**, **Multiple-playlist
management**, **Programme guide, clock, text size and even volume**, **Phones and tablets** and
**Visual feedback for streaming problems**, **Automatic updates** and **MotionTV quick setup**
sections) is met in this implementation.

## 3. Operating principle / Easy Mode
- **REQ-GEN-001/002** — `ui/AppViewModel.kt` (`AppMode.EASY`, `EasyOverlay`) exposes only watch,
  change channel, channel list, favorites, current-category list (Back).
- **REQ-GEN-003** — admin is a separate `AppMode.ADMIN` reached only by a deliberate step (⚙ at the
  left of the channel list, hold OK, MENU);
  `ui/admin/AdminScreen.kt`. On a TV, `ui/admin/TvSettingsLayout.kt` lays it out for the 16:9 screen
  and the remote: a one-column menu with a panel about the line in focus beside it, Preferences as
  a list of settings with the same panel (`TvSettingsList`), and on every other screen where it is
  (*Settings ›*) and what Back does.
- **REQ-GEN-004** — no home page; `FluxApp` boots straight into `STARTING → EASY`. On MotionTV's first
  run, with no playlist and no PIN, `STARTING → WELCOME` (its quick setup) comes first, and EASY once
  the first playlist has loaded (see *MotionTV quick setup*).
- **REQ-GEN-005** — all operation via remote; `MainActivity.handleRemoteKey`.

## 4. Startup
- **REQ-START-001/002** — `AppViewModel.start()` enters EASY and restores
  `settings.lastChannelStableId`. If FluxTV is covered or left before that first tune, the channel is
  tuned once FluxTV is back on screen, never played behind another app. A channel is remembered as
  the last one once it has been on for 3 s (or FluxTV leaves the screen), not at every zap.
- **Which channel it opens on (MotionTV only)** — `BuildConfig.CHOSEN_START_CHANNEL`, true in the
  `play` build type: Preferences → *Opens on* (*When MotionTV opens*) is *Last channel*
  (REQ-START-001/002, the default) or *A chosen channel*, kept per playlist
  (`SavedPlaylist.startChannelStableId`, `FluxSettings.openOnChosenChannel`). `ui/StartChannel.kt`
  picks the channel (`startChannelOf`: the chosen one if the lineup has it, else the last, else the
  first; `StartChannelTest`). It applies at every opening: a start (`tuneStartChannel`), the app's
  icon while it is in the background (`MainActivity.onNewIntent`), the TV turning on or waking
  (`launchFluxTv`'s `EXTRA_TV_TURNED_ON`), and a TV that went into standby with it on screen
  (`onActivityStop` with the screen off); coming back from Settings, Back or the recent apps keeps the
  channel on (`AppViewModel.opensAgain`, `channelToResume`). A chosen channel not among those TV shows,
  or gone from the playlist, leaves the last channel, and Preferences says why (`startChannelState`).
  Settings: `ui/admin/StartChannelUi.kt` (the TV's line and the phone's buttons, and the list of
  channels to choose from, `AdminSection.START_CHANNEL`). FluxTV's builds are unchanged.
- **REQ-START-003** — no profile/playlist/engine/quality prompts; startup is automatic.
- **REQ-START-004** — instant start from `PlaylistCache`; a channel starts once 1.5 s is buffered
  (`PlayerFactory`), 5 s after a stall.
- **REQ-START-005/006** — `ui/startup/StartingScreen.kt` (calm, non-technical, auto-dismissed).
- **REQ-START-007** — a first refresh (no cache) is awaited for at most 20 s; then EASY opens with
  "Loading channels…" while it carries on, and the channel is tuned when it lands, so loading never
  hangs and a large list over a slow line still gets through (the download may take up to 10 min).
- **REQ-START-008** — on empty/failed restore, EASY still opens and recovery/next-channel apply. A
  first load that fails with nothing cached says FluxTV is trying again (not "add your playlist"),
  retries when the network returns and at growing intervals up to 15 min
  (`AppViewModel.recoverFirstLoad`), and tunes once channels arrive by any path.
- **REQ-SEN-003 (0 actions to watch)** — `BootReceiver` starts FluxTV after a boot and
  `StandbyWatcher` brings it to the front when the TV wakes from standby (the remote's power button
  suspends the TV and sends no boot signal), both behind the same preference. MotionTV
  (`BuildConfig.CLOSE_SETTINGS_ON_STANDBY`, true in the `play` build type) also closes Settings when
  the TV goes into standby with it open (`AppViewModel.onActivityStop` with the screen off), or turns
  on with it left open behind another app (`onOpenedAgain` with `EXTRA_TV_TURNED_ON`), so the TV
  comes back on a channel rather than in Settings (`closeSettingsForStandby`); not while there is
  nothing to watch. FluxTV wakes where it was left.
- **Standby playback** — `MainActivity.onStop` → `FluxPlayerController.onStop` stops playback when
  FluxTV leaves the screen, and `AppViewModel.retuneIfReturning` re-tunes once it is back with a new
  video surface: many TV decoders cannot be moved onto a surface built after a standby (sound
  without picture), and a live stream needs rejoining by then regardless. On a TV, `onPause` alone
  (a prompt or a see-through screen over FluxTV, the picture still showing) does not pause the
  channel (`AppViewModel.onActivityPause`); only `onStop` stops it.

## 5–6. Senior-friendly Easy Mode & visual accessibility
- **REQ-SEN-001/002** — full-screen `PlayerSurface`; overlays are transient, not persistent.
- **REQ-SEN-003** — 0 actions to watch; 1 action for next/prev/list/category list (`MainActivity`).
- **REQ-SEN-010/011/012** — large type (22–72sp) and high-contrast palette in `ui/theme/Theme.kt`
  and `ui/components/Components.kt`.
- **REQ-SEN-013** — status uses words, never color alone (`strings.xml`, `ErrorMapper`, overlays);
  the reconnecting screen pairs its pictures with one word, *Reconnecting…*, and every stream notice
  its icon with a few words (`StreamNotices.kt`).
- **REQ-SEN-014** — `ChannelRow` / `ChannelInfoBanner` prioritise number, logo, name.
- **REQ-SEN-015** — strong focus highlight (accent fill + border) on every focusable component.
- **REQ-SEN-016/017/018** — only a subtle startup pulse, and the slow dots of the reconnecting
  screen and the stream notices (one dot brightens at a time, a 1.8 s cycle); no pointer needed
  (D-pad focus model).

## 7. Remote-control behavior
- **REQ-REM-001/002** — one central handler maps each key to one action, consistently
  (`MainActivity.handleRemoteKey`).
- **REQ-REM-003** — `event.repeatCount == 0` gating ⇒ one action per press; no unstable repeats.
- **REQ-REM-004** — works with D-pad/OK/Back/Home/volume only; volume & Home never intercepted.
  Settings too: ◀ from the categories reaches ⚙ Settings (`ChannelListOverlay`, `BrowsePane.SETTINGS`),
  and with no channels OK opens it (`MainActivity`, the *Open Settings* button of `NoChannelsHint`),
  for remotes that send no MENU key and no long press: a TV's own remote through HDMI-CEC (LG,
  Samsung and others keep MENU for the TV, and a hold can arrive as several short presses). A held ◀
  stops at the categories; ▲ ▼ stay on ⚙.
- **REQ-REM-005** — number keys tune directly (`NumberEntryOverlay`, `AppViewModel.onDigit`), and show
  where they lead as each digit comes: the channel's logo and name, or *No channel 55* at once, from
  the same lookup OK tunes with (`UiState.channelNumbered`, unit-tested), so what shows is what plays.
  Once no longer channel number starts with the digits typed, it tunes at once; otherwise it waits
  2.5 s for more, or for OK (`UiState.numberEntryDecided`, unit-tested).
  The remote's last-channel key, where there is one, goes back to the previous channel.
- **REQ-REM-006** — ▲/▼ change channel without opening the list. A lone press tunes at once. Presses
  within 0.4 s of each other, and a held key's steps, show each channel's banner as they come and
  tune only the channel they stop on, 0.4 s after the last (0.7 s after a held key's): one connection
  to the provider for the run, not one per channel passed, which an account allowing one at a time
  could refuse (`AppViewModel.step`, `StepRun`, unit-tested). Movies or Series opened meanwhile does
  not stop that channel starting on the way back.
- **No key that does nothing on the picture** — most remotes have no last-channel, Info or Guide key, so
  ◀ and ▶ do what they do (`MainActivity.handleRemoteKey`): ◀ goes back to the channel watched before
  (`AppViewModel.previousChannel`), or shows the banner while there is none (`showChannelInfo`), as
  the last-channel key now does too; ▶ shows or hides the banner (`toggleChannelInfo`). Only on the
  picture: in the channel list, ◀ ▶ move between its columns as before. Not on a phone, whose remote
  is its screen (`TOUCH_KEYS`).
- **⏭ ⏮ are CH+ and CH−** — the media keys next and previous track change the channel in Easy Mode,
  held and in quick runs as CH+/CH− do (`MainActivity.handleRemoteKey`, in `TOUCH_KEYS` too): a car's
  steering wheel sends them, on the Android computer in the car (a CarPlay box, a car stereo), as do
  headphones and the remotes that have them. Many of those never reach the screen: Android hands them
  to the media session of the app that played sound last. So on a phone, tablet or car computer (not a
  TV, whose remote's keys reach the screen), a media session is there while a live channel is on screen
  (`ChannelKeySession`, `AppViewModel.liveChannelOnScreen`), offering next and previous only, and
  passes what it gets to the same handler; it is released in Settings, Movies and Series and off
  screen, and is never the activity's media controller (which would take the volume keys, REQ-REM-004).
  Films keep their own ⏭ ⏮ (`FilmControls`). Each ⏭ ⏮ that comes through the session is written to
  Diagnostics' history ("remote", also in logcat), for checking a car that does not respond.
- **Holding OK is seen to do something** — `AppViewModel.okHeldSince`, set by `MainActivity` while OK is
  down on the picture and cleared when it is let go anywhere, when the window loses the focus and on
  `onStop`, so the ring cannot stay waiting for a release that will not come. After 0.4 s
  (`rememberHoldProgress`; a plain press shows nothing) a ring around ⚙ fills until
  `HOLD_FOR_SETTINGS_MS` (`HoldForSettingsHint`, `ui/easymode/Overlays.kt`), saying *Keep holding OK
  for Settings*, then *Let go of OK to open Settings*. Settings still opens on the release, not as the
  ring fills: in Settings the rest of the hold, and its key repeats, would press what has the focus.
  Only the ring is drawn again at each frame; a stream notice in the middle gives way to it while OK
  is held. Not with no channels, where any press of OK opens Settings.
- **Back always answers on the picture** — with channels, Back opens the channel list as always; with
  none (a configured TV that starts offline), where there is no list to open, Back leaves the app like
  the list's Back does (`backAction`, unit-tested), instead of answering with nothing and leaving the
  Viewer stuck.

## 8–9. Channel list & favorites
- **REQ-CH-001/002/004** — `ChannelListOverlay` shows number/name/logo/★/current.
- **REQ-CH-003** — list is a side panel; playback keeps running underneath.
- **REQ-CH-005/006** — virtualised `LazyColumn` + direct number entry for far jumps.
- **REQ-CH-007** — a dead channel is just a row; the list stays usable.
- **REQ-FAV-001/002** — favorites via hold-OK (Easy Mode) or the admin Channels screen. A hold-OK in the
  TV's channel list says what it did in words at the top (*… added to Favorites*), as the phone does
  (`AppViewModel.toggleFavorite(announce = true)`, REQ-SEN-013): the ★ alone, on the row in focus, was
  easy to miss.
- **REQ-FAV-003** — *favorites-only* Easy Mode (`SettingsRepository.favoritesOnly`, lineup filter), set in
  one place, Settings → Channels & favorites (*Show only favorite channels*).
  Favorites belong to the playlist in use; one with none shows all its channels (`lineupOf`) rather
  than an empty screen.

## 10. Playlist
- **REQ-PL-001/002** — `M3uParser` + `PlaylistFetcher` accept M3U from URL, file, or content URI. A
  provider's Xtream Codes link (`get.php` with a user name and password) is read through the panel's
  player interface instead: see *Provider sign-in* below.
- **REQ-PL-003** — saved playlists and the one in use persisted in DataStore (`SavedPlaylist`); the
  one in use's parsed list cached as JSON, tagged with its playlist, written through `AtomicFile` so
  a power cut mid-write keeps the previous list (`PlaylistCache`). What is written is put in place by
  `AtomicFile` itself (`finishWrite`), whose way of doing it is another one up to Android 10 than from
  Android 11: `SavingTest` saves and reads the playlist, the guide and watch progress back on both.
- **REQ-PL-004** — `work/PlaylistRefreshWorker` refreshes the playlist in use periodically with no
  Viewer action; one refresh runs at a time, and the playlist is parsed as it downloads, never held
  as one string. The interval chosen in Preferences survives restarts. Repeated values (group titles,
  logos, tvg-ids) share one copy, and a playlist too large for the TV's memory fails the refresh,
  keeping the channels already loaded, instead of closing FluxTV.
- **REQ-PL-005** — `ChannelRepository.refresh` keeps the previous list on failure, and on what is not
  a playlist: `M3uParser` takes only stream addresses for channels (`isStreamAddress`), so a web page
  or a message sent with a 200 loads nothing. A list lacking more than a third of 20 or more channels
  is held back (`holdBack`) until a refresh at least an hour later brings the same one, remembered
  across restarts (`PlaylistCache.saveHeldBack`); *Refresh now* (`manual`) puts it in use at once.
  Each refresh leaves a line in Diagnostics (`refreshLogLine`, without the link), and Settings shows
  a later failed or held-back one beside *Updated* (`ChannelRepository.lastProblem`).
- **REQ-PL-006/007** — tolerant parser skips malformed entries; exact repeats (same tvg-id, name and
  address) are dropped, while versions of a channel that share a tvg-id (HD, FHD, SD) are all kept.
  Names keep their commas ("Sport 1, HD"): the title starts at the first comma outside a quoted
  attribute value.
- **REQ-PL-008** — stable IDs (`tvg-id` or name+URL hash; a later channel with an already used tvg-id
  gets both) preserve favorites & numbering on refresh. The hash still uses the name as it was
  read before names kept their commas (`M3uEntry.idName`), so no identity changed with that fix.
  A channel whose address changed (the provider moved server, or new account details) keeps its
  identity, so its number and favorite: `ChannelRepository.recognizeMoved` matches it to the old
  channel with the same name and address apart from the server, else the same name and group, else
  (a renamed channel) the same address, when only one old channel and one entry have it. Versions
  sharing a tvg-id keep their own identities whatever their order (`stableId`). Only
  channels the provider added get new numbers, after the last one. *Change link* keeps the numbers
  too, unless the new list is mostly another one (fewer than half of either list in common);
  switching to another saved playlist numbers its channels afresh. The channel on screen follows
  the playlist (a new address after a refresh, or the new provider's first channel).

## Smartphone playlist setup (added section)
- **Add or replace a playlist from a phone, never typing the link on the TV** — Settings →
  Playlists → *Use your phone* (`ui/admin/AdminScreen.kt`, `PhoneSetupSection`) shows
  a QR code ("Scan with your phone to add channels.") for a page served by the TV itself
  (`setup/PhoneSetupServer.kt`), with the TV's name and a four-digit TV code that the TV screen
  also shows.
- **Both ways to send, as equals, as the TV shows them** — the page opens on *What did your provider
  send you?* (`PhoneSetupServer.chooser`): *A user name and password* (`/<code>/signin`, *XTREAM*) and
  *A playlist link* (`/<code>/link`, *M3U*), in the TV's order and with the TV's icons (`ic_key`,
  `ic_link`, drawn as inline SVG: the page has no script and no files), each with what it brings and
  what it looks like. Neither form shows until one is chosen; each names the way chosen and has
  *Change* back to the choice (`PhoneSetupServer.chosen`). Tests: `PhoneSetupServerTest`.
- **Checked, with success or a plain-language error on both devices** — `AppViewModel.addPlaylist`
  downloads and reads the playlist (`ChannelRepository.check`) before saving it; the outcome
  (`setup/AddStatus.kt`) is shown in Settings and on the phone, worded by `describeProblem`. On
  success the playlist's channels and categories are available (at once for the first playlist,
  through *Use this playlist* for any other).
- **No app on the phone** — plain HTML in any browser, no script.
- **A provider's sign-in** — *A user name and password* opens `/<code>/signin`
  (`PhoneSetupServer.signInForm`): server address, user name, password, optional name. The TV gets the account's playlist link (`XtreamLogin.link`); one that is not complete comes
  back filled in, with what is missing (`AppViewModel.signInFormProblem`).
- **An invalid or inaccessible playlist does not replace the working list** — nothing is saved or
  changed unless it loaded; the phone gets the link back in the form to correct it.
- **Replacing a playlist takes an explicit administrator action** — a playlist added while another
  is in use is only saved; *Use this playlist* is the switch.
- **Only during an administrator-authorized setup session** — the page answers only while the QR
  screen is open in Settings (behind ⚙ in the channel list, hold OK or MENU, and the optional
  PIN), for 15 minutes at most, and not once FluxTV leaves the screen (`AppViewModel.startPhoneSetup`,
  `endPhoneSetup`). Every address carries a random code that only the QR code holds; a new session
  gets a new one. On MotionTV, before the first playlist (no PIN yet), the quick setup's TV screen
  and a phone's *Send it from another phone* screen open the same session.
- **A wrong address said as such** — an address with another code (an old QR code, a session that
  ended) answers *This link no longer works*, with how to get a new code, and a link to the TV's
  bare address for typing its code. Tests: `PhoneSetupServerTest`.
- **The TV's address alone, for a phone without a camera or a computer** — the screen shows only the
  TV's address and port (`192.168.1.20:8790`, `PhoneSetup.typedAddress`), and the QR code keeps the
  full address. That page (`/`, `PhoneSetupServer.codeEntry`) asks for the four-digit TV code the
  screen shows beside the TV's name; the right one leads on to `/<code>`. Spaces and Arabic-Indic
  digits are read as the code; anything but four digits is not a try. After five wrong codes (for
  every phone together) no code is taken, the right one neither, and the session ends
  (`onTooManyCodes` → `AppViewModel.endPhoneSetup`), so the TV offers a new code. Neither this page
  nor *This link no longer works* shows the 12-character code, the TV's name or its TV code. A
  browser that tries `https://` first on the typed address has its connection closed at once, so it
  goes on to `http://`. Tests: `PhoneSetupServerTest`.
- **Paste the whole message (MotionTV)** — with `offerPaste` (`BuildConfig.QUICK_SETUP`) a third
  card under the two, *Not sure which? Paste their whole message* (`ic_paste`), opens one box,
  *What your provider sent you*, posted to `/<code>/paste` and read by
  `setup/Pasted.kt` (`Pasted.read`): the first account link as written, else a complete sign-in
  (`ProviderMessage.signIn`, sent as `XtreamLogin.link`), else the first playlist link, else part of
  a sign-in, which comes back as the sign-in form filled in, with what is left to type
  (`FoundSignIn.said`). No name is asked. Without `offerPaste`, `/<code>/paste` leads back to the
  choice. Tests: `PastedTest`, `PhoneSetupPasteTest`.
- **Playlist links never shown in Easy Mode** — they appear only in Settings; the diagnostics history
  records playlist names, never links.
- **No phone needed afterwards** — the playlist is saved on the TV and refreshed by the TV.

## Multiple-playlist management (added section)
- **Save, name and manage several playlists in Administrator Mode → Settings → Playlists only** —
  `SavedPlaylist` list in `SettingsRepository`; `PlaylistsSection` (`ui/admin/PlaylistsUi.kt`) lists
  them with the one in use marked *IN USE* and *Use this playlist* under each other one (`UseButton`);
  `PlaylistSection` offers *Use this playlist*, *Rename*, *Change link* and *Delete*. Once a switch has
  loaded, `SwitchedCard` offers *Watch now* (and *Films* / *Series* for a login) and counts down to TV
  (`rememberAutoStart`, shared with the first playlist's card).
  Added from the phone (or typed), with a name chosen there or the provider's address by default.
- **One playlist in use; never combined** — `FluxSettings.activePlaylist`; `ChannelRepository` holds
  one playlist's channels (`playlistId`) and refuses to refresh any other into them.
- **Adding does not activate** — except the very first playlist, which has nothing to replace.
- **Checked before activation; failure leaves the active playlist unchanged** —
  `AppViewModel.usePlaylist` → `ChannelRepository.activate`, which replaces the channels only once the
  new playlist has loaded; the setting follows only on success.
- **After activation, only the new playlist's channels and categories** — the channel list is built
  from the repository's channels, numbered afresh for the new playlist.
- **Favorites and last channel kept per playlist** — stored inside each `SavedPlaylist`, written for
  the playlist the channel came from (`saveLastChannel`, `toggleFavorite`).
- **Resume that playlist's last channel, else its first** — `tuneActivePlaylist` → `tuneStartChannel`
  when leaving Settings.
- **Active playlist remembered after restart** — `active_playlist` in DataStore; the cache is used
  only if it is that playlist's (`loadFromCache`).
- **Deleting the active playlist needs another activated first** — `SettingsRepository.deletePlaylist`
  refuses it, and Settings offers no Delete for it.
- **Easy Mode protection** — no playlist names, links or choices outside Settings; channel navigation
  stays within the playlist in use; failed playback and first-load retries only ever retry the
  playlist in use; the Viewer is never asked to choose. One exception, off by default and only by the
  administrator's choice: *Let viewers switch playlists* (`FluxSettings.viewerSwitching`) adds
  Playlists to the channel list (`PlaylistChooser`, `AppViewModel.watchPlaylist`), with the names
  given in Settings and what each brings, never a link; a choice is loaded before it replaces the one
  in use, as in Settings (`switchTo`), and one that fails changes nothing.
- **Upgrade** — `SinglePlaylistMigration` turns the single playlist of earlier versions into the
  first saved playlist, in use, with its favorites and last channel (REQ-UPD-001/002).
- **Acceptance test** — README → Acceptance testing → *Multiple playlists*.

## Provider sign-in (Xtream Codes) (added section)
- **Sign in with a server address, user name and password** — Settings → Playlists → *A login*
  (`ui/admin/AdminScreen.kt`, `SignInSection`), on a TV and on a phone, and
  the phone page. `data/xtream/XtreamLogin.fromParts` takes the server as typed (`http://` and the
  port optional; a pasted `get.php` link signs in on its own). The account is saved as its `get.php`
  link (`XtreamLogin.link`), a `SavedPlaylist` like any other.
- **Live channels only; adult channels left out** — `PlaylistFetcher` hands such links to
  `XtreamClient.playlist`: the sign-in (`player_api.php`), `get_live_categories`, then
  `get_live_streams`, read one channel at a time as it arrives (REQ-PL-004). Films and series are
  never fetched; channels the provider marks `is_adult` are skipped.
- **The same channels as the M3U link** — each channel gets the name, identity name (`idName`), group,
  logo, tvg-id and address (`/live/user/password/id.ts`) that `M3uParser` reads from the panel's
  `get.php`, so `ChannelRepository.stableId` gives the same identity and favorites, numbers and the
  last channel carry over (REQ-PL-008). Checked entry for entry by
  `XtreamClientTest.theChannelsAreTheOnesGetPhpLists` and, against the mock panel,
  `MockPanelTest.theLiveChannelsAreTheOnesGetPhpLists`. The order is the panel's (`num`); the numbers
  stay FluxTV's own. MPEG-TS unless the link asks for HLS or the account allows only HLS
  (`XtreamClient.streamExtension`).
- **Automatic programme guide** — the account's `xmltv.php` is the playlist's guide
  (`FetchResult.Success.guideUrls`); a guide link set in Settings still comes first.
- **Fallback to the M3U** — a server without the player interface, an error or non-JSON answer, or no
  live channels listed: `get.php` is read instead, without its `/movie/` and `/series/` entries
  (`XtreamClient.fromM3u`). A server that cannot be reached, or an account the panel refuses, is not
  asked a second time.
- **Account status in Settings** — `PlaylistSection` shows the server and user name, never the
  password, and `AppViewModel.checkAccount` asks the provider each time the screen opens (and after
  *Refresh now*): active until when, how many screens at once and in use (`ui/Accounts.kt`,
  `accountText`), or what is wrong. *Change sign-in* (`AppViewModel.editSignIn`) replaces *Change
  link* for such a playlist, kept only once the channels load.
- **Clear messages** — `AccountProblem` (user name and password not accepted, subscription ended on a
  date, account stopped, server not reached, no live channels) travels in `FetchResult.Failure` and
  `RefreshOutcome.Failed` to `accountProblemText`; `signInProblemText` words failures the provider did
  not explain (refused, no TV service at the address, server error). Adding, switching and refreshing
  all use them; a failed refresh keeps the channels (REQ-PL-005).
- **Lenient reading** — numbers as text or as numbers, null and missing values, a byte order mark,
  categories as an object rather than a list (`XtreamClient`).
- **Credentials** — `XtreamLogin.toString` leaves the password out, and failure reasons kept in the
  history never quote the panel's answer. The history's "Preparing" lines hold the full stream
  address, login included, on purpose (REQ-SEC).
- **Tests** — `XtreamLoginTest`, `XtreamClientTest` (MockWebServer), `AccountsTest`,
  `PhoneSetupServerTest`, and `MockPanelTest` against `tools/mock_xtream_server.py` (README →
  Acceptance testing → *An Xtream account*).

## Adding a playlist by what the provider gave (added section)
- **Asked in the provider's words** — `ui/admin/PlaylistsUi.kt`, `PlaylistsSection`: *What did your
  provider give you?* *A link* (`M3U`: live TV) or *A login* (`XTREAM`: live TV, films and series),
  each with its icon and an example of what it looks like in the provider's message, and *Got both?
  Choose A login* (`BothHint`). They open `AddByTypingSection` and `SignInSection` (`AdminScreen.kt`).
- **On a TV, the phone first** — `TvAddTiles`: *Use your phone* (marked *Easiest*, the first focus),
  *A link* (typed with the remote) and *A login*, filled with the accent and outlined in white when
  focused (REQ-SEN-015).
- **Large text on a phone** — `TouchAddTiles` stacks the two tiles as full-width rows (`WideAddTile`)
  when half the screen's width, divided by the phone's font scale, is under 140 dp.
- **Paste what the provider sent** — on a phone, `PasteBox` in `SignInSection` reads the clipboard and
  `data/xtream/ProviderMessage.signIn` finds the server, user name and password: in a panel link
  (`get.php`, `player_api.php`, `xmltv.php`, `panel_api.php`) first, else after their labels in
  English, French, Spanish, German or Arabic, without the marks chat apps add (`*`, `_`, backticks,
  quotes). It fills in only what it found, says which were found and which are left to type
  (`PlaylistText.foundText`), offers *Undo*, and never signs in by itself. *Paste* in
  `AddByTypingSection` takes the first link (`ProviderMessage.firstLink`); the field says when a link
  is a provider's login (`XtreamLogin.fromLink`), which brings films and series too.
  `FoundSignIn.toString` leaves the password out.
- **A clear result** — `AddStatusCard`: added, with what it brought (its channels; *Films* and *Series*
  for a login), *Use this playlist* (the focus, with a remote) and *Not now*; for the first playlist,
  in use already, *Watch now* with a five-second count to TV (`StartingSoon`), *Films* and *Series* for
  a login, and *Stay in Settings* on a phone (Back, or moving off *Watch now*, with a remote); already saved; or not
  added, in the warning colour, with its reason and *Nothing was changed*. Each with an icon and a
  title in words, not the colour alone (REQ-SEN-013).
- **Subscription status in the list** — `SavedPlaylist.account` (`data/settings/AccountNote.kt`) keeps
  what the provider last said: the end date, or what stops the account (ended, stopped, sign-in not
  accepted). `ChannelRepository` saves it each time a playlist loads (`onAccountNote`, wired to
  `SettingsRepository.noteAccount`), and `AppViewModel` when one is added, given a new link or its
  screen opened (`checkAccount`); a server that did not answer changes nothing.
  `PlaylistText.accountLine` words it: *Active until …*, a warning from `SUBSCRIPTION_SOON_DAYS` (7)
  days before the end (*Ends in 5 days*, *Ends tomorrow*, *Ends today*), *Ended on …*, *Stopped by
  the provider*, *Sign-in not accepted*. The playlist in use says when it was updated
  (`updatedText`), with *Refresh* beside it on a phone.
- **Tests** — `ProviderMessageTest`, `PlaylistTextTest`.

## Programme guide, clock, text size and even volume (added section)
- **Now / Next on the channel banner** — `ui/easymode/Overlays.kt` (`ChannelInfoBanner`,
  `ProgrammeLine`) from `data/guide/Guide.kt` (`Guide.nowAndNext`). Two lines only, no guide grid
  (§26). The banner stays 7 s when it has them (`AppViewModel.showBanner`); the Info / Guide key or ▶
  on the picture (`MainActivity`, `toggleChannelInfo`) and choosing the channel already playing show
  it again. Now / Next is only read from a guide made for the playlist the channels on TV are from
  (`GuideRepository.guideFor`, `AppViewModel.displayedGuide`): while another playlist's guide still
  stands during a switch, the banner, list rows and More show placeholders until the new playlist's
  guide arrives. It is looked at again when the guide changes as well as when the channels do, the
  guide being read after them at every start (`DisplayedGuideTest`).
- **Now in the channel list** — `ChannelListOverlay` gives each row on screen its current programme
  (`Guide.nowAndNext`, looked up once a minute); `ChannelRow` writes it smaller and grey after the
  name on the same line, so rows keep their height and the name is never cut short for it. Settings →
  Preferences → *Show what is on in the channel list* (`FluxSettings.programmeInList`, on by default).
- **Guide source** — the playlist's `url-tvg` / `x-tvg-url` (`M3uParser`, kept in
  `ChannelRepository.guideUrls` and the playlist cache), or `SavedPlaylist.guideUrl` set in Settings →
  Playlists → *Programme guide*, which comes first.
- **Never in the way of watching** — fetched in the background at low thread priority, 20 s after
  the first channel plays, then when 12 h old or when the playlist or link changes
  (`AppViewModel.keepGuideCurrent`). Streamed and cut down as it is read to the playlist's channels,
  3 h back to 36 h ahead, titles only (`data/guide/XmltvParser.kt`); cached on disk
  (`GuideRepository`). A failed fetch keeps the last guide and is retried hourly; a guide that is not
  one (an error page) counts as failed. A playlist switch is acted on once its channels and guide
  links have both arrived (`GUIDE_SETTLE_MS`), so the old playlist's guide is never fetched for the
  new one. Channels a playlist refresh adds are noticed (`Guide.covers`) and the guide fetched again
  at the next hourly look. HTML entities in titles are read as letters (`XmltvParser.cleanTitle`).
- **Matching** — by tvg-id, else by a normalized name, else by the tvg-name (`Guide.programmesFor`,
  `Guide.normalizeName`); a short tag set off in front ("FR - ", "|FR| ") is tried without
  (`Guide.nameKeys`). `tvg-shift` (per channel, or on `#EXTM3U`) moves the guide's times
  (`M3uParser`, `Channel.guideShiftMin`, `Guide.nowAndNext`).
- **Progress** — a thin bar under the banner's Now for how much of the programme has gone
  (`ProgrammeProgress`).
- **Plain-language status for the administrator** — `GuideStatus` in Settings → Playlists; `[guide]`
  lines in the Diagnostics history, without links (REQ-SEC).
- **Large clock** — `ClockOverlay` (time, day and date, top right, with the banner) and `ClockText`
  (top right of the channel list); the TV's 12/24-hour setting is followed.
- **Text size** — Settings → Preferences → *Text size on TV* (`FluxSettings.textSizePercent`: 100,
  125, 150). `ScaledText` / `LocalTextScale` in `ui/theme/Theme.kt` scale every sp in STARTING and
  EASY (`FluxApp`); `ChannelListOverlay` widens its panel and columns with it. Settings keeps its size.
- **Even volume** — Settings → Preferences → *Even out the volume between channels*
  (`FluxSettings.evenVolume`, on by default): `playback/LoudnessLeveler.kt` in the audio sink through
  `EvenVolumeAudioProcessor` (`PlayerFactory.buildAudioSink`). Weighted level followed over ~5 s
  (0.6 s for 3 s after a channel change, starting from at most 0 dB), gain −12…+10 dB toward
  −20 dBFS, silence gated, peaks limited under −1 dBFS by a limiter with 10 ms of look-ahead (gain
  ramped across each block, never stepped); switching takes effect at once. Diagnostics shows its gain.
- **Acceptance tests** — README → Acceptance testing → *Banner, guide and clock*, *Text size*,
  *Even volume*.

### EPG / programme information (EPG-01 … EPG-11)
- **EPG-01/02** — optional XMLTV guide named by the playlist (`url-tvg` / `x-tvg-url`), matched to
  channels by tvg-id, else by normalized name (`Guide`, `GuideRepository`).
- **EPG-03** — Settings → Playlists → (playlist) → *Programme guide*: a link of the administrator's
  own, which comes first.
- **EPG-04/05** — the banner's *Now* (title, start – end) and *Next* (title, start)
  (`ChannelInfoBanner`).
- **EPG-06** — the current programme after each name in the channel list, secondary and on the same
  line (`ChannelRow`); can be turned off in Preferences.
- **EPG-07** — no guide grid and no new screen or navigation in Easy Mode; the Info / Guide key, and ▶
  on the picture for remotes without one, only show the banner again.
- **EPG-08** — playback never waits on the guide: it is read from its own cache file, fetched 20 s
  after the first channel plays, and a channel without guide data shows exactly what it did before.
- **EPG-09** — refreshed in the background every 12 h (checked hourly), and when the playlist or link
  changes; a failed fetch keeps the last guide.
- **EPG-10** — fetched and parsed at background thread priority, cut down to the playlist's channels
  and 39 hours; lookups are a binary search for the rows on screen only.
- **EPG-11** — the guide link, its status and the channel-list setting are all in Settings
  (Administrator Mode); Easy Mode only shows programmes.

## Phones and tablets (added section)
- **Runs on phones and tablets, detected by itself** — `DeviceKind.isTelevision`: a TV says so by
  its UI mode or the leanback feature, and a device without a touchscreen (a TV box built from plain
  Android) is a TV too, so a TV is never given the touch layout. `AppContainer.isTelevision`,
  `LocalTouchUi` (`ui/theme/Theme.kt`). The manifest no longer locks the screen to landscape;
  `MainActivity` sets landscape on a TV and follows the phone on a phone. Only a phone is turned by
  the app (the full-screen button, a film): a large screen (smallest width 600 dp and more,
  `DeviceKind.turnsScreenItself`) is never locked, as Android 16 ignores such locks there for apps
  that target it and Google Play warns of them; upright it has no full-screen button. The window is
  drawn under the bars with `enableEdgeToEdge` (transparent bars, light icons), not the bar colours
  Android 15 deprecated.
- **Screen on only while a channel plays** — a phone keeps its screen on while a channel starts,
  plays, stalls or reconnects and is not paused (`keepsPhoneScreenOn`, applied by `MainActivity`).
  With nothing tuned, a channel not on or not brought back, or a pause, the phone's own timeout turns
  the screen off, which stops the channel and its background tries. A film keeps it on itself while
  it plays, loads or waits to start again, not paused, at its end or on its error screen
  (`VodRecovery.keepsScreenOn`, applied by `VodPlayer`). A TV keeps its screen on throughout.
- **Easy channel switching by touch** — `ui/easymode/TouchEasyModeScreen.kt`. Upright: the picture,
  the channel playing with ★ and Settings, and the channel list always on screen (one tap watches a
  channel; picture swipes change channels, with a brief dismissible hint). Sideways: a 3:2 split,
  picture and persistent player controls on the
  left, category/channel browser on the right. Fullscreen hides the browser; Channels returns to the
  same category and position. A swipe up or down on the picture is the next or previous channel
  (`videoGestures`, like ▲ / ▼). The picture is one view in both layouts, only resized, so turning
  the phone never re-tunes.
- **Easy navigation** — a searchable list of full-width categories (Favorites, All channels, then
  the playlist's groups), opening in the channel playing's category. Each category's channels have
  an **All categories** back link and Previous / Next category arrows in the list's order; tapping
  the switcher's center category name (with a down chevron) also opens the category list, and
  selecting a category opens
  its channels immediately. The arrows stop at either end. Search is scoped to the browsed category (all channels in All channels);
  when it finds channels outside it, **N more in all channels** carries the search into All channels
  (`BrowseState.searchAll`). Category changes clear it and restore that category's unfiltered
  scroll position. Browsing,
  searching and Back do not change playback; selecting a channel does, and its visible row says
  **Playing**. Press and hold a channel for a favorite, said in words
  (`AppViewModel.toggleFavorite(announce = true)`, REQ-SEN-013). Back closes search, returns to the
  categories, then leaves the app (MotionTV first shrinks the picture into its small player).
- **Same Easy Mode protections** — no playlist names, links or choices outside Settings (but for
  *Let viewers switch playlists*, a Playlists chip, when the administrator turns it on); Settings
  behind a button in the controls and the optional PIN (REQ-CFG); the same text sizes, guide, clock
  and recovery (Try again, with Previous / Next / Channels sideways).
- **Settings by touch** — a Back button on each screen, buttons that wrap on a narrow screen
  (`ButtonRow`), full-width fields, at most 600 dp wide on a tablet (`formWidth`), no initial focus
  highlight, one scrolling Diagnostics list. Adding a playlist is *A link* or *A login*, with what
  the provider sent pasted in (see *Adding a playlist by what the provider gave*); *Send it from
  another phone* shows the QR code for another phone to send one.
- **A phone is not a TV turning on** — the boot receiver is switched off and returns at once
  (`FluxTvApplication.setBootReceiverEnabled`, `BootReceiver`), and `StandbyWatcher` and the Shizuku
  helper are not started, so FluxTV never opens itself on a phone's unlock or restart. Their
  preferences and refresh-rate matching are TV-only (`MainActivity`, Preferences).
- **Sound** — unplugged headphones pause the channel on a phone (`PlayerFactory`
  `setHandleAudioBecomingNoisy`, never on a TV, where HDMI counts too); a channel Android paused
  (`FluxPlayerController.pausedBySystem`) gets a Play button (`AppViewModel.resumePlayback`). Audio
  focus is handled as on the TV, so a call pauses it and it plays on afterwards.
- **Keys** — on a phone only channel up / down, last channel and info / guide keep their remote
  meaning, so a keyboard types into the search (`MainActivity.TOUCH_KEYS`).
- **Picture-in-picture (MotionTV only)** — `PictureInPicture.kt`, on with
  `BuildConfig.PICTURE_IN_PICTURE` in the `play` build type, whose manifest (`app/src/play`) declares
  `supportsPictureInPicture`; FluxTV's manifest and builds are unchanged. On a phone or tablet,
  Android 8+, leaving with a channel playing, starting or reconnecting (Home, recent apps, another
  app) keeps it playing in a small window: auto-enter on Android 12+, `onUserLeaveHint` before; not
  from Settings, nor for a channel that failed or that Android paused, and never on a TV. The window
  takes the picture's shape (pixel aspect included) and grows from where it was (source rect hint);
  its buttons are Previous / Next, and Play after Android's pause. Easy Mode shows the picture alone
  in it (`UiState.pictureInPicture`, `TouchEasyModeScreen.PictureInPictureOverlay`: the dots, the
  problem icon, the channel's name after a change), with the same video view, so going in or out
  never re-tunes. For playback the window is FluxTV on screen (`AppViewModel.onActivityPause`,
  `onPictureInPictureShown`): closing it stops the channel as leaving does, the screen going off
  follows *Keep playing with the screen off*, and unlocking re-tunes the channel in the window.
  Diagnostics records going in and out.
- **Small player (MotionTV only)** — on with `BuildConfig.MINI_PLAYER` in the `play` build type, on a
  phone or tablet. Back on the picture, or its ⌄ button (top left of the picture upright, first of
  the sideways controls; `canMinimize`), shrinks it into a small player in a bottom corner (16:9,
  about half the width upright and a third sideways, 160–320 dp, clear of the system bars and the
  cut-out; `MiniPlayerGeometry.kt`, unit-tested), and the category or channel browser takes the
  remaining screen with Settings (`ChannelPanel`), in 250 ms either way. The docked player reserves
  space outside the scrolling list, under it upright and beside it sideways, so it cannot cover the
  last channel rows. A drag sideways on the small player moves it along under the
  finger (`sidewaysDrag`, read only at layout and drawing) and lets it go into the corner it was
  flung toward (faster than 400 dp/s) or else the nearer one (`dockAtEnd`); the corner
  (`miniPlayerBounds`' `atEnd`) is kept when the phone turns, and a screen reader has *Move to the
  other corner*. The first way the finger goes past the touch slop decides between that drag and a
  channel swipe. The channel plays on:
  the picture keeps its one video view, laid out at its full size and only drawn smaller by a
  graphics layer (`pictureTransform`: scale, move and clip), while its slot in the column collapses
  so the list moves up (`collapsing`); the video surface is never resized or rebuilt, so going small
  or big never re-tunes, re-buffers or shows a black frame. Over the small player
  (`MiniPlayerControls`): a tap makes it big again (as does tapping the channel playing in the list,
  `AppViewModel.selectChannel`); a vertical swipe is the next / previous channel (`videoGestures`:
  a tap and a swipe are told apart by the touch slop); × closes it and stops the channel
  (`AppViewModel.closePlayer`, `FluxPlayerController.stopByViewer`: phase IDLE, no retries, and no
  re-tune on coming back to the app or from Settings, `UiState.playerClosed`); Play after Android's
  pause. No swipe to dismiss: swiping down is the previous channel. A channel tapped in the list plays
  in the small player; its visible row says **Playing**. Back from it leaves the app; Home from it goes into the picture-in-picture window,
  which comes back big. The state is `UiState.miniPlayer`, so it outlives turning the phone and a visit
  to Settings. Never on a TV: `AppViewModel.minimizePlayer` checks `isTelevision`, and the TV's Easy
  Mode is not touched.
- **Larger touch controls (MotionTV only)** — `BuildConfig.LARGE_TOUCH_CONTROLS` in the `play` build
  type, sizes in `TouchSize` (`TouchEasyModeScreen.kt`); FluxTV's are unchanged. The ★ (56 dp) is
  beside the channel playing's name; channel rows 72 dp (name 22 sp, number 21 sp, logo 44 dp);
  category rows 56 dp (19 sp); sideways ‹ › and Pause
  80 dp, Channels and ★ 64 dp. The searchable category list and each category's channel list scroll
  independently; channel search opens from its own button and focuses the field. Back first puts
  away the keyboard, then closes search, then returns to the category list, and only then minimizes
  the player. A docked mini-player reserves space outside the channel list so it does not cover the
  last rows. A 360 × 640 dp phone still shows two channels under the card, at Extra large text too
  (REQ-SEN-010).
- **Where Previous and Next lead (MotionTV only)** — `BuildConfig.NAMED_CHANNEL_BUTTONS` in the
  `play` build type. The channel named is `stepFrom` (`ui/ChannelSteps.kt`), the step
  `AppViewModel.channelUp` / `channelDown` take for Next, Previous, swipes and ▲ ▼, so the name is
  always the channel that plays: through `UiState.lineup` (by number, only the favorites while only
  they show), round at either end. In landscape fullscreen, `Captioned` shows a caption under ‹ and ›:
  *number · name* or else the name alone, at 15 sp, made smaller by steps down to 13 sp, the number
  going before the size does, and cut short (…) only at 13 sp; named, the buttons give the text the
  arrow's 6 dp gap and 4 dp of each side's padding. Sideways, a caption under ‹ and › (`Captioned`),
  which TalkBack skips: the buttons' own descriptions name the channel (*Next channel, Business
  Today*). Portrait keeps channel changes on picture swipes, not Previous / Next buttons.
- **Back to the last channel (MotionTV only)** — `BuildConfig.BACK_TO_LAST_CHANNEL`. The channel is
  `UiState.previousChannelId`, the one ◀ and the last-channel key go back to
  (`AppViewModel.previousChannel`), kept in memory as before: none after a start until the channel
  changes. TV: the channel banner (`ChannelInfoBanner`'s `back`, `BackHint`) has, after a divider,
  *◀ Back to* over the channel's number and name (at most 340 dp, then …), and the channel playing's
  own name gives up width first. Phone: no button for it, upright or sideways: the channel list is at
  hand there, and a *Back to …* button on the picture covered the buttons of a channel not on.
- **Time to picture (MotionTV only)** — `BuildConfig.PICTURE_TIMING`. `FluxPlayerController` times
  from `playChannel` to `Player.Listener.onRenderedFirstFrame`, counted only once the new channel has
  tracks (a frame left from the channel before is not its picture), logs *Picture in N ms* under
  *startup*, and keeps the last 20 (`PictureTimes`), whose median is the typical time: one channel
  slow to answer does not make the others look slow. Diagnostics → *Time to picture*: the last one,
  and after three, *typically … (last N channels)*. *Channel startup time* (to `STATE_READY`, the
  *Ready in … ms* line) is as before; on the emulator the picture came 40–90 ms before it.
- **Acceptance test** — README → Acceptance testing → *Phone* and the *Phone, MotionTV's …*
  paragraphs after it; the TV banner's *◀ Back to*: *Banner, guide and clock*.

## Visual feedback for streaming problems (added section)
- **Every problem that impacts the stream is on screen while it lasts, and goes by itself once the
  channel plays again** — `ui/easymode/StreamNotices.kt`: one `StreamNotice` in the middle of the
  picture at a time (`rememberStreamNotice`), and a `ConnectionNotice` in a corner; the reconnecting
  screen once quick retries are used up (REQ-REC-005). The same signs throughout, made for elderly
  Viewers: the slowly moving dots for "wait, FluxTV is on it", an icon for why
  (`ProblemIcon`, recognisable without reading) and a few plain words (REQ-SEN-013). No warning
  colour, nothing to choose; FluxTV heals what is transient by itself (REQ-REC, REQ-BUF-005/006).
- **Slow start or stall** — after 1.5 s without a picture (`BUSY_GRACE_MS`), the dots alone
  (`StreamNotice.Busy`); shorter ones show nothing, so zapping and a good line stay clean. The
  watchdog still restarts the channel after 15 s (start) or 8 s (stall). One that has 5 s or more
  loaded by then and still does not play is not waiting on the connection, and is not said as one:
  *This channel comes in, but does not play.* (a warning sign), with two quick retries before it, as
  for an answer from the provider, and not counted towards a slow connection. The `[buffering]` line
  says how much was loaded, what came in during the wait, and the pictures shown and sound decoded
  (`StallReading`). M24 Maroc, before its sound stamped 78 s early was put in step, was such a
  channel: its first picture, no sound, seconds loaded, and it was retried for ever as a failing
  connection.
- **Retrying** — the message of §20 with the icon of its cause (`StreamNotice.Retrying`;
  `PlaybackStatus.problem` is now set while retrying, not only on the prompt). The few seconds of
  quick retries after a provider's error status show the dots alone: what follows is the picture or
  the screen saying the channel is not on, and a message in between would change again at once.
- **No network** — `FluxPlayerController.watchNetwork`: Android reporting no network for 3 s shows
  *No network connection* (crossed-out Wi-Fi) at the top right while the channel may still play from
  its buffer, so the Viewer knows why before the picture stops, and in the channel list's header and
  on the start-up screen; gone the moment Android reports the network back, when the channel is also
  restarted. A stream load that started after the report and completed proves the network works,
  and keeps the notice off (a TV can report no network wrongly). `[network]` history lines.
  Another network taking over while one is up (a phone's mobile data in place of a Wi-Fi that
  stopped carrying data) connects a channel that is not playing again at once, on the new network;
  one still playing is left to play, and connected again at once if it stops to load on its old
  connection within a minute of the switch, rather than after the 8 s stall watchdog
  (`networkSwitched`); a later stop, or one with every open request made since the switch (an HLS
  channel's segments over the new network), is an ordinary stall (`ChannelCalls.openFromBefore`).
- **Slow connection** — three stalls of 1 s or more within 2 minutes (`noteStall`) show *Slow
  connection* (faint Wi-Fi) at the top right, until 2 minutes pass without one; adaptive streaming
  lowers the quality by itself meanwhile (REQ-ADP). Counted per channel. A `[buffering]` history line.
- **Picture frozen while the sound plays** — the dots while the decoder restarts (3 times at once
  per tune, as before); a picture that freezes again after those shows *The picture has stopped.*
  (a TV with the pause sign) and is restarted every 30 s while it stays stopped, instead of being
  left frozen until the next channel change (`startFrozenPictureWatch`). Pictures coming again by
  themselves take the notice away. A decoder that is still producing frames the player drops for
  arriving too late — a box too busy to keep up, not a stuck decoder — is left to catch up rather
  than restarted, told apart by its climbing dropped-frame count (`MIN_DROPPED_FRAMES_FOR_LATENESS`).
  A picture counts as frozen 6 s after it stops once 50 frames had come since the channel was
  loaded, 10 s after when fewer had; frames are counted from the load, so a picture that stops
  within its first seconds, or just after a stall, is caught too (`PictureStandstill`).
- **Sound only** — a channel whose picture this TV cannot decode says *Sound only.* (loudspeaker)
  instead of a silent black screen (`onTracksChanged`, `PlaybackProblem.SOUND_ONLY`). So does a
  channel that plays its sound with not one frame on screen, once its video view has been rebuilt
  and it was tuned again for that: once per channel until a frame of it shows
  (`noPictureViewRebuiltFor`), where the view used to be rebuilt every 15 s or so, cutting the sound.
- **Paused by another app** — on a TV, *Paused.* (pause sign) with **OK Play**; OK plays the channel
  again (`MainActivity`). The phone layout keeps its Play button.
- **Phones and tablets** — the same notices, smaller (`StreamNoticeCard(compact = true)`), the
  connection notice at the top left of the picture; the phone's short messages (a favorite added)
  no longer show the waiting dots.
- **Acceptance test** — README → Acceptance testing → *Every streaming problem on screen*.

## Automatic updates (added section)
- **Looks for a newer build at start-up and periodically** — `update/UpdateManager.onAppStarted`
  (90 s after the start, once the first channel has had its turn; looks closer than 30 min apart are
  skipped) and `update/UpdateWorker` (WorkManager, every 6 h, network required, also in standby).
  The release is described by an `update.json` (`update/UpdateInfo.kt`, `UpdateManifest.parse`),
  by default the newest GitHub release's (`BuildConfig.UPDATE_URL`), or the address in Settings →
  Updates (`FluxSettings.updateUrl`).
- **Compares versions** — the release's `versionCode` against `BuildConfig.VERSION_CODE`, which the
  build sets to the commit count (`app/build.gradle.kts`), so every later commit is a later build.
- **Downloads by itself in the background** — `update/UpdateDownloader.kt`: resumes with HTTP Range,
  checks free space, refuses more than the announced size, and keeps to 15% of the line the player
  measures while a channel plays (`UpdateManager.allowedBytesPerSecond`), full speed off screen. A
  phone on mobile data waits for Wi-Fi. Settings → Updates → *Update FluxTV automatically* (on by
  default, `FluxSettings.autoUpdate`) turns automatic downloads and installations off.
- **Silent installation, investigated and implemented where the platform allows** —
  `update/InstallRoute`: the Shizuku helper (`WakeDaemon` `TX_INSTALL_*`, `ShizukuWake.install`:
  the shell user's `pm install -r`, any Android version, then `am start`); Android 12+'s silent
  self-update (`update/SessionInstall.kt`, `USER_ACTION_NOT_REQUIRED`, with
  `REQUEST_INSTALL_PACKAGES` and `UPDATE_PACKAGES_WITHOUT_USER_ACTION` in the manifest and a target
  SDK recent enough, `UpdateManager.targetNeededForSilentUpdates`); else Android's question, the least
  intrusive flow the platform permits, shown only when FluxTV starts and at most once a day
  (`UpdatePolicy`). The platform matrix and what was ruled out (device owner, system app, `su`) are in
  README → Updates.
- **Least intrusive moment** — `update/UpdatePolicy.kt`: as soon as FluxTV is off screen (standby:
  `StandbyWatcher` screen-off, `MainActivity.onStop` → `UpdateManager.onLeftScreen`, kept awake by a
  wake lock meanwhile); at the start, before the first channel (`AppViewModel.start` →
  `installAtStart`); at night on a TV never left (after 24 h waiting, 3:00–5:00, or after 72 h). An
  installation on screen shows `ui/startup/UpdatingScreen.kt` (arrow into a tray, the waiting dots,
  *Updating FluxTV…*), stops the channel, ignores keys but volume, and happens only where FluxTV can
  come back by itself (`UpdateManager.canRelaunch`). Android's question is never shown at night or
  in standby.
- **Integrity verified before installation** — `update/ApkVerifier.kt`, after the download and again
  just before installing: size and SHA-256 as the release states, an Android app, package
  `com.fluxtv.app`, the announced build, newer than the one installed, signed with the installed
  FluxTV's key (rotation history accepted). The Shizuku helper checks size and SHA-256 again on its
  side before `pm` sees the file.
- **Settings and data preserved** — Android's in-place update keeps the app's data (DataStore,
  playlist and guide caches, REQ-UPD-001/002); only builds signed with FluxTV's own key are ever
  installed, never anything that would need FluxTV removed first.
- **Graceful restart** — the Shizuku helper starts FluxTV again after `pm` succeeds
  (`EXTRA_RELAUNCHED_AFTER_UPDATE`); otherwise `update/UpdateReceiver` (MY_PACKAGE_REPLACED) →
  `UpdateManager.afterPackageReplaced` starts it if it was on screen when the update began
  (`InstallAttempt.relaunch`). The same broadcast restarts FluxTV's process after an update in
  standby, so the wake still brings it on screen.
- **A failed update leaves FluxTV working, with a safe retry** — Android installs atomically, so
  the installed build stays as it was; `UpdatePolicy.retryDelayMs` (30 min, 2 h, 6 h, then daily)
  per build; builds Android can never install here (`UpdatePolicy.isPermanent`: another key, a
  downgrade, a newer Android) are not retried by themselves; an installation that never reported
  back counts as failed at the next start (`UpdateManager.noteVersion`). Settings → Updates →
  *Install now* retries at once.
- **Reports the new version** — `UpdateManager.noteVersion` compares the build that ran last
  (`UpdateRecord.lastRunVersionCode`) with the one running and writes `[update] Updated from … to …`
  (or *installed from outside FluxTV*); Settings → Updates and Diagnostics show the running version.
  Every step is an `[update]` history line, mirrored to logcat (`DiagnosticsStore.LOGCAT_CATEGORIES`).
- **Publishing** — `.github/workflows/release.yml` (tag `v*`): tests, a release build signed with the
  TVs' key (`FLUXTV_KEYSTORE_BASE64`; it stops without one), an optional certificate check, and a
  GitHub release with the APK and the `update.json` written by `tools/make_update_manifest.py`.
- **Tests** — `app/src/test/…/update/`: the manifest, the policy, and the downloader against a local
  server (resume, damaged file, oversize, throttling).
- **Acceptance test** — README → Acceptance testing → *Updates*.

## 11–13. Playback, buffering, adaptive streaming
- **REQ-PLAY-001/002/004** — ExoPlayer live playback over common M3U/HLS/DASH/TS sources; a stream
  type with no player module (RTSP, Smooth Streaming) reads "Unable to play this channel" instead of
  closing the app (`FluxPlayerController.load`). Live TV never pauses itself when the audio output
  changes (HDMI counts as one), and picking the channel already on screen plays it on. An address
  whose format the player cannot recognise (HLS served without ".m3u8") is tried once as HLS
  (`tryAsHls`). A ".m3u" address is opened as HLS from its first try, and as it is if what comes is
  not an HLS playlist (`firstTryAsHls`, `tryAsPlain`). Only a channel that plays settles which way its
  address goes, and is opened that way from then on. A provider that is down for a moment can send a
  web page in a channel's place, as a good answer: that counts for nothing, a channel that was playing
  is tried again as it was, and each background round opens the address as a tune does (`tryOtherWay`,
  `startFormat`, `ChannelFormatTest`).
  What such an address turned out to be is kept across starts, as a hash of the address, for the
  latest 3,000 (`StreamTypeStore`, unit-tested): its first try is right after a restart too, and a
  provider that changes a stream still gets the other way tried. Kodi-style headers after "|" in an address are sent as headers
  (`streamRequestFor`), and the player name sent to providers can be set in Preferences. Channels and
  playlists share one OkHttp client, which accepts older TLS after the modern versions.
- **REQ-PLAY-003/REQ-REL-004** — `setEnableDecoderFallback(true)`; one bad channel/track doesn't
  break the next. Sound formats the TV cannot decode (AC-3, E-AC-3, MP2, DTS) go to Media3's FFmpeg
  extension; formats the TV decodes or passes through still go to the TV first. MPEG-2 video the
  device has no decoder for goes to FluxTV's own one, also FFmpeg's (`ffmpegvideo/`, 64-bit ARM
  only). A picture is shown there at its own time, not that of the one sent last: an I or P picture
  comes out after the B pictures shown before it. A jump empties the decoder, and pictures decoded
  on the way to the new place are let go at once. Without a surface it decodes on, unseen, and its
  next picture goes to the new surface (`FfmpegVideoDecoderTest`).
- **REQ-PLAY-005** — large buffer + ABR minimise stutter/freezes. Live channels play at exactly
  1×: every media item's `LiveConfiguration` pins the speed, so Media3 never stretches the sound or
  shifts the frame cadence to hold a live offset (`FluxPlayerController.STEADY_LIVE_SPEED`).
- **REQ-PLAY-006 / REQ-BUF-004** — phases distinguish loading / transient / prolonged / failure in
  `FluxPlayerController`, each with its own visual (see *Visual feedback for streaming problems*).
- **REQ-BUF-001/002** — `DefaultLoadControl` 30–60s buffer, capped at a quarter of the app's heap on
  every device (`PlayerFactory.bufferBytes`); the cap wins over the 30 s, so a high-bitrate channel
  gets less time ahead rather than running the app out of memory.
- **REQ-BUF-003** — short buffering shows no message: under 1.5 s nothing at all, then only the
  moving dots, without words; only a watchdog escalates: 8 s for a stall, 15 s for a channel still
  starting, armed by every prepare. A stall whose buffer is filling up again gets further 8 s
  windows, up to 30 s, rather than a reconnect that would throw the refill away.
- **REQ-BUF-005/006/007** — automatic recovery, no Retry needed, bounded by `RecoveryPolicy`.
- **REQ-BUF-008** — prolonged buffering → "Connection interrupted. Trying again…", with the faint
  Wi-Fi icon.
- **A stream the provider ends** — a live channel read as one plain stream (MPEG-TS) gets its next
  connection lined up as the player's next item once 1.5 s of its picture is left
  (`FluxPlayerController.streamLoadEnded`): the player goes on into it without a stop or a message,
  repeating at most those 1.5 s less the time it takes to connect (the provider's head start). One
  that ended within 10 s of its connection, an HLS stream that ends, or a next connection that failed
  reaches `STATE_ENDED`: the first such end since the channel last played steadily reconnects at
  once, under the dots alone; one that keeps ending gets the usual retries (REQ-BUF-005/006/007).
- **REQ-ADP-001..006** — `DefaultTrackSelector` adaptive selection; continuity over quality;
  automatic, no Viewer action.
- **REQ-ADP-007** — optional admin max-quality cap (`setMaxVideoHeight`).

## 14. Frame-rate adaptability
- **REQ-FPS-001/002** — `FrameRateController` + ExoPlayer AFR (`VIDEO_CHANGE_FRAME_RATE_STRATEGY_*`).
  A channel whose stream does not say its frame rate (Media3 reads none from plain MPEG-TS, most IPTV
  channels) has it measured from the times of its first frames (`FrameRateEstimator`, under a second
  at 25 fps) and matched like any other; until then the mode stays as it is. Diagnostics shows such a
  rate as "(measured)".
- **REQ-FPS-003/004** — only switches on fps change at equal resolution; mode de-dup; only once the
  new frame rate has held for 3 s, so zapping does not switch the TV's mode at every step. Turned
  off, the TV goes back to its own mode at once; turned on, the channel playing is matched. On until
  changed in FluxTV, off in MotionTV, where a TV going dark to switch would read as a slow zap
  (`BuildConfig.FRAME_RATE_MATCHING_DEFAULT`). A mode
  matches when it is within 0.5% of 1–4× the frame rate (`RefreshRateMatch`); of equally good ones
  the mode in use is kept, else the one nearest the TV's own rate is taken (50 Hz, not 25 Hz, for
  25 fps on a 60 Hz TV).
- **REQ-FPS-005** — all guarded; if unavailable, playback continues unchanged. No frame rate (a
  channel whose rate could not be measured, Movies and Series with nothing playing), or one no mode
  matches, puts the TV back in its own mode rather than leave it in the one matched before.

## 15–17. Network, reliability, recovery
- **REQ-NET-001..006** — `NetworkMonitor` classifies connectivity; auto-reconnect without restart;
  per-channel failures isolated. Recovery only plays while FluxTV is on screen. A lost network is
  said on screen while it lasts, before the buffer runs out (`watchNetwork`). A network that comes
  back, or a new one (Wi-Fi to mobile data), closes the idle connections kept from before
  (`onNetworkChanged`), and a guide that could not be read is read again as soon as it is back.
  Where Android will not describe the network (a SecurityException on some Android 11 devices),
  it is taken as there, as WorkManager does; a loss is still taken as said.
- **REQ-REL-001..008** — exceptions swallowed in data/cache layers; single reused ExoPlayer; config
  in DataStore/JSON survives crashes & updates; an unreadable settings file is replaced with defaults
  instead of crashing every start. A saved playlist too large for the memory free at start-up is
  started without, and its file kept for a later start (`PlaylistCache`); one too large to write
  leaves the previous one. A backup or a move to a new device keeps the settings, where films were
  stopped and the stream types learned, not the playlist and guide caches, the diagnostics or the
  crash note (`backup_rules.xml`, `data_extraction_rules.xml`). Where films were stopped is changed
  only once its file has been read, and reads and writes take turns (`WatchProgressStore`): a
  playlist deleted before its films were opened takes their entries with it.
- **REQ-VOD-001..008** — An account with a provider (Xtream Codes) has its films and series in
  Movies and Series (`LibraryScreen`), reached from the TV channel list's rail and the phone's
  category row. On a phone, the films' and series' categories have the channels' switcher and a
  searchable list of them (`TouchCategorySwitcher`, `TouchCategoryRow` in `TouchCategories.kt`), with
  Languages first in it. The catalogue is read one category at a time and kept 3 h; search streams the whole
  list and keeps the matches (`XtreamLibrary`), a list a panel sends as an object as well
  (`forEachEntry`). An answer too large for the memory free fails as `TOO_LARGE`, said and not
  retried by itself. A finished index build leaves the coordination map once done, so it holds no
  catalogue in memory; on a low-memory device the indexes let go as a film starts, and a build that
  answers afterwards does not put them back (the box's copy serves the next search) (`LibraryModel`). Live TV is stopped (its connection closed) while it
  is open and tuned again after. Films and episodes play in a player of their own (`VodPlayer`,
  `VodPlayerFactory`), with FluxTV's own controls for remote and touch (`FilmControls`: play/pause,
  time bar with 10 s steps sought 0.7 s after the last press, 10 s back, 30 s forward, previous and
  next, sound and subtitles by language, media keys; hidden 5 s after the last key while playing)
  and an *Up next* card in an episode's last 15 s (`UpNextCard`), 1 s to start or seek, the buffer
  capped at a quarter of the heap as live TV's, up to 15 s kept behind where the cap has room
  (`VodPlayerFactory.bufferPlan`),
  keyframe seeks within 2 s, the device's language first, refresh rate matched on a TV. Progress is
  saved every 10 s, on pause and on leaving (`WatchProgressStore`), for Resume, Continue watching and
  the series' next episode; episodes play on into the next. An end that a seek led to (+30 s near the
  end) is an end, not a cut-off (`VodRecovery.movesReached`). What fails for the network or a server
  failing (`LibraryProblem.UNREACHABLE`, `BUSY`: 408, 429, 458, 5xx) heals on its own
  (`LibraryModel.healing`): two unseen tries after 2 and 5 s, then the reason beside moving dots and
  a try every 30 s and at once when the network returns (`NetworkMonitor.returns`), only while on
  screen; a refusal or a missing item is said and not retried. Posters and logos load again when the
  network returns (`NetworkImage`). The film player's six tries (`VodRecovery`) are followed by
  healing behind its error screen, every 30 s (60 s for 403/429/458/509) and on the network's
  return, for as long as it is on screen (`healsFrom`, `healRoundMs`); a stall says why after 8 s
  and is reconnected once it has filled no further for 28 s (`stuckAfter`), as is a try to start again
  that the provider leaves unanswered; a lost network is said
  at the top right while the buffer plays. On a TV the grid shows two whole rows (`TvPosterGrid`),
  scrolls a row at a time (`RowScroll`) and pages two rows on CH+ CH− (`pageJumpTarget`); a
  category can be sorted (`GridOrder`). A name's language label is a badge (`LanguageTags`), and
  the languages turned off in **Languages** leave out their categories, films, series and search
  results (`hiddenLanguages`). The keyboard's Search key focuses the first result; Back from a search
  returns the focus where it began. Continue watching: OK plays on (`LibraryModel.resumeWatched`),
  hold OK opens the page. Series found with no episodes are kept per account
  (`CatalogueStore.emptySeries`) and marked. Episode rows leave out what repeats the series' name
  and number (`EpisodeTitles`).
- **REQ-REC-001..005** — Detect→Recover→Inform; bounded backoff; success returns silently; once
  exhausted, a calm *Reconnecting…* screen made to be understood without reading
  (`ReconnectingScreen`): the channel's logo and number, slowly moving dots, one word, and nothing
  to choose (OK still tries at once, ▲ ▼ still change channel). The moving dots mean "wait, it is
  coming" and are kept for what waiting fixes (no network, a connection that keeps failing).
- **A channel that is not on** (`PlaybackProblem.notOn`: the provider answered with an error status
  such as 503, or 404/410, or answered and then sent nothing) — said within seconds rather than after
  minutes of dots, so that an elderly Viewer does not wait in front of a channel that is not coming:
  the same screen, still, with the "i" (or magnifier) icon and *This channel is not on right now.*
  (*The provider does not have this channel.* for 404/410), and one way out on OK, in words with the
  channel's number and name (`NotOnWayOut`, `NotOnKeys`): *Watch 882 · Arrabiaa HD*, the same
  channel in another version (`ChannelVersions`: same name and provider label once quality words
  such as FHD, HD, SD, 4K, HEVC, ᶠᴴᴰ or Backup are left out; its own category first, then the
  nearest number), or else *Back to 892 · Medi 1 TV*, the channel watched before; with neither, OK
  tries again. A channel found not on in the last 10 min is never offered as a way out
  (`PlaybackStatus.notOn`). ▲ ▼ change channel as always; nothing changes channel by itself. The
  small print says FluxTV keeps checking: one request every 30 s, and the picture comes back on its
  own. A phone offers no way out: *Try again* alone upright, with *Previous* and *Next* sideways,
  and *Channels* in full screen (the split has the list beside the picture); its channel list, at
  hand, is where another channel is chosen.
  An error status gets two quick retries, 1 s and 2 s apart (`RecoveryPolicy`, `answered`), so the
  screen says it about 3 s after the tune, after three requests; it used to take about 80 s and 28
  requests for a 503 (Media3's own four requests per try, now one: `ChannelLoadErrorPolicy`). A
  provider that answers and sends next to nothing (under 4 KB, `FirstSeconds`) for 6 s gets one more
  try on a new connection, which a panel starting a channel's source for its first viewer may need,
  and after 8 s more of nothing the screen says the channel is not on, about 14 s after the tune
  (`FluxPlayerController.startNoDataWatch`, counting what arrives with `PlayerFactory.ReceivedData`);
  it used to be about 2.5 min of dots. The connection held open for nothing is closed. A provider
  that sends slowly is waited for as before, and one that does not answer at all is left to the
  connection's timeouts and the watchdog, as is one still holding a request when the 6 s are up (an
  HLS channel's playlists answered, its first piece of video not yet). A refusal (401/403/458…) keeps its six quick retries:
  another TV on the subscription may only be letting go of its connection. Why is in small print at the bottom
  with an icon (`PlaybackProblem`): no network (Wi-Fi crossed out), a connection that keeps failing
  (faint Wi-Fi), the provider refusing the channel (padlock; HTTP 401/402/403/429/458/509, such as
  another TV on the same subscription), the provider not having it (magnifier; 404/410), a decoder
  that failed or that Android took back (TV), a sound output that would not start (loudspeaker), a
  stream that comes in and does not play (warning sign), the provider not sending it: not on right
  now ("i"). An error no one is known to be at fault for (one Media3 does not name, its own checks)
  says *This channel stopped playing.* ("i") and is not marked not on: it used to say the provider was
  not sending the channel, and so did a sound output or decoder of this TV's that failed. A channel this TV cannot play at all
  shows a crossed-out TV and "▲ ▼ Change channel" instead of the dots, as nothing will bring it
  back. The quick retries before it show the same dots beside their message: six, over about 45 s,
  or two, over about 3 s, for a channel the provider answered with an error status other than a
  refusal (404/410, 503…), which a few seconds do not bring back (`RecoveryPolicy`). Each one is a
  single request: Media3 does not ask again by itself for a plain stream the provider answered
  with an error status (`ChannelLoadErrorPolicy`), which made each quick retry four requests, 24 for
  one missing channel in under a minute, and can get an account blocked by a provider that counts
  connections. Nor for an HLS channel's playlist the provider answers with an error status before
  the channel has played, and a refusal of it tries no other quality the playlist lists; once the
  channel plays, a playlist update missing for a moment is waited out by Media3 as before. Behind the
  screen FluxTV keeps healing on its own, one try every 30 s for as long as the channel is on
  screen, whatever each try fails with (`scheduleHealRound`): each try builds a new player and
  opens new connections, whatever
  Android says about the network (an HTTP answer counts as proof the network works); a channel that
  keeps being refused or not found has the playlist reloaded, at most every 30 min, and a new
  address in it is tried at once; a decoder that would not start, or failed mid-stream, is tried
  again too. A channel that such a try has brought back, and that stops again before it has played
  for 20 s, gets one quick retry before the screen says once more that it is not on
  (`RecoveryPolicy.healed`, `HealedChannelTest`): a provider coming back is not steady at once. A
  channel that cannot play at all (DRM-protected, or nothing this TV can decode) says so at once and
  is not retried. A
  picture that stops while the sound plays on (no new frame for 6 s after frames had been coming)
  gets a fresh decoder, 3 times at once per tune; after those, *The picture has stopped.* is shown
  and the decoder restarted every 30 s while it stays stopped (`startFrozenPictureWatch`).

## 18. Performance
- **REQ-PERF-001/002** — immediate key feedback; overlays are plain Compose state toggles.
- **REQ-PERF-003/004** — single reused player; cached playlist for fast start. An HLS channel opened
  again within 10 min starts from the master playlist it had, for the last 32 (`RememberedPlaylists`);
  one whose copy the provider refused keeps its copies for half the age that one had, and none if
  that is under a minute. Copies are kept, and served, per request as well as per address: channels
  that share an address but ask for it with a different user agent or their own headers never hand
  each other's playlist around. A master playlist lists first the quality the track selector will start
  with (`StartingVariant`, left as it came where that is not certain), so a start does not wait for
  the playlist of a quality it does not play.
- **REQ-PERF-005/007** — background refresh via WorkManager; UI stays responsive while loading. The
  start-up refresh waits for the first channel to play, and is skipped while the cache is fresh.
- **REQ-PERF-006/008** — virtualised lists, sorted and grouped off the main thread; one player
  instance, and the video view detached from it when it leaves the screen, avoid leak/stutter growth.
  The start-up format hints (which channels play as HLS) and the refusal and age records that go
  with them are capped by recency too: at most 256 each, so a long session cannot grow them
  without bound.

## 19. Device adaptability
- **REQ-DEV-001/002** — ExoPlayer/track selector use device capabilities and degrade gracefully.
- **REQ-DEV-003/004** — Compose + sp/dp scale across TV resolutions/densities.
- **REQ-DEV-005** — `Modifier.overscan()` keeps controls inside the safe area: the title-safe margin
  on a TV, the system bars, cutout and keyboard on a phone.

## 20–24. Errors, diagnostics, config protection, updates, security
- **§20** — `ErrorMapper` produces the exact Viewer-facing sentences; technical text kept for admin,
  with what caused the error: the HTTP status the server answered (`HTTP 403 Forbidden`), or the
  exception underneath (an untrusted certificate, a name that does not resolve, a timeout).
- **REQ-DIA-001..004** — admin-only Diagnostics screen + persisted `DiagnosticsStore` history, kept in
  memory and saved one appended line per event (the file is compacted at twice its 300-event cap).
  A crash leaves a note (`CrashNotes`) that the next start adds to the history. On a TV the history,
  newest first under the figures, is read with the remote alone: each entry takes the focus
  (`HistoryEntry`, framed as an on-or-off setting's line), so ▼ from *Check this channel* or *Clear
  history* goes down through it and the list follows; the foot says *▲ ▼: read the history*. ▲ from
  the newest entry goes back to *Check this channel*, never to *Clear history*, where one OK would
  empty it. An entry in focus keeps it when a new one comes in above. A phone scrolls it by touch.
- **REQ-CFG-001..005** — admin behind ⚙ in the channel list / hold-OK / MENU and optional PIN; no
  config needed for daily use.
- **REQ-UPD-001..003** — DataStore + JSON cache survive updates; stable IDs absorb playlist changes.
  FluxTV now also updates itself: see *Automatic updates* above.
- **REQ-SEC-001..005** — credentials never shown to the Viewer. The diagnostics history keeps them
  in one place on purpose: each "Preparing" line holds the channel's full stream address, which
  for a login is `/live/user/password/id.ts`. This lets the channel be tried from a PC without
  anyone typing the login. Don't mask it. The history is under Settings (behind the optional PIN),
  is not sent off the device, and does not copy those lines to logcat (`DiagnosticsStore`); every
  other line leaves the credentials out. The phone setup page answers only during a setup
  session and only under its random code; minimal permissions (INTERNET,
  ACCESS_NETWORK_STATE, WAKE_LOCK, RECEIVE_BOOT_COMPLETED, and SYSTEM_ALERT_WINDOW purely as the
  platform's exemption for opening itself when the TV turns on — never used to draw an overlay, and
  off until an administrator grants it; REQUEST_INSTALL_PACKAGES and
  UPDATE_PACKAGES_WITHOUT_USER_ACTION only to install FluxTV's own verified updates, the former off
  until an administrator allows it); no analytics/telemetry. Update checks send only a User-Agent
  with FluxTV's version.

## 25. Easy Mode state model
- `AppViewModel` implements `STARTING → WATCHING ⇄ CHANNEL LIST` with `recovery → WATCHING`. MotionTV's
  first run adds `STARTING → WELCOME → WATCHING` (`AppMode.WELCOME`).

## MotionTV quick setup (added section)
- **Short onboarding, under two minutes with the provider's details at hand** —
  `BuildConfig.QUICK_SETUP` (`true` in the `play` build type, `false` for FluxTV): with no playlist and
  no PIN, `AppViewModel.start()` opens `AppMode.WELCOME`, drawn by `ui/welcome/WelcomeScreen.kt`, in
  place of Settings → Playlists. Three steps counted at the top (*Step 1 of 3*): add the TV service,
  its channels load, TV starts.
- **Fewer decisions before the first channel** — on a TV the phone's QR code and three numbered steps
  are the first screen (no "phone or remote?" to choose), and the phone page reads whatever was
  pasted (*Paste the whole message*, above). *Use the remote instead* shows *A user name and
  password* (first focus), *A link* and *No provider yet* (the demo) as large cards, each leading to
  one short form with no name field. On a phone or tablet, *Paste what your provider sent* reads the
  clipboard (`Pasted.read`), shows what it found and adds it with *Add and start watching*; part of a
  sign-in opens the sign-in form filled in, with *Undo*.
- **Straight to TV** — while the channels load, *Loading your channels* with `LoadProgressLine`;
  then *All set!* counts the live channels (*Films* and *Series* for a sign-in) and starts TV after
  five seconds (`rememberAutoStart`, `AppViewModel.finishWelcome`), with *Watch live TV now*. With a
  remote, moving off it stops the count. Back from *All set!* starts TV.
- **Advanced settings stay available later** — the playlist's name, a playlist file, the player name,
  favorites, categories, playback preferences and the PIN are in Settings. *More options in
  Settings* opens it (`openSettingsFromWelcome`); leaving Settings with still no playlist returns to
  the quick setup (`exitAdmin`). Once a PIN is set, Settings and its PIN come first, as before.
- **Errors keep what was typed** — a refused sign-in or link comes back with the reason, *Nothing was
  changed*, and the fields as typed (`Draft`); with a remote, the focus is on the button that
  retries. The demo has no form of its own: on the TV's choice screen, a failed download of the demo
  channels is said under the cards and OK waits on the demo card to try again (`chooseState`,
  unit-tested).
- **Back** steps back a screen; on the first it leaves the app; while loading it waits. On standby,
  once channels have loaded, it closes to TV like Settings (`closeSettingsForStandby`).

## Hardware resource utilization (added section)
- **REQ-HW-001/002** — `DefaultRenderersFactory` selects the hardware `MediaCodec` decoder
  automatically; no Viewer configuration.
- **REQ-HW-003** — `DefaultTrackSelector` only chooses renditions the device can decode (codec,
  profile, resolution, frame rate).
- **REQ-HW-004** — `setEnableDecoderFallback(true)` permits a controlled software fallback; a decoder
  error gets one retry a moment later, and if all decoders fail the channel shows "Unable to play
  this channel." A software decoder is not carried to the next channel, which tries hardware again.
  A hardware decoder is kept across a channel change, as ExoPlayer does, a new picture size
  included; only an MStar decoder (`OMX.MS.…`, the MiTV's) is replaced when the size changes, as it
  would show a smaller channel zoomed in (`freshDecoderReason`, `PlayerFactory.kt`). The same goes for
  the next film or episode in Movies and Series (`FilmVideoRenderer`, `VodPlayerFactory.kt`). A
  decoder whose flush has not ended after 1 s is released all the same when it is let go, and the
  history says so (`BackgroundFlushAdapter`).
- **REQ-HW-005** — hardware decode + a single reused player keep CPU/RAM low for responsiveness.
- **REQ-HW-006** — Diagnostics shows **Hardware/Software (decoder name)** and logs any
  hardware→software fallback (`FluxPlayerController.onVideoDecoderInitialized`).
- **REQ-HW-007** — the Diagnostics *Decoding* field makes "hardware actually active" verifiable per
  reference stream (see README → Acceptance testing).

## 26. Non-goals (V1)
No VOD/series/DVR/recording/cloud/social/profiles/themes/complex-EPG or Viewer-facing codec,
resolution or buffer controls.
