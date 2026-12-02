#!/usr/bin/env python3
"""A pretend IPTV provider that answers like an Xtream Codes panel: to try MotionTV and FluxTV with an
Xtream account without a real subscription, and to test what real panels do to a player.

    python3 tools/mock_xtream_server.py

It serves one account (user name "demo", password "demo") on port 8080 of this computer, and prints
what to type into the app. It answers the addresses a real panel answers:

    /player_api.php                    the API an Xtream login uses: the account, the categories, the
                                       live channels, films and series, and a short programme guide
    /get.php                           the account as an M3U playlist, the link providers hand out
                                       (type=m3u_plus or m3u, output=ts or m3u8)
    /xmltv.php                         the programme guide (XMLTV)
    /live/<user>/<password>/<id>.ts    a channel as one endless MPEG-TS stream, sent at the live rate
    /live/<user>/<password>/<id>.m3u8  a channel as HLS: a redirect, as panels send one to the server
                                       that streams it
    /movie/..., /series/...            a film or an episode: a redirect

The pictures come from public test streams (HLS), the ones MotionTV's demo playlist uses and other
well-known test signals, which this computer and the TV must both reach. For .ts, this server reads a
stream's HLS segments and sends them on as one stream, as panels restream; a test stream made of
fragmented MP4 (#EXT-X-MAP) can only be had as .m3u8. --m3u takes the channels from a playlist of HLS
links instead (any M3U: other test streams, or ones served on this computer).

What real panels do that a player has to cope with is here too:

- One subscription on too many screens. --max-connections (1, like most subscriptions) counts the .ts
  streams open at once and refuses one more with --limit-status (403; some panels send 458 or 509).
  Changing channel quickly is the test: the panel may still count the channel just left.
- An account that ended or was stopped: --status Expired, Banned or Disabled, or --expires-in-days -1.
  The API still logs in and says so (auth 1 and the status); the playlist, guide and channels are
  refused (403). Real panels differ in the details.
- A wrong user name or password: the API answers 200 with {"user_info": {"auth": 0}}, as many panels
  do, and everything else 403.
- Numbers as text: as on real panels, some numbers come as strings ("max_connections": "1",
  "category_id": "2") and others as numbers ("stream_id": 3), so a client has to read either.
- Films and series in the M3U: get.php lists them after the live channels, as many panels do
  (--live-only-m3u leaves them out). A player that only reads M3U shows them as channels.
- Channels that misbehave, in the "Test cases" category: one the provider does not have (404), one it
  refuses (403), one slow to start (6 s), and one whose stream stops every 30 s.

From the Android emulator, this computer is 10.0.2.2. A TV or phone must be on the same network, and
the computer's firewall must let the port through. Only the Python standard library is used. Its log
of requests never shows a password, so it can be pasted into a bug report.
"""

import argparse
import base64
import json
import re
import socket
import struct
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import zlib
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from xml.sax.saxutils import escape, quoteattr

# The live channels unless --m3u names others: name, category, guide id, HLS address. The first two
# are in MotionTV's demo playlist (play/demo-playlist.m3u); all four are test signals or openly
# licensed, published for testing players.
DEFAULT_LIVE = [
    ("Live demo", "Live test streams", "live-demo.mock",
     "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8"),
    ("Big Buck Bunny", "Open movies", "big-buck-bunny.mock",
     "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"),
    ("Akamai live test", "Live test streams", "akamai-live.mock",
     "https://cph-p2p-msl.akamaized.net/hls/live/2000341/test/master.m3u8"),
    ("Bip-bop test pattern", "Test patterns", "bipbop.mock",
     "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_4x3/bipbop_4x3_variant.m3u8"),
]

# The films and series the panel lists besides its channels, as a real panel's account has them: the
# Blender Foundation's open films (CC BY), as MP4 files from the Internet Archive (Google's sample
# bucket, used before, now refuses them), so that a player can seek in them and resume them. One is HLS behind a .mp4 address, as some panels send a
# film on to wherever it is streamed from.
FILM_SOURCE = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
ARCHIVE = "https://archive.org/download/"

