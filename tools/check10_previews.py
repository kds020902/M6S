"""check 10 (2026-11-17) previews, into out/check10_20261117/ (nothing of the game is run; pictures of the shipped files):

  joist_heads.png         the floor joists round a broken 2 x 2 hatch, joists the other way, a slab: the models
                          (blockstates/floor_joists.json + its models, as the game picks them by FloorJoistsBlock.head's
                          rule, ported here) drawn from above at an angle, and the same scene as it was (no heads)
  shield_glass.png        the deployable shield's mesh (meshes/shield.m6mesh as shipped) from the front: glass whole
                          (shield_window.png at its tint) and broken (shield_window_cracked.png, opaque), with the
                          windows ShieldGlass counts a blow on outlined
  mirror_set_timeline.png the Black Mirror's put-in: the hold's ticks, the hands' moments, and the two Plant layers'
                          envelopes (begun at BlackMirror.CUE 5) against the 60 tick completion

    py -3.13 tools/check10_previews.py
"""
import json
import math
import os
import struct

import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
OUT = os.path.join(ROOT, "out", "check10_20261117")
os.makedirs(OUT, exist_ok=True)


# ---------------------------------------------------------------- a small z-buffered rasteriser (orthographic)
class Canvas:
    def __init__(self, w, h, bg=(34, 36, 40)):
        self.w, self.h = w, h
        self.rgb = np.zeros((h, w, 3), np.float32) + np.array(bg, np.float32)
        self.z = np.full((h, w), np.inf, np.float32)

    def tri(self, p, colour=None, uv=None, tex=None, alpha=1.0, shade=1.0):
        """p: 3 x (sx, sy, depth); colour (r, g, b) or tex (an H x W x 3/4 array) sampled at uv (3 x (u, v))"""
        xs, ys = [q[0] for q in p], [q[1] for q in p]
        x0, x1 = max(0, int(math.floor(min(xs)))), min(self.w - 1, int(math.ceil(max(xs))))
        y0, y1 = max(0, int(math.floor(min(ys)))), min(self.h - 1, int(math.ceil(max(ys))))
        if x1 < x0 or y1 < y0:
            return
        (ax, ay, az), (bx, by, bz), (cx, cy, cz) = p
        den = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
        if abs(den) < 1e-9:
            return
        gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        l1 = ((by - cy) * (gx - cx) + (cx - bx) * (gy - cy)) / den
        l2 = ((cy - ay) * (gx - cx) + (ax - cx) * (gy - cy)) / den
        l3 = 1 - l1 - l2
        m = (l1 >= -1e-4) & (l2 >= -1e-4) & (l3 >= -1e-4)
        if not m.any():
            return
        d = l1 * az + l2 * bz + l3 * cz
        zs = self.z[y0:y1 + 1, x0:x1 + 1]
        m &= d < zs
        if not m.any():
            return
        if tex is not None:
            u = l1 * uv[0][0] + l2 * uv[1][0] + l3 * uv[2][0]
            v = l1 * uv[0][1] + l2 * uv[1][1] + l3 * uv[2][1]
            th, tw = tex.shape[:2]
            ti = np.clip((v % 1.0) * th, 0, th - 1).astype(int)
            tj = np.clip((u % 1.0) * tw, 0, tw - 1).astype(int)
            c = tex[ti, tj, :3].astype(np.float32)
        else:
            c = np.broadcast_to(np.array(colour, np.float32), gx.shape + (3,))
        c = c * shade
        out = self.rgb[y0:y1 + 1, x0:x1 + 1]
        if alpha >= 1.0:
            out[m] = c[m]
            zs[m] = d[m]
        else:
            out[m] = out[m] * (1 - alpha) + c[m] * alpha

    def image(self):
        return Image.fromarray(np.clip(self.rgb, 0, 255).astype(np.uint8))


def view(yaw, pitch):
    """camera axes for an orthographic view: right, up, forward (into the screen)"""
    cy, sy, cp, sp = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch)
    fwd = np.array([sy * cp, -sp, cy * cp])
    right = np.array([cy, 0, -sy])
    up = np.cross(right, fwd) * -1
    return right, up, fwd


