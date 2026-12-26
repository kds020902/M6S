"""Software preview of the Tagilla geo model: textured, orthographic, in a few poses from the animation file.
Rotations follow GeckoLib (bedrock X and Y negated, applied Z, Y, X around each bone pivot, parents first).
Usage: preview.py  -> tools/preview.png
"""
import json
import math
import os

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "tagilla")
geo = json.load(open(os.path.join(A, "geo", "entity", "tagilla.geo.json")))["minecraft:geometry"][0]
tex = Image.open(os.path.join(A, "textures", "entity", "tagilla.png")).convert("RGBA")
anims = json.load(open(os.path.join(A, "animations", "entity", "tagilla.animation.json")))["animations"]
bones = {b["name"]: b for b in geo["bones"]}


def rot(v, r):
    x, y, z = v
    rx, ry, rz = (math.radians(-r[0]), math.radians(-r[1]), math.radians(r[2]))
    # X first, then Y, then Z
    y, z = y * math.cos(rx) - z * math.sin(rx), y * math.sin(rx) + z * math.cos(rx)
    x, z = x * math.cos(ry) + z * math.sin(ry), -x * math.sin(ry) + z * math.cos(ry)
    x, y = x * math.cos(rz) - y * math.sin(rz), x * math.sin(rz) + y * math.cos(rz)
    return (x, y, z)


def sample(name, t):
    """Pose of every bone at time t of an animation (linear between keyframes)."""
    out = {}
    if name is None:
        return out
    for bone, chans in anims[f"animation.tagilla.{name}"]["bones"].items():
        for ch, keys in chans.items():
            ks = sorted((float(k), v["vector"]) for k, v in keys.items())
            v = ks[-1][1]
            for (t0, v0), (t1, v1) in zip(ks, ks[1:]):
                if t0 <= t <= t1:
                    f = 0 if t1 == t0 else (t - t0) / (t1 - t0)
                    v = [a + (b - a) * f for a, b in zip(v0, v1)]
                    break
            out.setdefault(bone, {})[ch] = v
    return out


def transform(point, bone, pose):
    """Apply the bone chain (child to root) to a model-space point."""
    while bone:
        b = bones[bone]
        p = pose.get(bone, {})
        r = [a + c for a, c in zip(b.get("rotation", [0, 0, 0]), p.get("rotation", [0, 0, 0]))]
        piv = b["pivot"]
        q = rot((point[0] - piv[0], point[1] - piv[1], point[2] - piv[2]), r)
        pos = p.get("position", [0, 0, 0])
        point = (q[0] + piv[0] + pos[0], q[1] + piv[1] + pos[1], q[2] + piv[2] + pos[2])
        bone = b.get("parent")
    return point


def faces_of(cube):
    (x0, y0, z0), (w, h, d) = cube["origin"], cube["size"]
    x1, y1, z1 = x0 + w, y0 + h, z0 + d
    return {"north": [(x0, y1, z0), (x1, y1, z0), (x1, y0, z0), (x0, y0, z0)],
            "south": [(x1, y1, z1), (x0, y1, z1), (x0, y0, z1), (x1, y0, z1)],
            "east": [(x1, y1, z0), (x1, y1, z1), (x1, y0, z1), (x1, y0, z0)],
            "west": [(x0, y1, z1), (x0, y1, z0), (x0, y0, z0), (x0, y0, z1)],
            "up": [(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)],
            "down": [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)]}


def render(pose, yaw, scale=9, size=(420, 480)):
    img = Image.new("RGBA", size, (40, 44, 52, 255))
    d = ImageDraw.Draw(img)
    polys = []
    for b in geo["bones"]:
        for cube in b.get("cubes", []):
            for f, corners in faces_of(cube).items():
                uv = cube["uv"][f]
                (u, v), (uw, vh) = uv["uv"], uv["uv_size"]
                if uw < 0:
                    u, uw = u + uw, -uw
                if vh < 0:
                    v, vh = v + vh, -vh
                pts = [rot(transform(c, b["name"], pose), (0, yaw, 0)) for c in corners]
                n = max(1, int(round(uw))), max(1, int(round(vh)))
                for j in range(n[1]):
                    for i in range(n[0]):
                        col = tex.getpixel((min(tex.width - 1, int(u + i)), min(tex.height - 1, int(v + j))))
                        if col[3] == 0:
                            continue
                        def at(a, bb):
                            top = [pts[0][k] + (pts[1][k] - pts[0][k]) * a for k in range(3)]
                            bot = [pts[3][k] + (pts[2][k] - pts[3][k]) * a for k in range(3)]
                            return [top[k] + (bot[k] - top[k]) * bb for k in range(3)]
                        q = [at(i / n[0], j / n[1]), at((i + 1) / n[0], j / n[1]), at((i + 1) / n[0], (j + 1) / n[1]), at(i / n[0], (j + 1) / n[1])]
                        depth = sum(p[2] for p in q) / 4
                        polys.append((depth, [(size[0] / 2 + p[0] * scale, size[1] - 20 - p[1] * scale) for p in q], col))
    for depth, pts, col in sorted(polys, key=lambda t: -t[0]):
        d.polygon(pts, fill=col)
    return img


shots = [("던지기 준비", "throw", 0.25, -50), ("던지기", "throw", 0.5, -50), ("치료", "heal", 1.2, -35), ("사격", "gun", 0, -35),
         ("오함마 들기", "swing", 0.35, -60), ("내려찍기", "swing", 0.5, -60), ("포효", "roar", 0.6, -20), ("돌진", "charge", 0.15, -70)]
W, H = 420, 480
sheet = Image.new("RGBA", (W * 4, H * 2), (30, 30, 30, 255))
for i, (label, an, t, yaw) in enumerate(shots):
    im = render(sample(an, t), yaw)
    sheet.paste(im, ((i % 4) * W, (i // 4) * H))
sheet.save(os.path.join(ROOT, "tools", "preview.png"))
print("ok")
