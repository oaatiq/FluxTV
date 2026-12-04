# IPTV Player Market Research & MotionTV Gap Analysis

*December 2026. Product analysis of user feedback on competing IPTV players, compared with MotionTV
(the Google Play edition of FluxTV) as it is in this repository.*

---

## 0. Method and how far to trust it

**Where the evidence comes from**

| Source type | What was used | How reliable |
|---|---|---|
| Google Play listings and reviews | Generic "IPTV Player" apps, TiviMate Companion, Sparkle TV ratings | High for complaints (verbatim users), medium for ratings (third-party snapshots) |
| Trustpilot | TiviMate (tivimate.org), Smarters Pro | Medium: few reviews (~35–40 for TiviMate), skewed toward billing problems |
| XDA Developers forum | Televizo developer thread (37+ pages of requests and bug reports) | High: real users, developer replies |
| App Store reviews | iPlayTV, Smarters clones | Medium |
| Changelogs (APKMirror) | Sparkle TV 1.9–2.4 | High for what competitors ship |
| Review and comparison sites | TROYPOINT, AlternativeTo, IPTV-review blogs | **Low to medium**: many are affiliate or IPTV-reseller content |
| MotionTV feature set | `README.md`, `REQUIREMENTS.md`, `play/listing/en-US/`, source code | High |

**Limits you should know about**

- **Reddit could not be reached.** The research tool is blocked from reddit.com, so r/IPTV,
  r/TiviMate and r/AndroidTV threads are not in this analysis. They are the largest single source of
  power-user opinion; a manual pass over them is the first follow-up I'd recommend (see §8).
- **Much of the IPTV web is SEO and affiliate spam.** Many "best IPTV player 2026" pages are written
  to sell IPTV subscriptions. They were used only to confirm *which features exist* in which app,
  never as evidence of user demand.
- **"Frequency" is an evidence score, not a count.** No source gives raw request counts. Each item is
  ranked by how many *independent* source types report it (store reviews, forums, Trustpilot,
  changelogs, reviews) and how consistently. Each item below is marked **Frequent** (3+
  independent source types), **Recurring** (2) or **Isolated** (1 user or 1 source).

---

## 1. Top 20 most requested features (ranked)

Score = demand evidence (1–5) × impact on retention/ratings (1–5). Tier: **E** = essential (users
leave without it), **A** = advanced (power users choose an app for it), **N** = nice to have.

