"""Render offline preview images for the Power Sword item model (verification/evidence tool).

Requires Pillow (``pip install pillow``).

Usage:
    python tools/render_power_sword_preview.py [output.png]

The GUI panel applies the model's real ``display.gui`` transform with Minecraft
1.21.4 semantics: ``p = T + R * S * (v - (8, 8, 8))`` (element coords / 16 are
shifted by the renderer's local (-0.5, -0.5, -0.5) translation before the
item transform's rotation/scale, and JOML's rotationXYZ is Rx * Ry * Rz).
"""

from __future__ import annotations

import json
import math
import sys
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
MODEL_PATH = ROOT / "src/main/resources/assets/real-power/models/item/power_sword.json"
TEXTURE_PATH = ROOT / "src/main/resources/assets/real-power/textures/item/power_sword.png"
DEFAULT_OUT = ROOT / "docs/reports/images/power-sword-model-preview.png"

# Face vertex order from Minecraft FaceInfo; vertices map to UV corners:
# 0:(u0,v0) 1:(u0,v1) 2:(u1,v1) 3:(u1,v0)
FACE_VERTS = {
    "south": lambda x0, y0, z0, x1, y1, z1: [(x0, y1, z1), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1)],
    "north": lambda x0, y0, z0, x1, y1, z1: [(x1, y1, z0), (x1, y0, z0), (x0, y0, z0), (x0, y1, z0)],
    "west": lambda x0, y0, z0, x1, y1, z1: [(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)],
    "east": lambda x0, y0, z0, x1, y1, z1: [(x1, y1, z1), (x1, y0, z1), (x1, y0, z0), (x1, y1, z0)],
    "up": lambda x0, y0, z0, x1, y1, z1: [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)],
    "down": lambda x0, y0, z0, x1, y1, z1: [(x0, y0, z1), (x0, y0, z0), (x1, y0, z0), (x1, y0, z1)],
}
SHADE = {"south": 1.0, "north": 0.84, "east": 0.68, "west": 0.72, "up": 0.60, "down": 0.52}
UV_CORNERS = [(0, 0), (0, 1), (1, 1), (1, 0)]


def q_rot_xyz(rx: float, ry: float, rz: float):
    """JOML Quaternionf.rotationXYZ (equivalent to Rx * Ry * Rz)."""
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
    return (
        m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2],
        m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
        m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2],
    )


def rot_z(p, deg):
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    x, y, z = p
    return (x * c - y * s, x * s + y * c, z)


def rot_x(p, deg):
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    x, y, z = p
    return (x, y * c - z * s, y * s + z * c)


def rot_y(p, deg):
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    x, y, z = p
    return (x * c + z * s, y, -x * s + z * c)


def load_model():
    model = json.loads(MODEL_PATH.read_text(encoding="utf-8"))
    atlas = Image.open(TEXTURE_PATH).convert("RGBA")
    width, height = atlas.size
    faces = []
    for el in model["elements"]:
        x0, y0, z0 = el["from"]
        x1, y1, z1 = el["to"]
        rot = el.get("rotation")
        for fname, fdata in el["faces"].items():
            if fdata.get("texture") != "#all":
                continue
            verts = FACE_VERTS[fname](x0, y0, z0, x1, y1, z1)
            if rot:
                origin = rot["origin"]
                ang = rot["angle"]
                moved = []
                for v in verts:
                    local = (v[0] - origin[0], v[1] - origin[1], v[2] - origin[2])
                    r = rot_z(local, ang)
                    moved.append((r[0] + origin[0], r[1] + origin[1], r[2] + origin[2]))
                verts = moved
            u0, v0, u1, v1 = fdata["uv"]
            uvs = []
            for cu, cv in UV_CORNERS:
                u = u0 + (u1 - u0) * cu
                v = v0 + (v1 - v0) * cv
                uvs.append((u / 16.0 * width, v / 16.0 * height))
            faces.append((fname, verts, uvs))
    return model, atlas, faces


def sample_bilinear(apix, width, height, u, v):
    u = min(max(u - 0.5, 0.0), width - 1.001)
    v = min(max(v - 0.5, 0.0), height - 1.001)
    x0, y0 = int(u), int(v)
    fx, fy = u - x0, v - y0
    x1, y1 = min(x0 + 1, width - 1), min(y0 + 1, height - 1)
    c00, c10, c01, c11 = apix[x0, y0], apix[x1, y0], apix[x0, y1], apix[x1, y1]
    out = []
    for i in range(4):
        out.append(
            int(
                round(
                    c00[i] * (1 - fx) * (1 - fy)
                    + c10[i] * fx * (1 - fy)
                    + c01[i] * (1 - fx) * fy
                    + c11[i] * fx * fy
                )
            )
        )
    return out


