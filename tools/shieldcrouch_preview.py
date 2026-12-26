"""Offline pictures of the 2026-11-16 shield / crouch / vault work and the 2026-11-17 set-down order, drawn from the
converted mesh and the numbers in the Java sources (read below, so the pictures follow the code), with this file's own
ports of the maths (ShieldGeom.raster, ShieldAnim.plates / pulled / deploying / stowing / carry / set / planted,
Vault.low, LowCrouchClient's pose). Nothing here ran the game.

    py -3.13 tools/shieldcrouch_preview.py      -> out/shieldorder_20261117/*.png (the set-down), out/shieldcrouch_20261116/*.png

  shieldorder_20261117/
  shield_set_side_strip.png    the set-down from a fixed side camera, ticks 0..18: carried folded, its foot on the floor
                               at the Plant tick, then the top plate pulled up over the locked base; every frame prints the
                               base's world Y and the contact's X/Z (constant from the plant on) and the top plate's height
  shield_set_first_person.png  the same from the placer's eyes (the camera eased into the low crouch and back up after)
  shield_pickup_side_strip.png the pick-up (a proposal: the reverse), then the folded unit off the floor into the hands
  shield_order_numbers.txt     the frames' numbers and the checks (contact deviation every 1/20 tick, top plate rising,
                               the foot never under the floor before the plant, the largest move of a plate per 1/20 tick)
  shieldcrouch_20261116/
  shield_free_placement.png  17, 33 and 81 degrees at free positions, from above: the mesh, the cell grid and each
                             cell's share of the collision (ShieldGeom.raster), and one on a slab from the side
  crouch_vs_shield.png       the low crouch's real box (1.15, eyes 1.0) behind the 1.25 shield, front and side, an
                             attacker's rays over the top edge; the standing and the vanilla crouch boxes for comparison
  vault_clearance.png        Vault.low on the shield (1.25), a block + slab (1.5), a 1.75 wall (refused) and a low
                             ceiling (refused): the probe, the top, the crossing box, the landing box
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
OUT = ROOT / "out/shieldcrouch_20261116"
OUT.mkdir(parents=True, exist_ok=True)
OUT2 = ROOT / "out/shieldorder_20261117"
OUT2.mkdir(parents=True, exist_ok=True)
MESH = mp.Mesh(ROOT / "src/main/resources/assets/m6s/meshes/shield.m6mesh")

_anim = (JAVA / "client/ShieldAnim.java").read_text(encoding="utf-8")
_item = (JAVA / "siege/GadgetItem.java").read_text(encoding="utf-8")
_block = (JAVA / "siege/DeployShieldBlock.java").read_text(encoding="utf-8")
_crouch = (JAVA / "match/LowCrouch.java").read_text(encoding="utf-8")
_cpose = (JAVA / "client/LowCrouchClient.java").read_text(encoding="utf-8")
_vault = (JAVA / "siege/Vault.java").read_text(encoding="utf-8")


def num(src, name):
    m = re.search(r"\b" + name + r" = (-?[\d.]+)f?\s*([-+]\s*[\d.]+f?)?\s*[,;]", src)
    if not m:
        raise SystemExit(f"{name} not found")
    v = float(m.group(1))
    if m.group(2):
        v += float(m.group(2).replace(" ", "").rstrip("f"))
    return v


PLANT = num(_item, "SHIELD_PLANT")
EXPAND = num(_item, "SHIELD_EXPAND")
HOLD = num(_item, "SHIELD_HOLD")
PULL_END = num(_anim, "PULL_END")
SET_RAISED, SET_GO, SET_OVER = num(_anim, "SET_RAISED"), num(_anim, "SET_GO"), num(_anim, "SET_OVER")
SET_DOWN = PLANT
assert "SET_DOWN = GadgetItem.SHIELD_PLANT" in _anim and "EXPAND = GadgetItem.SHIELD_EXPAND" in _anim
PICK_REACH0, PICK_REACH1, PICK_STOW0, PICK_STOW1 = (num(_anim, n) for n in ("PICK_REACH0", "PICK_REACH1", "PICK_STOW0", "PICK_STOW1"))
FOLD_LIFT = num(_anim, "FOLD_LIFT")
PICK = num((JAVA / "siege/ShieldPickup.java").read_text(encoding="utf-8"), "TICKS")
FOOT_X, FOOT_Y, FOOT_Z = num(_anim, "FOOT_X"), num(_anim, "FOOT_Y"), num(_anim, "FOOT_Z")
HEIGHT, TOP_Z = num(_anim, "HEIGHT"), num(_anim, "TOP_Z")
FP_AHEAD, FP_DROP, FP_RAISE = num(_anim, "FP_AHEAD"), num(_anim, "FP_DROP"), num(_anim, "FP_RAISE")
TP_AHEAD, TP_UP_LOW = num(_anim, "TP_AHEAD"), num(_anim, "TP_UP_LOW")
HI_UP, LO_UP, BASE_UP = 0.6895 - 0.4465, 0.6895 - 0.1640, 0.6895
HI_F, LO_F, BASE_F = num(_anim, "HI_FRONT"), num(_anim, "LO_FRONT"), num(_anim, "BASE_FRONT")
LO_HOLD, HI_HOLD = 0.3205 - 0.1640 - 0.02, 0.4845 - 0.4465 - 0.01
assert "HI_UP = 0.6895f - 0.4465f, LO_UP = 0.6895f - 0.1640f, BASE_UP = 0.6895f" in _anim
CH, EYE = num(_crouch, "HEIGHT"), num(_crouch, "EYE")
NECK, BODY, LEGS, SHIFT = num(_cpose, "NECK"), num(_cpose, "BODY"), num(_cpose, "LEGS"), num(_cpose, "SHIFT")
LOW_MIN, LOW_MAX, LOW_NEAR, LOW_DEPTH = (num(_vault, n) for n in ("LOW_MIN", "LOW_MAX", "LOW_NEAR", "LOW_DEPTH"))
CLEAR = num(_vault, "CLEAR")
_b = _block[_block.index("double[][] BOXES"):]
_b = _b[:_b.index("};")].replace("HEIGHT", re.search(r"double HEIGHT = ([\d.]+)", _block).group(1))
BOXES = [[float(v) for v in row.split(",")] for row in re.findall(r"\{([^{}]+)\}", _b)]
PARTS = [p["name"] for p in MESH.parts]
assert PARTS == ["top", "mid_hi", "mid_lo", "base", "grips"], PARTS


def ease(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


def phase(t, a, b):
    return min(1.0, max(0.0, (t - a) / (b - a)))


def plates(hi, lo, base):                          # ShieldAnim.plates
    b, l, h = BASE_UP * (1 - base), LO_UP * (1 - lo), HI_UP * (1 - hi)
    l = min(max(l, b - 0.1640), b + LO_HOLD)
    h = min(max(h, l - (0.4465 - 0.1640)), l + HI_HOLD)
    return {"mid_hi": (h, HI_F * h / HI_UP), "mid_lo": (l, LO_F * l / LO_UP), "base": (b, BASE_F * b / BASE_UP)}



def tr(m3=np.eye(3), t=(0, 0, 0)):
    m = np.eye(4)
    m[:3, :3] = m3
    m[:3, 3] = t
    return m


def rot_y(deg):
    a = np.radians(deg)
    return np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])


def rot_x(deg):
    a = np.radians(deg)
    return np.array([[1, 0, 0], [0, np.cos(a), -np.sin(a)], [0, np.sin(a), np.cos(a)]])


def part_models(pl):
    return {n: tr(t=(0, pl[n][0], pl[n][1])) for n in pl}


def label(img, xy, text, fill=(255, 255, 255)):
    ImageDraw.Draw(img).text(xy, text, fill=fill)


def proj(cam, p, w, h):
    return mp._project(cam, np.atleast_2d(np.asarray(p, float)), w, h)[0][:2]


# ---------------------------------------------------------------- 1. the set-down (2026-11-17 order), its plates pulled up
# ports of ShieldAnim.carry / set / planted / pulled / deploying / stowing / fold, the numbers read from the Java above

def pulled(p):                                     # ShieldAnim.pulled
    return plates(min(1, p / HI_UP), min(1, p / LO_UP), min(1, p / BASE_UP))


def deploying(k):                                  # ShieldAnim.deploying
    return pulled(BASE_UP * ease(phase(k, EXPAND, PULL_END)))


def stowing(k):                                    # ShieldAnim.stowing
    return pulled(BASE_UP * (1 - ease(phase(k, PICK_STOW0, PICK_STOW1))))


STOWED = plates(0, 0, 0)
FOOT = np.array([FOOT_X, FOOT_Y, FOOT_Z])


def _quat(m):
    t = np.trace(m)
    if t > 0:
        s = np.sqrt(t + 1) * 2
        return np.array([(m[2, 1] - m[1, 2]) / s, (m[0, 2] - m[2, 0]) / s, (m[1, 0] - m[0, 1]) / s, 0.25 * s])
    i = int(np.argmax(np.diag(m)))
    j, k_ = (i + 1) % 3, (i + 2) % 3
    s = np.sqrt(1 + m[i, i] - m[j, j] - m[k_, k_]) * 2
    q = np.zeros(4)
    q[i] = 0.25 * s
    q[j] = (m[j, i] + m[i, j]) / s
    q[k_] = (m[k_, i] + m[i, k_]) / s
    q[3] = (m[k_, j] - m[j, k_]) / s
    return q


def _mat(q):
    x, y, z, w = q / np.linalg.norm(q)
    return np.array([[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                     [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                     [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]])


def slerp(a, b, t):
    qa, qb = _quat(a), _quat(b)
    d = qa @ qb
    if d < 0:
        qb, d = -qb, -d
    if d > 0.9995:
        return _mat(qa + (qb - qa) * t)
    th = np.arccos(d)
    return _mat((np.sin((1 - t) * th) * qa + np.sin(t * th) * qb) / np.sin(th))


def carry(eye, feet, yaw, pitch, own, raise_=0.0, drop=0.0):       # ShieldAnim.carry -> (rot, origin)
    if own:
        r = rot_y(180 - yaw) @ rot_x(-pitch)
        return r, eye + r @ np.array([0, -(HEIGHT + FP_DROP) + FP_RAISE * raise_ - drop, -FP_AHEAD - TOP_Z])
    a = np.radians(yaw)
    return rot_y(180 - yaw), feet + np.array([-np.sin(a) * TP_AHEAD, TP_UP_LOW - drop, np.cos(a) * TP_AHEAD])


def contact(stand):                                # ShieldAnim.contact
    return stand[1] + stand[0] @ FOOT


def planted(stand, pl):                            # ShieldAnim.planted: origin = contact - R (foot + the base's shift)
    off = np.zeros(3) if pl is None else np.array([0, pl["base"][0], pl["base"][1]])
    return stand[0], contact(stand) - stand[0] @ (FOOT + off)


def set_down(hands, stand, k):                     # ShieldAnim.set
    if k >= SET_DOWN:
        return planted(stand, deploying(k))
    over, down = ease(phase(k, SET_GO, SET_OVER)), ease(phase(k, SET_GO + 1, SET_DOWN))
    foot = FOOT + np.array([0, BASE_UP, BASE_F])
    held = hands[0] @ foot
    to = contact(stand)
    from_y = hands[1][1] + held[1]
    from_y = from_y + (max(from_y, to[1] + 0.05) - from_y) * ease(phase(k, 0, SET_GO))
    f = np.array([hands[1][0] + held[0] + (to[0] - hands[1][0] - held[0]) * over, from_y + (to[1] - from_y) * down,
                  hands[1][2] + held[2] + (to[2] - hands[1][2] - held[2]) * over])
    r = slerp(hands[0], stand[0], over)
    return r, f - r @ foot


def unit_at(k, hands_fn, stand):                   # SetClient.ctx(Unit) for the shield: (rot, origin, plates or None)
    pl = None if k >= HOLD else deploying(k)
    if k >= SET_DOWN:
        r, o = planted(stand, pl)
    else:
        r, o = set_down(hands_fn(k), stand, k)
    return r, o, pl


def measures(r, o, pl):
    pl = pl or plates(1, 1, 1)
    base_pt = o + r @ (FOOT + np.array([0, pl["base"][0], pl["base"][1]]))
    lows = {"base": 0.0, "mid_lo": 0.1640, "mid_hi": 0.4465, "top": 0.6895}
    bottoms = {n: float(o[1] + v + (pl[n][0] if n in pl else 0)) for n, v in lows.items()}
    grips = [o + r @ MESH.points[g] for g in ("grip_l", "grip_r")]
    return {"contact": base_pt, "bottoms": bottoms, "top": float(o[1] + 1.25), "grip_y": float((grips[0][1] + grips[1][1]) / 2), "grips": grips}


def draw_unit(cv, cam, r, o, pl, grips=True):
    cv.draw(MESH, cam, model=tr(r, o), part_models=part_models(pl or plates(1, 1, 1)))
    if grips:
        for g in ("grip_l", "grip_r"):
            gp = r @ MESH.points[g] + o
            cv.boxes(cam, [(*(gp - 0.03), *(gp + 0.03))], colour=(230, 60, 60) if g == "grip_r" else (60, 110, 230), alpha=1.0)


# the scene: the placer at feet (0, 0, -FEET_BACK) looking +z (yaw 0), the shield pinned at the origin, turned 180
FEET_BACK = 1.9
STAND = (rot_y(180), np.array([0.0, 0.0, 0.0]))
FEET = np.array([0.0, 0.0, -FEET_BACK])
PITCH = float(np.degrees(np.arctan2(1.62, FEET_BACK)))      # aimed at the spot from the standing eye when the hold began


def eye_entity(k):                                 # Entity.getEyePosition: the low crouch's eye from the hold's start, standing after
    return 1.62 if k < 0 or k >= HOLD else EYE


def eye_camera(k):                                 # Camera: the eye height eased half way each tick, between ticks lerped
    h, prev = 1.62, 1.62
    for t in range(int(np.floor(k)) + 1):
        prev, h = h, h + (eye_entity(t) - h) * 0.5
    return prev + (h - prev) * (k - np.floor(k))


def hands_tp(k):
    return carry(None, FEET, 0.0, PITCH, False)


def hands_fp(k):
    eye = FEET + np.array([0, eye_entity(k), 0])
    return carry(eye, FEET, 0.0, PITCH, True, raise_=ease(phase(k, 0, SET_RAISED)))


def phase_name(k):
    if k < SET_GO:
        return "carried, folded"
    if k < SET_DOWN:
        return "set down (folded)"
    if k < EXPAND:
        return "foot locked"
    if k < PULL_END:
        return "pulled up"
    if k < HOLD:
        return "fully out, held"
    return "block placed"


def side_strip():
    ticks = [0, 2, 4, 6, 7, 8, 8.5, 9, 9.5, 10, 11, 12, 13, 14, 15, 16, 17, 18]
    cam = mp.ortho((-1, 0, 0), (0, 1, 0), (0, 0.72, -0.68), 1.08)       # fixed: from the placer's right, looking -x
    imgs, labels, rows = [], [], []
    for k in ticks:
        r, o, pl = unit_at(k, hands_tp, STAND)
        m = measures(r, o, pl)
        cv = mp.Canvas(380, 380)
        cv.boxes(cam, [(-1.5, -0.04, -2.6, 1.5, 0, 1.2)], colour=(90, 90, 96), alpha=1.0)
        cv.boxes(cam, [(-0.3, 0, FEET[2] - 0.3, 0.3, 1.15, FEET[2] + 0.3)], colour=(90, 160, 255), alpha=0.18)   # the low crouch box
        draw_unit(cv, cam, r, o, pl)
        im = cv.image()
        d = ImageDraw.Draw(im)
        c = m["contact"]
        p0, p1 = proj(cam, (c[0], 0, c[2]), 380, 380), proj(cam, (c[0], 1.4, c[2]), 380, 380)
        d.line([tuple(p0), tuple(p1)], fill=(80, 255, 120), width=1)                 # the planted contact's vertical
        for yy, col in ((0.0, (80, 255, 120)), (1.25, (255, 220, 60))):
            a, b = proj(cam, (0, yy, -2.6), 380, 380), proj(cam, (0, yy, 1.2), 380, 380)
            d.line([tuple(a), tuple(b)], fill=col, width=1)
        label(im, (4, 4), f"tick {k:g}: {phase_name(k)}")
        label(im, (4, 332), f"base Y {m['bottoms']['base']:+.4f}  contact X {c[0]:+.4f} Z {c[2]:+.4f}")
        label(im, (4, 346), f"top plate top {m['top']:.3f}  grips {m['grip_y']:.3f}")
        label(im, (4, 360), f"mid_lo bot {m['bottoms']['mid_lo']:.3f} mid_hi bot {m['bottoms']['mid_hi']:.3f}")
        imgs.append(im)
        labels.append("")
        rows.append((k, phase_name(k), m))
    sheet = mp.tile(imgs, labels, 6, title=f"set-down, fixed side camera (third person, from the right): Plant tick {SET_DOWN:g}, Expand {EXPAND:g}, "
                                            f"pulled out by {PULL_END:g}, block at {HOLD:g}. green: floor and the contact's vertical, yellow: 1.25")
    sheet.save(OUT2 / "shield_set_side_strip.png")
    return rows


def first_person():
    ticks = [0, 2, 4, 6, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 22]
    imgs, labels, rows = [], [], []
    for k in ticks:
        eye_y = eye_camera(k)
        eye = FEET + np.array([0, eye_y, 0])
        look = np.array([0, -np.sin(np.radians(PITCH)), np.cos(np.radians(PITCH))])
        cam = mp.persp(eye, look, fov=70)
        r, o, pl = unit_at(min(k, HOLD), hands_fp, STAND)
        if k >= HOLD:
            r, o, pl = planted(STAND, None)[0], STAND[1], None
        m = measures(r, o, pl)
        cv = mp.Canvas(320, 240)
        cv.boxes(cam, [(-3, -0.04, -2.5, 3, 0, 4)], colour=(90, 90, 96), alpha=1.0)
        for gx in np.arange(-3, 3.01, 1.0):                                         # floor grid: the world, for reference
            cv.boxes(cam, [(gx - 0.005, 0, -2.5, gx + 0.005, 0.002, 4)], colour=(130, 130, 140), alpha=1.0)
        for gz in np.arange(-2, 4.01, 1.0):
            cv.boxes(cam, [(-3, 0, gz - 0.005, 3, 0.002, gz + 0.005)], colour=(130, 130, 140), alpha=1.0)
        draw_unit(cv, cam, r, o, pl, grips=k < HOLD + 3)
        im = cv.image()
        top_mid = o + r @ np.array([0, 1.25, TOP_Z])
        sy = proj(cam, top_mid, 320, 240)[1]
        label(im, (4, 4), f"tick {k:g}: {phase_name(k)}  camera eye {eye_y:.3f}")
        label(im, (4, 212), f"top edge on screen y {sy:.0f} px (down = larger)")
        label(im, (4, 226), f"top edge world y {top_mid[1]:.3f}, base Y {m['bottoms']['base']:+.3f}")
        imgs.append(im)
        labels.append("")
        rows.append((k, eye_y, float(sy), float(top_mid[1])))
    sheet = mp.tile(imgs, labels, 6, title=f"set-down, first person (pitch {PITCH:.1f} deg, fov 70; the camera's eye eased into the low crouch's {EYE}"
                                            f" and back up after {HOLD:g}); red/blue: where the hands are (the grips)")
    sheet.save(OUT2 / "shield_set_first_person.png")
    return rows


def pickup_strip():
    ticks = [0, 8, 9, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 26]
    cam = mp.ortho((-1, 0, 0), (0, 1, 0), (0, 0.75, -0.75), 1.25)
    imgs, labels, rows = [], [], []
    for k in ticks:
        if k <= PICK:
            pl = stowing(k)
            r, o = planted(STAND, pl)
            what = "hands to the grips" if k < PICK_STOW0 else "top plate pushed down" if k < PICK_STOW1 else "folded on the floor"
        else:                                                                       # SetClient.ctx(Fold): from the folded unit on the floor
            kf = k - PICK
            pl = STOWED
            fr, fo = planted(STAND, STOWED)
            hr, ho = carry(None, FEET, 0.0, PITCH, False)
            a = ease(phase(kf, 0, FOLD_LIFT))
            r, o = slerp(fr, hr, a), fo + (ho - fo) * a
            what = f"taken: up into the hands ({kf:g})"
        m = measures(r, o, pl)
        cv = mp.Canvas(300, 300)
        cv.boxes(cam, [(-1.5, -0.04, -2.6, 1.5, 0, 1.2)], colour=(90, 90, 96), alpha=1.0)
        cv.boxes(cam, [(-0.3, 0, FEET[2] - 0.3, 0.3, 1.15, FEET[2] + 0.3)], colour=(90, 160, 255), alpha=0.18)
        draw_unit(cv, cam, r, o, pl)
        im = cv.image()
        c = m["contact"]
        label(im, (4, 4), f"pick-up tick {k:g}: {what}")
        label(im, (4, 266), f"base Y {m['bottoms']['base']:+.4f}  contact X {c[0]:+.4f} Z {c[2]:+.4f}")
        label(im, (4, 280), f"top plate top {m['top']:.3f}")
        imgs.append(im)
        labels.append("")
        rows.append((k, what, m))
    mp.tile(imgs, labels, 5, title=f"pick-up (a proposal: the set-down's reverse), fixed side camera: hands {PICK_REACH0:g}-{PICK_REACH1:g}, "
                                   f"top plate down {PICK_STOW0:g}-{PICK_STOW1:g}, taken at {PICK:g}, into the hands over {FOLD_LIFT:g}").save(OUT2 / "shield_pickup_side_strip.png")
    return rows


def checks():
    """the numbers: the contact after the plant (every 1/20 tick), the top plate rising, the foot never under the floor, no jumps"""
    out = []
    c0 = contact(STAND)
    for name, hf in (("third person", hands_tp), ("first person", hands_fp)):
        dev, prev_top, mono, minfoot, jump, prev = 0.0, -1e9, True, 1e9, 0.0, None
        for i in range(0, int(HOLD * 20) + 1):
            k = i / 20
            r, o, pl = unit_at(k, hf, STAND)
            m = measures(r, o, pl)
            if k >= SET_DOWN:
                dev = max(dev, float(np.abs(m["contact"] - c0).max()))
                if m["top"] < prev_top - 1e-9:
                    mono = False
                prev_top = m["top"]
            else:
                minfoot = min(minfoot, m["bottoms"]["base"] - 0.0)
            pts = np.array([o + r @ (np.array([0, y, 0]) + (np.array([0, pl[n][0], pl[n][1]]) if pl and n in pl else 0))
                            for n, y in (("top", 1.25), ("mid_hi", 0.6), ("mid_lo", 0.3), ("base", 0.0))])
            if prev is not None:
                jump = max(jump, float(np.linalg.norm(pts - prev, axis=1).max()))
            prev = pts
        out.append(f"{name}: contact after tick {SET_DOWN:g} max deviation {dev:.2e} blocks; top plate never lower than the tick before: {mono}; "
                   f"lowest base point before the plant {minfoot:+.4f}; largest move of any plate in 1/20 tick {jump:.4f}")
    # continuity at the plant and at the end
    for hf, name in ((hands_tp, "third person"), (hands_fp, "first person")):
        a = set_down(hf(SET_DOWN - 1e-4), STAND, SET_DOWN - 1e-4)
        b = planted(STAND, deploying(SET_DOWN))
        out.append(f"{name}: origin just before / at the plant differ by {np.linalg.norm(a[1] - b[1]):.2e}")
    e = planted(STAND, deploying(HOLD - 1e-6))
    out.append(f"at the block (tick {HOLD:g}): origin {np.round(e[1], 6).tolist()} = the block's {STAND[1].tolist()}, plates {deploying(HOLD)}")
    # the pick-up: contact through 0..PICK, the Fold starting where the pick-up ends
    dev = 0.0
    for i in range(0, int(PICK * 20) + 1):
        r, o = planted(STAND, stowing(i / 20))
        dev = max(dev, float(np.abs(measures(r, o, stowing(i / 20))["contact"] - contact(STAND)).max()))
    out.append(f"pick-up: contact max deviation 0..{PICK:g} {dev:.2e}; folded at {PICK:g}: {stowing(PICK) == STOWED}")
    # when the plates engage in the pull
    eng = {}
    for i in range(int(EXPAND * 100), int(PULL_END * 100) + 1):
        k = i / 100
        p = BASE_UP * ease(phase(k, EXPAND, PULL_END))
        for n, up in (("mid_hi", HI_UP), ("mid_lo", LO_UP)):
            if n not in eng and p >= up:
                eng[n] = k
    out.append("the pull: the upper middle plate comes along at tick %.2f, the lower middle at %.2f" % (eng["mid_hi"], eng["mid_lo"]))
    return out


def shield_order():
    side = side_strip()
    fp = first_person()
    pick = pickup_strip()
    lines = checks()
    with open(OUT2 / "shield_order_numbers.txt", "w", encoding="utf-8") as f:
        f.write("set-down, third person, fixed side camera (world blocks; the shield pinned at the origin)\n")
        f.write("tick  phase               baseY     contactX  contactZ  mid_lo   mid_hi   topPlateTop  grips\n")
        for k, ph, m in side:
            c = m["contact"]
            f.write(f"{k:5.1f} {ph:19s} {m['bottoms']['base']:+.5f} {c[0]:+.5f} {c[2]:+.5f} {m['bottoms']['mid_lo']:.4f}  {m['bottoms']['mid_hi']:.4f}  "
                    f"{m['top']:.4f}       {m['grip_y']:.4f}\n")
        f.write("\nfirst person (camera eye, the top edge's screen y in a 320x240 frame, its world y)\n")
        for k, ey, sy, ty in fp:
            f.write(f"{k:5.1f} eye {ey:.3f} screen y {sy:6.1f} world y {ty:.3f}\n")
        f.write("\npick-up (proposal), fixed side camera\n")
        for k, what, m in pick:
            c = m["contact"]
            f.write(f"{k:5.1f} {what:34s} baseY {m['bottoms']['base']:+.5f} contact X {c[0]:+.5f} Z {c[2]:+.5f} top {m['top']:.4f}\n")
        f.write("\n" + "\n".join(lines) + "\n")
    print("\n".join(lines))


# ---------------------------------------------------------------- 2. free placement: the mesh and each cell's collision
def raster(x, y, z, yaw, cx, cy, cz, ylo=0.0, yhi=1.0):     # ShieldGeom.raster: boxes (cell-local blocks)
    t = np.radians(180 - yaw)
    c, s = np.cos(t), np.sin(t)
    out = []
    for b in BOXES:
        y0, y1 = max(y + b[4] / 16 - cy, ylo), min(y + b[5] / 16 - cy, yhi)
        if y1 - y0 < 1e-6:
            continue
        for iz in range(16):
            run = -1
            for ix in range(17):
                inside = False
                if ix < 16:
                    wx, wz = cx + (ix + 0.5) / 16 - x, cz + (iz + 0.5) / 16 - z
                    lx, lz = (wx * c - wz * s) * 16, (wx * s + wz * c) * 16
                    inside = b[0] <= abs(lx) < b[1] and b[2] <= lz < b[3]
                if inside and run < 0:
                    run = ix
                elif not inside and run >= 0:
                    out.append((run / 16, y0, iz / 16, ix / 16, y1, (iz + 1) / 16))
                    run = -1
    return out


def world_boxes(x, y, z, yaw):
    """every cell's share in world coordinates (as the cells hold them), and the cells"""
    out, cells = [], []
    for cy in range(int(np.floor(y)), int(np.floor(y + 1.25 - 1e-6)) + 1):
        for cx in range(int(np.floor(x - 1)), int(np.floor(x + 1)) + 1):
            for cz in range(int(np.floor(z - 1)), int(np.floor(z + 1)) + 1):
                bs = raster(x, y, z, yaw, cx, cy, cz)
                if bs:
                    cells.append((cx, cy, cz))
                    out += [(b[0] + cx, b[1] + cy, b[2] + cz, b[3] + cx, b[4] + cy, b[5] + cz) for b in bs]
    return out, cells


