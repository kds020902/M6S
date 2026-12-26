"""Previews of the Black Mirror's corrections (2026-11-17, "miracorr"): drawn FROM THE SHIPPED MESH (its parts, pivots
and hinges as client/mesh reads them) with the motion's numbers READ FROM client/MirrorAnim.java and siege/BlackMirror.java
(nothing retyped), by tools/mesh_preview.py's software rasteriser. Nothing here was seen in the game.

    py -3.13 tools/miracorr_preview.py            everything into out/miracorr_20261117/
    py -3.13 tools/miracorr_preview.py parts      only the parts sheet (fast)

Sheets: parts.png (the split, each part its own colour, and the hash proof), install_fp.png / install_tp.png (the put-in
at its beats, first person and a fixed third-person camera; hands are boxes, arms lines), eject.png (the valve turned by
hand, the pressure going, the glass out), sound_position.png (where the Break sounds: the old centre on the wall plane
against the struck point outside the struck face, both facings).
"""
import math
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mesh_canon  # noqa: E402
import mesh_preview as mp  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
J = ROOT / "src/main/java/com/portvalkyrie/m6s"
MESH = ROOT / "src/main/resources/assets/m6s/meshes/mira_mirror.m6mesh"
OUT = ROOT / "out/miracorr_20261117"

ANIM = (J / "client/MirrorAnim.java").read_text(encoding="utf-8")
BM = (J / "siege/BlackMirror.java").read_text(encoding="utf-8")
GEOM = (J / "siege/MirrorGeom.java").read_text(encoding="utf-8")


def consts(src):
    out = {}
    for decl in re.findall(r"static final (?:float|int|double) ([^;]+);", src):
        for part in decl.split(","):
            m = re.match(r"\s*([A-Z_0-9]+)\s*=\s*([-\d.]+)f?\s*$", part)
            if m:
                out[m.group(1)] = float(m.group(2))
    return out


C = consts(ANIM)
C.update({k: v for k, v in consts(BM).items() if k in ("HOLD", "CUE", "CONTACT", "POP", "EJECT_HOLD", "EJECT_CONTACT", "HALF_W", "HALF_H", "BREAK_OUT")})
C.update({k: v for k, v in consts(GEOM).items() if k in ("NEAR_SURFACE",)})
C["SET_ON"] = C["CONTACT"]


def clamp01(x):
    return max(0.0, min(1.0, x))


def phase(t, a, b):
    return clamp01((t - a) / (b - a))


def ease_io(x):
    x = clamp01(x)
    return x * x * (3 - 2 * x)


def ease_out(x):
    x = clamp01(x)
    return 1 - (1 - x) * (1 - x)


def press(k, a, b):
    u = phase(k, a, b)
    return u * u


def kick(t, at):
    u = (t - at) / 3
    return 0 if u < 0 or u > 1 else math.sin(u * math.pi)


# ---------------------------------------------------------------- the rig, as MirrorAnim has it

class Rig:
    def __init__(self, mesh):
        self.mesh = mesh
        self.idx = {p["name"]: i for i, p in enumerate(mesh.parts)}
        self.turns = np.zeros(len(mesh.parts))
        self.moves = np.zeros((len(mesh.parts), 3))
        self.board = False
        self.pane_shift = 0.0

    def turn(self, name, deg):
        self.turns[self.idx[name]] = deg

    def move(self, name, dz):
        self.moves[self.idx[name]] = (0, 0, dz)

    def local(self, i):
        p = self.mesh.parts[i]
        m = np.eye(4)
        if self.turns[i] and np.linalg.norm(p["axis"]) > 1e-6:
            m = mp.hinge(p, self.turns[i])
        t = np.eye(4)
        t[:3, 3] = self.moves[i]
        return t @ m

    def world(self, i):
        p = self.mesh.parts[i]
        m = self.local(i)
        return (self.world(p["parent"]) @ m) if 0 <= p["parent"] < i else m

    def models(self):
        return {p["name"]: self.world(i) for i, p in enumerate(self.mesh.parts)}

    def posed(self, name, point):
        m = self.world(self.idx[name])
        return m[:3, :3] @ np.asarray(point, float) + m[:3, 3]


