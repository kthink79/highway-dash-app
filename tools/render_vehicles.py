#!/usr/bin/env python3
"""하이웨이 대시 차량 메시 소프트웨어 렌더러 (검증용).

Gradle 단위 테스트(VehicleMeshDumpTest)가 떨어뜨린 float32 정점 더미
(`app/build/vehicle-dump/<id>.f32`, 정점 10 float = 위치3·법선3·색3·플래그1,
삼각형 3개씩)를 읽어 z-버퍼 래스터라이저로 3/4 뷰를 그린다.

사용: python3 tools/render_vehicles.py [출력폴더]
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

DUMP_DIR = os.path.join("app", "build", "vehicle-dump")
OUT_DIR = sys.argv[1] if len(sys.argv) > 1 else os.path.join("build", "vehicle-render")

W, H = 520, 360

FLAG_EMISSIVE = 2.0
FLAG_GLASS = 4.0
FLAG_CAR_PAINT = 6.0
FLAG_RUBBER = 7.0


def load(path):
    raw = np.fromfile(path, dtype="<f4")
    v = raw.reshape(-1, 10)
    if len(v) % 3 != 0:
        v = v[: len(v) - (len(v) % 3)]
    return v.reshape(-1, 3, 10)


def base_color(tri):
    """플래그별 재질 → RGB (0..1)."""
    r, g, b, flag = tri[0, 6], tri[0, 7], tri[0, 8], tri[0, 9]
    if flag == FLAG_EMISSIVE:
        return np.array([min(1.0, r * 1.4 + 0.15), min(1.0, g * 1.4 + 0.15), min(1.0, b * 1.4 + 0.15)])
    if flag == FLAG_GLASS:
        # 검은 배경에서도 창이 사라지지 않도록 살짝 밝힌 유리색
        return np.array([0.26, 0.34, 0.44])
    return np.array([r, g, b], dtype=float)


def render(tris, yaw_deg, pitch_deg=14.0, dist=9.2, target=(0, 0.78, 0), fov=30.0, size=(W, H)):
    w, h = size
    img = np.zeros((h, w, 3), dtype=np.float32)
    zbuf = np.full((h, w), 1e9, dtype=np.float32)

    yaw = math.radians(yaw_deg)
    pitch = math.radians(pitch_deg)
    tx, ty, tz = target
    # 카메라 위치(차량 기준 궤도)
    cx = tx + dist * math.cos(pitch) * math.sin(yaw)
    cy = ty + dist * math.sin(pitch)
    cz = tz + dist * math.cos(pitch) * math.cos(yaw)

    fwd = np.array([tx - cx, ty - cy, tz - cz], dtype=float)
    fwd /= np.linalg.norm(fwd)
    up = np.array([0.0, 1.0, 0.0])
    right = np.cross(fwd, up)
    right /= np.linalg.norm(right)
    upv = np.cross(right, fwd)

    f = 1.0 / math.tan(math.radians(fov) * 0.5)
    aspect = w / h

    light = np.array([-0.35, 0.82, -0.45])
    light /= np.linalg.norm(light)
    half = light + np.array([0, 0, 1.0])
    half /= np.linalg.norm(half)

    total = len(tris)
    for idx in range(total):
        tri = tris[idx]
        pos = tri[:, 0:3].astype(float)
        nrm = tri[:, 3:6].astype(float)
        # 카메라 공간
        rel = pos - np.array([cx, cy, cz])
        cam = np.stack([rel @ right, rel @ upv, rel @ fwd], axis=1)
        z = cam[:, 2]
        if np.all(z < 0.35):
            continue
        # 클립(간단히: 정점이 카메라 뒤면 그 삼각형은 버린다)
        if np.any(z < 0.35):
            continue
        sx = (cam[:, 0] * f / aspect) / z
        sy = (cam[:, 1] * f) / z
        px = (sx * 0.5 + 0.5) * w
        py = (0.5 - sy * 0.5) * h

        x0, x1 = max(int(math.floor(px.min())), 0), min(int(math.ceil(px.max())), w - 1)
        y0, y1 = max(int(math.floor(py.min())), 0), min(int(math.ceil(py.max())), h - 1)
        if x1 < x0 or y1 < y0:
            continue

        xs = np.arange(x0, x1 + 1) + 0.5
        ys = np.arange(y0, y1 + 1) + 0.5
        gx, gy = np.meshgrid(xs, ys)

        d = (px[1] - px[0]) * (py[2] - py[0]) - (px[2] - px[0]) * (py[1] - py[0])
        if abs(d) < 1e-9:
            continue
        w0 = ((px[1] - gx) * (py[2] - gy) - (px[2] - gx) * (py[1] - gy)) / d
        w1 = ((px[2] - gx) * (py[0] - gy) - (px[0] - gx) * (py[2] - gy)) / d
        w2 = 1.0 - w0 - w1
        mask = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
        if not mask.any():
            continue
        depth = w0 / z[0] + w1 / z[1] + w2 / z[2]
        depth = np.where(depth > 1e-6, 1.0 / np.maximum(depth, 1e-9), 1e9)

        sub = zbuf[y0 : y1 + 1, x0 : x1 + 1]
        hit = mask & (depth < sub)
        if not hit.any():
            continue

        n = (nrm[0] * w0[..., None] + nrm[1] * w1[..., None] + nrm[2] * w2[..., None])
        ln = np.linalg.norm(n, axis=2, keepdims=True)
        n = n / np.maximum(ln, 1e-6)

        flag = tri[0, 9]
        col = base_color(tri)
        if flag == FLAG_EMISSIVE:
            shade = np.ones_like(n[..., 0])
            spec = np.zeros_like(shade)
        elif flag == FLAG_GLASS:
            d_l = np.clip(n @ light, 0, 1)
            shade = 0.55 + 0.45 * d_l
            spec = np.clip(n @ half, 0, 1) ** 24
        elif flag == FLAG_RUBBER:
            d_l = np.clip(n @ light, 0, 1)
            shade = 0.22 + 0.62 * d_l
            spec = 0.15 * np.clip(n @ half, 0, 1) ** 8
        else:
            d_l = np.clip(n @ light, 0, 1)
            shade = 0.30 + 0.80 * d_l
            if flag == FLAG_CAR_PAINT:
                spec = 0.85 * np.clip(n @ half, 0, 1) ** 40
                # 프레넬 림
                rim = (1.0 - np.clip(-n[..., 2] * 0.0 + 1.0, 0, 1)) * 0.0
                spec = spec + rim
            else:
                spec = 0.25 * np.clip(n @ half, 0, 1) ** 16

        color = col[None, None, :] * shade[..., None] + spec[..., None]
        # 대기 톤(멀수록 배경색으로)
        fog = np.clip((depth - 8.0) / 26.0, 0, 1) * 0.55
        color = color * (1 - fog[..., None]) + np.array([0.03, 0.04, 0.06]) * fog[..., None]
        color = np.clip(color, 0, 1)

        region = img[y0 : y1 + 1, x0 : x1 + 1]
        region[hit] = color[hit]
        sub[hit] = depth[hit]

    return (img ** (1 / 1.06) * 255).astype(np.uint8)


def label(img, text):
    im = Image.fromarray(img)
    d = ImageDraw.Draw(im)
    d.text((10, 8), text, fill=(230, 236, 245))
    return im


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    if not os.path.isdir(DUMP_DIR):
        print("no dump dir:", DUMP_DIR)
        return
    files = sorted(f for f in os.listdir(DUMP_DIR) if f.endswith(".f32"))
    angles = [(35, "front-left"), (145, "rear-left"), (215, "rear-right"), (325, "front-right")]
    tiles = []
    for name in files:
        tris = load(os.path.join(DUMP_DIR, name))
        car = name[:-4]
        sub_imgs = []
        for yaw, tag in angles:
            img = render(tris, yaw)
            sub_imgs.append(label(img, f"{car}  {tag}"))
        sheet = Image.new("RGB", (W * 2, H * 2))
        for i, im in enumerate(sub_imgs):
            sheet.paste(im, ((i % 2) * W, (i // 2) * H))
        sheet.save(os.path.join(OUT_DIR, f"{car}.png"))
        tiles.append(sheet.resize((W, H)))
        print("rendered", car, len(tris), "tris")

    cols = 3
    rows = (len(tiles) + cols - 1) // cols
    contact = Image.new("RGB", (cols * W, rows * H))
    for i, im in enumerate(tiles):
        contact.paste(im, ((i % cols) * W, (i // cols) * H))
    contact.save(os.path.join(OUT_DIR, "_contact.png"))
    print("out:", OUT_DIR)


if __name__ == "__main__":
    main()
