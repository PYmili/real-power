"""Generate the Power Sword 3D item model, texture atlas and particle texture.

Requires Pillow (``pip install pillow``).

Usage:
    python tools/generate_power_sword_model.py

Outputs:
    src/main/resources/assets/real-power/models/item/power_sword.json
    src/main/resources/assets/real-power/textures/item/power_sword.png          (256x256 atlas)
    src/main/resources/assets/real-power/textures/item/power_sword_particle.png (16x16)

Model conventions (verified against Minecraft 1.21.4 bytecode):
- Elements are authored vertically (blade up, y in [-16, 31]), then rotated
  -45 degrees around Z so the silhouette matches the vanilla handheld diagonal
  (handle bottom-left, tip top-right). The tip diamond is an unrotated square
  that reads as a pointed, 45-degree-rotated diamond along the diagonal blade.
- Faces are baked as element_coord / 16; ``ItemTransform.apply`` translates,
  rotates and scales, and the renderer then translates (-0.5, -0.5, -0.5) in
  the model's local space. In model units the final point is therefore:
      p = T_json + R * S * (v - (8, 8, 8))
  where T_json is the JSON translation, R = Rx*Ry*Rz (JOML rotationXYZ) and v
  is the element-space vertex after element rotation. Display translations
  below are solved with this exact formula.
"""

from __future__ import annotations

import json
import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
MODEL_PATH = ROOT / "src/main/resources/assets/real-power/models/item/power_sword.json"
TEXTURE_PATH = ROOT / "src/main/resources/assets/real-power/textures/item/power_sword.png"
PARTICLE_PATH = ROOT / "src/main/resources/assets/real-power/textures/item/power_sword_particle.png"

ATLAS = 256
PPU = 8  # texture pixels per model unit
SWORD_ROTATION = -45


def clamp01(v: float) -> float:
    return 0.0 if v < 0.0 else 1.0 if v > 1.0 else v


def lerp(a: float, b: float, t: float) -> float:
    return a + (b - a) * t


def mix(c0, c1, t: float):
    t = clamp01(t)
    return (
        int(round(lerp(c0[0], c1[0], t))),
        int(round(lerp(c0[1], c1[1], t))),
        int(round(lerp(c0[2], c1[2], t))),
    )


def gradient(stops, t: float):
    t = clamp01(t)
    for i in range(len(stops) - 1):
        t0, c0 = stops[i]
        t1, c1 = stops[i + 1]
        if t <= t1:
            return mix(c0, c1, 0.0 if t1 == t0 else (t - t0) / (t1 - t0))
    return stops[-1][1]


def frac(v: float) -> float:
    return v - math.floor(v)


def smoothstep(e0: float, e1: float, v: float) -> float:
    t = clamp01((v - e0) / (e1 - e0))
    return t * t * (3.0 - 2.0 * t)


# --- palette ---------------------------------------------------------------

STEEL_DARK = (82, 89, 120)
STEEL_MID = (156, 163, 196)
STEEL_LIGHT = (220, 225, 243)
STEEL_WHITE = (247, 249, 255)
GOLD_DARK = (72, 49, 21)
GOLD_MID = (152, 113, 45)
GOLD_LIGHT = (208, 169, 86)
GOLD_WHITE = (242, 219, 152)
MAGENTA_DARK = (112, 16, 56)
MAGENTA = (255, 45, 111)
MAGENTA_LIGHT = (255, 148, 186)
MAGENTA_WHITE = (255, 226, 238)
VIOLET = (188, 40, 208)
LEATHER_DARK = (28, 17, 23)
LEATHER_MID = (78, 50, 48)
LEATHER_LIGHT = (122, 84, 70)
GEM_DARK = (26, 12, 32)

# --- atlas regions ---------------------------------------------------------

REGIONS = {
    "blade_face": (0, 0, 48, 232),
    "blade_edge": (48, 0, 16, 232),
    "core": (64, 0, 16, 232),
    "guard_face": (80, 0, 160, 56),
    "pommel_face": (80, 56, 48, 24),
    "grip": (80, 80, 24, 88),
    "gem": (104, 80, 32, 32),
    "leather": (104, 112, 32, 32),
    "steel_panel": (144, 56, 64, 64),
    "gold_panel": (144, 120, 64, 64),
    "dark_panel": (208, 56, 48, 48),
    "hot": (208, 104, 32, 32),
    "tip": (208, 136, 32, 32),
}

CANVAS_BOUNDS = {
    "blade_face": (-3.0, 3.0, 3.0, 32.0),  # xmin, xmax, ymin, ymax
    "blade_edge": (-1.0, 1.0, 3.0, 32.0),  # horizontal = z
    "core": (-1.0, 1.0, 3.0, 32.0),
    "guard_face": (-10.0, 10.0, -3.0, 4.0),
    "pommel_face": (-3.0, 3.0, -16.0, -13.0),
    "grip": (-1.5, 1.5, -12.8, -1.8),
}


def canvas_px(region_name: str, h: float, v: float):
    rx, ry, rw, rh = REGIONS[region_name]
    hmin, hmax, vmin, vmax = CANVAS_BOUNDS[region_name]
    px = rx + (h - hmin) * PPU
    py = ry + (vmax - v) * PPU
    if px < rx - 0.01 or px > rx + rw + 0.01 or py < ry - 0.01 or py > ry + rh + 0.01:
        raise ValueError(f"{region_name}: ({h}, {v}) outside canvas -> ({px}, {py})")
    return px, py


def uv_value(px: float) -> float:
    return round(px / ATLAS * 16.0, 4)


# --- texture painting ------------------------------------------------------


def blade_half_width(ym: float) -> float:
    if ym <= 24.0:
        return 2.8
    if ym <= 28.2:
        return 2.1
    if ym <= 31.0:
        return 1.25
    return 0.0


def blade_core_half_width(ym: float) -> float:
    if ym <= 24.0:
        return 0.8
    if ym <= 28.2:
        return 0.65
    return 0.45


