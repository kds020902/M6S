"""The deployable shield as the mod now draws and blocks it (2026-11-16), offline: the converted mesh
(assets/m6s/meshes/shield.m6mesh) in the poses client/ShieldAnim gives it, and DeployShieldBlock's collision boxes over
it. Every number is read from the Java sources (ShieldAnim's constants and tilt track, DeployShieldBlock.BOXES,
GadgetItem.SHIELD_HOLD / SHIELD_PLANT) and the pose maths below is ShieldAnim's, line for line, so what these pictures
show is what the code does; they are not screenshots (nothing here ran the game).

    py -3.13 tools/shield_mesh_preview.py        -> out/mesh_20261116/shield_*.png

Coloured cubes: where the hands are (red the right, blue the left: SetClient.contact). The grey slab is the floor.
"""
import re
import sys
from pathlib import Path

# 2026-11-16 (shieldcrouch): superseded. The shield's set-down is no longer the rigid carry drawn here (its plates slide,
# its place is free: ShieldGeom), and the 8-way shapes below are only the old shields' (before migration). The current
# pictures are tools/shieldcrouch_preview.py's (out/shieldcrouch_20261116/). Kept for the record of the earlier sheets.
if __name__ == "__main__" and "--old" not in sys.argv:
    raise SystemExit("superseded: run py -3.13 tools/shieldcrouch_preview.py (or this one with --old for the old rigid sheets)")

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mesh_preview as mp

ROOT = Path(__file__).resolve().parent.parent
JAVA = ROOT / "src/main/java/com/portvalkyrie/m6s"
OUT = ROOT / "out/mesh_20261116"
MESH = mp.Mesh(ROOT / "src/main/resources/assets/m6s/meshes/shield.m6mesh")

_anim = (JAVA / "client/ShieldAnim.java").read_text(encoding="utf-8")
_item = (JAVA / "siege/GadgetItem.java").read_text(encoding="utf-8")
_block = (JAVA / "siege/DeployShieldBlock.java").read_text(encoding="utf-8")
HOLD = int(re.search(r"SHIELD_HOLD = (\d+)", _item).group(1))
PLANT = int(re.search(r"SHIELD_PLANT = (\d+)", _item).group(1))


def const(name):
    m = re.search(r"\b" + name + r" = (-?[\d.]+)f?[,;]", _anim)
    if m:
        return float(m.group(1))
    if re.search(r"\b" + name + r" = GadgetItem\.SHIELD_PLANT", _anim):
        return float(PLANT)
    raise SystemExit(f"ShieldAnim.{name} not found")


K = {n: const(n) for n in ("HEIGHT", "TOP_Z", "FRONT_Z", "FP_AHEAD", "FP_DROP", "FP_RAISE", "TP_AHEAD", "TP_UP", "TP_UP_LOW", "DRAW", "DRAW_FROM",
                           "SET_RAISED", "SET_GO", "SET_DOWN", "SET_AT", "POST_HOLD", "POST_RELEASE", "RELEASE_SIDE", "RELEASE_BACK",
                           "PICK_REACH0", "PICK_REACH1", "FOLD_LIFT", "FOLD_STOW0", "FOLD_STOW1")}
_t = re.search(r"SET_TILT = \{([^}]+)\}", _anim).group(1)
TILT = [K[v.strip()] if v.strip() in K else float(v.strip().rstrip("f")) for v in _t.split(",")]
_b = _block[_block.index("double[][] BOXES"):]
_b = _b[:_b.index("};")].replace("HEIGHT", re.search(r"double HEIGHT = ([\d.]+)", _block).group(1))
BOXES = [[float(v) for v in row.split(",")] for row in re.findall(r"\{([^{}]+)\}", _b)]


# ---- the Java's small maths
def ease(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


def phase(t, a, b):
    return min(1.0, max(0.0, (t - a) / (b - a)))


def track(keys, t):                      # G5.at
    if t <= keys[0]:
        return keys[1]
    for i in range(0, len(keys) - 3, 2):
        if t < keys[i + 2]:
            u = (t - keys[i]) / (keys[i + 2] - keys[i])
            return keys[i + 1] + (keys[i + 3] - keys[i + 1]) * u * u * (3 - 2 * u)
    return keys[-1]


def rot_y(deg):                          # Axis.YP.rotationDegrees
    a = np.radians(deg)
    return np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])


