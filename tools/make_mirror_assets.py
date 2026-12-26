"""Mira's Black Mirror (2026-11-16, free placement): the assets that are NOT the original mesh (that one is
tools/make_mesh_assets.py's).

    py -3.13 tools/make_mirror_assets.py

Writes, under src/main/resources/assets/m6s:
  blockstates/black_mirror.json            12 parts, one per wall (facing and the glass change nothing of the block's own model)
  models/block/black_mirror_<wall>.json    no elements, only that wall's particle texture: a mirror's cells are drawn
                                           by their block entity (client/MirrorRenderer), because the window can be
                                           anywhere on the wall and no fixed set of models has every cut
  models/item/black_mirror.json            no model in a hand (the mesh is drawn there), the icon elsewhere
  textures/item/black_mirror.png           the 16 px icon, drawn from the shipped mesh
  textures/mesh/mira_glass.png             the whole one-way pane seen from in front: dark smoked glass with a faint sheen
  textures/mesh/mira_glass_cracked.png     the cracked pane, both sides: the same dark glass gone milky round three
                                           impacts, the crack network in it, opaque
and the mirror's own lines in lang/ko_kr.json and en_us.json (the s17_* subtitles are tools/make_sound17.py's).

Neither glass texture is part of the original (the source has no glass material: its three window slabs carry a brown
board diffuse, which is not drawn any more). Both are drawn here, seeded: the same files every run. The old crack sheet
laid over the brown board (textures/mesh/mira_crack.png) is removed.
"""
import json
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mesh_preview as mp

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources/assets/m6s"
JAVA = ROOT / "src/main/java/com/portvalkyrie/m6s"

_src = (JAVA / "siege/BlackMirror.java").read_text(encoding="utf-8")
HALF_W = float(re.search(r"HALF_W = ([\d.]+)", _src).group(1))
HALF_H = float(re.search(r"HALF_H = ([\d.]+)", _src).group(1))
_block = (JAVA / "siege/BlackMirrorBlock.java").read_text(encoding="utf-8")
WALLS = [w.strip().lower() for w in re.search(r"enum Wall implements StringRepresentable \{\s*([A-Z_,\s]+);", _block).group(1).replace("\n", " ").split(",")]
assert WALLS[-1] == "steel" and len(WALLS) == 12, WALLS


def dump(path, d):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(d, separators=(",", ":")), encoding="utf-8")


def lang_dump(path, d):
    """as the mod's lang files are kept: one space of indent, CRLF, no newline at the end"""
    with open(path, "wb") as f:
        f.write(json.dumps(d, ensure_ascii=False, indent=1).replace("\n", "\r\n").encode("utf-8"))


def particle(wall):
    return "m6s:block/reinforced_edge" if wall == "steel" else f"m6s:block/{wall}_0"


def blocks():
    parts = []
    for wall in WALLS:
        dump(RES / f"models/block/black_mirror_{wall}.json", {"textures": {"particle": particle(wall)}})
        parts.append({"when": {"wall": wall}, "apply": {"model": f"m6s:block/black_mirror_{wall}"}})
    dump(RES / "blockstates/black_mirror.json", {"multipart": parts})
    gone = [p for p in (RES / "models/block").glob("black_mirror_*_*.json") if p.stem.rsplit("_", 1)[1] in ("left", "right")]
    for p in gone:
        p.unlink()
    print(f"   blockstates/black_mirror.json: {len(parts)} parts, {len(WALLS)} particle models ({len(gone)} cut models of the two-cell mirror removed)")


