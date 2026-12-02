/**
 * MotionTV's test panel: a pretend Xtream Codes account on the internet, for Google Play's reviewers
 * and the closed test's testers, who have no provider of their own. It holds only openly licensed
 * material and public test signals, so whoever is given the account may watch everything in it.
 *
 * It runs as a Cloudflare Worker (free, always on, HTTPS, nothing to look after): see README.md here.
 * The user name and password are the Worker's secrets XTREAM_USER and XTREAM_PASSWORD, never in the
 * repository.
 *
 * It answers what MotionTV asks a panel for: player_api.php (the account, live channels with a short
 * guide, films and series), get.php (the account as an M3U playlist) and xmltv.php (the guide). Unlike
 * tools/mock_xtream_server.py, it sends no stream itself: the account allows HLS only (as some real
 * panels do), and a channel, film or episode address answers with a redirect to where it is published.
 * So it costs nothing however many people watch, and Cloudflare's free plan is plenty.
 *
 * It leaves out the mock's misbehaving channels and its subscription tricks: reviewers should see a
 * panel that works. Everything in it suits all ages (the store rating is PEGI 7): keep it so.
 */

// name, category, guide id, HLS address, logo
const LIVE = [
  ["Live demo", "Live test streams", "live-demo.test",
    "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8", ""],
  ["Big Buck Bunny", "Open movies", "big-buck-bunny.test",
    "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", "https://archive.org/services/img/BigBuckBunny_124"],
  ["Akamai live test", "Live test streams", "akamai-live.test",
    "https://cph-p2p-msl.akamaized.net/hls/live/2000341/test/master.m3u8", ""],
  ["Bip-bop test pattern", "Test patterns", "bipbop.test",
    "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_4x3/bipbop_4x3_variant.m3u8", ""],
];

const ARCHIVE = "https://archive.org/download/";
const POSTER = "https://archive.org/services/img/";

// The Blender Foundation's open films (CC BY), from the Internet Archive.
// name, category, address, poster, year, length in seconds, plot
const FILMS = [
  ["Big Buck Bunny", "Animation", ARCHIVE + "BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4",
    POSTER + "BigBuckBunny_124", 2008, 596, "A giant rabbit takes on three bullying rodents."],
  ["Elephants Dream", "Animation", ARCHIVE + "ElephantsDream/ed_hd.mp4",
    POSTER + "ElephantsDream", 2006, 653, "Two men explore a strange machine-world."],
  ["Big Buck Bunny (HLS)", "Streaming tests", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
    POSTER + "BigBuckBunny_124", 2008, 596, "The same film, streamed as HLS."],
];

// name, category, year, plot, cover, [[season, [[episode title, address, length in seconds]]]]
const SERIES = [
  ["Caminandes", "Animation", 2013, "Koro the llama tries to get to the other side, whatever it takes.",
    POSTER + "Caminandes1LlamaDrama", [
      [1, [
        ["Llama Drama", ARCHIVE + "Caminandes1LlamaDrama/01_llama_drama_1080p.mp4", 90],
        ["Gran Dillama", ARCHIVE + "Caminandes2GranDillama/02_gran_dillama_1080p.mp4", 146],
        ["Llamigos", ARCHIVE + "CaminandesLlamigos/Caminandes_%20Llamigos-1080p.mp4", 150],
      ]],
    ]],
];

const PROGRAMMES = ["Morning news", "Weather", "Documentary", "Cartoons", "Quiz show", "Evening news",
  "Film of the day", "Late show"];

// When the account was opened, as panels say it: fixed, so every answer agrees.
const CREATED = 1764547200; // 2025-12-01

