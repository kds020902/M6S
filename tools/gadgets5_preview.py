"""Pictures of the five reworked gadgets as they are in the tree (out/gadgets5_20261116/): a small software rasteriser
of the block models' elements with their textures, the parts put together with the same arithmetic the client uses
(client/G5.java: its key tables are read from the source, the rig from G5Rig.java), in the world (orthographic) and in
the first-person hand pass (perspective, 70 degrees, the arms as plain boxes).
Usage: py -3.13 tools/gadgets5_preview.py
"""
import json, math, os, re
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
SRC = os.path.join(ROOT, "src", "main", "java", "com", "portvalkyrie", "m6s")
OUT = os.path.join(ROOT, "out", "gadgets5_20261116")
BG = (24, 28, 38)
_tex, _models = {}, {}


# ---------------------------------------------------------------- the code's own numbers
def java_floats(path):
    """every `float[] NAME = {...}` and `float NAME = x` of a source file"""
    src = open(path, encoding="utf-8").read()
    out = {}
    for m in re.finditer(r"float\[\]\s+(\w+)\s*=\s*\{([^}]*)\}", src):
        out[m.group(1)] = [float(x.strip().rstrip("f")) for x in m.group(2).split(",") if x.strip()]
    for m in re.finditer(r"(?<![A-Za-z0-9_])([A-Z][A-Z0-9_]*)\s*=\s*(-?\d+(?:\.\d+)?)f?\s*[,;]", src):
        out.setdefault(m.group(1), float(m.group(2)))
    return out


RIG = java_floats(os.path.join(SRC, "client", "G5Rig.java"))
G5 = java_floats(os.path.join(SRC, "client", "G5.java"))


def track(keys, t):
    """G5.at: {t0, v0, t1, v1, ...}, eased (smoothstep) between the keys, held outside them"""
    if t <= keys[0]:
        return keys[1]
    for i in range(0, len(keys) - 2, 2):
        if t < keys[i + 2]:
            u = (t - keys[i]) / (keys[i + 2] - keys[i])
            u = u * u * (3 - 2 * u)
            return keys[i + 1] + (keys[i + 3] - keys[i + 1]) * u
    return keys[-1]


# ---------------------------------------------------------------- matrices (column vectors, as PoseStack multiplies)
def T(x, y, z):
    m = np.eye(4)
    m[:3, 3] = (x, y, z)
    return m


def S(s):
    m = np.eye(4)
    m[0, 0] = m[1, 1] = m[2, 2] = s
    return m


def R(axis, deg):
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    m = np.eye(4)
    if axis == "x":
        m[1, 1], m[1, 2], m[2, 1], m[2, 2] = c, -s, s, c
    elif axis == "y":
        m[0, 0], m[0, 2], m[2, 0], m[2, 2] = c, s, -s, c
    else:
        m[0, 0], m[0, 1], m[1, 0], m[1, 1] = c, -s, s, c
    return m


def about(axis, deg, px):
    """a turn about a pivot given in model px"""
    p = [c / 16 for c in px]
    return T(*p) @ R(axis, deg) @ T(-p[0], -p[1], -p[2])


def mul(*ms):
    out = np.eye(4)
    for m in ms:
        out = out @ m
    return out


# ---------------------------------------------------------------- models to quads
def load(name):
    if name not in _models:
        _models[name] = json.load(open(os.path.join(A, "models", name + ".json"), encoding="utf-8"))
    return _models[name]


def tex(m, ref):
    path = m["textures"][ref[1:]].split(":")[1]
    if path not in _tex:
        _tex[path] = np.array(Image.open(os.path.join(A, "textures", path + ".png")).convert("RGBA"))
    return _tex[path]


def corners(f, lo, hi):
    (x0, y0, z0), (x1, y1, z1) = lo, hi
    return {"north": [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)],
            "south": [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)],
            "east": [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)],
            "west": [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)],
            "up": [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)],
            "down": [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)]}[f]


def quads(name, M=np.eye(4), bright=False):
    """the model's faces as (4 corners in the world, texture, 4 uvs, full bright)"""
    m = load(name)
    out = []
    for e in m["elements"]:
        E = M
        if "rotation" in e:
            r = e["rotation"]
            E = M @ about(r["axis"], r["angle"], r["origin"])
        for fn, fc in e["faces"].items():
            pts = np.array([[c / 16 for c in p] + [1] for p in corners(fn, e["from"], e["to"])]) @ E.T
            u0, v0, u1, v1 = fc.get("uv", [0, 0, 16, 16])
            out.append((pts[:, :3], tex(m, fc["texture"]), [(u0, v0), (u1, v0), (u1, v1), (u0, v1)], bright))
    return out