# name, category, address, year, length in seconds, plot
FILMS = [
    ("Big Buck Bunny", "Animation", ARCHIVE + "BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4", 2008, 596,
     "A giant rabbit takes on three bullying rodents."),
    ("Elephants Dream", "Animation", ARCHIVE + "ElephantsDream/ed_hd.mp4", 2006, 653,
     "Two men explore a strange machine-world."),
    ("Sintel", "Fantasy", ARCHIVE + "Sintel/sintel-2048-stereo_512kb.mp4", 2010, 888,
     "A girl searches for the baby dragon she raised."),
    ("Tears of Steel", "Science fiction", "https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov", 2012, 734,
     "Scientists try to save the world from robots, in Amsterdam."),
    ("Big Buck Bunny (HLS behind .mp4)", "Test cases", FILM_SOURCE, 2008, 596,
     "The same film as HLS behind a .mp4 address, as some panels send: the player has to notice."),
]

# name, category, year, plot, [(season, [(episode title, address, length in seconds)])]
SERIES = [
    ("Open Movie Shorts", "Shorts", 2006, "The Blender Foundation's open films, one an episode.", [
        (1, [("Elephants Dream", ARCHIVE + "ElephantsDream/ed_hd.mp4", 653),
             ("Big Buck Bunny", ARCHIVE + "BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4", 596)]),
        (2, [("Sintel", ARCHIVE + "Sintel/sintel-2048-stereo_512kb.mp4", 888),
             ("Tears of Steel", "https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov", 734),
             ("Big Buck Bunny, again", FILM_SOURCE, 596)]),
    ]),
]

SLOW_START_S = 6
DROP_AFTER_S = 30

# How far a .ts stream may run ahead of the clock: the burst a panel sends at the start, so that a
# player has its first seconds at once. After it, the stream comes at the live rate.
LEAD_S = 8.0

PROGRAMME_TITLES = ["Morning news", "Weather", "Documentary", "Cartoons", "Quiz show", "Evening news",
                    "Film of the day", "Late show"]

LOGO_COLOURS = [(0x2E, 0x7D, 0x32), (0x15, 0x65, 0xC0), (0xC6, 0x28, 0x28), (0x6A, 0x1B, 0x9A),
                (0xEF, 0x6C, 0x00), (0x00, 0x83, 0x8F), (0x45, 0x5A, 0x64), (0xAD, 0x14, 0x57)]

STREAM_PATH = re.compile(r"^/(live|movie|series)/([^/]+)/([^/]+)/(\d+)(?:\.(\w+))?$")
# The older form of a channel's address, without /live/ and without an extension: MPEG-TS.
LEGACY_STREAM_PATH = re.compile(r"^/([^/]+)/([^/]+)/(\d+)(?:\.(\w+))?$")
LOGO_PATH = re.compile(r"^/logos/(\d+)\.png$")

PASSWORD_IN_QUERY = re.compile(r"(password=)[^&]*")
PASSWORD_IN_PATH = re.compile(r"^((?:/(?:live|movie|series))?/[^/?]+/)[^/?]+(/\d+)")


class Item:
    """A live channel, a film or an episode, as the panel lists it."""

    def __init__(self, stream_id, name, category, kind, source, guide_id="", logo="", behaviour=None, info=None):
        self.info = info or {}      # a film's year, length and plot; an episode's series, season, number
        self.stream_id = stream_id
        self.name = name
        self.category = category
        self.kind = kind            # "live", "movie" or "series"
        self.source = source        # the HLS address it is served from
        self.guide_id = guide_id    # its id in the programme guide, "" for none
        self.logo = logo            # a logo address of its own, "" for the panel's
        self.behaviour = behaviour  # None, or how it misbehaves: missing, refused, slow, drops


