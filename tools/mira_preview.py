"""Mira's Black Mirror as the mod draws it (2026-11-16), offline (the in-hand and putting-in poses; the free placement, the
glass states and the far side's finish are tools/mirafix_preview.py's): the shipped mesh (assets/m6s/meshes/mira_mirror.m6mesh),
the block's own models (models/block/black_mirror_*.json, as boxes in a flat colour) and the crack sheet, in the poses
client/MirrorAnim gives and under client/MirrorRenderer's one-way rule. Every number is read from the Java sources
(MirrorAnim's and BlackMirror's constants, MirrorMesh.PANE_Z) and the maths below is theirs, line for line. They are
not screenshots: nothing here ran the game.

    py -3.13 tools/mira_preview.py            -> out/mira_20261116/*.png

The scene: a wall one block thick across the picture, the mirror's installer on its near (north) side at yaw 0, so the
mirror's back faces north. Blue figure: someone on the installer's side. Red figure: someone on the far side.
Coloured cubes: where the hands are (red the right, blue the left: MirrorClient.contact).
"""
import json
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mesh_preview as mp
import shield_mesh_preview as sp          # its small maths (the Java's ease, phase, rotations, slerp)

ROOT = Path(__file__).resolve().parent.parent
JAVA = ROOT / "src/main/java/com/portvalkyrie/m6s"
RES = ROOT / "src/main/resources/assets/m6s"
OUT = ROOT / "out/mira_20261116"
MESH = mp.Mesh(RES / "meshes/mira_mirror.m6mesh")
# the glass is drawn with its own materials since 2026-11-16 (client/MirrorMesh): the whole and the cracked pane
GLASS = np.asarray(Image.open(RES / "textures/mesh/mira_glass.png").convert("RGBA"), np.float64) / 255.0
CRACK = np.asarray(Image.open(RES / "textures/mesh/mira_glass_cracked.png").convert("RGBA"), np.float64) / 255.0
ease, phase, rot_y, rot_x, slerp, look = sp.ease, sp.phase, sp.rot_y, sp.rot_x, sp.slerp, sp.look

_anim = (JAVA / "client/MirrorAnim.java").read_text(encoding="utf-8")
_mir = (JAVA / "siege/BlackMirror.java").read_text(encoding="utf-8")
_mesh = (JAVA / "client/MirrorMesh.java").read_text(encoding="utf-8")


def const(src, name):
    m = re.search(r"\b" + name + r" = (-?[\d.]+)f?[,;]", src)
    if not m:
        raise SystemExit(f"{name} not found")
    return float(m.group(1))


B = {n: const(_mir, n) for n in ("HOLD", "CUE", "CONTACT", "PRESS_A", "PRESS_B", "LOCK", "HALF_W", "HALF_H")}
K = {n: const(_anim, n) for n in ("FP_AHEAD", "FP_DOWN", "TP_AHEAD", "TP_UP", "TP_UP_LOW", "DRAW", "DRAW_FROM", "SET_GO", "STANDOFF", "POST_HOLD",
                                  "POST_RELEASE", "RELEASE_SIDE", "RELEASE_BACK", "RETURN", "GHOST_ALPHA")}
K["SET_NEAR"], K["SET_ON"] = B["CUE"], B["CONTACT"]
PANE_Z = const(_mesh, "PANE_Z")
SKIN = const(_mesh, "SKIN")
EYE = 1.62

# ---- the scene: the wall's cells are z 2..3; the mirror's two are x 0..2, y 1..2 (LEFT the east one: x 1..2)
WALL_Z, ROW = 2.0, 1.0
SEAM = np.array([1.0, ROW + 0.5, WALL_Z])
BACK = np.array([0.0, 0.0, -1.0])                      # north
WALL_ROT = rot_y(-180.0)                               # Axis.YP.rotationDegrees(-back.toYRot()), north's yRot is 180
FEET = np.array([1.0, 0.0, 0.75])
COL = {"drywall_white": ((226, 222, 210), (206, 202, 190)), "steel": ((118, 124, 132), (96, 102, 110))}


def sub(mesh, keep):
    """the mesh with only the parts named in `keep` (MeshRenderer's hide bits)"""
    m = object.__new__(mp.Mesh)
    m.__dict__.update(mesh.__dict__)
    m.parts = [p for p in mesh.parts if p["name"] in keep]
    return m


