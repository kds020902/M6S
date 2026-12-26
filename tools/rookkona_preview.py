"""Rook's armour pack and the Kona station as the mod draws them (2026-11-16), offline: the shipped meshes
(assets/m6s/meshes/rook_armor_pack.m6mesh, kona_station.m6mesh) in the poses client/KitAnim gives them. Every number is
read from the Java sources (KitAnim's constants, GadgetItem's and ArmorPlates' ticks) and the pose maths below is
KitAnim's and KitClient.contact's, line for line. They are not screenshots: nothing here ran the game.

    py -3.13 tools/rookkona_preview.py            -> out/rookkona_20261116/*.png
    py -3.13 tools/rookkona_preview.py icons      -> the two 16 px inventory icons (textures/item/), drawn from the meshes

Coloured cubes: where the hands are (red the right, blue the left: KitClient.contact), shown as far as the hands are on
it. The tan boxes are the player; the grey slab is the floor.
"""
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mesh_preview as mp
import shield_mesh_preview as sp          # its small maths (the Java's ease, phase, rotations, slerp) and its floor / body boxes

ROOT = Path(__file__).resolve().parent.parent
JAVA = ROOT / "src/main/java/com/portvalkyrie/m6s"
RES = ROOT / "src/main/resources/assets/m6s"
OUT = ROOT / "out/rookkona_20261116"
PACK = mp.Mesh(RES / "meshes/rook_armor_pack.m6mesh")
KONA = mp.Mesh(RES / "meshes/kona_station.m6mesh")
ease, phase, rot_y, rot_x, slerp, look = sp.ease, sp.phase, sp.rot_y, sp.rot_x, sp.slerp, sp.look

_anim = (JAVA / "client/KitAnim.java").read_text(encoding="utf-8")
_item = (JAVA / "siege/GadgetItem.java").read_text(encoding="utf-8")
_plates = (JAVA / "siege/ArmorPlates.java").read_text(encoding="utf-8")
_kona = (JAVA / "siege/KonaEntity.java").read_text(encoding="utf-8")


def const(src, name):
    m = re.search(r"\b" + name + r" = (-?[\d.]+)f?[,;]", src)
    if not m:
        raise SystemExit(f"{name} not found")
    return float(m.group(1))


K = {n: const(_anim, n) for n in (
    "PACK_FP_AHEAD", "PACK_FP_DOWN", "PACK_TP_AHEAD", "PACK_TP_UP", "PACK_TP_UP_LOW", "KONA_FP_AHEAD", "KONA_FP_DOWN", "KONA_TP_AHEAD", "KONA_TP_UP",
    "KONA_TP_UP_LOW", "DRAW", "DRAW_FROM", "SET_GO", "LID_OPEN", "PACK_REACH0", "PACK_REACH1", "PACK_OFF0", "PACK_OFF1", "KONA_OFF0", "KONA_OFF1",
    "RELEASE_SIDE", "RETURN", "TAKE_IN0", "TAKE_IN1", "TAKE_LIFT0", "TAKE_LIFT1", "TAKE_LEFT0", "TAKE_LEFT1", "TAKE_CHEST0", "TAKE_CHEST1",
    "TAKE_PRESS0", "TAKE_PRESS1", "TAKE_OFF0", "TAKE_OFF1", "TAKE_LIFT", "PLATE_HANDS", "CHEST_TP_AHEAD", "CHEST_TP_UP", "CHEST_TP_UP_LOW",
    "CHEST_TP_IN", "CHEST_FP_AHEAD", "CHEST_FP_DOWN", "CHEST_FP_OUT", "PICK_REACH0", "PICK_REACH1", "LIFT", "STOW0", "STOW1", "STOW_DROP")}
G = {n: const(_item, n) for n in ("PACK_HOLD", "PACK_CUE", "PACK_DOWN", "PACK_LID0", "PACK_LID1", "KONA_HOLD", "KONA_DOWN")}
A = {n: const(_plates, n) for n in ("TAKE", "ENTRY", "INTERACT", "EXIT", "PLATES")}
ARM = const(_kona, "ARM")
EYE = 1.62