def item():
    # as the shield kit, the armour pack and the Kona station: nothing in a hand (the mesh is drawn there), the icon elsewhere
    flat = {"parent": "minecraft:item/generated", "textures": {"layer0": "m6s:item/black_mirror"}}
    dump(RES / "models/item/black_mirror.json", {"loader": "forge:separate_transforms", "base": {"parent": "m6s:item/reinforcement_empty"},
                                                   "perspectives": {"gui": flat, "ground": flat, "fixed": flat}})
    mesh = mp.Mesh(RES / "meshes/mira_mirror.m6mesh")
    c = (mesh.min + mesh.max) / 2
    cam = mp.ortho((-0.45, -0.3, -0.75), (0, 1, 0), c, float(np.max(mesh.max - mesh.min)) * 0.5)      # from behind: the canister's side
    cv = mp.Canvas(256, 256, bg=(0, 0, 0))
    cv.draw(mesh, cam)
    rgb = np.asarray(cv.image(), np.float64)
    a = np.isfinite(cv.z).astype(np.float64)
    rgb = np.clip(rgb * 1.9 + 14, 0, 255)                   # dark gear on a dark slot: lifted so it reads at 16 px (as the other mesh icons)
    big = np.dstack([rgb * a[..., None], a * 255]).reshape(16, 16, 16, 16, 4).mean((1, 3))
    al = big[..., 3:4]
    px = np.where(al > 0, big[..., :3] * 255 / np.maximum(al, 1e-6), 0)
    Image.fromarray(np.dstack([px, np.where(al > 96, 255, 0)]).astype(np.uint8), "RGBA").save(RES / "textures/item/black_mirror.png")
    print("   textures/item/black_mirror.png (16 px, from the mesh)")


W, H = 768, 256                                              # one picture across the whole window (about its 3 : 1)


def dark_glass(rng):
    """smoked one-way glass: near black with a cold tint, a little lighter at the top, a soft diagonal sheen, fine grain"""
    y = np.linspace(0, 1, H)[:, None]
    x = np.linspace(0, 1, W)[None, :]
    base = np.array([24, 28, 35], np.float64)
    top = np.array([40, 46, 56], np.float64)
    img = base + (top - base) * (1 - y)[..., None] ** 1.6
    img = np.broadcast_to(img, (H, W, 3)).copy()
    d = (x * 3.0 + y * 1.0) / 4.0                            # the sheen: a broad band and a thin one, along the diagonal
    for at, width, k in ((0.30, 0.07, 0.22), (0.43, 0.015, 0.16), (0.78, 0.04, 0.10)):
        band = np.exp(-((d - at) / width) ** 2)
        img += band[..., None] * k * np.array([90, 100, 112])
    img += rng.normal(0, 1.6, (H, W, 1))
    return img


def glass():
    rng = np.random.default_rng(42501503868)
    img = dark_glass(rng)
    # the edge the frame grips: a darker rim a few pixels in
    rim = np.zeros((H, W))
    rim[:6, :] = rim[-6:, :] = 1
    rim[:, :6] = rim[:, -6:] = 1
    img *= 1 - 0.35 * rim[..., None]
    (RES / "textures/mesh").mkdir(parents=True, exist_ok=True)
    Image.fromarray(np.dstack([np.clip(img, 0, 255), np.full((H, W), 255)]).astype(np.uint8), "RGBA").save(RES / "textures/mesh/mira_glass.png")
    print(f"   textures/mesh/mira_glass.png ({W} x {H}, opaque, mean {img.mean():.0f}/255)")