def placement_sheet():
    imgs, labels = [], []
    for yaw, x, z in ((17, 0.37, 0.61), (33, 0.80, 0.14), (81, 0.52, 0.48)):
        x, z = round(x * 64) / 64, round(z * 64) / 64
        bx, cells = world_boxes(x, 0.0, z, yaw)
        m = tr(rot_y(180 - yaw), (x, 0, z))
        cam = mp.ortho((0, -1, 0), (0, 0, -1), (x, 0.6, z), 1.15)
        cv = mp.Canvas(420, 420)
        cv.boxes(cam, [(x - 2, -0.03, z - 2, x + 2, -0.01, z + 2)], colour=(70, 72, 78), alpha=1.0)
        cv.draw(MESH, cam, model=m)
        cv.boxes(cam, [(b[0], 1.30, b[2], b[3], 1.31, b[5]) for b in bx], colour=(255, 70, 70), alpha=0.5)
        im = cv.image()
        d = ImageDraw.Draw(im)
        for gx in range(int(np.floor(x - 2)), int(np.floor(x + 2)) + 2):
            a, b = proj(cam, (gx, 1.4, z - 3), 420, 420), proj(cam, (gx, 1.4, z + 3), 420, 420)
            d.line([tuple(a), tuple(b)], fill=(240, 240, 120), width=1)
        for gz in range(int(np.floor(z - 2)), int(np.floor(z + 2)) + 2):
            a, b = proj(cam, (x - 3, 1.4, gz), 420, 420), proj(cam, (x + 3, 1.4, gz), 420, 420)
            d.line([tuple(a), tuple(b)], fill=(240, 240, 120), width=1)
        o = proj(cam, (x, 1.4, z), 420, 420)
        d.ellipse([o[0] - 4, o[1] - 4, o[0] + 4, o[1] + 4], outline=(80, 255, 120), width=2)
        label(im, (6, 6), f"yaw {yaw} deg (turn {180 - yaw}), origin ({x:.4f}, {z:.4f}) in its cell; {len(cells)} cells, {len(bx)} 1px columns")
        label(im, (6, 400), "red: the cells' collision (each cell's share), yellow: block grid, green: origin")
        imgs.append(im)
        labels.append(f"{yaw} deg")
    # on a slab: side view, the foot held by the cell above reaching down into the slab's cell
    x, z, yaw, y = 0.5, 0.45, 33, 0.5
    m = tr(rot_y(180 - yaw), (x, y, z))
    cam = mp.ortho((1, 0, 0), (0, 1, 0), (x, 0.9, z), 1.1)
    cv = mp.Canvas(420, 420)
    cv.boxes(cam, [(-1.5, 0, -1.5, 2.5, 0.5, 2.5)], colour=(150, 120, 90), alpha=1.0)     # the slab, its top at 0.5
    cv.draw(MESH, cam, model=m)
    own = [(b[0], b[1] + 1, b[2], b[3], b[4] + 1, b[5]) for cx in range(-1, 2) for cz in range(-1, 2)
           for b in [(bb[0] + cx, bb[1], bb[2] + cz, bb[3] + cx, bb[4], bb[5] + cz) for bb in raster(x, y, z, yaw, cx, 1, cz, -1, 1)]]
    cv.boxes(cam, [(b[0] + 3, b[1], b[2], b[3] + 3, b[4], b[5]) for b in own], colour=(255, 70, 70), alpha=0.55)
    im = cv.image()
    d = ImageDraw.Draw(im)
    for gy in (0, 1, 2):
        a, b = proj(cam, (5, gy, z - 3), 420, 420), proj(cam, (5, gy, z + 3), 420, 420)
        d.line([tuple(a), tuple(b)], fill=(240, 240, 120), width=1)
    label(im, (6, 6), "on a bottom slab (top 0.5): base at y 0.5, the cells above hold the shape from 0.5 (reaching down into the slab's cell)")
    label(im, (6, 400), "red (behind the mesh): its collision as held, from the slab top 0.5 to 1.75; yellow: y = 1, 2")
    imgs.append(im)
    labels.append("33 deg on a slab")
    mp.tile(imgs, labels, 2, title="free placement: 1/64 block, 1 degree; collision = the turned boxes cut into cells (1 px columns)").save(OUT / "shield_free_placement.png")