PISTONS = ["piston_tl", "piston_tr", "piston_bl", "piston_br"]
PINS = ["pin_tl", "pin_tc", "pin_tr", "pin_bl", "pin_bc", "pin_br", "pin_l", "pin_r"]


def install(mesh, k):
    r = Rig(mesh)
    r.board = True
    seat = ease_out(phase(k, C["SEAT_0"], C["SEAT_1"]))
    r.turn("wing_l", C["WING_FOLD"] * (1 - seat))
    r.turn("wing_r", -C["WING_FOLD"] * (1 - seat))
    tr, br = press(k, C["PRESS_A0"], C["PRESS_A1"]), press(k, C["PRESS_A0"] + 0.6, C["FOLLOW_A1"])
    tl, bl = press(k, C["PRESS_B0"], C["PRESS_B1"]), press(k, C["PRESS_B0"] + 0.5, C["FOLLOW_B1"])
    for n, v in zip(PISTONS, (tl, tr, bl, br)):
        r.move(n, C["PISTON_COCK"] * (1 - v))
    a, b = phase(k, C["PINS_A0"], C["PINS_A1"]), phase(k, C["PINS_B0"], C["PINS_B1"])
    for n, v in zip(PINS, (b, b, a, b, b, a, b, a)):
        r.move(n, C["PIN_COCK"] * (1 - v))
    lock = ease_out(phase(k, C["LOCK_0"], C["LOCK_1"]))
    r.turn("lever_l", C["LEVER_OPEN"] * (1 - lock))
    r.turn("catch_r", C["CATCH_OPEN"] * (1 - lock))
    return r


def cap(r, i):
    at = (-C["CAP_X"] if i % 2 == 0 else C["CAP_X"], C["CAP_TOP"] if i < 2 else C["CAP_BOTTOM"], C["CAP_Z"])
    return r.posed(PISTONS[i], at)


def between(a, b, u):
    e = ease_io(u)
    v = a + (b - a) * e
    v[2] += C["ARC"] * math.sin(e * math.pi)
    return v


def push(k, at):
    return 0.008 * kick(k, at - 1)


def install_hand(mesh, r, right, k):
    gl = r.posed("handle_l", mesh.points["grip_l"])
    gr = r.posed("handle_r", mesh.points["grip_r"])
    if not right:
        gl[2] -= push(k, C["SEAT_0"]) + push(k, C["LOCK_1"])
        return gl
    a, b = cap(r, 1), cap(r, 0)
    if k < C["R_OFF"]:
        v = gr
        v[2] -= push(k, C["SEAT_0"])
    elif k < C["R_AT_A"]:
        v = between(gr, a, phase(k, C["R_OFF"], C["R_AT_A"]))
    elif k < C["R_GO_B"]:
        v = a
    elif k < C["R_AT_B"]:
        v = between(a, b, phase(k, C["R_GO_B"], C["R_AT_B"]))
    elif k < C["R_BACK_0"]:
        v = b
    elif k < C["R_BACK_1"]:
        v = between(b, gr, phase(k, C["R_BACK_0"], C["R_BACK_1"]))
    else:
        v = gr
        v[2] -= push(k, C["LOCK_1"])
    return v


def valve_by_hand(age):
    return ease_io(phase(age, C["VALVE_0"], C["VALVE_1"]))


def eject(mesh, glass, age, hand):
    r = Rig(mesh)
    going, gone = glass == "EJECTING", glass == "OPEN"
    empty = max(C["NEEDLE_BY_HAND"] * hand, ease_out(phase(age, 0, C["NEEDLE_SNAP"]))) if going else 1 if gone else C["NEEDLE_BY_HAND"] * hand
    r.turn("needle", C["NEEDLE_DROP"] * empty)
    if going or gone:
        drive = 1 if gone else press(age, 0.5, C["POP"])
        for n in PISTONS:
            r.move(n, -C["PISTON_DRIVE"] * drive)
        if going:
            r.move("canister", C["JOLT"] * math.sin(age * 2.6) * (1 - age / 4) if age < 4 else 0)
            r.pane_shift = -C["PANE_PUSH"] * press(age, 1, C["POP"])
    return r


