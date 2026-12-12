#!/usr/bin/env python3
"""A MotionTV recording fixture: the repo's mock Xtream panel plus a delayed movie proxy.

Run from the repository root:

    python tools/recording_server.py --advertise-host 10.0.2.2

Use the printed Xtream account in MotionTV. The separate media port proxies the openly licensed
Blender films and can add a controlled response delay / transfer rate for honest capture tests.
"""

from __future__ import annotations

import argparse
import mimetypes
import re
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
ART_DIR = TOOLS_DIR.parent / "play" / "trailer" / "art"
sys.path.insert(0, str(TOOLS_DIR))
import mock_xtream_server as mock  # noqa: E402

ARCHIVE = "https://archive.org/download/"

# A stable local route is what the panel returns. This recording server proxies the source, so the
# app's requests, redirects and Range reads still travel through the controllable file server.
MOVIE_SOURCES = {
    "big-buck-bunny": ARCHIVE + "BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4",
    "llamigos": ARCHIVE + "CaminandesLlamigos/Caminandes_%20Llamigos-1080p.mp4",
    "gran-dillama": ARCHIVE + "Caminandes2GranDillama/02_gran_dillama_1080p.mp4",
    "llama-drama": ARCHIVE + "Caminandes1LlamaDrama/01_llama_drama_1080p.mp4",
    "elephants-dream": ARCHIVE + "ElephantsDream/ed_hd.mp4",
}

# name, guide id, film slug, channel badge
CHANNELS = [
    ("BUNNY", "motiontv.demo.bunny", "big-buck-bunny", "channel-bunny.png"),
    ("LLAMA", "motiontv.demo.llama", "llamigos", "channel-llama.png"),
    ("PEAKS", "motiontv.demo.peaks", "gran-dillama", "channel-peaks.png"),
    ("DESERT", "motiontv.demo.desert", "llama-drama", "channel-desert.png"),
    ("DREAM", "motiontv.demo.dream", "elephants-dream", "channel-dream.png"),
]

# The mock server's existing Item/Panel implementation supplies the Xtream API, M3U, XMLTV and
# redirect endpoints. These tuples only replace its catalogue data for this recording fixture.
FILMS = [
    ("Big Buck Bunny", "Open movies", "big-buck-bunny", 2008, 596,
     "A giant rabbit takes on three bullying rodents."),
    ("Caminandes: Llamigos", "Caminandes", "llamigos", 2016, 150,
     "Koro the llama tries to make a new friend."),
    ("Caminandes: Gran Dillama", "Caminandes", "gran-dillama", 2013, 146,
     "Koro the llama and a determined bird meet in the mountains."),
    ("Caminandes: Llama Drama", "Caminandes", "llama-drama", 2013, 90,
     "Koro the llama faces a long trek across the desert."),
    ("Elephants Dream", "Open movies", "elephants-dream", 2006, 653,
     "Two men explore a strange, seemingly endless machine."),
]

SERIES = [
    ("Caminandes", "Animation", 2013,
     "Three short films follow Koro the llama on very different adventures.",
     "caminandes", [
         (1, [
             ("Llama Drama", "llama-drama", 90),
             ("Gran Dillama", "gran-dillama", 146),
             ("Llamigos", "llamigos", 150),
         ]),
     ]),
]

POSTER_BY_SLUG = {
    "big-buck-bunny": "poster-big-buck-bunny.png",
    "llamigos": "poster-llamigos.png",
    "gran-dillama": "poster-gran-dillama.png",
    "llama-drama": "poster-llama-drama.png",
    "elephants-dream": "poster-elephants-dream.png",
    "caminandes": "poster-caminandes.png",
}
GUIDE_FILM_BY_ID = {guide_id: next(film[0] for film in FILMS if film[2] == slug)
                    for _, guide_id, slug, _ in CHANNELS}
MEDIA_PATH = re.compile(r"^/media/([a-z0-9-]+)\.mp4$")


