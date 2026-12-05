#!/usr/bin/env bash
# The player probes of port-study/README.md: plays a stand-in IPTV provider's channels through libmpv on
# the desktop JVM, then asks Chromium what a web page could do with the same provider.
#
# Needs ffmpeg (to make the test channels), python3, a JDK 17 or newer, libmpv 2 (Debian/Ubuntu:
# libmpv2; Windows: libmpv-2.dll on the PATH; macOS: brew install mpv), and for the web probe Node.js with
# Playwright's Chromium. Results go to out/.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
media="$here/media"; out="$here/out"
mkdir -p "$media/hls" "$out"

if [ ! -f "$media/hls/index.m3u8" ]; then
  echo "Making the test channels (12 s each, H.264 720p25 with AC-3 or MP2 sound, as MPEG-TS and as HLS)…"
  for spec in "ch1-ac3:440:ac3" "ch2-mp2:660:mp2"; do IFS=: read -r name tone codec <<<"$spec"
    ffmpeg -hide_banner -loglevel error -y -f lavfi -i "testsrc2=size=1280x720:rate=25" \
      -f lavfi -i "sine=frequency=$tone:sample_rate=48000" -t 12 -map 0:v -map 1:a -ac 2 \
      -c:v libx264 -preset veryfast -g 25 -pix_fmt yuv420p -c:a "$codec" -b:a 192k -f mpegts "$media/$name.ts"
  done
  ffmpeg -hide_banner -loglevel error -y -i "$media/ch1-ac3.ts" -c copy -f hls -hls_time 2 -hls_list_size 0 \
    -hls_segment_filename "$media/hls/seg%03d.ts" "$media/hls/index.m3u8"
fi

python3 "$here/provider.py" 18990 > "$out/provider.log" 2>&1 & provider=$!
python3 -m http.server 18991 --bind 127.0.0.1 --directory "$here/web" > /dev/null 2>&1 & page=$!
trap 'kill $provider $page 2>/dev/null || true' EXIT
sleep 1

echo "== libmpv on the desktop JVM"
bash "$here/../../gradlew" --quiet -p "$here/mpv-probe" run --args="http://127.0.0.1:18990 $out"

if command -v node > /dev/null && node -e "require('playwright')" 2> /dev/null; then
  echo; echo "== Chromium (a web page on another origin)"
  node "$here/web/web-probe.js" http://127.0.0.1:18991/index.html
else
  echo; echo "(web probe skipped: needs Node.js with Playwright)"
fi
echo; echo "== What the provider saw"; cat "$out/provider.log"
