"""Deterministic capture-condition variants of the front card, each placed in a phone-like frame.

为卡片正面生成确定性的拍摄条件变体，每张都放在类似手机画面的帧中。

Only capture conditions are simulated (placement, scale, tilt, rotation, background, blur, noise,
exposure, colour temperature, glare, JPEG). Card content is never edited and no text is drawn.
Output: <eval>/variants/vNNNN.jpg and <eval>/variants/variants.csv.
只模拟拍摄条件（摆放、缩放、透视、旋转、背景、模糊、噪声、曝光、色温、眩光、JPEG）。
从不修改卡面内容，也不绘制任何文字。
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import os

import cv2
import numpy as np

import pipeline as pl

FACTORS = ("scale", "tilt", "rotation", "gauss_blur", "motion_blur", "noise", "exposure",
           "colour_temp", "glare", "jpeg")

# Per factor, the value range for severity levels 1..3 (level 0 = baseline).
# Blur sizes are in pixels of the 856x540 rectified card, so they mean the same at any distance.
# 每个因素在严重度 1..3 下的取值范围（0 级为基线）。模糊尺寸以 856x540 矫正卡片的像素计，
# 因此在任何距离下含义相同。
LEVELS = {
    "scale": [None, (480, 560), (340, 400), (220, 280)],      # card width in frame px / 卡片在画面中的宽度
    "tilt": [None, (10, 18), (20, 30), (32, 42)],             # out-of-plane degrees / 透视倾斜角度
    "rotation": [None, (5, 10), (12, 20), (22, 35)],          # in-plane degrees / 平面内旋转角度
    "gauss_blur": [None, (0.8, 1.2), (1.6, 2.2), (2.8, 3.6)],  # sigma, card px / 卡片像素
    "motion_blur": [None, (5, 7), (10, 14), (18, 26)],        # length, card px / 长度
    "noise": [None, (5, 7), (12, 16), (24, 32)],              # sigma, 8-bit / 高斯噪声
    "exposure": [None, (0.65, 1.4), (0.42, 1.75), (0.25, 2.2)],  # gain dark/bright / 增益 暗/亮
    "colour_temp": [None, (0.12, 0.18), (0.25, 0.33), (0.40, 0.50)],  # R/B gain / 红蓝增益偏移
    "glare": [None, (0.05, 0.5), (0.09, 0.8), (0.14, 1.0)],   # radius/card w, peak / 半径与峰值
    "jpeg": [None, (60, 70), (35, 45), (12, 20)],             # quality / 质量
}


def rounded_mask(w, h, radius_frac=3.18 / 85.6):
    """ID-1 corner radius 3.18 mm. / ID-1 卡圆角半径 3.18 毫米。"""
    r = max(1, int(round(radius_frac * w)))
    m = np.zeros((h * 4, w * 4), np.uint8)
    R = r * 4
    cv2.rectangle(m, (R, 0), (w * 4 - R - 1, h * 4 - 1), 255, -1)
    cv2.rectangle(m, (0, R), (w * 4 - 1, h * 4 - R - 1), 255, -1)
    for cx, cy in ((R, R), (w * 4 - R - 1, R), (R, h * 4 - R - 1), (w * 4 - R - 1, h * 4 - R - 1)):
        cv2.circle(m, (cx, cy), R, 255, -1)
    return cv2.resize(m, (w, h), interpolation=cv2.INTER_AREA)


def background(rng, fw, fh):
    """Plain (with a soft light gradient) or noisy texture. / 纯色（带柔和光照渐变）或噪声纹理。"""
    palette = [(40, 45, 50), (70, 90, 120), (120, 120, 120), (180, 180, 175), (225, 228, 230),
               (30, 60, 110), (90, 60, 40), (200, 210, 220)]
    base = np.array(palette[rng.integers(len(palette))], np.float32)
    yy, xx = np.mgrid[0:fh, 0:fw].astype(np.float32)
    ang = rng.uniform(0, 2 * math.pi)
    grad = ((xx / fw - 0.5) * math.cos(ang) + (yy / fh - 0.5) * math.sin(ang)) * rng.uniform(0, 40)
    img = base[None, None, :] + grad[..., None]
    if rng.random() < 0.5:
        kind = "noisy"
        lo = cv2.resize(rng.normal(0, 1, (fh // 64 + 2, fw // 64 + 2, 3)).astype(np.float32),
                        (fw, fh), interpolation=cv2.INTER_CUBIC)
        mid = cv2.resize(rng.normal(0, 1, (fh // 8 + 2, fw // 8 + 2, 1)).astype(np.float32),
                         (fw, fh), interpolation=cv2.INTER_LINEAR)
        hi = rng.normal(0, 1, (fh, fw, 1)).astype(np.float32)
        img = img + lo * rng.uniform(10, 30) + mid[..., None] * rng.uniform(5, 20) + hi * rng.uniform(3, 12)
    else:
        kind = "plain"
    return np.clip(img, 0, 255), kind


def project_quad(card_w_px, cw, ch, tilt_x, tilt_y, rot, center, fw):
    """Pinhole projection of a card tilted in 3D, then rotated in plane and placed.

    针孔相机投影：先在三维中倾斜卡片，再平面内旋转并摆放。
    """
    w, h = 1.0, ch / cw
    pts = np.array([[-w / 2, -h / 2, 0], [w / 2, -h / 2, 0], [w / 2, h / 2, 0], [-w / 2, h / 2, 0]])
    ax, ay = math.radians(tilt_x), math.radians(tilt_y)
    Rx = np.array([[1, 0, 0], [0, math.cos(ax), -math.sin(ax)], [0, math.sin(ax), math.cos(ax)]])
    Ry = np.array([[math.cos(ay), 0, math.sin(ay)], [0, 1, 0], [-math.sin(ay), 0, math.cos(ay)]])
    p = pts @ (Ry @ Rx).T
    f = fw  # about 53 degrees horizontal field of view / 水平视场约 53 度
    z = f / card_w_px  # distance that gives the requested width at zero tilt / 零倾斜时得到目标宽度的距离
    xy = f * p[:, :2] / (z + p[:, 2:3])
    r = math.radians(rot)
    R2 = np.array([[math.cos(r), -math.sin(r)], [math.sin(r), math.cos(r)]])
    return (xy @ R2.T + np.asarray(center)).astype(np.float32)


def sample_params(rng, factors_levels, fw, fh):
    p = {"card_w_px": float(rng.uniform(0.55, 0.75) * fw), "tilt_x": rng.uniform(-5, 5),
         "tilt_y": rng.uniform(-5, 5), "rotation": rng.uniform(-3, 3), "gauss_sigma_card": 0.0,
         "motion_len_card": 0.0, "motion_angle": 0.0, "noise_sigma": float(rng.uniform(1, 2.5)),
         "gain": 1.0, "gamma": 1.0, "contrast": 1.0, "ct_shift": 0.0, "glare_n": 0,
         "glare_radius": 0.0, "glare_peak": 0.0, "glare_on_id": False, "jpeg_q": 95}

    def u(rng_, lohi):
        return float(rng_.uniform(*lohi))

    for f, lvl in factors_levels.items():
        lohi = LEVELS[f][lvl]
        if f == "scale":
            p["card_w_px"] = u(rng, lohi)
        elif f == "tilt":
            a = u(rng, lohi) * rng.choice([-1, 1])
            mix = rng.uniform(0, 1)
            p["tilt_x"], p["tilt_y"] = a * math.sqrt(mix), a * math.sqrt(1 - mix)
        elif f == "rotation":
            p["rotation"] = u(rng, lohi) * rng.choice([-1, 1])
        elif f == "gauss_blur":
            p["gauss_sigma_card"] = u(rng, lohi)
        elif f == "motion_blur":
            p["motion_len_card"], p["motion_angle"] = u(rng, lohi), float(rng.uniform(0, 180))
        elif f == "noise":
            p["noise_sigma"] = u(rng, lohi)
        elif f == "exposure":
            dark = rng.random() < 0.5
            p["gain"] = lohi[0] if dark else lohi[1]
            p["gain"] *= float(rng.uniform(0.95, 1.05))
            p["gamma"] = float(rng.uniform(1.0, 1.0 + 0.25 * lvl)) if dark else float(rng.uniform(1.0 - 0.15 * lvl, 1.0))
            p["contrast"] = float(rng.uniform(1.0 - 0.15 * lvl, 1.0))
        elif f == "colour_temp":
            p["ct_shift"] = u(rng, lohi) * rng.choice([-1, 1])
        elif f == "glare":
            p["glare_radius"], p["glare_peak"] = lohi[0] * float(rng.uniform(0.9, 1.1)), lohi[1]
            p["glare_n"] = 1 if lvl < 3 else 2
            p["glare_on_id"] = bool(rng.random() < 0.5)
        elif f == "jpeg":
            p["jpeg_q"] = int(rng.integers(lohi[0], lohi[1] + 1))
    return p


def render(card, id_region, p, rng, fw, fh):
    ch, cw = card.shape[:2]
    card = card.astype(np.float32)
    # Glare: additive specular blobs on the card surface (before projection).
    # 眩光：在卡面上叠加镜面高光斑（投影之前）。
    glare_centers = []
    for k in range(p["glare_n"]):
        if p["glare_on_id"] and k == 0:
            x0, y0, x1, y1 = id_region
            gx, gy = rng.uniform(x0 + 0.1 * (x1 - x0), x1 - 0.1 * (x1 - x0)), (y0 + y1) / 2
        else:
            gx, gy = rng.uniform(0.1, 0.9), rng.uniform(0.1, 0.9)
        glare_centers.append((gx, gy))
        yy, xx = np.mgrid[0:ch, 0:cw].astype(np.float32)
        r = p["glare_radius"] * cw
        sx, sy = r * rng.uniform(1.0, 1.8), r
        blob = np.exp(-(((xx - gx * cw) / sx) ** 2 + ((yy - gy * ch) / sy) ** 2))
        blob = np.clip(blob * 1.6, 0, 1)  # flat-topped like a real highlight / 平顶，类似真实高光
        card = card + blob[..., None] * p["glare_peak"] * 255
    card = np.clip(card, 0, 255)

    # Place the card fully inside the frame; shrink it if a large tilted/rotated card cannot fit.
    # 将卡片完整放入画面；若较大的倾斜或旋转卡片放不下，则逐步缩小。
    for attempt in range(400):
        if attempt and attempt % 40 == 0:
            p["card_w_px"] *= 0.92
        center = (rng.uniform(0.35, 0.65) * fw, rng.uniform(0.35, 0.65) * fh)
        quad = project_quad(p["card_w_px"], cw, ch, p["tilt_x"], p["tilt_y"], p["rotation"], center, fw)
        if quad[:, 0].min() > 0.03 * fw and quad[:, 0].max() < 0.97 * fw and \
           quad[:, 1].min() > 0.03 * fh and quad[:, 1].max() < 0.97 * fh:
            break
    else:
        raise RuntimeError("card does not fit in the frame")

    # Downscale with area averaging first so small cards are not aliased.
    # 先用区域平均缩小，避免小卡片产生混叠。
    s = p["card_w_px"] / cw
    alpha = rounded_mask(cw, ch).astype(np.float32)
    if s < 1:
        nw, nh = max(8, round(cw * s)), max(8, round(ch * s))
        card = cv2.resize(card, (nw, nh), interpolation=cv2.INTER_AREA)
        alpha = cv2.resize(alpha, (nw, nh), interpolation=cv2.INTER_AREA)
    sh, sw = card.shape[:2]

    bg, bg_kind = background(rng, fw, fh)
    M = cv2.getPerspectiveTransform(np.float32([[0, 0], [sw, 0], [sw, sh], [0, sh]]), quad)
    warped = cv2.warpPerspective(card, M, (fw, fh), flags=cv2.INTER_LINEAR)
    a = cv2.warpPerspective(alpha, M, (fw, fh), flags=cv2.INTER_LINEAR)[..., None] / 255.0
    img = warped * a + bg * (1 - a)

    # Lighting: colour temperature and exposure act on the whole scene.
    # 光照：色温与曝光作用于整个场景。
    ct = p["ct_shift"]
    img = img * np.array([1 - ct, 1.0, 1 + ct], np.float32)  # BGR: +ct = warm / 暖色
    x = np.clip(img / 255.0, 0, 1)
    x = (x ** p["gamma"]) * p["gain"]
    x = (x - 0.5) * p["contrast"] + 0.5
    img = np.clip(x, 0, 1) * 255

    # Optics: blur, sized relative to the card. / 光学：模糊，按卡片尺寸换算。
    k = p["card_w_px"] / pl.CARD_W
    if p["gauss_sigma_card"] > 0:
        img = cv2.GaussianBlur(img, (0, 0), p["gauss_sigma_card"] * k)
    if p["motion_len_card"] > 0:
        L = max(2, int(round(p["motion_len_card"] * k)))
        ker = np.zeros((L, L), np.float32)
        ker[L // 2, :] = 1
        R = cv2.getRotationMatrix2D(((L - 1) / 2, (L - 1) / 2), p["motion_angle"], 1)
        ker = cv2.warpAffine(ker, R, (L, L))
        img = cv2.filter2D(img, -1, ker / max(ker.sum(), 1e-6))

    # Sensor noise, then JPEG. / 传感器噪声，然后 JPEG 压缩。
    img = img + rng.normal(0, p["noise_sigma"], img.shape).astype(np.float32)
    img = np.clip(np.round(img), 0, 255).astype(np.uint8)
    ok, buf = cv2.imencode(".jpg", img, [cv2.IMWRITE_JPEG_QUALITY, int(p["jpeg_q"])])
    assert ok
    return buf, quad, bg_kind, float(bg.mean())


def plan(n, rng):
    """Variant list: ~8% clean, ~70% single factor x level, rest combinations of 2-3 factors.

    变体清单：约 8% 无干扰，约 70% 单因素 x 级别，其余为 2-3 个因素的组合。
    """
    n_clean = max(1, round(0.08 * n))
    per = max(1, int(0.70 * n) // (len(FACTORS) * 3))
    items = [("clean", {})] * n_clean
    for f in FACTORS:
        for lvl in (1, 2, 3):
            items += [(f, {f: lvl})] * per
    while len(items) < n:
        k = int(rng.integers(2, 4))
        fs = rng.choice(len(FACTORS), size=k, replace=False)
        items.append(("combo", {FACTORS[i]: int(rng.integers(1, 4)) for i in fs}))
    return items[:n]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("-n", type=int, default=300)
    ap.add_argument("--seed", type=int, default=20261211)
    args = ap.parse_args()

    card = cv2.imread(os.path.join(pl.EVAL_DIR, "front.png"))
    if card is None:
        raise SystemExit("front.png missing: run prepare.py first")
    with open(os.path.join(pl.EVAL_DIR, "front.json")) as f:
        id_region = json.load(f)["id_region"]
    out_dir = os.path.join(pl.EVAL_DIR, "variants")
    os.makedirs(out_dir, exist_ok=True)

    items = plan(args.n, np.random.default_rng(args.seed))
    rows = []
    for i, (factor, fl) in enumerate(items):
        rng = np.random.default_rng([args.seed, i])
        fw, fh = (1280, 720) if rng.random() < 0.5 else (1920, 1080)
        p = sample_params(rng, fl, fw, fh)
        buf, quad, bg_kind, bg_mean = render(card, id_region, p, rng, fw, fh)
        name = f"v{i:04d}.jpg"
        with open(os.path.join(out_dir, name), "wb") as f:
            f.write(buf.tobytes())
        rows.append({"variant": name, "factor": factor,
                     "levels": ";".join(f"{k}:{v}" for k, v in fl.items()),
                     "severity": max(fl.values(), default=0), "frame_w": fw, "frame_h": fh,
                     "bg": bg_kind, "bg_mean": round(bg_mean, 1),
                     **{k: (round(v, 4) if isinstance(v, float) else v) for k, v in p.items()},
                     "quad": " ".join(f"{v:.2f}" for v in quad.reshape(-1))})
    with open(os.path.join(out_dir, "variants.csv"), "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)
    print(f"{len(rows)} variants written to {out_dir} (seed {args.seed})")


if __name__ == "__main__":
    main()