BODY, PANE = sub(MESH, {"body"}), sub(MESH, {"pane"})


def model(pose):
    m = np.eye(4)
    m[:3, :3], m[:3, 3] = pose[1], pose[0]
    return m


# ---- MirrorAnim (a pose: (place, 3 x 3 turn))
def carry(eye, feet, yaw, pitch, own, crouching, drop=0.0):
    if own:
        r = rot_y(180 - yaw) @ rot_x(-pitch)
        return eye + r @ np.array([0, -K["FP_DOWN"] - drop, -K["FP_AHEAD"]]), r
    a = np.radians(yaw)
    return feet + np.array([-np.sin(a) * K["TP_AHEAD"], (K["TP_UP_LOW"] if crouching else K["TP_UP"]) - drop, np.cos(a) * K["TP_AHEAD"]]), rot_y(180 - yaw)


def wall_pose():
    return SEAM.copy(), WALL_ROT


def set_pose(hands, wall, k):
    if k >= K["SET_ON"]:
        return wall
    off = K["STANDOFF"] * (1 - ease(phase(k, K["SET_NEAR"], K["SET_ON"])))
    a = ease(phase(k, K["SET_GO"], K["SET_NEAR"]))
    target = wall[0] + BACK * off
    return hands[0] + (target - hands[0]) * a, slerp(hands[1], wall[1], a)


def released(after):
    return ease(phase(after, K["POST_HOLD"], K["POST_HOLD"] + K["POST_RELEASE"]))


def contact(pose, right, release=0.0):
    g = MESH.points["grip_r" if right else "grip_l"]
    return pose[0] + pose[1] @ (g + np.array([(1 if right else -1) * K["RELEASE_SIDE"] * release, 0, K["RELEASE_BACK"] * release]))


def hands(cv, cam, pose, release=0.0, show=1.0):
    if show <= 0.05:
        return
    for right, col in ((True, (235, 70, 60)), (False, (70, 120, 240))):
        p = contact(pose, right, release)
        s = 0.04
        cv.boxes(cam, [[p[0] - s, p[1] - s, p[2] - s, p[0] + s, p[1] + s, p[2] + s]], col, alpha=0.9)


# ---- MirrorMesh.draw / MirrorRenderer: the panes only for a camera in front of their plane, or cracked
def cam_pos(cam):
    return cam["centre"] if cam["kind"] == "persp" else cam["centre"] - cam["fwd"] * 50


def draw_mirror(cv, cam, pose, broken=False, alpha=1.0):
    m = model(pose)
    if alpha < 1:
        cv.draw(MESH, cam, m, alpha=alpha)
        return "ghost"
    local = pose[1].T @ (cam_pos(cam) - pose[0])
    front = local[2] < PANE_Z
    cv.draw(BODY, cam, m)                                # (the source's brown slabs, PANE, are never drawn: MirrorMesh)
    if front or broken:
        cracks(cv, cam, m, CRACK if broken else GLASS, both=broken)
    return "front: panes drawn" if front else ("behind, cracked: panes drawn" if broken else "behind: panes NOT drawn")


def cracks(cv, cam, m, image=None, both=True):
    """MirrorMesh.panes: the glass over the three slabs, one picture across the window (front face; both when cracked)"""
    hw, hh = B["HALF_W"], B["HALF_H"]
    mat = {"image": CRACK if image is None else image, "tint": (255, 255, 255, 255), "double": True, "mode": 0}
    for a, b in (("pane_c_a", "pane_c_b"), ("pane_l_a", "pane_l_b"), ("pane_r_a", "pane_r_b")):
        pa, pb = MESH.points[a], MESH.points[b]
        x0, x1, y0, y1 = min(pa[0], pb[0]), max(pa[0], pb[0]), min(pa[1], pb[1]), max(pa[1], pb[1])
        z0, z1 = min(pa[2], pb[2]) - SKIN, max(pa[2], pb[2]) + SKIN
        u0, u1, v0, v1 = (x0 + hw) / (2 * hw), (x1 + hw) / (2 * hw), (hh - y1) / (2 * hh), (hh - y0) / (2 * hh)
        for z, nz in (((z1, 1.0), (z0, -1.0)) if both else ((z0, -1.0),)):
            pos = np.array([[x0, y0, z], [x1, y0, z], [x1, y1, z], [x0, y1, z]]) @ m[:3, :3].T + m[:3, 3]
            nrm = np.tile(np.array([0, 0, nz]) @ m[:3, :3].T, (4, 1))
            uv = np.array([[u0, v1], [u1, v1], [u1, v0], [u0, v0]])
            cv._tris(cam, pos, nrm, uv, np.array([[0, 1, 2], [0, 2, 3]]), mat, None, 1.0)


