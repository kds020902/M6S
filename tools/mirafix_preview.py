"""Mira's Black Mirror after the 2026-11-16 fix, offline: the free placement, the glass states, the far side's finish.

    py -3.13 tools/mirafix_preview.py        -> out/mirafix_20261116/*.png

Drawn from the shipped files (the mesh assets/m6s/meshes/mira_mirror.m6mesh, the wall's own block textures, the two
glass textures, the frame's texture for the lining and the bezel) and the Java's numbers (BlackMirror.HALF_W / HALF_H,
MirrorGeom's, MirrorMesh.PANE_Z / METAL_UV), with the maths of client/MirrorRenderer and client/MirrorMesh line for line:
each cut cell's wall with its share of the window cut out (faces against another cut cell or a solid block left out),
the device at the anchor (the mesh without its brown slabs, the glass over the slabs, the reveal's lining, the far
bezel and the far pane), the one-way rule from the camera's side of the panes' plane. Wall faces are shaded as the
chunk shades them (up 1, down 0.5, north/south 0.8, east/west 0.6). These are NOT screenshots: nothing ran the game.

The scene: a wall one block thick along x, its cells z 2..3, the installer on its north side (the mirror's back is
NORTH), the far side south. Blue figure: someone on the installer's side; red: someone on the far side.
"""
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mesh_preview as mp

ROOT = Path(__file__).resolve().parent.parent
JAVA = ROOT / "src/main/java/com/portvalkyrie/m6s"
RES = ROOT / "src/main/resources/assets/m6s"
OUT = ROOT / "out/mirafix_20261116"

_bm = (JAVA / "siege/BlackMirror.java").read_text(encoding="utf-8")
_mg = (JAVA / "siege/MirrorGeom.java").read_text(encoding="utf-8")
_mm = (JAVA / "client/MirrorMesh.java").read_text(encoding="utf-8")
HW = float(re.search(r"HALF_W = ([\d.]+)", _bm).group(1))
HH = float(re.search(r"HALF_H = ([\d.]+)", _bm).group(1))
FW, FH = (float(x) for x in re.search(r"FRAME_HW = ([\d.]+), FRAME_HH = ([\d.]+)", _mg).groups())
BEZEL, BEZEL_OUT, FAR_GLASS = (float(x) for x in re.search(r"BEZEL = ([\d.]+), BEZEL_OUT = ([\d.]+), FAR_GLASS = ([\d.]+)", _mg).groups())
CAN = [float(x) for x in re.search(r"CANISTER = \{([-\d., ]+)\}", _mg).group(1).split(",")]
VALVE = np.array([float(x) for x in re.search(r"VALVE = new Vec3\(([-\d., ]+)\)", _mg).group(1).split(",")])
PANE_Z = float(re.search(r"PANE_Z = ([\d.]+)f", _mm).group(1))
METAL_UV = [float(x.rstrip("f")) for x in re.search(r"METAL_UV = \{([\d.f, ]+)\}", _mm).group(1).split(",")]
SKIN = 0.0005

MESH = mp.Mesh(RES / "meshes/mira_mirror.m6mesh")
BODY = object.__new__(mp.Mesh)
BODY.__dict__.update(MESH.__dict__)
BODY.parts = [p for p in MESH.parts if p["name"] == "body"]          # the brown slabs ("pane") are never drawn

img = lambda p: np.asarray(Image.open(p).convert("RGBA"), np.float64) / 255.0
GLASS, CRACKED, METAL = img(RES / "textures/mesh/mira_glass.png"), img(RES / "textures/mesh/mira_glass_cracked.png"), img(RES / "textures/mesh/mira_mirror.png")
BLOCK = lambda name: img(RES / f"textures/block/{name}.png")
SHADE = {"up": 1.0, "down": 0.5, "north": 0.8, "south": 0.8, "west": 0.6, "east": 0.6}