# ---------------------------------------------------------------- 3. the low crouch behind the shield
def crouch_parts(feet_z):
    """the low crouch's model as boxes (LowCrouchClient: neck, body tipped BODY, legs forward LEGS), world blocks"""
    s = 0.9375 / 16

    def wy(ypx):
        return 0.9375 * (1.501 - ypx / 16) - 0.125

    out = []
    feet_z = feet_z - SHIFT * s                    # (model -z is the front: the shift forward is +z here)
    head_c = np.array([0, wy(NECK - 4), feet_z])
    out.append(("head", head_c, (8 * s, 8 * s, 8 * s), 0))
    hip_y, hip_z = NECK + 12 * np.cos(BODY), 12 * np.sin(BODY)
    body_mid = np.array([0, wy((NECK + hip_y) / 2), feet_z - hip_z / 2 * s])
    out.append(("body", body_mid, (8 * s, 12 * s, 4 * s), BODY))
    for side in (-1, 1):
        leg_top = np.array([side * 2 * s, wy(hip_y), feet_z - hip_z * s])
        d = np.array([0, -np.cos(LEGS), np.sin(LEGS)]) * 12 * s
        out.append(("leg", leg_top + d / 2, (4 * s, 12 * s, 4 * s), -LEGS))
    return out


def crouch_sheet():
    shield = tr(rot_y(180), (0, 0, 0))             # its front to +z (an attacker there), its back to -z (the player)
    feet_z = -0.45
    imgs, labels = [], []
    for name, cam in (("front, from the attacker's side", mp.ortho((0, 0, -1), (0, 1, 0), (0, 0.95, 0), 1.05)),
                      ("side", mp.ortho((1, 0, 0), (0, 1, 0), (0, 0.95, -0.2), 1.05))):
        cv = mp.Canvas(440, 440)
        cv.boxes(cam, [(-1.5, -0.02, -2, 1.5, 0, 6)], colour=(70, 72, 78), alpha=1.0)
        cv.draw(MESH, cam, model=shield)
        for n, c, size, xr in crouch_parts(feet_z):
            r = rot_x(np.degrees(xr))
            cv.boxes(cam, [(-size[0] / 2, -size[1] / 2, -size[2] / 2, size[0] / 2, size[1] / 2, size[2] / 2)],
                     colour=(240, 200, 150), model=tr(r, c), alpha=1.0 if name == "side" else 0.0)
        cv.boxes(cam, [(-0.3, 0, feet_z - 0.3, 0.3, CH, feet_z + 0.3)], colour=(255, 60, 60), alpha=0.35 if name == "side" else 0.0)
        im = cv.image()
        d = ImageDraw.Draw(im)
        for h, col, txt in ((1.25, (120, 255, 120), "shield top 1.25"), (CH, (255, 90, 90), f"low crouch box {CH}"), (EYE, (90, 200, 255), f"eye {EYE}"),
                            (1.5, (200, 200, 200), "vanilla crouch 1.5"), (1.8, (150, 150, 150), "standing 1.8")):
            a, b = proj(cam, (-1.4, h, feet_z), 440, 440), proj(cam, (1.4, h, feet_z), 440, 440)
            if name == "side":
                a, b = proj(cam, (0, h, -1.4), 440, 440), proj(cam, (0, h, 1.0), 440, 440)
            d.line([tuple(a), tuple(b)], fill=col, width=1)
            d.text((8, b[1] - 12) if name.startswith("front") else (b[0] - 150, b[1] - 12), txt, fill=col)
        # the hidden box outline seen from the front (behind the shield): dashed
        if name.startswith("front"):
            pts = [proj(cam, p, 440, 440) for p in ((-0.3, 0, feet_z), (0.3, 0, feet_z), (0.3, CH, feet_z), (-0.3, CH, feet_z))]
            for i in range(4):
                a, b = pts[i], pts[(i + 1) % 4]
                for t in np.linspace(0, 1, 16)[::2]:
                    p0, p1 = a + (b - a) * t, a + (b - a) * min(1, t + 1 / 15)
                    d.line([tuple(p0), tuple(p1)], fill=(255, 60, 60), width=2)
        else:                                       # an attacker's eye at 1.62, 3 and 6 blocks off: rays grazing the top edge
            for dist in (3.0, 6.0):
                eye = np.array([0, 1.62, dist])
                top = np.array([0, 1.25, -0.0707])
                end = eye + (top - eye) * ((eye[2] - (feet_z - 0.4)) / (eye[2] - top[2]))
                d.line([tuple(proj(cam, eye, 440, 440)), tuple(proj(cam, end, 440, 440))], fill=(255, 220, 60), width=1)
                at = top[1] + (top[1] - eye[1]) * ((top[2] - (feet_z + 0.3)) / (eye[2] - top[2]))
                d.text((8, 60 + 14 * int(dist)), f"attacker eye 1.62 at {dist:.0f}: ray at {at:.2f} over the box's front face (box top {CH})", fill=(255, 220, 60))
        label(im, (6, 6), name)
        imgs.append(im)
        labels.append(name)
    mp.tile(imgs, labels, 2, title=f"low crouch: box 0.6 x {CH} (eyes {EYE}) behind the 1.25 shield; model head top 1.165").save(OUT / "crouch_vs_shield.png")


