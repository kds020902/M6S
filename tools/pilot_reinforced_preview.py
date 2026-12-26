"""Offline preview of the pilot soft wall's reinforcement look (walls2 section 6, 2026-11-17).

Draws, with tools/mesh_preview.py's software rasteriser, the very model files the game bakes (pilot_reinforced_*,
reinforced_ram_*, reinforced_ghost_*) placed the way client/SoftWallRenderer and DeployClient.wall place them: the same
quarter-turn formula (turn), the same 5/16 inset, the same clip of the quads to the panel's u range (uvs cut with them)
and the same cap on a trimmed end; the drywall as SoftWallCore's intact boxes (surfaces n 6..7 and 9..10, studs, plates,
arms and trimmed ends by its Layout rules), steel layer n 5..6 (n-low) or 10..11 (n-high).

    py -3.13 tools/pilot_reinforced_preview.py [out_dir]     (default out/walls2_20261117)
Writes reinforced_defender.png, reinforced_attacker.png, reinforced_corner.png, reinforced_doorframe.png,
reinforced_boundary.png, reinforced_anim_last.png.
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import mesh_preview as mp  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "out", "walls2_20261117")
G, N0, N1, S, ST, W = 16, 6, 10, 1, 1, 2
PARTS = ("bottom", "middle", "top")

_TEX = {}


def tex(ref):
    if ref not in _TEX:
        ns, _, path = ref.partition(":")
        p = os.path.join(ASSETS, "textures", path + ".png") if ns == "m6s" else None
        if p is None or not os.path.exists(p):
            _TEX[ref] = None
        else:
            im = Image.open(p).convert("RGBA")
            if im.height > im.width:
                im = im.crop((0, 0, im.width, im.width))
            _TEX[ref] = np.asarray(im, np.float64) / 255.0
    return _TEX[ref]


def load(name):
    with open(os.path.join(ASSETS, "models", "block", name + ".json"), encoding="utf-8") as f:
        return json.load(f)


def auto_uv(face, f, t):
    x0, y0, z0 = f
    x1, y1, z1 = t
    return {"north": [16 - x1, 16 - y1, 16 - x0, 16 - y0], "south": [x0, 16 - y1, x1, 16 - y0], "west": [z0, 16 - y1, z1, 16 - y0],
            "east": [16 - z1, 16 - y1, 16 - z0, 16 - y0], "up": [x0, z0, x1, z1], "down": [x0, 16 - z1, x1, 16 - z0]}[face]


def face_quad(face, f, t):
    """corners (blocks) of an element face as left-bottom, right-bottom, right-top, left-top seen from outside (uv order)"""
    x0, y0, z0 = (c / 16 for c in f)
    x1, y1, z1 = (c / 16 for c in t)
    return {"north": [(x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)],
            "south": [(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)],
            "west": [(x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)],
            "east": [(x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1)],
            "up": [(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)],
            "down": [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)]}[face]


def model_quads(name):
    """[(4 x 5 array x y z u v (uv 0..1 of its texture), texture ref)]"""
    m = load(name)
    texs = m["textures"]
    out = []
    for e in m["elements"]:
        for face, fd in e["faces"].items():
            ref = fd["texture"]
            while ref.startswith("#"):
                ref = texs[ref[1:]]
            u0, v0, u1, v1 = fd.get("uv", auto_uv(face, e["from"], e["to"]))
            c = face_quad(face, e["from"], e["to"])
            uv = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
            out.append((np.array([[*c[i], uv[i][0] / 16, uv[i][1] / 16] for i in range(4)], float), ref))
    return out


def turn(x, z, k):      # SoftWallRenderer.turn
    return {0: (x, z), 1: (1 - z, x), 2: (1 - x, 1 - z), 3: (z, 1 - x)}[k]


def clip(poly, idx, bound, keep_above):     # SoftWallRenderer.clip
    if math.isinf(bound):
        return poly
    out = []
    for i in range(len(poly)):
        a, b = poly[i], poly[(i + 1) % len(poly)]
        da = a[idx] - bound if keep_above else bound - a[idx]
        db = b[idx] - bound if keep_above else bound - b[idx]
        ina, inb = da >= -1e-5, db >= -1e-5
        if ina:
            out.append(a)
        if ina != inb:
            tt = da / (da - db)
            p = a + (b - a) * tt
            p[idx] = bound
            out.append(p)
    return out


STEP = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}
EDGE = 2.5 / 16
K = {"north": 0, "east": 1, "south": 2, "west": 3}


def place(name, cell, facing, lo=-math.inf, hi=math.inf, axis=0, inset=5 / 16):
    """the model as SoftWallRenderer.place puts it in `cell` (world quads)"""
    k = K[facing]
    sx, sz = STEP[facing]
    out = []
    for q, ref in model_quads(name):
        poly = []
        for x, y, z, u, v in q:
            rx, rz = turn(x, z, k)
            poly.append(np.array([rx - sx * inset, y, rz - sz * inset, u, v]))
        uidx = 0 if axis == 0 else 2
        us = [pp[uidx] for pp in poly]
        shift = lo if not math.isinf(lo) and max(us) <= EDGE + 1e-5 else hi - 1 if not math.isinf(hi) and min(us) >= 1 - EDGE - 1e-5 else 0
        for pp in poly:
            pp[uidx] += shift
        poly = clip(clip(poly, uidx, lo, True), uidx, hi, False)
        if len(poly) < 3:
            continue
        p = np.array(poly)
        p[:, :3] += np.array(cell, float)
        out.append((p, ref))
    return out


def ghost(name, cell, facing, dz=0.0):
    """a ghost model as DeployClient puts it: faceTo (Axis.YP by 180 - toYRot about the cell's middle), then dz along model z"""
    yrot = {"south": 0, "west": 90, "north": 180, "east": 270}[facing]
    th = math.radians(180 - yrot)
    c, s = math.cos(th), math.sin(th)
    out = []
    for q, ref in model_quads(name):
        p = q.copy()
        p[:, 2] += dz
        x, z = p[:, 0] - 0.5, p[:, 2] - 0.5
        p[:, 0], p[:, 2] = x * c + z * s + 0.5, -x * s + z * c + 0.5
        p[:, :3] += np.array(cell, float)
        out.append((p, ref))
    return out


# ---------------------------------------------------------------- the drywall: SoftWallCore's intact boxes

def layout(walls, pos):
    """walls: {(x, y, z): axis}; SoftWallCore.Layout.of"""
    a = walls[pos]
    x, y, z = pos
    du = (1, 0, 0) if a == 0 else (0, 0, 1)
    dn = (0, 0, 1) if a == 0 else (1, 0, 0)
    get = lambda d, s: walls.get((x + s * d[0], y + s * d[1], z + s * d[2]), -1)
    n = [get(du, -1), get(du, 1), get(dn, -1), get(dn, 1), walls.get((x, y - 1, z), -1), walls.get((x, y + 1, z), -1)]
    return {"axis": a, "lo": n[0] >= 0, "hi": n[1] >= 0, "armLo": n[2] >= 0 and n[2] != a, "armHi": n[3] >= 0 and n[3] != a,
            "down": n[4] == a, "up": n[5] == a}


def u0(L, p):
    return 0 if p == 1 else N1 if p == 2 else (N0 if (L["armLo"] or L["armHi"]) and not L["lo"] else 0)


def u1(L, p):
    return N0 if p == 1 else G if p == 2 else (N1 if (L["armLo"] or L["armHi"]) and not L["hi"] else G)


def wall_boxes(L, steel):
    """[(x0 y0 z0 x1 y1 z1 cells, kind)]: surfaces, studs, plates, steel layer"""
    out = []
    for p in (0, 1, 2):
        if p == 1 and not L["armLo"] or p == 2 and not L["armHi"]:
            continue
        a = L["axis"] if p == 0 else 1 - L["axis"]
        box = (lambda ua, va, na, ub, vb, nb, kind: (ua, va, na, ub, vb, nb, kind)) if a == 0 else \
            (lambda ua, va, na, ub, vb, nb, kind: (na, va, ua, nb, vb, ub, kind))
        a0, a1 = u0(L, p), u1(L, p)
        out.append(box(a0, 0, N0, a1, G, N0 + S, "surf"))
        out.append(box(a0, 0, N1 - S, a1, G, N1, "surf"))
        if p == 0 and steel:
            na = N0 - ST if steel == 1 else N1
            out.append(box(a0, 0, na, a1, G, na + ST, "steel"))
        sv0, sv1 = (0 if L["down"] else 1), (G if L["up"] else G - 1)
        for us in (3, 11):
            if a0 <= us and us + W <= a1:
                out.append(box(us, sv0, N0 + S, us + W, sv1, N1 - S, "stud"))
        if not L["down"]:
            out.append(box(a0, 0, N0 + S, a1, 1, N1 - S, "stud"))
        if not L["up"]:
            out.append(box(a0, G - 1, N0 + S, a1, G, N1 - S, "stud"))
    return out


_BOXQ = [("north", 2, 0), ("south", 2, 1), ("west", 0, 0), ("east", 0, 1), ("down", 1, 0), ("up", 1, 1)]


def box_quads(b, cell, ref):
    """a box's faces with the drywall texture laid by world position (as SoftWallRenderer.face lays it)"""
    out = []
    f = [c for c in b[:3]]
    t = [c for c in b[3:6]]
    for face, ax, hi in _BOXQ:
        c = np.array(face_quad(face, f, t), float)
        w = c + np.array(cell, float)
        if ax == 0:
            uv = np.stack([w[:, 2], 1 - w[:, 1]], 1)
        elif ax == 2:
            uv = np.stack([w[:, 0], 1 - w[:, 1]], 1)
        else:
            uv = np.stack([w[:, 0], w[:, 2]], 1)
        out.append((np.concatenate([w, uv], 1), ref))
    return out


# ---------------------------------------------------------------- PART / SIDE / RAM (ReinforcedWallBlock, as SoftWallRenderer counts)

def panels(length):
    if length < 2:
        return []
    threes, twos = length // 3, 0
    if length % 3 == 1:
        threes -= 1
        twos = 2
    elif length % 3 == 2:
        twos = 1
    return [3] * threes + [2] * twos


def panel_of(length, i):
    at = 0
    for w in panels(length):
        if i < at + w:
            return at, at + w - 1
        at += w
    return i, i


def side_in(i, width, left_plus):
    if width <= 1:
        return "single"
    left = width - 1 if left_plus else 0
    if i == left:
        return "left_pair" if width == 2 else "left"
    return "right" if i == width - 1 - left else "inner"


CW = {"north": "east", "east": "south", "south": "west", "west": "north"}


def variant(walls, steel, pos):
    """part, side, ram model or None, for a pilot block with steel (axis 0 runs only here: plus = +x; axis 1: +z)"""
    a = walls[pos]
    s = steel[pos]
    facing = (("north", "south") if a == 0 else ("west", "east"))[s - 1]
    plus = (1, 0, 0) if a == 0 else (0, 0, 1)
    same = lambda q: walls.get(q, -1) == a and steel.get(q, 0) == s
    x, y, z = pos
    lo = hi = 0
    while lo < 32 and same((x - plus[0] * (lo + 1), y, z - plus[2] * (lo + 1))):
        lo += 1
    while hi < 32 and same((x + plus[0] * (hi + 1), y, z + plus[2] * (hi + 1))):
        hi += 1
    p0, p1 = panel_of(lo + hi + 1, lo)
    cw = CW[facing]
    left_plus = cw in ("east", "south")
    sd = side_in(lo - p0, p1 - p0 + 1, left_plus)
    below = above = 0
    while below < 8 and same((x, y - below - 1, z)):
        below += 1
    while above < 8 and same((x, y + above + 1, z)):
        above += 1
    part = "bottom" if below == 0 else ("middle" if above > 0 else "top")
    h = below + above + 1
    ram_row = h // 2 if h % 2 == 1 else h // 2 - 1
    ram = None
    if sd in ("single", "inner", "left_pair") and below == ram_row:
        ram = "reinforced_ram_" + ("seam" if sd == "left_pair" else "mid") + "_" + ("center" if h % 2 == 1 else "edge")
    return facing, part, sd, ram


def scene(walls, steel, tips=True, extra=None):
    """all quads of the pilot walls `walls` ({pos: axis}) with `steel` ({pos: 1 | 2})"""
    quads = []
    for pos in walls:
        L = layout(walls, pos)
        st = steel.get(pos, 0)
        whole = st != 0
        for b in wall_boxes(L, st):
            if b[6] == "steel" and whole:
                continue
            ref = {"surf": "m6s:block/drywall_white_0", "stud": "stud", "steel": "m6s:block/reinforced_slats_bm_m"}[b[6]]
            quads += box_quads(b, pos, ref)
        if whole:
            facing, part, sd, ram = variant(walls, steel, pos)
            a0, a1 = u0(L, 0), u1(L, 0)
            lo = a0 / 16 if a0 > 0 else -math.inf
            hi = a1 / 16 if a1 < 16 else math.inf
            quads += place(f"pilot_reinforced_{part}_{sd}", pos, facing, lo, hi, L["axis"])
            if tips:
                quads += place(f"pilot_reinforced_tips_{part}_{sd}", pos, facing, lo, hi, L["axis"])
            if ram:
                quads += place(ram, pos, facing, lo, hi, L["axis"])
            n0 = (N1 if st == 2 else N0 - ST) / 16
            for at, keep in ((a0, a0 > 0), (a1, a1 < 16)):
                if keep:        # the cap on a trimmed end
                    u = at / 16
                    c = [(u, 0, n0), (u, 0, n0 + 1 / 16), (u, 1, n0 + 1 / 16), (u, 1, n0)] if L["axis"] == 0 else \
                        [(n0, 0, u), (n0 + 1 / 16, 0, u), (n0 + 1 / 16, 1, u), (n0, 1, u)]
                    p = np.array([[*c[i], [0, 1 / 16, 1 / 16, 0][i], [1, 1, 0, 0][i]] for i in range(4)], float)
                    p[:, :3] += np.array(pos, float)
                    quads.append((p, "m6s:block/reinforced_edge"))
    return quads + (extra or [])


def render(quads, cam, w=640, h=480, alpha=1.0, canvas=None, flat=None):
    cv = canvas or mp.Canvas(w, h)
    for p, ref in quads:
        img = None if ref == "stud" else tex(ref)
        mat = {"image": img, "tint": (215, 190, 150, 255) if ref == "stud" else (255, 255, 255, 255), "double": True, "mode": 0}
        n = np.cross(p[1, :3] - p[0, :3], p[2, :3] - p[0, :3])
        nn = np.linalg.norm(n)
        if nn < 1e-12:
            n = np.cross(p[2, :3] - p[0, :3], p[3, :3] - p[0, :3])
            nn = np.linalg.norm(n)
            if nn < 1e-12:
                continue
        n = np.tile(n / nn, (len(p), 1))
        ix = np.array([[0, i, i + 1] for i in range(1, len(p) - 1)])
        cv._tris(cam, p[:, :3], n, p[:, 3:5], ix, mat, flat, alpha)
    return cv


def label(im, text):
    d = ImageDraw.Draw(im)
    d.rectangle((0, 0, im.width, 18), fill=(20, 22, 26))
    d.text((6, 3), text, fill=(240, 230, 140))
    return im


def save(name, ims):
    w = sum(i.width for i in ims)
    h = max(i.height for i in ims)
    out = Image.new("RGB", (w, h), (20, 22, 26))
    x = 0
    for i in ims:
        out.paste(i, (x, 0))
        x += i.width
    os.makedirs(OUT, exist_ok=True)
    out.save(os.path.join(OUT, name))
    print(os.path.join(OUT, name))


def run3x3():
    walls = {(x, y, 0): 0 for x in range(3) for y in range(3)}
    return walls, {p: 1 for p in walls}


def main():
    walls, steel = run3x3()
    q = scene(walls, steel)
    d1 = label(render(q, mp.persp((1.5, 1.6, -3.4), (0, -0.05, 1), fov=62)).image(), "pilot 3x3, steel n-low (north): defenders' side")
    d2 = label(render(q, mp.persp((3.6, 1.4, -2.2), (-1.0, -0.1, 1.0), fov=55)).image(), "same, from the side: plate on the thin face")
    save("reinforced_defender.png", [d1, d2])

    a1 = label(render(q, mp.persp((1.5, 1.6, 4.4), (0, -0.05, -1), fov=62)).image(), "attackers' side: drywall + anchor tips at n 10")
    q2 = scene(walls, steel)
    # one block's attacker drywall shot: its tips are not drawn (here: the middle block)
    q2 = [qq for qq in q2 if not (1 <= qq[0][:, 0].mean() < 2 and 1 <= qq[0][:, 1].mean() < 2 and qq[0][:, 2].mean() > 0.6
                                     and qq[1] in ("m6s:block/reinforced_tip", "m6s:block/reinforced_frame"))]
    a2 = label(render(q2, mp.persp((1.5, 1.6, 4.4), (0, -0.05, -1), fov=62)).image(), "middle block's attacker drywall not whole: no tips there")
    save("reinforced_attacker.png", [a1, a2])

    # L corner: A along x at z 0 (x 0..2), B along z at x 2 (z 1..2): A's x=2 block has an arm and a trimmed end (u 0..10)
    walls = {}
    for y in range(3):
        for x in range(3):
            walls[(x, y, 0)] = 0
        for z in (1, 2):
            walls[(2, y, z)] = 1
    steel = {p: 1 for p in walls if walls[p] == 0}
    q = scene(walls, steel)
    c1 = label(render(q, mp.persp((4.6, 2.2, -2.6), (-1.0, -0.25, 1.0), fov=58)).image(), "L corner, outside: steel clipped at the trim (u 10), end capped")
    c2 = label(render(q, mp.persp((2.62 + 0.9, 1.5, -0.6), (-0.55, -0.15, 1.0), fov=50)).image(), "close: the cut end, no overhang past the corner post")
    save("reinforced_corner.png", [c1, c2])

    # door frame: a run of 2, a 1 wide doorway (2 high, a header above), a run of 2
    walls = {}
    for y in range(3):
        for x in (0, 1, 3, 4):
            walls[(x, y, 0)] = 0
    walls[(2, 2, 0)] = 0          # the header over the door
    steel = {p: 1 for p in walls if p[0] != 2}
    q = scene(walls, steel)
    f1 = label(render(q, mp.persp((2.5, 1.5, -4.4), (0, -0.03, 1), fov=66)).image(), "doorway: each run of 2 its own panel, rails at the jambs")
    f2 = label(render(q, mp.persp((2.5, 1.0, -1.4), (0.35, 0.0, 1), fov=60)).image(), "jamb close: end stud cased, rail at the panel end")
    save("reinforced_doorframe.png", [f1, f2])

    # boundary: a run of 4, the left 2 reinforced
    walls = {(x, y, 0): 0 for x in range(4) for y in range(3)}
    steel = {p: 1 for p in walls if p[0] < 2}
    q = scene(walls, steel)
    b1 = label(render(q, mp.persp((2.0, 1.5, -4.0), (0, -0.03, 1), fov=62)).image(), "reinforced (x 0..1) next to plain drywall (x 2..3)")
    b2 = label(render(q, mp.persp((2.9, 1.4, -1.3), (-0.6, -0.05, 1), fov=55)).image(), "boundary close: the panel's rail, steel 1/16 proud of the drywall")
    save("reinforced_boundary.png", [b1, b2])

    # the animation's last pose (leaves risen, out 0, carried 0) against the placed model, seen in section from the side
    walls, steel = run3x3()
    placed = scene({(0, 1, 0): 0, (1, 1, 0): 0, (2, 1, 0): 0, (0, 0, 0): 0, (1, 0, 0): 0, (2, 0, 0): 0, (0, 2, 0): 0, (1, 2, 0): 0, (2, 2, 0): 0},
                   {p: 1 for p in walls})
    gh, gh_old = [], []
    for (x, y, z) in walls:
        _, part, sd, _ = variant(walls, steel, (x, y, z))
        for k_, half in ((0, "lo"), (1, "hi")):
            for dst, dz in ((gh, 5 / 16), (gh_old, 0.0)):
                for p, ref in ghost(f"reinforced_ghost_leaf_{part}_{sd}_{half}", (x, 0, z), "north", dz):
                    p = p.copy()
                    p[:, 1] += y
                    dst.append((p, ref))
        for dst, dz, far in ((gh, 5 / 16, -6 / 16), (gh_old, 0.0, 0.0)):
            dst += ghost(f"reinforced_ghost_heads_{part}_{sd}", (x, y, z), "north", dz)
            dst += ghost(f"reinforced_ghost_crosses_{part}_{sd}", (x, y, z), "north", far)
    side = mp.ortho((-1, 0, 0), (0, 1, 0), (1.5, 1.5, 0.5), 0.9)
    drywall_only = scene(walls, {})
    s1 = label(render(placed, side).image(), "placed (section, from +x): plate n 5..6, tips n 10")
    s2 = label(render(drywall_only + gh, side).image(), "ghost last pose, pilot (+5/16, crosses -6/16)")
    s3 = label(render(drywall_only + gh_old, side).image(), "ghost last pose before the fix: on the cell face")
    save("reinforced_anim_last.png", [s1, s2, s3])

    # turn check: for each facing, the placed brass heads (SoftWallRenderer.turn + inset) against the ghost heads
    # (DeployClient.faceTo's rotation + 5/16): the same corners to 1e-6, or the script stops
    for facing in ("north", "east", "south", "west"):
        axis = 0 if facing in ("north", "south") else 1
        side = {"north": 1, "south": 2, "west": 1, "east": 2}[facing]
        walls = {(0, y, 0): axis for y in range(3)}
        steel = {p: side for p in walls}
        worst = 0.0
        for pos in walls:
            f, part, sd, ram = variant(walls, steel, pos)
            assert f == facing, (f, facing)
            placed = sorted(tuple(np.round(r, 5)) for q, ref in place(f"pilot_reinforced_{part}_{sd}", pos, f) if ref.endswith("brass") for r in q[:, :3])
            gh = sorted(tuple(np.round(r, 5)) for q, ref in ghost(f"reinforced_ghost_heads_{part}_{sd}", pos, f, 5 / 16) for r in q[:, :3])
            assert len(placed) == len(gh) and placed, (facing, len(placed), len(gh))
            worst = max(worst, max(np.abs(np.array(placed) - np.array(gh)).max(), 0))
        print(f"turn check {facing}: placed heads vs ghost heads, worst {worst:.2e} blocks")
        assert worst < 1e-4
    walls = {(0, y, z): 1 for z in range(3) for y in range(3)}
    steel = {p: 2 for p in walls}
    t1 = label(render(scene(walls, steel), mp.persp((4.2, 1.6, 1.5), (-1, -0.05, 0), fov=62)).image(), "facing east (axis z, steel n-high): placed")
    save("reinforced_turn_check.png", [t1])

if __name__ == "__main__":
    main()