class Panel:
    """The account, what it holds, and the .ts streams it has open."""

    def __init__(self, args, live):
        self.args = args
        self.formats = [f.strip() for f in args.formats.split(",") if f.strip()]
        self.created = int(time.time()) - 30 * 86400
        self.exp_date = None if args.no_expiry else int(time.time() + args.expires_in_days * 86400)
        self.items = {}
        self.order = {"live": [], "movie": [], "series": []}
        self.categories = {"live": [], "movie": [], "series": []}
        self.lock = threading.Lock()
        self.open_streams = 0

        next_id = {"live": 1, "movie": 1001, "series": 2001}
        first_category = {"live": 1, "movie": 101, "series": 201}

        def add(kind, name, category, source, **extra):
            item = Item(next_id[kind], name, category, kind, source, **extra)
            next_id[kind] += 1
            self.items[item.stream_id] = item
            self.order[kind].append(item)
            if category not in [known for _, known in self.categories[kind]]:
                self.categories[kind].append((first_category[kind] + len(self.categories[kind]), category))

        for name, category, guide_id, source, logo in live:
            add("live", name, category, source, guide_id=guide_id, logo=logo)
        if not args.no_test_cases:
            source = live[0][3]
            add("live", "Missing channel (404)", "Test cases", source, behaviour="missing")
            add("live", "Refused channel (403)", "Test cases", source, behaviour="refused")
            add("live", "Slow to start (%d s)" % SLOW_START_S, "Test cases", source, behaviour="slow")
            add("live", "Stops every %d s" % DROP_AFTER_S, "Test cases", source, behaviour="drops")
        for name, category, source, year, seconds, plot in FILMS:
            add("movie", name, category, source, info={"year": year, "seconds": seconds, "plot": plot})
        # A series is listed by its episodes, as get.php lists them; player_api.php groups them.
        for number, (title, category, year, plot, seasons) in enumerate(SERIES, start=1):
            for season, episodes in seasons:
                for episode, (episode_title, source, seconds) in enumerate(episodes, start=1):
                    add("series", "%s S%02d E%02d" % (title, season, episode), category, source,
                        info={"series": number, "season": season, "episode": episode,
                              "title": episode_title, "seconds": seconds})

    # ---- the account ----

    def status(self):
        if self.args.status != "Active":
            return self.args.status
        if self.exp_date is not None and self.exp_date < time.time():
            return "Expired"
        return "Active"

    def is_account(self, user, password):
        return user == self.args.user and password == self.args.password

    def may_watch(self, user, password):
        return self.is_account(user, password) and self.status() == "Active"

    def category_id(self, kind, name):
        return next(cid for cid, n in self.categories[kind] if n == name)

    def open_stream(self):
        with self.lock:
            if 0 < self.args.max_connections <= self.open_streams:
                return False
            self.open_streams += 1
            return True

    def close_stream(self):
        with self.lock:
            self.open_streams -= 1

    # ---- player_api.php ----

    def api(self, params, host, port):
        if not self.is_account(params.get("username", ""), params.get("password", "")):
            return {"user_info": {"auth": 0}}
        action = params.get("action", "")
        if not action:
            return self.login(host, port)
        if self.status() != "Active":
            return []
        base = "http://%s:%s" % (host, port)
        kinds = {"get_live_categories": "live", "get_vod_categories": "movie", "get_series_categories": "series"}
        if action in kinds:
            return [{"category_id": str(cid), "category_name": name, "parent_id": 0}
                    for cid, name in self.categories[kinds[action]]]
        wanted = params.get("category_id", "")
        if action == "get_live_streams":
            return [self.live_json(item, num, base) for num, item in self.numbered("live", wanted)]
        if action == "get_vod_streams":
            return [self.film_json(item, num, base) for num, item in self.numbered("movie", wanted)]
        if action == "get_series":
            return [self.series_json(number, base) for number in range(1, len(SERIES) + 1)
                    if wanted in ("", str(self.category_id("series", SERIES[number - 1][1])))]
        if action == "get_series_info":
            try:
                number = int(params.get("series_id", ""))
            except ValueError:
                return []
            return self.series_info(number, base) if 1 <= number <= len(SERIES) else []
        if action == "get_vod_info":
            item = self.item(params.get("vod_id"), "movie")
            return self.film_info(item, base) if item else []
        if action in ("get_short_epg", "get_simple_data_table"):
            return self.short_epg(params, full=action == "get_simple_data_table")
        return []

    def login(self, host, port):
        now = datetime.now(timezone.utc)
        with self.lock:
            active = self.open_streams
        return {
            "user_info": {
                "username": self.args.user,
                "password": self.args.password,
                "message": "Mock Xtream panel (tools/mock_xtream_server.py)",
                "auth": 1,
                "status": self.status(),
                "exp_date": None if self.exp_date is None else str(self.exp_date),
                "is_trial": "1" if self.args.trial else "0",
                "active_cons": str(active),
                "created_at": str(self.created),
                "max_connections": str(self.args.max_connections),
                "allowed_output_formats": self.formats,
            },
            "server_info": {
                "url": host,
                "port": str(port),
                "https_port": "443",
                "server_protocol": "http",
                "rtmp_port": "1935",
                "timezone": "UTC",
                "timestamp_now": int(now.timestamp()),
                "time_now": now.strftime("%Y-%m-%d %H:%M:%S"),
                "process": True,
            },
        }

    def numbered(self, kind, wanted_category):
        """The items of [kind] with the number the panel shows them under, in one category or all."""
        for num, item in enumerate(self.order[kind], start=1):
            if not wanted_category or wanted_category == str(self.category_id(kind, item.category)):
                yield num, item

    def item(self, stream_id, kind):
        try:
            item = self.items.get(int(stream_id))
        except (TypeError, ValueError):
            return None
        return item if item is not None and item.kind == kind else None

    def logo(self, item, base):
        return item.logo or "%s/logos/%d.png" % (base, item.stream_id)

    def live_json(self, item, num, base):
        category = self.category_id("live", item.category)
        return {
            "num": num,
            "name": item.name,
            "stream_type": "live",
            "stream_id": item.stream_id,
            "stream_icon": self.logo(item, base),
            "epg_channel_id": item.guide_id or None,
            "added": str(self.created),
            "is_adult": "0",
            "category_id": str(category),
            "category_ids": [category],
            "custom_sid": "",
            "tv_archive": 0,
            "direct_source": "",
            "tv_archive_duration": 0,
        }

    def film_json(self, item, num, base):
        category = self.category_id("movie", item.category)
        return {
            "num": num,
            "name": item.name,
            "stream_type": "movie",
            "stream_id": item.stream_id,
            "stream_icon": self.logo(item, base),
            "rating": "6.4",
            "rating_5based": 3.2,
            "year": str(item.info.get("year", "")),
            "added": str(self.created),
            "is_adult": "0",
            "category_id": str(category),
            "category_ids": [category],
            "container_extension": "mp4",
            "custom_sid": "",
            "direct_source": "",
        }

    def film_info(self, item, base):
        return {
            "info": {
                "name": item.name,
                "movie_image": self.logo(item, base),
                "plot": item.info.get("plot", ""),
                "genre": item.category,
                "director": "Blender Foundation",
                "cast": "",
                "duration_secs": item.info.get("seconds", 0),
                "duration": duration_text(item.info.get("seconds", 0)),
                "releasedate": "%s-01-01" % item.info.get("year", 2008),
                "rating": "6.4",
                "backdrop_path": [],
            },
            "movie_data": {
                "stream_id": item.stream_id,
                "name": item.name,
                "added": str(self.created),
                "category_id": str(self.category_id("movie", item.category)),
                "container_extension": "mp4",
                "custom_sid": "",
                "direct_source": "",
            },
        }

    def episodes_of(self, number):
        return [item for item in self.order["series"] if item.info.get("series") == number]

    def series_json(self, number, base):
        title, category, year, plot, _ = SERIES[number - 1]
        first = self.episodes_of(number)[0]
        category_id = self.category_id("series", category)
        return {
            "num": number,
            "name": title,
            "series_id": number,
            "cover": self.logo(first, base),
            "plot": plot,
            "cast": "",
            "director": "Blender Foundation",
            "genre": category,
            "releaseDate": "%d-01-01" % year,
            "last_modified": str(self.created),
            "rating": "7",
            "rating_5based": 3.5,
            "backdrop_path": [],
            "youtube_trailer": "",
            "episode_run_time": "10",
            "category_id": str(category_id),
            "category_ids": [category_id],
        }

    def series_info(self, number, base):
        episodes = self.episodes_of(number)
        seasons = sorted({item.info["season"] for item in episodes})
        return {
            "seasons": [{"season_number": season, "name": "Season %d" % season,
                         "episode_count": str(sum(1 for e in episodes if e.info["season"] == season))}
                        for season in seasons],
            "info": self.series_json(number, base),
            # As most panels send them: an object of seasons, each a list of its episodes.
            "episodes": {
                str(season): [{
                    "id": str(item.stream_id),
                    "episode_num": item.info["episode"],
                    "title": item.info["title"],
                    "container_extension": "mp4",
                    "info": {"duration_secs": item.info["seconds"], "duration": duration_text(item.info["seconds"]),
                             "movie_image": self.logo(item, base)},
                    "custom_sid": "",
                    "added": str(self.created),
                    "season": season,
                    "direct_source": "",
                } for item in episodes if item.info["season"] == season]
                for season in seasons
            },
        }

    def short_epg(self, params, full):
        """get_short_epg (from now on, at most "limit") or get_simple_data_table (all of it)."""
        item = self.item(params.get("stream_id"), "live")
        if item is None or not item.guide_id:
            return {"epg_listings": []}
        now = datetime.now(timezone.utc)
        listings = []
        for n, (start, end, title, description) in enumerate(programmes(item, now)):
            if not full and end <= now:
                continue
            entry = {
                "id": str(item.stream_id * 1000 + n),
                "epg_id": str(item.stream_id),
                "title": base64.b64encode(title.encode("utf-8")).decode("ascii"),
                "lang": "en",
                "start": start.strftime("%Y-%m-%d %H:%M:%S"),
                "end": end.strftime("%Y-%m-%d %H:%M:%S"),
                "description": base64.b64encode(description.encode("utf-8")).decode("ascii"),
                "channel_id": item.guide_id,
                "start_timestamp": str(int(start.timestamp())),
                "stop_timestamp": str(int(end.timestamp())),
            }
            if full:
                entry["now_playing"] = 1 if start <= now < end else 0
                entry["has_archive"] = 0
            listings.append(entry)
        if not full:
            try:
                limit = int(params.get("limit") or 4)
            except ValueError:
                limit = 4
            listings = listings[:max(limit, 1)]
        return {"epg_listings": listings}

    # ---- get.php and xmltv.php ----

    def m3u(self, params, base):
        plus = params.get("type", "m3u_plus") == "m3u_plus"
        ext = "m3u8" if params.get("output", "ts") in ("m3u8", "hls") else "ts"
        first = "#EXTM3U"
        if self.args.with_url_tvg:
            first += ' url-tvg="%s/xmltv.php?%s"' % (base, self.credentials_query())
        lines = [first]
        for kind in ("live", "movie", "series"):
            if kind != "live" and self.args.live_only_m3u:
                continue
            for item in self.order[kind]:
                name = item.name.replace('"', "'")
                if plus:
                    lines.append('#EXTINF:-1 tvg-id="%s" tvg-name="%s" tvg-logo="%s" group-title="%s",%s' % (
                        item.guide_id, name, self.logo(item, base), item.category.replace('"', "'"), item.name))
                else:
                    lines.append("#EXTINF:-1,%s" % item.name)
                lines.append(self.stream_url(base, item, ext))
        return "\n".join(lines) + "\n"

    def credentials_query(self):
        return urllib.parse.urlencode({"username": self.args.user, "password": self.args.password})

    def stream_url(self, base, item, ext):
        user = urllib.parse.quote(self.args.user, safe="")
        password = urllib.parse.quote(self.args.password, safe="")
        if item.kind != "live":
            return "%s/%s/%s/%s/%d.mp4" % (base, item.kind, user, password, item.stream_id)
        if self.args.legacy_urls and ext == "ts":
            return "%s/%s/%s/%d" % (base, user, password, item.stream_id)
        return "%s/live/%s/%s/%d.%s" % (base, user, password, item.stream_id, ext)

    def xmltv(self):
        now = datetime.now(timezone.utc)
        out = ['<?xml version="1.0" encoding="UTF-8"?>', '<tv generator-info-name="mock_xtream_server">']
        guided = [item for item in self.order["live"] if item.guide_id]
        for item in guided:
            out.append("  <channel id=%s><display-name>%s</display-name></channel>"
                       % (quoteattr(item.guide_id), escape(item.name)))
        for item in guided:
            for start, end, title, description in programmes(item, now):
                out.append('  <programme start="%s" stop="%s" channel=%s><title lang="en">%s</title>'
                           '<desc lang="en">%s</desc></programme>'
                           % (xmltv_time(start), xmltv_time(end), quoteattr(item.guide_id),
                              escape(title), escape(description)))
        out.append("</tv>")
        return "\n".join(out) + "\n"