def solid(lo, hi, rgb, M=np.eye(4)):
    """a plain box (an arm), px"""
    t = np.zeros((1, 1, 4), np.uint8)
    t[0, 0] = tuple(rgb) + (255,)
    out = []
    for fn in ("north", "south", "east", "west", "up", "down"):
        pts = np.array([[c / 16 for c in p] + [1] for p in corners(fn, lo, hi)]) @ M.T
        out.append((pts[:, :3], t, [(0, 0), (16, 0), (16, 16), (0, 16)], False))
    return out


# ---------------------------------------------------------------- the rasteriser
def render(qs, w, h, view, proj=None, scale=None):
    """view: world -> camera (camera looks along -z). proj None: orthographic, `scale` picture px a block, the origin
    in the middle; otherwise the hand pass's perspective (vertical field of view, degrees)."""
    img = np.zeros((h, w, 3), np.float32) + np.array(BG, np.float32)
    zb = np.full((h, w), 1e9)
    f = 1 / math.tan(math.radians(proj) / 2) if proj else 0
    for pts, t, uvs, bright in qs:
        cam = np.c_[pts, np.ones(4)] @ view.T
        n = np.cross(cam[1, :3] - cam[0, :3], cam[3, :3] - cam[0, :3])
        ln = np.linalg.norm(n)
        if ln < 1e-12:
            continue
        n /= ln
        wn = np.cross(pts[1] - pts[0], pts[3] - pts[0])
        wn /= np.linalg.norm(wn) + 1e-12
        light = 1.0 if bright else 0.55 + 0.25 * abs(wn[1]) + 0.2 * max(0, wn[1]) + 0.12 * abs(wn[0])
        if proj:
            if (cam[:, 2] > -0.05).any():
                continue
            iw = -1 / cam[:, 2]
            sx = w / 2 + cam[:, 0] * iw * f * h / 2
            sy = h / 2 - cam[:, 1] * iw * f * h / 2
            depth = -cam[:, 2]
        else:
            iw = np.ones(4)
            sx = w / 2 + cam[:, 0] * scale
            sy = h / 2 - cam[:, 1] * scale
            depth = -cam[:, 2]
        th, tw = t.shape[:2]
        for tri in ((0, 1, 2), (0, 2, 3)):
            xs, ys = sx[list(tri)], sy[list(tri)]
            d = (ys[1] - ys[2]) * (xs[0] - xs[2]) + (xs[2] - xs[1]) * (ys[0] - ys[2])
            if abs(d) < 1e-9:
                continue
            x0, x1 = int(max(0, math.floor(xs.min()))), int(min(w, math.ceil(xs.max())))
            y0, y1 = int(max(0, math.floor(ys.min()))), int(min(h, math.ceil(ys.max())))
            if x1 <= x0 or y1 <= y0:
                continue
            gx, gy = np.meshgrid(np.arange(x0, x1) + .5, np.arange(y0, y1) + .5)
            a = ((ys[1] - ys[2]) * (gx - xs[2]) + (xs[2] - xs[1]) * (gy - ys[2])) / d
            b = ((ys[2] - ys[0]) * (gx - xs[2]) + (xs[0] - xs[2]) * (gy - ys[2])) / d
            c = 1 - a - b
            m = (a >= -1e-4) & (b >= -1e-4) & (c >= -1e-4)
            ws = [iw[i] for i in tri]
            q = a * ws[0] + b * ws[1] + c * ws[2]
            z = (a * depth[tri[0]] * ws[0] + b * depth[tri[1]] * ws[1] + c * depth[tri[2]] * ws[2]) / q
            sub = zb[y0:y1, x0:x1]
            m &= z < sub - 1e-6
            u = (a * uvs[tri[0]][0] * ws[0] + b * uvs[tri[1]][0] * ws[1] + c * uvs[tri[2]][0] * ws[2]) / q
            v = (a * uvs[tri[0]][1] * ws[0] + b * uvs[tri[1]][1] * ws[1] + c * uvs[tri[2]][1] * ws[2]) / q
            tx = np.clip((u / 16 * tw).astype(int), 0, tw - 1)
            ty = np.clip((v / 16 * th).astype(int), 0, th - 1)
            col = t[ty, tx]
            m &= col[..., 3] > 20
            sub[m] = z[m]
            img[y0:y1, x0:x1][m] = col[..., :3][m] * light
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


