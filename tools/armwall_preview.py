"""Offline pictures of the 2026-11-17 slim-arm change (client/ArmThin.java), before and after, with the vanilla skin
(Steve, wide, from the 1.20.1 client jar in the Gradle cache) on the vanilla player arm boxes. The squeeze is this
file's port of ArmThin.ThinCube (x' = fixed + s (x - fixed); its WIDE/SLIM/SLEEVE_GROW are read from the source):
fixed = the side against the body outside a hand pass, the box's middle in one (PlayerRenderer.renderHand,
DeployClient.arm). Held items in third person follow vanilla translateToHand with the slim flag (+0.5 px toward the
body). Nothing here ran the game; the gadget and the guns are plain boxes standing in for the real models.

    py -3.13 tools/armwall_preview.py     -> out/armwall_20261117/

  arm_gadget_hold.png  M6S gadget hands (DeployClient.arm: the hand's end on the unit's handle), first person, and
                       the hand's end seen down the arm with the handle's middle marked: before | after
  arm_gun_grip.png     a TaCZ-style gun: first-person right hand on the grip and left hand on the handguard
                       (renderHand), the third-person aim from above with the item placed by translateToHand, and the
                       shoulder from the front (the arm against the body, no gap): before | after
  arm_numbers.txt      widths, the hand's middle in each path, the grip offsets
"""
import math
import os
import re
import sys
import zipfile
from io import BytesIO

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gadgets5_preview as g5   # its rasteriser and matrices

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "out", "armwall_20261117")
os.makedirs(OUT, exist_ok=True)
SRC = open(os.path.join(ROOT, "src/main/java/com/portvalkyrie/m6s/client/ArmThin.java"), encoding="utf-8").read()
WIDE = float(re.search(r"WIDE = ([\d.]+)f", SRC).group(1))
SLIM = float(re.search(r"SLIM = ([\d.]+)f", SRC).group(1))
GROW = float(re.search(r"SLEEVE_GROW = ([\d.]+)f", SRC).group(1))

JAR = os.path.expanduser("~/.gradle/caches/forge_gradle/minecraft_repo/versions/1.20.1/client-extra.jar")
with zipfile.ZipFile(JAR) as z:
    SKIN = np.array(Image.open(BytesIO(z.read("assets/minecraft/textures/entity/player/wide/steve.png"))).convert("RGBA"))
T, R, mul = g5.T, g5.R, g5.mul


def flat(rgb, a=255):
    t = np.zeros((1, 1, 4), np.uint8)
    t[0, 0] = tuple(rgb) + (a,)
    return t


# ---------------------------------------------------------------- the vanilla cube, the skin's layout
def cube(u, v, x, y, z, w, h, d, grow=0.0, squeeze=None):
    """ModelPart.Cube's six faces in model px (y down, the front at -z), the skin's uv (u, v: texOffs). `squeeze`:
    (s, fixed) across x, ArmThin.ThinCube's."""
    x0, y0, z0, x1, y1, z1 = x - grow, y - grow, z - grow, x + w + grow, y + h + grow, z + d + grow
    P = lambda X, Y, Z: (X, Y, Z)
    faces = [  # corners in order, uv rect (u0, v0, u1, v1) laid on them as (u0,v0) (u1,v0) (u1,v1) (u0,v1)
        ([P(x0, y0, z0), P(x1, y0, z0), P(x1, y1, z0), P(x0, y1, z0)], (u + d, v + d, u + d + w, v + d + h)),          # front
        ([P(x0, y0, z1), P(x0, y0, z0), P(x0, y1, z0), P(x0, y1, z1)], (u, v + d, u + d, v + d + h)),                  # -x side
        ([P(x1, y0, z0), P(x1, y0, z1), P(x1, y1, z1), P(x1, y1, z0)], (u + d + w, v + d, u + 2 * d + w, v + d + h)),  # +x side
        ([P(x1, y0, z1), P(x0, y0, z1), P(x0, y1, z1), P(x1, y1, z1)], (u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h)),  # back
        ([P(x0, y0, z1), P(x1, y0, z1), P(x1, y0, z0), P(x0, y0, z0)], (u + d, v, u + d + w, v + d)),                  # top (shoulder)
        ([P(x0, y1, z0), P(x1, y1, z0), P(x1, y1, z1), P(x0, y1, z1)], (u + d + w, v, u + d + 2 * w, v + d)),          # bottom (hand)
    ]
    out = []
    for pts, (a0, b0, a1, b1) in faces:
        pts = np.array(pts, float)
        if squeeze:
            s, f = squeeze
            pts[:, 0] = f + s * (pts[:, 0] - f)
        k = 16 / 64
        out.append((pts, [(a0 * k, b0 * k), (a1 * k, b0 * k), (a1 * k, b1 * k), (a0 * k, b1 * k)]))
    return out