def programmes(item, now):
    """Hour-long pretend programmes, from 3 hours ago to 36 hours ahead."""
    first = now.replace(minute=0, second=0, microsecond=0) - timedelta(hours=3)
    for h in range(39):
        start = first + timedelta(hours=h)
        title = PROGRAMME_TITLES[(start.hour + item.stream_id) % len(PROGRAMME_TITLES)]
        yield start, start + timedelta(hours=1), title, "%s on %s, from the mock panel." % (title, item.name)


def duration_text(seconds):
    return "%02d:%02d:%02d" % (seconds // 3600, seconds % 3600 // 60, seconds % 60)


def xmltv_time(t):
    return t.strftime("%Y%m%d%H%M%S +0000")


def png_square(rgb, size=96):
    """A plain square PNG in one colour: the channel's logo."""
    row = b"\x00" + bytes(rgb) * size

    def chunk(tag, data):
        body = tag + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    header = struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(row * size))
            + chunk(b"IEND", b""))


# ---- sending a channel as one MPEG-TS stream ----

def fetch(url, timeout=15):
    request = urllib.request.Request(url, headers={"User-Agent": "mock_xtream_server"})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return response.read(), response.geturl()


def media_playlist(url, depth=0):
    """The address and text of [url]'s media playlist: [url] itself, or a master playlist's first variant."""
    body, final = fetch(url)
    text = body.decode("utf-8", "replace")
    if "#EXTM3U" not in text:
        raise ValueError("not an HLS playlist")
    lines = [line.strip() for line in text.splitlines()]
    for i, line in enumerate(lines):
        if line.startswith("#EXT-X-STREAM-INF") and depth == 0:
            for following in lines[i + 1:]:
                if following and not following.startswith("#"):
                    return media_playlist(urllib.parse.urljoin(final, following), depth + 1)
    segments(text)  # refuses what cannot be sent on as MPEG-TS
    return final, text


