#!/usr/bin/env python3
"""
Fetch and refresh offline seed assets for HK Drone Map ATAK plugin:
  1. app/src/main/assets/cad_rfz_seed.json          (CAD eSUA daily RFZ polygons, simplified)
  2. app/src/main/assets/cad_paragliding_seed.json  (CAD CSDI WFS Paragliding Activity Areas)
  3. app/src/main/assets/hk_power_grid.json         (OSM HK overhead power lines & electrical towers)
"""

import datetime
import json
import math
import pathlib
import sys
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets"
ASSETS.mkdir(parents=True, exist_ok=True)


def dp_simplify(points, tol_deg=0.00014):
    """Douglas-Peucker polyline simplification in WGS84 degrees (~15m at HK lat)."""
    if len(points) <= 4:
        return points
    # Iterative stack-based Douglas-Peucker to avoid recursion depth issues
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
                proj_x = x1 + t * dx
                proj_y = y1 + t * dy
                dist_sq = (px - proj_x) ** 2 + (py - proj_y) ** 2
            if dist_sq > max_dist_sq:
                max_dist_sq = dist_sq
                idx = i
        if max_dist_sq > tol_sq and idx != -1:
            keep[idx] = True
            stack.append((start, idx))
            stack.append((idx, end))

    return [pt for pt, k in zip(points, keep) if k]


def hkt_today_str():
    hkt = datetime.timezone(datetime.timedelta(hours=8))
    return datetime.datetime.now(hkt).strftime("%Y-%m-%d")


def fetch_cad_rfz():
    today = hkt_today_str()
    url = "https://esua.cad.gov.hk/web/droneMap/getData"
    body = urllib.parse.urlencode({"date": today}).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=body,
        headers={
            "Accept": "application/json",
            "Content-Type": "application/x-www-form-urlencoded; charset=UTF-8",
            "User-Agent": "HKDroneMapATAK/1.0",
        },
        method="POST",
    )
    print(f"[1/3] Fetching CAD eSUA RFZ for {today}...")
    with urllib.request.urlopen(req, timeout=30) as resp:
        raw = json.loads(resp.read().decode("utf-8"))

    rfz_raw = raw.get("data", {}).get("rfzFeatures", [])
    compact_features = []
    total_before = 0
    total_after = 0

    for item in rfz_raw:
        obj = json.loads(item) if isinstance(item, str) else item
        if obj.get("type") == "FeatureCollection" and obj.get("features"):
            obj = obj["features"][0]
        geom = obj.get("geometry") or {}
        if geom.get("type") != "Polygon":
            continue
        rings = geom.get("coordinates") or []
        if not rings or len(rings[0]) < 3:
            continue
        ring = [(round(pt[0], 6), round(pt[1], 6)) for pt in rings[0]]
        total_before += len(ring)
        # Strip duplicate closing vertex before simplification
        if len(ring) > 3 and ring[0] == ring[-1]:
            ring = ring[:-1]
        if len(ring) > 80:
            simplified = dp_simplify(ring, tol_deg=0.00014)
            if len(simplified) >= 3:
                ring = simplified
        total_after += len(ring)
        props = obj.get("properties") or {}
        compact_features.append({
            "type": "Feature",
            "properties": {
                "name": props.get("name", "CAD RFZ"),
                "effectiveDateTime": props.get("effectiveDateTime", ""),
                "description": props.get("description", ""),
                "description2": props.get("description2", "Designated by Director-General of Civil Aviation"),
            },
            "geometry": {
                "type": "Polygon",
                "coordinates": [[[lon, lat] for lon, lat in ring]],
            },
        })

    out = {
        "resultCode": 0,
        "seedDate": today,
        "data": {
            "rfzFeatures": compact_features,
        },
    }
    out_path = ASSETS / "cad_rfz_seed.json"
    out_path.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(
        f"      Saved {len(compact_features)} RFZ zones ({total_before} -> {total_after} vertices, "
        f"{out_path.stat().st_size // 1024} KB) to {out_path}"
    )