def rune_intensity(glyph: int, rx: float, ly: float) -> float:
    """Angular rune mask; rx is 0..1 across the rune band, ly is 0..1 in a cell."""
    X = abs(rx - 0.5) * 2.0
    Y = ly * 2.0 - 1.0
    if glyph == 0:  # hollow diamond + core dot
        d = X + abs(Y)
        if abs(d - 0.72) < 0.13:
            return 1.0 - abs(d - 0.72) / 0.13
        if d < 0.19:
            return 1.0 - d / 0.19
    elif glyph == 1:  # forward chevron / arrowhead
        line = 0.28 + 0.52 * abs(Y)
        if abs(X - line) < 0.12 and abs(Y) < 0.86:
            return 1.0 - abs(X - line) / 0.12
    elif glyph == 2:  # forked rune (not a medical cross)
        if abs(X - 0.34) < 0.11 and abs(Y) < 0.72 and X > 0.34:
            return 1.0 - abs(X - 0.34) / 0.11
        for branch in (-1.0, 1.0):
            d = abs(Y - branch * (0.18 + 0.75 * (X - 0.34)))
            if d < 0.1 and 0.34 < X < 0.86:
                return 1.0 - d / 0.1
    else:  # twin slashes
        d1 = abs(Y - 0.42 * (X - 0.5))
        d2 = abs(Y - 0.42 * (X - 0.5) - 0.52)
        for d in (d1, d2):
            if d < 0.11 and 0.12 < X < 0.88:
                return 1.0 - d / 0.11
    return 0.0


