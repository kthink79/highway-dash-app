#!/usr/bin/env python3
"""Race frame preview renderer (v0.1.1).

Reimplements the geometry pipeline and camera projection used by the Android app
(TrackBuilder + RaceRenderer.drawRaceScene / drawVehicle) so the look can be checked
without launching an emulator. It is NOT a device screenshot.

Outputs:
  tools/preview_hw.png       : in-scene frame (road + traffic of every kind + items)
  tools/preview_kinds.png    : per-kind lineup tile sheet (same draw code, close camera)
"""
import json, math, sys
from PIL import Image, ImageDraw, ImageFont

STEP = 3.0
SMOOTH_PASSES = 10
SMOOTH_RADIUS = 30
MIN_RADIUS = 90.0
RELAX_ITERS = 140
MAX_CURVATURE = 1.0 / 55.0

NEAR_CLIP_Z = 2.5


# --------------------------------------------------------------------------- track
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


# --------------------------------------------------------------------------- colors
def lerp(c0, c1, t):
    return tuple(int(c0[i] + (c1[i] - c0[i]) * t) for i in range(3))


def lighten(c, f):
    return tuple(int(c[i] + (255 - c[i]) * f) for i in range(3))


def darken(c, f):
    return tuple(int(c[i] * (1 - f)) for i in range(3))


def A(c, a):
    return (c[0], c[1], c[2], int(255 * a))


TRAFFIC_COLORS = [
    (229, 231, 235), (156, 163, 175), (55, 65, 81), (29, 78, 216),
    (185, 28, 28), (15, 118, 110), (124, 58, 237), (202, 138, 4),
]


# --------------------------------------------------------------------------- shapes
class Shape:
    def __init__(self, deck, roof, cab_rear, cab_front, cab_half, taper, tail_bar, spoiler, dual, rail):
        self.deck = deck
        self.roof = roof
        self.cab_rear = cab_rear
        self.cab_front = cab_front
        self.cab_half = cab_half
        self.taper = taper
        self.tail_bar = tail_bar
        self.spoiler = spoiler
        self.dual = dual
        self.rail = rail


SHAPES = {
    "SEDAN": Shape(1.00, 1.44, 0.18, 0.30, 0.82, 0.88, False, 0, False, False),
    "SUV": Shape(1.16, 1.82, 0.02, 0.22, 0.88, 0.93, False, 0, False, True),
    "VAN": Shape(1.24, 2.04, 0.03, 0.12, 0.90, 0.95, False, 0, False, False),
    "HATCH": Shape(1.04, 1.52, 0.04, 0.18, 0.86, 0.88, False, 0, False, False),
    "COUPE": Shape(0.92, 1.24, 0.08, 0.26, 0.80, 0.86, True, 1, True, False),
    "MUSCLE": Shape(1.00, 1.30, 0.14, 0.28, 0.78, 0.84, True, 2, True, False),
}

KINDS = {
    "SEDAN": (4.5, 1.85),
    "SUV": (4.9, 1.95),
    "VAN": (5.5, 2.00),
    "TRUCK": (9.0, 2.40),
    "BUS": (11.5, 2.50),
}


def rounded_poly(pts, radius, steps=8):
    n = len(pts)
    if n < 3:
        return pts
    ins, outs = [], []
    for i in range(n):
        cx, cy = pts[i]
        p0 = pts[(i - 1) % n]
        p2 = pts[(i + 1) % n]
        ix, iy = p0[0] - cx, p0[1] - cy
        ox, oy = p2[0] - cx, p2[1] - cy
        il = math.hypot(ix, iy)
        ol = math.hypot(ox, oy)
        rr = min(radius, min(il, ol) * 0.45)
        ins.append((cx + ix / il * rr, cy + iy / il * rr) if il > 1e-4 else (cx, cy))
        outs.append((cx + ox / ol * rr, cy + oy / ol * rr) if ol > 1e-4 else (cx, cy))
    out = [outs[0]]
    for i in range(1, n + 1):
        j = i % n
        out.append(ins[j])
        for k in range(1, steps + 1):
            t = k / steps
            x = (1 - t) ** 2 * ins[j][0] + 2 * (1 - t) * t * pts[j][0] + t * t * outs[j][0]
            y = (1 - t) ** 2 * ins[j][1] + 2 * (1 - t) * t * pts[j][1] + t * t * outs[j][1]
            out.append((x, y))
    return out


def shape_poly(img, pts, radius, fill):
    ImageDraw.Draw(img, 'RGBA').polygon(rounded_poly(pts, radius), fill=fill)