VALVE = [float(x) for x in re.search(r"VALVE = new Vec3\(([-\d., ]+)\)", GEOM).group(1).split(",")]


def valve_hand(mesh, t01):
    a = math.radians(90 + C["WRIST_TURN"] * t01)
    return np.array([VALVE[0] + C["FINGER_R"] * math.cos(a), VALVE[1] + C["FINGER_R"] * math.sin(a), VALVE[2] + C["FINGER_OUT"]])


# ---------------------------------------------------------------- the scene

def rot_x(deg):
    a = math.radians(deg)
    return np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])


CENTER = np.array([0.0, 1.45, 0.0])          # the mirror's centre on the wall's installer face (world z = 0, the installer at +z)


def m4(rot, pos):
    m = np.eye(4)
    m[:3, :3] = rot
    m[:3, 3] = pos
    return m


def pose_at(k, own, eye, feet, pitch):
    """the mirror's pose (4 x 4) at tick k: the carry (own view or others') eased to the wall (MirrorAnim.set)"""
    wall = m4(np.eye(3), CENTER)
    if own:
        rot = rot_x(-pitch)
        hands = m4(rot, eye + rot @ np.array([0, -C["FP_DOWN"], -C["FP_AHEAD"]]))
    else:
        hands = m4(np.eye(3), feet + np.array([0, C["TP_UP"], -C["TP_AHEAD"]]))
    if k >= C["SET_ON"]:
        return wall
    off = C["STANDOFF"] * (1 - ease_io(phase(k, C["SET_NEAR"], C["SET_ON"])))
    a = ease_io(phase(k, C["SET_GO"], C["SET_NEAR"]))
    pos = hands[:3, 3] + (wall[:3, 3] + np.array([0, 0, off]) - hands[:3, 3]) * a
    # (slerp between the two: for the preview a linear blend of the matrices, re-orthonormalised)
    rm = hands[:3, :3] * (1 - a) + wall[:3, :3] * a
    u, _, vt = np.linalg.svd(rm)
    return m4(u @ vt, pos)


def wall_boxes(cut):
    """the wall one block thick behind the face z = 0, cut (the window open) or whole; as boxes"""
    hw, hh = C["HALF_W"], C["HALF_H"]
    x0, x1, y0, y1 = -1.6, 1.6, 0.0, 2.8
    if not cut:
        return [(x0, y0, -1, x1, y1, 0)]
    cx, cy = CENTER[0], CENTER[1]
    return [(x0, y0, -1, x1, cy - hh, 0), (x0, cy + hh, -1, x1, y1, 0), (x0, cy - hh, -1, cx - hw, cy + hh, 0), (cx + hw, cy - hh, -1, x1, cy + hh, 0)]