def paint_blade_face(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["blade_face"]
    for py in range(rh):
        for px in range(rw):
            xm = -3.0 + (px + 0.5) / PPU
            ym = 32.0 - (py + 0.5) / PPU
            w = blade_half_width(ym)
            ch = blade_core_half_width(ym)
            if w <= 0.0:
                continue
            ax = abs(xm)
            if ax > w:
                continue
            d_out = w - ax
            if d_out < 0.07:  # dark silhouette rim
                img.putpixel((rx + px, ry + py), (18, 12, 26, 255))
                continue
            if d_out < 0.47:  # polished bevel edge, aligned to this segment's real width
                t = (0.47 - d_out) / 0.40
                color = gradient(
                    [(0.0, (92, 100, 136)), (0.45, (194, 201, 228)), (0.82, (242, 245, 255)), (1.0, (255, 255, 255))],
                    t,
                )
                if xm > 0:
                    color = mix(color, STEEL_MID, 0.16)
                img.putpixel((rx + px, ry + py), (*color, 255))
                continue

            vy = (ym - 3.0) / 28.0
            color = mix((23, 16, 37), (45, 31, 68), 0.2 + 0.65 * vy)
            color = mix(color, (33, 23, 52), 0.1 * math.sin(ym * 1.7))

            if ax <= ch:
                color = mix((14, 9, 22), (20, 12, 30), 0.4 + 0.4 * math.sin(ym * 3.0))
            elif ax <= ch + 0.08:
                g = (ax - ch) / 0.08
                color = mix(MAGENTA, (36, 13, 38), g)
                color = mix(color, MAGENTA_LIGHT, 0.3 * (1.0 - g))
            elif ax <= ch + 0.21:
                g = (ax - (ch + 0.08)) / 0.13
                tri = math.sin(math.pi * g)
                line = mix(GOLD_DARK, GOLD_MID, tri)
                line = mix(line, GOLD_LIGHT, max(0.0, tri - 0.55) / 0.45)
                for node in (5.6, 12.0, 15.2, 21.6):
                    if abs(ym - node) < 0.22:
                        line = mix(line, GOLD_WHITE, 1.0 - abs(ym - node) / 0.22)
                color = line
            else:
                z_start = ch + 0.28
                z_end = w - 0.48
                if z_end - z_start > 0.16 and 4.0 < ym < 30.6:
                    rx_n = (ax - z_start) / (z_end - z_start)
                    if 0.0 <= rx_n <= 1.0:
                        cell = 2.6
                        idx = int((ym - 3.0) / cell)
                        ly = frac((ym - 3.0) / cell)
                        inten = rune_intensity(idx % 4, rx_n, ly)
                        if inten > 0.0:
                            color = mix(color, MAGENTA_DARK, min(1.0, inten * 1.1) * 0.5)
                            color = mix(color, MAGENTA, inten * 0.92)
                            if inten > 0.85:
                                color = mix(color, MAGENTA_LIGHT, (inten - 0.85) / 0.15 * 0.8)

            if ym > 29.2 and ym <= 31.0:
                tg = (ym - 29.2) / 1.8
                color = mix(color, (255, 96, 154), 0.3 * tg)
                if ax < 0.42:
                    color = mix(color, (255, 224, 236), 0.4 * tg * (1.0 - ax / 0.42))
            if ym < 3.45:
                color = mix(color, (18, 12, 26), 0.35)
            img.putpixel((rx + px, ry + py), (*color, 255))


def paint_blade_edge(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["blade_edge"]
    for py in range(rh):
        for px in range(rw):
            zm = -1.0 + (px + 0.5) / PPU
            ym = 32.0 - (py + 0.5) / PPU
            b = (
                0.42
                + 0.30 * abs(zm) ** 0.7
                + 0.24 * math.exp(-((zm + 0.28) / 0.18) ** 2)
                + 0.14 * math.exp(-((zm - 0.42) / 0.2) ** 2)
            )
            color = gradient(
                [(0.0, STEEL_DARK), (0.45, STEEL_MID), (0.78, STEEL_LIGHT), (1.0, STEEL_WHITE)],
                b,
            )
            if ym > 28.6:
                color = mix(color, (255, 150, 186), 0.4 * clamp01((ym - 28.6) / 3.0))
            img.putpixel((rx + px, ry + py), (*color, 255))


def paint_core(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["core"]
    core_stops = [
        (0.0, (255, 247, 251)),
        (0.18, (255, 216, 231)),
        (0.38, (255, 132, 172)),
        (0.58, (255, 45, 111)),
        (0.78, (202, 42, 214)),
        (0.92, (122, 20, 96)),
        (1.0, (50, 13, 46)),
    ]
    for py in range(rh):
        for px in range(rw):
            xm = -1.0 + (px + 0.5) / PPU
            ym = 32.0 - (py + 0.5) / PPU
            ax = abs(xm)
            color = gradient(core_stops, ax)
            flow = 0.86 + 0.14 * math.sin(ym * 3.1 + xm * 2.2)
            color = mix((22, 6, 20), color, flow)
            for node in (5.4, 10.0, 14.6, 19.2, 23.4, 27.0, 29.8):
                dy = abs(ym - node)
                if dy < 0.72:
                    boost = (1.0 - dy / 0.72) ** 1.5
                    color = mix(color, (255, 246, 250), 0.55 * boost * max(0.0, 1.0 - ax * 0.9))
            z1 = abs(xm - 0.32 * math.sin(ym * 4.2))
            z2 = abs(xm + 0.38 * math.sin(ym * 3.3 + 1.3))
            if z1 < 0.055 or z2 < 0.045:
                color = mix(color, MAGENTA_WHITE, 0.5)
            if ym > 29.4:
                color = mix(color, (255, 238, 246), 0.5 * clamp01((ym - 29.4) / 1.6))
            img.putpixel((rx + px, ry + py), (*color, 255))


def paint_tip(img: Image.Image) -> None:
    """Front/back face of the unrotated tip square, painted in blade-local coordinates."""
    rx, ry, rw, rh = REGIONS["tip"]
    for py in range(rh):
        for px in range(rw):
            nx = (px + 0.5) / rw * 2.0 - 1.0
            ny = 1.0 - (py + 0.5) / rh * 2.0
            along = (nx + ny) * 0.625  # -1.25 .. 1.25 along the blade axis
            perp = (ny - nx) * 0.625
            ap = abs(perp)
            d_edge = 1.25 - ap - abs(along)
            if d_edge < 0.07:
                color = (18, 12, 26)
            elif d_edge < 0.47:
                t = (0.47 - d_edge) / 0.40
                color = gradient(
                    [(0.0, (92, 100, 136)), (0.45, (194, 201, 228)), (0.82, (242, 245, 255)), (1.0, (255, 255, 255))],
                    t,
                )
                tg = clamp01((along + 0.2) / 1.4)
                color = mix(color, (255, 160, 194), 0.45 * tg)
            elif ap <= 0.45:
                color = gradient(
                    [
                        (0.0, (255, 247, 251)),
                        (0.22, (255, 212, 229)),
                        (0.48, (255, 128, 168)),
                        (0.74, (255, 45, 111)),
                        (0.92, (198, 42, 212)),
                        (1.0, (126, 20, 98)),
                    ],
                    ap / 0.45,
                )
                flow = 0.88 + 0.12 * math.sin(along * 5.2 + perp * 2.4)
                color = mix((24, 7, 22), color, flow)
                tg = clamp01((along + 0.25) / 1.45)
                color = mix(color, (255, 246, 250), 0.55 * tg * tg)
            elif ap <= 0.53:
                g = (ap - 0.45) / 0.08
                color = mix(MAGENTA, (36, 13, 38), g)
                color = mix(color, MAGENTA_LIGHT, 0.3 * (1.0 - g))
            elif ap <= 0.66:
                g = (ap - 0.53) / 0.13
                tri = math.sin(math.pi * g)
                color = mix(GOLD_DARK, GOLD_MID, tri)
                color = mix(color, GOLD_LIGHT, max(0.0, tri - 0.55) / 0.45)
            else:
                color = mix((23, 16, 37), (45, 31, 68), 0.45)
                tg = clamp01((along + 0.2) / 1.4)
                color = mix(color, (255, 96, 154), 0.3 * tg)
            # the forward apex glows white-hot
            if along > 0.55:
                heat = clamp01((along - 0.55) / 0.7)
                color = mix(color, (255, 236, 244), 0.45 * heat * (1.0 - d_edge * 0.5))
            img.putpixel((rx + px, ry + py), (*color, 255))


def paint_guard_face(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["guard_face"]

    def in_rect(xm, ym, x0, x1, y0, y1):
        return x0 <= xm <= x1 and y0 <= ym <= y1

    def wing_box(xm, ym):
        ax = abs(xm)
        boxes = [
            (2.0, 4.4, 0.35, 2.35),
            (4.2, 5.9, 1.15, 2.95),
            (5.7, 7.1, 2.15, 3.45),
        ]
        for idx, (x0, x1, y0, y1) in enumerate(boxes):
            if x0 <= ax <= x1 and y0 <= ym <= y1:
                return idx, x0, x1, y0, y1
        return None

    for py in range(rh):
        for px in range(rw):
            xm = -10.0 + (px + 0.5) / PPU
            ym = 4.0 - (py + 0.5) / PPU
            ax = abs(xm)
            color = None

            # lower collar band (painted before the central housing)
            if in_rect(xm, ym, -2.2, 2.2, -2.1, -1.4):
                ny = (ym + 2.1) / 0.7
                color = gradient(
                    [(0.0, GOLD_DARK), (0.3, GOLD_MID), (0.72, GOLD_LIGHT), (1.0, GOLD_DARK)],
                    ny,
                )
                if abs(ax - 2.2) < 0.1 or abs(ym + 2.1) < 0.08 or abs(ym + 1.4) < 0.08:
                    color = mix(color, (26, 16, 12), 0.55)
                if abs(ax - 1.85) < 0.15 and abs(ym + 1.75) < 0.15:
                    color = GOLD_WHITE

            # central housing
            if in_rect(xm, ym, -2.0, 2.0, -1.5, 3.3):
                edge = min(2.0 - ax, ym + 1.5, 3.3 - ym)
                shade = 0.22 + 0.58 * math.cos((xm / 2.0) * 1.25) * math.cos(((ym - 0.9) / 2.4) * 1.05)
                color = mix((19, 13, 31), (56, 41, 82), clamp01(shade))
                if edge < 0.27:  # gilded frame
                    t = 1.0 - edge / 0.27
                    frame = gradient(
                        [(0.0, GOLD_DARK), (0.35, GOLD_MID), (0.75, GOLD_LIGHT), (1.0, GOLD_WHITE)],
                        0.25 + 0.55 * t,
                    )
                    if ym < -1.1 or (xm > 0 and abs(ym - 0.9) > 1.85):
                        frame = mix(frame, GOLD_DARK, 0.25)
                    color = frame
                    if edge < 0.06:
                        color = mix(GOLD_DARK, (24, 15, 12), 0.5)
                else:
                    r = math.hypot(xm, ym - 1.4)
                    ang = math.atan2(ym - 1.4, xm)
                    sector = abs(frac(ang / (math.pi / 6.0) + 0.5) - 0.5)
                    if 1.5 < r < 2.65 and sector < 0.085:
                        color = mix(
                            color,
                            GOLD_MID,
                            0.75 * smoothstep(1.5, 1.68, r) * (1.0 - smoothstep(2.35, 2.65, r)),
                        )
                    if 1.2 <= r < 1.4:  # bezel
                        bt = (r - 1.2) / 0.2
                        color = gradient([(0.0, GOLD_DARK), (0.45, GOLD_LIGHT), (0.8, GOLD_MID), (1.0, GOLD_DARK)], bt)
                    elif 1.04 <= r < 1.2:  # glow ring
                        gt = (r - 1.04) / 0.16
                        color = mix((58, 14, 52), MAGENTA, 0.35 + 0.65 * math.sin(gt * math.pi))
                        color = mix(color, MAGENTA_LIGHT, 0.3 * math.sin(gt * math.pi) ** 3)
                    elif r < 1.04:  # socket behind the 3D gem
                        color = mix((16, 9, 24), (40, 14, 46), clamp01((1.04 - r) / 1.04))
                    if -1.08 < ym < -0.86 and ax < 1.66:
                        t = 1.0 - abs(ym + 0.97) / 0.11
                        color = mix(color, MAGENTA, clamp01(t * 1.2))
                        if t > 0.75:
                            color = mix(color, MAGENTA_LIGHT, (t - 0.75) / 0.25)
                    if ym > 2.72 and ax < 1.74:
                        ty = (ym - 2.72) / 0.58
                        color = gradient([(0.0, GOLD_DARK), (0.45, GOLD_LIGHT), (1.0, GOLD_MID)], ty)
                for rvx, rvy in ((-1.68, 2.95), (1.68, 2.95), (-1.68, -1.16), (1.68, -1.16)):
                    if math.hypot(xm - rvx, ym - rvy) < 0.15:
                        color = GOLD_WHITE

            # sweeping wings
            wb = wing_box(xm, ym)
            if wb is not None:
                idx, x0, x1, y0, y1 = wb
                ny = (ym - y0) / (y1 - y0)
                if idx == 0:
                    stops = [(0.0, (88, 61, 24)), (0.35, GOLD_MID), (0.7, GOLD_LIGHT), (0.88, GOLD_WHITE), (1.0, GOLD_MID)]
                elif idx == 1:
                    stops = [(0.0, (80, 55, 22)), (0.35, GOLD_MID), (0.72, GOLD_LIGHT), (0.9, GOLD_WHITE), (1.0, GOLD_LIGHT)]
                else:
                    stops = [(0.0, (72, 49, 20)), (0.4, GOLD_MID), (0.75, GOLD_LIGHT), (0.92, GOLD_WHITE), (1.0, GOLD_LIGHT)]
                base = gradient(stops, ny)
                ridge = frac((ym + ax * 0.26) / 0.52)
                if ridge < 0.15:
                    base = mix(base, (50, 33, 18), 0.6)
                elif ridge < 0.26:
                    base = mix(base, GOLD_WHITE, 0.22)
                if ny < 0.08 or ny > 0.94 or ax > x1 - 0.06 or ax < x0 + 0.06:
                    base = mix(base, (28, 18, 14), 0.7)
                for mx, my in ((3.2, 1.55), (5.15, 2.4), (6.5, 3.05)):
                    dm = abs(ax - mx) / 0.34 + abs(ym - my) / 0.34
                    if dm < 1.0:
                        base = mix(base, MAGENTA, 0.35 + 0.65 * (1.0 - dm))
                        if dm < 0.3:
                            base = mix(base, MAGENTA_LIGHT, 0.8)
                color = base

            if color is not None:
                img.putpixel((rx + px, ry + py), (*color, 255))


def paint_pommel_face(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["pommel_face"]
    for py in range(rh):
        for px in range(rw):
            xm = -3.0 + (px + 0.5) / PPU
            ym = -13.0 - (py + 0.5) / PPU
            ax = abs(xm)
            color = None

            if -1.3 <= xm <= 1.3 and -16.0 <= ym <= -15.3:  # cap
                ny = (ym + 16.0) / 0.7
                color = gradient([(0.0, (48, 32, 16)), (0.45, GOLD_DARK), (0.8, GOLD_MID), (1.0, GOLD_LIGHT)], ny)
                if ax > 1.19 or ym < -15.93:
                    color = mix(color, (24, 15, 12), 0.7)

            if -2.3 <= xm <= 2.3 and -15.35 <= ym <= -14.1:  # body
                ny = (ym + 15.35) / 1.25
                base = gradient(
                    [(0.0, (76, 52, 22)), (0.32, GOLD_MID), (0.66, GOLD_LIGHT), (0.86, GOLD_WHITE), (1.0, GOLD_MID)],
                    ny,
                )
                edge = min(2.3 - ax, ym + 15.35, -14.1 - ym)
                if edge < 0.14:
                    base = mix(base, (26, 17, 12), 0.75)
                r = math.hypot(xm, ym + 14.75)
                ang = math.atan2(ym + 14.75, xm)
                sector = abs(frac(ang / (math.pi / 8.0) + 0.5) - 0.5)
                if 1.18 < r < 2.05 and sector < 0.11:
                    base = mix(base, (76, 50, 20), 0.7)
                if 0.98 <= r < 1.18:  # bezel
                    bt = (r - 0.98) / 0.2
                    base = gradient([(0.0, GOLD_WHITE), (0.4, GOLD_LIGHT), (0.75, GOLD_DARK), (1.0, GOLD_MID)], bt)
                elif 0.8 <= r < 0.98:  # glow socket ring
                    gt = (r - 0.8) / 0.18
                    base = mix((56, 14, 50), MAGENTA, 0.4 + 0.6 * math.sin(gt * math.pi))
                    base = mix(base, MAGENTA_LIGHT, 0.25 * math.sin(gt * math.pi) ** 2)
                elif r < 0.8:
                    base = mix((16, 9, 24), (42, 15, 48), clamp01((0.8 - r) / 0.8))
                for rvx in (-2.05, 2.05):
                    if math.hypot(xm - rvx, ym + 14.72) < 0.15:
                        base = GOLD_WHITE
                color = base

            if -1.95 <= xm <= 1.95 and -14.25 <= ym <= -13.55:  # upper collar
                ny = (ym + 14.25) / 0.7
                base = mix((25, 18, 38), (58, 44, 86), ny)
                if ny < 0.2 or ny > 0.8:
                    t = frac(ny * 5.0)
                    base = gradient([(0.0, GOLD_DARK), (0.5, GOLD_LIGHT), (1.0, GOLD_MID)], t)
                if ax < 1.15 and abs(ym + 13.9) < 0.08:
                    base = mix(base, MAGENTA, 0.85)
                if ax > 1.86:
                    base = mix(base, (22, 14, 20), 0.6)
                color = base

            if color is not None:
                img.putpixel((rx + px, ry + py), (*color, 255))


def paint_grip(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["grip"]
    for py in range(rh):
        for px in range(rw):
            xm = -1.5 + (px + 0.5) / PPU
            ym = -1.8 - (py + 0.5) / PPU
            nx = xm / 1.45
            light = 1.0 - 0.62 * abs(nx) + 0.30 * math.exp(-((xm + 0.32) / 0.4) ** 2)
            base = mix(LEATHER_DARK, LEATHER_LIGHT, clamp01(light * 0.72))

            # single-direction bronze spiral wrap over dark leather
            d = ym + xm * 1.05
            c = abs(frac(d / 1.18) - 0.5) * 1.18
            if c < 0.095:
                st = c / 0.095
                bronze = gradient(
                    [(0.0, (58, 40, 18)), (0.35, GOLD_MID), (0.68, GOLD_LIGHT), (0.9, GOLD_WHITE), (1.0, GOLD_MID)],
                    1.0 - st,
                )
                base = mix((20, 12, 12), bronze, clamp01(light * 0.98))
            elif c < 0.17:
                base = mix(base, (16, 9, 13), 0.55)

            # recessed centre groove with small magenta rune nodes
            if abs(xm) < 0.075:
                base = mix(base, (14, 8, 14), 0.78)
            if abs(xm) < 0.11:
                cell = frac((ym + 12.8) / 2.6)
                if abs(cell - 0.5) < 0.11:
                    base = mix(base, MAGENTA_DARK, 0.7)
                    base = mix(base, MAGENTA, 0.7)
                    if abs(xm) < 0.04:
                        base = mix(base, MAGENTA_LIGHT, 0.7)
            img.putpixel((rx + px, ry + py), (*base, 255))


def paint_panel(img: Image.Image, name: str) -> None:
    """Bevelled, framed metal panel used for element side/top faces as a full-face map."""
    rx, ry, rw, rh = REGIONS[name]
    for py in range(rh):
        for px in range(rw):
            u = (px + 0.5) / rw
            v = (py + 0.5) / rh
            edge = min(px + 0.5, rw - px - 0.5, py + 0.5, rh - py - 0.5) / rw
            if name == "gold_panel":
                border = (70, 48, 20)
                frame_stops = [(0.0, (66, 44, 18)), (0.4, GOLD_MID), (0.75, GOLD_LIGHT), (1.0, GOLD_WHITE)]
                field = mix((92, 66, 28), (158, 118, 48), 0.25 + 0.5 * (1.0 - v) + 0.12 * math.sin((u + v) * 5.0))
            elif name == "dark_panel":
                border = (16, 11, 22)
                frame_stops = [(0.0, (36, 28, 54)), (0.5, (92, 78, 132)), (1.0, (168, 160, 210))]
                field = mix((20, 14, 34), (62, 48, 96), 0.25 + 0.55 * (1.0 - v))
            else:  # steel_panel
                border = (32, 36, 56)
                frame_stops = [(0.0, (74, 80, 108)), (0.45, STEEL_MID), (0.8, STEEL_LIGHT), (1.0, STEEL_WHITE)]
                field = mix((96, 103, 134), (176, 182, 214), 0.25 + 0.55 * (1.0 - v))
            frame_w = 0.085
            if edge < 0.012:
                color = border
            elif edge < frame_w:
                t = (edge - 0.012) / (frame_w - 0.012)
                # light from upper-left: top/left of the frame is brighter
                lit = 1.0 - 0.35 * (u + v) * 0.5
                color = gradient(frame_stops, clamp01(t * lit + (0.15 if (px < rw / 2 or py < rh / 2) else 0.0)))
            elif edge < frame_w * 1.45:
                color = mix(border, field, 0.35)
            else:
                sheen = math.exp(-(((u - v * 0.6) - 0.18) / 0.16) ** 2)
                color = mix(field, (255, 255, 255), 0.14 * sheen)
                # engraved centre line and diamond motif
                if abs(u - v) < 0.018 or abs(u + v - 1.0) < 0.018:
                    color = mix(color, border, 0.32)
                du = abs(u - 0.5) * 2.0
                dv = abs(v - 0.5) * 2.0
                if abs(du + dv - 0.42) < 0.08:
                    color = mix(color, (255, 255, 255) if name != "dark_panel" else (160, 148, 205), 0.35)
            img.putpixel((rx + px, ry + py), (*color, 255))


def paint_gem(img: Image.Image) -> None:
    """Cushion-cut crystal pattern, authored in model units (tile = 4x4 units)."""
    rx, ry, rw, rh = REGIONS["gem"]
    for py in range(rh):
        for px in range(rw):
            xu = (px + 0.5) / PPU - 2.0
            yu = 2.0 - (py + 0.5) / PPU
            r = math.hypot(xu, yu)
            if r > 1.05:
                base = GEM_DARK
            elif r > 0.93:
                base = mix(GEM_DARK, (70, 18, 58), (1.05 - r) / 0.12)
            else:
                ang = math.atan2(yu, xu)
                facet = int((ang + math.pi) / (math.pi / 3.0)) % 6
                brights = (0.62, 0.9, 1.22, 0.72, 1.04, 0.56)
                b = brights[facet]
                base = gradient(
                    [
                        (0.0, (255, 240, 247)),
                        (0.28, (255, 156, 192)),
                        (0.56, MAGENTA),
                        (0.8, VIOLET),
                        (0.93, (96, 16, 84)),
                    ],
                    clamp01(r / 0.93 * 0.88 * b),
                )
                seg = abs(frac(ang / (math.pi / 3.0) + 0.5) - 0.5)
                if seg < 0.045:
                    base = mix(base, (52, 10, 54), 0.55)
                if 0.82 < r <= 0.93:
                    base = mix(base, (62, 14, 58), 0.45)
            glint = math.exp(-(((xu + 0.3) / 0.17) ** 2 + ((yu - 0.3) / 0.2) ** 2))
            base = mix(base, (255, 252, 254), 0.85 * glint)
            if abs(xu + 0.35) + abs(yu - 0.35) < 0.14:
                base = mix(base, (255, 255, 255), 0.8)
            img.putpixel((rx + px, ry + py), (*base, 255))


def paint_hot(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["hot"]
    for py in range(rh):
        for px in range(rw):
            xu = (px + 0.5) / PPU - 2.0
            yu = 2.0 - (py + 0.5) / PPU
            r = clamp01(math.hypot(xu, yu) / 1.9)
            base = gradient(
                [(0.0, (255, 248, 252)), (0.25, (255, 196, 220)), (0.52, MAGENTA), (0.8, VIOLET), (1.0, (70, 13, 62))],
                r,
            )
            glow = math.exp(-(((xu + 0.25) ** 2 + (yu - 0.25) ** 2) / 0.3))
            base = mix(base, (255, 255, 255), 0.4 * glow)
            img.putpixel((rx + px, ry + py), (*base, 255))


def paint_leather(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["leather"]
    for py in range(rh):
        for px in range(rw):
            xu = (px + 0.5) / PPU - 2.0
            yu = 2.0 - (py + 0.5) / PPU
            v = clamp01((2.0 - yu) / 4.0)
            base = mix(LEATHER_DARK, LEATHER_MID, 0.3 + 0.5 * (1.0 - v))
            if abs(xu) < 0.075:
                base = mix(base, GOLD_MID, 0.7)
            if abs(xu) < 0.11 and abs(frac(yu / 1.3) - 0.5) < 0.16:
                base = mix(base, MAGENTA, 0.6)
            img.putpixel((rx + px, ry + py), (*base, 255))


def build_texture() -> Image.Image:
    img = Image.new("RGBA", (ATLAS, ATLAS), (0, 0, 0, 0))
    paint_blade_face(img)
    paint_blade_edge(img)
    paint_core(img)
    paint_tip(img)
    paint_guard_face(img)
    paint_pommel_face(img)
    paint_grip(img)
    paint_panel(img, "gold_panel")
    paint_panel(img, "dark_panel")
    paint_panel(img, "steel_panel")
    paint_gem(img)
    paint_hot(img)
    paint_leather(img)
    return img


def build_particle_texture() -> Image.Image:
    """Small opaque 16x16 sprite for breaking particles (avoids sampling atlas patches)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 255))
    for py in range(16):
        for px in range(16):
            t = (px + py) / 30.0
            color = gradient(
                [(0.0, (255, 222, 236)), (0.25, MAGENTA), (0.55, VIOLET), (0.8, (64, 48, 96)), (1.0, (24, 14, 32))],
                t,
            )
            if (px + py * 2) % 7 == 0:
                color = mix(color, GOLD_LIGHT, 0.75)
            elif (px * 3 + py) % 11 == 0:
                color = mix(color, GOLD_WHITE, 0.8)
            elif (px - py) % 5 == 0 and 3 < px < 13 and 3 < py < 13:
                color = mix(color, MAGENTA_WHITE, 0.7)
            img.putpixel((px, py), (*color, 255))
    return img


# --- model geometry --------------------------------------------------------

def mat(kind: str, region: str):
    return (kind, region)


BLADE_FACE = mat("canvas", "blade_face")
BLADE_EDGE = mat("canvas", "blade_edge")
CORE = mat("canvas", "core")
GUARD_FACE = mat("canvas", "guard_face")
POMMEL_FACE = mat("canvas", "pommel_face")
GRIP = mat("canvas", "grip")
TIP = mat("full", "tip")
GOLD = mat("panel", "gold_panel")
DARK = mat("panel", "dark_panel")
STEEL = mat("panel", "steel_panel")
GEM = mat("tile", "gem")
HOT = mat("tile", "hot")
LEATHER = mat("tile", "leather")

ALL_FACES = ("south", "north", "east", "west", "up", "down")


def box(name, frm, to, faces, angle=SWORD_ROTATION):
    return {"name": name, "from": frm, "to": to, "faces": faces, "angle": angle}


def uniform(material):
    return {f: material for f in ALL_FACES}


def blade_faces():
    return {
        "south": BLADE_FACE,
        "north": BLADE_FACE,
        "east": BLADE_EDGE,
        "west": BLADE_EDGE,
        "up": STEEL,
        "down": STEEL,
    }


def core_faces():
    return {
        "south": CORE,
        "north": CORE,
        "east": CORE,
        "west": CORE,
        "up": HOT,
        "down": HOT,
    }


def frame_faces(front):
    return {
        "south": front,
        "north": front,
        "east": GOLD,
        "west": GOLD,
        "up": GOLD,
        "down": GOLD,
    }


def build_boxes():
    boxes = []

    # blade plates: each box has a constant width matching the painted profile
    boxes.append(box("blade_base", (-2.8, 3.0, -0.70), (2.8, 24.0, 0.70), blade_faces()))
    boxes.append(box("blade_mid", (-2.1, 24.0, -0.62), (2.1, 28.2, 0.62), blade_faces()))
    boxes.append(box("blade_upper", (-1.25, 28.2, -0.52), (1.25, 31.0, 0.52), blade_faces()))
    # unrotated square centred on the diagonal at y=31: its forward half is a sharp diamond point
    center = 31.0 / math.sqrt(2.0)
    half = 1.25 / math.sqrt(2.0)  # base half-width of the point
    boxes.append(
        box(
            "blade_point",
            (round(center - half, 4), round(center - half, 4), -0.44),
            (round(center + half, 4), round(center + half, 4), 0.44),
            {
                "south": TIP,
                "north": TIP,
                "east": BLADE_EDGE,
                "west": BLADE_EDGE,
                "up": STEEL,
                "down": STEEL,
            },
            angle=None,
        )
    )

    # raised energy core spine (starts inside the guard so there is no dark gap)
    boxes.append(box("core_base", (-0.8, 3.0, -0.95), (0.8, 24.03, 0.95), core_faces()))
    boxes.append(box("core_mid", (-0.65, 23.98, -0.84), (0.65, 28.23, 0.84), core_faces()))
    boxes.append(box("core_upper", (-0.45, 28.18, -0.72), (0.45, 30.9, 0.72), core_faces()))
    boxes.append(box("core_clasp_low", (-1.02, 8.2, -1.1), (1.02, 8.9, 1.1), uniform(GOLD)))
    boxes.append(box("core_clasp_high", (-1.02, 18.0, -1.1), (1.02, 18.7, 1.1), uniform(GOLD)))

    # crossguard: compact housing, collar, two-tier swept wings, cushion gem
    boxes.append(box("guard_collar", (-2.2, -2.1, -0.95), (2.2, -1.4, 0.95), uniform(GOLD)))
    boxes.append(box("guard_housing", (-2.0, -1.5, -1.2), (2.0, 3.3, 1.2), frame_faces(GUARD_FACE)))
    for sign, side in ((-1, "left"), (1, "right")):
        def xs(a, b):
            return (a, b) if sign > 0 else (-b, -a)

        boxes.append(box(f"guard_{side}_inner", (xs(2.0, 4.4)[0], 0.35, -0.82), (xs(2.0, 4.4)[1], 2.35, 0.82), frame_faces(GUARD_FACE)))
        boxes.append(box(f"guard_{side}_mid", (xs(4.2, 5.9)[0], 1.15, -0.68), (xs(4.2, 5.9)[1], 2.95, 0.68), frame_faces(GUARD_FACE)))
        boxes.append(box(f"guard_{side}_tip", (xs(5.7, 7.1)[0], 2.15, -0.52), (xs(5.7, 7.1)[1], 3.45, 0.52), frame_faces(GUARD_FACE)))
    boxes.append(box("guard_gem", (-0.95, 0.45, -1.55), (0.95, 2.35, 1.55), uniform(GEM)))

    # grip with three slim gold rings
    boxes.append(box("grip", (-1.0, -12.55, -0.82), (1.0, -2.05, 0.82), {
        "south": GRIP, "north": GRIP, "east": GRIP, "west": GRIP, "up": LEATHER, "down": LEATHER,
    }))
    boxes.append(box("grip_ring_top", (-1.22, -4.25, -1.02), (1.22, -3.7, 1.02), uniform(GOLD)))
    boxes.append(box("grip_ring_mid", (-1.22, -8.15, -1.02), (1.22, -7.6, 1.02), uniform(GOLD)))
    boxes.append(box("grip_ring_low", (-1.22, -11.95, -1.02), (1.22, -11.4, 1.02), uniform(GOLD)))

    # pommel
    boxes.append(box("pommel_neck", (-1.35, -13.6, -0.85), (1.35, -12.5, 0.85), uniform(DARK)))
    boxes.append(box("pommel_upper", (-1.95, -14.25, -0.95), (1.95, -13.55, 0.95), frame_faces(POMMEL_FACE)))
    boxes.append(box("pommel_body", (-2.3, -15.35, -1.08), (2.3, -14.1, 1.08), frame_faces(POMMEL_FACE)))
    boxes.append(box("pommel_cap", (-1.3, -16.0, -0.65), (1.3, -15.3, 0.65), frame_faces(POMMEL_FACE)))
    boxes.append(box("pommel_gem", (-0.75, -15.25, -1.35), (0.75, -14.25, 1.35), uniform(GEM)))

    return boxes


# --- JSON model ------------------------------------------------------------


def face_uv(face: str, frm, to, material) -> list[float]:
    kind, region = material
    x0, y0, z0 = frm
    x1, y1, z1 = to
    rx, ry, rw, rh = REGIONS[region]

    if kind == "canvas":
        if face == "south":
            u0, v0 = canvas_px(region, x0, y1)
            u1, v1 = canvas_px(region, x1, y0)
        elif face == "north":
            u0, v0 = canvas_px(region, x1, y1)
            u1, v1 = canvas_px(region, x0, y0)
        elif face == "west":
            u0, v0 = canvas_px(region, z0, y1)
            u1, v1 = canvas_px(region, z1, y0)
        elif face == "east":
            u0, v0 = canvas_px(region, z1, y1)
            u1, v1 = canvas_px(region, z0, y0)
        else:
            raise ValueError(f"canvas material does not support face {face}")
        return [uv_value(u0), uv_value(v0), uv_value(u1), uv_value(v1)]

    if kind == "full":
        # full-face textures are painted in model x/y coordinates; FaceInfo makes
        # north and east run right-to-left, so flip U there to keep the art aligned
        if face in ("north", "east"):
            return [uv_value(rx + rw), uv_value(ry), uv_value(rx), uv_value(ry + rh)]
        return [uv_value(rx), uv_value(ry), uv_value(rx + rw), uv_value(ry + rh)]

    if face in ("south", "north"):
        w, h = x1 - x0, y1 - y0
    elif face in ("east", "west"):
        w, h = z1 - z0, y1 - y0
    else:
        w, h = x1 - x0, z1 - z0

    if kind == "panel":
        # panels are framed full-face textures; map the whole region
        return [uv_value(rx), uv_value(ry), uv_value(rx + rw), uv_value(ry + rh)]

    if kind == "tile":
        # centred crop at 8 px/unit preserves aspect ratio (gem/hot/leather details)
        pw, ph = w * PPU, h * PPU
        if pw > rw + 0.01 or ph > rh + 0.01:
            raise ValueError(f"tile {region} too small for {face} face {w}x{h}")
        u0 = rx + (rw - pw) / 2.0
        v0 = ry + (rh - ph) / 2.0
        return [uv_value(u0), uv_value(v0), uv_value(u0 + pw), uv_value(v0 + ph)]

    raise ValueError(f"unknown material kind {kind}")


# --- transform math --------------------------------------------------------


def q_rot_xyz(rx: float, ry: float, rz: float):
    """Quaternion for JOML Quaternionf.rotationXYZ (equivalent to Rx * Ry * Rz)."""
    hx, hy, hz = math.radians(rx) * 0.5, math.radians(ry) * 0.5, math.radians(rz) * 0.5
    sx, cx = math.sin(hx), math.cos(hx)
    sy, cy = math.sin(hy), math.cos(hy)
    sz, cz = math.sin(hz), math.cos(hz)
    cycz, sysz, sycz, cysz = cy * cz, sy * sz, sy * cz, cy * sz
    w = cx * cycz - sx * sysz
    x = sx * cycz + cx * sysz
    y = cx * sycz - sx * cysz
    z = cx * cysz + sx * sycz
    return x, y, z, w


def q_to_mat(q):
    x, y, z, w = q
    return (
        (1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y)),
        (2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x)),
        (2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)),
    )


def mat_vec(m, v):
    return tuple(m[i][0] * v[0] + m[i][1] * v[1] + m[i][2] * v[2] for i in range(3))


def rot_z_matrix(deg: float):
    return q_to_mat(q_rot_xyz(0.0, 0.0, deg))


PIVOT = (8.0, 8.0, 8.0)
GRIP_LOCAL = (0.0, -7.3, 0.0)  # centre of the grip in pre-rotation coordinates
VANILLA_GRIP = (1.5, 2.5, 8.0)  # handle pixel (1.5, 13.5) of a generated 16x16 sprite


def build_display(boxes):
    # rotated bounds/centre of all elements (element rotation happens before display transform)
    corners = []
    for b in boxes:
        angle = b["angle"] if b["angle"] is not None else 0.0
        rz = rot_z_matrix(angle)
        x0, y0, z0 = b["from"]
        x1, y1, z1 = b["to"]
        for x in (x0, x1):
            for y in (y0, y1):
                for z in (z0, z1):
                    corners.append(mat_vec(rz, (x, y, z)))
    xs = [p[0] for p in corners]
    ys = [p[1] for p in corners]
    zs = [p[2] for p in corners]
    min_y = min(ys)
    center = (
        (min(xs) + max(xs)) / 2.0,
        (min_y + max(ys)) / 2.0,
        (min(zs) + max(zs)) / 2.0,
    )
    pivot_offset = tuple(center[i] - PIVOT[i] for i in range(3))

    def r3(v):
        return [round(v[0], 3), round(v[1], 3), round(v[2], 3)]

    def centered_translation(rotation, scale, target):
        """T = target - R*S*(center - pivot); final center equals target (model units)."""
        r = q_to_mat(q_rot_xyz(*rotation))
        off = mat_vec(r, tuple(scale * pivot_offset[i] for i in range(3)))
        return r3(tuple(target[i] - off[i] for i in range(3)))

    def hand_translation(rotation, T_vanilla, s_vanilla, s_ours):
        """Place the grip where the vanilla 16x16 sword's handle sits in the hand."""
        grip = mat_vec(rot_z_matrix(SWORD_ROTATION), GRIP_LOCAL)
        delta = tuple(
            s_vanilla * (VANILLA_GRIP[i] - PIVOT[i]) - s_ours * (grip[i] - PIVOT[i])
            for i in range(3)
        )
        r = q_to_mat(q_rot_xyz(*rotation))
        return r3(tuple(T_vanilla[i] + mat_vec(r, delta)[i] for i in range(3)))

    # ground: centre x/z on the entity origin; at bob=0 the lowest point touches y=0 once
    # ItemEntityRenderer's +0.25*scale_y offset (+4*s model units) is included:
    # bottom = T_y + s*(min_y - 8) + 4*s = 0
    ground_scale = 0.4
    ground_rotation = [0, 0, 0]
    ground_t = centered_translation(ground_rotation, ground_scale, (0.0, 0.0, 0.0))
    ground_t[1] = round(-ground_scale * (min_y - PIVOT[1]) - 4.0 * ground_scale, 3)

    third_scale = 0.68
    first_scale = 0.50
    third_rot = [0, -90, 55]
    first_rot = [0, -90, 25]
    # Third-person JSON stays aligned to the vanilla single-hand hand anchor so
    # non-player entities, offhand-busy fallbacks and the offhand slot stay correct.
    # The client two-handed pose applies the two-hand grip delta at render time
    # (see ItemInHandLayerMixin / POWER_SWORD_TWO_HAND_DELTA).
    third_right_eff = hand_translation(third_rot, (0.0, 4.0, 0.5), 0.85, third_scale)
    third_left_eff = hand_translation(third_rot, (0.0, 4.0, 0.5), 0.85, third_scale)
    first_right_eff = hand_translation(first_rot, (1.13, 3.2, 1.13), 0.68, first_scale)
    # ItemTransform.apply(left=true) negates rotation.y/z and translation.x, so the
    # effective left-hand rotation equals third_rot/first_rot and the effective
    # vanilla translation is [-1.13, 3.2, 1.13] for the first person.
    first_left_eff = hand_translation(first_rot, (-1.13, 3.2, 1.13), 0.68, first_scale)

    def to_left_json(t_eff):
        # apply(left=true) will negate x again, reproducing t_eff
        return [round(-t_eff[0], 3), t_eff[1], t_eff[2]]

    return {
        "thirdperson_righthand": {
            "rotation": third_rot,
            "translation": third_right_eff,
            "scale": [third_scale, third_scale, third_scale],
        },
        "thirdperson_lefthand": {
            "rotation": [0, 90, -55],
            "translation": to_left_json(third_left_eff),
            "scale": [third_scale, third_scale, third_scale],
        },
        "firstperson_righthand": {
            "rotation": first_rot,
            "translation": first_right_eff,
            "scale": [first_scale, first_scale, first_scale],
        },
        "firstperson_lefthand": {
            "rotation": [0, 90, -25],
            "translation": to_left_json(first_left_eff),
            "scale": [first_scale, first_scale, first_scale],
        },
        "gui": {
            "rotation": [0, -20, 0],
            "translation": centered_translation([0, -20, 0], 0.43, (0.0, 0.0, 0.0)),
            "scale": [0.43, 0.43, 0.43],
        },
        "ground": {
            "rotation": ground_rotation,
            "translation": ground_t,
            "scale": [ground_scale, ground_scale, ground_scale],
        },
        "fixed": {
            "rotation": [0, 180, 0],
            "translation": centered_translation([0, 180, 0], 0.44, (0.0, 0.0, 0.0)),
            "scale": [0.44, 0.44, 0.44],
        },
        "head": {
            "rotation": [0, 180, 0],
            "translation": centered_translation([0, 180, 0], 0.5, (0.0, 13.0, 7.0)),
            "scale": [0.5, 0.5, 0.5],
        },
    }


def build_model_json(boxes) -> dict:
    elements = []
    for b in boxes:
        x0, y0, z0 = b["from"]
        x1, y1, z1 = b["to"]
        for x in (x0, x1):
            for y in (y0, y1):
                for z in (z0, z1):
                    if not (-16.0 <= x <= 32.0 and -16.0 <= y <= 32.0 and -16.0 <= z <= 32.0):
                        raise ValueError(f"{b['name']} corner outside [-16, 32]: {(x, y, z)}")
        if x1 <= x0 or y1 <= y0 or z1 <= z0:
            raise ValueError(f"{b['name']} has non-positive size")
        faces = {}
        for face in ALL_FACES:
            faces[face] = {
                "uv": face_uv(face, b["from"], b["to"], b["faces"][face]),
                "texture": "#all",
            }
        element = {"from": list(b["from"]), "to": list(b["to"]), "faces": faces}
        if b["angle"] is not None:
            element["rotation"] = {"origin": [0, 0, 0], "axis": "z", "angle": b["angle"]}
        elements.append(element)

    return {
        "gui_light": "side",
        "textures": {
            "all": "real-power:item/power_sword",
            "particle": "real-power:item/power_sword_particle",
        },
        "elements": elements,
        "display": build_display(boxes),
    }


def main() -> None:
    boxes = build_boxes()
    model = build_model_json(boxes)
    texture = build_texture()
    particle = build_particle_texture()

    TEXTURE_PATH.parent.mkdir(parents=True, exist_ok=True)
    MODEL_PATH.parent.mkdir(parents=True, exist_ok=True)
    texture.save(TEXTURE_PATH)
    particle.save(PARTICLE_PATH)
    MODEL_PATH.write_text(json.dumps(model, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"wrote {TEXTURE_PATH.relative_to(ROOT)} ({texture.size[0]}x{texture.size[1]})")
    print(f"wrote {PARTICLE_PATH.relative_to(ROOT)} ({particle.size[0]}x{particle.size[1]})")
    print(f"wrote {MODEL_PATH.relative_to(ROOT)} ({len(model['elements'])} elements)")


if __name__ == "__main__":
    main()