def ortho(yaw, pitch, at=(0.5, 0.5, 0.5)):
    """looking at `at` from yaw (0: from the south, +z, toward north) and pitch (down) degrees"""
    return mul(T(0, 0, -20), R("x", pitch), R("y", -yaw), T(-at[0], -at[1], -at[2]))


def sheet(name, cells, cols, cw, ch):
    """cells: (label, image)"""
    rows = (len(cells) + cols - 1) // cols
    im = Image.new("RGB", (cols * cw, rows * (ch + 16)), BG)
    d = ImageDraw.Draw(im)
    for i, (label, c) in enumerate(cells):
        x, y = (i % cols) * cw, (i // cols) * (ch + 16)
        im.paste(c, (x, y + 16))
        d.text((x + 4, y + 2), label, fill=(235, 235, 235))
    os.makedirs(OUT, exist_ok=True)
    im.save(os.path.join(OUT, name + ".png"))
    print("wrote", name)


# ---------------------------------------------------------------- the things, put together as the client does (G5.java)
def jammer(M, ant, handles, lever, on, lamp):
    """ant: 4 x 0..1 (down over the deck .. up), handles 0 at rest .. 1 up for the carry, lever 0 lying .. 1 thrown"""
    qs = quads("item/jammer_body", M)
    p = RIG["JAM_ANT_PIVOT"]
    for dx, a in zip(RIG["JAM_ANT_X"], ant):
        qs += quads("item/jammer_antenna", mul(M, T(dx / 16, 0, 0), about("x", G5["JAM_ANT_DOWN"] + (G5["JAM_ANT_UP"] - G5["JAM_ANT_DOWN"]) * a, p)))
    hp = RIG["JAM_HANDLE_PIVOT"]
    raise_ = G5["JAM_HANDLE_REST"] + (G5["JAM_HANDLE_CARRY"] - G5["JAM_HANDLE_REST"]) * handles
    qs += quads("item/jammer_handle_l", mul(M, about("z", -raise_, hp)))
    qs += quads("item/jammer_handle_r", mul(M, about("z", raise_, [16 - hp[0], hp[1], hp[2]])))
    qs += quads("item/jammer_lever", mul(M, about("x", 90 * (1 - lever), RIG["JAM_LEVER_PIVOT"])))
    qs += quads("item/jammer_screen_on" if on else "item/jammer_screen_off", M, on)
    if lamp:
        qs += quads("item/jammer_light", M, True)
    return qs


def shield(M, open_, feet):
    """open_ 0 shut back to back .. 1 flat; feet 0 up against the leaves .. 1 out on the floor"""
    qs = quads("block/deploy_shield_ghost_spine", M)
    fp = RIG["SHIELD_FOOT_PIVOT"]
    for side, hinge, sign in (("l", RIG["SHIELD_HINGE_L"], 1), ("r", RIG["SHIELD_HINGE_R"], -1)):
        L = mul(M, about("y", sign * 90 * (1 - open_), [hinge[0], 0, hinge[1]]))
        qs += quads("block/deploy_shield_ghost_leaf_" + side, L)
        qs += quads("block/deploy_shield_ghost_foot_" + side, mul(L, about("x", -90 * (1 - feet), [0, fp[0], fp[1]])))
    return qs


def cluster(M, pins, spin, sink, lamp):
    """pins 0 out .. 1 driven in; spin: the drum's turn (degrees); sink 0..1: the drum gone into the base"""
    qs = quads("item/cluster_charge_placed", M)
    qs += quads("item/cluster_charge_pins", mul(M, T(0, 0, RIG["CLUSTER_PIN_OUT"] * (1 - pins) / 16)))
    qs += quads("item/cluster_charge_drum", mul(M, T(0, 0, -RIG["CLUSTER_SINK"] * sink / 16), about("z", spin, [8, 8, 8])))
    if lamp:
        qs += quads("item/cluster_charge_light", M, True)
    return qs


def gas_geo():
    """the thrown canister, from the bedrock model's `main` and clip (cubes with one texture cell a face)"""
    g = json.load(open(os.path.join(A, "geo_models", "throwable", "gas_grenade_geo.json"), encoding="utf-8"))
    t = np.array(Image.open(os.path.join(A, "textures", "throwable", "gas_grenade_uv.png")).convert("RGBA"))
    out = {}
    for b in g["minecraft:geometry"][0]["bones"]:
        if b["name"] not in ("main", "entity_hide"):
            continue
        qs = []
        for c in b["cubes"]:
            lo = c["origin"]
            hi = [lo[i] + c["size"][i] for i in range(3)]
            M = np.eye(4)
            if "rotation" in c:
                M = about("y", c["rotation"][1], c["pivot"])
            for fn in ("north", "south", "east", "west", "up", "down"):
                pts = np.array([[v / 16 for v in p] + [1] for p in corners(fn, lo, hi)]) @ M.T
                u, v = c["uv"][fn]["uv"]
                w, h = c["uv"][fn]["uv_size"]
                # the picture is 64 px over 32 uv units; render()'s uvs are in sixteenths of the picture
                k = 16 / 32
                qs.append((pts[:, :3], t, [(u * k, v * k), ((u + w) * k, v * k), ((u + w) * k, (v + h) * k), (u * k, (v + h) * k)], False))
        out[b["name"]] = qs
    return out


def views(qs, at, scale, size=260, which=(("front (south)", 0, 0), ("side (east)", 90, 0), ("top", 0, 90), ("3/4", 35, 25))):
    return [(lab, render(qs, size, size, ortho(yaw, pitch, at), scale=scale)) for lab, yaw, pitch in which]


def statics():
    # 1. the hammer
    sheet("sledge_model", views(quads("item/sledgehammer_held"), (0.5, 0.5, 0.5), 230,
                                which=(("side (east)", 90, 0), ("front (south)", 0, 0), ("top", 0, 90), ("3/4", 40, 20))), 4, 260, 260)
    # 2. the gas grenade: in the hand (the clip in), flying (the clip pulled), where it landed
    g = gas_geo()
    at = (0.021, 0.1, 0.015)
    cells = [("held: " + l, i) for l, i in views(g["main"] + g["entity_hide"], at, 420, which=(("side (east)", 90, 0), ("front (south)", 0, 0), ("3/4", 40, 25)))]
    cells += [("flying: " + l, i) for l, i in views(g["main"], at, 420, which=(("3/4", 40, 25),))]
    lying = mul(T(0.5, RIG["GAS_RADIUS"] / 16, 0.5), R("x", 90), T(-0.5, -RIG["GAS_HEIGHT"] / 32, -0.5))
    for lamp in (False, True):
        cells += [("landed" + (", lamp on" if lamp else "") + ": 3/4", render(quads("item/gas_canister", lying) + (quads("item/gas_canister_light", lying, True) if lamp else []),
                                                                             260, 260, ortho(40, 25, (0.5, 0.1, 0.5)), scale=420))]
    sheet("gas_model", cells, 3, 260, 260)
    # 3. the cluster charge
    c = [("held (pins out): " + l, i) for l, i in views(cluster(np.eye(4), 0, 0, 0, False), (0.5, 0.5, 0.6), 330, which=(("front", 0, 0), ("side", 90, 0), ("3/4", 40, 25)))]
    c += [("on the wall, armed: " + l, i) for l, i in views(cluster(np.eye(4), 1, 90, 0, True), (0.5, 0.5, 0.6), 330, which=(("front", 0, 0), ("side", 90, 0), ("3/4", 40, 25)))]
    c += [("drilling, drum in: " + l, i) for l, i in views(cluster(np.eye(4), 1, 200, 1, True), (0.5, 0.5, 0.6), 330, which=(("side", 90, 0), ("3/4", 40, 25)))]
    c += [("drill tip", render(quads("item/cluster_drill_tip"), 260, 260, ortho(60, 20, (0.5, 0.5, 0.45)), scale=330))]
    sheet("cluster_model", c, 3, 260, 260)
    # 4. the jammer
    j = [("in the hand (folded): " + l, i) for l, i in views(quads("item/jammer_held"), (0.5, 0.15, 0.5), 400, which=(("top", 0, 90), ("front (who set it)", 180, 0), ("3/4", 215, 30)))]
    j += [("on the floor, active: " + l, i) for l, i in views(jammer(np.eye(4), [1] * 4, 0, 1, True, True), (0.5, 0.15, 0.5), 400,
                                                             which=(("top", 0, 90), ("front (who set it)", 180, 0), ("side", 90, 0), ("3/4", 215, 30)))]
    sheet("jammer_model", j, 4, 260, 260)
    # 5. (the deployable shield is its original mesh since 2026-11-16: tools/shield_mesh_preview.py draws it)


if __name__ == "__main__":
    statics()
    import sys
    import gadgets5_motion
    gadgets5_motion.run(sys.modules[__name__])