def segments(text):
    """The segments of a media playlist (sequence number, seconds, address), its target duration, and
    whether it has ended (a film rather than a live stream)."""
    sequence, target, ended, seconds, found = 0, 6.0, False, 0.0, []
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("#EXT-X-MEDIA-SEQUENCE:"):
            sequence = int(line.split(":", 1)[1])
        elif line.startswith("#EXT-X-TARGETDURATION:"):
            target = float(line.split(":", 1)[1])
        elif line.startswith("#EXTINF:"):
            seconds = float(line[8:].split(",", 1)[0] or 0)
        elif line.startswith("#EXT-X-ENDLIST"):
            ended = True
        elif line.startswith("#EXT-X-MAP"):
            raise ValueError("fragmented MP4 segments: ask for .m3u8 instead of .ts")
        elif line.startswith("#EXT-X-KEY") and "METHOD=NONE" not in line:
            raise ValueError("encrypted segments")
        elif line and not line.startswith("#"):
            found.append((sequence, seconds or target, line))
            sequence += 1
            seconds = 0.0
    return found, target, ended


def pump(out, playlist_url, text, cut_after=None):
    """Writes the playlist's segments to [out] as they come, at the live rate, until the viewer leaves
    (or [cut_after] seconds). A film is played on a loop, as a pretend channel."""
    started = time.monotonic()
    clock = None
    media_s = 0.0
    sent = set()
    base = playlist_url
    first = True
    while True:
        found, target, ended = segments(text)
        if first and not ended:
            found = found[-3:]  # near the live edge, where players start
        first = False
        for sequence, seconds, address in found:
            if sequence in sent:
                continue
            data, _ = fetch(urllib.parse.urljoin(base, address))
            if clock is None:
                clock = time.monotonic()
            ahead = media_s - (time.monotonic() - clock)
            if ahead > LEAD_S:
                time.sleep(ahead - LEAD_S)
            out.write(data)
            out.flush()
            media_s += seconds
            sent.add(sequence)
            if cut_after is not None and time.monotonic() - started >= cut_after:
                return
        if ended:
            sent.clear()
        else:
            time.sleep(max(1.0, target / 2))
        body, base = fetch(playlist_url)
        text = body.decode("utf-8", "replace")