def draw_scene(mesh, cam, size, pose, rig, glass, front_viewer, cut, hands=(), arms_from=None, room=True, hand_size=None):
    cv = mp.Canvas(size, size, bg=(58, 64, 74))
    if room:      # what is beyond the wall (seen through an open or one-way window)
        cv.boxes(cam, [(-1.6, 0.2, -3.2, 1.6, 2.8, -3.0)], colour=(150, 120, 80), alpha=1.0)
        cv.boxes(cam, [(-0.3, 0.9, -2.9, 0.1, 1.7, -2.5)], colour=(60, 140, 90), alpha=1.0)
    cv.boxes(cam, [(-2, -0.01, -3.2, 2, 0, 3)], colour=(95, 95, 100), alpha=1.0)         # the floor
    cv.boxes(cam, wall_boxes(cut), colour=(205, 200, 188), alpha=1.0)
    parts = [p for p in mesh.parts if rig.board or p["name"] != "pane"]
    full = mesh.parts
    mesh.parts = parts
    try:
        cv.draw(mesh, cam, model=pose, part_models=rig.models())
    finally:
        mesh.parts = full
    if not rig.board and glass in ("NORMAL", "CRACKED", "EJECTING"):
        hw, hh = C["HALF_W"], C["HALF_H"]
        col = (205, 205, 210) if glass == "CRACKED" else (22, 26, 32)
        if glass == "CRACKED" or front_viewer:
            z = 0.0775 + rig.pane_shift
            cv.boxes(cam, [(-hw, -hh, z - 0.002, hw, hh, z + 0.002)], colour=col, model=pose, alpha=1.0)
        if glass == "CRACKED" or front_viewer:
            z = -0.97 + rig.pane_shift * 0.7
            cv.boxes(cam, [(-hw, -hh, z - 0.002, hw, hh, z + 0.002)], colour=col, model=pose, alpha=1.0)
    for h in hands:
        w = pose[:3, :3] @ h + pose[:3, 3]
        hs = 0.035 if hand_size is None else hand_size
        cv.boxes(cam, [(w[0] - hs, w[1] - hs, w[2] - 0.01, w[0] + hs, w[1] + hs, w[2] + 0.05)], colour=(222, 172, 140), alpha=1.0)
    im = cv.image()
    if arms_from is not None:
        d = ImageDraw.Draw(im)
        for h, s in zip(hands, arms_from):
            w = pose[:3, :3] @ h + pose[:3, 3]
            a = mp._project(cam, np.array([s]), size, size)[0]
            b = mp._project(cam, np.array([w]), size, size)[0]
            d.line((a[0], a[1], b[0], b[1]), fill=(196, 150, 120), width=7)
    return im


def label(im, text, sub=None):
    d = ImageDraw.Draw(im)
    d.rectangle((0, 0, im.size[0], 34 if sub else 18), fill=(20, 22, 26))
    d.text((5, 3), text, fill=(240, 230, 120))
    if sub:
        d.text((5, 18), sub, fill=(200, 200, 200))
    return im