def recording_programmes(item, now):
    """Return a real matching film title for each fixture channel's current and next slot."""
    first = now.replace(minute=0, second=0, microsecond=0) - timedelta(hours=3)
    film_title = GUIDE_FILM_BY_ID.get(item.guide_id, item.name)
    for hour in range(39):
        start = first + timedelta(hours=hour)
        yield (start, start + timedelta(hours=1), film_title,
               "%s is playing on the %s demo channel." % (film_title, item.name))


class MediaHandler(BaseHTTPRequestHandler):
    """Range-aware proxy with optional delay and bandwidth cap for video startup captures."""

    server_version = "MotionTVRecordingFiles/1.0"
    sys_version = ""

    def do_HEAD(self):
        self.serve_file(head=True)

    def do_GET(self):
        self.serve_file(head=False)

    def serve_file(self, head):
        path = urllib.parse.urlsplit(self.path).path
        if path == "/":
            return self.respond(200, b"MotionTV recording media server\n", "text/plain; charset=utf-8")
        if path.startswith("/art/"):
            return self.serve_art(path.removeprefix("/art/"), head)
        hls = re.fullmatch(r"/hls/([a-z0-9-]+)\.m3u8", path)
        if hls:
            return self.serve_hls_playlist(hls.group(1), head)
        segment = re.fullmatch(r"/hls/([a-z0-9-]+)/(\d+)\.ts", path)
        if segment:
            return self.serve_hls_segment(segment.group(1), int(segment.group(2)), head)
        match = MEDIA_PATH.fullmatch(path)
        if not match:
            return self.respond(404, b"Not found\n", "text/plain; charset=utf-8")
        slug = match.group(1)
        source = MOVIE_SOURCES.get(slug)
        if source is None:
            return self.respond(404, b"Unknown film\n", "text/plain; charset=utf-8")

        if not head and self.server.delay_ms:
            time.sleep(self.server.delay_ms / 1000.0)

        headers = {"User-Agent": "MotionTVRecordingServer/1.0", "Accept-Encoding": "identity"}
        for name in ("Range", "If-Range"):
            value = self.headers.get(name)
            if value:
                headers[name] = value
        request = urllib.request.Request(source, headers=headers, method="HEAD" if head else "GET")
        try:
            with urllib.request.urlopen(request, timeout=self.server.upstream_timeout) as upstream:
                self.relay(upstream, head)
        except urllib.error.HTTPError as error:
            self.relay(error, head)
        except (urllib.error.URLError, TimeoutError, OSError) as error:
            message = ("Upstream film server unavailable: %s\n" % error).encode("utf-8", "replace")
            self.respond(502, message, "text/plain; charset=utf-8")

    def serve_art(self, name, head):
        if name not in ART_FILES:
            return self.respond(404, b"Unknown artwork\n", "text/plain; charset=utf-8")
        path = ART_DIR / name
        try:
            data = path.read_bytes()
        except OSError:
            return self.respond(404, b"Artwork not generated yet\n", "text/plain; charset=utf-8")
        self.send_response(200)
        self.send_header("Content-Type", mimetypes.guess_type(path.name)[0] or "application/octet-stream")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "public, max-age=300")
        self.end_headers()
        if not head:
            self.wfile.write(data)

    def read_hls_segments(self, slug):
        index = self.server.hls_dir / slug / "index.m3u8"
        try:
            lines = index.read_text(encoding="utf-8").splitlines()
        except OSError:
            return None
        segments = []
        duration = None
        for line in lines:
            if line.startswith("#EXTINF:"):
                duration = float(line.partition(":")[2].partition(",")[0])
            elif line and not line.startswith("#") and duration is not None:
                name = Path(line).name
                if name.endswith(".ts") and name == line:
                    segments.append((name, duration))
                duration = None
        return segments or None

    def serve_hls_playlist(self, slug, head):
        segments = self.read_hls_segments(slug)
        if not segments:
            return self.respond(503, b"Recording clips are not generated; run tools/make_recording_clips.py\n",
                                "text/plain; charset=utf-8")
        duration = max(seconds for _, seconds in segments)
        target = max(1, int(duration + 0.999))
        current = 1000 + int(time.monotonic() / duration)
        first = current - min(len(segments), 4) + 1
        lines = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:%d" % target,
                 "#EXT-X-MEDIA-SEQUENCE:%d" % first]
        for sequence in range(first, current + 1):
            segment_index = sequence % len(segments)
            _, seconds = segments[segment_index]
            if sequence > first and segment_index == 0:
                lines.append("#EXT-X-DISCONTINUITY")
            lines.extend(("#EXTINF:%.6f," % seconds, "/hls/%s/%d.ts" % (slug, sequence)))
        body = ("\n".join(lines) + "\n").encode("utf-8")
        return self.respond(200, b"" if head else body,
                            "application/vnd.apple.mpegurl; charset=utf-8")

    def serve_hls_segment(self, slug, sequence, head):
        segments = self.read_hls_segments(slug)
        if not segments:
            return self.respond(503, b"Recording clips are not generated\n", "text/plain; charset=utf-8")
        name, _ = segments[sequence % len(segments)]
        path = self.server.hls_dir / slug / name
        if not path.is_file():
            return self.respond(404, b"Segment not found\n", "text/plain; charset=utf-8")
        if not head and self.server.delay_ms:
            time.sleep(self.server.delay_ms / 1000.0)
        size = path.stat().st_size
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.send_header("Content-Length", str(size))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if head:
            return
        sent, started = 0, time.monotonic()
        try:
            with path.open("rb") as source:
                while True:
                    chunk = source.read(64 * 1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    sent += len(chunk)
                    rate = self.server.bytes_per_second
                    if rate > 0:
                        wait_for = sent / rate - (time.monotonic() - started)
                        if wait_for > 0:
                            time.sleep(wait_for)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def relay(self, upstream, head):
        self.send_response(getattr(upstream, "status", upstream.code))
        allowed = ("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges",
                   "ETag", "Last-Modified")
        for name in allowed:
            value = upstream.headers.get(name)
            if value:
                self.send_header(name, value)
        if not upstream.headers.get("Content-Type"):
            self.send_header("Content-Type", "video/mp4")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if head:
            return

        sent = 0
        started = time.monotonic()
        try:
            while True:
                chunk = upstream.read(64 * 1024)
                if not chunk:
                    break
                self.wfile.write(chunk)
                sent += len(chunk)
                rate = self.server.bytes_per_second
                if rate > 0:
                    wait_for = sent / rate - (time.monotonic() - started)
                    if wait_for > 0:
                        time.sleep(wait_for)
        except (BrokenPipeError, ConnectionResetError):
            pass  # A seek or channel change closed the request.

    def respond(self, status, body, content_type):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format_string, *args):
        # Log the requested film/art path and status; no account credentials are handled here.
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), format_string % args))