WALL_Z = 2.0
BACK = np.array([0.0, 0.0, -1.0])                         # NORTH
RIGHT = np.array([-1.0, 0.0, 0.0])                        # NORTH.getCounterClockWise() = WEST
ROT = np.array([[-1.0, 0, 0], [0, 1.0, 0], [0, 0, -1.0]])   # Axis.YP.rotationDegrees(-180): model -> world


def world(c, u, v, w):
    return np.asarray(c, float) + RIGHT * u + np.array([0, v, 0]) + BACK * w


def snap(x):
    return round(x * 64) / 64


def cells(c, hu, hv):
    """MirrorGeom.cells: the cells of the wall layer a centred hu x hv rectangle covers"""
    a, b = world(c, -hu, -hv, -0.5), world(c, hu, hv, -0.5)
    lo, hi = np.minimum(a, b), np.maximum(a, b)
    e = 1e-4
    return [(x, y, z) for x in range(int(np.floor(lo[0] + e)), int(np.floor(hi[0] - e)) + 1)
            for y in range(int(np.floor(lo[1] + e)), int(np.floor(hi[1] - e)) + 1)
            for z in range(int(np.floor(lo[2] + e)), int(np.floor(hi[2] - e)) + 1)]


def opening_in(c, cell):
    """MirrorGeom.openingIn: the opening's part of the cell, cell coordinates, or None"""
    a, b = world(c, -HW, -HH, -1), world(c, HW, HH, 0)
    lo, hi = np.minimum(a, b) - np.array(cell), np.maximum(a, b) - np.array(cell)
    lo, hi = np.maximum(lo, 0), np.minimum(hi, 1)
    return None if np.any(hi - lo < 1e-4) else (lo, hi)