def sheet(images, cols, title, out):
    w, h = images[0].size
    rows = (len(images) + cols - 1) // cols
    s = Image.new("RGB", (cols * w, rows * h + 26), (14, 15, 18))
    ImageDraw.Draw(s).text((6, 6), title, fill=(255, 255, 255))
    for i, im in enumerate(images):
        s.paste(im, ((i % cols) * w, (i // cols) * h + 26))
    s.save(out)
    print("  ", out)


# ---------------------------------------------------------------- the sheets

COLOURS = [(150, 150, 150), (60, 110, 230), (60, 200, 230), (30, 60, 160), (30, 140, 170), (255, 0, 255), (255, 140, 0), (200, 40, 40),
           (255, 255, 0), (230, 90, 90), (240, 120, 60), (230, 60, 150), (200, 90, 200), (40, 220, 60), (60, 200, 120), (120, 230, 40),
           (40, 160, 60), (90, 200, 90), (150, 230, 150), (20, 120, 20), (160, 255, 160), (130, 90, 50)]


def parts_sheet(mesh):
    h, n = mesh_canon.canon(MESH.read_bytes())
    ims = []
    views = [("back (+z, the installer's side)", mp.ortho((0, 0, -1), (0, 1, 0), (0, 0, 0), 0.9)),
             ("front (-z, the wall side)", mp.ortho((0, 0, 1), (0, 1, 0), (0, 0, 0), 0.9)),
             ("3/4 from behind", mp.ortho((-0.55, -0.45, -0.7), (0, 1, 0), (0, 0, 0), 0.9)),
             ("top (+y)", mp.ortho((0, -1, 0), (0, 0, -1), (0, 0, 0), 0.9))]
    for lab, cam in views:
        cv = mp.Canvas(520, 520)
        for i, p in enumerate(mesh.parts):
            for mi, v, ix in p["batches"]:
                cv._tris(cam, v[:, :3], v[:, 3:6], v[:, 6:8], ix, {"image": None, "tint": (*COLOURS[i % len(COLOURS)], 255), "double": True, "mode": 0},
                         COLOURS[i % len(COLOURS)], 1.0)
        ims.append(label(cv.image(), lab))
    legend = Image.new("RGB", (520, 520), (20, 22, 26))
    d = ImageDraw.Draw(legend)
    for i, p in enumerate(mesh.parts):
        tris = sum(len(ix) for _, _, ix in p["batches"])
        par = mesh.parts[p["parent"]]["name"] if p["parent"] >= 0 else "-"
        d.rectangle((8, 8 + i * 22, 24, 24 + i * 22), fill=COLOURS[i % len(COLOURS)])
        d.text((32, 10 + i * 22), f"{p['name']:<10} {tris:>5} tris  rides on {par:<9} pivot {np.round(p['pivot'], 3).tolist()}", fill=(230, 230, 230))
    ims.append(legend)
    sheet(ims, 5, f"mira_mirror re-split: {len(mesh.parts)} parts, {n} triangles; canonical hash {h[:16]}.. (before the split 9f152f5ca563195d..: "
                  f"{'SAME' if h.startswith('9f152f5ca563195d') else 'DIFFERENT'}); bounds {np.round(mesh.min, 4).tolist()} .. {np.round(mesh.max, 4).tolist()}",
          OUT / "parts.png")


def install_sheets(mesh):
    eye = np.array([0.08, 1.66, 1.30])
    target = CENTER + np.array([0, -0.12, 0])
    fwd = target - eye
    pitch = math.degrees(math.atan2(-fwd[1], -fwd[2]))
    feet = np.array([0.08, 0.0, 1.30])
    beats = [(0, "start: carried, cocked, the board (opaque)"), (4, "aligning, square to the wall"), (6.6, "contact (A hit 6.6)"),
             (17, "right hand to the top-right piston"), (26.9, "fixing: tr piston in, right pins (A 26.9)"),
             (44.3, "fixing: tl piston in, other pins (A 44.3)"), (57.4, "lock lever + catch shut (A 57.3)"),
             (60.5, "done: wall cut, glass in, board gone")]
    fp, tp = [], []
    for k, what in beats:
        r = install(mesh, min(k, 60))
        done = k >= 60
        if done:
            r.board = False
        for own, cam, out in ((True, mp.persp(eye, fwd, fov=72), fp),
                              (False, mp.persp(np.array([1.9, 1.95, 2.3]), CENTER + np.array([0, -0.1, 0]) - np.array([1.9, 1.95, 2.3]), fov=55), tp)):
            pose = pose_at(k, own, eye, feet, pitch)
            hands = [install_hand(mesh, r, False, min(k, 60)), install_hand(mesh, r, True, min(k, 60))]
            if own:
                arms = [eye + np.array([-0.45, -0.75, -0.2]), eye + np.array([0.45, -0.75, -0.2])]
            else:
                arms = [feet + np.array([-0.25, 1.38, -0.05]), feet + np.array([0.25, 1.38, -0.05])]
            im = draw_scene(mesh, cam, 460, pose, r, "NORMAL", False, done, hands, arms)
            out.append(label(im, f"k = {k}", what))
    sheet(fp, 4, "Black Mirror put-in, first person (own view; the hands as boxes, the arms as lines): ticks of the 60-tick hold, "
                 "Plant begun at 5; the board stands for the glass until the block is placed", OUT / "install_fp.png")
    sheet(tp, 4, "Black Mirror put-in, fixed third-person camera (the same beats)", OUT / "install_tp.png")


def eject_sheet(mesh):
    ims = []
    close = mp.persp(np.array([-0.55, 1.05, 0.75]), np.array([-0.12, 1.19, 0.12]) - np.array([-0.55, 1.05, 0.75]), fov=40)
    behind = mp.persp(np.array([0.5, 1.75, 1.6]), CENTER - np.array([0.5, 1.75, 1.6]), fov=55)
    far = mp.persp(np.array([-0.4, 1.6, -2.6]), CENTER + np.array([0, 0, -1]) - np.array([-0.4, 1.6, -2.6]), fov=50)
    pose = m4(np.eye(3), CENTER)
    for age, what in ((0, "hold 0: hand on its way"), (6, "hold 6: on the valve (EJECT_CONTACT)"), (13, "hold 13: twisting it"),
                      (18, "hold 18: quarter turn done")):
        r = eject(mesh, "NORMAL", 0, valve_by_hand(age))
        on = ease_out(phase(age, 0, C["EJECT_CONTACT"]))
        tip = valve_hand(mesh, valve_by_hand(age))
        rest = np.array([-0.05, 0.85 - CENTER[1], 0.75])
        hand = rest + (tip - rest) * on
        bottle = np.array([0.03, -0.265, 0.105]) + np.array([0, 0, 0.03])
        ims.append(label(draw_scene(mesh, close, 460, pose, r, "NORMAL", False, True, [hand, bottle], None, hand_size=0.008), f"canister, {what}",
                         "fingertip (small box) twists the valve 1/4 CCW; needle starts to fall (design)"))
    for age, glass, what in ((1.0, "EJECTING", "pressure gone +1 (Piston): needle falls, canister jolts"), (3.0, "EJECTING", "+3: pistons driving, glass pushed"),
                             (5.9, "EJECTING", f"+5.9: just before POP {int(C['POP'])}"), (6.0, "OPEN", f"+{int(C['POP'])} POP: glass out, one server tick")):
        r = eject(mesh, glass, age, 1.0)
        ims.append(label(draw_scene(mesh, close, 460, pose, r, glass, False, True), f"canister, {what}"))
    for age, glass, what in ((3.0, "EJECTING", "installer side, +3"), (6.0, "OPEN", "installer side, OPEN")):
        r = eject(mesh, glass, age, 1.0)
        ims.append(label(draw_scene(mesh, behind, 460, pose, r, glass, False, True), what, "pistons' caps sink 0.05 toward the far side"))
    for age, glass, what in ((3.0, "EJECTING", "far side, +3: dark glass pushed out 0.02"), (6.0, "OPEN", "far side, OPEN: both panes gone")):
        r = eject(mesh, glass, age, 1.0)
        ims.append(label(draw_scene(mesh, far, 460, pose, r, glass, True, True, room=False), what))
    sheet(ims, 4, f"Black Mirror canister: by hand (EJECT_HOLD {int(C['EJECT_HOLD'])}, valve twisted {C['VALVE_0']} .. {C['VALVE_1']}), then the pressure "
                  f"going and the glass thrown out POP = {int(C['POP'])} ticks later (a shot: the same, no hand)", OUT / "eject.png")


def sound_sheet():
    """the old Break position (the window's middle on the installer's face) and the new one (just outside the struck
    face), seen from above, a wall one block thick, for both kinds of facing (the installer's face on a cell's max or
    min side: where BlockPos.containing puts a point on the plane)"""
    W, H = 1400, 700
    im = Image.new("RGB", (W, H), (24, 26, 30))
    d = ImageDraw.Draw(im)
    s = 120
    for col, (name, plus) in enumerate((("back SOUTH/EAST (installer face = the cell's max side)", True),
                                        ("back NORTH/WEST (installer face = the cell's min side)", False))):
        ox, oy = 60 + col * 690, 90
        d.text((ox, oy - 60), name, fill=(240, 230, 120))
        # grid of cells: rows = depth (installer side at the bottom), cols = along the wall
        for gx in range(5):
            for gy in range(4):
                x, y = ox + gx * s, oy + gy * s
                wallrow = gy == 1
                fill = (190, 185, 172) if wallrow else (40, 44, 52)
                if wallrow and gx in (1, 2, 3):
                    fill = (70, 80, 96)          # the mirror's cut cells (their glass's full shape while it is in)
                d.rectangle((x, y, x + s, y + s), fill=fill, outline=(90, 90, 90))
        d.text((ox + 5 * s + 8, oy + 1 * s + 50), "wall\n(1 block)", fill=(200, 200, 200))
        d.text((ox + 5 * s + 8, oy + 2 * s + 40), "installer\nside", fill=(200, 200, 200))
        d.text((ox + 5 * s + 8, oy + 0 * s + 40), "far side", fill=(200, 200, 200))
        face_y = oy + 2 * s                       # the installer face (w = 0)
        far_y = oy + 1 * s                        # the far face (w = -1)
        cx = ox + 2.5 * s
        # the old point: the window's middle on w = 0; BlockPos.containing puts it in the cell below (max side) or above (min side)
        old = (cx, face_y)
        cell = "the installer-side air cell" if plus else "the mirror's own cell"
        d.ellipse((old[0] - 9, old[1] - 9, old[0] + 9, old[1] + 9), fill=(230, 70, 70))
        d.text((old[0] + 12, old[1] - 26), f"old: middle on the wall plane\n(BlockPos.containing -> {cell})", fill=(230, 120, 120))
        # the new points: a near hit and a far hit, BREAK_OUT outside the struck face
        near = (ox + 1.7 * s, face_y + (C["NEAR_SURFACE"] + C["BREAK_OUT"]) * s)
        farp = (ox + 3.3 * s, far_y - C["BREAK_OUT"] * s)
        for p, t in ((near, "new: near-side hit\n(pane face + 0.2)"), (farp, "new: far-side hit\n(wall face - 0.2)")):
            d.ellipse((p[0] - 9, p[1] - 9, p[0] + 9, p[1] + 9), fill=(80, 220, 120))
            d.text((p[0] + 12, p[1] - 10), t, fill=(140, 230, 160))
        # listeners: a striker on the far side
        lst = (ox + 3.3 * s, oy + 0.25 * s)
        d.rectangle((lst[0] - 8, lst[1] - 8, lst[0] + 8, lst[1] + 8), fill=(240, 240, 240))
        d.text((lst[0] + 12, lst[1] - 6), "far-side striker (ears)", fill=(240, 240, 240))
        # occlusion rays (Sound Physics Remastered traces source -> ears through blocks; the source's own block is skipped)
        d.line((old[0], old[1], lst[0], lst[1]), fill=(230, 70, 70), width=3)
        d.line((farp[0], farp[1], lst[0], lst[1]), fill=(80, 220, 120), width=3)
        verdict = ("old: the ray crosses a full mirror cell -> occluded (muffled)" if plus
                   else "old: the source is inside the mirror cell (skipped) -> not occluded")
        d.text((ox, oy + 4 * s + 12), verdict, fill=(230, 120, 120))
        d.text((ox, oy + 4 * s + 32), "new: the source is in the striker's air cell -> not occluded on the striker's side, either facing",
               fill=(140, 230, 160))
    d.text((60, H - 30), "A hypothesis about the installed Sound Physics Remastered 1.5.1 (block_absorption 1.0, occlusion on), from how it traces; not measured "
                         "in the game. Positions go to clients as 1/8-block integers (ClientboundSoundPacket): BREAK_OUT 0.2 keeps the point outside.",
           fill=(200, 200, 200))
    im.save(OUT / "sound_position.png")
    print("  ", OUT / "sound_position.png")


def main(argv):
    OUT.mkdir(parents=True, exist_ok=True)
    mesh = mp.Mesh(MESH)
    if not argv or "parts" in argv:
        parts_sheet(mesh)
    if not argv or "sound" in argv:
        sound_sheet()
    if not argv or "install" in argv:
        install_sheets(mesh)
    if not argv or "eject" in argv:
        eject_sheet(mesh)


if __name__ == "__main__":
    main(sys.argv[1:])