LIGHT = np.array([0.35, 0.85, 0.4]) / np.linalg.norm([0.35, 0.85, 0.4])


def shade_of(n):
    return 0.55 + 0.45 * max(0.0, float(np.dot(n, LIGHT)))


# ---------------------------------------------------------------- the joists
def load_model(name):
    return json.load(open(os.path.join(A, "models", "block", name + ".json"), encoding="utf-8"))


def turn_y(p, deg):
    """a model point (px) turned like a blockstate's y (clockwise from above) about the cell's middle"""
    x, y, z = p[0] - 8, p[1], p[2] - 8
    for _ in range((deg // 90) % 4):
        x, z = -z, x
    return (x + 8, y, z + 8)


def boxes_of(model, rot):
    out = []
    for e in model["elements"]:
        a, b = turn_y(e["from"], rot), turn_y(e["to"], rot)
        out.append((min(a[0], b[0]), min(a[1], b[1]), min(a[2], b[2]), max(a[0], b[0]), max(a[1], b[1]), max(a[2], b[2])))
    return out


BS = json.load(open(os.path.join(A, "blockstates", "floor_joists.json"), encoding="utf-8"))["multipart"]


def joist_parts(state):
    """the models the multipart blockstate picks for `state` (a dict of property -> value strings)"""
    out = []
    for part in BS:
        if all(state.get(k) == v for k, v in part["when"].items()):
            out.append((part["apply"]["model"].split("/")[-1], part["apply"].get("y", 0)))
    return out


def head(world, x, z, d, axis):
    """FloorJoistsBlock.head, ported: what the beams' end toward d runs into"""
    n = world.get((x + d[0], z + d[1]), "air")
    if n.startswith("joists"):
        return "none" if n.endswith(axis) else "cross"
    if n in ("hatch", "air"):
        return "rim"
    if n in ("floor", "wall", "hidden"):
        return "none"
    return "bracket"                      # a slab


def render_joists(world, with_heads, yaw=math.radians(35), pitch=math.radians(42), scale=58):
    right, up, fwd = view(yaw, pitch)
    W, H = 900, 640
    cv = Canvas(W, H)
    steel = (92, 96, 104)
    colours = {"floor": (150, 108, 62), "slab": (150, 150, 150), "wall": (190, 185, 175)}
    tris = []

    def add_box(b, col):
        x0, y0, z0, x1, y1, z1 = b
        cs = [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)]
        faces = [((0, 1, 2, 3), (0, 0, -1)), ((5, 4, 7, 6), (0, 0, 1)), ((4, 0, 3, 7), (-1, 0, 0)), ((1, 5, 6, 2), (1, 0, 0)),
                 ((3, 2, 6, 7), (0, 1, 0)), ((4, 5, 1, 0), (0, -1, 0))]
        for idx, n in faces:
            n = np.array(n, float)
            if np.dot(n, fwd) > 0:
                continue
            q = [cs[i] for i in idx]
            tris.append(((q[0], q[1], q[2]), col, shade_of(n)))
            tris.append(((q[0], q[2], q[3]), col, shade_of(n)))

    for (x, z), kind in world.items():
        if kind in colours:
            lo = 8 if kind == "slab" else 0      # a top slab: the beams' level, its face no full face
            add_box((x, lo / 16, z, x + 1, 1, z + 1), colours[kind])
        elif kind.startswith("joists"):
            axis = kind[-1]
            state = {"axis": axis, "wood": "oak"}
            for nm, dd in (("north", (0, -1)), ("east", (1, 0)), ("south", (0, 1)), ("west", (-1, 0))):
                state[nm] = "true" if world.get((x + dd[0], z + dd[1])) in ("floor", "hatch", "hidden") else "false"
            neg, pos = ((0, -1), (0, 1)) if axis == "x" else ((-1, 0), (1, 0))
            state["head_neg"] = head(world, x, z, neg, axis) if with_heads else "none"
            state["head_pos"] = head(world, x, z, pos, axis) if with_heads else "none"
            for name, rot in joist_parts(state):
                col = (128, 92, 52) if "stub" in name else steel
                for b in boxes_of(load_model(name), rot):
                    add_box((x + b[0] / 16, b[1] / 16, z + b[2] / 16, x + b[3] / 16, b[4] / 16, z + b[5] / 16), col)
    xs = [k[0] for k in world]
    zs = [k[1] for k in world]
    mid = np.array([(min(xs) + max(xs) + 1) / 2, 0.5, (min(zs) + max(zs) + 1) / 2])
    for q, col, sh in tris:
        pts = []
        for p in q:
            v = np.array(p) - mid
            pts.append((W / 2 + np.dot(v, right) * scale, H / 2 - np.dot(v, up) * scale, np.dot(v, fwd)))
        cv.tri(pts, colour=col, shade=sh)
    return cv.image()


def joists_preview():
    # a 6 x 6 patch: floor round the edge, a 2 x 2 hatch gone (air) in the middle, joists (boards along x) round it;
    # on the east a strip of joists the other way (boards along z), a slab on the far side of one run
    world = {}
    for x in range(0, 7):
        for z in range(0, 6):
            world[(x, z)] = "floor"
    for x in range(1, 5):
        for z in range(1, 5):
            world[(x, z)] = "joistsx"
    for x, z in ((2, 2), (3, 2), (2, 3), (3, 3)):
        world[(x, z)] = "air"               # the hatch, broken open
    for z in range(1, 5):
        world[(5, z)] = "joistsz"
    world[(1, 0)] = "slab"                   # a slab where the floor was: the beams' end bare there
    a = render_joists(world, False)
    b = render_joists(world, True)
    img = Image.new("RGB", (a.width, a.height * 2 + 40), (20, 20, 22))
    img.paste(a, (0, 30))
    img.paste(b, (0, a.height + 40))
    d = ImageDraw.Draw(img)
    d.text((10, 8), "before: beams end in the air at the hatch (x2..3, z2..3 broken open), at the cross joists (east) and at the slab (north-west)", fill=(230, 230, 230))
    d.text((10, a.height + 18), "after: rim beams round the opening (inside the joist cells), cross pieces into the east joists, end plate + bracket at the slab", fill=(230, 230, 230))
    img.save(os.path.join(OUT, "joist_heads.png"))
    # close looks, one head each: the beams' north end (boards along x) into a hole (rim), into joists the other way
    # (cross), at a slab (bracket); the rest of each little scene is floor
    shots = []
    for label, north in (("rim: a hatch gone (air) to the north", "air"), ("cross: joists the other way to the north", "joistsz"),
                         ("bracket: a slab to the north", "slab")):
        sc = {(x, z): "hidden" for x in range(0, 3) for z in range(0, 3)}   # floor, not drawn (it would hide the pit)
        sc[(1, 1)] = "joistsx"
        sc[(1, 0)] = north
        if north == "joistsz":
            sc[(0, 0)] = sc[(2, 0)] = "joistsz"
        if north == "air":
            sc[(0, 0)] = sc[(2, 0)] = "air"
        shots.append((label, render_joists(sc, True, yaw=math.radians(205), pitch=math.radians(38), scale=170)))
    c = Image.new("RGB", (900, 640 * 3 + 60), (20, 20, 22))
    for i, (label, im) in enumerate(shots):
        c.paste(im, (0, 20 + i * 660))
        ImageDraw.Draw(c).text((10, 4 + i * 660), label + " (the joist cell in front, north at the back; the floor round it not drawn)", fill=(235, 235, 235))
    c.save(os.path.join(OUT, "joist_heads_close.png"))


# ---------------------------------------------------------------- the shield
def read_mesh(path):
    data = open(path, "rb").read()
    o = [4]

    def take(fmt):
        v = struct.unpack_from("<" + fmt, data, o[0])
        o[0] += struct.calcsize("<" + fmt)
        return v

    def s():
        n, = take("H")
        v = data[o[0]:o[0] + n]
        o[0] += n
        return v.decode()

    take("H")
    mats = []
    for _ in range(take("H")[0]):
        t = s()
        mode, ds, r, g, b, a = take("BB4B")
        mats.append((t, mode, a))
    tris = []
    for _ in range(take("H")[0]):
        s()
        take("h3f3f")
        for _ in range(take("H")[0]):
            mi, nv, ni = take("HII")
            verts = [struct.unpack_from("<8f", data, o[0] + k * 32) for k in range(nv)]
            o[0] += nv * 32
            idx = struct.unpack_from(f"<{ni}I", data, o[0])
            o[0] += ni * 4
            for t in range(0, ni, 3):
                tris.append((mi, [verts[idx[t + k]] for k in range(3)]))
    return mats, tris


WINDOWS = [(0.1455, 0.2298, 0.3079, 0.3979, 0.014), (0.3043, 0.4931, 0.1468, 0.6562, 0.0105), (0.1444, 0.7333, 0.3067, 0.9014, 0.014),
           (0.3043, 0.9935, 0.1468, 1.1566, 0.0105), (0.3591, 0.4169, 0.4919, 0.4169, 0.0105), (0.3582, 0.9183, 0.4922, 0.9183, 0.0105)]
PAD = 1 / 32          # ShieldGlass.WINDOWS / PAD


def shield_render(mats, tris, texs, broken, yaw, scale=420, outline=False):
    right, up, fwd = view(yaw, math.radians(8))
    W, H = 640, 640
    cv = Canvas(W, H, bg=(58, 60, 66))
    mid = np.array([0, 0.62, 0])
    order = sorted(range(len(tris)), key=lambda i: mats[tris[i][0]][1] == 1)   # opaque first, see-through last
    for i in order:
        mi, vs = tris[i]
        tname, mode, a = mats[mi]
        key = tname.rsplit("/", 1)[-1]
        alpha = a / 255 if mode == 1 else 1.0
        tex = texs[key]
        if broken and key == "shield_window.png":
            tex, alpha = texs["shield_window_cracked.png"], 1.0
        p = [np.array(v[:3]) for v in vs]
        n = np.cross(p[1] - p[0], p[2] - p[0])
        if np.linalg.norm(n) < 1e-12:
            continue
        n /= np.linalg.norm(n)
        pts = [(W / 2 + np.dot(q - mid, right) * scale, H / 2 - np.dot(q - mid, up) * scale, np.dot(q - mid, fwd)) for q in p]
        cv.tri(pts, uv=[(v[6], v[7]) for v in vs], tex=tex, alpha=alpha, shade=0.6 + 0.4 * abs(float(np.dot(n, LIGHT))))
    img = cv.image()
    if outline:
        d = ImageDraw.Draw(img)
        for x0, y0, x1, y1, hw in WINDOWS:
            for sgn in (-1, 1):
                dx, dy = x1 - x0, y1 - y0
                ln = math.hypot(dx, dy)
                nx, ny = -dy / ln * (hw + PAD), dx / ln * (hw + PAD)
                ux, uy = dx / ln * PAD, dy / ln * PAD
                corners = []
                for x, y in ((x0 - ux + nx, y0 - uy + ny), (x1 + ux + nx, y1 + uy + ny), (x1 + ux - nx, y1 + uy - ny), (x0 - ux - nx, y0 - uy - ny)):
                    q = np.array([sgn * x, y, -0.15]) - mid
                    corners.append((W / 2 + np.dot(q, right) * scale, H / 2 - np.dot(q, up) * scale))
                d.polygon(corners, outline=(255, 210, 60))
    return img


def shield_preview():
    mats, tris = read_mesh(os.path.join(A, "meshes", "shield.m6mesh"))
    texs = {}
    for f in ("shield_body.png", "shield_decal.png", "shield_window.png", "shield_window_cracked.png"):
        texs[f] = np.asarray(Image.open(os.path.join(A, "textures", "mesh", f)).convert("RGBA"))
    front = math.radians(0)                    # its front (-z), the attackers side; its grips are at the back
    imgs = [shield_render(mats, tris, texs, False, front), shield_render(mats, tris, texs, True, front),
            shield_render(mats, tris, texs, True, math.radians(30)), shield_render(mats, tris, texs, False, front, outline=True)]
    out = Image.new("RGB", (1280, 1320), (20, 20, 22))
    labels = ["glass whole (shield_window.png, tint alpha 96)", "glass broken (shield_window_cracked.png, opaque)",
              "broken, from the side", "where a blow counts on the glass (ShieldGlass.WINDOWS + PAD 0.5 px)"]
    for k, im in enumerate(imgs):
        x, y = (k % 2) * 640, (k // 2) * 660 + 20
        out.paste(im, (x, y))
        ImageDraw.Draw(out).text((x + 8, y - 16), labels[k], fill=(235, 235, 235))
    out.save(os.path.join(OUT, "shield_glass.png"))


# ---------------------------------------------------------------- the mirror's put-in
def mirror_timeline():
    import soundfile as sf
    W, H, L, R = 1400, 560, 70, 30
    img = Image.new("RGB", (W, H), (250, 250, 250))
    d = ImageDraw.Draw(img)
    t0, t1 = 0, 75
    X = lambda t: L + (t - t0) / (t1 - t0) * (W - L - R)
    lanes = [("A: s_onewaymirror_set_01 (hits)", "s_onewaymirror_set_01.ogg", 120), ("B: s_onewaymirror_set_02 (bed)", "s_onewaymirror_set_02.ogg", 300)]
    for name, f, base in lanes:
        data, sr = sf.read(os.path.join(A, "sounds", "s17", "mirror", f))
        m = data if data.ndim == 1 else data.mean(axis=1)
        n = sr // 200                              # 5 ms bins
        for i in range(0, len(m) // n):
            seg = m[i * n:(i + 1) * n]
            db = 20 * math.log10(max(1e-6, float(np.sqrt(np.mean(seg ** 2)))))
            hgt = max(0.0, (db + 45) / 45) * 80
            t = 5 + i * n / sr * 20                # begun at BlackMirror.CUE 5
            d.line([(X(t), base), (X(t), base - hgt)], fill=(60, 110, 200))
            d.line([(X(t), base), (X(t), base + hgt * 0.25)], fill=(150, 175, 220))
        end = 5 + len(m) / sr * 20
        d.text((L + 4, base - 100), f"{name}: {len(m) / sr:.2f} s, plays tick 5 .. {end:.1f}", fill=(20, 20, 20))
        d.line([(X(end), base - 85), (X(end), base + 10)], fill=(200, 60, 60))
    marks = [(5, "CUE 5: both layers start"), (7, "CONTACT 7"), (26, "PRESS_A 26"), (43, "PRESS_B 43"), (58, "LOCK 58"),
             (60, "DONE 60: the wall opens, 'done' (no stop)")]
    for t, lab in marks:
        d.line([(X(t), 20), (X(t), 380)], fill=(230, 140, 0) if t != 60 else (200, 0, 0), width=1 if t != 60 else 2)
        d.text((X(t) + 3, 160 + marks.index((t, lab)) * 13), lab, fill=(120, 60, 0) if t != 60 else (180, 0, 0))
    for t in range(0, 76, 5):
        d.line([(X(t), 400), (X(t), 406)], fill=(0, 0, 0))
        d.text((X(t) - 6, 410), str(t), fill=(0, 0, 0))
    d.line([(X(0), 400), (X(75), 400)], fill=(0, 0, 0))
    d.text((L, 430), "hold ticks (the server's use, 60 ticks; each client starts the bundle when the start message comes and plays both layers 5 ticks later)",
           fill=(20, 20, 20))
    d.text((L, 450), "bars: 5 ms RMS level, 0 dBFS at the top of a lane, -45 dBFS at its baseline; red line in a lane: the clip's end", fill=(20, 20, 20))
    d.text((L, 470), "A's 4th hit peaks at tick 59.1 (just before the wall opens at 60); B's last hit 63.8-64 and A's tail run on to ~70 over the placed mirror.",
           fill=(20, 20, 20))
    d.text((L, 490), "SoundCues.done only closes the bundle (no stop); cancel stops it. Position: BlackMirror.cuePoint = the centre 33/128 out on the installer's side.",
           fill=(20, 20, 20))
    img.save(os.path.join(OUT, "mirror_set_timeline.png"))


if __name__ == "__main__":
    joists_preview()
    shield_preview()
    mirror_timeline()
    print("written to", OUT)
