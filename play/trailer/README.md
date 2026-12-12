# MotionTV Play Store trailer

This folder holds the supplied poster/channel boards, their individual image crops, and the finished
landscape trailer. The trailer opens on a real open-movie moment, then shows MotionTV changing among
five real film streams with the matching guide before the install call to action.

## Recording fixture

First make the short local HLS loops, then start the local Xtream panel and delayed file server from
the repository root:

```powershell
python tools/make_recording_clips.py
python tools/recording_server.py --advertise-host 10.0.2.2
```

Use the printed server, user name, and password in the Android emulator. `10.0.2.2` is the host
computer as seen from an Android emulator; for a TV or phone on Wi-Fi, pass the computer's LAN
address instead. The ports default to 18080 and 18090 to avoid common local development servers. The
panel, M3U playlist, API, and XMLTV guide come from
`tools/mock_xtream_server.py`. Its five live channels, five films, and Caminandes series are all
backed by the same film map, so guide titles, posters, and playback agree.

The live catalogue plays short, locally cached HLS excerpts from the open films as demo channels.
They use one-second segments and a local sliding live window so the first frame comes from a nearby
keyframe without waiting for an external source. The TV player keeps the current picture visible
while the next channel prepares, avoiding a black flash during the transition. This recording
fixture is not a universal speed guarantee; no artificial delay is applied by default. Use
`--delay-ms 450` to add a measured pause before each HLS segment, or `--bytes-per-second 300000` to
cap segment transfers. The five full film catalogue entries remain range-streamed from Internet
Archive through the file server. The HLS cache is local and ignored by Git.

Regenerate the image crops from the reference boards with:

```powershell
python tools/make_recording_art.py
```

Rebuild the one-second HLS excerpts when their segment size changes:

```powershell
python tools/make_recording_clips.py --rebuild --segment-seconds 1
```

## Promo use

The target is IPTV users looking for a straightforward way to watch the service and playlist they
already have. The download goal is a campaign target, not an in-video store-ranking claim. The video
uses a landscape cut under 30 seconds and shows the app itself, with no fingers or fabricated UI.

The film excerpts are demo material, not channels or playlists bundled with MotionTV. Credit details
and source licenses are in [ATTRIBUTION.md](ATTRIBUTION.md). The captured edit is 22.5 seconds,
1920x1080, 16:9, H.264, and silent. It opens on a film moment, shows real channel/guide changes,
then ends with a Google Play call to action. Rebuild it from the emulator screen recording with:

```powershell
python tools/render_motiontv_trailer.py --input play/trailer/cache/take5.mp4
```

The finished file is `MotionTV-Play-Store-Trailer-16x9.mp4` in this folder. Before adding the
published video to Play Console, confirm it is public or unlisted, embeddable, and has ads disabled;
check for any third-party Content ID claim that could place ads on it.

## Published video

The published MotionTV promo is [MotionTV – IPTV Player for Android TV & Phone | M3U · EPG · Free App, No Ads](https://www.youtube.com/watch?v=2YRwef76Hq0).
