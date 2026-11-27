#!/usr/bin/env python3
"""Race frame preview renderer.

Reimplements exactly the geometry pipeline and camera projection used by the Android app
(TrackBuilder + RaceRenderer) so the look can be checked without launching an emulator.
Outputs a PNG to tools/preview_*.png.
"""
import json, math, sys
from PIL import Image, ImageDraw, ImageFont

W, H = 900, 1800  # 2x a 450x900 dp viewport

STEP = 3.0
SMOOTH_PASSES = 10
SMOOTH_RADIUS = 30
MIN_RADIUS = 90.0
RELAX_ITERS = 140
MAX_CURVATURE = 1.0 / 55.0


def resample(pts, step):
    cum = [0.0]
    for i in range(1, len(pts)):
        cum.append(cum[-1] + math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]))
    total = cum[-1]
    n = int(total / step) + 1
    out = []
    j = 0
    for k in range(n):
        s = k * step
        while j + 2 < len(pts) and cum[j + 1] < s:
            j += 1
        seg = cum[j + 1] - cum[j]
        t = 0.0 if seg <= 1e-9 else max(0.0, min(1.0, (s - cum[j]) / seg))
        out.append((pts[j][0] + (pts[j + 1][0] - pts[j][0]) * t,
                    pts[j][1] + (pts[j + 1][1] - pts[j][1]) * t))
    out.append(pts[-1])
    return out