# ---- KitAnim (a pose: (place, 3 x 3 turn))
def carry(kona, eye, feet, yaw, pitch, own, crouching, drop=0.0):
    p = "KONA" if kona else "PACK"
    if own:
        r = rot_y(180 - yaw) @ rot_x(-pitch)
        return eye + r @ np.array([0, -K[p + "_FP_DOWN"] - drop, -K[p + "_FP_AHEAD"]]), r
    a = np.radians(yaw)
    return feet + np.array([-np.sin(a) * K[p + "_TP_AHEAD"], K[p + ("_TP_UP_LOW" if crouching else "_TP_UP")] - drop, np.cos(a) * K[p + "_TP_AHEAD"]]), rot_y(180 - yaw)


def stand(spot, yaw):
    return np.asarray(spot, float), rot_y(180 - yaw)


def mix(a, b, t):
    return a[0] + (b[0] - a[0]) * t, slerp(a[1], b[1], t)


def set_pose(hands, st, k, down):
    return mix(hands, st, ease(phase(k, K["SET_GO"], down)))


def lid(k):
    return K["LID_OPEN"] * ease(phase(k, G["PACK_LID0"], G["PACK_LID1"]))


def chest(eye, feet, yaw, own, crouching, k):
    press = ease(phase(k, K["TAKE_PRESS0"], K["TAKE_PRESS1"]))
    body = rot_y(180 - yaw)
    r = body @ rot_x(-90)
    if own:
        return eye + body @ np.array([0, -K["CHEST_FP_DOWN"] - K["CHEST_FP_OUT"] * press, -K["CHEST_FP_AHEAD"] * (1 - press)]), r
    a = np.radians(yaw)
    ahead = K["CHEST_TP_AHEAD"] + (K["CHEST_TP_IN"] - K["CHEST_TP_AHEAD"]) * press
    return feet + np.array([-np.sin(a) * ahead, K["CHEST_TP_UP_LOW"] if crouching else K["CHEST_TP_UP"], np.cos(a) * ahead]), r


def plate(pack, centre, ch, k):
    lift = K["TAKE_LIFT"] * ease(phase(k, K["TAKE_LIFT0"], K["TAKE_LIFT1"]))
    start = pack[0] + pack[1] @ (centre + np.array([0, lift, 0])), pack[1]
    return mix(start, ch, ease(phase(k, K["TAKE_CHEST0"], K["TAKE_CHEST1"])))


def stow(k):
    return K["STOW_DROP"] * ease(phase(k, K["STOW0"], K["STOW1"]))


# ---- drawing
def model(pose, pre=None):
    m = np.eye(4)
    m[:3, :3], m[:3, 3] = pose[1], pose[0]
    return m if pre is None else m @ pre


def shift(v):
    m = np.eye(4)
    m[:3, 3] = v
    return m


AWAY = shift((0, -90, 0))


def part(mesh, name):
    return next(p for p in mesh.parts if p["name"] == name)


def draw_pack(cv, cam, pose, lid_deg=0.0, plates=5, out=None, alpha=1.0):
    """KitClient.pack: the cover `lid_deg` open; two plates for two or more left, the lower alone for one; without `out`"""
    pm = {"lid": mp.hinge(part(PACK, "lid"), lid_deg)}
    if plates < 2 or out == "plate_a":
        pm["plate_a"] = AWAY
    if plates < 1 or out == "plate_b":
        pm["plate_b"] = AWAY
    cv.draw(PACK, cam, model(pose), part_models=pm, alpha=alpha)


def draw_plate(cv, cam, pose, name):
    centre = PACK.points[name]
    cv.draw(PACK, cam, model(pose, shift(-centre)), part_models={p["name"]: AWAY for p in PACK.parts if p["name"] != name})


def cube(cv, cam, p, right, show=1.0):
    if show > 0.05:
        s = 0.035 + 0.01 * show
        cv.boxes(cam, [[p[0] - s, p[1] - s, p[2] - s, p[0] + s, p[1] + s, p[2] + s]], (235, 70, 60) if right else (70, 120, 240), alpha=0.9)


def lid_edge(deg):
    lp = part(PACK, "lid")
    m = mp.hinge(lp, deg)
    e = PACK.points["lid_edge"]
    return m[:3, :3] @ e + m[:3, 3]