# ---- the wall: MirrorRenderer.wall for the cut cells, whole cubes for the rest (the chunk's)
FACES = {"down": (1, 0, (0, 2)), "up": (1, 1, (0, 2)), "north": (2, 0, (0, 1)), "south": (2, 1, (0, 1)), "west": (0, 0, (2, 1)), "east": (0, 1, (2, 1))}
NEIGH = {"down": (0, -1, 0), "up": (0, 1, 0), "north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0), "east": (1, 0, 0)}


def uvmap(face, a, b):
    return {"north": (1 - a, 1 - b), "east": (1 - a, 1 - b), "south": (a, 1 - b), "west": (a, 1 - b), "up": (a, b), "down": (a, 1 - b)}[face]


def face_rects(face, hole):
    if hole is None:
        return [(0, 0, 1, 1)]
    ax = FACES[face][2]
    lo, hi = hole
    a0, a1, b0, b1 = lo[ax[0]], hi[ax[0]], lo[ax[1]], hi[ax[1]]
    out = []
    if b0 > 0:
        out.append((0, 0, 1, b0))
    if b1 < 1:
        out.append((0, b1, 1, 1))
    if a0 > 0:
        out.append((0, b0, a0, b1))
    if a1 < 1:
        out.append((a1, b0, 1, b1))
    return out


def textured(cv, cam, corners, uvs, image, shade=1.0, alpha=1.0):
    """a quad with a texture, flat shaded as the chunk shades it (the mesh renderer's light model gives 1 for an up normal)"""
    mat = {"image": np.dstack([image[..., :3] * shade, image[..., 3:]]), "tint": (255, 255, 255, 255), "double": True, "mode": 0 if alpha >= 1 else 1}
    cv._tris(cam, np.asarray(corners, float), np.tile([0.0, 1.0, 0.0], (4, 1)), np.asarray(uvs, float), np.array([[0, 1, 2], [0, 2, 3]]), mat, None, alpha)


def lit(cv, cam, corners, uvs, image, normal, alpha=1.0):
    """a quad drawn as the mesh renderer draws (entity light from its normal): the glass, the lining, the bezel"""
    mat = {"image": image, "tint": (255, 255, 255, 255), "double": True, "mode": 0 if alpha >= 1 else 1}
    cv._tris(cam, np.asarray(corners, float), np.tile(np.asarray(normal, float), (4, 1)), np.asarray(uvs, float), np.array([[0, 1, 2], [0, 2, 3]]), mat, None, alpha)


def wall_textures(wall, crack=0):
    if wall == "steel":
        return BLOCK("reinforced_slats_bm_m"), BLOCK("reinforced_edge")
    t = BLOCK(f"{wall}_{crack}")
    return t, t


def draw_wall(cv, cam, wall, c=None, span=(-2, 4), rows=(0, 3)):
    cut = set(cells(c, HW, HH)) if c is not None else set()
    solid = {(x, y, 2) for x in range(span[0], span[1]) for y in range(rows[0], rows[1])}
    face_t, rest_t = wall_textures(wall)
    for cell in sorted(solid):
        hole = opening_in(c, cell) if cell in cut else None
        for face, (axis, side, ax) in FACES.items():
            n = tuple(np.array(cell) + np.array(NEIGH[face]))
            if n in solid and (cell not in cut or n in cut or n not in cut):
                continue                                   # a wall cell or a cut cell beside it: no face (the chunk's culling, the renderer's)
            tex = face_t if axis == 2 else rest_t
            for r in face_rects(face, hole if axis == 2 else None):
                k = [(r[0], r[1]), (r[2], r[1]), (r[2], r[3]), (r[0], r[3])]
                pts, uvs = [], []
                for a, b in k:
                    p = [0.0, 0.0, 0.0]
                    p[axis] = side
                    p[ax[0]], p[ax[1]] = a, b
                    pts.append(np.array(cell) + np.array(p))
                    uvs.append(uvmap(face, a, b))
                textured(cv, cam, pts, uvs, tex, SHADE[face])


# ---- the device: MirrorRenderer.device -> MirrorMesh.draw / lining / farSide
def model(c):
    m = np.eye(4)
    m[:3, :3], m[:3, 3] = ROT, np.asarray(c, float)
    return m


def to_world(c, pts):
    return [np.asarray(c, float) + ROT @ np.asarray(p, float) for p in pts]


def rect(cv, cam, c, x0, y0, x1, y1, z, nz, image, alpha=1.0):
    u0, u1, v0, v1 = (x0 + HW) / (2 * HW), (x1 + HW) / (2 * HW), (HH - y1) / (2 * HH), (HH - y0) / (2 * HH)
    if nz > 0:
        pts, uv = [(x0, y0, z), (x1, y0, z), (x1, y1, z), (x0, y1, z)], [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
    else:
        pts, uv = [(x1, y0, z), (x0, y0, z), (x0, y1, z), (x1, y1, z)], [(1 - u1, v1), (1 - u0, v1), (1 - u0, v0), (1 - u1, v0)]
    lit(cv, cam, to_world(c, pts), uv, image, ROT @ np.array([0, 0, nz]), alpha)


def panes(cv, cam, c, image, near, back, alpha=1.0):
    for a, b in (("pane_c_a", "pane_c_b"), ("pane_l_a", "pane_l_b"), ("pane_r_a", "pane_r_b")):
        pa, pb = MESH.points[a], MESH.points[b]
        x0, x1, y0, y1 = min(pa[0], pb[0]), max(pa[0], pb[0]), min(pa[1], pb[1]), max(pa[1], pb[1])
        z0, z1 = min(pa[2], pb[2]) - SKIN, max(pa[2], pb[2]) + SKIN
        if near:
            rect(cv, cam, c, x0, y0, x1, y1, z0, -1, image, alpha)
        if back:
            rect(cv, cam, c, x0, y0, x1, y1, z1, 1, image, alpha)


def metal_quad(cv, cam, c, pts, along_x, normal, alpha=1.0):
    u0, v0, u1, v1 = METAL_UV
    uv = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)] if along_x else [(u0, v0), (u0, v1), (u1, v1), (u1, v0)]
    lit(cv, cam, to_world(c, pts), uv, METAL, ROT @ np.asarray(normal, float), alpha)