# ---------------------------------------------------------------- 4. the vault: Vault.low on a few worlds
def stack(world, x, z, feet):
    iv = sorted((b[1], b[4]) for b in world if b[0] - 1e-4 <= x <= b[3] + 1e-4 and b[2] - 1e-4 <= z <= b[5] + 1e-4)
    top, ceil = feet, 1e9
    for lo, hi in iv:
        if hi <= top + 1e-4:
            continue
        if lo <= top + 1e-3:
            top = hi
        else:
            ceil = lo
            break
    return top, ceil


def blocked(world, box):
    return any(b[0] < box[3] and b[3] > box[0] and b[1] < box[4] and b[4] > box[1] and b[2] < box[5] and b[5] > box[2] for b in world)


def low(world, at, feet=0.0, half=0.3):          # Vault.low, looking +z
    near = far = -1
    top = feet
    probes = []
    d = half
    while d <= half + LOW_NEAR + LOW_DEPTH + 0.05:
        hi, ceil = feet, 1e9
        for c in (-0.25, 0, 0.25):
            t, cl = stack(world, at[0] + c, at[1] + d, feet)
            hi, ceil = max(hi, t), min(ceil, cl)
        probes.append((d, hi))
        riser = hi > feet + LOW_MIN
        if near < 0:
            if d > half + LOW_NEAR:
                return None, "nothing within reach", probes
            if not riser:
                d += 0.05
                continue
            near = d
        if not riser:
            far = d
            break
        if hi > feet + LOW_MAX + 0.02:
            return None, f"top {hi - feet:.2f} > {LOW_MAX}: a wall", probes
        top = max(top, hi)
        if ceil < top + CLEAR:
            return None, f"ceiling {ceil:.2f} < top + {CLEAR}", probes
        d += 0.05
    onto = far < 0
    land_at = near + half + 0.15 if onto else far + half + 0.05
    if onto:
        land_y = top
    else:
        tops = [b[4] for b in world if b[0] - 1e-4 <= at[0] <= b[3] + 1e-4 and b[2] - 1e-4 <= at[1] + land_at <= b[5] + 1e-4
                and top - 3 <= b[4] <= top + 1e-3]                                        # Vault.floorBelow
        land_y = max(tops) if tops else None
        if land_y is None or land_y > feet + LOW_MIN + 0.01:
            return None, "a drop or no floor beyond", probes
    stand = (at[0] - half + 0.01, land_y + 0.01, at[1] + land_at - half + 0.01, at[0] + half - 0.01, land_y + 1.81, at[1] + land_at + half - 0.01)
    if blocked(world, stand):
        return None, "no room to land", probes
    if blocked(world, (at[0] - half + 0.01, feet + 0.05, at[1] - half + 0.01, at[0] + half - 0.01, top + CLEAR, at[1] + half - 0.01)):
        return None, "no room to rise", probes
    end = land_at if onto else far + half
    for dd in np.arange(0, end + 1e-6, 0.1):
        c = at[1] + min(dd, end)
        if blocked(world, (at[0] - half + 0.01, top + 0.01, c - half + 0.01, at[0] + half - 0.01, top + CLEAR, c + half - 0.01)):
            return None, "something in the way over the top", probes
    return {"near": near, "far": far, "top": top, "land": (at[1] + land_at, land_y), "onto": onto, "end": end}, "ok", probes