def pack_hands(cv, cam, pose, k, show):
    """KitClient.contact for the pack carried (k < 0) or set down"""
    gl, gr = PACK.points["grip_l"], PACK.points["grip_r"]
    if k >= 0:
        t = ease(phase(k, K["PACK_REACH0"], K["PACK_REACH1"]))
        gr = gr + (lid_edge(lid(k)) - gr) * t
    cube(cv, cam, pose[0] + pose[1] @ gl, False, show)
    cube(cv, cam, pose[0] + pose[1] @ gr, True, show)


def kona_hands(cv, cam, pose, release, show, swap=0.0):
    gl, gr = KONA.points["grip_l"], KONA.points["grip_r"]
    l = gl + np.array([-K["RELEASE_SIDE"] * release, 0, 0])
    r = gr + np.array([K["RELEASE_SIDE"] * release, 0, 0])
    if swap:
        l, r = l + (gr - l) * swap, r + (gl - r) * swap
    cube(cv, cam, pose[0] + pose[1] @ l, False, show)
    cube(cv, cam, pose[0] + pose[1] @ r, True, show)


def lamp(cv, cam, pose, colour):
    p = pose[0] + pose[1] @ KONA.points["lamp"]
    cv.boxes(cam, [[p[0] - 0.015, p[1], p[2] - 0.015, p[0] + 0.015, p[1] + 0.03, p[2] + 0.015]], colour, alpha=1.0)


FEET = np.array([0.5, 0, 0.5])
SPOT = np.array([0.5, 0, 1.75])
SIDE = mp.ortho((-1, -0.25, 0.25), (0, 1, 0), (0.5, 0.8, 1.15), 1.35)


def own_cam(pitch):
    eye = FEET + np.array([0, EYE, 0])
    return eye, mp.persp(eye, look(0, pitch), fov=70)


def aim(eye, spot):
    return float(np.degrees(np.arctan2(eye[1] - spot[1] - 0.15, spot[2] - eye[2])))


def held_sheet():
    ims, labs = [], []
    for kona in (False, True):
        name = "Kona station" if kona else "armour pack"
        for pitch in (0, 25, 45):
            eye, cam = own_cam(pitch)
            pose = carry(kona, eye, FEET, 0, pitch, True, False)
            cv = mp.Canvas(520, 330)
            sp.floor(cv, cam, FEET + np.array([0, 0, 2]))
            if pitch > 5:                                      # the ghost: where the look meets the floor (KitClient.ghost)
                d = eye[1] / np.tan(np.radians(pitch))
                g = stand(FEET + np.array([0, 0, d]), 0)
                (cv.draw(KONA, cam, model(g), alpha=0.35) if kona else draw_pack(cv, cam, g, alpha=0.35))
            if kona:
                cv.draw(KONA, cam, model(pose))
                kona_hands(cv, cam, pose, 0, 1)
            else:
                draw_pack(cv, cam, pose)
                pack_hands(cv, cam, pose, -1, 1)
            ims.append(cv.image())
            labs.append(f"{name}: own view, looking {pitch} deg down" + (" (+ the ghost where it would go)" if pitch > 5 else ""))
        for crouch in (False, True):
            pose = carry(kona, FEET + np.array([0, EYE, 0]), FEET, 0, 0, False, crouch)
            cv = mp.Canvas(520, 330)
            sp.floor(cv, SIDE, FEET)
            sp.body(cv, SIDE, FEET, 0, crouch)
            if kona:
                cv.draw(KONA, SIDE, model(pose))
                kona_hands(cv, SIDE, pose, 0, 1)
            else:
                draw_pack(cv, SIDE, pose)
                pack_hands(cv, SIDE, pose, -1, 1)
            ims.append(cv.image())
            labs.append(f"{name}: as others see it, " + ("crouching" if crouch else "standing"))
    mp.tile(ims, labs, 5, "in the hands (KitAnim.carry): the original meshes at their own size; red = right hand, blue = left").save(OUT / "held.png")
    print("  ", OUT / "held.png")