def lining(cv, cam, c):
    metal_quad(cv, cam, c, [(-HW, HH, 0), (HW, HH, 0), (HW, HH, -1), (-HW, HH, -1)], True, (0, -1, 0))
    metal_quad(cv, cam, c, [(-HW, -HH, -1), (HW, -HH, -1), (HW, -HH, 0), (-HW, -HH, 0)], True, (0, 1, 0))
    metal_quad(cv, cam, c, [(-HW, -HH, 0), (-HW, HH, 0), (-HW, HH, -1), (-HW, -HH, -1)], False, (1, 0, 0))
    metal_quad(cv, cam, c, [(HW, -HH, -1), (HW, HH, -1), (HW, HH, 0), (HW, -HH, 0)], False, (-1, 0, 0))


def far_side(cv, cam, c, glass, front, alpha=1.0):
    b, face, wall = BEZEL, -1 - BEZEL_OUT, -1.0
    for x0, y0, x1, y1 in ((-HW - b, HH, HW + b, HH + b), (-HW - b, -HH - b, HW + b, -HH), (-HW - b, -HH, -HW, HH), (HW, -HH, HW + b, HH)):
        metal_quad(cv, cam, c, [(x1, y0, face), (x0, y0, face), (x0, y1, face), (x1, y1, face)], x1 - x0 >= y1 - y0, (0, 0, -1), alpha)
    for hw, hh, s in ((HW + b, HH + b, 1), (HW, HH, -1)):
        for e in ((-hw, hh, hw, hh, 0, 1), (hw, -hh, -hw, -hh, 0, -1), (-hw, -hh, -hw, hh, -1, 0), (hw, hh, hw, -hh, 1, 0)):
            metal_quad(cv, cam, c, [(e[0], e[1], face), (e[2], e[3], face), (e[2], e[3], wall), (e[0], e[1], wall)], True, (s * e[4], s * e[5], 0), alpha)
    if glass == "open":
        return
    z = -1 + FAR_GLASS
    if glass == "cracked":
        rect(cv, cam, c, -HW, -HH, HW, HH, z - SKIN, -1, CRACKED, alpha)
        rect(cv, cam, c, -HW, -HH, HW, HH, z + SKIN, 1, CRACKED, alpha)
    elif front or alpha < 1:
        rect(cv, cam, c, -HW, -HH, HW, HH, z, -1, GLASS, alpha)


def cam_pos(cam):
    return cam["centre"] if cam["kind"] == "persp" else cam["centre"] - cam["fwd"] * 50


def draw_device(cv, cam, c, glass="normal"):
    local = ROT.T @ (cam_pos(cam) - np.asarray(c, float))
    front = local[2] < PANE_Z
    cv.draw(BODY, cam, model(c))
    if glass != "open":
        if glass == "cracked":
            panes(cv, cam, c, CRACKED, True, True)
        elif front:
            panes(cv, cam, c, GLASS, True, False)
    lining(cv, cam, c)
    far_side(cv, cam, c, glass, front)
    return "front: dark glass drawn" if front and glass in ("normal", "ejecting") else ("cracked: both sides opaque" if glass == "cracked"
            else ("open: no glass" if glass == "open" else "behind: no glass drawn (seen through)"))