def shape_grad(img, pts, radius, c0, c1, y0=None, y1=None):
    poly = rounded_poly(pts, radius)
    mask = Image.new('L', img.size, 0)
    ImageDraw.Draw(mask).polygon(poly, fill=255)
    ys = [p[1] for p in poly]
    y0 = min(ys) if y0 is None else y0
    y1 = max(ys) if y1 is None else y1
    y0i = int(math.floor(y0))
    y1i = int(math.ceil(y1))
    hh = max(2, min(8000, y1i - y0i))
    grad = Image.new('RGB', (img.size[0], hh))
    gd = ImageDraw.Draw(grad)
    for i in range(hh):
        t = i / (hh - 1) if hh > 1 else 0.0
        gd.line([(0, i), (img.size[0], i)], fill=lerp(c0, c1, t))
    layer = Image.new('RGB', img.size, c0)
    layer.paste(grad, (0, y0i))
    img.paste(layer, (0, 0), mask)


class View:
    def __init__(self, cam, zr, zf):
        self.cam = cam
        self.zr = zr
        self.zf = zf

    def X(self, v, z):
        return self.cam.sx(v, z)

    def Y(self, z, h):
        return self.cam.gy(z) - h * self.cam.focal / z

    def mp(self, z, m):
        return m * self.cam.focal / z


def frect(img, x0, x1, y0, y1, radius, fill):
    ax, bx = min(x0, x1), max(x0, x1)
    ay, by = min(y0, y1), max(y0, y1)
    if bx - ax < 0.15 or by - ay < 0.15:
        return
    shape_poly(img, [(ax, ay), (bx, ay), (bx, by), (ax, by)], radius, fill)


def blinker(cam, img, lat, width, zr, height_m, on):
    if not on:
        return
    rad = max(1.4, 0.15 * cam.focal / zr)
    for side in (-1, 1):
        x = cam.sx(lat + side * (width / 2.0 - 0.22), zr)
        y = cam.gy(zr) - height_m * cam.focal / zr
        ImageDraw.Draw(img, 'RGBA').ellipse([x - rad, y - rad, x + rad, y + rad], fill=(255, 176, 32))