def set_sheet(kona):
    hold, down = int(G["KONA_HOLD" if kona else "PACK_HOLD"]), G["KONA_DOWN" if kona else "PACK_DOWN"]
    ticks = [0, 6, 10, 15, 19, 22, 24] if kona else [0, 6, 11, 16, 19, 22, 24, 27, 30]
    eye, _ = own_cam(0)
    pitch = aim(eye, SPOT)
    cam = mp.persp(eye, look(0, pitch), fov=70)
    st = stand(SPOT, 0)
    fp, sv = [], []
    pts = np.vstack([v[:, :3] for p in (KONA if kona else PACK).parts for mi, v, _ in p["batches"] if (KONA if kona else PACK).materials[mi]["mode"] != 2])
    low = 0.0
    for k in np.arange(0, hold + 0.01, 0.25):
        for own in (True, False):
            pose = st if k >= down else set_pose(carry(kona, eye, FEET, 0, pitch, own, False), st, k, down)
            low = min(low, float((pts @ pose[1].T + pose[0])[:, 1].min()))
    for k in ticks:
        for own, view, sink in ((True, cam, fp), (False, SIDE, sv)):
            pose = st if k >= down else set_pose(carry(kona, eye, FEET, 0, pitch, own, False), st, k, down)
            cv = mp.Canvas(430, 290)
            sp.floor(cv, view, SPOT)
            if not own:
                sp.body(cv, view, FEET, 0, False)
            if kona:
                rel = ease(phase(k, K["KONA_OFF0"], K["KONA_OFF1"]))
                cv.draw(KONA, view, model(pose))
                kona_hands(cv, view, pose, rel, 1 - rel)
                if k >= hold:
                    lamp(cv, view, pose, (115, 72, 20))        # set down: arming (dim) for ARM ticks
            else:
                draw_pack(cv, view, pose, lid(k), plates=5 if k < hold else 4)
                pack_hands(cv, view, pose, k, 1 - ease(phase(k, K["PACK_OFF0"], K["PACK_OFF1"])))
            sink.append(cv.image())

    def lab(k):
        if kona:
            note = {0: "held; Deploy begins", 15: "feet on the floor (Deploy's hit 0.75 s)", 22: "hands letting go",
                    24: f"the server's station; armed {ARM:g} ticks on (Deploy's last hit)"}.get(k, "")
        else:
            note = {0: "held", 6: "Plant begins", 11: "flat on the floor (Plant's first hit)", 19: "right hand on the cover's edge",
                    24: "cover opening (Plant's second hit)", 27: "open 110", 30: "the server's pack: 5, the placer's plate out: 4 left"}.get(k, "")
        return f"tick {k:g}" + (f": {note}" if note else "")
    cols = len(ticks)
    name = "Kona station" if kona else "armour pack"
    mp.tile(fp + sv, [lab(k) + " (own view)" for k in ticks] + [lab(k) + " (from the side)" for k in ticks], cols,
            f"{name} set-down (KitAnim.set), {hold} ticks held. Lowest point of the mesh over all of it: {low:+.4f} blocks").save(
        OUT / ("kona_set.png" if kona else "pack_set.png"))
    print("  ", OUT / ("kona_set.png" if kona else "pack_set.png"), f"(lowest point {low:+.4f})")