def vault_sheet():
    floor = [(-3, -1, -3, 3, 0, 6)]
    shield_boxes, _ = world_boxes(0.0, 0.0, 0.8, 0.0)          # yaw 0, its front to the player at z < 0... (turn 180)
    cases = [("deployable shield (1.25), real cell shapes", floor + shield_boxes, shield_boxes),
             ("block + bottom slab (1.5)", floor + [(-0.5, 0, 0.6, 0.5, 1.5, 1.6)], [(-0.5, 0, 0.6, 0.5, 1.5, 1.6)]),
             ("block + top slab... 1.75 (refused)", floor + [(-0.5, 0, 0.6, 0.5, 1.75, 1.6)], [(-0.5, 0, 0.6, 0.5, 1.75, 1.6)]),
             ("shield under a 2.3 ceiling (refused)", floor + shield_boxes + [(-3, 2.3, -3, 3, 3.3, 6)], shield_boxes + [(-3, 2.3, -3, 3, 3.3, 6)])]
    imgs, labels = [], []
    for name, world, shown in cases:
        plan, why, probes = low(world, (0.0, 0.0))
        cam = mp.ortho((1, 0, 0), (0, 1, 0), (0, 1.2, 1.0), 2.0)
        cv = mp.Canvas(440, 440)
        cv.boxes(cam, [(-3, -0.05, -3, 3, 0, 6)], colour=(70, 72, 78), alpha=1.0)
        cv.boxes(cam, shown, colour=(170, 150, 120), alpha=1.0)
        if "shield" in name:
            cv.draw(MESH, cam, model=tr(rot_y(180), (0, 0, 0.8)))
        cv.boxes(cam, [(-0.3, 0, -0.3, 0.3, 1.8, 0.3)], colour=(90, 160, 255), alpha=0.35)       # the player at the start
        if plan:
            t = plan["top"]
            cv.boxes(cam, [(-0.3, t + 0.01, -0.3, 0.3, t + CLEAR, plan["end"])], colour=(80, 255, 120), alpha=0.25)
            lz, ly = plan["land"]
            cv.boxes(cam, [(-0.3, ly, lz - 0.3, 0.3, ly + 1.8, lz + 0.3)], colour=(255, 200, 60), alpha=0.35)
        im = cv.image()
        d = ImageDraw.Draw(im)
        for dd, hi in probes:
            p = proj(cam, (0, hi, dd), 440, 440)
            d.ellipse([p[0] - 1.5, p[1] - 1.5, p[0] + 1.5, p[1] + 1.5], fill=(255, 80, 80))
        label(im, (6, 6), name)
        label(im, (6, 22), (f"VAULT: top {plan['top']:.3f}, near {plan['near']:.2f}, far {plan['far']:.2f}, land z {plan['land'][0]:.2f} y {plan['land'][1]:.2f}"
                             f" ({'onto' if plan['onto'] else 'over'})") if plan else f"REFUSED: {why}")
        label(im, (6, 404), "blue: player at start; red dots: probe tops; green: crossing room (CLEAR); amber: landing box")
        imgs.append(im)
        labels.append(name)
    mp.tile(imgs, labels, 2, title=f"Vault.low: {LOW_MIN} < top <= {LOW_MAX} above the feet, near face within {LOW_NEAR}, {CLEAR} room over it; 12 ticks (0.6 s)").save(OUT / "vault_clearance.png")


if __name__ == "__main__":
    shield_order()
    placement_sheet()
    crouch_sheet()
    vault_sheet()
    print("wrote", *sorted(p.name for p in OUT2.glob("*.*")), *sorted(p.name for p in OUT.glob("*.png")))
