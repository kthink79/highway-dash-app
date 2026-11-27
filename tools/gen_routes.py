#!/usr/bin/env python3
"""Generate the offline fallback route database (real Korean road geometry) for Highway Dash.

For every preset segment we ask the public OSRM server for up to 3 alternative driving
routes and additionally build a detour variant via an offset waypoint. Each polyline is
simplified (Douglas-Peucker) and written as a compact "lon,lat;lon,lat" string into a Kotlin
source file so the game always has three courses even with no network.
"""
import json, math, sys, time, urllib.parse, urllib.request

UA = {"User-Agent": "HighwayDash/0.1 (route-exporter; contact: kthink79@gmail.com)"}

SEGMENTS = [
    # id, fromName, toName, from(lat,lon), to(lat,lon)
    ("gangnam-pangyo", "강남역", "판교", (37.4979, 127.0276), (37.3948, 127.1112)),
    ("pangyo-suwon", "판교", "수원역", (37.3948, 127.1112), (37.2657, 127.0002)),
    ("jamsil-misa", "잠실", "하남 미사", (37.5133, 127.1001), (37.5635, 127.1917)),
    ("songdo-siheung", "송도", "시흥", (37.3825, 126.6564), (37.3800, 126.8030)),
    ("cheonan-onyang", "천안역", "온양온천", (36.8100, 127.1490), (36.7800, 127.0030)),
    ("daejeon-sejong", "대전시청", "세종청사", (36.3504, 127.3845), (36.5000, 127.2600)),
    ("seomyeon-gimhae", "부산 서면", "김해공항", (35.1579, 129.0599), (35.1709, 128.9382)),
    ("dongseongno-gyeongsan", "대구 동성로", "경산", (35.8693, 128.5950), (35.8250, 128.7415)),
    ("gwangju-damyang", "광주시청", "담양", (35.1601, 126.8514), (35.3214, 126.9881)),
    ("seoulstation-gwangmyeong", "서울역", "광명역", (37.5563, 126.9723), (37.4164, 126.8846)),
    ("suwon-osan", "수원역", "오산", (37.2657, 127.0002), (37.1498, 127.0696)),
    ("bucheon-gimpo", "부천", "김포공항", (37.5035, 126.7660), (37.5583, 126.7906)),
]


def http_json(url, timeout=30):
    for attempt in range(3):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return json.load(r)
        except Exception as e:  # noqa: BLE001
            if attempt == 2:
                print("  !! failed:", e, url[:90], file=sys.stderr)
                return None
            time.sleep(1.5)
    return None


def route(points, alternatives=False):
    coords = [p for p in points]
    q = ";".join(f"{lon:.6f},{lat:.6f}" for lat, lon in coords)
    url = (f"https://router.project-osrm.org/route/v1/driving/{q}"
           f"?alternatives={'true' if alternatives else 'false'}"
           f"&geometries=geojson&overview=full&steps=false&annotations=speed,distance")
    d = http_json(url)
    if not d or d.get("code") != "Ok":
        return []
    return d.get("routes", [])


def perp_offset(a, b, pt, km):
    """Point `km` kilometres to the left of the a->b line at `pt` (approx local tangent)."""
    lat0 = math.radians(pt[0])
    # deg per km
    dlat = km / 111.32
    dlon = km / (111.32 * math.cos(lat0))
    dx = (b[1] - a[1]) * math.cos(lat0)
    dy = (b[0] - a[0])
    n = math.hypot(dx, dy) or 1.0
    nx, ny = -dy / n, dx / n
    return (pt[0] + ny * dlat, pt[1] + nx * dlon)


def simp(pts, tol):
    """Douglas-Peucker on (lon,lat) with tolerance in degrees (~metres/111320)."""
    if len(pts) < 3:
        return pts
    a, b = pts[0], pts[-1]
    maxd, idx = -1.0, 0
    for i in range(1, len(pts) - 1):
        d = _seg_dist(pts[i], a, b)
        if d > maxd:
            maxd, idx = d, i
    if maxd > tol:
        left = simp(pts[:idx + 1], tol)
        right = simp(pts[idx:], tol)
        return left[:-1] + right
    return [a, b]