def take_sheet():
    spot = np.array([0.5, 0, 1.45])
    pack = stand(spot, 180)                  # put down by someone who stood on the far side: the taker is at its front
    eye, _ = own_cam(0)
    pitch = aim(eye, spot)
    cam = mp.persp(eye, look(0, pitch), fov=70)
    side = mp.ortho((-1, -0.25, 0.3), (0, 1, 0), (0.5, 0.8, 1.0), 1.25)
    ticks = [0, 12, 22, 29, 34, 41, 48, 58, 60]
    name = "plate_a"
    centre = PACK.points[name]
    fp, sv = [], []
    # the plate's lowest point against the bag's rim while it is still over the bag (it must clear the walls: straight up)
    for k in ticks:
        for own, view, sink in ((True, cam, fp), (False, side, sv)):
            ch = chest(eye, FEET, 0, own, False, k)
            pl = plate(pack, centre, ch, k)
            out = k >= A["INTERACT"]
            done = k >= A["TAKE"]
            cv = mp.Canvas(430, 290)
            sp.floor(cv, view, spot)
            if not own:
                sp.body(cv, view, FEET, 0, False)
            draw_pack(cv, view, pack, K["LID_OPEN"], plates=3 if done else 4, out=None if done else name if out else None)
            if out and not done:
                draw_plate(cv, view, pl, name)
            show = min(1.0, 1 - (1 - phase(k, K["TAKE_IN0"], K["TAKE_IN1"])) ** 2) * (1 - ease(phase(k, K["TAKE_OFF0"], K["TAKE_OFF1"])))
            join = ease(phase(k, K["TAKE_LEFT0"], K["TAKE_LEFT1"]))
            right = pl[0] + pl[1] @ np.array([K["PLATE_HANDS"] * join, 0.03, 0])
            on_l = pl[0] + pl[1] @ np.array([-K["PLATE_HANDS"] * join, 0.03, 0])
            ends = [pack[0] + pack[1] @ PACK.points[g] for g in ("grip_l", "grip_r")]
            off = FEET + np.array([0.4, 0, 0])                 # off the taker's left (yaw 0: +x is their left)
            end = min(ends, key=lambda e: np.sum((e - off) ** 2))
            cube(cv, view, right, True, show)
            cube(cv, view, end + (on_l - end) * join, False, show)
            sink.append(cv.image())
    notes = {0: "Entry: the hand goes in", 12: "hand on the top plate", 22: "Interact: gripped", 29: "straight up out of the bag", 34: "clear of the bag",
             41: "to the chest, turning broad face forward", 48: "at the chest (Exit from 44)", 58: "pressed in", 60: "the server: +30, one fewer in the pack"}
    labs = [f"tick {k}: {notes[k]}" for k in ticks]
    mp.tile(fp + sv, [l + " (own view)" for l in labs] + [l + " (from the side)" for l in labs], len(ticks),
            "a plate taken (KitAnim.plate), 60 ticks held: 4 left before, 3 after. The mesh has TWO plates: the bag shows two while >= 2 are left; "
            "the count is the prompt's").save(OUT / "pack_take.png")
    print("  ", OUT / "pack_take.png")
    # the pack as it stands by plates left
    ims, labs = [], []
    view = mp.ortho((0.45, -0.7, 0.55), (0, 1, 0), (0.5, 0.25, 1.45), 0.62)
    for n in (5, 2, 1, 0):
        cv = mp.Canvas(380, 300)
        sp.floor(cv, view, spot)
        draw_pack(cv, view, pack, K["LID_OPEN"], plates=n)
        ims.append(cv.image())
        labs.append(f"{n} left: {'two plates shown' if n >= 2 else 'one plate shown' if n == 1 else 'empty'}")
    mp.tile(ims, labs, 4, "the armour pack standing, by plates left (KitRenderer): the original mesh, cover open about the rig's back-edge pivot").save(
        OUT / "pack_states.png")
    print("  ", OUT / "pack_states.png")


