"""A stand-in IPTV provider for the player probes (run.sh).

Serves media/ (made by run.sh) only to the right User-Agent and Referer, as a provider that checks them
does (403 otherwise), answers 404 for /live/gone.ts (a removed channel), sends no CORS headers (as most
panels), and logs every request's User-Agent and Referer. Under /open/ the same files are served to
anyone, which separates "can the browser play this format" from "can it send these headers"."""
import http.server, os, sys
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "media")
UA, REF = "FluxTV-Test/1.0", "http://panel.example/"
ROUTES = {"/live/ch1.ts": "ch1-ac3.ts", "/live/ch2.ts": "ch2-mp2.ts"}
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_OPTIONS(self):   # preflight, answered only for the CORS-enabled address
        self.send_response(204)
        if self.path.startswith("/cors/echo"):
            self.send_header("Access-Control-Allow-Origin", "*"); self.send_header("Access-Control-Allow-Headers", "*")
        self.end_headers()
    def do_GET(self):
        ua, ref = self.headers.get("User-Agent", ""), self.headers.get("Referer", "")
        if self.path.startswith("/cors/echo"):   # the one CORS-enabled address: says which UA/Referer arrived
            body = f'{{"userAgent": "{ua}", "referer": "{ref}"}}'.encode()
            self.send_response(200); self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(body)))
            self.end_headers(); self.wfile.write(body); return
        open_route = self.path.startswith("/open/")
        if open_route: self.path = self.path[len("/open"):]
        name = ROUTES.get(self.path) or (self.path[len("/hls/"):] and "hls/" + self.path[len("/hls/"):] if self.path.startswith("/hls/") else None)
        ok = open_route or (ua == UA and ref == REF)
        status = 404 if self.path == "/live/gone.ts" or not name or not os.path.exists(os.path.join(ROOT, name)) else (200 if ok else 403)
        print(f"{status} {('/open' if open_route else '') + self.path:27s} UA={ua!r:28} Referer={ref!r}", flush=True)
        if status != 200: self.send_response(status); self.end_headers(); return
        data = open(os.path.join(ROOT, name), "rb").read()
        self.send_response(200)
        self.send_header("Content-Type", "application/vnd.apple.mpegurl" if name.endswith(".m3u8") else "video/mp2t")
        self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
http.server.ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