# ---- HTTP ----

class Handler(BaseHTTPRequestHandler):
    server_version = "nginx"
    sys_version = ""
    panel = None  # set by main()

    def do_GET(self):
        self.route({})

    def do_POST(self):
        # Some players send the API's parameters as a form.
        length = int(self.headers.get("Content-Length") or 0)
        form = self.rfile.read(length).decode("utf-8", "replace") if length > 0 else ""
        self.route(dict(urllib.parse.parse_qsl(form)))

    def route(self, form):
        parsed = urllib.parse.urlsplit(self.path)
        params = dict(urllib.parse.parse_qsl(parsed.query))
        params.update(form)
        path = parsed.path
        panel = self.panel
        host, port = self.host_and_port()
        base = "http://%s:%s" % (host, port)
        try:
            if path == "/player_api.php":
                return self.send_json(panel.api(params, host, port))
            if path == "/get.php":
                if not panel.may_watch(params.get("username", ""), params.get("password", "")):
                    return self.answer(403)
                return self.answer(200, panel.m3u(params, base), "audio/x-mpegurl; charset=utf-8")
            if path == "/xmltv.php":
                if not panel.may_watch(params.get("username", ""), params.get("password", "")):
                    return self.answer(403)
                return self.answer(200, panel.xmltv(), "application/xml; charset=utf-8")
            if path == "/" or path == "":
                return self.answer(200, "Mock Xtream panel: see tools/mock_xtream_server.py\n")
            match = LOGO_PATH.match(path)
            if match:
                colour = LOGO_COLOURS[int(match.group(1)) % len(LOGO_COLOURS)]
                return self.answer(200, png_square(colour), "image/png")
            match = STREAM_PATH.match(path)
            if match:
                kind, user, password, stream_id, ext = match.groups()
                return self.stream(kind, user, password, stream_id, ext)
            match = LEGACY_STREAM_PATH.match(path)
            if match:
                user, password, stream_id, ext = match.groups()
                return self.stream("live", user, password, stream_id, ext)
            return self.answer(404)
        except (BrokenPipeError, ConnectionResetError):
            pass  # the viewer left

    def stream(self, kind, user, password, stream_id, ext):
        panel = self.panel
        user, password = urllib.parse.unquote(user), urllib.parse.unquote(password)
        if not panel.may_watch(user, password):
            return self.answer(403)
        item = panel.item(stream_id, kind)
        if item is None:
            return self.answer(404)
        if kind != "live":
            return self.redirect(item.source)
        ext = (ext or "ts").lower()
        if ext not in panel.formats:
            return self.answer(403)
        if item.behaviour == "missing":
            return self.answer(404)
        if item.behaviour == "refused":
            return self.answer(403)
        if item.behaviour == "slow":
            time.sleep(SLOW_START_S)
        if ext == "m3u8":
            return self.redirect(item.source)
        if ext != "ts":
            return self.answer(404)
        if not panel.open_stream():
            self.note("refused %s: the account's %d connection(s) are in use"
                      % (item.name, panel.args.max_connections))
            return self.answer(panel.args.limit_status, "Max connections reached\n")
        try:
            try:
                playlist_url, text = media_playlist(item.source)
            except (OSError, ValueError) as e:
                self.note("cannot stream %s as .ts: %s" % (item.name, e))
                return self.answer(503)
            self.send_response(200)
            self.send_header("Content-Type", "video/mp2t")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True
            cut = DROP_AFTER_S if item.behaviour == "drops" else None
            try:
                pump(self.wfile, playlist_url, text, cut)
            except (BrokenPipeError, ConnectionResetError):
                pass  # the viewer left: changed channel, or closed the app
            except Exception as e:  # the test stream failed: the viewer's stream ends, as on a panel
                self.note("stream of %s ended: %s" % (item.name, e))
        finally:
            panel.close_stream()

    def host_and_port(self):
        """The address the client used for this server, which the addresses it is given start with."""
        host_header = self.headers.get("Host") or ""
        parsed = urllib.parse.urlsplit("//" + host_header)
        host = parsed.hostname or self.server.server_address[0]
        try:
            port = parsed.port or self.server.server_address[1]
        except ValueError:
            port = self.server.server_address[1]
        return host, port

    def answer(self, status, body=b"", content_type="text/plain; charset=utf-8"):
        if isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def send_json(self, data):
        self.answer(200, json.dumps(data, ensure_ascii=False), "application/json; charset=utf-8")

    def redirect(self, location):
        self.send_response(302)
        self.send_header("Location", location)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_request(self, code="-", size="-"):
        sys.stderr.write("%s %s %s %s\n" % (time.strftime("%H:%M:%S"), self.command, hide_password(self.path), code))

    def log_message(self, format, *args):
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), hide_password(format % args)))

    def note(self, message):
        sys.stderr.write("%s   %s\n" % (time.strftime("%H:%M:%S"), message))