def shards(cv, cam, c, rng):
    """an illustration of BlackMirror.popDue's particles (black stained glass, thrown out of the far face) and the puff
    at the valve (requestEject): not the game's particle renderer"""
    for _ in range(60):
        u, v = rng.uniform(-HW, HW), rng.uniform(-HH, HH)
        t = rng.uniform(0.05, 0.9)
        p = world(c, u + u * 0.25 * t, v + (0.08 + v * 0.3) * t - 0.4 * t * t, -1.0 - (0.25 + rng.uniform(0, 0.3)) * t * 1.6)
        s = 0.03
        cv.boxes(cam, [[p[0] - s, p[1] - s, p[2] - s, p[0] + s, p[1] + s, p[2] + s]], (28, 30, 36), alpha=1.0)
    v = np.asarray(c, float) + ROT @ VALVE
    for i in range(6):
        p = v + RIGHT * (-0.06 * i) + np.array([0, 0.01 * i, 0]) + BACK * 0.02 * i
        s = 0.03 + 0.012 * i
        cv.boxes(cam, [[p[0] - s, p[1] - s, p[2] - s, p[0] + s, p[1] + s, p[2] + s]], (235, 235, 235), alpha=0.35)


def floor(cv, cam):
    cv.boxes(cam, [[-3, -0.05, -1.5, 5, 0, 6.5]], (120, 122, 126), alpha=1.0)


def figure(cv, cam, feet, colour):
    cv.boxes(cam, [[feet[0] - 0.3, 0, feet[2] - 0.15, feet[0] + 0.3, 1.3, feet[2] + 0.15],
                   [feet[0] - 0.25, 1.3, feet[2] - 0.25, feet[0] + 0.25, 1.8, feet[2] + 0.25]], colour, alpha=1.0)


def eye_cam(eye, at, fov=62):
    d = np.asarray(at, float) - np.asarray(eye, float)
    return mp.persp(np.asarray(eye, float), d / np.linalg.norm(d), fov=fov)


# two free positions: on a cell seam at a cell's middle height (where the old two-cell mirror always was), and anywhere
SEAM = np.array([1.0, 1.5, WALL_Z])
FREE = np.array([snap(0.27), snap(1.81), WALL_Z])           # its window over three columns and two rows of cells
POSITIONS = {"seam": SEAM, "free": FREE}


def scene(c, cam, wall="drywall_white", glass="normal", w=700, h=440, extra=None):
    cv = mp.Canvas(w, h)
    floor(cv, cam)
    draw_wall(cv, cam, wall, c)
    if cam_pos(cam)[2] > WALL_Z + 0.5:
        figure(cv, cam, (c[0] - 0.6, 0, 0.9), (70, 120, 240))      # far camera: the blue one beyond on the installer's side
    else:
        figure(cv, cam, (c[0] + 0.7, 0, 5.0), (235, 70, 60))       # installer's camera: the red one beyond on the far side
    note = draw_device(cv, cam, c, glass)
    if extra:
        extra(cv, cam)
    return cv.image(), note


def back_cam(c):
    return eye_cam((c[0] - 0.5, c[1] + 0.12, 0.35), (c[0] + 0.05, c[1] - 0.05, WALL_Z + 0.5))


def front_cam(c):
    return eye_cam((c[0] + 0.6, c[1] + 0.1, 4.6), (c[0] - 0.05, c[1] - 0.05, WALL_Z + 0.5))


def front_side_cam(c):
    return eye_cam((c[0] + 2.4, c[1] + 0.3, 4.1), (c[0], c[1], WALL_Z + 0.9))


def label(im, text):
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, im.size[0], 18], fill=(20, 22, 26))
    d.text((6, 3), text, fill=(240, 230, 120))
    return im


def states_sheet(name, c, wall):
    rng = np.random.default_rng(7)
    ims, labs = [], []
    for glass in ("normal", "cracked", "ejecting", "open"):
        for side, cam in (("BACK (installer)", back_cam(c)), ("FRONT (far side)", front_cam(c))):
            extra = (lambda cv, cm: shards(cv, cm, c, rng)) if glass == "ejecting" else None
            im, note = scene(c, cam, wall, glass, extra=extra)
            ims.append(im)
            labs.append(f"{glass.upper()} - {side} [{note}]")
    title = (f"Black Mirror, {wall} wall, centre ({c[0]:.4f}, {c[1]:.4f}) [{name}]: cut cells {sorted(cells(c, HW, HH))}. "
             f"EJECTING: the pop's pieces and the valve's puff drawn as an illustration only (boxes, not the game's particles)")
    mp.tile(ims, labs, 2, title).save(OUT / f"states_{name}_{wall}.png")
    print("  ", OUT / f"states_{name}_{wall}.png")