def _seg_dist(p, a, b):
    x0, y0 = a
    x1, y1 = b
    x, y = p
    dx, dy = x1 - x0, y1 - y0
    if dx == 0 and dy == 0:
        return math.hypot(x - x0, y - y0)
    t = ((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy)
    t = max(0.0, min(1.0, t))
    return math.hypot(x - (x0 + t * dx), y - (y0 + t * dy))


def to_meters(pts):
    lat0 = math.radians(sum(p[0] for p in pts) / len(pts))
    return [((p[1] - pts[0][1]) * 111320 * math.cos(lat0), (p[0] - pts[0][0]) * 110540) for p in pts]


def path_len(pts):
    m = to_meters(pts)
    return sum(math.hypot(m[i + 1][0] - m[i][0], m[i + 1][1] - m[i][1]) for i in range(len(m) - 1))


def path_turns_deg(pts):
    """Total absolute heading change in degrees after smoothing (a proxy for twistiness)."""
    m = to_meters(pts)
    # resample every 8 m, then moving-average over +-40 m to remove GPS jitter / zebra noise
    cum = [0.0]
    for i in range(1, len(m)):
        cum.append(cum[-1] + math.hypot(m[i][0] - m[i - 1][0], m[i][1] - m[i - 1][1]))
    step = 8.0
    n = max(2, int(cum[-1] / step) + 1)
    rs = []
    j = 0
    for k in range(n):
        s = k * step
        while j + 1 < len(cum) - 1 and cum[j + 1] < s:
            j += 1
        seg = cum[j + 1] - cum[j]
        t = 0.0 if seg <= 0 else (s - cum[j]) / seg
        t = max(0.0, min(1.0, t))
        rs.append((m[j][0] + (m[j + 1][0] - m[j][0]) * t, m[j][1] + (m[j + 1][1] - m[j][1]) * t))
    w = 5  # +-5 samples = +-40 m
    sm = []
    for i in range(len(rs)):
        a, b = max(0, i - w), min(len(rs), i + w + 1)
        sm.append((sum(p[0] for p in rs[a:b]) / (b - a), sum(p[1] for p in rs[a:b]) / (b - a)))
    m = sm
    total = 0.0
    prev = None
    for i in range(1, len(m)):
        dx, dy = m[i][0] - m[i - 1][0], m[i][1] - m[i - 1][1]
        if math.hypot(dx, dy) < 1e-6:
            continue
        h = math.atan2(dx, dy)
        if prev is not None:
            d = (h - prev + math.pi) % (2 * math.pi) - math.pi
            total += abs(d)
        prev = h
    return math.degrees(total)


def main():
    out = []
    for sid, fname, tname, a, b in SEGMENTS:
        print("==", sid, fname, "->", tname)
        routes = route([a, b], alternatives=True)
        variants = []
        if routes:
            variants.append(("코스 1", routes[0]))
            if len(routes) > 1:
                variants.append(("코스 2", routes[1]))
        # detour candidates via offset waypoints; prefer ~1.3x length and a drivable turn density
        base_dist = routes[0]["distance"] if routes else 1.0
        cands = []
        for side in (1, -1):
            for km in (1.5, 2.5, 4.0, 6.0):
                geom = routes[0]["geometry"]["coordinates"] if routes else []
                mid = (geom[len(geom) // 2][1], geom[len(geom) // 2][0]) if geom else (
                    (a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
                w = perp_offset(a, b, mid, km * side)
                r = route([a, w, b])
                if not r:
                    continue
                p = r[0]
                if p["distance"] <= base_dist * 1.06:
                    continue
                turns = path_turns_deg([(c[1], c[0]) for c in p["geometry"]["coordinates"]])
                cands.append((abs(p["distance"] / base_dist - 1.3), turns / max(1.0, p["distance"] / 1000), p, side, km))
                break   # one detour per side is enough
        cands.sort(key=lambda d: d[0])
        for limit in (120, 170, 999):
            for score, tr, p, side, km in cands:
                if len(variants) >= 3:
                    break
                if tr > limit or any(abs(p["distance"] - v[1]["distance"]) < 50 for v in variants):
                    continue
                print(f"   detour side={side} km={km} {p['distance']/1000:.1f}km turns/km={tr:.0f}")
                variants.append(("detour", p))
            if len(variants) >= 3:
                break
        variants.sort(key=lambda v: v[1]["distance"])
        variants = variants[:3]
        entries = []
        for idx, (label, r) in enumerate(variants):
            coords = [(c[1], c[0]) for c in r["geometry"]["coordinates"]]
            simplified = simp(coords, 0.00022)  # ~25 m
            # always keep start/real end exact
            simplified[0] = coords[0]
            simplified[-1] = coords[-1]
            dist = path_len(simplified)
            turns = path_turns_deg(simplified)
            enc = ";".join(f"{lon:.5f},{lat:.5f}" for lat, lon in simplified)
            # 이동 속도 어노테이션(거리 가중 평균)으로 도로 등급/차선 수를 추정한다.
            mean_speed = 0.0
            try:
                ann = r["legs"][0]["annotation"]
                sp = ann.get("speed") or []
                ds = ann.get("distance") or []
                if sp and ds and len(sp) == len(ds):
                    tot = sum(ds)
                    if tot > 0:
                        mean_speed = sum(a * b for a, b in zip(sp, ds)) / tot * 3.6
            except Exception:
                mean_speed = 0.0
            entries.append({
                "label": f"코스 {idx + 1}",
                "meanSpeedKmh": round(mean_speed, 1),
                "distance": round(dist, 1),
                "duration": round(r["duration"], 1),
                "points": simplified,
                "turns": round(turns, 1),
                "encoded": enc,
            })
            print(f"   {label}: {dist/1000:.1f}km {r['duration']/60:.0f}min pts={len(simplified)} turns={turns:.0f}deg")
        out.append({"id": sid, "from": fname, "to": tname, "paths": entries})
        time.sleep(1.0)
    with open("/workspace/highway-dash-app/tools/routes.json", "w") as f:
        json.dump(out, f)
    print("segments:", len(out), "paths:", sum(len(s["paths"]) for s in out))


if __name__ == "__main__":
    main()