| # | Feature | Evidence | Tier | Score | Where users ask for it or praise it |
|---|---|---|---|---|---|
| 1 | **Reliable playback, auto-recovery from buffering/freezes** | Frequent | E | 25 | Smarters freezing complaints (Trustpilot, JustUseApp: ~52% negative of 167 reviews); TiviMate 5.2 buffering (Trustpilot); Televizo buffering on TV but not phone (XDA) |
| 2 | **No ads / no aggressive paywall** | Frequent | E | 25 | Play reviews: "over 50 ad popups within five minutes", "3 ads before the first screen"; Smarters free tier full-screen ads on channel change |
| 3 | **Working EPG (programme guide) that matches channels** | Frequent | E | 20 | Praised in TiviMate (most cited strength); Televizo EPG bugs with missing `tvg-id` (XDA); iPlayTV EPG refresh complaints |
| 4 | **Xtream Codes login + M3U support** | Frequent | E | 20 | Baseline in every listing; Play reviewers report "no channels" after Xtream login on weak apps |
| 5 | **Catch-up / archive TV** | Frequent | A | 16 | OTT Navigator's headline strength; TiviMate, iMPlayer, Sparkle (added XC catch-up in 2.3.1); iPlayTV user "couldn't find any way to use catch-up" |
| 6 | **Movies & series (VOD) with resume / continue watching** | Frequent | E | 16 | Standard in Smarters, XCIPTV, TiviMate; core reason users pick Xtream apps over plain M3U players |
| 7 | **Favorites, custom channel order, hide groups** | Frequent | E | 16 | Televizo users praise "sort at will"; manual sort in changelog; Sparkle backups now keep sort order |
| 8 | **Fast with large playlists (10k+ channels, huge VOD)** | Recurring | E | 15 | JustUseApp: freezing with large playlists; XDA: limit EPG download for large playlists |
| 9 | **Recording / DVR** | Frequent | A | 12 | TiviMate Premium, Sparkle ("Record with options" 2.4.0), XCIPTV, iMPlayer; TiviMate freezes while recording (Trustpilot) |
| 10 | **Timeshift (pause / rewind live)** | Recurring | A | 12 | TiviMate Premium, Sparkle (timeshift remote action 2.4.0), iMPlayer, iPlayTV |
| 11 | **Parental controls (lock / hide channels and groups)** | Recurring | A | 12 | Televizo (block/hide groups; asked for a password-free mode), Purple Player, iMPlayer channel lock |
| 12 | **Multiple playlists / providers** | Frequent | E | 12 | AlternativeTo on TiviMate; iPlayTV, Purple, OTT Navigator |
| 13 | **Search (channels, VOD, EPG)** | Recurring | E | 12 | AlternativeTo lists search as a TiviMate feature; UHF praised for search |
| 14 | **Multi-device use, sync, backup/restore** | Recurring | A | 10 | TiviMate 5-device cap ("should increase to 10"); iPlayTV iCloud favorites sync praised; Sparkle backups; iPlayTV playlists lost on update (older review) |
| 15 | **Multiview / multi-screen** | Recurring | A | 9 | TiviMate Premium, Sparkle ("additional multiview layouts" 2.4.0); OTT Navigator premium |
| 16 | **Picture-in-picture / background play** | Recurring | N | 8 | OTT Navigator; Purple puts background play behind paywall |
| 17 | **Alternative player engine / external player (VLC, MX)** | Recurring | A | 8 | XCIPTV praised for ExoPlayer + VLC engines and MX handoff; Televizo user asked for VLC; Televizo user had to use an external player on TV |
| 18 | **Chromecast / casting** | Isolated–Recurring | N | 6 | Televizo (users asked for the cast button to be easier to find) |
| 19 | **Subtitle and audio-track selection** | Recurring | E (VOD) | 6 | Standard VOD controls; Televizo info-panel requests |
| 20 | **Stalker / MAC portal support** | Recurring | A | 6 | OTT Navigator listed for it by several reviews |

**Isolated requests** (one source each, worth noting but not prioritizing): binge queue for catch-up
programmes (Televizo; developer: "not planned"), reordering the Live/Movies/Series bar (Televizo),
sports schedule / event view (iMPlayer marketing), lock Settings behind a password (Televizo,
declined by its developer; MotionTV has it), "Grandparent mode" and voice-guided setup (senior-IPTV
marketing pages, not user requests).

---

## 2. Common user complaints

Ranked by evidence across sources.