def detail_sheet():
    ims, labs = [], []
    for name, c in POSITIONS.items():
        im, note = scene(c, front_side_cam(c), "drywall_white", "normal")
        ims.append(im)
        labs.append(f"FRONT, from the side, {name}: the far pane flush with the far face in a metal bezel; the reveal lined [{note}]")
    for name, c in POSITIONS.items():
        im, note = scene(c, front_side_cam(c), "drywall_white", "open")
        ims.append(im)
        labs.append(f"OPEN, from the side, {name}: the lined opening through the wall, frame and wall stay [{note}]")
    # from above, the row of the window: the depth of every part
    for name, c in POSITIONS.items():
        cv = mp.Canvas(700, 440)
        cam = mp.ortho((0, -1, 0), (0, 0, 1), (c[0], c[1], 2.5), 1.25)
        draw_wall(cv, cam, "drywall_white", c, rows=(int(np.floor(c[1] - FH)), int(np.floor(c[1] + FH)) + 1))
        draw_device(cv, cam, c, "normal")
        ims.append(cv.image())
        labs.append(f"from above ({name}): the frame on the near (lower) face, the far bezel standing just proud of the far (upper) face")
    mp.tile(ims, labs, 2, "the far side's finish (not part of the original: the original frame is for a wall a hand thick)").save(OUT / "far_side.png")
    print("  ", OUT / "far_side.png")


def free_sheet():
    """the footprint: the frame (dashed blue) and the window (red) on the wall's face, the cut cells shaded, for both positions"""
    ims, labs = [], []
    for name, c in POSITIONS.items():
        im = Image.new("RGB", (600, 360), (36, 38, 44))
        d = ImageDraw.Draw(im)
        s = 110
        ox, oy = 300 + (c[0] - 1) * s, 330
        tw = lambda x, y: (300 - (x - c[0]) * s * -1 + 0, oy - (y - 0) * s)
        for x in range(-1, 4):
            for y in range(0, 3):
                cut = (x, y, 2) in cells(c, HW, HH)
                frame = (x, y, 2) in cells(c, FW, FH)
                x0, y0 = tw(x, y + 1)
                x1, y1 = tw(x + 1, y)
                d.rectangle([x0, y0, x1, y1], fill=(150, 90, 90) if cut else ((110, 110, 150) if frame else (90, 92, 98)), outline=(20, 20, 24))
        for hw, hh, col in ((FW, FH, (120, 170, 255)), (HW, HH, (255, 90, 80))):
            a, b = tw(c[0] - hw, c[1] + hh), tw(c[0] + hw, c[1] - hh)
            d.rectangle([a[0], a[1], b[0], b[1]], outline=col, width=3)
        p = tw(c[0], c[1])
        d.ellipse([p[0] - 4, p[1] - 4, p[0] + 4, p[1] + 4], fill=(255, 255, 255))
        ims.append(im)
        labs.append(f"{name}: centre ({c[0]:.4f}, {c[1]:.4f}); red cut cells {len(cells(c, HW, HH))}, blue frame-only cells {len(cells(c, FW, FH)) - len(cells(c, HW, HH))} (seen from the far side, x to the right)")
    mp.tile(ims, labs, 2, "free placement: one fixed-size device; the cells it cuts follow its real footprint (never stretched to the cells)").save(OUT / "footprint.png")
    print("  ", OUT / "footprint.png")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    which = sys.argv[1:] or ["states", "far", "free"]
    if "states" in which:
        for name, c in POSITIONS.items():
            for wall in ("drywall_white", "steel"):
                states_sheet(name, c, wall)
    if "far" in which:
        detail_sheet()
    if "free" in which:
        free_sheet()