def cracked():
    """The same dark glass after a melee hit: three impacts, each a milky crushed star (the glass gone white round it) with
    radial cracks and rings between them, and a fine network of cracks between the impacts; every crack a light line
    with a dark one beside it (the edge catching light, the shadow under it). Opaque: neither side is seen through."""
    rng = np.random.default_rng(42501503869)
    img = dark_glass(rng)
    hits = [(0.50 * W, 0.46 * H), (0.17 * W, 0.60 * H), (0.83 * W, 0.38 * H)]
    yy, xx = np.mgrid[0:H, 0:W]
    milk = np.zeros((H, W))
    for hx, hy in hits:
        r = np.hypot(xx - hx, yy - hy)
        milk = np.maximum(milk, np.exp(-(r / 46) ** 1.5) * 0.85 + np.exp(-(r / 120) ** 2) * 0.18)
    frost = np.array([150, 156, 164], np.float64)
    img = img * (1 - milk[..., None]) + frost * milk[..., None]
    light = Image.new("L", (W, H), 0)
    shade = Image.new("L", (W, H), 0)
    dl, ds = ImageDraw.Draw(light), ImageDraw.Draw(shade)

    def line(pts, width, k=255):
        dl.line(pts, fill=k, width=width)
        ds.line([(x + 1, y + 1) for x, y in pts], fill=200, width=width)

    for hx, hy in hits:
        n = int(rng.integers(14, 19))
        rays = []
        for ang in np.sort(rng.uniform(0, 2 * np.pi, n)):
            pts, x, y, a = [(hx, hy)], hx, hy, ang
            reach, gone = rng.uniform(0.4, 1.0) * W * 0.42, 0.0
            while gone < reach and -20 < x < W + 20 and -20 < y < H + 20:
                step = rng.uniform(10, 24)
                a += rng.normal(0, 0.15)
                x, y = x + np.cos(a) * step, y + np.sin(a) * step
                gone += step
                pts.append((x, y))
                if rng.random() < 0.14 and gone > 30:
                    bx, by, ba = x, y, a + rng.choice([-1, 1]) * rng.uniform(0.4, 0.9)
                    bp = [(bx, by)]
                    for _ in range(int(rng.integers(2, 6))):
                        s2 = rng.uniform(8, 20)
                        ba += rng.normal(0, 0.2)
                        bx, by = bx + np.cos(ba) * s2, by + np.sin(ba) * s2
                        bp.append((bx, by))
                    line(bp, 1, 190)
            line(pts, 2)
            rays.append(pts)
        for ring in (1, 2, 3, 5, 7):
            for i in range(n):
                a_, b_ = rays[i], rays[(i + 1) % n]
                if ring < len(a_) and ring < len(b_) and rng.random() < 0.75:
                    line([a_[ring], b_[ring]], 1, 210)
    for _ in range(70):                                      # the network between the impacts: short wandering cracks
        x, y, a = rng.uniform(0, W), rng.uniform(0, H), rng.uniform(0, 2 * np.pi)
        pts = [(x, y)]
        for _ in range(int(rng.integers(3, 8))):
            a += rng.normal(0, 0.5)
            x, y = x + np.cos(a) * rng.uniform(8, 22), y + np.sin(a) * rng.uniform(8, 22)
            pts.append((x, y))
        line(pts, 1, 150)
    L = np.asarray(light.filter(ImageFilter.GaussianBlur(0.6)), np.float64) / 255
    S = np.asarray(shade.filter(ImageFilter.GaussianBlur(0.8)), np.float64) / 255
    img = img * (1 - 0.55 * S[..., None])                    # the shadow beside each crack, then the crack's light edge
    img = img * (1 - 0.85 * L[..., None]) + np.array([228, 232, 238]) * (0.85 * L[..., None])
    Image.fromarray(np.dstack([np.clip(img, 0, 255), np.full((H, W), 255)]).astype(np.uint8), "RGBA").save(RES / "textures/mesh/mira_glass_cracked.png")
    old = RES / "textures/mesh/mira_crack.png"
    if old.exists():
        old.unlink()
    print(f"   textures/mesh/mira_glass_cracked.png ({W} x {H}, opaque, milky {milk.mean():.0%}, cracks {(L > 0.2).mean():.1%}); mira_crack.png removed")


