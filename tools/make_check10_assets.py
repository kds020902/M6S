"""check 10 (2026-11-17): the deployable shield's broken viewing glass, textures/mesh/shield_window_cracked.png.

The shield's windows are its mesh material shield_window.png (1024 px, see-through, tint alpha 96). Broken (siege/ShieldGlass),
ShieldMesh draws the same triangles with this texture instead, opaque: the window's own colours gone milky, with a
spider-web of cracks round impact points spaced so that every window's band of the sheet (each window maps the sheet's
full width and about a sixth of its height) shows at least one. Generated from shield_window.png, nothing else.

    py -3.13 tools/make_check10_assets.py
"""
import math
import os
import random

from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MESH = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s", "textures", "mesh")


def cracked(src):
    """drawn in the windows' own proportions (each window shows the sheet's whole width and ~176 px of its height, about
    square), then stretched across: on a window the cracks come out round, not smeared sideways"""
    rnd = random.Random(1117)
    w, h = src.size
    k = 4                                            # drawn at 4x, then scaled down: smooth lines
    cw, ch = 176 * k, h * k
    base = src.convert("RGB").resize((cw, ch))
    im = Image.blend(base, Image.new("RGB", (cw, ch), (196, 204, 202)), 0.55).filter(ImageFilter.GaussianBlur(3 * k))
    d = ImageDraw.Draw(im)
    for row, cy in enumerate(range(50 * k, ch, 96 * k)):
        cx = (0.36 if row % 2 else 0.62) * cw + rnd.uniform(-10, 10) * k
        rays = []
        n = rnd.randint(8, 11)
        for i in range(n):
            a = 2 * math.pi * i / n + rnd.uniform(-0.3, 0.3)
            pts, x, y, r = [(cx, cy)], cx, cy, 0
            reach = rnd.uniform(60, 120) * k
            while r < reach:
                step = rnd.uniform(9, 20) * k
                a += rnd.uniform(-0.2, 0.2)
                x, y, r = x + math.cos(a) * step, y + math.sin(a) * step, r + step
                pts.append((x, y))
            rays.append(pts)
        for pts in rays:                             # a dark edge under each crack, then the white of the break
            d.line([(px + 1.2 * k, py + 1.2 * k) for px, py in pts], fill=(72, 82, 80), width=int(1.2 * k))
            d.line(pts, fill=(240, 244, 242), width=int(1.8 * k))
        for ring in (1, 2, 4):                       # the rings between the rays
            for i, pts in enumerate(rays):
                nxt = rays[(i + 1) % len(rays)]
                if ring < len(pts) and ring < len(nxt) and rnd.random() < 0.75:
                    d.line([pts[ring], nxt[ring]], fill=(228, 234, 232), width=int(1.3 * k))
        d.ellipse([cx - 5 * k, cy - 5 * k, cx + 5 * k, cy + 5 * k], fill=(236, 240, 238))
    return im.resize((w, h), Image.LANCZOS).convert("RGBA")


if __name__ == "__main__":
    src = Image.open(os.path.join(MESH, "shield_window.png"))
    out = cracked(src)
    out.save(os.path.join(MESH, "shield_window_cracked.png"))
    print("textures/mesh/shield_window_cracked.png", out.size)
