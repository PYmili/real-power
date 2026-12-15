"""Generate the Power Sword 3D item model and 256x256 texture atlas.

Usage:
    python tools/generate_power_sword_model.py

Outputs:
    src/main/resources/assets/real-power/models/item/power_sword.json
    src/main/resources/assets/real-power/textures/item/power_sword.png

The model is authored vertically (blade up, y in [-16, 32], 48 model units tall)
and every element is rotated -45 degrees around Z so the silhouette matches the
vanilla handheld diagonal (handle bottom-left, tip top-right). All coordinates
stay inside Minecraft's [-16, 32] element limits.
"""

from __future__ import annotations

import json
import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
MODEL_PATH = ROOT / "src/main/resources/assets/real-power/models/item/power_sword.json"
TEXTURE_PATH = ROOT / "src/main/resources/assets/real-power/textures/item/power_sword.png"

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


def hash01(x: int, y: int, seed: int = 0) -> float:
    n = (x * 374761393 + y * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n ^= n >> 16
    return (n & 0xFFFFFF) / float(0xFFFFFF)


def smoothstep(e0: float, e1: float, v: float) -> float:
    t = clamp01((v - e0) / (e1 - e0))
    return t * t * (3.0 - 2.0 * t)


# --- palette ---------------------------------------------------------------

OBSIDIAN = (16, 10, 20)
DEEP_PURPLE = (44, 30, 66)
MID_PURPLE = (86, 60, 128)
STEEL_DARK = (86, 93, 124)
STEEL_MID = (160, 167, 198)
STEEL_LIGHT = (222, 227, 244)
STEEL_WHITE = (248, 250, 255)
GOLD_DARK = (86, 58, 22)
GOLD_MID = (176, 132, 46)
GOLD_LIGHT = (226, 184, 87)
GOLD_WHITE = (255, 233, 165)
MAGENTA_DARK = (116, 15, 56)
MAGENTA = (255, 45, 111)
MAGENTA_LIGHT = (255, 146, 184)
MAGENTA_WHITE = (255, 230, 240)
VIOLET = (192, 38, 211)
LEATHER_DARK = (30, 18, 24)
LEATHER_MID = (86, 56, 52)
LEATHER_LIGHT = (132, 92, 76)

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
    "steel_strip": (144, 56, 64, 64),
    "gold_strip": (144, 120, 64, 64),
    "dark_strip": (208, 56, 48, 48),
    "hot": (208, 104, 32, 32),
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


def blade_profile(ym: float):
    """Return (silhouette half-width, core socket half-width) at model y."""
    if ym <= 25.0:
        return 2.8, 0.8
    if ym <= 28.5:
        t = (ym - 25.0) / 3.5
        return lerp(2.8, 2.3, t), lerp(0.8, 0.62, t)
    if ym <= 30.5:
        t = (ym - 28.5) / 2.0
        return lerp(2.3, 1.8, t), lerp(0.62, 0.42, t)
    if ym <= 31.5:
        t = ym - 30.5
        return lerp(1.8, 1.1, t), lerp(0.42, 0.26, t)
    t = (ym - 31.5) / 0.5
    return lerp(1.1, 0.55, t), lerp(0.26, 0.12, t)


def rune_intensity(glyph: int, rx: float, ly: float) -> float:
    """Glowing rune mask in glyph cell coords rx, ly in [0, 1]."""
    cx = abs(rx - 0.5) * 2.0
    cy = abs(ly - 0.5) * 2.0
    if glyph == 0:  # diamond outline + core
        d = cx + cy
        if abs(d - 0.72) < 0.14 or d < 0.2:
            return 1.0 - abs(d - 0.72) / 0.14 if abs(d - 0.72) < 0.14 else 1.0
    elif glyph == 1:  # chevron
        d = abs(cy - cx * 0.85)
        if d < 0.2 and cy < 0.82:
            return 1.0 - d / 0.2
    elif glyph == 2:  # bar + crossbar
        if (cx < 0.22 and cy < 0.85) or (cy < 0.2 and cx < 0.75):
            return 1.0
    else:  # lightning bolt
        d = abs(cx - (0.15 + 0.55 * abs(cy - 0.45)))
        if d < 0.18 and cy < 0.86:
            return 1.0 - d / 0.18
    return 0.0


def paint_blade_face(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["blade_face"]
    for py in range(rh):
        for px in range(rw):
            xm = -3.0 + (px + 0.5) / PPU
            ym = 32.0 - (py + 0.5) / PPU
            w, ch = blade_profile(ym)
            ax = abs(xm)
            if ax > w:
                continue
            d_out = w - ax
            noise = hash01(px, py, 11) - 0.5

            if d_out < 0.07:  # dark silhouette rim
                color = (18, 12, 26)
                alpha = 255
            elif d_out < 0.47:  # polished bevel edge
                t = (0.47 - d_out) / 0.40
                color = gradient(
                    [
                        (0.0, (98, 106, 142)),
                        (0.45, (199, 206, 232)),
                        (0.8, (243, 246, 255)),
                        (1.0, (255, 255, 255)),
                    ],
                    t,
                )
                if xm > 0:
                    color = mix(color, STEEL_MID, 0.16)
                alpha = 255
            else:
                # dark obsidian / royal purple plate
                vy = (ym - 3.0) / 29.0
                base = mix((24, 17, 38), (46, 32, 70), 0.2 + 0.65 * vy)
                base = mix(base, (34, 24, 54), 0.12 * math.sin(ym * 1.7))
                base = mix(base, (255, 255, 255), noise * 0.035)
                color = base
                alpha = 255

                if ax <= ch:
                    color = mix((14, 9, 22), (20, 12, 30), 0.4 + 0.4 * math.sin(ym * 3.0))
                elif ax <= ch + 0.11:
                    g = (ax - ch) / 0.11
                    color = mix(MAGENTA, (38, 13, 40), g)
                    color = mix(color, MAGENTA_WHITE, 0.35 * (1.0 - g))
                elif ax <= ch + 0.27:
                    g = (ax - (ch + 0.11)) / 0.16
                    tri = math.sin(math.pi * g)
                    line = mix(GOLD_DARK, GOLD_MID, tri)
                    line = mix(line, GOLD_LIGHT, max(0.0, tri - 0.55) / 0.45)
                    for node in (5.6, 12.0, 15.2, 21.6):
                        if abs(ym - node) < 0.24:
                            line = mix(line, GOLD_WHITE, 1.0 - abs(ym - node) / 0.24)
                    color = line
                else:
                    # glowing rune band between gold trim and bevel
                    z_start = ch + 0.36
                    z_end = w - 0.48
                    if z_end - z_start > 0.16:
                        rx_n = (ax - z_start) / (z_end - z_start)
                        if 0.0 <= rx_n <= 1.0 and 4.0 < ym < 30.9:
                            cell = 2.6
                            idx = int((ym - 3.0) / cell)
                            ly = frac((ym - 3.0) / cell)
                            inten = rune_intensity(idx % 4, rx_n, ly)
                            if inten > 0.0:
                                color = mix(color, MAGENTA_DARK, min(1.0, inten * 1.15) * 0.55)
                                color = mix(color, MAGENTA, inten * 0.92)
                                if inten > 0.78:
                                    color = mix(color, MAGENTA_WHITE, (inten - 0.78) / 0.22 * 0.85)

            # tip heats up into incandescent energy
            if ym > 30.0:
                tg = (ym - 30.0) / 2.0
                color = mix(color, (255, 96, 154), 0.34 * tg)
                if ax < w * 0.48:
                    color = mix(color, (255, 228, 238), 0.45 * tg * (1.0 - ax / (w * 0.48)))
                if 30.5 < ym < 31.9 and ax < 0.36:
                    color = mix(color, MAGENTA_WHITE, 0.55)
            if ym < 3.4:
                color = mix(color, (18, 12, 26), 0.35)

            img.putpixel((rx + px, ry + py), (*color, alpha))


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
                [
                    (0.0, STEEL_DARK),
                    (0.45, STEEL_MID),
                    (0.78, STEEL_LIGHT),
                    (1.0, STEEL_WHITE),
                ],
                b,
            )
            color = mix(color, (255, 255, 255), (hash01(px, py, 21) - 0.5) * 0.06)
            if ym > 29.0:
                color = mix(color, (255, 150, 186), 0.42 * (ym - 29.0) / 3.0)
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
            # bright energy nodes
            for node in (5.4, 10.0, 14.6, 19.2, 23.8, 28.4):
                dy = abs(ym - node)
                if dy < 0.75:
                    boost = (1.0 - dy / 0.75) ** 1.5
                    color = mix(color, (255, 246, 250), 0.62 * boost * max(0.0, 1.0 - ax * 0.9))
            # crackling filaments
            z1 = abs(xm - 0.32 * math.sin(ym * 4.2))
            z2 = abs(xm + 0.38 * math.sin(ym * 3.3 + 1.3))
            if z1 < 0.06 or z2 < 0.05:
                color = mix(color, MAGENTA_WHITE, 0.55)
            if ym > 30.0:
                color = mix(color, (255, 238, 246), 0.55 * (ym - 30.0) / 2.0)
            if ym < 4.2:
                color = mix(color, (70, 12, 48), 0.25)
            img.putpixel((rx + px, ry + py), (*color, 255))


def paint_guard_face(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["guard_face"]

    def in_rect(xm, ym, x0, x1, y0, y1):
        return x0 <= xm <= x1 and y0 <= ym <= y1

    def wing_box(xm, ym):
        ax = abs(xm)
        boxes = [
            (2.3, 5.8, 0.4, 2.6, 0),
            (5.6, 7.9, 1.4, 3.2, 1),
            (7.7, 9.8, 2.4, 3.9, 2),
            (3.6, 5.6, -1.4, 0.5, 3),
        ]
        for x0, x1, y0, y1, idx in boxes:
            if x0 <= ax <= x1 and y0 <= ym <= y1:
                return idx, x0, x1, y0, y1
        return None

    for py in range(rh):
        for px in range(rw):
            xm = -10.0 + (px + 0.5) / PPU
            ym = 4.0 - (py + 0.5) / PPU
            ax = abs(xm)
            noise = hash01(px, py, 31) - 0.5
            color = None

            # lower collar band
            if in_rect(xm, ym, -2.5, 2.5, -2.4, -1.4) and (ax > 2.3 or ym < -1.6):
                ny = (ym + 2.4) / 1.0
                color = gradient(
                    [(0.0, GOLD_DARK), (0.3, GOLD_MID), (0.72, GOLD_LIGHT), (1.0, GOLD_DARK)],
                    ny,
                )
                color = mix(color, (26, 16, 12), 0.5 if abs(ax - 2.5) < 0.1 or abs(ym + 2.4) < 0.08 else 0.0)
                if abs(ax - 2.12) < 0.18 and abs(ym + 1.9) < 0.18:
                    color = GOLD_WHITE

            # central housing
            if in_rect(xm, ym, -2.3, 2.3, -1.6, 3.4):
                edge = min(2.3 - ax, ym + 1.6, 3.4 - ym)
                # base dark gunmetal
                shade = 0.25 + 0.55 * math.cos((xm / 2.3) * 1.25) * math.cos(((ym - 0.9) / 2.5) * 1.05)
                base = mix((20, 14, 32), (58, 42, 86), clamp01(shade))
                base = mix(base, (255, 255, 255), noise * 0.04)
                color = base
                if edge < 0.3:  # gilded frame
                    t = 1.0 - edge / 0.3
                    frame = gradient(
                        [(0.0, GOLD_DARK), (0.35, GOLD_MID), (0.75, GOLD_LIGHT), (1.0, GOLD_WHITE)],
                        0.25 + 0.55 * t,
                    )
                    if ym < -1.2 or (xm > 0 and abs(ym - 0.9) > 1.9):
                        frame = mix(frame, GOLD_DARK, 0.25)
                    color = frame
                    if edge < 0.07:
                        color = mix(GOLD_DARK, (24, 15, 12), 0.5)
                else:
                    # sunburst engravings around the gem socket
                    r = math.hypot(xm, ym - 1.45)
                    ang = math.atan2(ym - 1.45, xm)
                    sector = abs(frac(ang / (math.pi / 6.0) + 0.5) - 0.5)
                    if 1.78 < r < 3.0 and sector < 0.09:
                        color = mix(color, GOLD_MID, 0.8 * smoothstep(1.78, 1.95, r) * (1.0 - smoothstep(2.7, 3.0, r)))
                    if 1.5 <= r < 1.72:  # bezel
                        bt = (r - 1.5) / 0.22
                        color = gradient([(0.0, GOLD_DARK), (0.45, GOLD_LIGHT), (0.8, GOLD_MID), (1.0, GOLD_DARK)], bt)
                    elif 1.28 <= r < 1.5:  # glow ring
                        gt = (r - 1.28) / 0.22
                        color = mix((60, 14, 52), MAGENTA, 0.35 + 0.65 * math.sin(gt * math.pi))
                        color = mix(color, MAGENTA_WHITE, 0.35 * math.sin(gt * math.pi) ** 3)
                    elif r < 1.28:  # socket behind the 3D gem
                        color = mix((16, 9, 24), (40, 14, 46), clamp01((1.28 - r) / 1.28))
                    # lower inlay stripe
                    if -1.28 < ym < -1.02 and ax < 1.92:
                        t = 1.0 - abs(ym + 1.15) / 0.13
                        color = mix(color, MAGENTA, clamp01(t * 1.2))
                        if t > 0.72:
                            color = mix(color, MAGENTA_WHITE, (t - 0.72) / 0.28)
                    if ym > 2.78 and ax < 2.02:  # gilded top cap
                        ty = (ym - 2.78) / 0.55
                        color = gradient([(0.0, GOLD_DARK), (0.45, GOLD_LIGHT), (1.0, GOLD_MID)], ty)
                # corner rivets
                for rvx, rvy in ((-1.95, 3.02), (1.95, 3.02), (-1.95, -1.22), (1.95, -1.22)):
                    if math.hypot(xm - rvx, ym - rvy) < 0.17:
                        color = GOLD_WHITE

            # sweeping wings
            wb = wing_box(xm, ym)
            if wb is not None:
                idx, x0, x1, y0, y1 = wb
                ny = (ym - y0) / (y1 - y0)
                if idx == 3:  # lower fang
                    base = gradient([(0.0, GOLD_DARK), (0.5, GOLD_MID), (1.0, (120, 84, 34))], ny)
                else:
                    base = gradient(
                        [(0.0, (96, 66, 24)), (0.35, GOLD_MID), (0.72, GOLD_LIGHT), (0.9, GOLD_WHITE), (1.0, GOLD_LIGHT)],
                        ny,
                    )
                # feather ridges sweeping along the wing
                ridge = frac((ym + ax * 0.26) / 0.62)
                if ridge < 0.16:
                    base = mix(base, (52, 34, 18), 0.65)
                elif ridge < 0.28:
                    base = mix(base, GOLD_WHITE, 0.25)
                # outline
                if ny < 0.08 or ny > 0.94 or ax > x1 - 0.06 or ax < x0 + 0.06:
                    base = mix(base, (28, 18, 14), 0.7)
                # magenta inlay marks
                marks = ((6.9, 2.35), (8.85, 3.2))
                for mx, my in marks:
                    dm = abs(ax - mx) / 0.42 + abs(ym - my) / 0.42
                    if dm < 1.0:
                        base = mix(base, MAGENTA, 0.35 + 0.65 * (1.0 - dm))
                        if dm < 0.3:
                            base = mix(base, MAGENTA_WHITE, 0.85)
                if idx == 3 and abs(ax - 4.6) < 0.16 and abs(ym + 0.45) < 0.16:
                    base = mix(base, MAGENTA, 0.7)
                base = mix(base, (255, 255, 255), noise * 0.045)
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
            noise = hash01(px, py, 41) - 0.5
            color = None

            if -1.5 <= xm <= 1.5 and -16.0 <= ym <= -15.55:  # cap
                ny = (ym + 16.0) / 0.45
                color = gradient([(0.0, (52, 34, 16)), (0.45, GOLD_DARK), (0.8, GOLD_MID), (1.0, GOLD_LIGHT)], ny)
                if ax > 1.38 or ym < -15.94:
                    color = mix(color, (24, 15, 12), 0.7)
            if -2.7 <= xm <= 2.7 and -15.6 <= ym <= -14.3:  # body
                ny = (ym + 15.6) / 1.3
                base = gradient(
                    [(0.0, (88, 58, 22)), (0.35, GOLD_MID), (0.68, GOLD_LIGHT), (0.88, GOLD_WHITE), (1.0, GOLD_MID)],
                    ny,
                )
                edge = min(2.7 - ax, ym + 15.6, -14.3 - ym)
                if edge < 0.12:
                    base = mix(base, (26, 17, 12), 0.75)
                # radial engraving from the gem
                r = math.hypot(xm, ym + 15.0)
                ang = math.atan2(ym + 15.0, xm)
                sector = abs(frac(ang / (math.pi / 8.0) + 0.5) - 0.5)
                if 1.2 < r < 2.4 and sector < 0.12:
                    base = mix(base, (80, 52, 20), 0.7)
                if 0.98 <= r < 1.22:  # bezel
                    bt = (r - 0.98) / 0.24
                    base = gradient([(0.0, GOLD_WHITE), (0.4, GOLD_LIGHT), (0.75, GOLD_DARK), (1.0, GOLD_MID)], bt)
                elif 0.78 <= r < 0.98:  # glow socket ring
                    gt = (r - 0.78) / 0.2
                    base = mix((58, 14, 50), MAGENTA, 0.4 + 0.6 * math.sin(gt * math.pi))
                    base = mix(base, MAGENTA_WHITE, 0.3 * math.sin(gt * math.pi) ** 2)
                elif r < 0.78:
                    base = mix((16, 9, 24), (42, 15, 48), clamp01((0.78 - r) / 0.78))
                for rvx in (-2.42, 2.42):
                    if math.hypot(xm - rvx, ym + 14.95) < 0.16:
                        base = GOLD_WHITE
                color = mix(base, (255, 255, 255), noise * 0.04)
            if -2.3 <= xm <= 2.3 and -14.5 <= ym <= -13.75:  # upper collar
                ny = (ym + 14.5) / 0.75
                base = mix((26, 19, 40), (60, 46, 88), ny)
                if ny < 0.18 or ny > 0.82:
                    base = gradient([(0.0, GOLD_DARK), (0.5, GOLD_LIGHT), (1.0, GOLD_MID)], frac(ny * 5.0))
                if ax < 1.35 and abs(ym + 14.12) < 0.09:
                    base = mix(base, MAGENTA, 0.85)
                if ax > 2.2:
                    base = mix(base, (22, 14, 20), 0.6)
                color = mix(base, (255, 255, 255), noise * 0.04)
            if color is not None:
                img.putpixel((rx + px, ry + py), (*color, 255))


def paint_grip(img: Image.Image) -> None:
    rx, ry, rw, rh = REGIONS["grip"]
    for py in range(rh):
        for px in range(rw):
            xm = -1.5 + (px + 0.5) / PPU
            ym = -1.8 - (py + 0.5) / PPU
            nx = xm / 1.45
            light = 1.0 - 0.62 * abs(nx) + 0.30 * math.exp(-((xm + 0.34) / 0.42) ** 2)
            base = mix(LEATHER_DARK, LEATHER_LIGHT, clamp01(light * 0.78))
            base = mix(base, (255, 255, 255), (hash01(px, py, 51) - 0.5) * 0.06)

            # crossing gold-bronze straps
            d1 = ym + xm * 1.12
            d2 = ym - xm * 1.12
            c1 = abs(frac(d1 / 1.58) - 0.5) * 1.58
            c2 = abs(frac(d2 / 1.58) - 0.5) * 1.58
            strap = min(c1, c2)
            if strap < 0.115:
                st = strap / 0.115
                gold = gradient(
                    [(0.0, (70, 46, 18)), (0.35, GOLD_MID), (0.68, GOLD_LIGHT), (0.9, GOLD_WHITE), (1.0, GOLD_MID)],
                    1.0 - st,
                )
                gold = mix((22, 12, 12), gold, clamp01(light * 1.05))
                base = gold
            elif strap < 0.2:
                base = mix(base, (18, 10, 14), 0.55)

            # thin glowing seam down the centre
            if abs(xm) < 0.11:
                cell = frac((ym + 12.8) / 2.4)
                glow = 0.35 + 0.65 * math.sin(cell * math.pi) ** 2
                base = mix(base, MAGENTA_DARK, 0.6)
                base = mix(base, MAGENTA, 0.55 * glow)
                if abs(xm) < 0.04 and glow > 0.8:
                    base = mix(base, MAGENTA_WHITE, 0.7)
            img.putpixel((rx + px, ry + py), (*base, 255))


def paint_tile(img: Image.Image, name: str) -> None:
    rx, ry, rw, rh = REGIONS[name]
    for py in range(rh):
        for px in range(rw):
            u = (px + 0.5) / rw
            v = (py + 0.5) / rh
            noise = hash01(px, py, 61 + len(name)) - 0.5
            if name == "gold_strip":
                base = gradient(
                    [(0.0, (92, 62, 24)), (0.25, GOLD_MID), (0.55, GOLD_LIGHT), (0.78, GOLD_WHITE), (1.0, GOLD_MID)],
                    0.18 + 0.55 * v + 0.14 * math.sin((u + v) * 5.0),
                )
                sheen = math.exp(-(((u - v * 0.6) - 0.18) / 0.12) ** 2)
                base = mix(base, GOLD_WHITE, 0.35 * sheen)
                if abs(((u * 2.0 + v) % 0.5) - 0.25) < 0.035:
                    base = mix(base, GOLD_DARK, 0.55)
            elif name == "dark_strip":
                base = mix((18, 13, 30), (66, 52, 98), 0.25 + 0.55 * (1.0 - v))
                sheen = math.exp(-(((u - v * 0.7) - 0.22) / 0.13) ** 2)
                base = mix(base, (150, 140, 200), 0.28 * sheen)
                base = mix(base, (10, 7, 18), 0.55 * smoothstep(0.82, 1.0, v))
            elif name == "steel_strip":
                base = gradient(
                    [(0.0, (84, 91, 122)), (0.35, STEEL_MID), (0.65, STEEL_LIGHT), (0.85, STEEL_WHITE), (1.0, STEEL_MID)],
                    0.2 + 0.55 * v + 0.12 * math.sin((u * 2.0 - v) * 4.0),
                )
                sheen = math.exp(-(((u - v * 0.8) - 0.15) / 0.14) ** 2)
                base = mix(base, (255, 255, 255), 0.4 * sheen)
            elif name == "gem":
                nx = (px - (rw - 1) / 2.0) / (rw / 2.0)
                ny = (py - (rh - 1) / 2.0) / (rh / 2.0)
                r = min(1.0, math.hypot(nx, ny))
                ang = math.atan2(ny, nx)
                facet = int((ang + math.pi) / (math.pi / 3.0)) % 6
                brights = (0.62, 0.9, 1.25, 0.72, 1.05, 0.55)
                b = brights[facet]
                base = gradient(
                    [(0.0, (255, 236, 244)), (0.3, (255, 150, 188)), (0.58, MAGENTA), (0.82, VIOLET), (1.0, (78, 14, 72))],
                    1.0 - clamp01(r * 0.85 * b),
                )
                # facet edges
                seg = abs(frac(ang / (math.pi / 3.0) + 0.5) - 0.5)
                if seg < 0.045 or r > 0.92:
                    base = mix(base, (48, 10, 52), 0.6)
                # top-left glint
                glint = math.exp(-(((nx + 0.32) / 0.18) ** 2 + ((ny + 0.38) / 0.22) ** 2))
                base = mix(base, (255, 252, 254), 0.85 * glint)
                if abs(nx + ny + 0.25) < 0.08 and nx < 0.1:
                    base = mix(base, (255, 255, 255), 0.75)
            elif name == "hot":
                nx = (px - (rw - 1) / 2.0) / (rw / 2.0)
                ny = (py - (rh - 1) / 2.0) / (rh / 2.0)
                r = clamp01(math.hypot(nx, ny))
                base = gradient(
                    [(0.0, (255, 248, 252)), (0.25, (255, 196, 220)), (0.5, MAGENTA), (0.78, VIOLET), (1.0, (72, 13, 64))],
                    r,
                )
                glow = math.exp(-(((nx + 0.25) ** 2 + (ny + 0.25) ** 2) / 0.2))
                base = mix(base, (255, 255, 255), 0.4 * glow)
            else:  # leather
                base = mix(LEATHER_DARK, LEATHER_MID, 0.3 + 0.5 * (1.0 - v))
                if abs(u - 0.5) < 0.05:
                    base = mix(base, GOLD_MID, 0.75)
            base = mix(base, (255, 255, 255), noise * 0.05)
            img.putpixel((rx + px, ry + py), (*base, 255))


def build_texture() -> Image.Image:
    img = Image.new("RGBA", (ATLAS, ATLAS), (0, 0, 0, 0))
    paint_blade_face(img)
    paint_blade_edge(img)
    paint_core(img)
    paint_guard_face(img)
    paint_pommel_face(img)
    paint_grip(img)
    for tile in ("gold_strip", "dark_strip", "steel_strip", "gem", "hot", "leather"):
        paint_tile(img, tile)
    return img


# --- model geometry --------------------------------------------------------

# Materials: ("canvas", region) or ("tile", region)
BLADE_FACE = ("canvas", "blade_face")
BLADE_EDGE = ("canvas", "blade_edge")
CORE = ("canvas", "core")
GUARD_FACE = ("canvas", "guard_face")
POMMEL_FACE = ("canvas", "pommel_face")
GRIP = ("canvas", "grip")
GOLD = ("tile", "gold_strip")
DARK = ("tile", "dark_strip")
STEEL = ("tile", "steel_strip")
GEM = ("tile", "gem")
HOT = ("tile", "hot")
LEATHER = ("tile", "leather")

ALL_FACES = ("south", "north", "east", "west", "up", "down")


def box(name, frm, to, faces):
    return {"name": name, "from": frm, "to": to, "faces": faces}


def uniform(frm_mat):
    return {f: frm_mat for f in ALL_FACES}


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


def guard_faces():
    return {
        "south": GUARD_FACE,
        "north": GUARD_FACE,
        "east": GOLD,
        "west": GOLD,
        "up": GOLD,
        "down": GOLD,
    }


def grip_faces():
    return {
        "south": GRIP,
        "north": GRIP,
        "east": GRIP,
        "west": GRIP,
        "up": LEATHER,
        "down": LEATHER,
    }


def pommel_faces():
    return {
        "south": POMMEL_FACE,
        "north": POMMEL_FACE,
        "east": GOLD,
        "west": GOLD,
        "up": GOLD,
        "down": GOLD,
    }


def gem_faces():
    return uniform(GEM)


def build_boxes():
    boxes = []

    # blade plates (large, stepped taper to the tip)
    boxes.append(box("blade_base", (-2.8, 3.0, -0.55), (2.8, 25.0, 0.55), blade_faces()))
    boxes.append(box("blade_taper_1", (-2.3, 25.0, -0.50), (2.3, 28.5, 0.50), blade_faces()))
    boxes.append(box("blade_taper_2", (-1.8, 28.5, -0.44), (1.8, 30.5, 0.44), blade_faces()))
    boxes.append(box("blade_taper_3", (-1.1, 30.5, -0.36), (1.1, 31.5, 0.36), blade_faces()))
    boxes.append(box("blade_tip", (-0.55, 31.5, -0.28), (0.55, 32.0, 0.28), blade_faces()))

    # raised energy core spine
    boxes.append(box("core_base", (-0.8, 4.0, -0.78), (0.8, 24.6, 0.78), core_faces()))
    boxes.append(box("core_taper_1", (-0.62, 24.6, -0.66), (0.62, 28.4, 0.66), core_faces()))
    boxes.append(box("core_taper_2", (-0.42, 28.4, -0.52), (0.42, 30.4, 0.52), core_faces()))
    boxes.append(box("core_taper_3", (-0.26, 30.4, -0.38), (0.26, 31.6, 0.38), core_faces()))
    boxes.append(box("core_clasp_low", (-1.05, 8.2, -0.96), (1.05, 8.9, 0.96), uniform(GOLD)))
    boxes.append(box("core_clasp_high", (-1.05, 18.0, -0.96), (1.05, 18.7, 0.96), uniform(GOLD)))

    # crossguard: central housing, collar, sweeping wings, gem
    boxes.append(box("guard_collar", (-2.5, -2.4, -1.05), (2.5, -1.4, 1.05), uniform(GOLD)))
    boxes.append(box("guard_housing", (-2.3, -1.6, -1.3), (2.3, 3.4, 1.3), guard_faces()))
    for sign, side in ((-1, "left"), (1, "right")):
        def xs(a, b):
            return (a, b) if sign > 0 else (-b, -a)

        boxes.append(box(f"guard_{side}_inner", (xs(2.3, 5.8)[0], 0.4, -0.9), (xs(2.3, 5.8)[1], 2.6, 0.9), guard_faces()))
        boxes.append(box(f"guard_{side}_mid", (xs(5.6, 7.9)[0], 1.4, -0.72), (xs(5.6, 7.9)[1], 3.2, 0.72), guard_faces()))
        boxes.append(box(f"guard_{side}_tip", (xs(7.7, 9.8)[0], 2.4, -0.56), (xs(7.7, 9.8)[1], 3.9, 0.56), guard_faces()))
        boxes.append(box(f"guard_{side}_fang", (xs(3.6, 5.6)[0], -1.4, -0.7), (xs(3.6, 5.6)[1], 0.5, 0.7), guard_faces()))
    boxes.append(box("guard_gem", (-1.15, 0.35, -1.68), (1.15, 2.55, 1.68), gem_faces()))

    # grip with three gold rings
    boxes.append(box("grip", (-1.15, -12.6, -0.95), (1.15, -2.2, 0.95), grip_faces()))
    boxes.append(box("grip_ring_top", (-1.42, -4.5, -1.18), (1.42, -3.8, 1.18), uniform(GOLD)))
    boxes.append(box("grip_ring_mid", (-1.42, -8.6, -1.18), (1.42, -7.9, 1.18), uniform(GOLD)))
    boxes.append(box("grip_ring_low", (-1.42, -12.3, -1.18), (1.42, -11.6, 1.18), uniform(GOLD)))

    # pommel
    boxes.append(box("pommel_neck", (-1.5, -13.8, -0.95), (1.5, -12.6, 0.95), uniform(DARK)))
    boxes.append(box("pommel_upper", (-2.3, -14.5, -1.1), (2.3, -13.75, 1.1), pommel_faces()))
    boxes.append(box("pommel_body", (-2.7, -15.6, -1.25), (2.7, -14.3, 1.25), pommel_faces()))
    boxes.append(box("pommel_cap", (-1.5, -16.0, -0.75), (1.5, -15.55, 0.75), pommel_faces()))
    boxes.append(box("pommel_gem", (-0.95, -15.35, -1.55), (0.95, -14.55, 1.55), gem_faces()))

    return boxes


# --- JSON model ------------------------------------------------------------


def face_uv(face: str, frm, to, material) -> list[float]:
    kind, region = material
    x0, y0, z0 = frm
    x1, y1, z1 = to

    if kind == "canvas":
        if face in ("south", "north"):
            # canvas art is horizontally symmetric, so sharing the south mapping
            # keeps UV rects ordered (u0 < u1, v0 < v1) on both faces
            u0, v0 = canvas_px(region, x0, y1)
            u1, v1 = canvas_px(region, x1, y0)
        elif face in ("west", "east"):
            u0, v0 = canvas_px(region, z0, y1)
            u1, v1 = canvas_px(region, z1, y0)
        else:
            raise ValueError(f"canvas material does not support face {face}")
        return [uv_value(u0), uv_value(v0), uv_value(u1), uv_value(v1)]

    # tile: map a w x h unit patch from the tile's top-left corner
    rx, ry, rw, rh = REGIONS[region]
    if face in ("south", "north"):
        w, h = x1 - x0, y1 - y0
    elif face in ("east", "west"):
        w, h = z1 - z0, y1 - y0
    else:
        w, h = x1 - x0, z1 - z0
    pw, ph = w * PPU, h * PPU
    if pw > rw + 0.01 or ph > rh + 0.01:
        raise ValueError(f"tile {region} too small for {face} face {w}x{h}")
    u0, v0 = rx, ry
    u1, v1 = rx + pw, ry + ph
    return [uv_value(u0), uv_value(v0), uv_value(u1), uv_value(v1)]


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
        elements.append(
            {
                "from": list(b["from"]),
                "to": list(b["to"]),
                "rotation": {"origin": [0, 0, 0], "axis": "z", "angle": SWORD_ROTATION},
                "faces": faces,
            }
        )

    # geometric centre after the -45 degree element rotation
    cos_r = math.cos(math.radians(SWORD_ROTATION))
    sin_r = math.sin(math.radians(SWORD_ROTATION))
    xs, ys = [], []
    for b in boxes:
        x0, y0, z0 = b["from"]
        x1, y1, z1 = b["to"]
        for x in (x0, x1):
            for y in (y0, y1):
                xs.append(x * cos_r - y * sin_r)
                ys.append(x * sin_r + y * cos_r)
    cx = (min(xs) + max(xs)) / 2.0
    cy = (min(ys) + max(ys)) / 2.0
    cz = 0.0

    def y_rot_center(angle_deg, scale):
        a = math.radians(angle_deg)
        rx = cx * math.cos(a) + cz * math.sin(a)
        rz = -cx * math.sin(a) + cz * math.cos(a)
        return rx * scale, cy * scale, rz * scale

    def centered(rotation, target, scale):
        # only Y-axis rotation is used for gui/fixed/ground/head contexts
        r = y_rot_center(rotation[1], scale)
        return [
            round(target[0] - r[0], 3),
            round(target[1] - r[1], 3),
            round(target[2], 3),
        ]

    # Hand contexts keep vanilla handheld rotations and are scaled down relative
    # to the 48-unit model (still ~1.5x larger than a vanilla sword in hand).
    # Translations are shifted so the grip stays where the vanilla sword grip
    # sits in the hand (the model's grip is no longer at the origin).
    display = {
        "thirdperson_righthand": {
            "rotation": [0, -90, 55],
            "translation": [0, 2.512, 0.762],
            "scale": [0.68, 0.68, 0.68],
        },
        "thirdperson_lefthand": {
            "rotation": [0, 90, -55],
            "translation": [0, 4.262, 1.988],
            "scale": [0.68, 0.68, 0.68],
        },
        "firstperson_righthand": {
            "rotation": [0, -90, 25],
            "translation": [1.13, 1.754, 0.604],
            "scale": [0.5, 0.5, 0.5],
        },
        "firstperson_lefthand": {
            "rotation": [0, 90, -25],
            "translation": [1.13, 2.674, 2.576],
            "scale": [0.5, 0.5, 0.5],
        },
        "gui": {
            "rotation": [0, -20, 0],
            "translation": centered([0, -20, 0], [0, 0, 0], 0.45),
            "scale": [0.45, 0.45, 0.45],
        },
        "ground": {
            "rotation": [0, 0, 0],
            "translation": centered([0, 0, 0], [0, 2, 0], 0.45),
            "scale": [0.45, 0.45, 0.45],
        },
        "fixed": {
            "rotation": [0, 180, 0],
            "translation": centered([0, 180, 0], [0, 0, 0], 0.45),
            "scale": [0.45, 0.45, 0.45],
        },
        "head": {
            "rotation": [0, 180, 0],
            "translation": centered([0, 180, 0], [0, 13, 7], 0.5),
            "scale": [0.5, 0.5, 0.5],
        },
    }

    return {
        "gui_light": "front",
        "textures": {
            "all": "real-power:item/power_sword",
            "particle": "real-power:item/power_sword",
        },
        "elements": elements,
        "display": display,
    }


def main() -> None:
    boxes = build_boxes()
    model = build_model_json(boxes)
    texture = build_texture()

    TEXTURE_PATH.parent.mkdir(parents=True, exist_ok=True)
    MODEL_PATH.parent.mkdir(parents=True, exist_ok=True)
    texture.save(TEXTURE_PATH)
    MODEL_PATH.write_text(json.dumps(model, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {TEXTURE_PATH.relative_to(ROOT)} ({texture.size[0]}x{texture.size[1]})")
    print(f"wrote {MODEL_PATH.relative_to(ROOT)} ({len(model['elements'])} elements)")


if __name__ == "__main__":
    main()
