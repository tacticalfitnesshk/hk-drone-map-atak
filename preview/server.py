#!/usr/bin/env python3
"""
Local MacBook Browser Preview server for the HK Drone Map ATAK plugin.
Serves the interactive Leaflet tactical UI, shared Android plugin assets,
and CORS-free live proxies for CAD eSUA RFZ, CAD Paragliding WFS, and HKO SRS.

Usage:
    python3 preview/server.py [port]   # defaults to 8765
"""

import datetime
import json
import mimetypes
import os
import pathlib
import sys
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PREVIEW_DIR = pathlib.Path(__file__).resolve().parent
PLUGIN_ROOT = PREVIEW_DIR.parent
ASSETS_DIR = PLUGIN_ROOT / "app" / "src" / "main" / "assets"

RFZ_CACHE = {}
PG_CACHE = {"data": None}
SRS_CACHE = {}


def hkt_today_str():
    hkt = datetime.timezone(datetime.timedelta(hours=8))
    return datetime.datetime.now(hkt).strftime("%Y-%m-%d")


def dp_simplify(points, tol_deg=0.00014):
    if len(points) <= 4:
        return points
    keep = [False] * len(points)
    keep[0] = True
    keep[-1] = True
    stack = [(0, len(points) - 1)]
    tol_sq = tol_deg * tol_deg
    while stack:
        start, end = stack.pop()
        if end - start <= 1:
            continue
        x1, y1 = points[start]
        x2, y2 = points[end]
        dx = x2 - x1
        dy = y2 - y1
        seg_len_sq = dx * dx + dy * dy
        max_dist_sq = -1.0
        idx = -1
        for i in range(start + 1, end):
            px, py = points[i]
            if seg_len_sq == 0.0:
                dist_sq = (px - x1) ** 2 + (py - y1) ** 2
            else:
                t = max(0.0, min(1.0, ((px - x1) * dx + (py - y1) * dy) / seg_len_sq))
                dist_sq = (px - (x1 + t * dx)) ** 2 + (py - (y1 + t * dy)) ** 2
            if dist_sq > max_dist_sq:
                max_dist_sq = dist_sq
                idx = i
        if max_dist_sq > tol_sq and idx != -1:
            keep[idx] = True
            stack.append((start, idx))
            stack.append((idx, end))
    return [pt for pt, k in zip(points, keep) if k]


def fetch_rfz_payload(date_str, force=False):
    if not force and date_str in RFZ_CACHE:
        return RFZ_CACHE[date_str]
    try:
        body = urllib.parse.urlencode({"date": date_str}).encode("utf-8")
        req = urllib.request.Request(
            "https://esua.cad.gov.hk/web/droneMap/getData",
            data=body,
            headers={
                "Accept": "application/json",
                "Content-Type": "application/x-www-form-urlencoded; charset=UTF-8",
                "User-Agent": "HKDroneMapPreview/1.0",
            },
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=25) as resp:
            raw = json.loads(resp.read().decode("utf-8"))
        feats = []
        for item in raw.get("data", {}).get("rfzFeatures", []):
            obj = json.loads(item) if isinstance(item, str) else item
            if obj.get("type") == "FeatureCollection" and obj.get("features"):
                obj = obj["features"][0]
            geom = obj.get("geometry") or {}
            if geom.get("type") != "Polygon":
                continue
            rings = geom.get("coordinates") or []
            if not rings or len(rings[0]) < 3:
                continue
            ring = [(round(p[0], 6), round(p[1], 6)) for p in rings[0]]
            if len(ring) > 3 and ring[0] == ring[-1]:
                ring = ring[:-1]
            if len(ring) > 80:
                s = dp_simplify(ring, 0.00014)
                if len(s) >= 3:
                    ring = s
            props = obj.get("properties") or {}
            feats.append({
                "type": "Feature",
                "properties": {
                    "name": props.get("name", "CAD RFZ"),
                    "effectiveDateTime": props.get("effectiveDateTime", ""),
                    "description": props.get("description", ""),
                    "description2": props.get("description2", "Civil Aviation Department (CAD)"),
                },
                "geometry": {
                    "type": "Polygon",
                    "coordinates": [[[lon, lat] for lon, lat in ring]],
                },
            })
        payload = {
            "source": "live",
            "date": date_str,
            "data": {"rfzFeatures": feats},
        }
        RFZ_CACHE[date_str] = payload
        return payload
    except Exception as exc:
        seed = json.loads((ASSETS_DIR / "cad_rfz_seed.json").read_text(encoding="utf-8"))
        seed["source"] = "seed"
        seed["date"] = seed.get("seedDate", date_str)
        seed["fallbackReason"] = str(exc)
        return seed


def fetch_paragliding_payload(force=False):
    if not force and PG_CACHE["data"] is not None:
        return PG_CACHE["data"]
    url = (
        "https://portal.csdi.gov.hk/server/services/common/"
        "cad_rcd_1697012233561_39672/MapServer/WFSServer"
        "?service=WFS&version=2.0.0&request=GetFeature"
        "&typeNames=csdi:geotagging&outputFormat=GEOJSON"
    )
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "HKDroneMapPreview/1.0"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        data["source"] = "live"
        PG_CACHE["data"] = data
        return data
    except Exception as exc:
        seed = json.loads((ASSETS_DIR / "cad_paragliding_seed.json").read_text(encoding="utf-8"))
        seed["source"] = "seed"
        seed["fallbackReason"] = str(exc)
        return seed