def rot_x(deg):
    a = np.radians(deg)
    return np.array([[1, 0, 0], [0, np.cos(a), -np.sin(a)], [0, np.sin(a), np.cos(a)]])


def quat(m):
    w = np.sqrt(max(0, 1 + m[0, 0] + m[1, 1] + m[2, 2])) / 2
    if w > 1e-6:
        return np.array([w, (m[2, 1] - m[1, 2]) / (4 * w), (m[0, 2] - m[2, 0]) / (4 * w), (m[1, 0] - m[0, 1]) / (4 * w)])
    x = np.sqrt(max(0, 1 + m[0, 0] - m[1, 1] - m[2, 2])) / 2
    y = np.sqrt(max(0, 1 - m[0, 0] + m[1, 1] - m[2, 2])) / 2
    z = np.sqrt(max(0, 1 - m[0, 0] - m[1, 1] + m[2, 2])) / 2
    return np.array([0, x, y, z])


def mat(q):
    w, x, y, z = q / np.linalg.norm(q)
    return np.array([[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)], [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                     [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]])


def slerp(a, b, t):
    qa, qb = quat(a), quat(b)
    d = float(qa @ qb)
    if d < 0:
        qb, d = -qb, -d
    if d > 0.9995:
        return mat(qa + (qb - qa) * t)
    th = np.arccos(d)
    return mat((np.sin((1 - t) * th) * qa + np.sin(t * th) * qb) / np.sin(th))


def look(yaw, pitch):
    y, p = np.radians(yaw), np.radians(pitch)
    return np.array([-np.sin(y) * np.cos(p), -np.sin(p), np.cos(y) * np.cos(p)])


# ---- ShieldAnim
def carry(eye, feet, yaw, pitch, own, crouching, drop=0.0, raise_=0.0):
    if own:
        r = rot_y(180 - yaw) @ rot_x(-pitch)
        return eye + r @ np.array([0, -(K["HEIGHT"] + K["FP_DROP"]) + K["FP_RAISE"] * raise_ - drop, -K["FP_AHEAD"] - K["TOP_Z"]]), r
    a = np.radians(yaw)
    return feet + np.array([-np.sin(a) * K["TP_AHEAD"], (K["TP_UP_LOW"] if crouching else K["TP_UP"]) - drop, np.cos(a) * K["TP_AHEAD"]]), rot_y(180 - yaw)


def set_pose(hands, stand, k):
    a = ease(phase(k, K["SET_GO"], K["SET_DOWN"]))
    start = hands[0].copy()
    start[1] += (max(hands[0][1], stand[0][1] + 0.05) - hands[0][1]) * ease(phase(k, 0, K["SET_GO"]))
    pos = start + (stand[0] - start) * a
    r = slerp(hands[1], stand[1], a)
    tilt = track(TILT, k)
    if tilt:
        tip = rot_x(-tilt)
        edge = np.array([0, 0, K["FRONT_Z"]])
        pos = pos + r @ (edge - tip @ edge)
        r = r @ tip
    return pos, r


def fold_pose(stand, hands, k):
    a = ease(phase(k, 0, K["FOLD_LIFT"]))
    return stand[0] + (hands[0] - stand[0]) * a, slerp(stand[1], hands[1], a)


def stow(k):
    return 1.1 * ease(phase(k, K["FOLD_STOW0"], K["FOLD_STOW1"]))


def model(pose):
    m = np.eye(4)
    m[:3, :3], m[:3, 3] = pose[1], pose[0]
    return m


def grip(pose, right, release=0.0):
    g = MESH.points["grip_r" if right else "grip_l"]
    return pose[0] + pose[1] @ (g + np.array([(1 if right else -1) * K["RELEASE_SIDE"] * release, -0.05 * release, K["RELEASE_BACK"] * release]))


def hands_on(cv, cam, pose, release=0.0, show=1.0):
    if show <= 0.05:
        return
    for right, col in ((True, (235, 70, 60)), (False, (70, 120, 240))):
        p = grip(pose, right, release)
        cv.boxes(cam, [[p[0] - 0.045, p[1] - 0.045, p[2] - 0.045, p[0] + 0.045, p[1] + 0.045, p[2] + 0.045]], col, alpha=0.9)