def squeeze_for(right, grow, hand_pass, minx, maxx):
    """ArmThin.ThinCube: scale and fixed point"""
    drawn = maxx - minx + 2 * grow
    s = (drawn - (WIDE - SLIM)) / drawn
    fixed = (minx + maxx) / 2 if hand_pass else (maxx + grow if right else minx - grow)
    return s, fixed


def arm_parts(right, thin, hand_pass):
    """the arm and its sleeve as the wide model builds them (PlayerModel.createMesh, slim=false), squeezed or not"""
    minx, maxx = (-3, 1) if right else (-1, 3)
    u, v, su, sv = (40, 16, 40, 32) if right else (32, 48, 48, 48)
    out = []
    for (uu, vv, g) in ((u, v, 0.0), (su, sv, GROW)):
        sq = squeeze_for(right, g, hand_pass, minx, maxx) if thin else None
        out += [(p, uv, g > 0) for p, uv in cube(uu, vv, minx, -2, -2, WIDE, 12, 4, g, sq)]
    return out


def place(parts, M, tex=SKIN):
    """model px -> the scene (M takes blocks), as rasteriser quads"""
    q = []
    for pts, uv, *_ in parts:
        P = np.c_[pts / 16, np.ones(4)] @ M.T
        q.append((P[:, :3], tex, uv, False))
    return q


def box(lo, hi, rgb, M):
    """a plain box in px, M takes blocks"""
    return g5.solid(lo, hi, rgb, M)


def part_matrix(pivot, xr=0.0, yr=0.0, zr=0.0):
    """ModelPart.translateAndRotate: T(pivot) Rz Ry Rx (radians)"""
    return mul(T(*[c / 16 for c in pivot]), R("z", math.degrees(zr)), R("y", math.degrees(yr)), R("x", math.degrees(xr)))


def label(img, text, xy=(8, 6), col=(235, 235, 235)):
    ImageDraw.Draw(img).text(xy, text, fill=col)
    return img