# ---- the wall: full cells as boxes, the mirror's two cells as their block models' elements (read from the shipped JSON)
def block_boxes(wall, side, cell):
    """the wall left round the window in one of the two cells of a mirror on their seam (client/MirrorRenderer cuts it;
    tools/mirafix_preview.py draws it textured): as boxes, the window HALF_W x HALF_H about the seam"""
    w, lo, hi = B["HALF_W"], 0.5 - B["HALF_H"], 0.5 + B["HALF_H"]
    x0, x1 = (0, w) if side == "left" else (1 - w, 1)
    px0, px1 = (w, 1) if side == "left" else (0, 1 - w)
    els = [((px0, 0, 0), (px1, 1, 1)), ((x0, hi, 0), (x1, 1, 1)), ((x0, 0, 0), (x1, lo, 1))]
    return [[cell[0] + f[0], cell[1] + f[1], cell[2] + f[2], cell[0] + t[0], cell[1] + t[1], cell[2] + t[2]] for f, t in els]


def draw_wall(cv, cam, wall="drywall_white", mirror=True, span=(-2, 4), rows=(0, 3)):
    full, own = COL[wall]
    cells = []
    for x in range(span[0], span[1]):
        for y in range(rows[0], rows[1]):
            if mirror and y == int(ROW) and x in (0, 1):
                continue
            cells.append([x, y, WALL_Z, x + 1, y + 1, WALL_Z + 1])
    cv.boxes(cam, cells, full, alpha=1.0)
    if mirror:
        cv.boxes(cam, block_boxes(wall, "left", (1, ROW, WALL_Z)) + block_boxes(wall, "right", (0, ROW, WALL_Z)), own, alpha=1.0)


def floor(cv, cam):
    cv.boxes(cam, [[-3, -0.05, -1.5, 5, 0, 6.5]], (120, 122, 126), alpha=1.0)


def figure(cv, cam, feet, colour, yaw=0.0):
    m = np.eye(4)
    m[:3, :3], m[:3, 3] = rot_y(-yaw), feet
    cv.boxes(cam, [[-0.3, 0, -0.15, 0.3, 1.3, 0.15], [-0.25, 1.3, -0.25, 0.25, 1.8, 0.25]], colour, model=m, alpha=1.0)


NEAR_FIG, FAR_FIG = np.array([1.5, 0, 0.9]), np.array([0.2, 0, 5.0])


def scene(cam, wall="drywall_white", broken=False, w=760, h=470, placed=True):
    cv = mp.Canvas(w, h)
    floor(cv, cam)
    draw_wall(cv, cam, wall, mirror=placed)
    # each camera gets the figure on the OTHER side of the wall from it: the one it would see through a plain hole
    if cam["centre"][2] > WALL_Z + 0.5:
        figure(cv, cam, NEAR_FIG, (70, 120, 240))
    else:
        figure(cv, cam, FAR_FIG, (235, 70, 60), 180)
    note = draw_mirror(cv, cam, wall_pose(), broken) if placed else ""
    return cv, note


def eye_cam(eye, at, fov=70):
    d = np.asarray(at, float) - np.asarray(eye, float)
    return mp.persp(np.asarray(eye, float), d / np.linalg.norm(d), fov=fov)


# the lines of sight: from the back camera through the window to the red figure, from the front one through it to the blue
BACK_CAM = eye_cam((1.7, EYE, 0.3), (1.0, 1.5, 2.0))
FRONT_CAM = eye_cam((0.4, EYE, 4.3), (1.0, 1.5, 3.0))
BACK_SIDE = eye_cam((-0.8, EYE, 0.9), (1.0, 1.5, 2.0))
FRONT_SIDE = eye_cam((3.0, EYE, 4.2), (1.0, 1.5, 3.0))
FRONT_LOW = eye_cam((2.5, 1.15, 3.7), (0.9, 1.5, 2.6))