def floor(cv, cam, c, half=2.5, y=0.0):
    cv.boxes(cam, [[c[0] - half, y - 0.05, c[2] - half, c[0] + half, y, c[2] + half]], (120, 122, 126), alpha=1.0)


def body(cv, cam, feet, yaw, crouching):
    h = 1.5 if crouching else 1.8
    m = np.eye(4)
    m[:3, :3], m[:3, 3] = rot_y(-yaw), feet
    cv.boxes(cam, [[-0.3, 0, -0.15, 0.3, h - 0.5, 0.15], [-0.25, h - 0.5, -0.25, 0.25, h, 0.25]], (196, 160, 120), model=m, alpha=1.0)


# ---- DeployShieldBlock's shapes (px in the cell), as its static block builds them
def shape(turn, diagonal, floor_px=0):
    c, s = np.cos(np.radians(turn)), np.sin(np.radians(turn))
    out = []
    if not diagonal:
        c, s = round(c), round(s)
        for b in BOXES:
            for side in (-1, 1):
                y0, y1 = max(b[4] - floor_px, 0), min(b[5] - floor_px, 16)
                if y1 <= y0:
                    continue
                lx0, lx1 = side * b[0], side * b[1]
                ax, az, bx, bz = lx0 * c + b[2] * s, -lx0 * s + b[2] * c, lx1 * c + b[3] * s, -lx1 * s + b[3] * c
                out.append([8 + min(ax, bx), y0, 8 + min(az, bz), 8 + max(ax, bx), y1, 8 + max(az, bz)])
        return out
    for b in BOXES:
        y0, y1 = max(b[4] - floor_px, 0), min(b[5] - floor_px, 16)
        if y1 <= y0:
            continue
        for iz in range(16):
            run = -1
            for ix in range(17):
                inside = False
                if ix < 16:
                    wx, wz = ix + 0.5 - 8, iz + 0.5 - 8
                    lx, lz = wx * c - wz * s, wx * s + wz * c
                    inside = b[0] <= abs(lx) < b[1] and b[2] <= lz < b[3]
                if inside and run < 0:
                    run = ix
                elif not inside and run >= 0:
                    out.append([run, y0, iz, ix, y1, iz + 1])
                    run = -1
    return out


def whole_shape(turn, diagonal):
    """both cells' boxes in blocks, the lower cell at 0 0 0"""
    lo = [[v / 16 for v in b] for b in shape(turn, diagonal, 0)]
    up = [[b[0] / 16, b[1] / 16 + 1, b[2] / 16, b[3] / 16, b[4] / 16 + 1, b[5] / 16] for b in shape(turn, diagonal, 16)]
    return lo + up


def collision_sheet():
    ims, labs = [], []
    for name, turn, diag in (("square to the grid (facing south: the owner at north, -z)", 180, False), ("diagonal (south + 45)", 135, True)):
        stand = (np.array([0.5, 0, 0.5]), rot_y(turn))
        boxes = whole_shape(turn, diag)
        for lab, cam in (("from above", mp.ortho((0, -1, 0), (0, 0, -1), (0.5, 0.6, 0.5), 0.85)),
                         ("from the front (the enemy's side)", mp.ortho(-(rot_y(turn) @ np.array([0, 0, -1.0])), (0, 1, 0), (0.5, 0.66, 0.5), 0.85)),
                         ("from its right end", mp.ortho(-(rot_y(turn) @ np.array([1.0, 0, 0])), (0, 1, 0), (0.5, 0.66, 0.5), 0.85))):
            for with_boxes in (False, True):
                cv = mp.Canvas(430, 430)
                cv.boxes(cam, [[0, -0.02, 0, 1, 0, 1]], (90, 92, 96), alpha=1.0)        # the cell's floor
                cv.draw(MESH, cam, model(stand))
                if with_boxes:
                    cv.boxes(cam, boxes, (255, 70, 70), alpha=0.5)
                ims.append(cv.image())
                labs.append(f"{name}: {lab}" + (" + collision" if with_boxes else ""))
    xs = [b for b in BOXES]
    title = (f"deploy_shield: the mesh and DeployShieldBlock's shape (red). Columns px from the cell's middle {{x0 x1 z0 z1 y0 y1}}: "
             + " ".join("{" + " ".join(f"{v:g}" for v in b) + "}" for b in xs))
    mp.tile(ims, labs, 4, title).save(OUT / "shield_collision.png")
    print("  ", OUT / "shield_collision.png")