/** Everything the account holds, with the ids and categories a panel gives them. */
function catalogue() {
  const items = new Map();
  const order = { live: [], movie: [], series: [] };
  const categories = { live: [], movie: [], series: [] };
  const nextId = { live: 1, movie: 1001, series: 2001 };
  const firstCategory = { live: 1, movie: 101, series: 201 };
  const categoryId = (kind, name) => {
    let found = categories[kind].find(([, n]) => n === name);
    if (!found) {
      found = [firstCategory[kind] + categories[kind].length, name];
      categories[kind].push(found);
    }
    return found[0];
  };
  const add = (kind, item) => {
    item.kind = kind;
    item.id = nextId[kind]++;
    item.categoryId = categoryId(kind, item.category);
    items.set(item.id, item);
    order[kind].push(item);
  };
  for (const [name, category, guideId, source, logo] of LIVE) add("live", { name, category, guideId, source, logo });
  for (const [name, category, source, logo, year, seconds, plot] of FILMS) {
    add("movie", { name, category, source, logo, year, seconds, plot });
  }
  SERIES.forEach(([title, category, , , cover, seasons], index) => {
    for (const [season, episodes] of seasons) {
      episodes.forEach(([episodeTitle, source, seconds], e) => {
        add("series", {
          name: `${title} S${String(season).padStart(2, "0")} E${String(e + 1).padStart(2, "0")}`,
          category, source, logo: cover, series: index + 1, season, episode: e + 1, title: episodeTitle, seconds,
        });
      });
    }
  });
  return { items, order, categories };
}

const CATALOGUE = catalogue();

export default {
  async fetch(request, env) {
    const user = env.XTREAM_USER;
    const password = env.XTREAM_PASSWORD;
    if (!user || !password) return text("The test panel has no account yet: set XTREAM_USER and XTREAM_PASSWORD.", 503);
    if (request.method !== "GET" && request.method !== "HEAD") return text("Only GET is answered.", 405);

    const url = new URL(request.url);
    const base = url.origin;
    const params = url.searchParams;
    const isAccount = (u, p) => u === user && p === password;
    const path = url.pathname;

    if (path === "/" || path === "") {
      return text("MotionTV test panel: a pretend Xtream Codes account holding openly licensed test material only.");
    }
    if (path === "/player_api.php" || path === "/panel_api.php") {
      if (!isAccount(params.get("username"), params.get("password"))) return json({ user_info: { auth: 0 } });
      return json(api(params, url, user, password));
    }
    if (path === "/get.php") {
      if (!isAccount(params.get("username"), params.get("password"))) return text("Forbidden", 403);
      return new Response(m3u(params, base, user, password), {
        headers: { "Content-Type": "audio/x-mpegurl; charset=utf-8", "Cache-Control": "no-store" },
      });
    }
    if (path === "/xmltv.php") {
      if (!isAccount(params.get("username"), params.get("password"))) return text("Forbidden", 403);
      return new Response(xmltv(), { headers: { "Content-Type": "application/xml; charset=utf-8", "Cache-Control": "no-store" } });
    }
    // /live|movie|series/<user>/<password>/<id>.<ext>, and the older /<user>/<password>/<id>
    const stream = path.match(/^\/(?:(live|movie|series)\/)?([^/]+)\/([^/]+)\/(\d+)(?:\.\w+)?$/);
    if (stream) {
      const [, kind = "live", u, p, id] = stream;
      if (!isAccount(decodeURIComponent(u), decodeURIComponent(p))) return text("Forbidden", 403);
      const item = CATALOGUE.items.get(Number(id));
      if (!item || item.kind !== kind) return text("Not found", 404);
      return new Response(null, { status: 302, headers: { Location: item.source, "Cache-Control": "no-store" } });
    }
    return text("Not found", 404);
  },
};

function api(params, url, user, password) {
  const action = params.get("action") || "";
  if (!action) return login(url, user, password);
  const kinds = { get_live_categories: "live", get_vod_categories: "movie", get_series_categories: "series" };
  if (kinds[action]) {
    return CATALOGUE.categories[kinds[action]].map(([id, name]) => ({ category_id: String(id), category_name: name, parent_id: 0 }));
  }
  const wanted = params.get("category_id") || "";
  const numbered = (kind) => CATALOGUE.order[kind]
    .map((item, i) => [i + 1, item])
    .filter(([, item]) => !wanted || wanted === String(item.categoryId));
  switch (action) {
    case "get_live_streams":
      return numbered("live").map(([num, item]) => liveJson(item, num));
    case "get_vod_streams":
      return numbered("movie").map(([num, item]) => filmJson(item, num));
    case "get_series":
      return SERIES.map((_, i) => seriesJson(i + 1)).filter((s) => !wanted || wanted === s.category_id);
    case "get_series_info": {
      const number = Number(params.get("series_id"));
      return Number.isInteger(number) && number >= 1 && number <= SERIES.length ? seriesInfo(number) : [];
    }
    case "get_vod_info": {
      const item = CATALOGUE.items.get(Number(params.get("vod_id")));
      return item && item.kind === "movie" ? filmInfo(item) : [];
    }
    case "get_short_epg":
    case "get_simple_data_table":
      return shortEpg(params, action === "get_simple_data_table");
    default:
      return [];
  }
}