def cut_loops(path):
    if len(path) < 80:
        return path
    path = list(path)
    cells = {}
    grid = 15.0

    def key(p):
        return (int(p[0] // grid), int(p[1] // grid))

    for idx, p in enumerate(path):
        cells.setdefault(key(p), []).append(idx)
    i = 1
    cuts = 0
    while i < len(path) and cuts < 40:
        if i < 45:
            i += 1
            continue
        p = path[i]
        gx, gy = key(p)
        cands = []
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                cands.extend(cells.get((gx + dx, gy + dy), []))
        cut_at = -1
        for j in cands:
            if j >= i - 45:
                continue
            if math.hypot(path[j][0] - p[0], path[j][1] - p[1]) > 12.0:
                continue
            h_now = math.atan2(path[i][0] - path[i - 2][0], path[i][1] - path[i - 2][1])
            jj = min(len(path) - 1, j + 1)
            h_then = math.atan2(path[jj][0] - path[max(0, j - 1)][0], path[jj][1] - path[max(0, j - 1)][1])
            d = abs((h_now - h_then + math.pi) % (2 * math.pi) - math.pi)
            if d > math.radians(130):
                cut_at = j
                break
        if cut_at >= 0:
            del path[cut_at + 1:i]
            cuts += 1
            cells = {}
            for idx, q in enumerate(path):
                cells.setdefault(key(q), []).append(idx)
            i = cut_at + 1
            continue
        i += 1
    return path


def box_smooth(pts, radius):
    n = len(pts)
    if n < radius * 2 + 2:
        return pts
    cx = [0.0]
    cy = [0.0]
    for x, y in pts:
        cx.append(cx[-1] + x)
        cy.append(cy[-1] + y)
    out = []
    for i in range(n):
        a = max(0, i - radius)
        b = min(n, i + radius + 1)
        out.append(((cx[b] - cx[a]) / (b - a), (cy[b] - cy[a]) / (b - a)))
    return out


def curvature_of(pts, w=6):
    n = len(pts)
    h = [0.0] * n
    for i in range(1, n):
        h[i] = math.atan2(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1])
    h[0] = h[1]
    for i in range(1, n):
        d = h[i] - h[i - 1]
        while d > math.pi:
            d -= 2 * math.pi
        while d < -math.pi:
            d += 2 * math.pi
        h[i] = h[i - 1] + d
    k = [0.0] * n
    for i in range(n):
        a = max(0, i - w)
        b = min(n - 1, i + w)
        if b - a >= 2:
            k[i] = (h[b] - h[a]) / ((b - a) * STEP)
    return k, h


def relax(pts, min_radius, iters):
    p = list(pts)
    n = len(p)
    limit = 1.0 / min_radius
    for _ in range(iters):
        k, _ = curvature_of(p)
        moved = 0
        newp = list(p)
        for i in range(8, n - 8):
            if abs(k[i]) > limit:
                newp[i] = ((p[i - 2][0] + p[i + 2][0]) / 2.0, (p[i - 2][1] + p[i + 2][1]) / 2.0)
                moved += 1
        p = newp
        if moved == 0:
            break
    return p


def build_track(encoded):
    pts = [(float(c.split(',')[1]), float(c.split(',')[0])) for c in encoded.split(';')]
    lat0 = math.radians(sum(p[0] for p in pts) / len(pts))
    m = [((p[1] - pts[0][1]) * 111320 * math.cos(lat0), (p[0] - pts[0][0]) * 110540) for p in pts]
    path = resample(m, STEP)
    path = cut_loops(path)
    path = resample(path, STEP)
    for _ in range(SMOOTH_PASSES):
        path = box_smooth(path, SMOOTH_RADIUS)
    path = relax(path, MIN_RADIUS, RELAX_ITERS)
    k, h = curvature_of(path)
    s = [0.0]
    for i in range(1, len(path)):
        s.append(s[-1] + math.hypot(path[i][0] - path[i - 1][0], path[i][1] - path[i - 1][1]))
    k = [max(-MAX_CURVATURE, min(MAX_CURVATURE, v)) for v in k]
    return path, s, h, k


def road_class(mean):
    if mean >= 70:
        return "고속도로", 4, 3.6
    if mean >= 56:
        return "자동차전용도로", 3, 3.5
    if mean >= 40:
        return "국도·지방도", 2, 3.4
    return "도심 간선도로", 2, 3.1


class Cam:
    def __init__(self, w, h, road_w):
        self.w, self.h = w, h
        self.horizon = h * 0.215
        self.playerY = h * 0.735
        self.back = 22.0
        self.a = (self.playerY - self.horizon) * self.back
        self.focal = (w * 0.94) * self.back / road_w

    def sx(self, lat, z):
        return self.w / 2 + lat * self.focal / z

    def gy(self, z):
        return self.horizon + self.a / z

    def scale(self, z):
        return self.focal / z


def draw_frame(course_index, progress=0.28, out="preview.png", weather="clear"):
    data = json.load(open('/workspace/highway-dash-app/tools/routes.json'))
    seg = data[0]
    p = seg['paths'][min(course_index, len(seg['paths']) - 1)]
    path, s, h, k = build_track(p['encoded'])
    road_label, lanes, lane_w = road_class(p['meanSpeedKmh'])
    width = lanes * lane_w
    total = s[-1]
    player_s = total * progress
    idx = int(player_s / STEP)
    px, py = path[idx]
    ph = h[idx]
    pl = 0.0

    fx, fy = math.sin(ph), math.cos(ph)
    rx, ry = math.cos(ph), -math.sin(ph)

    def rel(ss):
        i = max(0, min(len(path) - 1, int(ss / STEP)))
        qx, qy = path[i]
        dx, dy = qx - px, qy - py
        ahead = dx * fx + dy * fy
        lat = dx * rx + dy * ry
        return lat - pl, ahead + 22.0

    img = Image.new('RGB', (W, H), (7, 11, 20))
    d = ImageDraw.Draw(img, 'RGBA')
    cam = Cam(W, H, width)

    def vgrad(y0, y1, c0, c1):
        for y in range(int(y0), int(y1)):
            t = (y - y0) / max(1.0, (y1 - y0))
            col = tuple(int(c0[i] + (c1[i] - c0[i]) * t) for i in range(3))
            d.line([(0, y), (W, y)], fill=col)

    vgrad(0, cam.horizon + 20, (58, 104, 158), (176, 205, 228))
    vgrad(cam.horizon, H, (150, 176, 156), (52, 88, 54))

    # samples
    samples = []
    ss = player_s - 70
    while ss < player_s + 700:
        lat, z = rel(ss)
        if z > 2.5:
            samples.append((lat, z, ss))
        if ss > player_s + 20:
            i2 = min(len(path) - 1, int(ss / STEP))
            dot = math.sin(h[i2]) * math.sin(ph) + math.cos(h[i2]) * math.cos(ph)
            if dot < 0.25:
                break
        rel_d = ss - player_s
        ss += 2.2 if rel_d < 90 else (5.0 if rel_d < 220 else (9.0 if rel_d < 400 else 16.0))

    half = width / 2

    def quad(p1, p2, p3, p4, fill):
        d.polygon([p1, p2, p3, p4], fill=fill)

    for i in range(len(samples) - 2, -1, -1):
        a, b = samples[i], samples[i + 1]
        quad((cam.sx(a[0] - half - 1.3, a[1]), cam.gy(a[1])),
             (cam.sx(a[0] + half + 1.3, a[1]), cam.gy(a[1])),
             (cam.sx(b[0] + half + 1.3, b[1]), cam.gy(b[1])),
             (cam.sx(b[0] - half - 1.3, b[1]), cam.gy(b[1])), (74, 80, 92))
    for i in range(len(samples) - 2, -1, -1):
        a, b = samples[i], samples[i + 1]
        quad((cam.sx(a[0] - half, a[1]), cam.gy(a[1])),
             (cam.sx(a[0] + half, a[1]), cam.gy(a[1])),
             (cam.sx(b[0] + half, b[1]), cam.gy(b[1])),
             (cam.sx(b[0] - half, b[1]), cam.gy(b[1])), (58, 63, 73))

    edge = 0.2
    for i in range(len(samples) - 1):
        a, b = samples[i], samples[i + 1]
        for sgn in (-1, 1):
            quad((cam.sx(a[0] + sgn * half - edge, a[1]), cam.gy(a[1])),
                 (cam.sx(a[0] + sgn * half + edge, a[1]), cam.gy(a[1])),
                 (cam.sx(b[0] + sgn * half + edge, b[1]), cam.gy(b[1])),
                 (cam.sx(b[0] + sgn * half - edge, b[1]), cam.gy(b[1])), (248, 248, 245))

    for lane in range(1, lanes):
        off = -half + lane_w * lane
        for i in range(len(samples) - 1):
            a, b = samples[i], samples[i + 1]
            sm = (a[2] + b[2]) / 2
            if ((sm % 12.0) + 12.0) % 12.0 > 7.0:
                continue
            quad((cam.sx(a[0] + off - 0.085, a[1]), cam.gy(a[1])),
                 (cam.sx(a[0] + off + 0.085, a[1]), cam.gy(a[1])),
                 (cam.sx(b[0] + off + 0.085, b[1]), cam.gy(b[1])),
                 (cam.sx(b[0] + off - 0.085, b[1]), cam.gy(b[1])), (244, 244, 245))

    if lanes >= 3:
        for i in range(len(samples) - 1):
            a, b = samples[i], samples[i + 1]
            quad((cam.sx(a[0] - half - 0.5, a[1]), cam.gy(a[1])),
                 (cam.sx(a[0] - half, a[1]), cam.gy(a[1])),
                 (cam.sx(b[0] - half, b[1]), cam.gy(b[1])),
                 (cam.sx(b[0] - half - 0.5, b[1]), cam.gy(b[1])), (196, 200, 208))

    def car(lat, z, length, wid, body, roof, player=False):
        zf, zr = z + length / 2, z - length / 2
        l, r = lat - wid / 2, lat + wid / 2
        H_CAR = 1.35

        def top(zc):
            return cam.gy(zc) - H_CAR * cam.focal / zc

        # 그림자
        d.polygon([(cam.sx(l - 0.15, zr - 0.25), cam.gy(zr - 0.25)),
                   (cam.sx(r + 0.15, zr - 0.25), cam.gy(zr - 0.25)),
                   (cam.sx(r + 0.15, zf + 0.25), cam.gy(zf + 0.25)),
                   (cam.sx(l - 0.15, zf + 0.25), cam.gy(zf + 0.25))], fill=(0, 0, 0, 90))
        # 상면(지붕 방향)
        d.polygon([(cam.sx(l, zr), top(zr)), (cam.sx(r, zr), top(zr)),
                   (cam.sx(r, zf), top(zf)), (cam.sx(l, zf), top(zf))], fill=body)
        # 후면 패널
        d.polygon([(cam.sx(l, zr), top(zr)), (cam.sx(r, zr), top(zr)),
                   (cam.sx(r, zr), cam.gy(zr)), (cam.sx(l, zr), cam.gy(zr))],
                  fill=tuple(int(c * 0.72) for c in body))
        # 측면 음영
        d.polygon([(cam.sx(l, zr), top(zr)), (cam.sx(l, zr), cam.gy(zr)),
                   (cam.sx(l, zf), cam.gy(zf)), (cam.sx(l, zf), top(zf))],
                  fill=tuple(int(c * 0.60) for c in body))
        d.polygon([(cam.sx(r, zr), top(zr)), (cam.sx(r, zr), cam.gy(zr)),
                   (cam.sx(r, zf), cam.gy(zf)), (cam.sx(r, zf), top(zf))],
                  fill=tuple(int(c * 0.60) for c in body))
        # 캐빈(지붕)
        cl, cr = lat - wid * 0.33, lat + wid * 0.33
        czf, czr = zf - length * 0.24, zr + length * 0.20
        d.polygon([(cam.sx(cl, czr), top(czr) - 2), (cam.sx(cr, czr), top(czr) - 2),
                   (cam.sx(cr, czf), top(czf) - 2), (cam.sx(cl, czf), top(czf) - 2)], fill=roof)
        # 뒷유리
        d.polygon([(cam.sx(cl, czr + 0.05), top(czr) + 1), (cam.sx(cr, czr + 0.05), top(czr) + 1),
                   (cam.sx(cr, czr + length * 0.16), top(czr) + 2), (cam.sx(cl, czr + length * 0.16), top(czr) + 2)],
                  fill=(18, 26, 40))
        # 후미등
        ty = cam.gy(zr)
        ty0 = top(zr)
        ts = max(2.0, 0.34 * cam.scale(z))
        d.rectangle([cam.sx(l + 0.28, zr), ty0 + (ty - ty0) * 0.55,
                     cam.sx(l + 0.28, zr) + ts, ty0 + (ty - ty0) * 0.55 + ts * 0.55], fill=(239, 68, 68))
        d.rectangle([cam.sx(r - 0.28, zr) - ts, ty0 + (ty - ty0) * 0.55,
                     cam.sx(r - 0.28, zr), ty0 + (ty - ty0) * 0.55 + ts * 0.55], fill=(239, 68, 68))
        # 번호판
        d.rectangle([cam.sx(lat - 0.3, zr), ty0 + (ty - ty0) * 0.62,
                     cam.sx(lat + 0.3, zr), ty0 + (ty - ty0) * 0.72], fill=(230, 230, 225, 180))

    traffic = [
        (52, 2, (229, 231, 235)), (78, 0, (56, 65, 81)), (120, 1, (185, 28, 28)),
        (150, 2, (29, 78, 216)), (190, 0, (202, 138, 4)), (230, 1, (15, 118, 110)),
        (104, 0, (120, 120, 130)),
    ]
    for (ahead, lane, col) in sorted(traffic, reverse=True):
        ss_car = player_s + ahead
        lat_r, zc = rel(ss_car)
        if zc < 3:
            continue
        lat_car = lat_r - width / 2 + lane_w * (lane + 0.5)
        car(lat_car, zc, 4.5, 1.85, col, tuple(int(c * 0.72) for c in col))

    car(0.0, 22.0, 4.5, 1.9, (56, 189, 248), (14, 165, 233), player=True)

    # 대기 원근 안개
    for y in range(int(cam.horizon), int(cam.horizon) + 150):
        t = 1.0 - (y - cam.horizon) / 150.0
        d.line([(0, y), (W, y)], fill=(196, 214, 228, int(190 * t * t)))

    # ---- HUD mock
    font_ready = False
    try:
        font_big = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 84)
        font_mid = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 34)
        font_small = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 24)
        font_ready = True
    except Exception:
        font_big = font_mid = font_small = ImageFont.load_default()

    def txt(x, y, s, font, fill):
        d.text((x, y), s, font=font, fill=fill)

    if font_ready:
        txt(28, 40, "182", font_big, (241, 245, 249))
        txt(250, 110, "km/h", font_small, (148, 163, 184))
        d.rounded_rectangle([28, 150, 210, 196], 24, fill=(34, 211, 238, 40), outline=(34, 211, 238, 150), width=2)
        txt(48, 158, f"{weather} / {lanes}lanes", font_small, (34, 211, 238))
        d.rounded_rectangle([28, 214, 860, 232], 9, fill=(0, 0, 0, 140))
        d.rounded_rectangle([28, 214, 28 + int(832 * progress), 232], 9, fill=(34, 211, 238))
        txt(28, 244, "START", font_small, (148, 163, 184))
        txt(330, 244, f"{total*(1-progress)/1000:.1f} / {total/1000:.1f} km", font_small, (241, 245, 249))
        txt(700, 244, "GOAL", font_small, (148, 163, 184))
    img.save('/workspace/highway-dash-app/tools/' + out)
    print("saved", out, "track", round(total), "m, lanes", lanes, "minR",
          round(1 / max(1e-9, max(abs(v) for v in k[:-10]))), "class", road_label)


if __name__ == "__main__":
    draw_frame(int(sys.argv[1]) if len(sys.argv) > 1 else 0,
               float(sys.argv[2]) if len(sys.argv) > 2 else 0.28,
               sys.argv[3] if len(sys.argv) > 3 else "preview.png")