def carry_sheet():
    ims, labs = [], []
    feet = np.array([0.5, 0, 0.5])
    for pitch, crouch in ((0, False), (20, False), (40, False)):
        eye = feet + np.array([0, 1.27 if crouch else 1.62, 0])
        pose = carry(eye, feet, 0, pitch, True, crouch)
        cam = mp.persp(eye, look(0, pitch), fov=70)
        cv = mp.Canvas(640, 400)
        floor(cv, cam, feet + np.array([0, 0, 2]))
        # the ghost where it would go: the floor cell the look meets (as SetClient.ghost), when it is in reach
        if pitch > 5:
            d = eye[1] / np.tan(np.radians(pitch))
            if d < 4.5:
                spot = np.array([np.floor(feet[0]) + 0.5, 0, np.floor(feet[2] + d) + 0.5])
                cv.draw(MESH, cam, model((spot, rot_y(180))), alpha=0.35)
        cv.draw(MESH, cam, model(pose))
        hands_on(cv, cam, pose)
        ims.append(cv.image())
        labs.append(f"own view, carried, looking {pitch} deg down" + (" (the ghost: where it would stand)" if pitch > 5 else ""))
    side = mp.ortho((-1, -0.12, 0.25), (0, 1, 0), (0.5, 0.9, 0.9), 1.35)
    for crouch in (False, True):
        pose = carry(feet + np.array([0, 1.62, 0]), feet, 0, 0, False, crouch)
        cv = mp.Canvas(640, 400)
        floor(cv, side, feet)
        body(cv, side, feet, 0, crouch)
        cv.draw(MESH, side, model(pose))
        hands_on(cv, side, pose)
        ims.append(cv.image())
        labs.append("as others see it, carried" + (" crouching" if crouch else " standing") + " (the box: the carrier)")
    behind = mp.ortho((0.35, -0.3, 1), (0, 1, 0), (0.5, 0.9, 0.9), 1.35)
    pose = carry(feet + np.array([0, 1.62, 0]), feet, 0, 0, False, False)
    cv = mp.Canvas(640, 400)
    floor(cv, behind, feet)
    body(cv, behind, feet, 0, False)
    cv.draw(MESH, behind, model(pose))
    hands_on(cv, behind, pose)
    ims.append(cv.image())
    labs.append("as others see it, from behind the carrier: red = right hand's grip")
    mp.tile(ims, labs, 3, "deployable shield in the hands (ShieldAnim.carry): the same mesh, the same size as it stands").save(OUT / "shield_carry.png")
    print("  ", OUT / "shield_carry.png")