function login(url, user, password) {
  const now = new Date();
  return {
    user_info: {
      username: user,
      password,
      message: "MotionTV test panel: openly licensed test material only",
      auth: 1,
      status: "Active",
      exp_date: null,
      is_trial: "0",
      active_cons: "0",
      created_at: String(CREATED),
      max_connections: "0",
      allowed_output_formats: ["m3u8"],
    },
    server_info: {
      url: url.hostname,
      port: url.port || (url.protocol === "https:" ? "443" : "80"),
      https_port: "443",
      server_protocol: url.protocol.replace(":", ""),
      rtmp_port: "1935",
      timezone: "UTC",
      timestamp_now: Math.floor(now.getTime() / 1000),
      time_now: panelTime(now),
      process: true,
    },
  };
}

function liveJson(item, num) {
  return {
    num,
    name: item.name,
    stream_type: "live",
    stream_id: item.id,
    stream_icon: item.logo,
    epg_channel_id: item.guideId || null,
    added: String(CREATED),
    is_adult: "0",
    category_id: String(item.categoryId),
    category_ids: [item.categoryId],
    custom_sid: "",
    tv_archive: 0,
    direct_source: "",
    tv_archive_duration: 0,
  };
}

function filmJson(item, num) {
  return {
    num,
    name: item.name,
    stream_type: "movie",
    stream_id: item.id,
    stream_icon: item.logo,
    rating: "7",
    rating_5based: 3.5,
    year: String(item.year),
    added: String(CREATED),
    is_adult: "0",
    category_id: String(item.categoryId),
    category_ids: [item.categoryId],
    container_extension: "mp4",
    custom_sid: "",
    direct_source: "",
  };
}

function filmInfo(item) {
  return {
    info: {
      name: item.name,
      movie_image: item.logo,
      plot: item.plot,
      genre: item.category,
      director: "Blender Foundation",
      cast: "",
      duration_secs: item.seconds,
      duration: durationText(item.seconds),
      releasedate: `${item.year}-01-01`,
      rating: "7",
      backdrop_path: [],
    },
    movie_data: {
      stream_id: item.id,
      name: item.name,
      added: String(CREATED),
      category_id: String(item.categoryId),
      container_extension: "mp4",
      custom_sid: "",
      direct_source: "",
    },
  };
}

function episodesOf(number) {
  return CATALOGUE.order.series.filter((item) => item.series === number);
}

function seriesJson(number) {
  const [title, category, year, plot, cover] = SERIES[number - 1];
  const categoryId = CATALOGUE.categories.series.find(([, n]) => n === category)[0];
  return {
    num: number,
    name: title,
    series_id: number,
    cover,
    plot,
    cast: "",
    director: "Blender Foundation",
    genre: category,
    releaseDate: `${year}-01-01`,
    last_modified: String(CREATED),
    rating: "8",
    rating_5based: 4,
    backdrop_path: [],
    youtube_trailer: "",
    episode_run_time: "2",
    category_id: String(categoryId),
    category_ids: [categoryId],
  };
}

function seriesInfo(number) {
  const episodes = episodesOf(number);
  const seasons = [...new Set(episodes.map((e) => e.season))].sort((a, b) => a - b);
  return {
    seasons: seasons.map((season) => ({
      season_number: season,
      name: `Season ${season}`,
      episode_count: String(episodes.filter((e) => e.season === season).length),
    })),
    info: seriesJson(number),
    // As most panels send them: an object of seasons, each a list of its episodes.
    episodes: Object.fromEntries(seasons.map((season) => [String(season), episodes
      .filter((e) => e.season === season)
      .map((e) => ({
        id: String(e.id),
        episode_num: e.episode,
        title: e.title,
        container_extension: "mp4",
        info: { duration_secs: e.seconds, duration: durationText(e.seconds), movie_image: e.logo },
        custom_sid: "",
        added: String(CREATED),
        season,
        direct_source: "",
      }))])),
  };
}