def views_sheet():
    ims, labs = [], []
    for name, cam in (("BACK (the installer's side), square on", BACK_CAM), ("BACK, from the side", BACK_SIDE),
                      ("FRONT (the far side), square on", FRONT_CAM), ("FRONT, from the side", FRONT_SIDE), ("FRONT, close, from below and beside (any gap round the panes?)", FRONT_LOW)):
        cv, note = scene(cam)
        ims.append(cv.image())
        labs.append(f"{name}  [{note}]")
    cv = mp.Canvas(760, 470)
    c = np.array([1.0, 1.5, 2.5])
    cam = mp.ortho((0, -1, 0), (0, 0, 1), c, 1.3)
    draw_wall(cv, cam, span=(-1, 3), rows=(1, 2))
    draw_mirror(cv, cam, wall_pose())
    ims.append(cv.image())
    labs.append("from above, the mirror's row of the wall alone: the posts at the two ends, the frame on the near (lower) face, the pins in the wall")
    mp.tile(ims, labs, 2, "Black Mirror in a breakable wall, whole. Blue: someone on the installer's side. Red: someone on the far side. "
                          "Each picture has only the figure on the other side of the wall from its camera, on its line of sight through the window: "
                          "from the back the red one is seen through it, from the front the blue one is not.").save(OUT / "views.png")
    print("  ", OUT / "views.png")
    scene(BACK_CAM, w=1100, h=680)[0].image().save(OUT / "back.png")
    scene(FRONT_CAM, w=1100, h=680)[0].image().save(OUT / "front.png")
    print("  ", OUT / "back.png", OUT / "front.png")


def cracked_sheet():
    ims, labs = [], []
    for name, cam in (("BACK, cracked", BACK_CAM), ("FRONT, cracked", FRONT_CAM), ("BACK, cracked, from the side", BACK_SIDE), ("FRONT, cracked, from the side", FRONT_SIDE)):
        cv, note = scene(cam, broken=True)
        ims.append(cv.image())
        labs.append(f"{name}  [{note}]")
    mp.tile(ims, labs, 2, "cracked (BROKEN): the panes drawn from both sides with the crack sheet over both faces; neither figure is seen through it").save(OUT / "cracked.png")
    print("  ", OUT / "cracked.png")


def steel_sheet():
    ims, labs = [], []
    for name, cam, broken in (("BACK", BACK_CAM, False), ("FRONT", FRONT_CAM, False), ("BACK, from the side", BACK_SIDE, False), ("FRONT, cracked", FRONT_CAM, True)):
        cv, note = scene(cam, wall="steel", broken=broken)
        ims.append(cv.image())
        labs.append(f"reinforced wall: {name}  [{note}]")
    mp.tile(ims, labs, 2, "in a reinforced wall (the wall in a flat steel colour here; in game the block's model has the steel's textures)").save(OUT / "reinforced.png")
    print("  ", OUT / "reinforced.png")


SIDE = mp.ortho((-1, -0.2, 0.15), (0, 1, 0), (1.0, 1.1, 1.5), 1.45)


def own(pitch=0.0):
    eye = FEET + np.array([0, EYE, 0])
    return eye, mp.persp(eye, look(0, pitch), fov=70)