def render(faces, atlas, out_w, out_h, supersample, transform, zoom, cx, cy, bg=(22, 24, 34, 255)):
    width, height = atlas.size
    apix = atlas.load()
    rw, rh = out_w * supersample, out_h * supersample
    img = Image.new("RGBA", (rw, rh), bg)
    pix = img.load()
    zbuf = [[-1e9] * rw for _ in range(rh)]

    projected = []
    for fname, verts, uvs in faces:
        p3 = []
        for v in verts:
            q = transform(v)
            sx = cx * supersample + q[0] * zoom * supersample
            sy = cy * supersample - q[1] * zoom * supersample
            p3.append((sx, sy, q[2]))
        projected.append((fname, p3, uvs))

    for fname, p3, uvs in projected:
        shade = SHADE[fname]
        for tri in ((0, 1, 2), (0, 2, 3)):
            a, b, c = (p3[i] for i in tri)
            ua, ub, uc = (uvs[i] for i in tri)
            minx = max(0, int(math.floor(min(a[0], b[0], c[0]))))
            maxx = min(rw - 1, int(math.ceil(max(a[0], b[0], c[0]))))
            miny = max(0, int(math.floor(min(a[1], b[1], c[1]))))
            maxy = min(rh - 1, int(math.ceil(max(a[1], b[1], c[1]))))
            if minx > maxx or miny > maxy:
                continue
            denom = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
            if abs(denom) < 1e-9:
                continue
            inv = 1.0 / denom
            for py in range(miny, maxy + 1):
                pyf = py + 0.5
                for px in range(minx, maxx + 1):
                    pxf = px + 0.5
                    w0 = ((b[1] - c[1]) * (pxf - c[0]) + (c[0] - b[0]) * (pyf - c[1])) * inv
                    w1 = ((c[1] - a[1]) * (pxf - c[0]) + (a[0] - c[0]) * (pyf - c[1])) * inv
                    w2 = 1.0 - w0 - w1
                    if w0 < -0.001 or w1 < -0.001 or w2 < -0.001:
                        continue
                    z = w0 * a[2] + w1 * b[2] + w2 * c[2]
                    if z <= zbuf[py][px]:
                        continue
                    u = w0 * ua[0] + w1 * ub[0] + w2 * uc[0]
                    v = w0 * ua[1] + w1 * ub[1] + w2 * uc[1]
                    tex = sample_bilinear(apix, width, height, u, v)
                    if tex[3] < 24:
                        continue
                    zbuf[py][px] = z
                    pix[px, py] = (
                        int(tex[0] * shade),
                        int(tex[1] * shade),
                        int(tex[2] * shade),
                        255,
                    )
    for py in range(rh):
        row = zbuf[py]
        for px in range(rw):
            if row[px] <= -1e8:
                pix[px, py] = bg
    if supersample != 1:
        img = img.resize((out_w, out_h), Image.LANCZOS)
    return img


def render_autofit(faces, atlas, out_w, out_h, transform, margin=0.07, bg=(22, 24, 34, 255)):
    pts = [transform(v) for _, verts, _ in faces for v in verts]
    xs = [p[0] for p in pts]
    ys = [p[1] for p in pts]
    minx, maxx, miny, maxy = min(xs), max(xs), min(ys), max(ys)
    cxm, cym = (minx + maxx) / 2.0, (miny + maxy) / 2.0
    zoom = min(out_w * (1 - 2 * margin) / (maxx - minx), out_h * (1 - 2 * margin) / (maxy - miny))

    def shifted(v):
        q = transform(v)
        return (q[0] - cxm, q[1] - cym, q[2])

    return render(faces, atlas, out_w, out_h, 2, shifted, zoom, out_w / 2, out_h / 2, bg)


def gui_transform(model):
    ctx = model["display"]["gui"]
    rot, trans, scale = ctx["rotation"], ctx["translation"], ctx["scale"]
    basis = q_to_mat(q_rot_xyz(*rot))

    def apply(v):
        local = ((v[0] - 8.0) * scale[0], (v[1] - 8.0) * scale[1], (v[2] - 8.0) * scale[2])
        r = mat_vec(basis, local)
        return (trans[0] + r[0], trans[1] + r[1], trans[2] + r[2])

    return apply


def main():
    out_path = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_OUT
    model, atlas, faces = load_model()

    front = render_autofit(faces, atlas, 640, 640, lambda v: v)
    threeq = render_autofit(faces, atlas, 640, 640, lambda v: rot_x(rot_y(v, -28), -12))

    # GUI: exact display.gui transform in model units (1 unit = 1 GUI pixel at scale 1);
    # draw a 16x16 slot (zoomed 22x) to verify centring and fit.
    gui_zoom = 22.0
    gui = render(
        faces, atlas, 480, 480, 2,
        transform=gui_transform(model),
        zoom=gui_zoom, cx=240, cy=240,
        bg=(139, 139, 139, 255),
    )
    d = ImageDraw.Draw(gui)
    half = 8.0 * gui_zoom
    d.rectangle([240 - half, 240 - half, 240 + half, 240 + half], outline=(55, 55, 55, 255), width=4)
    d.rectangle([240 - half + 2, 240 - half + 2, 240 + half - 2, 240 + half - 2], outline=(170, 170, 170, 255), width=2)

    sheet = Image.new("RGB", (1920, 640), (16, 16, 22))
    sheet.paste(front.convert("RGB"), (0, 0))
    sheet.paste(threeq.convert("RGB"), (640, 0))
    sheet.paste(gui.convert("RGB").resize((640, 640), Image.NEAREST), (1280, 0))
    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path, optimize=True)
    print(f"wrote {out_path}")


if __name__ == "__main__":
    main()