def pair(title, rows, w, h):
    """rows of (caption, before image, after image) -> one sheet"""
    pad = 26
    sheet = Image.new("RGB", (2 * w + 3 * 8, len(rows) * (h + pad) + 34), (14, 16, 22))
    d = ImageDraw.Draw(sheet)
    d.text((8, 8), title, fill=(255, 255, 255))
    d.text((8 + w // 2 - 20, 20), "BEFORE (4 px)", fill=(255, 190, 120))
    d.text((16 + w + w // 2 - 20, 20), "AFTER (3 px)", fill=(140, 230, 160))
    for i, (cap, a, b) in enumerate(rows):
        y = 34 + i * (h + pad)
        d.text((8, y + 4), cap, fill=(200, 200, 210))
        sheet.paste(a, (8, y + pad - 6))
        sheet.paste(b, (16 + w, y + pad - 6))
    return sheet


def mark(img, pt_cam_px, col=(255, 60, 60), r=4):
    x, y = pt_cam_px
    ImageDraw.Draw(img).ellipse((x - r, y - r, x + r, y + r), outline=col, width=2)
    return img


def project(view, p, w, h, fov=None, scale=None):
    c = view @ np.array([p[0], p[1], p[2], 1.0])
    if fov:
        f = 1 / math.tan(math.radians(fov) / 2)
        return (w / 2 + c[0] / -c[2] * f * h / 2, h / 2 - c[1] / -c[2] * f * h / 2)
    return (w / 2 + c[0] * scale, h / 2 - c[1] * scale)


# ---------------------------------------------------------------- 1. the gadget hold (DeployClient.arm)
def gadget_arm(right, thin, hand_pass=True):
    """DeployClient.arm: the part at PartPose.ZERO, ps.translate(-cx, -9.5 px, 0), cx 1 px for the wide model (the
    narrowed one is squeezed about that same middle in the hand pass). Returns quads in the hand's frame (px -> blocks)."""
    cx = (-1 if right else 1) / 16
    return mul(T(-cx, -9.5 / 16, 0))


def hand_frame(hand, toward_shoulder, right, thin):
    """the hand's frame for DeployClient.arm-style drawing: +y from the shoulder to the hand, the hand's end at `hand`"""
    y = np.array(hand, float) - np.array(toward_shoulder, float)
    y /= np.linalg.norm(y)
    xax = np.cross(y, np.array([0, 0, 1.0]))
    xax /= np.linalg.norm(xax)
    if right:
        xax = -xax
    zax = np.cross(xax, y)
    Rm = np.eye(4)
    Rm[:3, 0], Rm[:3, 1], Rm[:3, 2] = xax, y, zax
    return mul(T(*hand), Rm, gadget_arm(right, thin))


def gadget_scene(thin):
    """both hands on a unit held low in front (its handles on its sides, each hand's end on a handle), the hand pass's
    camera at the origin looking -z (70 degrees)"""
    q = []
    unit_c = np.array([0.0, -0.26, -0.70])
    q += box((-4, -3, -1.5), (4, 3, 1.5), (120, 128, 140), T(*unit_c))          # the unit
    grips = []
    for right in (True, False):
        sx = 1 if right else -1
        handle = unit_c + np.array([sx * 5.0 / 16, -1.0 / 16, 0])
        q += box((-1, -0.6, -0.6), (1, 0.6, 0.6), (200, 150, 60), T(*(unit_c + np.array([sx * 4.6 / 16, -1.0 / 16, 0]))))
        grips.append(handle)
        shoulder = handle + np.array([sx * 0.30, -0.55, 0.30])
        q += place(arm_parts(right, thin, True), hand_frame(handle, shoulder, right, thin))
    return q, grips


def end_on(thin, right=True):
    """the hand's end looking down the arm (from the handle toward the shoulder), the handle's middle marked"""
    M = gadget_arm(right, thin)
    q = place(arm_parts(right, thin, True), M)
    q += box((-0.6, 0.5, -3), (0.6, 1.7, 3), (200, 150, 60), np.eye(4))   # the handle bar across the hand's end
    return q


# ---------------------------------------------------------------- 2. the gun grip
def fp_gun_scene(thin):
    """TaCZ's arms are drawn by PlayerRenderer.renderHand at the gun's righthand_pos / lefthand_pos: the grip was fitted
    to the wide hand's middle. Here a rifle stand-in low in the hand pass, the right hand's end on the pistol grip,
    the left one on the handguard; the grip and the handguard run through the fists."""
    q = []
    gun = T(0.14, -0.20, -0.95)
    q += box((-1, -1.2, -16), (1, 1.2, 3), (60, 62, 66), gun)          # receiver + barrel
    q += box((-1.4, -2.4, -11), (1.4, -1.2, -4), (80, 80, 86), gun)    # the handguard
    grips = []
    for right, at, sh in ((True, (0, -3.6, 1.6), (0.30, -0.45, 0.45)), (False, (0, -2.6, -7.0), (-0.45, -0.40, 0.40))):
        hand = (gun @ np.array([at[0] / 16, at[1] / 16, at[2] / 16, 1]))[:3]
        grips.append(hand)
        if right:   # the pistol grip, 1.8 px wide, down through the fist
            q += box((-0.9, -6.5, 0.8), (0.9, -1.2, 2.6), (40, 40, 44), gun)
        q += place(arm_parts(right, thin, True), hand_frame(hand, hand + np.array(sh), right, thin))
    return q, grips


def body_quads(M):
    """the body box (vanilla 8x12x4 at the origin), the skin's uv"""
    return place([(p, uv) for p, uv in cube(16, 16, -4, 0, -2, 8, 12, 4)], M)


def tp_aim(thin):
    """third person, the bow-like aim (xRot -pi/2, yRot -0.1 / +0.42): the item origin put by translateToHand (the slim
    flag on the narrowed model: pivot x + 0.5 px for that) and ItemInHandLayer's (rotX -90, rotY 180, (1/16, 2/16,
    -10/16)); the hand's middle on the body (-1 px wide, -0.5 px narrowed)"""
    F = np.diag([-1.0, -1.0, 1.0, 1.0])   # the entity renderer's flip (model y down -> world up)
    q = body_quads(F)
    pts = []
    for right, xr, yr in ((True, -math.pi / 2, -0.1), (False, -math.pi / 2, 0.42)):
        pivot = (-5, 2, 0) if right else (5, 2, 0)
        A = mul(F, part_matrix(pivot, xr, yr))
        q += place(arm_parts(right, thin, False), A)
        if right:
            shift = 0.5 if thin else 0.0     # translateToHand, slim: x += 0.5 (right arm)
            H = mul(F, part_matrix((pivot[0] + shift, pivot[1], pivot[2]), xr, yr), R("x", -90), R("y", 180),
                    T(1 / 16, 2 / 16, -10 / 16))
            pts.append(H @ np.array([0, 0, 0, 1.0]))
            pts.append(A @ np.array([(-0.5 if thin else -1) / 16, 10 / 16, 0, 1.0]))
    return q, pts


def tp_shoulder(thin):
    """the shoulder from the front, arms down: against the body, no gap"""
    F = np.diag([-1.0, -1.0, 1.0, 1.0])
    q = body_quads(F)
    for right in (True, False):
        pivot = (-5, 2, 0) if right else (5, 2, 0)
        q += place(arm_parts(right, thin, False), mul(F, part_matrix(pivot, 0, 0, 0.0)))
    return q


# ---------------------------------------------------------------- the sheets
def main():
    W, H = 420, 300
    lines = ["ArmThin numbers (model px; right arm; WIDE %.0f, SLIM %.0f, sleeve grow %.2f)" % (WIDE, SLIM, GROW)]
    for hp in (False, True):
        for g, name in ((0.0, "arm"), (GROW, "sleeve")):
            s, f = squeeze_for(True, g, hp, -3, 1)
            lo, hi = f + s * (-3 - g - f), f + s * (1 + g - f)
            lines.append("  %-6s %-22s s=%.4f fixed=%+.2f  drawn x %+.3f..%+.3f (width %.3f)" % (
                name, "hand pass (centred)" if hp else "on the body (flush)", s, f, lo, hi, hi - lo))
    lines.append("  wide hand middle -1.00; slim skin -0.50; narrowed: on the body -0.50 (= slim), in a hand pass -1.00 (= wide)")
    lines.append("  third-person item: translateToHand slim branch moves the pivot +0.5 px -> the item at -0.5, the hand's middle")
    lines.append("  DeployClient third-person nail gun: +0.5 px for a slim-shaped arm (was always at -1)")

    # 1. the gadget hold
    rows = []
    view = np.eye(4)
    for cap in ("first person: both hands on the unit's handles (DeployClient.arm)",):
        imgs = []
        for thin in (False, True):
            q, grips = gadget_scene(thin)
            im = g5.render(q, W, H, view, proj=70)
            for gp in grips:
                mark(im, project(view, gp, W, H, fov=70))
            imgs.append(im)
        rows.append((cap, *imgs))
    imgs = []
    for thin in (False, True):
        q = end_on(thin)
        v = mul(T(0, 0, -20), R("x", 90))   # looking up the arm (from +y toward -y)
        im = g5.render(q, W, H, v, scale=H * 3.4)
        mark(im, project(v, (0, 1.1 / 16, 0), W, H, scale=H * 3.4), r=5)
        # the hand's outline width, in px
        imgs.append(label(im, "hand end, looking up the arm; red = handle middle"))
    rows.append(("the hand's end down the arm: the handle in the middle before and after", *imgs))
    pair("M6S gadget hold - slim arms (ArmThin), offline render, Steve skin", rows, W, H).save(os.path.join(OUT, "arm_gadget_hold.png"))

    # 2. the gun grip
    rows = []
    imgs = []
    for thin in (False, True):
        q, grips = fp_gun_scene(thin)
        im = g5.render(q, W, H, view, proj=70)
        for gp in grips:
            mark(im, project(view, gp, W, H, fov=70))
        imgs.append(im)
    rows.append(("first person, TaCZ-style: right hand on the grip, left under the handguard (renderHand)", *imgs))
    imgs = []
    for thin in (False, True):
        q, pts = tp_aim(thin)
        hand = pts[1][:3]
        v = g5.ortho(180, 0, hand)
        sc = H * 1.3
        im = g5.render(q, W, H, v, scale=sc)
        mark(im, project(v, pts[1][:3], W, H, scale=sc), col=(80, 200, 255), r=9)
        mark(im, project(v, pts[0][:3], W, H, scale=sc), col=(255, 60, 60), r=5)
        imgs.append(label(im, "right hand's end from the front; blue = hand middle, red = item origin"))
    rows.append(("third person aim: the item put by translateToHand (+0.5 px with the slim flag) stays in the hand's middle", *imgs))
    imgs = []
    for thin in (False, True):
        q = tp_shoulder(thin)
        v = g5.ortho(180, 0, (0.30, -0.25, 0))
        imgs.append(label(g5.render(q, W, H, v, scale=H * 1.1), "front, right shoulder: the arm stays on the body"))
    rows.append(("third person / First Person body: shoulder against the body", *imgs))
    pair("Gun grip - slim arms (ArmThin), offline render, Steve skin", rows, W, H).save(os.path.join(OUT, "arm_gun_grip.png"))

    open(os.path.join(OUT, "arm_numbers.txt"), "w", encoding="utf-8").write("\n".join(lines) + "\n")
    print("\n".join(lines))
    print("wrote", OUT)


if __name__ == "__main__":
    main()