# --------------------------------------------------------------------------- vehicles
def draw_passenger(img, cam, lat, zr, zf, length, width, body, roofc, sh, blink=False, player=False):
    v = View(cam, zr, zf)
    l, r = lat - width / 2.0, lat + width / 2.0
    deck, roofH = sh.deck, sh.roof
    yBot = cam.gy(zr)
    yDeck = v.Y(zr, deck)
    detail = v.X(r, zr) - v.X(l, zr) > 15

    # 그림자
    shNear = max(zr - 0.5, 1.2)
    shape_poly(img, [
        (v.X(l - 0.30, shNear), cam.gy(shNear)),
        (v.X(r + 0.30, shNear), cam.gy(shNear)),
        (v.X(r + 0.30, zf + 0.2), cam.gy(zf + 0.2)),
        (v.X(l - 0.30, zf + 0.2), cam.gy(zf + 0.2)),
    ], v.mp(zr, 0.30), (0, 0, 0, 61))

    # 차체 후면
    shape_grad(img, [
        (v.X(l, zr), yDeck), (v.X(r, zr), yDeck), (v.X(r, zr), yBot), (v.X(l, zr), yBot),
    ], v.mp(zr, 0.21), lighten(body, 0.16), darken(body, 0.36), yDeck, yBot)

    # 범퍼
    bumperH = deck * 0.27
    frect(img, v.X(l + 0.03, zr), v.X(r - 0.03, zr), v.Y(zr, bumperH), yBot,
          v.mp(zr, 0.15), A(darken(body, 0.50), 0.55))
    d = ImageDraw.Draw(img, 'RGBA')
    if detail:
        d.line([(v.X(l + 0.05, zr), v.Y(zr, deck * 0.60)), (v.X(r - 0.05, zr), v.Y(zr, deck * 0.60))],
               fill=A(darken(body, 0.45), 0.45), width=max(1, int(v.mp(zr, 0.02))))

    # 뒷바퀴
    arch = darken(body, 0.55)
    for side in (-1, 1):
        cx = lat + side * (width / 2.0 - 0.14)
        wx = v.mp(zr, 0.17)
        tyre_top = v.Y(zr, 0.70)
        d.ellipse([v.X(cx, zr) - wx, tyre_top, v.X(cx, zr) + wx, yBot], fill=(12, 16, 21))
        if detail:
            hx = wx * 0.50
            d.ellipse([v.X(cx, zr) - hx, tyre_top + (yBot - tyre_top) * 0.28,
                       v.X(cx, zr) + hx, tyre_top + (yBot - tyre_top) * 0.64],
                      fill=A((152, 163, 178), 0.45))
        # 아치
        pts = []
        p0 = (v.X(cx - 0.32, zr), v.Y(zr, 0.72))
        p1 = (v.X(cx, zr), v.Y(zr, 1.02))
        p2 = (v.X(cx + 0.32, zr), v.Y(zr, 0.72))
        for kk in range(13):
            t = kk / 12
            pts.append(((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
                        (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]))
        d.line(pts, fill=A(arch, 0.85), width=max(1, int(v.mp(zr, 0.045))))

    # 상면
    shape_grad(img, [
        (v.X(l, zr), yDeck), (v.X(r, zr), yDeck), (v.X(r, zf), v.Y(zf, deck)), (v.X(l, zf), v.Y(zf, deck)),
    ], v.mp(zr, 0.16), lighten(body, 0.32), lighten(body, 0.08), yDeck, v.Y(zf, deck))
    if detail:
        hl = max(1, int(v.mp(zr, 0.035)))
        d.line([(v.X(l, zr), yDeck), (v.X(l, zf), v.Y(zf, deck))], fill=(255, 255, 255, 61), width=hl)
        d.line([(v.X(r, zr), yDeck), (v.X(r, zf), v.Y(zf, deck))], fill=(255, 255, 255, 41), width=hl)

    # 캐빈
    czr = zr + length * sh.cab_rear
    czf = zf - length * sh.cab_front
    halfCab = width / 2.0 * sh.cab_half
    halfRoof = halfCab * sh.taper
    roofRear = czr + (czf - czr) * 0.36

    shape_grad(img, [
        (v.X(lat - halfCab, czr), v.Y(czr, deck)),
        (v.X(lat - halfRoof, roofRear), v.Y(roofRear, roofH)),
        (v.X(lat + halfRoof, roofRear), v.Y(roofRear, roofH)),
        (v.X(lat + halfCab, czr), v.Y(czr, deck)),
    ], v.mp(czr, 0.16), lighten(body, 0.12), darken(body, 0.22), v.Y(roofRear, roofH), v.Y(czr, deck))

    gi = 0.095
    gz = czr + 0.04
    shape_grad(img, [
        (v.X(lat - halfCab + gi, gz), v.Y(gz, deck + 0.03)),
        (v.X(lat - halfRoof + gi * 0.85, roofRear - 0.02), v.Y(roofRear, roofH - 0.03)),
        (v.X(lat + halfRoof - gi * 0.85, roofRear - 0.02), v.Y(roofRear, roofH - 0.03)),
        (v.X(lat + halfCab - gi, gz), v.Y(gz, deck + 0.03)),
    ], v.mp(czr, 0.09), (42, 67, 95), (7, 13, 23), v.Y(roofRear, roofH), v.Y(gz, deck))

    if detail:
        zA = roofRear + (czr - roofRear) * 0.18
        zB = roofRear + (czr - roofRear) * 0.46
        shape_poly(img, [
            (v.X(lat - halfRoof * 0.62, zA), v.Y(zA, roofH - 0.16)),
            (v.X(lat + halfRoof * 0.18, zA), v.Y(zA, roofH - 0.16)),
            (v.X(lat + halfRoof * 0.02, zB), v.Y(zB, deck + 0.34)),
            (v.X(lat - halfRoof * 0.80, zB), v.Y(zB, deck + 0.34)),
        ], 0, (255, 255, 255, 28))
        frect(img, v.X(lat - 0.26, roofRear), v.X(lat + 0.26, roofRear),
              v.Y(roofRear, roofH - 0.02), v.Y(roofRear, roofH - 0.09), 0, A((255, 77, 106), 0.8))

    shape_grad(img, [
        (v.X(lat - halfRoof, roofRear), v.Y(roofRear, roofH)),
        (v.X(lat + halfRoof, roofRear), v.Y(roofRear, roofH)),
        (v.X(lat + halfRoof * 0.97, czf), v.Y(czf, roofH)),
        (v.X(lat - halfRoof * 0.97, czf), v.Y(czf, roofH)),
    ], v.mp(czf, 0.12), lighten(roofc, 0.26), darken(roofc, 0.12), v.Y(roofRear, roofH), v.Y(czf, roofH))

    if sh.rail and detail:
        for side in (-1, 1):
            rz = lat + side * (halfRoof - 0.10)
            frect(img, v.X(rz - 0.035, roofRear), v.X(rz + 0.035, roofRear),
                  v.Y(roofRear, roofH + 0.075), v.Y(roofRear, roofH + 0.005), 0, A((32, 36, 44), 0.9))

    # 미러
    if detail:
        for side in (-1, 1):
            m0 = lat + side * (halfCab - 0.02)
            m1 = lat + side * (halfCab + 0.26)
            frect(img, v.X(m0, czf), v.X(m1, czf), v.Y(czf, deck + 0.44), v.Y(czf, deck + 0.24),
                  v.mp(czf, 0.05), darken(body, 0.32))

    # 스포일러
    if sh.spoiler > 0:
        sz0 = zr + 0.03
        sz1 = zr + 0.03 + (0.22 if sh.spoiler == 2 else 0.16)
        sh0 = deck + (0.10 if sh.spoiler == 2 else 0.05)
        sh1 = sh0 + (0.16 if sh.spoiler == 2 else 0.09)
        sw = width * 0.47
        for side in (-1, 1):
            sx = lat + side * sw * 0.62
            frect(img, v.X(sx - 0.05, zr + 0.02), v.X(sx + 0.05, zr + 0.02),
                  v.Y(zr, sh0), v.Y(zr, deck), 0, darken(body, 0.45))
        shape_poly(img, [
            (v.X(lat - sw, sz0), v.Y(sz0, sh1)),
            (v.X(lat + sw, sz0), v.Y(sz0, sh1)),
            (v.X(lat + sw, sz1), v.Y(sz1, sh0)),
            (v.X(lat - sw, sz1), v.Y(sz1, sh0)),
        ], v.mp(sz0, 0.06), darken(body, 0.20))

    # 후미등
    lampTop = v.Y(zr, deck * 0.84)
    lampBot = v.Y(zr, deck * 0.63)
    pad = v.mp(zr, 0.05)
    if sh.tail_bar:
        bx0, bx1 = v.X(l + 0.14, zr), v.X(r - 0.14, zr)
        frect(img, bx0 - pad, bx1 + pad, lampTop - pad, lampBot + pad, v.mp(zr, 0.09), A((255, 45, 85), 0.14))
        frect(img, bx0, bx1, lampTop, lampBot, v.mp(zr, 0.05), (225, 29, 72))
        if detail:
            frect(img, bx0, bx1, lampTop, lampTop + (lampBot - lampTop) * 0.34, v.mp(zr, 0.04),
                  A((255, 122, 140), 0.75))
    else:
        for side in (-1, 1):
            w0 = lat + side * (width / 2.0 - 0.16)
            w1 = lat + side * (width / 2.0 - 0.80)
            x0, x1 = v.X(min(w0, w1), zr), v.X(max(w0, w1), zr)
            frect(img, x0 - pad, x1 + pad, lampTop - pad, lampBot + pad, v.mp(zr, 0.09), A((255, 45, 85), 0.12))
            frect(img, x0, x1, lampTop, lampBot, v.mp(zr, 0.05), (217, 30, 63))
            if detail:
                frect(img, x0, x1, lampTop, lampTop + (lampBot - lampTop) * 0.36, v.mp(zr, 0.04),
                      A((255, 131, 145), 0.7))

    # 번호판
    pw = 0.50
    frect(img, v.X(lat - pw / 2 - 0.02, zr), v.X(lat + pw / 2 + 0.02, zr),
          v.Y(zr, deck * 0.50), v.Y(zr, deck * 0.32), v.mp(zr, 0.03), A((27, 34, 44), 0.85))
    frect(img, v.X(lat - pw / 2, zr), v.X(lat + pw / 2, zr),
          v.Y(zr, deck * 0.47), v.Y(zr, deck * 0.35), v.mp(zr, 0.02), A((231, 236, 243), 0.92))

    if sh.dual and detail:
        for side in (-1, 1):
            ex = lat + side * 0.34
            frect(img, v.X(ex - 0.07, zr), v.X(ex + 0.07, zr), v.Y(zr, 0.30), v.Y(zr, 0.13), v.mp(zr, 0.05), (75, 85, 99))
            frect(img, v.X(ex - 0.05, zr), v.X(ex + 0.05, zr), v.Y(zr, 0.27), v.Y(zr, 0.17), v.mp(zr, 0.04), (11, 15, 20))
    if detail:
        for side in (-1, 1):
            rx = lat + side * (width / 2.0 - 0.30)
            frect(img, v.X(rx - 0.10, zr), v.X(rx + 0.10, zr), v.Y(zr, 0.32), v.Y(zr, 0.22),
                  v.mp(zr, 0.03), A((255, 107, 107), 0.55))

    blinker(cam, img, lat, width, zr, deck * 0.50, blink)


def draw_truck(img, cam, lat, zr, zf, length, width, body, accent, blink=False):
    v = View(cam, zr, zf)
    l, r = lat - width / 2.0, lat + width / 2.0
    yBot = cam.gy(zr)
    boxTop, boxBottom = 3.12, 1.06
    boxZf = zr + length * 0.70
    detail = v.X(r, zr) - v.X(l, zr) > 22
    d = ImageDraw.Draw(img, 'RGBA')

    shNear = max(zr - 0.8, 1.2)
    shape_poly(img, [
        (v.X(l - 0.35, shNear), cam.gy(shNear)),
        (v.X(r + 0.35, shNear), cam.gy(shNear)),
        (v.X(r + 0.35, zf + 0.25), cam.gy(zf + 0.25)),
        (v.X(l - 0.35, zf + 0.25), cam.gy(zf + 0.25)),
    ], v.mp(zr, 0.30), (0, 0, 0, 71))

    frect(img, v.X(l + 0.05, boxZf), v.X(r - 0.05, boxZf), v.Y(boxZf, 3.00), v.Y(boxZf, 1.10),
          v.mp(boxZf, 0.16), darken(body, 0.12))
    shape_poly(img, [
        (v.X(l + 0.16, boxZf), v.Y(boxZf, 3.44)),
        (v.X(r - 0.16, boxZf), v.Y(boxZf, 3.44)),
        (v.X(r - 0.16, zf), v.Y(zf, 3.18)),
        (v.X(l + 0.16, zf), v.Y(zf, 3.18)),
    ], v.mp(boxZf, 0.16), lighten(body, 0.10))

    shape_grad(img, [
        (v.X(l, zr), v.Y(zr, boxTop)), (v.X(r, zr), v.Y(zr, boxTop)),
        (v.X(r, boxZf), v.Y(boxZf, boxTop)), (v.X(l, boxZf), v.Y(boxZf, boxTop)),
    ], v.mp(zr, 0.10), lighten(body, 0.36), lighten(body, 0.12), v.Y(zr, boxTop), v.Y(boxZf, boxTop))

    shape_grad(img, [
        (v.X(l, zr), v.Y(zr, boxTop)), (v.X(r, zr), v.Y(zr, boxTop)),
        (v.X(r, zr), v.Y(zr, boxBottom)), (v.X(l, zr), v.Y(zr, boxBottom)),
    ], v.mp(zr, 0.09), lighten(body, 0.18), darken(body, 0.32), v.Y(zr, boxTop), v.Y(zr, boxBottom))

    if detail:
        ribs = 7
        for k in range(1, ribs):
            xx = v.X(l + width * k / ribs, zr)
            d.line([(xx, v.Y(zr, boxTop - 0.12)), (xx, v.Y(zr, boxBottom + 0.08))],
                   fill=A(darken(body, 0.36), 0.55), width=max(1, int(v.mp(zr, 0.045))))
        d.line([(v.X(lat, zr), v.Y(zr, boxTop - 0.08)), (v.X(lat, zr), v.Y(zr, boxBottom + 0.06))],
               fill=(0, 0, 0, 82), width=max(1, int(v.mp(zr, 0.05))))
        for side in (-1, 1):
            bx = lat + side * 0.62
            d.line([(v.X(bx, zr), v.Y(zr, boxTop - 0.16)), (v.X(bx, zr), v.Y(zr, boxBottom + 0.10))],
                   fill=A((184, 192, 204), 0.75), width=max(1, int(v.mp(zr, 0.055))))
            frect(img, v.X(bx - 0.05, zr), v.X(bx + 0.05, zr), v.Y(zr, 1.66), v.Y(zr, 1.54),
                  v.mp(zr, 0.03), A((226, 232, 240), 0.85))

    for (h0, h1) in ((1.32, 1.44), (1.48, 1.60)):
        if detail:
            segs = 13
            for k in range(segs):
                f0, f1 = k / segs, (k + 1) / segs
                col = (225, 29, 72) if k % 2 == 0 else (241, 245, 249)
                frect(img, v.X(l + 0.10 + (width - 0.20) * f0, zr), v.X(l + 0.10 + (width - 0.20) * f1, zr),
                      v.Y(zr, h1), v.Y(zr, h0), 0, A(col, 0.88))
        else:
            frect(img, v.X(l + 0.10, zr), v.X(r - 0.10, zr), v.Y(zr, h1), v.Y(zr, h0), 0, A((241, 245, 249), 0.75))

    frect(img, v.X(l, zr), v.X(r, zr), v.Y(zr, boxBottom), yBot, v.mp(zr, 0.10), (22, 27, 36))
    if detail:
        for side in (-1, 1):
            for zz in (zr + 0.06, zr + 1.25):
                if zz >= boxZf:
                    continue
                cx = lat + side * (width / 2.0 - 0.20)
                frect(img, v.X(cx - 0.24, zz), v.X(cx + 0.24, zz), v.Y(zz, 0.96), cam.gy(zz),
                      v.mp(zz, 0.14), (11, 14, 19))
                frect(img, v.X(cx - 0.13, zz), v.X(cx + 0.13, zz), v.Y(zz, 0.62), v.Y(zz, 0.30),
                      v.mp(zz, 0.08), A((119, 129, 143), 0.45))
        for side in (-1, 1):
            mx = lat + side * (width / 2.0 - 0.02)
            frect(img, v.X(mx - 0.06, zr), v.X(mx + 0.06, zr), v.Y(zr, 0.62), yBot, 0, (16, 20, 26))

    for side in (-1, 1):
        cx = lat + side * (width / 2.0 - 0.30)
        frect(img, v.X(cx - 0.16, zr), v.X(cx + 0.16, zr), v.Y(zr, 1.02), v.Y(zr, 0.78), v.mp(zr, 0.05), (217, 30, 63))
        frect(img, v.X(cx - 0.16, zr), v.X(cx + 0.16, zr), v.Y(zr, 1.02), v.Y(zr, 0.94), v.mp(zr, 0.03),
              A((255, 138, 154), 0.7))
        if detail:
            frect(img, v.X(cx - 0.10, zr), v.X(cx + 0.10, zr), v.Y(zr, 0.70), v.Y(zr, 0.58), v.mp(zr, 0.03),
                  A((255, 176, 32), 0.5))
    frect(img, v.X(lat - 0.24, zr), v.X(lat + 0.24, zr), v.Y(zr, 0.96), v.Y(zr, 0.80), v.mp(zr, 0.02),
          A((231, 236, 243), 0.9))

    if detail:
        for side in (-1, 1):
            mx = lat + side * (width / 2.0 + 0.10)
            mz = zf - 0.30
            frect(img, v.X(mx - 0.05, mz), v.X(mx + 0.05, mz), v.Y(mz, 2.46), v.Y(mz, 2.06), 0, (42, 48, 56))

    blinker(cam, img, lat, width, zr, 0.88, blink)


def draw_bus(img, cam, lat, zr, zf, length, width, body, accent, blink=False):
    v = View(cam, zr, zf)
    l, r = lat - width / 2.0, lat + width / 2.0
    yBot = cam.gy(zr)
    bodyTop = 3.08
    detail = v.X(r, zr) - v.X(l, zr) > 22
    d = ImageDraw.Draw(img, 'RGBA')

    shNear = max(zr - 0.9, 1.2)
    shape_poly(img, [
        (v.X(l - 0.32, shNear), cam.gy(shNear)),
        (v.X(r + 0.32, shNear), cam.gy(shNear)),
        (v.X(r + 0.32, zf + 0.25), cam.gy(zf + 0.25)),
        (v.X(l - 0.32, zf + 0.25), cam.gy(zf + 0.25)),
    ], v.mp(zr, 0.32), (0, 0, 0, 71))

    acZ0 = zr + length * 0.22
    if detail:
        frect(img, v.X(lat - width * 0.26, acZ0), v.X(lat + width * 0.26, acZ0),
              v.Y(acZ0, bodyTop + 0.30), v.Y(acZ0, bodyTop - 0.02), v.mp(acZ0, 0.10), (154, 163, 174))
        for k in range(1, 4):
            yy = v.Y(acZ0, bodyTop + 0.30 - 0.07 * k)
            d.line([(v.X(lat - width * 0.22, acZ0), yy), (v.X(lat + width * 0.22, acZ0), yy)],
                   fill=A((91, 100, 112), 0.7), width=max(1, int(v.mp(acZ0, 0.02))))

    shape_grad(img, [
        (v.X(l, zr), v.Y(zr, bodyTop)), (v.X(r, zr), v.Y(zr, bodyTop)),
        (v.X(r, zf), v.Y(zf, bodyTop)), (v.X(l, zf), v.Y(zf, bodyTop)),
    ], v.mp(zr, 0.14), lighten(body, 0.30), lighten(body, 0.06), v.Y(zr, bodyTop), v.Y(zf, bodyTop))

    shape_grad(img, [
        (v.X(l, zr), v.Y(zr, bodyTop)), (v.X(r, zr), v.Y(zr, bodyTop)),
        (v.X(r, zr), yBot), (v.X(l, zr), yBot),
    ], v.mp(zr, 0.20), lighten(body, 0.14), darken(body, 0.34), v.Y(zr, bodyTop), yBot)

    frect(img, v.X(l + 0.03, zr), v.X(r - 0.03, zr), v.Y(zr, 0.52), yBot, v.mp(zr, 0.12), A(darken(body, 0.52), 0.7))

    glassTop, glassBot = v.Y(zr, 2.76), v.Y(zr, 1.80)
    shape_grad(img, [
        (v.X(l + 0.18, zr), glassTop), (v.X(r - 0.18, zr), glassTop),
        (v.X(r - 0.18, zr), glassBot), (v.X(l + 0.18, zr), glassBot),
    ], v.mp(zr, 0.12), (44, 71, 99), (10, 18, 32), glassTop, glassBot)
    if detail:
        frect(img, v.X(l + 0.40, zr), v.X(r - 0.95, zr),
              glassTop + (glassBot - glassTop) * 0.18, glassTop + (glassBot - glassTop) * 0.30,
              0, (255, 255, 255, 31))

    frect(img, v.X(l + 0.10, zr), v.X(r - 0.10, zr), v.Y(zr, 1.36), v.Y(zr, 1.16), v.mp(zr, 0.03), A(accent, 0.8))

    for k in range(4):
        y0 = v.Y(zr, 1.02 - 0.09 * k)
        y1 = v.Y(zr, 0.96 - 0.09 * k)
        frect(img, v.X(l + 0.55, zr), v.X(r - 0.55, zr), y0, y1, v.mp(zr, 0.02), A((22, 28, 37), 0.85))

    for side in (-1, 1):
        cx = lat + side * (width / 2.0 - 0.34)
        frect(img, v.X(cx - 0.13, zr), v.X(cx + 0.13, zr), v.Y(zr, 1.10), v.Y(zr, 0.58), v.mp(zr, 0.05), (217, 30, 63))
        frect(img, v.X(cx - 0.13, zr), v.X(cx + 0.13, zr), v.Y(zr, 1.10), v.Y(zr, 0.98), v.mp(zr, 0.03),
              A((255, 138, 154), 0.7))
        if detail:
            frect(img, v.X(cx - 0.10, zr), v.X(cx + 0.10, zr), v.Y(zr, 0.94), v.Y(zr, 0.80), v.mp(zr, 0.03),
                  A((255, 176, 32), 0.55))
    frect(img, v.X(lat - 0.26, zr), v.X(lat + 0.26, zr), v.Y(zr, 1.30), v.Y(zr, 1.14), v.mp(zr, 0.02),
          A((231, 236, 243), 0.9))

    if detail:
        for side in (-1, 1):
            cx = lat + side * (width / 2.0 - 0.02)
            frect(img, v.X(cx - 0.16, zr), v.X(cx + 0.16, zr), v.Y(zr, 1.02), yBot, v.mp(zr, 0.12), (11, 14, 19))
            frect(img, v.X(cx - 0.09, zr), v.X(cx + 0.09, zr), v.Y(zr, 0.72), v.Y(zr, 0.42), v.mp(zr, 0.06),
                  A((138, 148, 163), 0.45))

    blinker(cam, img, lat, width, zr, 1.40, blink)


def draw_vehicle(img, cam, lat, z, length, width, kind, body, roofc, blink=False):
    zf = z + length / 2.0
    if zf < NEAR_CLIP_Z:
        return
    zr = max(z - length / 2.0, NEAR_CLIP_Z)
    if zf - zr < 0.05:
        return
    if kind == "TRUCK":
        draw_truck(img, cam, lat, zr, zf, length, width, body, roofc, blink)
    elif kind == "BUS":
        draw_bus(img, cam, lat, zr, zf, length, width, body, roofc, blink)
    else:
        draw_passenger(img, cam, lat, zr, zf, length, width, body, roofc, SHAPES[kind], blink)


def lateral_of_lane(road_w, lane_w, lane_f):
    return -road_w / 2.0 + lane_w * (lane_f + 0.5)


# --------------------------------------------------------------------------- scene
def vgrad(d, W, yoyo, y1, c0, c1):
    y0 = int(yoyo)
    for y in range(y0, int(y1)):
        t = (y - y0) / max(1.0, (y1 - y0))
        d.line([(0, y), (W, y)], fill=lerp(c0, c1, t))


def draw_frame(course_index=0, progress=0.28, out="preview_hw.png"):
    W, H = 900, 1800
    data = json.load(open('/workspace/highway-dash-app/tools/routes.json'))
    seg = data[0]
    p = seg['paths'][min(course_index, len(seg['paths']) - 1)]
    path, s, h, k = build_track(p['encoded'])
    road_label, lanes, lane_w = road_class(p['meanSpeedKmh'])
    width = lanes * lane_w
    total = s[-1]
    player_s = total * progress
    idx = min(len(path) - 1, int(player_s / STEP))
    pxp, pyp = path[idx]
    ph = h[idx]
    pl = 0.0

    fx, fy = math.sin(ph), math.cos(ph)
    rx, ry = math.cos(ph), -math.sin(ph)

    def rel(ss):
        i = max(0, min(len(path) - 1, int(ss / STEP)))
        qx, qy = path[i]
        dx, dy = qx - pxp, qy - pyp
        ahead = dx * fx + dy * fy
        lat = dx * rx + dy * ry
        return lat - pl, ahead + 22.0

    img = Image.new('RGB', (W, H), (7, 11, 20))
    d = ImageDraw.Draw(img, 'RGBA')
    cam = Cam(W, H, width)

    vgrad(d, W, 0, cam.horizon + 20, (11, 18, 36), (42, 58, 85))
    vgrad(d, W, cam.horizon, H, (74, 95, 122), (35, 64, 44))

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

    # ---- 아이템 (item.lateral 반영)
    for (ahead, lane, kind) in ((46, 1, 'COIN'), (55, 1, 'COIN'), (64, 1, 'COIN'),
                                (120, 2, 'TURBO'), (150, 0, 'REPAIR')):
        lrel, z = rel(player_s + ahead)
        ilat = lrel + lateral_of_lane(width, lane_w, lane)
        if z < 4.0 or z > 420.0:
            continue
        cx = cam.sx(ilat, z)
        cy = cam.gy(z)
        r = max(2.4, 1.1 * cam.scale(z))
        if kind == 'COIN':
            d.ellipse([cx - r, cy - r * 2.3, cx + r, cy - r * 0.3], fill=(255, 213, 74))
            d.ellipse([cx - r * 0.55, cy - r * 1.85, cx + r * 0.55, cy - r * 0.75], fill=(180, 83, 9))
        elif kind == 'REPAIR':
            d.ellipse([cx - r * 1.15, cy - r * 2.45, cx + r * 1.15, cy - r * 0.15], fill=(34, 197, 94))
            d.rectangle([cx - r * 0.16, cy - r * 1.85, cx + r * 0.16, cy - r * 0.75], fill=(255, 255, 255))
            d.rectangle([cx - r * 0.55, cy - r * 1.46, cx + r * 0.55, cy - r * 1.14], fill=(255, 255, 255))
        else:
            d.ellipse([cx - r * 1.2, cy - r * 2.5, cx + r * 1.2, cy - r * 0.1], fill=(56, 189, 248))

    # ---- 교통(먼 것부터)
    traffic = [
        (28.0, 1, "SEDAN", 3),
        (40.0, 2, "VAN", 0),
        (62.0, 0, "TRUCK", 6),
        (94.0, 2, "BUS", 2),
        (132.0, 1, "SUV", 1),
        (200.0, 0, "SEDAN", 4),
    ]
    for (ahead, lane, kind, ci) in sorted(traffic, reverse=True):
        lrel, z = rel(player_s + ahead)
        length, wid = KINDS[kind]
        if z + length / 2.0 < NEAR_CLIP_Z:
            continue
        latc = lrel + lateral_of_lane(width, lane_w, lane)
        col = TRAFFIC_COLORS[ci % len(TRAFFIC_COLORS)]
        draw_vehicle(img, cam, latc, z, length, wid, kind, col, darken(col, 0.32), blink=(lane == 2 and kind == "VAN"))

    # ---- 플레이어(스포츠 쿠페)
    pc = (244, 63, 94)
    draw_vehicle(img, cam, 0.0, 22.0, 4.5, 1.9, "COUPE", pc, (190, 18, 60))

    # 안개
    for y in range(int(cam.horizon), min(H, int(cam.horizon) + 300)):
        t = 1.0 - (y - cam.horizon) / 300.0
        d.line([(0, y), (W, y)], fill=(74, 95, 122, int(140 * t * t)))

    # HUD
    try:
        fb = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 84)
        fm = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 34)
        fs = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 24)
    except Exception:
        fb = fm = fs = ImageFont.load_default()
    d.text((28, 30), "182", font=fb, fill=(241, 245, 249))
    d.text((250, 100), "km/h", font=fs, fill=(148, 163, 184))
    d.rounded_rectangle([28, 150, 300, 196], 24, fill=(34, 211, 238, 40), outline=(34, 211, 238, 150), width=2)
    d.text((48, 158), f"v0.1.1 preview / {lanes} lanes", font=fs, fill=(34, 211, 238))
    d.rounded_rectangle([28, 214, 860, 232], 9, fill=(0, 0, 0, 140))
    d.rounded_rectangle([28, 214, 28 + int(832 * progress), 232], 9, fill=(34, 211, 238))

    img.save('/workspace/highway-dash-app/tools/' + out)
    print("saved", out, "track", round(total), "m, lanes", lanes, "class", road_label)


