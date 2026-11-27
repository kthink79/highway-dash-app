#!/usr/bin/env python3
"""하이웨이 대시 v0.2.0 설계 프리뷰 렌더러.

안드로이드 렌더러(RaceRenderer.kt + SceneDressing.kt + WeatherFx.kt + NavMapRenderer.kt +
RearView.kt)와 같은 투영식·배치 규칙을 파이썬으로 다시 구현해, 새 그래픽(지형 풍경·눈/비
레이어·내비 미니맵·룸미러)을 에뮬레이터 없이 한눈에 확인하기 위한 **설계 프리뷰**다.
실기기 화면 캡처가 아니다.

출력:
  downloads/highway-dash-v0.2.0-preview.png       비 · 한강 교량 · 도심 스카이라인
  downloads/highway-dash-v0.2.0-preview-snow.png  눈 · 산악 능선 · 설경 노면
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H = 1080, 1920
LANES = 4
LANE_W = 3.6
ROAD_W = LANES * LANE_W
HORIZON = H * 0.215
PLAYER_Y = H * 0.735
BACK = 22.0
A_ = (PLAYER_Y - HORIZON) * BACK
FOCAL = W * 0.94 * BACK / ROAD_W
NEAR_CLIP = 2.5

FONT_PATHS = [
    "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.otf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
]


def font(size):
    for p in FONT_PATHS:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


# ------------------------------------------------------------------ 투영
def sx(lat, z):
    return W / 2 + lat * FOCAL / z


def gy(z):
    return HORIZON + A_ / z


def ppm(z):
    return FOCAL / z


# ------------------------------------------------------------------ 트랙
class Track:
    def __init__(self, length=3000.0, amp=0.30, wave=320.0):
        self.step = 3.0
        self.pts = []
        x = y = 0.0
        s = 0.0
        while s <= length:
            h = amp * math.sin(s / wave) + 0.06 * math.sin(s / 61.0)
            self.pts.append((s, x, y, h))
            s += self.step
            x += math.sin(h) * self.step
            y += math.cos(h) * self.step
        self.length = self.pts[-1][0]

    def pose(self, s):
        s = max(0.0, min(self.length, s))
        i = int(s / self.step)
        i = min(i, len(self.pts) - 2)
        a = self.pts[i]
        b = self.pts[i + 1]
        t = (s - a[0]) / (b[0] - a[0] + 1e-9)
        return (a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t,
                a[3] + (b[3] - a[3]) * t)

    def curvature(self, s):
        h0 = self.pose(s - 6.0)[2]
        h1 = self.pose(s + 6.0)[2]
        d = h1 - h0
        while d > math.pi:
            d -= 2 * math.pi
        while d < -math.pi:
            d += 2 * math.pi
        return d / 12.0


# ------------------------------------------------------------------ 레이어 도구
def layer():
    return Image.new("RGBA", (W, H), (0, 0, 0, 0))


def stamp(base, lay):
    base.paste(lay, (0, 0), lay)


def vgrad(base, y0, y1, top, bottom, x0=0, x1=W, steps=3):
    y0i, y1i = int(max(0, y0)), int(min(H, y1))
    if y1i <= y0i:
        return
    h = y1i - y0i
    arr = np.zeros((h, int(x1 - x0), 4), dtype=np.uint8)
    ys = np.linspace(0, 1, h)[:, None]
    for k in range(4):
        arr[:, :, k] = (top[k] + (bottom[k] - top[k]) * ys).astype(np.uint8)
    im = Image.fromarray(arr, "RGBA")
    base.paste(im, (int(x0), y0i), im)


def hexc(s, a=255):
    s = s.lstrip("#")
    return (int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16), a)


def with_a(c, a):
    return (c[0], c[1], c[2], int(a))


def mix(c1, c2, t):
    return tuple([int(c1[i] + (c2[i] - c1[i]) * t) for i in range(4)])


def hash01(a, b=0):
    h = (a * 374761393 + b * 668265263) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    v = (h ^ (h >> 16)) & 0x7FFFFFFF
    return v / 2147483647.0


def ridge(angle, seed):
    v = (0.52 + 0.26 * math.sin(angle * 3.1 + seed) + 0.14 * math.sin(angle * 7.3 + seed * 1.7)
         + 0.08 * math.sin(angle * 15.7 + seed * 2.9))
    return max(0.0, min(1.0, v))


# ------------------------------------------------------------------ 장면 설정
class Scene:
    def __init__(self, kind, weather, speed_kmh, s0, lateral=0.0):
        self.kind = kind          # "city_bridge" | "mountain"
        self.weather = weather    # "rain" | "snow"
        self.speed = speed_kmh / 3.6
        self.s = s0
        self.lateral = lateral


def palette(weather):
    if weather == "rain":
        return dict(
            sky_top=hexc("070B14"), sky_bottom=hexc("22303F"),
            grass=hexc("1A2A23"), grass_dark=hexc("121D18"),
            asphalt=hexc("2A2F39"), shoulder=hexc("3A414E"),
            line=hexc("E8EDF2"), median=hexc("8C939D"),
            haze=hexc("3C4E63"), water=hexc("122636"), water_shine=hexc("A9D4EC"),
            ridge_far=hexc("22313F"), ridge_mid=hexc("1B2833"), ridge_near=hexc("15202A"),
            city_far=hexc("141E2B"), city_near=hexc("0D151F"), window=hexc("FFD79A"),
            snow_cap=hexc("DCE6F0"), lamp=hexc("FFCE86"), wet=hexc("B4D8F0"),
            particle=hexc("9CC7E8"), night=True,
        )
    return dict(
        sky_top=hexc("1A2434"), sky_bottom=hexc("5A6A80"),
        grass=hexc("B9C6D4"), grass_dark=hexc("93A2B2"),
        asphalt=hexc("5C6675"), shoulder=hexc("78838F"),
        line=hexc("F8FAFC"), median=hexc("D5DBE3"),
        haze=hexc("B9C8D8"), water=hexc("6C8598"), water_shine=hexc("DCEBF6"),
        ridge_far=hexc("5D7189"), ridge_mid=hexc("49607A"), ridge_near=hexc("3A4F68"),
        city_far=hexc("54647A"), city_near=hexc("3F4F63"), window=hexc("FFE2B0"),
        snow_cap=hexc("FFFFFF"), lamp=hexc("FFE0A8"), wet=hexc("E8F1FA"),
        particle=hexc("F8FAFC"), night=False,
    )


# ------------------------------------------------------------------ 배경
def draw_sky(img, pal, scene):
    vgrad(img, 0, HORIZON + 48, pal["sky_top"], pal["sky_bottom"])


def draw_far_terrain(img, pal, scene, view):
    head = view["heading"]
    lay = layer()
    d = ImageDraw.Draw(lay)
    if scene.kind == "mountain":
        for li in range(3):
            seed = 1.7 + li * 3.9
            col = [pal["ridge_far"], pal["ridge_mid"], pal["ridge_near"]][li]
            amp = H * (0.115 + 0.035 * li)
            base_y = HORIZON + 8 + li * 4
            pts = [(-8, base_y + amp * 1.6)]
            x = -8
            while x <= W + 8:
                rel = math.atan((x - W / 2) / FOCAL)
                hn = ridge((head + rel) * (1.0 + li * 0.35), seed)
                pts.append((x, base_y - amp * (0.35 + 0.65 * hn)))
                x += 6
            pts.append((W + 8, base_y + amp * 1.6))
            d.polygon(pts, fill=col)
            # 설선
            cap = [(-8, base_y)]
            x = -8
            while x <= W + 8:
                rel = math.atan((x - W / 2) / FOCAL)
                hn = ridge((head + rel) * (1.0 + li * 0.35), seed)
                cap.append((x, base_y - amp * (0.35 + 0.65 * hn) + amp * 0.10))
                x += 6
            cap.append((W + 8, base_y))
            d.polygon(cap, fill=hexc("FFFFFF", 110))
    else:
        # 도심 스카이라인 2겹
        for li in range(2):
            dth = 0.052 - li * 0.014
            col = pal["city_far"] if li == 0 else pal["city_near"]
            i0 = math.floor((head - 0.95) / dth)
            for i in range(i0, i0 + int(1.9 / dth) + 3):
                rel = i * dth - head
                if abs(rel) > 0.95:
                    continue
                xc = W / 2 + math.tan(max(-1.2, min(1.2, rel))) * FOCAL
                u = hash01(i, 300 + li * 811)
                bw = dth * FOCAL * (0.62 + 0.3 * hash01(i, 301 + li * 811))
                hm = (16 + 96 * u * u) * (0.45 + 0.75) * (0.35 + 0.65 * (0.7 if li == 0 else 1.0))
                hp = hm * FOCAL / 820.0
                top = HORIZON - hp
                d.rectangle([xc - bw / 2, top, xc + bw / 2, HORIZON + 4], fill=col)
                if bw > 8:
                    rw = bw * (0.18 + 0.22 * hash01(i, 302 + li * 811))
                    d.rectangle([xc - rw / 2, top - hp * 0.07, xc + rw / 2, top], fill=col)
                    if li == 1 and u > 0.2:
                        for r in range(5):
                            for c in range(3):
                                if hash01(i * 29 + r, c + 7) < 0.52:
                                    continue
                                wx = xc - bw / 2 + bw * (0.16 + 0.68 * c / 2)
                                wy = top + hp * (0.16 + 0.72 * r / 4)
                                d.rectangle([wx - bw * 0.055, wy, wx + bw * 0.055, wy + hp * 0.035],
                                            fill=pal["window"])
    stamp(img, lay)


def draw_ground(img, pal, scene):
    vgrad(img, HORIZON, H, pal["haze"], pal["grass_dark"])
    vgrad(img, HORIZON + H * 0.10, H, hexc("000000", 0), pal["grass"])


def draw_water(img, pal, scene, t):
    if scene.kind != "city_bridge":
        return
    lay = layer()
    d = ImageDraw.Draw(lay)
    for side in (-1, 1):
        x0 = W / 2 if side > 0 else 0
        wd = W / 2
        vgrad(lay, HORIZON + 2, H, mix(pal["water"], hexc("FFFFFF", 255), 0.18),
              mix(pal["water"], hexc("000000", 255), 0.25), x0, x0 + wd)
        for k in range(30):
            f = (k + 1) / 30.0
            y = HORIZON + 2 + (H - HORIZON - 2) * (f * f)
            ln = (12 + 150 * f) * (0.6 + 0.6 * hash01(k + side * 13, 41))
            ph = t * (0.5 + 0.9 * f) + k * 0.61 + side
            x = x0 + wd * 0.5 + math.sin(ph) * wd * 0.36
            d.line([x - ln / 2, y, x + ln / 2, y], fill=pal["water_shine"], width=max(1, int(1 + 1.6 * f)))
    stamp(img, lay)


# ------------------------------------------------------------------ 도로
def road_samples(track, view):
    out = []
    ss = view["s"] - 70.0
    while ss < view["s"] + 700.0:
        lat, z = rel(track, view, ss)
        if z > 2.5:
            out.append((lat, z, ss))
        d = ss - view["s"]
        if d > 25.0 and math.cos(track.pose(ss)[2] - view["heading"]) < 0.25:
            break
        ss += 2.2 if d < 90 else (5.0 if d < 220 else (9.0 if d < 400 else 16.0))
    return out


def rel(track, view, ss):
    p = track.pose(ss)
    base = track.pose(view["s"])
    dx, dy = p[0] - base[0], p[1] - base[1]
    fx, fy = math.sin(base[2]), math.cos(base[2])
    rx, ry = math.cos(base[2]), -math.sin(base[2])
    return (dx * rx + dy * ry - view["lateral"], dx * fx + dy * fy + BACK)


def draw_road(img, pal, scene, track, view, samples):
    half = ROAD_W / 2
    lay = layer()
    d = ImageDraw.Draw(lay)
    for i in range(len(samples) - 2, -1, -1):
        a, b = samples[i], samples[i + 1]
        d.polygon([
            (sx(a[0] - half - 1.3, a[1]), gy(a[1])), (sx(a[0] + half + 1.3, a[1]), gy(a[1])),
            (sx(b[0] + half + 1.3, b[1]), gy(b[1])), (sx(b[0] - half - 1.3, b[1]), gy(b[1])),
        ], fill=pal["shoulder"])
    stamp(img, lay)

    lay = layer()
    d = ImageDraw.Draw(lay)
    for i in range(len(samples) - 2, -1, -1):
        a, b = samples[i], samples[i + 1]
        d.polygon([
            (sx(a[0] - half, a[1]), gy(a[1])), (sx(a[0] + half, a[1]), gy(a[1])),
            (sx(b[0] + half, b[1]), gy(b[1])), (sx(b[0] - half, b[1]), gy(b[1])),
        ], fill=pal["asphalt"])
    stamp(img, lay)

    # ---- 날씨 노면
    if scene.weather == "rain":
        lay = layer()
        top = hexc("B4D8F0", 70)
        bot = hexc("B4D8F0", 0)
        vgrad(lay, HORIZON, H * 0.95, top, bot)
        # 도로 영역만 남기도록 마스크
        mask = Image.new("L", (W, H), 0)
        dm = ImageDraw.Draw(mask)
        for i in range(len(samples) - 2, -1, -1):
            a, b = samples[i], samples[i + 1]
            dm.polygon([
                (sx(a[0] - half, a[1]), gy(a[1])), (sx(a[0] + half, a[1]), gy(a[1])),
                (sx(b[0] + half, b[1]), gy(b[1])), (sx(b[0] - half, b[1]), gy(b[1])),
            ], fill=255)
        lay.putalpha(Image.composite(lay.getchannel("A"), Image.new("L", (W, H), 0), mask))
        stamp(img, lay)
        # 물웅덩이
        lay = layer()
        d = ImageDraw.Draw(lay)
        ss = view["s"] + 14
        for k in range(16):
            u = hash01(k, 501)
            z = rel(track, view, ss)[1]
            if z > 8:
                lat = rel(track, view, ss)[0] + (hash01(k, 502) - 0.5) * 4.0
                x = sx(lat, z)
                pw = (1.6 + 1.8 * u) * ppm(z) * 0.8
                ph = (0.35 + 0.3 * u) * ppm(z) * 0.8
                d.ellipse([x - pw, gy(z) - ph, x + pw, gy(z) + ph], fill=hexc("0E2233", 120))
                d.ellipse([x - pw * 0.6, gy(z) - ph * 0.45, x + pw * 0.6, gy(z) + ph * 0.15],
                          fill=with_a(pal["water_shine"], 70))
            ss += 14 + 9 * u
        stamp(img, lay)
    else:
        lay = layer()
        d = ImageDraw.Draw(lay)
        for i in range(len(samples) - 2, -1, -1):
            a, b = samples[i], samples[i + 1]
            d.polygon([
                (sx(a[0] - half, a[1]), gy(a[1])), (sx(a[0] + half, a[1]), gy(a[1])),
                (sx(b[0] + half, b[1]), gy(b[1])), (sx(b[0] - half, b[1]), gy(b[1])),
            ], fill=hexc("EDF3FA", 205))
        # 바퀴 자국
        for lane in range(LANES):
            c = -half + LANE_W * (lane + 0.5)
            for side in (-1, 1):
                o = c + side * LANE_W * 0.24
                for i in range(len(samples) - 2, -1, -1):
                    a, b = samples[i], samples[i + 1]
                    d.polygon([
                        (sx(a[0] + o - 0.28, a[1]), gy(a[1])), (sx(a[0] + o + 0.28, a[1]), gy(a[1])),
                        (sx(b[0] + o + 0.28, b[1]), gy(b[1])), (sx(b[0] + o - 0.28, b[1]), gy(b[1])),
                    ], fill=hexc("8C9BAB", 110))
        stamp(img, lay)

    # ---- 가장자리 실선 / 차선 점선 / 중앙분리대
    lay = layer()
    d = ImageDraw.Draw(lay)
    for i in range(len(samples) - 1):
        a, b = samples[i], samples[i + 1]
        for side in (-1, 1):
            o = side * half
            d.polygon([
                (sx(a[0] + o - side * 0.20, a[1]), gy(a[1])), (sx(a[0] + o + side * 0.20, a[1]), gy(a[1])),
                (sx(b[0] + o + side * 0.20, b[1]), gy(b[1])), (sx(b[0] + o - side * 0.20, b[1]), gy(b[1])),
            ], fill=pal["line"])
    stamp(img, lay)

    lay = layer()
    d = ImageDraw.Draw(lay)
    for lane in range(1, LANES):
        off = -half + LANE_W * lane
        for i in range(len(samples) - 1):
            a, b = samples[i], samples[i + 1]
            sm = (a[2] + b[2]) / 2
            if ((sm % 12) + 12) % 12 > 7:
                continue
            d.polygon([
                (sx(a[0] + off - 0.085, a[1]), gy(a[1])), (sx(a[0] + off + 0.085, a[1]), gy(a[1])),
                (sx(b[0] + off + 0.085, b[1]), gy(b[1])), (sx(b[0] + off - 0.085, b[1]), gy(b[1])),
            ], fill=pal["line"])
    stamp(img, lay)

    # 중앙분리대
    lay = layer()
    d = ImageDraw.Draw(lay)
    for i in range(len(samples) - 1):
        a, b = samples[i], samples[i + 1]
        d.polygon([
            (sx(a[0] - half - 0.5, a[1]), gy(a[1])), (sx(a[0] - half, a[1]), gy(a[1])),
            (sx(b[0] - half, b[1]), gy(b[1])), (sx(b[0] - half - 0.5, b[1]), gy(b[1])),
        ], fill=pal["median"])
    stamp(img, lay)


def draw_headlight(img, pal, scene, view):
    zn = BACK + 2.6
    lay = layer()
    d = ImageDraw.Draw(lay)
    base_a = 26 if scene.weather == "rain" else (30 if scene.weather == "snow" else 16)
    for k, (f0, f1, a) in enumerate(((0.0, 0.45, 1.0), (0.35, 0.75, 0.55), (0.65, 1.0, 0.22))):
        z0 = zn + 20 * f0
        z1 = zn + 20 * f1
        h0 = 0.6 + (5.2 - 0.6) * f0
        h1 = 0.6 + (5.2 - 0.6) * f1
        d.polygon([(sx(-h0, z0), gy(z0)), (sx(h0, z0), gy(z0)),
                   (sx(h1, z1), gy(z1)), (sx(-h1, z1), gy(z1))],
                  fill=hexc("FFD79A", int(base_a * a)))
    stamp(img, lay)


# ------------------------------------------------------------------ 도로변
def draw_props(img, pal, scene, track, view, t):
    lay = layer()
    d = ImageDraw.Draw(lay)
    half = ROAD_W / 2
    s = view["s"]
    if scene.kind == "city_bridge":
        # 교량 난간 + 기둥
        k = math.floor((s + 3) / 8)
        for i in range(46):
            ss0 = (k + i) * 8.0
            ss1 = ss0 + 8.0
            z0, z1 = rel(track, view, ss0)[1], rel(track, view, ss1)[1]
            if z0 < 14 or z0 > 340:
                continue
            for side in (-1, 1):
                l0 = rel(track, view, ss0)[0] + side * (half + 1.1)
                l1 = rel(track, view, ss1)[0] + side * (half + 1.1)
                x0, x1 = sx(l0, z0), sx(l1, z1)
                y0, y1 = gy(z0), gy(z1)
                top0 = y0 - 1.15 * ppm(z0)
                top1 = y1 - 1.15 * ppm(z1)
                d.polygon([(x0, top0), (x1, top1), (x1, y1), (x0, y0)], fill=hexc("9AA6B4", 150))
                if i % 2 == 0:
                    d.line([x0, y0, x0, top0], fill=hexc("CBD5E1", 210), width=max(1, int(0.30 * ppm(z0))))
        # 가로등
        for i in range(10):
            ss = (math.floor((s + 12) / 46) + i) * 46 + 8
            z = rel(track, view, ss)[1]
            if z < 30 or z > 420:
                continue
            side = 1 if i % 2 == 0 else -1
            lat = rel(track, view, ss)[0] + side * (half + 2.4)
            x = sx(lat, z)
            y = gy(z)
            ph = 9.4 * ppm(z)
            aw = 2.6 * ppm(z)
            d.line([x, y, x, y - ph], fill=hexc("3A4250"), width=max(1, int(0.18 * ppm(z))))
            d.line([x, y - ph, x - side * aw, y - ph * 0.985], fill=hexc("3A4250"), width=max(1, int(0.14 * ppm(z))))
            r = max(2, int(0.42 * ppm(z)))
            gr = min(r * 4, H * 0.022)
            d.ellipse([x - side * aw - gr, y - ph * 0.97 - gr,
                       x - side * aw + gr, y - ph * 0.97 + gr], fill=hexc("FFCE86", 40))
            d.ellipse([x - side * aw - r, y - ph * 0.97 - r,
                       x - side * aw + r, y - ph * 0.97 + r], fill=hexc("FFE7B8", 235))
    else:
        # 가로수 + 가로등 + 눈더미
        for i in range(34):
            ss = (math.floor((s + 6) / 15) + i - 1) * 15 + hash01(i, 11) * 9
            z = rel(track, view, ss)[1]
            if z < 26 or z > 300:
                continue
            side = 1 if i % 2 == 0 else -1
            off = half + 5 + hash01(i, 12) * 16
            lat = rel(track, view, ss)[0] + side * off
            x, y = sx(lat, z), gy(z)
            p = ppm(z)
            th = 7.5 * p
            tw = max(1, int(0.22 * p))
            d.line([x, y, x, y - th * 0.45], fill=hexc("3A2A1E"), width=tw)
            cr = min(th * 0.30, H * 0.055)
            d.ellipse([x - cr, y - th * 0.45 - cr * 1.3, x + cr, y - th * 0.45 + cr * 0.7], fill=hexc("22502F"))
            d.ellipse([x - cr * 1.1, y - th * 0.45 - cr * 1.1, x + cr * 0.3, y - th * 0.45 + cr * 0.2], fill=hexc("2B6340"))
            d.ellipse([x - cr * 0.55, y - th * 0.45 - cr * 1.35, x + cr * 0.35, y - th * 0.45 - cr * 0.45],
                      fill=hexc("F2F7FC", 200))
        for i in range(10):
            ss = (math.floor((s + 12) / 46) + i) * 46 + 8
            z = rel(track, view, ss)[1]
            if z < 30 or z > 420:
                continue
            side = 1 if i % 2 == 0 else -1
            lat = rel(track, view, ss)[0] + side * (half + 2.4)
            x, y = sx(lat, z), gy(z)
            ph = 9.4 * ppm(z)
            d.line([x, y, x, y - ph], fill=hexc("4A5464"), width=max(1, int(0.18 * ppm(z))))
            r = max(2, int(0.4 * ppm(z)))
            d.ellipse([x - r, y - ph - r, x + r, y - ph + r], fill=hexc("FFE0A8", 220))
        # 눈더미
        for i in range(30):
            ss = (math.floor((s + 2) / 10) + i) * 10.0
            z = rel(track, view, ss)[1]
            if z < 10 or z > 260:
                continue
            for side in (-1, 1):
                lat = rel(track, view, ss)[0] + side * (half + 0.9)
                x, y = sx(lat, z), gy(z)
                wd = 1.5 * ppm(z) * (0.7 + 0.5 * hash01(i, side + 3))
                ht = 0.55 * ppm(z)
                d.ellipse([x - wd / 2, y - ht, x + wd / 2, y + ht], fill=hexc("FFFFFF", 235))
    stamp(img, lay)


# ------------------------------------------------------------------ 차량
def car_colors(seed):
    cols = ["#E5E7EB", "#9CA3AF", "#374151", "#1D4ED8", "#B91C1C", "#0F766E", "#7C3AED", "#CA8A04"]
    c = cols[seed % len(cols)].lstrip("#")
    return hexc(c)


def draw_car(img, scene, lat, z, length, width, body, kind="sedan", clip_back=True, brake=True, player=False):
    zf = z + length / 2
    clip = BACK if clip_back else NEAR_CLIP
    if zf < clip:
        return
    zr = max(z - length / 2, clip)
    if zf - zr < 0.05:
        return
    p = ppm(zr)
    yb = gy(zr)
    x0, x1 = sx(lat - width / 2, zr), sx(lat + width / 2, zr)
    lay = layer()
    d = ImageDraw.Draw(lay)

    truck = kind == "truck"
    bus = kind == "bus"
    body_h = (3.1 if truck else (3.05 if bus else 1.42)) * p
    deck = (1.06 if truck else (3.05 if bus else 1.42)) * p

    # 그림자
    d.ellipse([x0 - 0.3 * p, yb - 0.2 * p, x1 + 0.3 * p, yb + 0.35 * p], fill=hexc("000000", 90))

    if truck or bus:
        top = yb - body_h
        d.rounded_rectangle([x0, top, x1, yb], radius=max(2, int(0.16 * p)), fill=body)
        d.rectangle([x0 + 0.06 * p, top + body_h * 0.16, x1 - 0.06 * p, top + body_h * 0.30],
                    fill=hexc("000000", 40))
        # 후면 창
        d.rounded_rectangle([x0 + 0.25 * p, top + 0.25 * p, x1 - 0.25 * p, top + body_h * 0.42],
                            radius=max(2, int(0.1 * p)), fill=hexc("2C4763"))
        # 테두리 리브
        for k in range(1, 7):
            xx = x0 + (x1 - x0) * k / 7
            d.line([xx, top + 0.1 * p, xx, yb - 0.1 * p], fill=hexc("000000", 45), width=max(1, int(0.03 * p)))
    else:
        deck_y = yb - 1.42 * p
        d.rounded_rectangle([x0, deck_y, x1, yb], radius=max(2, int(0.2 * p)), fill=body)
        # 캐빈(지붕)
        cab_x0 = x0 + (x1 - x0) * 0.12
        cab_x1 = x1 - (x1 - x0) * 0.12
        cab_top = deck_y - 0.44 * p
        d.polygon([(cab_x0, deck_y + 2), (cab_x0 + (cab_x1 - cab_x0) * 0.12, cab_top),
                   (cab_x1 - (cab_x1 - cab_x0) * 0.12, cab_top), (cab_x1, deck_y + 2)],
                  fill=mix(body, hexc("FFFFFF", 255), 0.10))
        # 뒷유리
        d.polygon([(cab_x0 + (cab_x1 - cab_x0) * 0.16, cab_top + 0.06 * p),
                   (cab_x1 - (cab_x1 - cab_x0) * 0.16, cab_top + 0.06 * p),
                   (cab_x1 - (cab_x1 - cab_x0) * 0.06, deck_y - 0.04 * p),
                   (cab_x0 + (cab_x1 - cab_x0) * 0.06, deck_y - 0.04 * p)],
                  fill=hexc("0B1826"))
        # 범퍼
        d.rectangle([x0 + 0.03 * p, yb - 0.38 * p, x1 - 0.03 * p, yb], fill=mix(body, hexc("000000", 255), 0.45))
        # 번호판
        d.rounded_rectangle([sx(lat - 0.26, zr), yb - 0.46 * p, sx(lat + 0.26, zr), yb - 0.30 * p],
                            radius=2, fill=hexc("E7ECF3"))

    # 후미등 + 번호판
    ly0 = yb - (deck if not (truck or bus) else body_h * 0.34)
    for side in (-1, 1):
        cx = sx(lat + side * (width / 2 - 0.28), zr)
        d.rounded_rectangle([cx - 0.20 * p, ly0 - 0.16 * p, cx + 0.20 * p, ly0],
                            radius=max(1, int(0.05 * p)), fill=hexc("FF2D55"))
    stamp(img, lay)

    # 젖은 노면 반사
    if scene.weather == "rain":
        lay = layer()
        d = ImageDraw.Draw(lay)
        pn = ppm(max(zr - 0.4, 3.0))
        pf = ppm(max(zr - 4.2, 3.0))
        d.polygon([
            (sx(lat - width * 0.55, zr), yb), (sx(lat + width * 0.55, zr), yb),
            (sx(lat + width * 1.1, max(zr - 4.2, 3.0)), gy(max(zr - 4.2, 3.0))),
            (sx(lat - width * 1.1, max(zr - 4.2, 3.0)), gy(max(zr - 4.2, 3.0))),
        ], fill=hexc("FF3B4E", 60))
        stamp(img, lay)


# ------------------------------------------------------------------ 날씨
def draw_rain(img, pal, scene, t):
    lay = layer()
    d = ImageDraw.Draw(lay)
    for count, ln, wd, spd, alpha, slant, seed in (
        (130, 9, 1, 620, 52, -0.10, 101),
        (86, 20, 2, 1050, 88, -0.14, 211),
        (40, 44, 3, 1750, 120, -0.18, 307),
    ):
        for i in range(count):
            u, v = hash01(i, seed), hash01(i, seed + 1)
            y = (t * spd + v * (H + ln * 3)) % (H + ln * 2) - ln * 2
            x = (u * (W + 260) + t * 60 * -slant * 6) % (W + 260) - 130
            x = (x % W + W) % W
            d.line([x, y, x + ln * slant, y + ln], fill=with_a(pal["particle"], alpha), width=wd)
    stamp(img, lay)

    # 앞유리 빗방울 + 와이퍼
    lay = layer()
    d = ImageDraw.Draw(lay)
    angle = -1.92 + 0.62 * math.sin(2 * math.pi * t * 0.42)
    pivots = [(W * 0.20, H * 1.04), (W * 0.56, H * 1.04)]
    blade = H * 0.80
    for i in range(86):
        u, v = hash01(i, 111), hash01(i, 112)
        r = 1.5 + 4.5 * u * u
        x = u * W
        y = (v * H + t * (8 + 22 * u)) % H
        wiped = False
        for (px_, py_) in pivots:
            dx, dy = x - px_, y - py_
            if math.hypot(dx, dy) > blade:
                continue
            a = math.atan2(dy, dx)
            dd = a - angle
            while dd > math.pi:
                dd -= 2 * math.pi
            while dd < -math.pi:
                dd += 2 * math.pi
            if abs(dd) < 0.07:
                wiped = True
                break
        if wiped:
            continue
        d.ellipse([x - r, y - r, x + r, y + r], fill=hexc("CFE6F6", 80))
        d.ellipse([x - r * 0.4, y - r * 0.6, x + r * 0.4, y + r * 0.2], fill=hexc("FFFFFF", 110))
        if u > 0.7:
            d.line([x, y, x, y + r * (3 + 4 * u)], fill=hexc("CFE6F6", 40), width=max(1, int(r * 0.5)))
    for (px_, py_) in pivots:
        tx = px_ + blade * math.cos(angle)
        ty = py_ + blade * math.sin(angle)
        d.line([px_, py_, tx, ty], fill=hexc("0F141B", 220), width=max(3, int(H * 0.006)))
        d.line([px_, py_, tx, ty], fill=hexc("E7EDF5", 80), width=max(1, int(H * 0.0018)))
    stamp(img, lay)


def draw_snow(img, pal, scene, t):
    lay = layer()
    d = ImageDraw.Draw(lay)
    for count, r0, spd, drift, alpha, seed in (
        (95, 1.4, 54, 7, 120, 601),
        (62, 2.6, 104, 12, 168, 701),
        (26, 5.0, 176, 18, 205, 809),
    ):
        for i in range(count):
            u, v = hash01(i, seed), hash01(i, seed + 1)
            r = r0 * (0.7 + 0.6 * hash01(i, seed + 2))
            y = (t * spd + v * (H + 80)) % (H + 60) - 30
            sway = math.sin(t * (0.9 + 0.5 * u) + i * 0.7) * drift
            x = (u * (W + 60) + sway) % (W + 60) - 30
            spin = 0.42 + 0.58 * abs(math.cos(t * (1.4 + u * 1.1) + i * 0.9))
            d.ellipse([x - r * spin, y - r, x + r * spin, y + r], fill=with_a(pal["particle"], alpha))
    stamp(img, lay)
    # 눈보라 안개
    vgrad(img, HORIZON - H * 0.02, HORIZON + H * 0.10, hexc("B9C8D8", 0), hexc("C9D6E4", 38))


def vignette(img, strength=1.0):
    lay = layer()
    arr = np.zeros((H, W, 4), dtype=np.uint8)
    xs = np.linspace(-1, 1, W)[None, :]
    ys = np.linspace(-1, 1, H)[:, None]
    e = np.clip((np.abs(xs) ** 2 + np.abs(ys) ** 2) - 0.55, 0, 2) * 0.55
    arr[:, :, 3] = (e * 255 * 0.5 * strength).clip(0, 255).astype(np.uint8)
    lay = Image.fromarray(arr, "RGBA")
    stamp(img, lay)


# ------------------------------------------------------------------ HUD: 미니맵
def draw_navmap(img, track, view, scene, pal, t, x0, y0, w, h):
    lay = layer()
    d = ImageDraw.Draw(lay)
    d.rounded_rectangle([x0, y0, x0 + w, y0 + h], radius=w * 0.10, fill=hexc("0A1018", 245))
    map_bottom = y0 + h * 0.76
    vgrad(img, y0, map_bottom, hexc("101A26"), hexc("0A121B"), x0, x0 + w)
    p = (map_bottom - y0) * 0.62 / 320.0
    ax, ay = x0 + w / 2, y0 + (map_bottom - y0) * 0.80
    base = track.pose(view["s"])
    pts = []
    ss = view["s"] - 60
    while ss < view["s"] + 340:
        q = track.pose(ss)
        dx, dy = q[0] - base[0], q[1] - base[1]
        fx, fy = math.sin(base[2]), math.cos(base[2])
        rx, ry = math.cos(base[2]), -math.sin(base[2])
        lat = dx * rx + dy * ry - view["lateral"]
        ahead = dx * fx + dy * fy
        pts.append((ax + lat * p, ay - ahead * p))
        ss += 6
    # 도로
    d.line(pts, fill=hexc("04080D", 230), width=int(w * 0.052) + 4, joint="curve")
    d.line(pts, fill=hexc("46566B"), width=int(w * 0.036) + 3, joint="curve")
    d.line(pts, fill=hexc("D7E2EE"), width=int(w * 0.018) + 2, joint="curve")
    # 점선
    for i in range(0, len(pts) - 1, 3):
        d.line([pts[i], pts[i + 1]], fill=hexc("7F93A8", 140), width=2)
    # 차량 점
    for (ds, lane, col) in scene.preview_traffic_map:
        q = track.pose(view["s"] + ds)
        dx, dy = q[0] - base[0], q[1] - base[1]
        fx, fy = math.sin(base[2]), math.cos(base[2])
        rx, ry = math.cos(base[2]), -math.sin(base[2])
        lat = dx * rx + dy * ry + (-ROAD_W / 2 + LANE_W * (lane + 0.5)) - view["lateral"]
        ahead = dx * fx + dy * fy
        cx, cy = ax + lat * p, ay - ahead * p
        if y0 < cy < map_bottom:
            d.ellipse([cx - 4, cy - 4, cx + 4, cy + 4], fill=col)
    # 목적지 깃발(도로 끝)
    q = track.pose(track.length)
    dx, dy = q[0] - base[0], q[1] - base[1]
    fx, fy = math.sin(base[2]), math.cos(base[2])
    rx, ry = math.cos(base[2]), -math.sin(base[2])
    ey = ay - (dx * fx + dy * fy) * p
    ex = ax + (dx * rx + dy * ry - view["lateral"]) * p
    if not (y0 + 6 < ey < map_bottom - 4):
        ex = max(x0 + w * 0.15, min(x0 + w * 0.85, ex))
        ey = map_bottom - w * 0.05
        d.line([ex - w * 0.04, ey + w * 0.05, ex, ey, ex + w * 0.04, ey + w * 0.05],
               fill=hexc("34D399"), width=3)
    # 내 차 화살표
    d.polygon([(ax, ay - w * 0.055), (ax - w * 0.040, ay + w * 0.040),
               (ax, ay + w * 0.018), (ax + w * 0.040, ay + w * 0.040)], fill=hexc("0B1119"))
    d.polygon([(ax, ay - w * 0.044), (ax - w * 0.031, ay + w * 0.030),
               (ax, ay + w * 0.011), (ax + w * 0.031, ay + w * 0.030)], fill=hexc("22D3EE"))
    # 다음 커브 배지
    bw, bh = w * 0.94, h * 0.13
    bx, by = x0 + w * 0.03, y0 + h * 0.03
    d.rounded_rectangle([bx, by, bx + bw, by + bh], radius=bh * 0.30, fill=hexc("0A0F16", 230))
    d.rounded_rectangle([bx, by, bx + bw, by + bh], radius=bh * 0.30, outline=hexc("FFB020"), width=3)
    d.text((bx + bh * 0.28, by + bh * 0.16), scene.preview_curve_text, font=font(int(bh * 0.5)),
           fill=hexc("FFB020"))
    d.text((bx + bw * 0.58, by + bh * 0.30), scene.preview_curve_sub, font=font(int(bh * 0.32)),
           fill=hexc("9FB3C8"))
    # 하단 정보
    d.rectangle([x0, map_bottom, x0 + w, y0 + h], fill=hexc("0A1018", 250))
    d.text((x0 + w * 0.05, map_bottom + (y0 + h - map_bottom) * 0.14), scene.preview_zone,
           font=font(int(h * 0.030)), fill=hexc("B7C6D6"))
    d.text((x0 + w * 0.05, map_bottom + (y0 + h - map_bottom) * 0.52), scene.preview_hint,
           font=font(int(h * 0.032)), fill=hexc("E7EFF8"))
    d.text((x0 + w * 0.52, map_bottom + (y0 + h - map_bottom) * 0.52), scene.preview_remain,
           font=font(int(h * 0.032)), fill=hexc("9FB3C8"))
    # 축척 막대
    sy = y0 + h - h * 0.03
    d.line([x0 + w * 0.62, sy, x0 + w * 0.62 + 90 * p, sy], fill=hexc("5A6B7D"), width=3)
    d.text((x0 + w * 0.62 + 90 * p + 4, sy - h * 0.026), "100m", font=font(int(h * 0.022)),
           fill=hexc("7B8B9D"))
    d.rounded_rectangle([x0, y0, x0 + w, y0 + h], radius=w * 0.10, outline=hexc("2C3A4A"), width=3)
    stamp(img, lay)


# ------------------------------------------------------------------ HUD: 룸미러
def draw_mirror(img, track, view, scene, pal, t, x0, y0, w, h):
    """룸미러: 뒤쪽 도로를 작은 카메라로 투영해 그린다."""
    road_w = ROAD_W
    mf = w * 0.94 * BACK / road_w
    mh = h * 0.215
    ma = (h * 0.735 - mh) * BACK

    def msx(lat, z):
        return w / 2 + lat * mf / z

    def mgy(z):
        return mh + ma / z

    def mppm(z):
        return mf / z

    vi = Image.new("RGBA", (w, h), hexc("7E93AB"))
    dv = ImageDraw.Draw(vi)
    dv.rectangle([0, mh, w, h], fill=hexc("3F4C3E"))
    base = track.pose(view["s"])
    fx, fy = math.sin(base[2]), math.cos(base[2])
    rx, ry = math.cos(base[2]), -math.sin(base[2])
    pts = []
    ss = view["s"] - 3
    while ss > view["s"] - 320 and ss > 0:
        q = track.pose(ss)
        dx, dy = q[0] - base[0], q[1] - base[1]
        behind = -(dx * fx + dy * fy)
        lat = dx * rx + dy * ry - view["lateral"]
        pts.append((lat, behind + BACK))
        ss -= 3 if ss > view["s"] - 90 else 9
    half = road_w / 2
    for (o0, o1, col) in ((-half - 1.1, half + 1.1, "4A5563"), (-half, half, "3B414B")):
        for i in range(len(pts) - 1):
            a, b = pts[i], pts[i + 1]
            dv.polygon([(msx(a[0] + o0, a[1]), mgy(a[1])), (msx(a[0] + o1, a[1]), mgy(a[1])),
                        (msx(b[0] + o1, b[1]), mgy(b[1])), (msx(b[0] + o0, b[1]), mgy(b[1]))],
                       fill=hexc(col))
    for i in range(len(pts) - 1):
        a, b = pts[i], pts[i + 1]
        for lane in range(1, LANES):
            off = -half + LANE_W * lane
            if (((a[1] - BACK) % 12) + 12) % 12 > 7:
                continue
            dv.polygon([(msx(a[0] + off - 0.08, a[1]), mgy(a[1])), (msx(a[0] + off + 0.08, a[1]), mgy(a[1])),
                        (msx(b[0] + off + 0.08, b[1]), mgy(b[1])), (msx(b[0] + off - 0.08, b[1]), mgy(b[1]))],
                       fill=hexc("DDE5EE", 190))
    # 뒤 차량
    for (ds, lane, col, kind) in sorted(scene.preview_mirror_cars, reverse=True):
        z = ds + BACK
        lat = -ROAD_W / 2 + LANE_W * (lane + 0.5) + scene.preview_mirror_shift
        p_ = mppm(z)
        cx, cy = msx(lat, z), mgy(z)
        bw, bh = 2.0 * p_, (3.0 if kind in ("truck", "bus") else 1.45) * p_
        if z < 6:
            continue
        dv.ellipse([cx - bw * 0.7, cy - bh * 0.1, cx + bw * 0.7, cy + bh * 0.3], fill=hexc("000000", 90))
        dv.rounded_rectangle([cx - bw / 2, cy - bh, cx + bw / 2, cy], radius=bw * 0.14, fill=hexc(col))
        if kind in ("truck", "bus"):
            dv.rounded_rectangle([cx - bw * 0.46, cy - bh * 1.6, cx + bw * 0.46, cy - bh * 0.98],
                                 radius=bw * 0.06, fill=hexc(col))
        else:
            dv.rounded_rectangle([cx - bw * 0.34, cy - bh * 1.34, cx + bw * 0.34, cy - bh * 0.94],
                                 radius=bw * 0.08, fill=hexc("162230"))
        for side in (-1, 1):
            dv.ellipse([cx + side * bw * 0.32 - max(2, bw * 0.09), cy - bh * 0.62,
                        cx + side * bw * 0.32 + max(2, bw * 0.09), cy - bh * 0.42], fill=hexc("FF4D5E"))
    # 내 차 실루엣(아래쪽)
    dv.rounded_rectangle([w * 0.16, h * 0.80, w * 0.84, h + 4], radius=w * 0.05, fill=hexc("0E141C"))
    # 유리 물기
    if scene.weather == "rain":
        for i in range(16):
            u, v = hash01(i, 921), hash01(i, 922)
            r = 1.5 + 3 * u
            yy = (v * h * 0.9 + t * 6) % h
            dv.ellipse([u * w - r, yy - r, u * w + r, yy + r], fill=hexc("D6E8F6", 60))
    if scene.weather == "snow":
        vi = Image.alpha_composite(vi, Image.new("RGBA", (w, h), hexc("E9F1FA", 30)))
    # 모서리를 둥글게 잘라 붙인다
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w - 1, h - 1], radius=h * 0.22, fill=255)
    a = vi.getchannel("A")
    vi.putalpha(Image.composite(a, Image.new("L", (w, h), 0), mask))
    img.paste(vi, (x0, y0), vi)
    # 틀 테두리
    lay = layer()
    d = ImageDraw.Draw(lay)
    if scene.preview_mirror_warn:
        d.rounded_rectangle([x0 + 1, y0 + 1, x0 + w - 1, y0 + h - 1], radius=h * 0.22,
                            outline=hexc("FF3B4E", 200), width=max(2, int(h * 0.05)))
    d.rounded_rectangle([x0, y0, x0 + w, y0 + h], radius=h * 0.22, outline=hexc("39434F"),
                        width=max(2, int(h * 0.030)))
    stamp(img, lay)


# ------------------------------------------------------------------ HUD 나머지
def draw_hud(img, scene, track, view, pal, t):
    d = ImageDraw.Draw(img)
    # 속도
    d.text((40, 24), str(int(round(scene.speed * 3.6))), font=font(96), fill=hexc("F2F7FC"))
    d.text((196, 76), "km/h", font=font(30), fill=hexc("8FA3B8"))
    for i, (txt, col) in enumerate([(scene.preview_weather_chip, hexc("67E8F9")),
                                    (scene.preview_traffic_chip, hexc("FFB020"))]):
        bx = 40 + i * 190
        d.rounded_rectangle([bx, 138, bx + 170, 176], radius=18, fill=hexc("132030", 230))
        d.text((bx + 16, 144), txt, font=font(26), fill=col)
    # 시간/일시정지
    d.text((W - 200, 40), "02:14", font=font(34), fill=hexc("F2F7FC"))
    d.text((W - 200, 82), "경과", font=font(20), fill=hexc("8FA3B8"))
    d.rounded_rectangle([W - 118, 30, W - 44, 104], radius=22, fill=hexc("132030", 220),
                        outline=hexc("2C3A4A"), width=2)
    d.text((W - 97, 50), "❚❚", font=font(30), fill=hexc("F2F7FC"))
    # 진행바
    y = 612
    d.rounded_rectangle([28, y, W - 28, y + 16], radius=8, fill=hexc("0B121B", 230))
    d.rounded_rectangle([28, y, 28 + (W - 56) * 0.42, y + 16], radius=8, fill=hexc("22D3EE"))
    d.text((28, y + 22), scene.preview_from, font=font(22), fill=hexc("8FA3B8"))
    d.text((W - 190, y + 22), scene.preview_to, font=font(22), fill=hexc("8FA3B8"))
    d.text((W / 2 - 150, y + 22), scene.preview_progress, font=font(24), fill=hexc("E7EFF8"))
    # 하단 게이지 + 버튼
    d.text((30, H - 322), "내구도 92%", font=font(22), fill=hexc("8FA3B8"))
    d.rounded_rectangle([30, H - 292, 520, H - 276], radius=8, fill=hexc("0B121B"))
    d.rounded_rectangle([30, H - 292, 30 + 490 * 0.92, H - 276], radius=8, fill=hexc("34D399"))
    d.text((560, H - 322), "니트로 64%", font=font(22), fill=hexc("8FA3B8"))
    d.rounded_rectangle([560, H - 292, W - 30, H - 276], radius=8, fill=hexc("0B121B"))
    d.rounded_rectangle([560, H - 292, 560 + 460 * 0.64, H - 276], radius=8, fill=hexc("22D3EE"))
    for (bx, lbl, sub, col) in ((30, "◀", "좌", "22D3EE"), (300, "제동", "BRAKE", "FF5A6E"),
                                (500, "니트로", "BOOST", "A78BFA"), (700, "▶", "우", "22D3EE")):
        bw = 250 if lbl in ("◀", "▶") else 180
        d.rounded_rectangle([bx, H - 230, bx + bw, H - 40], radius=36, fill=hexc("101A26", 230),
                            outline=hexc(col, 160), width=3)
        d.text((bx + bw / 2 - 20, H - 190), lbl, font=font(58), fill=hexc(col))
        d.text((bx + bw / 2 - 26, H - 96), sub, font=font(24), fill=hexc(col, 200))


# ------------------------------------------------------------------ 장면 렌더
def render(scene, out, t=3.7):
    pal = palette(scene.weather)
    track = Track(length=4200.0, amp=0.30 if scene.kind == "mountain" else 0.16,
                  wave=320.0 if scene.kind == "mountain" else 520.0)
    view = {"s": scene.s, "lateral": scene.lateral, "heading": track.pose(scene.s)[2]}
    img = Image.new("RGBA", (W, H), hexc("05070B"))
    draw_sky(img, pal, scene)
    draw_far_terrain(img, pal, scene, view)
    draw_ground(img, pal, scene)
    draw_water(img, pal, scene, t)
    samples = road_samples(track, view)
    draw_road(img, pal, scene, track, view, samples)
    draw_headlight(img, pal, scene, view)
    draw_props(img, pal, scene, track, view, t)

    # 교통 차량(먼 것부터)
    half = ROAD_W / 2
    for (ds, lane, col, kind) in sorted(scene.preview_traffic, reverse=True):
        lat = -half + LANE_W * (lane + 0.5)
        z = ds + BACK
        if z > 620:
            continue
        ln = {"sedan": 4.5, "suv": 4.9, "van": 5.5, "truck": 9.0, "bus": 11.5}[kind]
        wd = {"sedan": 1.85, "suv": 1.95, "van": 2.0, "truck": 2.4, "bus": 2.5}[kind]
        draw_car(img, scene, lat, z, ln, wd, hexc(col), kind)
    # 내 차
    draw_car(img, scene, view["lateral"] * 0 + 0.0, BACK, 4.5, 1.9, hexc("F43F5E"), "sedan",
             clip_back=False, player=True)

    if scene.weather == "rain":
        draw_rain(img, pal, scene, t)
        vignette(img, 0.6)
    else:
        draw_snow(img, pal, scene, t)
        vignette(img, 0.35)

    # HUD
    draw_navmap(img, track, view, scene, pal, t, W - 42 - 336, 186, 336, 396)
    draw_mirror(img, track, view, scene, pal, t, W // 2 - 90 - 225, 252, 450, 144)
    draw_hud(img, scene, track, view, pal, t)
    img.convert("RGB").save(out, "PNG")
    print("saved", out)


def main():
    rain = Scene("city_bridge", "rain", 126, 1500.0, lateral=-1.4)
    rain.preview_traffic = [(30, 2, "#374151", "sedan"), (78, 1, "#9CA3AF", "suv"),
                            (120, 0, "#1D4ED8", "truck"), (190, 3, "#E5E7EB", "bus"),
                            (260, 2, "#B91C1C", "sedan")]
    rain.preview_traffic_map = [(30, 2, hexc("E2E8F0")), (78, 1, hexc("E2E8F0")),
                                (120, 0, hexc("FFB020")), (190, 3, hexc("FFB020"))]
    rain.preview_mirror_cars = [(16.0, 1, "#B91C1C", "sedan"), (34.0, 2, "#E5E7EB", "truck")]
    rain.preview_mirror_shift = -0.8
    rain.preview_mirror_warn = True
    rain.preview_curve_text = "↱ 180m"
    rain.preview_curve_sub = "권장 90"
    rain.preview_zone = "🌉 교량 · 도심"
    rain.preview_hint = "▶ 한강"
    rain.preview_remain = "6.2km"
    rain.preview_weather_chip = "🌧 비"
    rain.preview_traffic_chip = "러쉬아워"
    rain.preview_from = "서울역"
    rain.preview_to = "광명역"
    rain.preview_progress = "남은 6.2km / 총 10.7km"

    snow = Scene("mountain", "snow", 98, 1200.0, lateral=1.2)
    snow.preview_traffic = [(42, 0, "#E5E7EB", "truck"), (95, 2, "#374151", "van"),
                            (150, 3, "#9CA3AF", "sedan"), (215, 1, "#0F766E", "suv")]
    snow.preview_traffic_map = [(42, 0, hexc("FFB020")), (95, 2, hexc("C084FC")),
                                (150, 3, hexc("E2E8F0"))]
    snow.preview_mirror_cars = [(14.0, 2, "#9CA3AF", "suv"), (40.0, 3, "#1D4ED8", "sedan")]
    snow.preview_mirror_shift = 0.6
    snow.preview_mirror_warn = False
    snow.preview_curve_text = "↰ 240m"
    snow.preview_curve_sub = "권장 76"
    snow.preview_zone = "⛰ 산악 능선"
    snow.preview_hint = "▶ 팔공산터널"
    snow.preview_remain = "9.4km"
    snow.preview_weather_chip = "❄ 눈"
    snow.preview_traffic_chip = "한산"
    snow.preview_from = "동성로"
    snow.preview_to = "경산"
    snow.preview_progress = "남은 9.4km / 총 16.8km"

    outdir = "/workspace/downloads"
    os.makedirs(outdir, exist_ok=True)
    render(rain, os.path.join(outdir, "highway-dash-v0.2.0-preview.png"))
    render(snow, os.path.join(outdir, "highway-dash-v0.2.0-preview-snow.png"))


if __name__ == "__main__":
    main()