def hide_password(text):
    text = PASSWORD_IN_QUERY.sub(r"\1***", text)
    return PASSWORD_IN_PATH.sub(r"\1***\2", text)


# ---- setting up ----

def read_m3u(source):
    """The HLS channels of an M3U file or link: name, category, guide id, address, logo."""
    if re.match(r"^https?://", source, re.I):
        body, _ = fetch(source, timeout=60)
        text = body.decode("utf-8-sig", "replace")
    else:
        with open(source, encoding="utf-8-sig") as f:
            text = f.read()
    channels, skipped, info = [], 0, None
    for line in text.splitlines():
        line = line.strip()
        if line.upper().startswith("#EXTINF"):
            info = line
        elif line and not line.startswith("#"):
            attrs = dict(re.findall(r'([A-Za-z0-9_-]+)="(.*?)"', info or ""))
            name = (info or "").rsplit(",", 1)[-1].strip() if info and "," in info else line
            path = urllib.parse.urlsplit(line).path.lower()
            if path.endswith(".m3u8"):
                channels.append((name or line, attrs.get("group-title") or "Channels",
                                 attrs.get("tvg-id", ""), line, attrs.get("tvg-logo", "")))
            else:
                skipped += 1
            info = None
    if skipped:
        print("%s: left out %d entries that are not HLS (.m3u8)" % (source, skipped), file=sys.stderr)
    return channels