LANG = {
    "ko_kr": {
        "item.m6s.black_mirror": "일방향 거울",
        "block.m6s.black_mirror": "일방향 거울",
        "hud.m6s.gauge.black_mirror": "일방향 거울 설치",
        "hud.m6s.gauge.mirror_eject": "일방향 거울 유리 사출",
        "hud.m6s.interact.mirror_eject": "[%s] 일방향 거울 유리 사출",
        "message.m6s.gadget.mirror_cancelled": "일방향 거울 설치 취소",
        "message.m6s.gadget.mirror_wall": "여기엔 못 달아요 · 부술 수 있는 벽이나 강화벽에, 틀 전체가 벽에 닿아야 해요 (문·창문·빈 곳은 안 돼요)",
        "message.m6s.gadget.mirror_no_room": "벽 앞에 틀을 댈 자리가 없어요",
        "message.m6s.gadget.mirror_thick": "벽 뒤가 막혀 있어요 · 한 칸 두께 벽에만 달 수 있어요",
        "message.m6s.gadget.mirror_overlap": "다른 일방향 거울의 틀과 겹쳐요",
        "message.m6s.gadget.mirror_glass": "일방향 거울 유리·틀에는 퓨즈 집속탄만 붙어요 · 옆 벽에 붙이세요",
        "message.m6s.gadget.mirror_open": "유리가 빠진 창에는 아무것도 못 붙여요",
        "tooltip.m6s.black_mirror.use": "벽에 다는 창 · 단 쪽에서만 반대편이 보여요 (가로 1.5칸 × 세로 0.5칸, 벽 위 아무 위치)",
        "tooltip.m6s.black_mirror.warn": "근접 공격이나 런처 직격을 맞으면 금이 가서 양쪽 다 안 보여요 · 총알은 계속 막아요",
        "tooltip.m6s.black_mirror.detail1": "부술 수 있는 벽이나 강화벽을 보고 우클릭을 3초 꾹 · 조준한 곳에 그대로 달려요",
        "tooltip.m6s.black_mirror.detail2": "뒤쪽 아래 용기를 상호작용 키로 1초 조작하거나 쏘면 유리가 빠져 양쪽으로 열린 창이 돼요 · 틀과 벽은 남아요",
        "tooltip.m6s.black_mirror.detail3": "달린 벽이 폭약으로 뚫리면 거울도 같이 부서져요 · 라운드가 끝나면 벽으로 돌아가요",
    },
    "en_us": {
        "item.m6s.black_mirror": "Black Mirror",
        "block.m6s.black_mirror": "Black Mirror",
        "hud.m6s.gauge.black_mirror": "Placing the Black Mirror",
        "hud.m6s.gauge.mirror_eject": "Ejecting the Black Mirror's glass",
        "hud.m6s.interact.mirror_eject": "[%s] Eject the Black Mirror's glass",
        "message.m6s.gadget.mirror_cancelled": "Black Mirror not placed",
        "message.m6s.gadget.mirror_wall": "Not here: it needs a breakable or reinforced wall under the whole frame (no door, window or gap)",
        "message.m6s.gadget.mirror_no_room": "No room for the frame in front of that wall",
        "message.m6s.gadget.mirror_thick": "Blocked behind: it only goes into a wall one block thick",
        "message.m6s.gadget.mirror_overlap": "It would overlap another Black Mirror's frame",
        "message.m6s.gadget.mirror_glass": "Only a Fuze cluster charge goes on a Black Mirror's glass or frame: put it on the wall beside it",
        "message.m6s.gadget.mirror_open": "Nothing goes on a window whose glass is out",
        "tooltip.m6s.black_mirror.use": "A window set into a wall · seen through only from the side it was put in (1.5 x 0.5 blocks, anywhere on the wall)",
        "tooltip.m6s.black_mirror.warn": "A melee hit or a direct launcher round cracks it: opaque from both sides · it still stops bullets",
        "tooltip.m6s.black_mirror.detail1": "Look at a breakable or reinforced wall and hold right click for 3 s · it goes where you aim",
        "tooltip.m6s.black_mirror.detail2": "Work the canister at the bottom of its back (interact key, 1 s) or shoot it: the glass is thrown out, an open window both ways · frame and wall stay",
        "tooltip.m6s.black_mirror.detail3": "It goes with its wall when a charge opens it · back to wall when the round ends",
    },
}

# the new sound events' subtitles (make_sound17.py's WIRED has them too; written here so that it need not be run, which
# would encode every ogg again)
SUBTITLES = {
    "ko_kr": {"s17_mirror_eject_piston": "일방향 거울 압력 해제", "s17_mirror_eject_a": "일방향 거울 유리 사출",
              "s17_mirror_eject_b": "일방향 거울 유리 사출", "s17_mirror_eject_c": "일방향 거울 유리 사출", "s17_mirror_eject_d": "일방향 거울 유리 사출"},
    "en_us": {"s17_mirror_eject_piston": "Black Mirror pressure released", "s17_mirror_eject_a": "Black Mirror glass ejected",
              "s17_mirror_eject_b": "Black Mirror glass ejected", "s17_mirror_eject_c": "Black Mirror glass ejected", "s17_mirror_eject_d": "Black Mirror glass ejected"},
}


def lang():
    for name, add in LANG.items():
        path = RES / f"lang/{name}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        subs = {k: v for k, v in d.items() if k.startswith("subtitles.m6s.s17_")}
        subs.update({f"subtitles.m6s.{k}": v for k, v in SUBTITLES[name].items()})
        out = {k: v for k, v in d.items() if not k.startswith("subtitles.m6s.s17_") and k not in add}
        out.update(add)
        out.update(subs)                                     # (they stay last, as make_sound17 leaves them)
        lang_dump(path, out)
    print("   lang: ko_kr, en_us")


if __name__ == "__main__":
    which = sys.argv[1:] or ["blocks", "item", "glass", "cracked", "lang"]
    for w in which:
        {"blocks": blocks, "item": item, "glass": glass, "cracked": cracked, "lang": lang}[w]()
