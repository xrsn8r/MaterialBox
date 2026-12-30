#!/usr/bin/env python3
"""A made-up Stremio addon that behaves as badly as real ones do: titles and episodes listed twice, missing facts, rows that
change size every time, slow answers and refusals. For scripts/try-app.py; run alone it serves on port 8899."""
import json, os, random, re, sys, time, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

NAMES = "Saltwind,Night Ferry,The Long Tide,Harbour Lights,Paper Boats,Low Water,Gull Island,Marram,A Quiet Pier,Driftwood Kings,Fog Signal,Undertow".split(",")
KINDS = ["anime", "series", "movie"]
VIDEO = os.environ.get("MESSY_VIDEO", "video.mp4")
rnd = random.Random(7)
calm = False  # no refusals while the walk adds the addon

def title(n, kind):
    t = {"id": f"tt{kind[0]}{n}", "type": kind, "name": NAMES[n % len(NAMES)] + (f" {n}" if n >= len(NAMES) else "")}
    if n % 5: t["poster"] = f"http://10.0.2.2:8899/p/{n}.svg"
    if n % 3: t["background"] = f"http://10.0.2.2:8899/b/{n}.svg"
    if n % 4: t["genres"] = ["Drama", "Mystery", "Drama"][: n % 4]
    if n % 2: t.update(description="The boats come in at dawn. " * (n % 7), releaseInfo="2024–", imdbRating="7.9")
    return t

class Addon(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def send(self, body, kind="application/json", code=200, more={}):
        body = body if isinstance(body, bytes) else (body if isinstance(body, str) else json.dumps(body)).encode()
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body)))
        for k, v in more.items(): self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD": self.wfile.write(body)
    def do_HEAD(self): self.do_GET()
    def do_GET(self):
        try: self.answer(urllib.parse.unquote(self.path))
        except (BrokenPipeError, ConnectionResetError): pass
    def answer(self, at):
        if at.startswith("/manifest"):
            cat = lambda k, i, name, *extra: {"type": k, "id": i, "name": name, "extra": [{"name": e, **({"options": ["Drama", "Mystery", "None", "2024"]} if e == "genre" else {})} for e in extra]}
            cats = [cat("anime", "top", "Popular", "genre"), cat("series", "top", "Popular", "search"), cat("series", "top", "Popular", "search"), cat("movie", "new", "New", "genre", "search"),
                    cat("anime", "season", "This season", "search"), cat("movie", "empty", "Nothing"), cat("series", "broken", "Broken")]
            return self.send({"id": "messy", "name": "Messy", "version": "1.0.0", "types": KINDS, "resources": ["catalog", "meta", "stream", "subtitles"], "catalogs": cats})
        if m := re.match(r"/catalog/(\w+)/(\w+)", at):
            if not calm: time.sleep(rnd.choice([0, 0, .1, .6, 2]))
            if m[2] == "broken" or not calm and rnd.random() < .1: return self.send("<html>busy</html>", "text/html", rnd.choice([200, 429, 500]))
            if m[2] == "empty": return self.send({"metas": []})
            some = [title(rnd.randrange(24), m[1]) for _ in range(rnd.choice([1, 2, 5, 12, 30]))]
            return self.send({"metas": some + some[:1] + [{"id": "x", "type": m[1]}, {}] * (not calm and rnd.random() < .2)})
        if m := re.match(r"/meta/(\w+)/tt.(\d+)", at):
            n = int(m[2]); t = title(n, m[1])
            t.update(cast=["Ivy Lane", "Ivy Lane", "Tom Reed"], director=["Ivy Lane"], runtime="24 min", trailers=[{"source": "aaaaaaaaaaa", "type": "Trailer"}] * 2)
            if m[1] != "movie":
                eps = [{"id": f"{t['id']}:{s}:{e}", "season": s, "episode": e, "title": f"Episode {e}" if e % 3 else None, "released": "2024-01-01T00:00:00Z"} for s in range(0 if n % 2 else 1, 1 + n % 4) for e in range(1, rnd.choice([1, 4, 13, 60]) + 1)]
                t["videos"] = eps + eps[:2]
            return self.send({"meta": t})
        if at.startswith("/stream/"):
            f = lambda name, path: {"name": name, "title": f"{name} S01E01 1.4 GB", "url": f"http://10.0.2.2:8899/{path}"}
            return self.send({"streams": [f("Messy 1080p", "video.mp4"), f("Messy 1080p", "video.mp4"), f("Messy 720p", "video.mp4?b"), f("Messy 480p", "gone.mp4"), {"name": "Torrent", "infoHash": "a" * 40}, {}]})
        if at.startswith("/subtitles/"):
            return self.send({"subtitles": [{"id": i, "lang": "eng", "url": "http://10.0.2.2:8899/s.srt"} for i in "11"]})
        if at.startswith("/s.srt"): return self.send("1\n00:00:01,000 --> 00:00:09,000\nThe tide is out.\n\n", "text/plain")
        if at.startswith(("/p/", "/b/")):
            w, h = (300, 450) if at[1] == "p" else (1280, 720); hue = int(re.search(r"\d+", at)[0]) * 47 % 360
            return self.send(f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}"><rect width="100%" height="100%" fill="hsl({hue},60%,40%)"/></svg>', "image/svg+xml")
        if at.startswith("/video.mp4") and os.path.exists(VIDEO):
            data = open(VIDEO, "rb").read(); r = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "")
            if not r: return self.send(data, "video/mp4", more={"Accept-Ranges": "bytes"})
            a, b = int(r[1]), min(int(r[2] or len(data) - 1), len(data) - 1)
            if a > b: return self.send(b"", "video/mp4", 416, {"Content-Range": f"bytes */{len(data)}"})
            return self.send(data[a : b + 1], "video/mp4", 206, {"Content-Range": f"bytes {a}-{b}/{len(data)}", "Accept-Ranges": "bytes"})
        self.send("no", "text/plain", 404)

def serve(port=8899): return ThreadingHTTPServer(("0.0.0.0", port), Addon)
if __name__ == "__main__": serve().serve_forever()