ART_FILES = set(POSTER_BY_SLUG.values()) | {row[3] for row in CHANNELS}


def parser():
    p = argparse.ArgumentParser(description="Run a film-catalogue Xtream panel and delayed media proxy.")
    p.add_argument("--host", default="0.0.0.0", help="address both servers listen on")
    p.add_argument("--advertise-host", help="host MotionTV can reach; use 10.0.2.2 on the Android emulator")
    p.add_argument("--panel-port", type=int, default=18080, help="Xtream/API port (default: 18080)")
    p.add_argument("--media-port", type=int, default=18090, help="film/art port (default: 18090)")
    p.add_argument("--user", default="recording")
    p.add_argument("--password", default="recording")
    p.add_argument("--delay-ms", type=int, default=0,
                   help="pause before each film or HLS segment GET, for controlled delay captures")
    p.add_argument("--bytes-per-second", type=int, default=0,
                   help="cap each media response body; 0 means no cap")
    p.add_argument("--hls-dir", default=str(TOOLS_DIR.parent / "play" / "trailer" / "cache" / "hls"),
                   help="directory containing the local loopable HLS capture clips")
    p.add_argument("--upstream-timeout", type=float, default=90,
                   help="seconds to wait for the public film host")
    return p


def main(argv=None):
    args = parser().parse_args(argv)
    if args.panel_port == args.media_port:
        raise SystemExit("--panel-port and --media-port must be different")
    if args.delay_ms < 0 or args.bytes_per_second < 0:
        raise SystemExit("--delay-ms and --bytes-per-second must be zero or positive")
    advertised = args.advertise_host or mock.lan_address()
    panel_base = "http://%s:%d" % (advertised, args.panel_port)
    media_base = "http://%s:%d" % (advertised, args.media_port)

    mock.FILMS = [
        (title, category, media_base + "/media/" + slug + ".mp4", year, seconds, plot)
        for title, category, slug, year, seconds, plot in FILMS
    ]
    mock.SERIES = [
        (title, category, year, plot, [
            (season, [(episode_title, media_base + "/media/" + slug + ".mp4", seconds)
                      for episode_title, slug, seconds in episodes])
            for season, episodes in seasons
        ])
        for title, category, year, plot, cover, seasons in SERIES
    ]
    mock.programmes = recording_programmes

    mock_args = mock.parse_args([
        "--host", args.host,
        "--port", str(args.panel_port),
        "--user", args.user,
        "--password", args.password,
        "--formats", "m3u8",
        "--no-test-cases",
        "--no-expiry",
        "--max-connections", "0",
        "--with-url-tvg",
    ])
    live = [
        (name, "Film channels", guide_id, media_base + "/hls/" + slug + ".m3u8",
         media_base + "/art/" + badge)
        for name, guide_id, slug, badge in CHANNELS
    ]
    panel = mock.Panel(mock_args, live)
    for item in panel.order["movie"]:
        slug = next(row[2] for row in FILMS if row[0] == item.name)
        item.logo = media_base + "/art/" + POSTER_BY_SLUG[slug]
    for item in panel.order["series"]:
        slug = next(row[2] for row in FILMS if row[0].endswith(item.info["title"]))
        item.logo = media_base + "/art/" + POSTER_BY_SLUG[slug]
    original_series_json = panel.series_json

    def series_json(number, base):
        data = original_series_json(number, base)
        data["cover"] = media_base + "/art/" + POSTER_BY_SLUG["caminandes"]
        return data

    panel.series_json = series_json

    mock.Handler.panel = panel
    handler = type("ConfiguredMediaHandler", (MediaHandler,), {})
    media_server = ThreadingHTTPServer((args.host, args.media_port), handler)
    media_server.delay_ms = args.delay_ms
    media_server.bytes_per_second = args.bytes_per_second
    media_server.upstream_timeout = args.upstream_timeout
    media_server.hls_dir = Path(args.hls_dir).resolve()
    panel_server = ThreadingHTTPServer((args.host, args.panel_port), mock.Handler)

    media_thread = threading.Thread(target=media_server.serve_forever, name="recording-media", daemon=True)
    media_thread.start()
    if args.host in ("0.0.0.0", "", "::"):
        shown = mock.lan_address()
    else:
        shown = args.host
    query = panel.credentials_query()
    print("MotionTV recording server ready (Ctrl+C stops both servers)")
    print("  Xtream server:  %s" % panel_base)
    print("  Account:        %s / %s" % (args.user, args.password))
    print("  M3U playlist:   %s/get.php?%s&type=m3u_plus&output=m3u8" % (panel_base, query))
    print("  Programme guide: %s/xmltv.php?%s" % (panel_base, query))
    print("  Media/art:      %s (delay %d ms, cap %s bytes/s)" % (
        media_base, args.delay_ms, args.bytes_per_second or "none"))
    print("  LAN example:    http://%s:%d" % (shown, args.panel_port))
    print("  Emulator:       use http://10.0.2.2:%d" % args.panel_port)
    sys.stdout.flush()

    try:
        panel_server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        panel_server.server_close()
        media_server.shutdown()
        media_server.server_close()


if __name__ == "__main__":
    main()