def kona_sheet():
    spot = np.array([0.5, 0, 1.45])
    st = stand(spot, 0)
    view = mp.ortho((-0.5, -0.6, -0.6), (0, 1, 0), (0.5, 0.15, 1.45), 0.5)
    ims, labs = [], []
    for lab, col in (("ready: green, lit", (64, 242, 115)), ("just treated someone (22 ticks): white, blinking", (255, 255, 255)),
                     ("down (35 s) or arming: dim amber; blinks in its last 5 s", (115, 72, 20))):
        cv = mp.Canvas(400, 300)
        sp.floor(cv, view, spot)
        cv.draw(KONA, view, model(st))
        lamp(cv, view, st, col)
        ims.append(cv.image())
        labs.append("standing, " + lab)
    side = mp.ortho((-1, -0.25, 0.3), (0, 1, 0), (0.5, 0.8, 1.0), 1.25)
    for k in (0, 5, 8, 19):
        reach = ease(phase(k, K["PICK_REACH0"], K["PICK_REACH1"]))
        cv = mp.Canvas(400, 300)
        sp.floor(cv, side, spot)
        sp.body(cv, side, FEET, 0, False)
        cv.draw(KONA, side, model(st))
        lamp(cv, side, st, (64, 242, 115))
        kona_hands(cv, side, st, 0, reach)
        ims.append(cv.image())
        labs.append(f"pick-up hold tick {k}: hands {'on its sides' if reach >= 1 else 'reaching' if reach > 0.05 else 'not yet out'}; it does not move")
    for k in (0, 3, 6, 8.5, 10.5):
        up = ease(phase(k, 0, K["LIFT"]))
        pose = mix(st, carry(True, FEET + np.array([0, EYE, 0]), FEET, 0, 0, False, False, stow(k)), up)
        cv = mp.Canvas(400, 300)
        sp.floor(cv, side, spot)
        sp.body(cv, side, FEET, 0, False)
        cv.draw(KONA, side, model(pose))
        kona_hands(cv, side, pose, 0, 1 - ease(phase(k, 10, 12)))
        ims.append(cv.image())
        labs.append(f"taken + {k:g}: " + ("off the floor into the hands" if k <= 6 else "down out of view (or carried on if its item is in the hand)"))
    mp.tile(ims, labs, 4, "Kona station: its lamp's three states (the lamp is NOT part of the original mesh: a 0.03 cube), the pick-up (20 ticks) and the lift after it").save(
        OUT / "kona_states.png")
    print("  ", OUT / "kona_states.png")
    # material 1 (the untextured disc and column): the shipped look without it, and what drawing it would look like
    ims, labs = [], []
    c = np.array([0.0, 0.28, 0.05])
    for lab, cam in (("front", mp.ortho((0, 0, 1), (0, 1, 0), c, 0.42)), ("3/4 from behind", mp.ortho((-0.55, -0.45, -0.7), (0, 1, 0), c, 0.42))):
        for shown in (False, True):
            cv = mp.Canvas(400, 400)
            if shown:
                was = KONA.materials[1]["mode"]
                KONA.materials[1]["mode"] = 0
                cv.draw(KONA, cam)
                KONA.materials[1]["mode"] = was
            else:
                cv.draw(KONA, cam)
            ims.append(cv.image())
            labs.append(f"{lab}: " + ("WITH material 1 (not shipped this way)" if shown else "as shipped (material 1 kept in the file, not drawn)"))
    mp.tile(ims, labs, 4, "kona_station material 1: 82 untextured, uv-less, single sided triangles (a disc and a flared plus-shaped column)").save(
        OUT / "kona_material1.png")
    print("  ", OUT / "kona_material1.png")


def icons():
    """the two inventory icons: the mesh itself, drawn small (an icon is never drawn in a hand: the item's model there is empty)"""
    for mesh, name, kw in ((PACK, "armor_pack", {}), (KONA, "kona_station", {})):
        visible = np.vstack([v[:, :3] for p in mesh.parts for mi, v, _ in p["batches"] if mesh.materials[mi]["mode"] != 2])
        lo, hi = visible.min(0), visible.max(0)
        cam = mp.ortho((-0.5, -0.5, -0.7), (0, 1, 0), (lo + hi) / 2, float(np.max(hi - lo)) * 0.6)
        cv = mp.Canvas(256, 256, bg=(0, 0, 0))
        cv.draw(mesh, cam)
        rgb = np.asarray(cv.image(), np.float64)
        a = np.isfinite(cv.z).astype(np.float64)
        rgb = np.clip(rgb * 1.9 + 14, 0, 255)                   # dark gear on a dark slot: lifted so it reads at 16 px
        big = np.dstack([rgb * a[..., None], a * 255]).reshape(16, 16, 16, 16, 4).mean((1, 3))
        al = big[..., 3:4]
        px = np.where(al > 0, big[..., :3] * 255 / np.maximum(al, 1e-6), 0)
        out = np.dstack([px, np.where(al > 96, 255, 0)]).astype(np.uint8)
        Image.fromarray(out, "RGBA").save(RES / f"textures/item/{name}.png")
        print("  ", RES / f"textures/item/{name}.png")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    which = sys.argv[1:] or ["held", "pack_set", "kona_set", "take", "kona"]
    for w in which:
        {"held": held_sheet, "pack_set": lambda: set_sheet(False), "kona_set": lambda: set_sheet(True), "take": take_sheet, "kona": kona_sheet,
         "icons": icons}[w]()