def lan_address():
    """This computer's address on the local network, as a TV on it would reach it."""
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("192.0.2.1", 80))  # chooses the route; nothing is sent
            return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"


def parse_args(argv):
    p = argparse.ArgumentParser(description="A pretend Xtream Codes panel for testing IPTV players.")
    p.add_argument("--host", default="0.0.0.0", help="address to listen on (default: all of this computer's)")
    p.add_argument("--port", type=int, default=8080)
    p.add_argument("--user", default="demo")
    p.add_argument("--password", default="demo")
    p.add_argument("--status", default="Active", choices=["Active", "Expired", "Banned", "Disabled"])
    p.add_argument("--expires-in-days", type=float, default=365, help="when the subscription ends; below 0: it has")
    p.add_argument("--no-expiry", action="store_true", help="a subscription that never ends (exp_date null)")
    p.add_argument("--trial", action="store_true")
    p.add_argument("--max-connections", type=int, default=1, help="streams open at once (0: no limit)")
    p.add_argument("--limit-status", type=int, default=403, help="the HTTP status for one stream too many")
    p.add_argument("--formats", default="m3u8,ts", help="the account's allowed_output_formats")
    p.add_argument("--m3u", help="take the live channels from this M3U file or link (its HLS entries)")
    p.add_argument("--no-test-cases", action="store_true", help="leave out the channels that misbehave")
    p.add_argument("--live-only-m3u", action="store_true", help="get.php lists live channels only")
    p.add_argument("--with-url-tvg", action="store_true", help="get.php names xmltv.php on its #EXTM3U line")
    p.add_argument("--legacy-urls", action="store_true",
                   help="get.php gives .ts channels the older address, /<user>/<password>/<id>")
    return p.parse_args(argv)


def main(argv=None):
    args = parse_args(argv)
    if args.m3u:
        live = read_m3u(args.m3u)
        if not live:
            sys.exit("%s has no HLS (.m3u8) channels to serve" % args.m3u)
    else:
        live = [channel + ("",) for channel in DEFAULT_LIVE]
    panel = Panel(args, live)
    Handler.panel = panel
    try:
        server = ThreadingHTTPServer((args.host, args.port), Handler)
    except OSError as e:
        sys.exit("Cannot listen on port %d (%s): choose another with --port" % (args.port, e))

    shown = lan_address() if args.host in ("0.0.0.0", "", "::") else args.host
    base = "http://%s:%d" % (shown, args.port)
    query = panel.credentials_query()
    if panel.exp_date is None:
        ends = "never ends"
    else:
        ends = "ends " + datetime.fromtimestamp(panel.exp_date, timezone.utc).strftime("%Y-%m-%d")
    limit = "no limit" if args.max_connections <= 0 else "%d connection(s)" % args.max_connections
    print("Mock Xtream panel at %s (Ctrl+C stops it)" % base)
    print("  Account: user name %s, password %s; %s, %s, %s; %d live channels"
          % (args.user, args.password, panel.status(), ends, limit, len(panel.order["live"])))
    print()
    print("  Xtream login:     server %s, with the user name and password above" % base)
    print("  M3U link:         %s/get.php?%s&type=m3u_plus&output=ts" % (base, query))
    print("  Programme guide:  %s/xmltv.php?%s" % (base, query))
    print("  From the Android emulator, use 10.0.2.2 instead of %s." % shown)
    print()
    sys.stdout.flush()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