def draw_kind_sheet(out="preview_kinds.png"):
    """차종별 실루엣 확인용 타일. 같은 그리기 코드를 가까운 카메라로 한 대씩."""
    TW, TH = 520, 560
    kinds = [
        ("SEDAN", (229, 231, 235), "SEDAN 4.5m"),
        ("SUV", (55, 65, 81), "SUV 4.9m"),
        ("VAN", (15, 118, 110), "VAN 5.5m"),
        ("TRUCK", (185, 28, 28), "TRUCK 9.0m"),
        ("BUS", (29, 78, 216), "BUS 11.5m"),
        ("COUPE", (244, 63, 94), "PLAYER COUPE"),
    ]
    sheet = Image.new('RGB', (TW * 3, TH * 2), (10, 16, 28))
    try:
        fs = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 22)
    except Exception:
        fs = ImageFont.load_default()
    for i, (kind, col, label) in enumerate(kinds):
        tile = Image.new('RGB', (TW, TH), (10, 16, 28))
        td = ImageDraw.Draw(tile, 'RGBA')
        cam = Cam(TW, TH, 6.0)
        td.rectangle([0, cam.horizon, TW, TH], fill=(40, 46, 56))
        td.line([(0, cam.horizon), (TW, cam.horizon)], fill=(80, 88, 100), width=2)
        for gx in range(1, 6):
            td.line([(gx * TW / 6, cam.horizon), (gx * TW / 6, TH)], fill=(52, 58, 70), width=1)
        length, wid = KINDS.get(kind, (4.5, 1.9))
        roofc = darken(col, 0.32) if kind != "COUPE" else (190, 18, 60)
        draw_vehicle(tile, cam, 0.0, 22.0, length, wid, kind, col, roofc)
        td.text((16, 14), label, font=fs, fill=(226, 232, 240))
        sheet.paste(tile, ((i % 3) * TW, (i // 3) * TH))
    sheet.save('/workspace/highway-dash-app/tools/' + out)
    print("saved", out)


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "kinds":
        draw_kind_sheet(sys.argv[2] if len(sys.argv) > 2 else "preview_kinds.png")
    else:
        draw_frame(int(sys.argv[1]) if len(sys.argv) > 1 else 0,
                   float(sys.argv[2]) if len(sys.argv) > 2 else 0.28,
                   sys.argv[3] if len(sys.argv) > 3 else "preview_hw.png")
        draw_kind_sheet()