| # | Complaint | Evidence | Typical wording / source |
|---|---|---|---|
| 1 | **Ads in free apps**, full-screen and on every channel change | Frequent | Google Play IPTV Player reviews; Smarters free tier reviews |
| 2 | **Payment, activation and subscription failures** | Frequent | TiviMate Trustpilot (2.1–2.5 / 5): premium never activated, chargebacks; TiviMate Companion Play (≈3.3–3.7): pay again to activate, lifetime option removed, can't see expiry date |
| 3 | **Buffering and freezing** (often blamed on the app even when it's the provider) | Frequent | Smarters, TiviMate 5.2, Televizo TV build |
| 4 | **Unresponsive support** | Recurring | TiviMate Trustpilot: "Telegram then email and all unresponsive" |
| 5 | **Slow with large playlists**, slow start-up | Recurring | Play: "takes 1 minute to only just open"; JustUseApp on Smarters |
| 6 | **EPG wrong, missing or stale** | Recurring | Televizo `tvg-id` bug; iPlayTV refreshes only when opened |
| 7 | **"Logged in but no channels"**: unclear errors | Recurring | Play review + developer reply "verify your subscription" |
| 8 | **Device caps and paywalled basics** (5 devices; background play, layouts behind premium) | Recurring | TiviMate Companion; Purple (tvcrystal) |
| 9 | **Features hard to find** (catch-up, cast button) | Recurring | iPlayTV catch-up; Televizo cast icon |
| 10 | **Clone and scam apps with similar names** | Recurring | App Store Smarters clones with "clearly fake" reviews; tivimate.uk scam complaints |
| 11 | **Data lost on update** (playlists, settings) | Isolated | iPlayTV (2020 review) |

**Takeaway:** the loudest complaints are **business-model and trust problems** (ads, billing,
activation, support, clones), followed by **reliability** problems. Missing features come after
both. That is good news for MotionTV.

---

## 3. Competitor feature comparison

✅ = has it · 💲 = paid tier only · ◐ = partial · ❌ = no · ? = sources conflict.
Competitor data comes from listings, changelogs and reviews (§9); check it against the live store
listings before you use it in marketing.

| Feature | TiviMate | IPTV Smarters Pro | OTT Navigator | Sparkle TV | XCIPTV | iMPlayer | **MotionTV** |
|---|---|---|---|---|---|---|---|
| Price model | Free + 💲 (~$10/yr) | Free w/ ads + 💲 | Free + 💲 | Free + 💲 | Free | Free + 💲 | **Free, no ads, no account** |
| M3U / Xtream | ✅ / ✅ | ✅ / ✅ | ✅ / ✅ | ✅ / ✅ | ✅ / ✅ | ✅ / ✅ | ✅ / ✅ |
| Stalker / MAC portal | ❌ | ❌ | ✅ | ❌ | ◐ | ? | ❌ |
| EPG full grid | ✅ (best in class) | ✅ | ✅ | ✅ | ✅ | ✅ | ◐ Now/Next in banner and list only |
| Catch-up | 💲 | ✅ | ✅ | ✅ | ✅ | ✅ | ❌ |
| Timeshift | 💲 | ❌ | ◐ | ✅ | ? | ✅ | ❌ |
| Recording | 💲 | ◐ | ? | ✅ | ✅ | ✅ | ❌ |
| Multiview | 💲 | ✅ (multi-screen) | 💲 | ✅ | ❌ | ? | ❌ |
| VOD + series + resume | ✅ | ✅ | ✅ | ◐ | ✅ | ✅ | ✅ (Continue watching, up next, per-language filter) |
| Parental lock (channels) | ✅ | ✅ | ✅ | ? | ✅ | ✅ | ◐ Settings PIN; adult VOD hidden; no channel lock |
| Multiple playlists | 💲 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Custom sort / hide groups | ✅ | ◐ | ✅ | ✅ | ◐ | ✅ | ◐ favorites, favorites-only mode, stable numbers |
| Alt. engine / external player | ❌ | ✅ | ✅ | ? | ✅ (VLC + Exo) | ? | ❌ (ExoPlayer + FFmpeg audio) |
| Chromecast | ❌ | ◐ | ✅ | ❌ | ❌ | ? | ❌ |
| PiP | ✅ | ✅ | ✅ | ? | ✅ | ? | ✅ phone; ✅ mini-player |
| Backup / sync | ✅ | ❌ | ✅ | ✅ | ❌ | ✅ | ❌ (no user-facing export) |
| Phones and tablets | ❌ TV only | ✅ | ✅ | ❌ TV only | ✅ | ✅ | ✅ |
| iOS / tvOS | ❌ | ✅ | ❌ | ❌ | ❌ | ✅ | ❌ |
| Auto-recovery UX | ◐ | ◐ | ◐ | ? | ◐ | ? | ✅✅ (reconnect, decoder-freeze restart, plain-language reasons) |
| Setup from phone (QR) | ❌ | ◐ (some reseller builds) | ❌ | ❌ | ❌ | ◐ | ✅ |
| Starts with the TV, self-updates | ◐ | ❌ | ◐ | ❌ | ❌ | ? | ✅ |
| Loudness levelling | ❌ | ❌ | ? | ❌ | ❌ | ❌ | ✅ |
| Large-text / senior mode | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ | ✅ (Normal/Large/Extra large) |

**Reading the table:** MotionTV is **behind** on "DVR-class" features (catch-up, timeshift,
recording, multiview, full EPG) and **ahead** on everything behind the top complaints: no ads, no
paywall, recovery, setup and accessibility. No competitor in the sample targets non-technical
viewers; senior-oriented IPTV exists only as facility products (TotalVue, MwareTV).

---

## 4. Prioritized feature checklist

### Essential (table stakes): MotionTV status

- [x] M3U + Xtream login, multiple playlists
- [x] Auto-recovery from buffering, network loss and decoder freezes, with plain-language reasons
- [x] No ads, no paywall, no account
- [x] VOD movies/series with resume, Continue watching, autoplay next episode
- [x] Favorites, favorites-only mode, stable channel numbers
- [x] Now/Next programme info (XMLTV, gz, `tvg-shift`, fuzzy name matching)
- [x] Subtitle and audio-track choice for films and series
- [x] Picture-in-picture and mini-player on phones
- [~] **Search on TV for live channels** (phone has it; TV has number entry only)
- [~] **Hide / reorder categories and channels** (only favorites today)
- [~] **Fast start with very large live playlists**: VOD is bounded (20k items); measure live lists of 20k+ channels on a low-RAM box
- [ ] **Backup / restore of settings and favorites**

### Advanced (why power users choose an app)

- [ ] **Catch-up** for Xtream channels with `tv_archive=1` (highest demand among missing features)
- [ ] **Pause live TV (short timeshift)**
- [ ] **Parental lock per channel/category** (beyond the Settings PIN)
- [ ] Multi-day guide ("Later today / Tomorrow" list, not a grid)
- [ ] Programme reminders
- [ ] Live-channel audio and subtitle track choice
- [ ] Recording / DVR
- [ ] Stalker/MAC portal
- [ ] Alternate playback engine / external player handoff

### Nice to have

- [ ] Chromecast
- [ ] Multiview
- [ ] Sleep timer (relevant for the senior audience)
- [ ] Fire TV (Amazon Appstore) listing
- [ ] iOS / tvOS

---

## 5. Gap analysis: MotionTV against the market

### 5.1 Where MotionTV already wins (protect this, and say it in the store)

| User pain (from §2) | MotionTV answer |
|---|---|
| Ads, paywalls, activation failures, device caps | Free, no ads, no account, no licence server: nothing to activate |
| Buffering and freezes | Reconnect with backoff, stall watchdog, decoder-freeze restart, quality step-down on slow lines, background retries every 30 s |
| "Logged in but no channels", cryptic errors | Plain-language messages with icons (refused / not found / no network / provider down) plus a subscription expiry warning |
| Setup is hard on a TV remote | QR code: paste the link on a phone |
| Data lost on update | Self-update in place; data kept by design |
| Features hard to find | Deliberately few screens; every remote reaches Settings with OK ◀ ◀ OK |
| Volume jumps between channels | Loudness levelling |

**The current Play listing under-sells this.** "No account, no ads, no tracking" sits in the last
block. The research says ads and billing are the #1 and #2 complaints in the category, so they
should come first (see Quick win Q1).

### 5.2 Gaps, judged against MotionTV's positioning

MotionTV's README lists DVR, complex EPG grids, multiple profiles and themes as **non-goals**. Each
gap below is labelled with whether closing it fits the "turn on → watch TV" identity:

| Gap | Demand | Fits positioning? | Recommendation |
|---|---|---|---|
| Catch-up | Frequent | **Yes, if hidden behind one action** ("Watch from the start" / "Earlier today") | **Do it.** Xtream already reports `tv_archive` / `tv_archive_duration` per channel (the field shows up in a test fixture but is not used) |
| Live channel search on TV | Recurring | Yes | **Do it** (reuse the phone's accent-insensitive search) |
| Hide/lock categories and channels | Recurring | Yes: the administrator curates for the viewer | **Do it**, in Settings → Channels & favorites |
| Backup / restore | Recurring | Yes: protects the administrator's setup | **Do it** via the existing phone page (port 8790) |
| Pause live (timeshift) | Recurring | Partly: one "Pause" is senior-friendly; rewind/scrub is not | Pause and resume from a short buffer only |
| Multi-day guide | Frequent | Partly: a grid no; a "What's on later" list yes | Simple list on ▶ / Info, 24–36 h of data already cached |
| Live audio/subtitle tracks | Recurring | Yes, administrator default + viewer choice | Add to the banner |
| Reminders | Isolated–Recurring | Yes ("Your programme starts in 2 min, OK to watch") | Medium priority |
| Recording | Frequent | **No**: storage, scheduling and failure modes go against "nothing to manage" | Skip for now; revisit only for a "power mode" |
| Multiview | Recurring | **No** | Skip |
| Stalker portal | Recurring | Neutral; legally greyer audience | Skip unless the data shows Xtream-less users |
| External player / alt engine | Recurring | No for viewers; maybe a Diagnostics fallback | Low |
| Chromecast | Isolated–Recurring | Neutral | Later |
| iOS / tvOS, Fire TV | Recurring (platform reach) | Yes | Fire TV is cheap (same APK); iOS is a separate product |

---

## 6. Actionable roadmap

### Quick wins (0–6 weeks, low risk, mostly reusing existing code)

| # | Item | Why (evidence) | Effort | Notes |
|---|---|---|---|---|
| Q1 | **Rewrite the Play listing and screenshots around "No ads · No subscription · No account · Reconnects by itself"** | Complaints #1–#3 | XS | Lead the short description with it; add a "Works with your provider's M3U or Xtream login" line for search |
| Q2 | **Live channel search on TV** (letters from a keyboard or the on-screen keyboard; or a "Find" row in the channel list) | Feature #13 | S | The phone already has accent-insensitive name/number search |
| Q3 | **Hide categories / hide channels** (administrator, Settings) | Feature #7 | S | Same store as favorites; most provider lists have dozens of foreign/adult groups |
| Q4 | **Lock categories behind the PIN** (adult/sports for kids) | Feature #11 | S | Reuses the PIN gate |
| Q5 | **Backup & restore** (playlists, favorites, numbers, prefs) as a file download/upload on the phone page | Feature #14, data-loss fears | S–M | Exclude nothing silently; warn that the file contains provider credentials |
| Q6 | **Sleep timer** in the banner or long-press menu ("Turn off in 30 / 60 / 90 min") | Senior audience; TV falls asleep on | S | Standard in set-top boxes |
| Q7 | **Large-playlist test pass** (20k+ live channels, 192 MB box) | Feature #8, complaint #5 | S | Measure cold start and list scroll; publish the numbers in the README |

### Medium term (1–4 months)

| # | Item | Why | Effort |
|---|---|---|---|
| M1 | **Catch-up for Xtream** (`timeshift.php` / `streaming/timeshift.php` URLs from `tv_archive_duration`): "▶ Watch from the start" on the banner while a programme is on; an "Earlier today" list per channel | Feature #5, the most requested missing feature | M |
| M2 | **Pause live TV** (OK → Pause; resume from a bounded in-memory/disk buffer; falls back to the live edge when the buffer is full) | Feature #10 | M |
| M3 | **"What's on later"**: 24–36 h list per channel, from the guide data already cached | Feature #3 | S–M |
| M4 | **Programme reminders** from M3 ("starts in 2 min · OK to watch") | Isolated–recurring; good fit | S |
| M5 | **Audio/subtitle tracks for live channels** (with a per-playlist preferred language) | Feature #19 | S |
| M6 | **Fire TV**: publish to the Amazon Appstore (Fire OS is Android; check the Leanback/remote paths) | Platform reach | S–M |
| M7 | **In-app feedback → Diagnostics bundle** ("Send report" producing a redacted text the administrator can share) | Complaint #4 (support) | S |

### Long term (4+ months, decide with data)

| # | Item | Condition to start |
|---|---|---|
| L1 | Chromecast sender from the phone edition | If Play reviews or emails ask for it |
| L2 | "Power mode" (full EPG grid, recording to USB storage) behind an administrator switch, Easy Mode untouched | Only if retention data shows power users leaving for TiviMate; otherwise it dilutes the brand |
| L3 | Stalker/MAC portal | Only if many users arrive with portal-only providers |
| L4 | iOS/tvOS edition | A separate product decision (Swift/AVPlayer rewrite) |
| L5 | Multiview | Not recommended for this positioning |

### Suggested sequencing

1. **Sprint 1:** Q1, Q7 (validate the advantages, fix the store message)
2. **Sprint 2:** Q2, Q3, Q4 (administrator curation)
3. **Sprint 3:** Q5, Q6, M5
4. **Next quarter:** M1 catch-up → M3 guide list → M4 reminders → M2 pause
5. **Then:** M6 Fire TV, M7 support bundle; review L-items against data

---

## 7. Strategic summary

1. **Don't try to out-feature TiviMate.** It wins on the DVR-class feature set, but its users'
   loudest complaints are about payment, activation and support, and MotionTV's model removes those.
2. **Own "the IPTV player that just works, for anyone"**: no ads, no account, reconnects by itself,
   set up from a phone, large text, even volume. No competitor in the sample targets this audience.
3. **Close the gaps that fit that identity:** catch-up (as "watch from the start"), search,
   hide/lock categories, backup, pause. They are what reviewers most often say they miss, and each
   can stay one button deep.
4. **Leave out the gaps that would break the identity**: recording, multiview, a full EPG grid,
   themes. Revisit them only behind an administrator-only power mode, and only on evidence.

---

## 8. Recommended follow-up research

- **Reddit pass (manual):** r/IPTV, r/TiviMate, r/AndroidTV, r/cordcutters; search "feature
  request", "switched from", "alternative to TiviMate". Tag each request with the §1 numbers and
  count them to replace the evidence scores with real frequencies.
- **Scrape MotionTV's own Play reviews and pre-launch report** once there is volume; set up a
  monthly tag count with the same categories.
- **Five-household usability test** with older viewers on the Q2–Q6 builds, since the target user
  is not who writes reviews.

---

## 9. Sources

**Store listings and reviews**
- Google Play: [IPTV PLAYER](https://play.google.com/store/apps/details?id=com.player.myiptv.myiptv) ·
  [IPTV Player M3U8 Xtream EPG](https://play.google.com/store/apps/details?id=com.xx.iptv_player&hl=en) ·
  [IPTV Smart Player](https://play.google.com/store/apps/details?id=com.iptv.smartplayer&hl=en_ZA) ·
  [IPTV Player: Live Sports & TV](https://play.google.com/store/apps/details?id=tech.genieeplus.iptv.streaming.player) ·
  [Reel IPTV Player](https://play.google.com/store/apps/details?id=iptvplayer.m3ustream) ·
  [TiviMate Companion](https://play.google.com/store/apps/details?id=ar.tvplayer.companion&hl=en_US)
- TiviMate Companion review aggregates: [AppGrooves (negative)](https://appgrooves.com/android/ar.tvplayer.companion/tivimate-companion/ar-mobile-dev/negative) ·
  [chrome-stats reviews](https://chrome-stats.com/d/ar.tvplayer.companion/reviews) ·
  [StoreSpy](https://storespy.net/app-profile/android/us/tools/tivimate-companion/ar.tvplayer.companion)
- Sparkle TV ratings: [AppGoblin](https://appgoblin.info/apps/se.hedekonsult.sparkle) ·
  [Grand Screen](https://grand-screen.com/apps/sparkle-tv-iptv-player/)
- App Store: [iPlayTV](https://apps.apple.com/us/app/iplaytv-iptv-m3u-player/id1072226801) ·
  [IPTV Smarters Player Pro (clone reviews)](https://apps.apple.com/us/app/id1568054681) ·
  [Smarters review analysis, JustUseApp](https://justuseapp.com/en/app/1492179924/gse-iptv-smarters-live-tv/reviews)

**Trustpilot**
- [TiviMate (tivimate.org)](https://www.trustpilot.com/review/tivimate.org) ·
  [UK page 2](https://uk.trustpilot.com/review/tivimate.org?page=2) ·
  [Smarters Pro](https://ca.trustpilot.com/review/smarterspro.co)

**Forums**
- XDA Televizo thread: [p.1](https://xdaforums.com/t/app-5-0-televizo-iptv-player.3956790/) ·
  [p.4](https://xdaforums.com/t/app-5-0-televizo-iptv-player.3956790/page-4#post-80966847) ·
  [p.20](https://xdaforums.com/t/app-5-0-televizo-iptv-player.3956790/page-20) ·
  [p.33](https://xdaforums.com/t/app-5-0-televizo-iptv-player.3956790/page-33) ·
  [p.37](https://xdaforums.com/t/app-5-0-televizo-iptv-player.3956790/page-37)

**Changelogs**
- Sparkle TV on APKMirror: [2.4.0](https://www.apkmirror.com/apk/hede-konsulttjanst-ab/sparkle-tv-iptv-player/) ·
  [2.3.1](https://www.apkmirror.com/apk/hede-konsulttjanst-ab/sparkle-tv-iptv-player/sparkle-tv-iptv-player-2-3-1-release/) ·
  [2.0.2](https://www.apkmirror.com/apk/hede-konsulttjanst-ab/sparkle-tv-iptv-player/sparkle-tv-iptv-player-2-0-2-release/)

**Feature confirmation (review sites, lower reliability)**
- [AlternativeTo: TiviMate](https://alternativeto.net/software/tivimate/about) ·
  [TROYPOINT best IPTV players](https://troypoint.com/the-best-iptv-players-2/) ·
  [tvcrystal freemium IPTV apps](https://tvcrystal.com/en/top-10-freemium-iptv-apps-for-android-tv-the-ultimate-guide/) ·
  [IPTV Senpai: XCIPTV](https://iptvsenpai.com/players/xciptv/) ·
  [IPTV Senpai: OTT Navigator](https://iptvsenpai.com/players/ott-navigator/) ·
  [GenovaTV: OTT Navigator](https://www.genovatv.net/en/iptv-apps/ott-navigator) ·
  [Kanalo: Apple TV players compared](https://kanalo.app/blog/best-iptv-player-apple-tv) ·
  [striveiptv: best players](https://striveiptv.com/best-iptv-players/) ·
  [iptvplayers.com: Purple IPTV](https://iptvplayers.com/purple-iptv/)
- Senior-oriented IPTV: [MwareTV](https://mwaretv.com/en/blog/iptv-for-senior-living) ·
  [TotalVue / Grooven](https://www.getgrooven.com/solutions/tv-wi-fi-phone/senior-living-iptv-solutions/)

**MotionTV**
- `README.md`, `REQUIREMENTS.md`, `play/listing/en-US/full_description.txt`, `app/src/`