/** Hour-long pretend programmes, from 3 hours ago to 36 hours ahead. */
function programmes(item, now) {
  const first = new Date(now);
  first.setUTCMinutes(0, 0, 0);
  first.setUTCHours(first.getUTCHours() - 3);
  const out = [];
  for (let h = 0; h < 39; h++) {
    const start = new Date(first.getTime() + h * 3600_000);
    const end = new Date(start.getTime() + 3600_000);
    const title = PROGRAMMES[(start.getUTCHours() + item.id) % PROGRAMMES.length];
    out.push([start, end, title, `${title} on ${item.name}, from the test panel.`]);
  }
  return out;
}

function shortEpg(params, full) {
  const item = CATALOGUE.items.get(Number(params.get("stream_id")));
  if (!item || item.kind !== "live" || !item.guideId) return { epg_listings: [] };
  const now = new Date();
  let listings = [];
  programmes(item, now).forEach(([start, end, title, description], n) => {
    if (!full && end <= now) return;
    const entry = {
      id: String(item.id * 1000 + n),
      epg_id: String(item.id),
      title: base64(title),
      lang: "en",
      start: panelTime(start),
      end: panelTime(end),
      description: base64(description),
      channel_id: item.guideId,
      start_timestamp: String(start.getTime() / 1000),
      stop_timestamp: String(end.getTime() / 1000),
    };
    if (full) {
      entry.now_playing = start <= now && now < end ? 1 : 0;
      entry.has_archive = 0;
    }
    listings.push(entry);
  });
  if (!full) listings = listings.slice(0, Math.max(Number.parseInt(params.get("limit"), 10) || 4, 1));
  return { epg_listings: listings };
}

/** The account as an M3U playlist. Every channel is HLS, whatever output is asked for: the account allows only that. */
function m3u(params, base, user, password) {
  const plus = (params.get("type") || "m3u_plus") === "m3u_plus";
  const u = encodeURIComponent(user);
  const p = encodeURIComponent(password);
  const lines = ["#EXTM3U"];
  for (const kind of ["live", "movie", "series"]) {
    for (const item of CATALOGUE.order[kind]) {
      const name = item.name.replaceAll('"', "'");
      lines.push(plus
        ? `#EXTINF:-1 tvg-id="${item.guideId || ""}" tvg-name="${name}" tvg-logo="${item.logo}" group-title="${item.category.replaceAll('"', "'")}",${item.name}`
        : `#EXTINF:-1,${item.name}`);
      lines.push(kind === "live" ? `${base}/live/${u}/${p}/${item.id}.m3u8` : `${base}/${kind}/${u}/${p}/${item.id}.mp4`);
    }
  }
  return lines.join("\n") + "\n";
}

function xmltv() {
  const now = new Date();
  const guided = CATALOGUE.order.live.filter((item) => item.guideId);
  const out = ['<?xml version="1.0" encoding="UTF-8"?>', '<tv generator-info-name="motiontv-test-panel">'];
  for (const item of guided) out.push(`  <channel id="${xml(item.guideId)}"><display-name>${xml(item.name)}</display-name></channel>`);
  for (const item of guided) {
    for (const [start, end, title, description] of programmes(item, now)) {
      out.push(`  <programme start="${xmltvTime(start)}" stop="${xmltvTime(end)}" channel="${xml(item.guideId)}">` +
        `<title lang="en">${xml(title)}</title><desc lang="en">${xml(description)}</desc></programme>`);
    }
  }
  out.push("</tv>");
  return out.join("\n") + "\n";
}

// ---- small helpers ----

function json(value) {
  return new Response(JSON.stringify(value), {
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
  });
}

function text(body, status = 200) {
  return new Response(body + "\n", { status, headers: { "Content-Type": "text/plain; charset=utf-8", "Cache-Control": "no-store" } });
}

function base64(s) {
  return btoa(String.fromCharCode(...new TextEncoder().encode(s)));
}

function xml(s) {
  return s.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");
}

const pad = (n) => String(n).padStart(2, "0");

/** "2026-12-02 18:00:00", as panels write a time (UTC). */
function panelTime(t) {
  return `${t.getUTCFullYear()}-${pad(t.getUTCMonth() + 1)}-${pad(t.getUTCDate())} ${pad(t.getUTCHours())}:${pad(t.getUTCMinutes())}:${pad(t.getUTCSeconds())}`;
}

function xmltvTime(t) {
  return panelTime(t).replace(/[-: ]/g, "") + " +0000";
}

function durationText(seconds) {
  return `${pad(Math.floor(seconds / 3600))}:${pad(Math.floor((seconds % 3600) / 60))}:${pad(seconds % 60)}`;
}