def set_sheet():
    feet = np.array([0.5, 0, 0.5])
    spot = np.array([0.5, 0, 2.5])                     # two cells in front
    stand = (spot, rot_y(180))
    ticks = [0, 3, 7, 10.5, PLANT, 15.5, 17, HOLD + 2, HOLD + 5.5, HOLD + 7.5]
    fp, sv = [], []
    side = mp.ortho((-1, -0.1, 0.0), (0, 1, 0), (0.5, 0.85, 1.5), 1.7)
    for k in ticks:
        crouch = ease(phase(k, 0, 4))                 # ShieldClient bends the installer over for the hold
        eye = feet + np.array([0, 1.62 - 0.35 * crouch, 0])
        pitch = np.degrees(np.arctan2(eye[1] - 0.3, spot[2] - feet[2]))
        if k >= K["SET_AT"]:
            pose = stand
        else:
            pose = set_pose(carry(eye, feet, 0, pitch, True, crouch > 0.5, 0, ease(phase(k, 0, K["SET_RAISED"]))), stand, k)
        rel = ease(phase(k - HOLD, K["POST_HOLD"], K["POST_HOLD"] + K["POST_RELEASE"]))
        cam = mp.persp(eye, look(0, pitch), fov=70)
        cv = mp.Canvas(480, 300)
        floor(cv, cam, spot)
        cv.draw(MESH, cam, model(pose))
        hands_on(cv, cam, pose, rel, 1 - rel)
        fp.append(cv.image())
        cv = mp.Canvas(480, 300)
        floor(cv, side, spot)
        body(cv, side, feet, 0, crouch > 0.5)
        cv.draw(MESH, side, model(pose))
        hands_on(cv, side, pose, rel, 1 - rel)
        sv.append(cv.image())
    lab = lambda k: (f"tick {k:g}" if k <= HOLD else f"tick {HOLD} + {k - HOLD:g}") + \
        (" (Plant: base on the floor)" if k == PLANT else " (upright; the block at 18)" if k == 17 else " hands letting go" if k > HOLD + 3 else "")
    mp.tile(fp + sv, [lab(k) + " own view" for k in ticks] + [lab(k) + " from the side" for k in ticks], 5,
            f"deployable shield set-down (ShieldAnim.set), {HOLD} ticks held + the hands letting go. Tilt track {TILT}").save(OUT / "shield_set.png")
    print("  ", OUT / "shield_set.png")
    # numbers: the lowest point of the mesh at each tick (it must never be under the floor)
    pts = np.vstack([v[:, :3] for p in MESH.parts for _, v, _ in p["batches"]])
    worst = 0
    for k in np.arange(0, HOLD + 0.01, 0.25):
        crouch = ease(phase(k, 0, 4))
        eye = feet + np.array([0, 1.62 - 0.35 * crouch, 0])
        pitch = np.degrees(np.arctan2(eye[1] - 0.3, spot[2] - feet[2]))
        pose = stand if k >= K["SET_AT"] else set_pose(carry(eye, feet, 0, pitch, True, crouch > 0.5, 0, ease(phase(k, 0, K["SET_RAISED"]))), stand, k)
        low = float((pts @ pose[1].T + pose[0])[:, 1].min())
        worst = min(worst, low)
        if abs(k - PLANT) < 1e-6:
            print(f"   tick {PLANT}: lowest point of the mesh {low:+.4f} (its base on the floor)")
    print(f"   lowest point over the whole set-down: {worst:+.4f} blocks (the mesh's own base is at -0.0018)")


def pick_sheet():
    feet = np.array([0.5, 0, 0.5])
    spot = np.array([0.5, 0, 1.5])
    stand = (spot, rot_y(180))
    side = mp.ortho((-1, -0.1, 0.0), (0, 1, 0), (0.5, 0.85, 1.0), 1.5)
    ims, labs = [], []
    for k in (0, 5, 8, 19):
        reach = ease(phase(k, K["PICK_REACH0"], K["PICK_REACH1"]))
        cv = mp.Canvas(440, 330)
        floor(cv, side, spot)
        body(cv, side, feet, 0, True)
        cv.draw(MESH, side, model(stand))
        hands_on(cv, side, stand, 0, reach)
        ims.append(cv.image())
        labs.append(f"hold tick {k}: hands {'on the grips' if reach >= 1 else 'reaching' if reach > 0.05 else 'not yet out'}; it stands (a block)")
    for k in (0, 3, 6, 8.5, 10.5):
        hands = carry(feet + np.array([0, 1.27, 0]), feet, 0, 0, False, True, stow(k))
        pose = fold_pose(stand, hands, k)
        cv = mp.Canvas(440, 330)
        floor(cv, side, spot)
        body(cv, side, feet, 0, True)
        cv.draw(MESH, side, model(pose))
        hands_on(cv, side, pose, 0, 1 - ease(phase(k, 10, 12)))
        ims.append(cv.image())
        labs.append(f"taken (PickUp) + {k:g}: " + ("off the floor into the hands" if k <= 6 else "down out of view"))
    mp.tile(ims, labs, 5, "deployable shield pick-up: a PROPOSAL (the clip has none). 20 ticks held, then the unit comes up (ShieldAnim.fold)").save(OUT / "shield_pick.png")
    print("  ", OUT / "shield_pick.png")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    which = sys.argv[1:] or ["collision", "carry", "set", "pick"]
    for w in which:
        {"collision": collision_sheet, "carry": carry_sheet, "set": set_sheet, "pick": pick_sheet}[w]()