def held_sheet():
    ims, labs = [], []
    for pitch in (0, 12):
        eye, cam = own(pitch)
        cv = mp.Canvas(760, 470)
        floor(cv, cam)
        draw_wall(cv, cam, mirror=False)
        pose = carry(eye, FEET, 0, pitch, True, False)
        if pitch == 0:                                   # MirrorClient.ghost: on the wall, and the panes on its far face
            draw_mirror(cv, cam, wall_pose(), alpha=K["GHOST_ALPHA"])
        note = draw_mirror(cv, cam, pose)
        hands(cv, cam, pose)
        ims.append(cv.image())
        labs.append(f"own view, looking {pitch} deg down" + (" (+ the ghost on the wall)" if pitch == 0 else "") + f"  [{note}]")
    for crouch in (False, True):
        cv = mp.Canvas(760, 470)
        floor(cv, SIDE)
        draw_wall(cv, SIDE, mirror=False)
        figure(cv, SIDE, FEET, (196, 160, 120))
        pose = carry(FEET + np.array([0, EYE, 0]), FEET, 0, 0, False, crouch)
        note = draw_mirror(cv, SIDE, pose)
        hands(cv, SIDE, pose)
        ims.append(cv.image())
        labs.append("as others see it, " + ("crouching" if crouch else "standing") + f"  [{note}]")
    # the ghost's two halves, from the far side: the panes alone on the far face (the window's front)
    cv = mp.Canvas(760, 470)
    floor(cv, FRONT_SIDE)
    draw_wall(cv, FRONT_SIDE, mirror=False)
    g = wall_pose()
    cv.draw(PANE, FRONT_SIDE, model((g[0] + g[1] @ np.array([0, 0, -1.0 - PANE_Z - 0.012]), g[1])), alpha=K["GHOST_ALPHA"])
    ims.append(cv.image())
    labs.append("the placement ghost on the FAR face: the panes alone, where the window's front will be")
    front_cam = mp.ortho((0, 0, 1), (0, 1, 0), (1.0, 1.5, 0.5), 1.05)
    cv = mp.Canvas(760, 470)
    pose = (np.array([1.0, 1.5, 0.5]), rot_y(180))
    cv.draw(MESH, front_cam, model(pose))
    hands(cv, front_cam, pose)
    ims.append(cv.image())
    labs.append("its back, as the carrier has it: the canister low, a hand on each end handle")
    mp.tile(ims, labs, 2, "in the hands (MirrorAnim.carry): the original mesh at its own size, 1.594 x 0.747; red = right hand, blue = left").save(OUT / "held.png")
    print("  ", OUT / "held.png")


def set_sheet():
    hold = int(B["HOLD"])
    ticks = [0, 3, 5, 6, 7, int(B["PRESS_A"]), int(B["LOCK"]), hold, hold + 4, hold + 8]
    ims, labs = [], []
    for own_view in (False, True):
        for k in ticks:
            done = k >= hold
            eye, cam = own(8) if own_view else (FEET + np.array([0, EYE, 0]), SIDE)
            cv = mp.Canvas(520, 360)
            floor(cv, cam)
            draw_wall(cv, cam, mirror=done)              # at HOLD the server makes the two cells the mirror's
            if not own_view:
                figure(cv, cam, FEET, (196, 160, 120))
            figure(cv, cam, FAR_FIG, (235, 70, 60), 180)
            hands_pose = carry(eye, FEET, 0, 8 if own_view else 0, own_view, False)
            pose = set_pose(hands_pose, wall_pose(), min(k, hold))
            note = draw_mirror(cv, cam, pose)
            rel = released(k - hold) if done else 0.0
            hands(cv, cam, pose, rel, 1 - rel)
            ims.append(cv.image())
            what = {0: "held as carried", 3: "up and over to the wall", 5: "square to it, 0.22 off: the Plant clip begins", 6: "pushed straight in",
                    7: "the frame's contact plane on the wall", int(B["PRESS_A"]): "held on (the clip's 2nd hit)", int(B["LOCK"]): "held on (the clip's last hit)",
                    hold: "the server opens the wall: the block draws it now", hold + 4: "the hands let go", hold + 8: "done"}[k]
            labs.append(f"{'own view' if own_view else 'side'} tick {k}: {what}")
    mp.tile(ims, labs, 5, f"put into a wall, {hold} ticks (MirrorAnim.set). One rigid mesh, never scaled; the wall's two cells stay wall until tick {hold}. "
                          "Red figure: someone on the far side.").save(OUT / "set.png")
    print("  ", OUT / "set.png")
    for name, k in (("set_start", 0), ("set_middle", 6), ("set_done", hold)):
        cv = mp.Canvas(900, 600)
        floor(cv, SIDE)
        draw_wall(cv, SIDE, mirror=k >= hold)
        figure(cv, SIDE, FEET, (196, 160, 120))
        pose = set_pose(carry(FEET + np.array([0, EYE, 0]), FEET, 0, 0, False, False), wall_pose(), k)
        draw_mirror(cv, SIDE, pose)
        hands(cv, SIDE, pose)
        cv.image().save(OUT / f"{name}.png")
    print("  ", OUT / "set_start.png", "set_middle.png", "set_done.png")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    which = sys.argv[1:] or ["views", "cracked", "steel", "held", "set"]
    for w in which:
        {"views": views_sheet, "cracked": cracked_sheet, "steel": steel_sheet, "held": held_sheet, "set": set_sheet}[w]()