def fetch_hko_srs(date_str, force=False):
    if not force and date_str in SRS_CACHE:
        return SRS_CACHE[date_str]
    try:
        y, m, d = date_str.split("-")
        url = (
            "https://data.weather.gov.hk/weatherAPI/opendata/opendata.php"
            f"?dataType=SRS&rformat=json&year={int(y)}&month={int(m)}&day={int(d)}"
        )
        req = urllib.request.Request(url, headers={"User-Agent": "HKDroneMapPreview/1.0"})
        with urllib.request.urlopen(req, timeout=15) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        data["source"] = "live"
        SRS_CACHE[date_str] = data
        return data
    except Exception as exc:
        return {
            "source": "fallback",
            "fields": ["YYYY-MM-DD", "RISE", "TRAN.", "SET"],
            "data": [[date_str, "06:54", "12:17", "17:41"]],
            "fallbackReason": str(exc),
        }


def fetch_adsb_hk_30nm(api_key=""):
    key = (api_key or os.environ.get("AIRPLANES_LIVE_API_KEY") or "").strip()
    # 1. Primary: airplanes.live (30 nm around Hong Kong)
    try:
        headers = {"Accept": "application/json", "User-Agent": "HKDroneMapPreview/1.0"}
        if key:
            headers["X-API-Key"] = key
        req = urllib.request.Request(
            "https://api.airplanes.live/v2/point/22.3193/114.1694/30",
            headers=headers,
        )
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        return {
            "source": "airplanes.live",
            "radiusNm": 30,
            "ac": data.get("ac", []),
        }
    except Exception:
        pass

    # 2. Fallback: adsb.lol (compatible readsb v2 30 nm endpoint, no API key required)
    try:
        req = urllib.request.Request(
            "https://api.adsb.lol/v2/point/22.3193/114.1694/30",
            headers={"Accept": "application/json", "User-Agent": "HKDroneMapPreview/1.0"},
        )
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        return {
            "source": "adsb.lol (set airplanes.live key)" if not key else "adsb.lol fallback",
            "radiusNm": 30,
            "ac": data.get("ac", []),
        }
    except Exception:
        pass

    # 3. Secondary fallback: opendata.adsb.fi
    try:
        req = urllib.request.Request(
            "https://opendata.adsb.fi/api/v2/lat/22.3193/lon/114.1694/dist/30",
            headers={"Accept": "application/json", "User-Agent": "HKDroneMapPreview/1.0"},
        )
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        return {
            "source": "adsb.fi fallback",
            "radiusNm": 30,
            "ac": data.get("aircraft", data.get("ac", [])),
        }
    except Exception as exc:
        return {"source": "offline", "radiusNm": 30, "ac": [], "error": str(exc)}


class PreviewHandler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        sys.stdout.write(f"[preview] {self.address_string()} - {format % args}\n")
        sys.stdout.flush()

    def send_json(self, obj, status=200):
        raw = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)

    def send_file(self, path: pathlib.Path):
        if not path.is_file():
            self.send_error(404, "Not found")
            return
        data = path.read_bytes()
        ctype, _ = mimetypes.guess_type(str(path))
        if path.suffix == ".kml":
            ctype = "application/vnd.google-earth.kml+xml; charset=utf-8"
        elif path.suffix == ".json":
            ctype = "application/json; charset=utf-8"
        elif not ctype:
            ctype = "application/octet-stream"
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        qs = urllib.parse.parse_qs(parsed.query)
        force = qs.get("force", ["0"])[0] == "1"

        if path == "/api/rfz":
            date_str = qs.get("date", [hkt_today_str()])[0]
            self.send_json(fetch_rfz_payload(date_str, force=force))
            return
        if path == "/api/paragliding":
            self.send_json(fetch_paragliding_payload(force=force))
            return
        if path == "/api/srs":
            date_str = qs.get("date", [hkt_today_str()])[0]
            self.send_json(fetch_hko_srs(date_str, force=force))
            return
        if path == "/api/adsb":
            key = self.headers.get("X-API-Key") or qs.get("apiKey", [""])[0]
            self.send_json(fetch_adsb_hk_30nm(api_key=key))
            return
        if path.startswith("/assets/"):
            rel = path[len("/assets/"):]
            if ".." in rel or "/" in rel:
                self.send_error(403, "Forbidden")
                return
            self.send_file(ASSETS_DIR / rel)
            return

        if path == "/" or path == "":
            self.send_file(PREVIEW_DIR / "index.html")
            return

        rel = path.lstrip("/")
        if ".." in rel:
            self.send_error(403, "Forbidden")
            return
        self.send_file(PREVIEW_DIR / rel)


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    server = ThreadingHTTPServer(("127.0.0.1", port), PreviewHandler)
    print(f"HK Drone Map Browser Preview running at http://127.0.0.1:{port}", flush=True)
    print(f"Sharing ATAK plugin assets from {ASSETS_DIR}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down preview server.")


if __name__ == "__main__":
    main()