def fetch_paragliding():
    url = (
        "https://portal.csdi.gov.hk/server/services/common/"
        "cad_rcd_1697012233561_39672/MapServer/WFSServer"
        "?service=WFS&version=2.0.0&request=GetFeature"
        "&typeNames=csdi:geotagging&outputFormat=GEOJSON"
    )
    print("[2/3] Fetching CAD Paragliding Areas from CSDI WFS...")
    req = urllib.request.Request(url, headers={"User-Agent": "HKDroneMapATAK/1.0"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        data = json.loads(resp.read().decode("utf-8"))

    out_path = ASSETS / "cad_paragliding_seed.json"
    out_path.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(
        f"      Saved {len(data.get('features', []))} paragliding areas "
        f"({out_path.stat().st_size // 1024} KB) to {out_path}"
    )


def overpass_get(query):
    endpoints = [
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
    ]
    last_err = None
    for base in endpoints:
        url = base + "?" + urllib.parse.urlencode({"data": query})
        req = urllib.request.Request(url, headers={"User-Agent": "HKDroneMapATAK/1.0"})
        try:
            with urllib.request.urlopen(req, timeout=45) as resp:
                raw = resp.read().decode("utf-8")
                if raw.lstrip().startswith("{"):
                    return json.loads(raw)
                last_err = RuntimeError(f"Non-JSON from {base}: {raw[:120]}")
        except Exception as e:
            last_err = e
    raise last_err


def fetch_power_grid():
    import time
    print("[3/3] Fetching HK Overhead Cables & Electrical Towers from OSM Overpass...")
    q_combined = (
        '[out:json][timeout:40];'
        '('
        'way["power"="line"](22.15,113.82,22.57,114.45);'
        'way["power"="minor_line"](22.15,113.82,22.57,114.45);'
        'node["power"="tower"](22.15,113.82,22.57,114.45);'
        ');'
        'out body;>;out skel qt;'
    )
    resp = None
    for attempt in range(3):
        try:
            resp = overpass_get(q_combined)
            break
        except Exception as e:
            print(f"      Attempt {attempt + 1} failed ({e}); retrying in 4s...")
            time.sleep(4)
    if resp is None:
        raise RuntimeError("Failed to fetch HK power grid from Overpass")

    node_coords = {}
    towers = []
    seen_towers = set()
    for el in resp.get("elements", []):
        if el.get("type") == "node" and "lat" in el and "lon" in el:
            lat = round(el["lat"], 6)
            lon = round(el["lon"], 6)
            node_coords[el["id"]] = [lat, lon]
            tags = el.get("tags") or {}
            if tags.get("power") == "tower" and el["id"] not in seen_towers:
                seen_towers.add(el["id"])
                towers.append({
                    "id": str(el.get("id", "")),
                    "ref": tags.get("ref") or tags.get("name") or "",
                    "operator": tags.get("operator", ""),
                    "lat": lat,
                    "lon": lon,
                })

    lines = []
    for el in resp.get("elements", []):
        if el.get("type") != "way":
            continue
        tags = el.get("tags") or {}
        if tags.get("location") == "underground":
            continue
        pts = [node_coords[nid] for nid in (el.get("nodes") or []) if nid in node_coords]
        if len(pts) < 2:
            continue
        lines.append({
            "id": str(el.get("id", "")),
            "name": tags.get("name") or tags.get("ref") or "",
            "power": tags.get("power", "line"),
            "voltage": tags.get("voltage", ""),
            "operator": tags.get("operator", ""),
            "cables": tags.get("cables", ""),
            "pts": pts,
        })

    out = {
        "source": "OpenStreetMap (Hong Kong overhead power lines & electrical towers)",
        "fetchedDate": hkt_today_str(),
        "lines": lines,
        "towers": towers,
    }
    out_path = ASSETS / "hk_power_grid.json"
    out_path.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(
        f"      Saved {len(lines)} overhead lines + {len(towers)} electrical towers "
        f"({out_path.stat().st_size // 1024} KB) to {out_path}"
    )


if __name__ == "__main__":
    only = sys.argv[1] if len(sys.argv) > 1 else "all"
    if only in ("all", "rfz"):
        fetch_cad_rfz()
    if only in ("all", "paragliding"):
        fetch_paragliding()
    if only in ("all", "power"):
        fetch_power_grid()
    print("Assets refreshed successfully.")
