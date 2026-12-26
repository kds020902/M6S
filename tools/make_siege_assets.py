"""Generate M6S's assets: breakable block textures (4 crack stages each), blockstates and models, the R6 barricade
panel, steel and the two-block shield, gadget item icons, the hostage's GeckoLib model / texture / animations,
lang entries, sounds.json and the tacz:bullet_ignore tag (wood and barricades let bullets through).
Writes into src/main/resources/.
Usage: make_siege_assets.py
"""
import json
import math
import os
import random
import zipfile

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources")
NS = "m6s"
A = os.path.join(RES, "assets", NS)
WOOD = ["drywall_white", "drywall_cream", "drywall_sage", "drywall_blue", "wallpaper_red", "wallpaper_green", "siding_white",
        "siding_blue", "floor_oak", "floor_walnut", "wood_hatch"]
CONCRETE = ["concrete_wall", "brick_wall", "cinder_wall"]
for sub in ("textures/block", "textures/item", "textures/entity", "models/block", "models/item", "blockstates", "geo/entity",
            "animations/entity", "lang"):
    os.makedirs(os.path.join(A, *sub.split("/")), exist_ok=True)


def clamp(c):
    return tuple(max(0, min(255, int(v))) for v in c)


def noisy(base, n, rnd):
    d = rnd.randint(-n, n)
    return clamp((base[0] + d, base[1] + d, base[2] + d)) + (255,)


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


# ---------------------------------------------------------------- base textures (16x16)
def tex_plaster(base, seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy(base, 5, rnd))
    for _ in range(6):
        x, y = rnd.randint(0, 15), rnd.randint(0, 15)
        im.putpixel((x, y), clamp(mix(base, (0, 0, 0), 0.12)) + (255,))
    return im


def tex_wallpaper(base, accent, seed, stripes=True):
    rnd = random.Random(seed)
    im = tex_plaster(base, seed)
    for y in range(16):
        for x in range(16):
            if stripes and x % 8 in (0, 5):
                im.putpixel((x, y), noisy(mix(base, accent, 0.55), 3, rnd))
            if not stripes and (x + 2 * (y // 8)) % 8 == 3 and y % 8 in (2, 3, 4):
                im.putpixel((x, y), noisy(accent, 3, rnd))
    for (x, y) in ((2, 3), (6, 11), (10, 3), (14, 11)):
        if stripes:
            im.putpixel((x, y), clamp(accent) + (255,))
    return im


def tex_siding(base, seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        row = y % 4
        f = 1.0 - row * 0.05
        for x in range(16):
            c = clamp(mix(base, (0, 0, 0), 0.32)) if row == 3 else clamp(tuple(v * f for v in base))
            im.putpixel((x, y), noisy(c, 4, rnd))
    for x in (5, 13):  # nail heads
        im.putpixel((x, 1), clamp(mix(base, (0, 0, 0), 0.4)) + (255,))
    return im


def tex_planks(base, seed, hatch=False):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        row, plank = y % 4, y // 4
        tone = 1.0 + (plank % 2) * 0.07 - (plank == 2) * 0.05
        joint = (5 + plank * 6) % 16
        for x in range(16):
            c = tuple(v * tone for v in base)
            if row == 3 or x == joint:
                c = mix(c, (0, 0, 0), 0.38)
            elif rnd.random() < 0.18:
                c = mix(c, (0, 0, 0), 0.12)
            im.putpixel((x, y), noisy(c, 4, rnd))
    if hatch:
        d = ImageDraw.Draw(im)
        frame = clamp(mix(base, (0, 0, 0), 0.5)) + (255,)
        d.rectangle([0, 0, 15, 15], outline=frame)
        d.rectangle([6, 6, 9, 7], fill=(60, 60, 64, 255))  # recessed pull handle
        d.point((6, 6), fill=(150, 150, 156, 255))
    return im


def tex_concrete(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    base = (146, 146, 143)
    for y in range(16):
        for x in range(16):
            c = base if rnd.random() > 0.08 else (116, 116, 114)
            im.putpixel((x, y), noisy(c, 6, rnd))
    for _ in range(4):
        x, y = rnd.randint(1, 14), rnd.randint(1, 14)
        im.putpixel((x, y), (92, 92, 90, 255))
    return im


def tex_brick(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    mortar = (176, 168, 156)
    for y in range(16):
        row = y // 4
        for x in range(16):
            off = 4 if row % 2 else 0
            if y % 4 == 3 or (x + off) % 8 == 7:
                im.putpixel((x, y), noisy(mortar, 5, rnd))
            else:
                bi = ((x + off) // 8 + row * 3) % 5
                base = [(150, 70, 52), (138, 62, 46), (160, 82, 60), (128, 58, 44), (146, 74, 56)][bi]
                im.putpixel((x, y), noisy(base, 7, rnd))
    return im


def tex_cinder(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        row = y // 8
        for x in range(16):
            off = 8 if row % 2 else 0
            if y % 8 == 7 or (x + off) % 16 == 15:
                im.putpixel((x, y), noisy((150, 148, 140), 4, rnd))
            else:
                c = (128, 128, 126) if rnd.random() > 0.15 else (104, 104, 102)
                im.putpixel((x, y), noisy(c, 6, rnd))
    return im


def tex_steel(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (86, 90, 96) if (x // 4 + y // 8) % 2 else (94, 98, 104)
            im.putpixel((x, y), noisy(c, 3, rnd))
    d = ImageDraw.Draw(im)
    d.line([(0, 7), (15, 7)], fill=(60, 63, 68, 255))
    d.line([(0, 8), (15, 8)], fill=(120, 124, 130, 255))
    for x, y in ((1, 1), (14, 1), (1, 14), (14, 14), (7, 1), (7, 14)):
        d.point((x, y), fill=(156, 160, 166, 255))
    for x in range(16):  # yellow/black hazard edge
        if (x // 2) % 2 == 0:
            im.putpixel((x, 15), (200, 170, 40, 255))
    return im


def crack(im, stage, kind, seed):
    """Overlay cracks for stage 1..3 (each stage keeps the earlier cracks and adds more)."""
    if stage == 0:
        return im
    im = im.copy()
    px = im.load()
    rnd = random.Random(seed)
    for s in range(1, stage + 1):
        for _ in range(2 if s < 3 else 3):
            x, y = rnd.uniform(3, 12), rnd.uniform(3, 12)
            a = rnd.uniform(0, math.tau)
            for _ in range(rnd.randint(5, 9) + s * 2):
                xi, yi = int(x) % 16, int(y) % 16
                if px[xi, yi][3] > 0:
                    c = px[xi, yi]
                    dark = (0.45 if kind == "wood" else 0.5) + 0.1 * s
                    px[xi, yi] = clamp(mix(c, (20, 14, 10) if kind == "wood" else (40, 40, 40), dark)) + (255,)
                a += rnd.uniform(-0.7, 0.7)
                x += math.cos(a)
                y += math.sin(a)
        if s == 3:  # holes
            for _ in range(3):
                cx, cy = rnd.randint(3, 12), rnd.randint(3, 12)
                for dx in (-1, 0, 1):
                    for dy in (-1, 0):
                        xi, yi = (cx + dx) % 16, (cy + dy) % 16
                        if px[xi, yi][3] > 0:
                            px[xi, yi] = (24, 18, 14, 255) if kind == "wood" else (52, 52, 52, 255)
    return im


BASES = {
    "drywall_white": lambda: tex_plaster((224, 222, 214), 1),
    "drywall_cream": lambda: tex_plaster((222, 204, 168), 2),
    "drywall_sage": lambda: tex_plaster((150, 166, 138), 3),
    "drywall_blue": lambda: tex_plaster((130, 152, 178), 4),
    "wallpaper_red": lambda: tex_wallpaper((122, 36, 38), (196, 156, 74), 5),
    "wallpaper_green": lambda: tex_wallpaper((70, 98, 74), (190, 186, 150), 6, stripes=False),
    "siding_white": lambda: tex_siding((222, 222, 216), 7),
    "siding_blue": lambda: tex_siding((112, 138, 166), 8),
    "floor_oak": lambda: tex_planks((172, 132, 82), 9),
    "floor_walnut": lambda: tex_planks((104, 70, 46), 10),
    "wood_hatch": lambda: tex_planks((150, 112, 70), 11, hatch=True),
    "concrete_wall": lambda: tex_concrete(12),
    "brick_wall": lambda: tex_brick(13),
    "cinder_wall": lambda: tex_cinder(14),
}


# the breakable walls (user, 2026-10-26): a two-tone vertical pinstripe over their base so a wall that can be breached
# or reinforced reads from across a room; their solid look-alikes (and the outer walls' inside faces) keep the plain
# base, in their own texture `<id>_solid`
PATTERNED = ["drywall_white", "drywall_cream", "drywall_sage", "drywall_blue", "wallpaper_red", "wallpaper_green", "siding_white", "siding_blue"]


PIN = (0.80, 0.92, 0.92, 0.92, 0.92, 1.05, 1.0, 1.0)   # across each half block: line, band, light edge, base


def pinstripe(im):
    """a darker band every other half block with a fine dark line at its edge and a light one at its other edge;
    the same base colour, so the rooms still match"""
    im = im.copy()
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            k = PIN[x % 8]
            r, g, b, a = px[x, y]
            px[x, y] = (min(255, int(r * k)), min(255, int(g * k)), min(255, int(b * k)), a)
    return im


def save_json(rel, data):
    """compact: the jar carries hundreds of these (the lang files stay indented to be read)"""
    path = os.path.join(A, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"), ensure_ascii=False)


sheet = []
for i, (bid, make) in enumerate(BASES.items()):
    kind = "concrete" if bid in CONCRETE else "wood"
    base = make()
    if bid in PATTERNED:
        base.save(os.path.join(A, "textures", "block", f"{bid}_solid.png"))
        base = pinstripe(base)
    variants = {}
    for k in range(4):
        t = crack(base, k, kind, 100 + i)
        t.save(os.path.join(A, "textures", "block", f"{bid}_{k}.png"))
        save_json(f"models/block/{bid}_{k}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{bid}_{k}"}})
        if bid in ("floor_oak", "floor_walnut"):   # the boards run along `axis`: x as drawn, z turned a quarter
            for axis, rot in (("x", 0), ("z", 90)):
                variants[f"axis={axis},crack={k}"] = {"model": f"{NS}:block/{bid}_{k}", **({"y": rot} if rot else {})}
        else:
            variants[f"crack={k}"] = {"model": f"{NS}:block/{bid}_{k}"}
        sheet.append(t)
    save_json(f"blockstates/{bid}.json", {"variants": variants})
    save_json(f"models/item/{bid}.json", {"parent": f"{NS}:block/{bid}_0"})

# ---------------------------------------------------------------- the R6 barricade (BarricadeBlock)
# The user's picture: many dark olive boards across the opening, a yellow fabric strap with steel rivets and two
# buckles down each side (on both faces, nailed to the frame beside the opening), one big yellow X sprayed on the
# barricade (사용자 사진 기준 비율). Model space faces north: the panel
# z 0.5..2 against the cell's north face (the opening), the defenders' side +z; boards B0..B3 bottom up
# (y 4k+0.25..4k+3.75); a window's bottom row (PART's low places) has a skirt board hanging below the sill. Each cell draws its part of the X and the straps by its place (PART: w x h,
# column ix from the defenders' left = west, row iy from the bottom), so a barricade is one picture.
for k in range(4):
    for ext in ("png",):
        for old in (f"textures/block/barricade_{k}.{ext}", f"models/block/barricade_{k}.json"):
            if os.path.exists(os.path.join(A, *old.split("/"))):      # the old crack-stage barricade
                os.remove(os.path.join(A, *old.split("/")))

from barricade_trim import tex_strap, tex_metal, strap_els

SKIRT = 0.5


def tex_board(seed, holed):
    import math
    from PIL import ImageDraw
    rnd = random.Random(seed)
    im = Image.new("RGBA", (64, 64))
    for k, tone in enumerate((1.04, .94, 1, .89)):
        knot = rnd.randrange(10, 54)
        for j in range(16):
            for x in range(64):
                # 판자 경계에 틈 없이 나뭇결과 모서리 음영만 넣음
                t = x * math.tau / 64
                r = math.hypot((x-knot)*.45, j-6-k)
                grain = j + .45*math.sin(t+k) + .22*math.cos(3*t) + 2*math.exp(-r*r/9)
                v = 3*math.sin(2*grain) + 2*math.cos(5*grain+t) + 4*math.sin(t+2*k)
                v += rnd.uniform(-3,3) - 22*math.exp(-r*r/3)
                v += {0:9, 14:-6, 15:-23}.get(j,0)
                im.putpixel((x,16*k+j),tuple(max(0,round(c*tone+v)) for c in (75,77,44))+(255,))
    if holed:
        d = ImageDraw.Draw(im)
        hr = random.Random(seed+7)
        for k in range(4):
            holes = []
            for n in range(3):
                x, y = 4*hr.randint(2,13), 48-16*k+4*hr.randint(1,2)
                end = x + (7 if n == 0 else 3)
                d.polygon([(x-6,y+2),(x,y-2),(end+5,y+1),(end,y+5),(x-2,y+4)], (150,119,72))
                d.rectangle((x-1,y-1,end+1,y+4),(44,36,19))
                holes.append((x,y,end,y+3))
            for box in holes:
                d.rectangle(box,(0,0,0,0))
    return im


def tex_x(w, ph, seed):
    from PIL import ImageDraw
    rnd = random.Random(seed)
    W, H = 64*w, round(64*ph)
    im = Image.new("RGBA",(W,H))
    d = ImageDraw.Draw(im)
    # 큰문은 양쪽 절반에 각각 한 개씩 칠함
    panel = W//2 if w == 4 else W
    dx, dy = panel*.255, min(H*.16,panel*.265)
    radius = round(min(dx,dy)*.31)
    for left in range(0,W,panel):
        cx, cy = left+panel/2, H/2
        for sign in (1,-1):
            # 붓결마다 길이를 달리해 끝이 갈라지게 함
            for i in range(-radius,radius+1):
                u = i/radius
                edge = 1-.18*u*u
                a,b = (edge+rnd.uniform(-.12,.13) for _ in range(2))
                off = i*.72
                v = rnd.randint(-10,10)
                d.line((cx-dx*a+off,cy-sign*dy*a-sign*off,
                        cx+dx*b+off,cy+sign*dy*b-sign*off),(224+v,179+v,32+v),2)
            if H >= 96:
                x,y = cx+sign*dx*.72,cy+dy*.72
                d.line((x,y,x,y+radius+rnd.randint(3,8)),(205,159,27))
    for y in range(H):
        for x in range(W):
            r,g,b,a = im.getpixel((x,y))
            if a:
                shade = {0:6,14:-10,15:-45}.get(y%16,0)+rnd.randint(-4,4)
                im.putpixel((x,y),(r+shade,g+shade,max(0,b+shade),a))
    return im


tex_board(1501, False).save(os.path.join(A, "textures", "block", "barricade_board.png"))
tex_board(1501, True).save(os.path.join(A, "textures", "block", "barricade_board_holed.png"))
tex_strap(1502).save(os.path.join(A, "textures", "block", "barricade_strap.png"))
tex_metal(1503).save(os.path.join(A, "textures", "block", "barricade_metal.png"))
# the widths drawn: players put up 2 or 4 wide (the user), 1 wide is the zombie windows' displays; 3 wide keeps its
# part numbers but has no models (boards only)
BAR_W = (1, 2, 4)
for folder in ("textures", "models"):        # decals of earlier layouts
    for old in os.listdir(os.path.join(A, folder, "block")):
        if old.startswith(("barricade_x_", "barricade_xw_")):
            os.remove(os.path.join(A, folder, "block", old))
for w in BAR_W:
    for h in (1, 2, 3):      # a door's (the cells) and a window's (the cells and the skirt)
        tex_x(w, h, 1510 + 3 * w + h).save(os.path.join(A, "textures", "block", f"barricade_x_{w}x{h}.png"))
        tex_x(w, h + SKIRT, 1530 + 3 * w + h).save(os.path.join(A, "textures", "block", f"barricade_xw_{w}x{h}.png"))

# BarricadeBlock.PARTS, in its order: each size's cells row by row, a door's then a window's, 1 to 3 wide, then the
# same 4 wide (added after, so the others kept their numbers: the zombie displays' 37 and 38)
BAR_PARTS = [(w, h, ix, iy, win) for widths in ((1, 2, 3), (4,)) for win in (False, True) for w in widths
             for h in (1, 2, 3) for iy in range(h) for ix in range(w)]
# 스커트가 부서진 자리(cut 비트 1: 위, 2: 아래)는 뒤에 덧붙임 (BarricadeBlock과 같은 순서)
BAR_LOW = [i for i, p in enumerate(BAR_PARTS) if p[4] and p[3] == 0]
BAR_ALL = [(p, 0) for p in BAR_PARTS] + [(BAR_PARTS[i], c) for c in (1, 2, 3) for i in BAR_LOW]
SKIRT_BOARDS = ((1, -4, 0), (2, -8, -4))    # 창문 하단 스커트 판자(빈틈 없이 밀착), 판자 4와 5
SIX = ("north", "south", "east", "west", "up", "down")


def bar_model(textures, els):
    return {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "ambientocclusion": False,
            "textures": {**textures, "particle": f"{NS}:block/barricade_board"}, "elements": els}


def board_el(k, y0=None, y1=None):
    """board k across the cell (or the skirt, y0..y1); its two faces show the same texture at the same spots"""
    y0 = 4 * k if y0 is None else y0
    y1 = 4 * k + 4 if y1 is None else y1
    v0, v1 = 12 - 4 * k, 16 - 4 * k
    return {"from": [0, y0, 0.5], "to": [16, y1, 2], "faces": {
        "north": {"uv": [16, v0, 0, v1], "texture": "#b"}, "south": {"uv": [0, v0, 16, v1], "texture": "#b"},
        "up": {"uv": [0, v0, 16, v0 + 1.5], "texture": "#b"}, "down": {"uv": [0, v1 - 1.5, 16, v1], "texture": "#b"},
        "east": {"uv": [0, v0, 1.5, v1], "texture": "#b"}, "west": {"uv": [14.5, v0, 16, v1], "texture": "#b"}}}


BOARD_TEX = {False: f"{NS}:block/barricade_board", True: f"{NS}:block/barricade_board_holed"}
for holed in (False, True):
    sfx = "_holed" if holed else ""
    for k in range(4):
        save_json(f"models/block/barricade_board{k}{sfx}.json", bar_model({"b": BOARD_TEX[holed]}, [board_el(k)]))
    for n, (t, a, b) in enumerate(SKIRT_BOARDS):      # 창틀 아래로 늘어진 두 줄
        save_json(f"models/block/barricade_board{4 + n}{sfx}.json", bar_model({"b": BOARD_TEX[holed]}, [board_el(t, a, b)]))


def x_els(w, h, ix, iy, k, window, edge=True):
    """board k's part of the X, on both faces just off the boards (the attackers' face mirrored to line up); a
    window's panel (its texture) runs from the skirt's bottom (boards 4 and 5)"""
    u0, u1 = 16 * ix / w, 16 * (ix + 1) / w
    base, ph = (-SKIRT, h + SKIRT) if window else (0, h)
    v = lambda y: 16 * (h - (iy + y / 16)) / ph              # y in the cell's pixels; the panel's top is v 0
    spans = [(k, 4 * k, 4 * k + 4)] if k < 4 else [SKIRT_BOARDS[k - 4]]
    els = []
    for strip, y0, y1 in spans:
        els.append({"from": [0, y0, 0.35], "to": [16, y1, 0.35], "faces": {"north": {"uv": [u1, v(y1), u0, v(y0)], "texture": "#x"}}})
        els.append({"from": [0, y0, 2.15], "to": [16, y1, 2.15], "faces": {"south": {"uv": [u0, v(y1), u1, v(y0)], "texture": "#x"}}})
        if edge:
            # 양쪽 끝 열은 문틀·벽면까지 2px 확장하고 z=0.02까지 밀착해 옆 틈 시야 차단
            bv0, bv1 = 12 - 4 * strip, 16 - 4 * strip
            if ix == 0:
                els.append({"from": [-2, y0, 0.02], "to": [0, y1, 2], "faces": {
                    "north": {"uv": [2, bv0, 0, bv1], "texture": "#b"}, "south": {"uv": [0, bv0, 2, bv1], "texture": "#b"},
                    "up": {"uv": [0, bv0, 2, bv0 + 1.5], "texture": "#b"}, "down": {"uv": [0, bv1 - 1.5, 2, bv1], "texture": "#b"},
                    "west": {"uv": [14, bv0, 16, bv1], "texture": "#b"}}})
            if ix == w - 1:
                els.append({"from": [16, y0, 0.02], "to": [18, y1, 2], "faces": {
                    "north": {"uv": [16, bv0, 14, bv1], "texture": "#b"}, "south": {"uv": [14, bv0, 16, bv1], "texture": "#b"},
                    "up": {"uv": [14, bv0, 16, bv0 + 1.5], "texture": "#b"}, "down": {"uv": [14, bv1 - 1.5, 16, bv1], "texture": "#b"},
                    "east": {"uv": [0, bv0, 2, bv1], "texture": "#b"}}})
    return els


def x_name(w, h, ix, iy, k, window):
    return f"barricade_{'xw' if window else 'x'}_{w}{h}_{ix}{iy}_{k}"


for window in (False, True):
    for w in BAR_W:
        for h in (1, 2, 3):
            for iy in range(h):
                for ix in range(w):
                    for k in range(6 if window and iy == 0 else 4):
                        save_json(f"models/block/{x_name(w, h, ix, iy, k, window)}.json",
                                  bar_model({"x": f"{NS}:block/barricade_{'xw' if window else 'x'}_{w}x{h}", "b": BOARD_TEX[False]}, x_els(w, h, ix, iy, k, window)))


for old in os.listdir(os.path.join(A, "models", "block")):     # straps of earlier layouts
    if old.startswith("barricade_strap_"):
        os.remove(os.path.join(A, "models", "block", old))
for side in ("l", "r"):
    for window in (False, True):
        for w in BAR_W:
            for h in (1, 2, 3):
                for iy in range(h):
                    save_json(f"models/block/barricade_strap_{side}_{w}{h}{iy}{'_w' if window else ''}.json",
                              bar_model({"s": f"{NS}:block/barricade_strap", "m": f"{NS}:block/barricade_metal"},
                                        strap_els(w, h, iy, window, side == "r")))


def bar_parts(pred):
    return "|".join(str(i) for i, (p, c) in enumerate(BAR_ALL) if pred(*p))


def skirt_parts(n, pred=lambda *p: True):
    """스커트 판자 n(0: 위, 1: 아래)이 남아 있는 자리"""
    return "|".join(str(i) for i, (p, c) in enumerate(BAR_ALL) if p[4] and p[3] == 0 and not c & (1 << n) and pred(*p))


multipart = []
for facing, rot in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
    r = {"y": rot} if rot else {}
    for k in range(4):
        for holed in (False, True):
            sfx = "_holed" if holed else ""
            when = {"facing": facing, f"b{k}": "true", "holed": str(holed).lower()}
            multipart.append({"when": when, "apply": {"model": f"{NS}:block/barricade_board{k}{sfx}", **r}})
    for n in range(2):
        for holed in (False, True):
            multipart.append({"when": {"facing": facing, "holed": str(holed).lower(), "part": skirt_parts(n)},
                              "apply": {"model": f"{NS}:block/barricade_board{4 + n}{'_holed' if holed else ''}", **r}})
    for i, (w, h, ix, iy, window) in enumerate(BAR_PARTS):
        for k in range(4 if w in BAR_W else 0):
            multipart.append({"when": {"facing": facing, "part": bar_parts(lambda *p: p == (w, h, ix, iy, window)), f"b{k}": "true"},
                              "apply": {"model": f"{NS}:block/{x_name(w, h, ix, iy, k, window)}", **r}})
        for n in range(2 if w in BAR_W and window and iy == 0 else 0):
            multipart.append({"when": {"facing": facing, "part": skirt_parts(n, lambda *p: p == (w, h, ix, iy, window))},
                              "apply": {"model": f"{NS}:block/{x_name(w, h, ix, iy, 4 + n, window)}", **r}})
    for side in ("l", "r"):
        for window in (False, True):
            for w in BAR_W:
                for h in (1, 2, 3):
                    for iy in range(h):
                        parts = bar_parts(lambda pw, ph, pix, piy, pwin: (pw, ph, piy, pwin) == (w, h, iy, window)
                                          and pix == (0 if side == "l" else pw - 1))
                        multipart.append({"when": {"facing": facing, "part": parts},
                                          "apply": {"model": f"{NS}:block/barricade_strap_{side}_{w}{h}{iy}{'_w' if window else ''}", **r}})
# 상태가 수만 개라 멀티파트 대신 client/BarricadeModel이 처음 그릴 때 조각을 고름
save_json("models/block/barricade_panel.json", {"loader": f"{NS}:barricade", "pieces": multipart})
save_json("blockstates/barricade.json", {"variants": {"": {"model": f"{NS}:block/barricade_panel"}}})
# the block's item: a whole one-block barricade
save_json("models/block/barricade_whole.json", bar_model(
    {"b": BOARD_TEX[False], "x": f"{NS}:block/barricade_x_1x1", "s": f"{NS}:block/barricade_strap", "m": f"{NS}:block/barricade_metal"},
    [board_el(k) for k in range(4)] + [e for k in range(4) for e in x_els(1, 1, 0, 0, k, False, edge=False)]
    + strap_els(1, 1, 0, False, False) + strap_els(1, 1, 0, False, True)))
save_json("models/item/barricade.json", {"parent": f"{NS}:block/barricade_whole"})

# ---------------------------------------------------------------- the big hatch: one trapdoor across a 2 x 2 or 3 x 3
QUADS = {"nw": (0, 0), "ne": (8, 0), "sw": (0, 8), "se": (8, 8)}
# a 3 x 3's cells by column and row from the north-west (HatchBlock.Quad)
PARTS3 = {"nw": (0, 0), "n": (1, 0), "ne": (2, 0), "w": (0, 1), "c": (1, 1), "e": (2, 1), "sw": (0, 2), "s": (1, 2), "se": (2, 2)}


def big_hatch(base16, stage, seed, steel=False):
    """32 x 32: planks (or steel) under a frame, hinges along the north edge, two pull handles across the middle."""
    im = base16.resize((32, 32), Image.NEAREST)
    if stage and not steel:
        parts = []
        for q, (ox, oy) in enumerate(((0, 0), (16, 0), (0, 16), (16, 16))):
            parts.append((crack(base16, stage, "wood", seed + q * 7), ox, oy))
        for part, ox, oy in parts:
            im.paste(part, (ox, oy))
    d = ImageDraw.Draw(im)
    frame = (60, 42, 26, 255) if not steel else (30, 31, 34, 255)
    d.rectangle([0, 0, 31, 31], outline=frame)
    d.rectangle([1, 1, 30, 30], outline=(96, 70, 44, 255) if not steel else (84, 88, 94, 255))
    for hx in (5, 24):                     # hinges
        d.rectangle([hx, 1, hx + 3, 4], fill=(96, 98, 104, 255))
        d.point((hx + 1, 2), fill=(170, 172, 178, 255))
    for hx in (11, 18):                    # handles
        d.rectangle([hx, 14, hx + 2, 17], fill=(40, 40, 44, 255))
        d.point((hx + 1, 15), fill=(150, 150, 156, 255))
    if steel:
        for x in range(2, 30):
            if (x // 2) % 2 == 0:
                d.point((x, 29), fill=(214, 178, 40, 255))
    return im


def big_hatch3(stage, seed):
    """48 x 48, one trapdoor over a 3 x 3: the planks at the floor's own scale (16 px a block), cracked cell by cell,
    under one frame; three hinges along the north edge, two pull handles in the middle."""
    base = tex_planks((150, 112, 70), 11)
    im = Image.new("RGBA", (48, 48))
    for row in range(3):
        for col in range(3):
            im.paste(crack(base, stage, "wood", seed + (row * 3 + col) * 7) if stage else base, (16 * col, 16 * row))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, 47, 47], outline=(60, 42, 26, 255))
    d.rectangle([1, 1, 46, 46], outline=(96, 70, 44, 255))
    for hx in (7, 22, 37):                 # hinges
        d.rectangle([hx, 1, hx + 3, 4], fill=(96, 98, 104, 255))
        d.point((hx + 1, 2), fill=(170, 172, 178, 255))
    for hx in (18, 27):                    # handles
        d.rectangle([hx, 22, hx + 2, 25], fill=(40, 40, 44, 255))
        d.point((hx + 1, 23), fill=(150, 150, 156, 255))
    return im


def part_uv(col, row, n):
    """the up and down faces' uv of cell (col, row) of an n x n texture"""
    w = 16 / n
    u0, v0 = col * w, row * w
    return [u0, v0, u0 + w, v0 + w], [u0, 16 - v0 - w, u0 + w, 16 - v0]


def quad_model(top, side, bottom, q, extra=None):
    u0, v0 = QUADS[q]
    up = [u0, v0, u0 + 8, v0 + 8]
    down = [u0, 16 - v0 - 8, u0 + 8, 16 - v0]
    faces = {"up": {"texture": top, "uv": up, "cullface": "up"}, "down": {"texture": bottom, "uv": down, "cullface": "down"}}
    for f in ("north", "south", "east", "west"):
        faces[f] = {"texture": side, "cullface": f}
    els = [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces}]
    return {"parent": "minecraft:block/block", "textures": {"particle": side}, "elements": els + (extra or [])}


hatch_base = BASES["wood_hatch"]()
variants = {}
for k in range(4):
    big_hatch(tex_planks((150, 112, 70), 11), k, 300 + k).save(os.path.join(A, "textures", "block", f"wood_hatch_big_{k}.png"))
    big_hatch3(k, 340 + k).save(os.path.join(A, "textures", "block", f"wood_hatch_big3_{k}.png"))
    for q in QUADS:
        m = quad_model("#t", "#s", "#t", q)
        m["textures"].update({"t": f"{NS}:block/wood_hatch_big_{k}", "s": f"{NS}:block/floor_oak_{k}"})
        save_json(f"models/block/wood_hatch_{k}_{q}.json", m)
    for q, (col, row) in PARTS3.items():
        up, down = part_uv(col, row, 3)
        save_json(f"models/block/wood_hatch_{k}_3_{q}.json", {"parent": "minecraft:block/block", "textures": {
            "t": f"{NS}:block/wood_hatch_big3_{k}", "s": f"{NS}:block/floor_oak_{k}", "particle": f"{NS}:block/floor_oak_{k}"},
            "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": {
                "up": {"texture": "#t", "uv": up, "cullface": "up"}, "down": {"texture": "#t", "uv": down, "cullface": "down"},
                **{f: {"texture": "#s", "cullface": f} for f in ("north", "south", "east", "west")}}}]})
    # every state named in full (crack, quad, size); a place that can't be (an edge's middle in a 2 x 2) shows the small hatch
    for q in ["single"] + list(PARTS3):
        for size in (2, 3):
            if q != "single" and size == 3:
                model = f"wood_hatch_{k}_3_{q}"
            elif q in QUADS and size == 2:
                model = f"wood_hatch_{k}_{q}"
            else:
                model = f"wood_hatch_{k}"
            variants[f"crack={k},quad={q},size={size}"] = {"model": f"{NS}:block/{model}"}
save_json("blockstates/wood_hatch.json", {"variants": variants})

# ---------------------------------------------------------------- outer walls: the same look, never break
SOLID = {"siding_white_solid": "siding_white", "siding_blue_solid": "siding_blue", "brick_wall_solid": "brick_wall",
         "drywall_white_solid": "drywall_white", "drywall_cream_solid": "drywall_cream", "drywall_sage_solid": "drywall_sage",
         "drywall_blue_solid": "drywall_blue", "wallpaper_red_solid": "wallpaper_red", "wallpaper_green_solid": "wallpaper_green"}
for sid, base in SOLID.items():
    look = f"{NS}:block/{sid}" if base in PATTERNED else f"{NS}:block/{base}_0"   # plain, not the breakable's stripes
    save_json(f"models/block/{sid}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": look}})
    save_json(f"blockstates/{sid}.json", {"variants": {"": {"model": f"{NS}:block/{sid}"}}})
    save_json(f"models/item/{sid}.json", {"parent": f"{NS}:block/{sid}"})

# ---------------------------------------------------------------- outer walls in one block: outside / inside faces
# north/east/south/west=true: that face is the outside. Multipart: one single-face model per side and look, plus the
# top and bottom (always the outside). The item shows the outside all round.
def tex_stucco(look):
    """Tan stucco, calm enough for whole facades: a warm sandy beige. A base mottle (value noise on 4 and 8 px lattices
    that wrap at 16 px) shared by every look, so blocks join without a seam in any mix; each look adds its own mottle
    and 3 soft darker specks inside, fading out to nothing at the block's edges, so a wall doesn't repeat."""
    base = (214, 178, 136)

    def lattice(n, rnd):
        g = [[rnd.uniform(-1, 1) for _ in range(n)] for _ in range(n)]

        def at(x, y):
            fx, fy = x * n / 16, y * n / 16
            x0, y0 = int(fx) % n, int(fy) % n
            x1, y1 = (x0 + 1) % n, (y0 + 1) % n
            tx, ty = fx - int(fx), fy - int(fy)
            tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
            u = g[y0][x0] + (g[y0][x1] - g[y0][x0]) * tx
            v = g[y1][x0] + (g[y1][x1] - g[y1][x0]) * tx
            return u + (v - u) * ty
        return at
    shared = random.Random(73)
    low, mid, tint = lattice(4, shared), lattice(8, shared), lattice(4, shared)
    own = random.Random(500 + look)
    olow, omid = lattice(4, own), lattice(8, own)
    fine = random.Random(900 + look)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            fade = math.sin(math.pi * (x + 0.5) / 16) * math.sin(math.pi * (y + 0.5) / 16)
            v = 3.5 * low(x, y) + 1.8 * mid(x, y) + fade * (4.0 * olow(x, y) + 2.0 * omid(x, y)) + fine.uniform(-1.2, 1.2)
            warm = 1.5 * tint(x, y)                       # a touch more peach here and there
            im.putpixel((x, y), clamp((base[0] + v + warm, base[1] + v, base[2] + v - warm)) + (255,))
    specks = []
    while len(specks) < 3:
        x, y = own.randrange(3, 13), own.randrange(3, 13)
        if all(abs(x - c) + abs(y - d) >= 6 for c, d in specks):
            specks.append((x, y))
    for x, y in specks:
        c = im.getpixel((x, y))
        im.putpixel((x, y), clamp((c[0] - 9, c[1] - 10, c[2] - 9)) + (255,))
    return im


# the stone base's layout, one letter per stone, "." the joints: two courses of big and small stones, the joints
# staggered; A runs over the side edge into the next block
STONE_MAP = ["AAAA.BBBBBBBB.AA", "AAAA.BBBBBBBB.AA", "AAAA.BBBBBBBB.AA", "AAAA.BBBBBBBB.AA", "AAAA.BBBBBBBB.AA",
             "AAAA.BBBBBBBB.AA", "................", "CCCCCCCCC.DDDDD.", "CCCCCCCCC.DDDDD.", "CCCCCCCCC.DDDDD.",
             "CCCCCCCCC.......", "CCCCCCCCC.EEEEE.", "CCCCCCCCC.EEEEE.", "CCCCCCCCC.EEEEE.", "CCCCCCCCC.EEEEE.",
             "................"]


def tex_stone(look):
    """The house's beige stone base: rough cut stone in tan, warmer and rougher than cut sandstone (STONE_MAP). Every
    stone its own tone and a mottled face, its top and left edge caught by the light and its bottom and right in shade,
    a few pits, chipped corners. The stone over the side edge is the same in every look, so looks mix without a seam."""
    base, mortar = (196, 164, 120), (128, 108, 84)
    shared, own = random.Random(41), random.Random(4100 + look)
    joint = lambda x, y: STONE_MAP[y % 16][x % 16] == "."
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy(mortar, 4, shared))
    for letter in sorted({c for row in STONE_MAP for c in row} - {"."}):
        cells = [(x, y) for y in range(16) for x in range(16) if STONE_MAP[y][x] == letter]
        wraps = any(x == 0 for x, _ in cells) and any(x == 15 for x, _ in cells)
        rnd = shared if wraps else own
        tone, warm = rnd.uniform(-12, 12), rnd.uniform(-5, 6)
        blots = [(rnd.uniform(0, 16), rnd.uniform(0, 16), rnd.uniform(1.5, 3.5), rnd.uniform(-9, 9)) for _ in range(4)]
        for x, y in cells:
            v = tone + rnd.uniform(-4, 4)
            for bx, by, r, dv in blots:                  # a mottled, rough face
                d = min(abs(x - bx), 16 - abs(x - bx)) ** 2 + (y - by) ** 2
                v += dv * max(0.0, 1 - d / (r * r))
            if joint(x, y - 1):
                v += 12                                  # the lit edges
            elif joint(x - 1, y):
                v += 5
            if joint(x, y + 1):
                v -= 15                                  # the shaded edges
            elif joint(x + 1, y):
                v -= 8
            if rnd.random() < 0.06:
                v -= 18                                  # a pit
            im.putpixel((x, y), clamp((base[0] + v + warm, base[1] + v, base[2] + v - warm)) + (255,))
        if not wraps:                                    # chipped corners
            corners = [(x, y) for x, y in cells if sum(joint(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))) >= 2]
            for x, y in own.sample(corners, min(len(corners), own.randint(1, 2))):
                im.putpixel((x, y), noisy(mortar, 4, own))
    return im


STONE_LOOKS = []
for k in range(3):
    name = "stone_tan" if k == 0 else f"stone_tan_{k}"
    tex_stone(k).save(os.path.join(A, "textures", "block", f"{name}.png"))
    STONE_LOOKS.append((name, 0))
STUCCO_LOOKS = []
for k in range(4):
    name = "stucco_tan" if k == 0 else f"stucco_tan_{k}"
    tex_stucco(k).save(os.path.join(A, "textures", "block", f"{name}.png"))
    STUCCO_LOOKS.append((name, 0))
if os.path.exists(os.path.join(A, "textures", "block", "stucco_tan_b.png")):
    os.remove(os.path.join(A, "textures", "block", "stucco_tan_b.png"))
OUTER = {"outer_brick_cream": ("brick_wall_0", "drywall_cream_solid"), "outer_siding_white": ("siding_white_solid", "drywall_white_solid"),
         "outer_stucco_cream": ("stucco_tan", "drywall_cream_solid"), "outer_stucco_white": ("stucco_tan", "drywall_white_solid"),
         "outer_stone_cream": ("stone_tan", "drywall_cream_solid")}
for oid, (outside, inside) in OUTER.items():
    tex = {"o": f"{NS}:block/{outside}", "i": f"{NS}:block/{inside}", "particle": f"{NS}:block/{outside}"}
    looks = {"stucco_tan": STUCCO_LOOKS, "stone_tan": STONE_LOOKS}.get(outside, [(outside, 0)])

    def face(fname, key, k):
        t, rot = looks[k] if key == "#o" else (None, 0)
        return {"texture": key, "cullface": fname, **({"rotation": rot} if rot else {})}

    def variants(name, faces_of):
        """the model under `name` (one per look when there are several) and the multipart apply for it"""
        out = []
        for k in range(len(looks)):
            mname = name if len(looks) == 1 else f"{name}_{k}"
            t = dict(tex, o=f"{NS}:block/{looks[k][0]}", particle=f"{NS}:block/{looks[k][0]}")
            save_json(f"models/block/{mname}.json", {"parent": "minecraft:block/block", "textures": t, "elements": [
                {"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces_of(k)}]})
            out.append({"model": f"{NS}:block/{mname}"})
        return out[0] if len(out) == 1 else out

    parts = [{"apply": variants(f"{oid}_ends", lambda k: {f: face(f, "#o", k) for f in ("up", "down")})}]
    for side in ("north", "east", "south", "west"):
        for look, key in (("out", "#o"), ("in", "#i")):
            if key == "#i":
                save_json(f"models/block/{oid}_{side}_in.json", {"parent": "minecraft:block/block", "textures": tex, "elements": [
                    {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {side: {"texture": key, "cullface": side}}}]})
                apply = {"model": f"{NS}:block/{oid}_{side}_in"}
            else:
                apply = variants(f"{oid}_{side}_out", lambda k, sd=side: {sd: face(sd, "#o", k)})
            parts.append({"when": {side: "true" if look == "out" else "false"}, "apply": apply})
    save_json(f"blockstates/{oid}.json", {"multipart": parts})
    save_json(f"models/item/{oid}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{outside}"}})

# ---------------------------------------------------------------- R6 House: the driveway gate and the front door
# gate_panel (GatePanelBlock): diagonal boards, a groove every 4 px along the diagonal so they run on across blocks;
# the dark frame on the leaf's border only (top, bottom, left, right as seen from the front). Models are made facing
# north: the front is the north face (seen from the north its left is east), the back the south face, where the
# boards and the frame read mirrored as they would through the gate.
GATE_WOOD, GATE_FRAME = (107, 74, 46), (43, 38, 34)      # #6B4A2E, #2B2622
EDGES = ("top", "bottom", "left", "right")


def tex_gate(mirror, mask):
    """mask: 1 top, 2 bottom, 4 left, 8 right framed (as the image shows them); mirror runs the boards / not \\"""
    rnd = random.Random(1700 + 16 * mirror + mask)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            u = (x if mirror else 15 - x) + y            # across the boards
            board, row = u // 4, u % 4
            c = tuple(v * (1.0, 0.91, 1.06, 0.95)[board % 4] for v in GATE_WOOD)
            if row == 3:
                c = mix(c, (0, 0, 0), 0.42)              # the groove
            elif row == 0:
                c = mix(c, (255, 228, 196), 0.07)        # the board's lit edge
            elif (x * 3 + board * 5) % 7 == 0:
                c = mix(c, (0, 0, 0), 0.12)              # grain
            im.putpixel((x, y), noisy(c, 4, rnd))
    framed = [(mask & 1, lambda x, y: y), (mask & 2, lambda x, y: 15 - y), (mask & 4, lambda x, y: x), (mask & 8, lambda x, y: 15 - x)]
    for y in range(16):
        for x in range(16):
            d = min([f(x, y) for on, f in framed if on] or [99])
            if d < 2:
                im.putpixel((x, y), noisy(GATE_FRAME, 3, rnd))
            elif d == 2:
                c = im.getpixel((x, y))
                im.putpixel((x, y), clamp(mix(c, (0, 0, 0), 0.3)) + (255,))   # the boards' shadow inside the frame
    return im


def swap_lr(mask):
    return (mask & 3) | ((mask & 4) << 1) | ((mask & 8) >> 1)


rnd_gf = random.Random(1790)
gate_frame = Image.new("RGBA", (16, 16))
for y in range(16):
    for x in range(16):
        gate_frame.putpixel((x, y), noisy(mix(GATE_FRAME, (0, 0, 0), 0.12) if y % 5 == 2 else GATE_FRAME, 3, rnd_gf))
gate_frame.save(os.path.join(A, "textures", "block", "gate_frame.png"))
for m in (0, 1):
    for mask in range(16):
        tex_gate(m, mask).save(os.path.join(A, "textures", "block", f"gate_{m}_{mask}.png"))
gate_variants = {}
for m in (0, 1):
    for mask in range(16):
        faces = {"north": {"texture": "#f", "cullface": "north"}, "south": {"texture": "#b", "cullface": "south"}}
        faces.update({s: {"texture": "#e", "cullface": s} for s in ("east", "west", "up", "down")})
        save_json(f"models/block/gate_panel_{m}_{mask}.json", {"parent": "minecraft:block/block", "textures": {
            "f": f"{NS}:block/gate_{m}_{mask}", "b": f"{NS}:block/gate_{1 - m}_{swap_lr(mask)}", "e": f"{NS}:block/gate_frame",
            "particle": f"{NS}:block/gate_0_0"}, "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces}]})
        for fy, f in ((0, "north"), (90, "east"), (180, "south"), (270, "west")):
            key = ",".join([f"facing={f}", f"mirror={'true' if m else 'false'}"] +
                           [f"{e}={'true' if mask & (1 << i) else 'false'}" for i, e in enumerate(EDGES)])
            gate_variants[key] = {"model": f"{NS}:block/gate_panel_{m}_{mask}", **({"y": fy} if fy else {})}
save_json("blockstates/gate_panel.json", {"variants": gate_variants})
save_json("models/item/gate_panel.json", {"parent": f"{NS}:block/gate_panel_0_15"})

# front_door (FrontDoorBlock): dark wood, frosted glass behind a dark-metal grille of rectangles above (sunk 1 px on
# both faces), a sunk panel below, a pull bar by the meeting edge. Made facing north with the panel where a shut
# vanilla door stands (z 13..16); the hinge on the left is the west edge. Face images: "a" has the meeting edge on its
# right, "b" is it mirrored.
DOOR_WOOD, DOOR_METAL, FROST = (74, 50, 34), (38, 38, 41), (198, 206, 208)


def tex_door(seed):
    """16 x 32, the upper half on top: stiles 3 px, frosted glass from near the top to a little below the halves'
    seam behind a dark-metal grille (a border, a mullion off the middle, its two sides cut at different heights into
    rectangles, the wide side by the meeting edge), a mid rail, a sunk panel, the lock by the meeting edge"""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 32))
    for y in range(32):
        for x in range(16):
            c = tuple(v * (1.0, 1.05, 0.95)[(x * 5 + y // 9) % 3] for v in DOOR_WOOD)   # vertical grain
            if rnd.random() < 0.12:
                c = mix(c, (0, 0, 0), 0.14)
            im.putpixel((x, y), noisy(c, 3, rnd))
    for y in range(3, 21):                               # frosted glass, a little darker toward the bottom
        for x in range(3, 13):
            g = mix(FROST, (166, 176, 180), 0.5 * (y - 3) / 17)
            if y == 4:
                g = mix(g, (0, 0, 0), 0.1)               # the top rail's shadow
            im.putpixel((x, y), noisy(g, 3, rnd))
    bars = [(3, 3, 3, 20), (12, 12, 3, 20), (3, 12, 3, 3), (3, 12, 20, 20), (7, 7, 3, 20),
            (3, 7, 8, 8), (3, 7, 14, 14), (7, 12, 11, 11), (7, 12, 16, 16)]
    for x0, x1, y0, y1 in bars:
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                im.putpixel((x, y), noisy(DOOR_METAL, 3, rnd))
    for y in range(24, 30):                              # the sunk panel: shaded top and left, lit bottom and right
        for x in range(3, 13):
            c = im.getpixel((x, y))[:3]
            if y == 24 or x == 3:
                c = mix(c, (0, 0, 0), 0.38)
            elif y == 29 or x == 12:
                c = mix(c, (150, 112, 82), 0.25)
            im.putpixel((x, y), clamp(c) + (255,))
    for y in (22, 23):                                   # the lock by the meeting edge
        im.putpixel((14, y), noisy(DOOR_METAL, 2, rnd))
    return im


door_a = tex_door(1800)
door_b = door_a.transpose(Image.FLIP_LEFT_RIGHT)
for look, img in (("a", door_a), ("b", door_b)):
    img.crop((0, 0, 16, 16)).save(os.path.join(A, "textures", "block", f"front_door_{look}_upper.png"))
    img.crop((0, 16, 16, 32)).save(os.path.join(A, "textures", "block", f"front_door_{look}_lower.png"))
rnd_de = random.Random(1890)
for name, colour in (("front_door_edge", mix(DOOR_WOOD, (0, 0, 0), 0.15)), ("front_door_metal", DOOR_METAL)):
    t = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            t.putpixel((x, y), noisy(colour, 3, rnd_de))
    t.save(os.path.join(A, "textures", "block", f"{name}.png"))
door_icon = Image.new("RGBA", (16, 16), (0, 0, 0, 0))   # the pair, each leaf at half size
door_icon.paste(door_a.resize((8, 16), Image.BOX), (0, 0))
door_icon.paste(door_b.resize((8, 16), Image.BOX), (8, 0))
door_icon.save(os.path.join(A, "textures", "item", "front_door.png"))


SIX = ("north", "south", "east", "west", "up", "down")


def door_box(f, t, cull=()):
    faces = {}
    for s in SIX:
        faces[s] = {"texture": "#n" if s == "north" else "#s" if s == "south" else "#e"}
        if s in cull:
            faces[s]["cullface"] = s
    return {"from": f, "to": t, "faces": faces}


def pull_bar(x, y0, y1, stand):
    """the bar on both faces at x, from y0 to y1, standing off at y `stand`"""
    m = {s: {"texture": "#m"} for s in SIX}
    return [{"from": [x, y0, 17], "to": [x + 1, y1, 18], "faces": m}, {"from": [x, stand, 16], "to": [x + 1, stand + 1, 17], "faces": m},
            {"from": [x, y0, 11], "to": [x + 1, y1, 12], "faces": m}, {"from": [x, stand, 12], "to": [x + 1, stand + 1, 13], "faces": m}]


door_variants = {}
for hinge, south, north, bar in (("left", "a", "b", 13.5), ("right", "b", "a", 1.5)):
    for half in ("lower", "upper"):
        tex = {"n": f"{NS}:block/front_door_{north}_{half}", "s": f"{NS}:block/front_door_{south}_{half}",
               "e": f"{NS}:block/front_door_edge", "m": f"{NS}:block/front_door_metal", "particle": f"{NS}:block/front_door_edge"}
        if half == "lower":
            els = [door_box([0, 0, 13], [3, 16, 16], ("south", "west", "down")), door_box([13, 0, 13], [16, 16, 16], ("south", "east", "down")),
                   door_box([3, 0, 13], [13, 11, 16], ("south", "down")), door_box([3, 11, 14], [13, 16, 15])] + pull_bar(bar, 7, 16, 8)
        else:
            els = [door_box([0, 0, 13], [3, 16, 16], ("south", "west", "up")), door_box([13, 0, 13], [16, 16, 16], ("south", "east", "up")),
                   door_box([3, 13, 13], [13, 16, 16], ("south", "up")), door_box([3, 0, 14], [13, 13, 15])] + pull_bar(bar, 0, 7, 6)
        save_json(f"models/block/front_door_{half}_{hinge}.json", {"parent": "minecraft:block/block", "textures": tex, "elements": els})
        for fy, f in ((0, "north"), (90, "east"), (180, "south"), (270, "west")):
            door_variants[f"facing={f},half={half},hinge={hinge}"] = {"model": f"{NS}:block/front_door_{half}_{hinge}", **({"y": fy} if fy else {})}
save_json("blockstates/front_door.json", {"variants": door_variants})
save_json("models/item/front_door.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/front_door"}})

# ---------------------------------------------------------------- R6 reinforced wall
# 2026-11-15: the reinforced wall and hatch (their textures, block models, deploy ghosts and the blockstate) are made
# by tools/make_wallhatch_assets.py from the user-approved vertical unit and the square hatch unit; it is run from here
# (below), so running this script alone still leaves the tree whole. What follows are the old square design's makers:
# only the helpers other sections use (tx, uvs, ebox, cube) are still called.
STEEL = (58, 72, 82)
OXBLOOD = (116, 34, 30)
HINGE = (176, 46, 38)
PARTS = ("bottom", "middle", "top")
SIDES = ("single", "left", "right", "inner", "left_pair")
# anchor heads per part in model px of the north model: x from its west edge, y up
ANCHORS = {"bottom": [(4, 6.5), (12, 8.5)], "middle": [(4.5, 9.5), (11.5, 5)], "top": [(4, 6), (12, 9.5)]}
# each panel's ram is centred on it: in the middle of a single cell or of the middle cell of 3, on the seam of 2; the
# lever's pivot 4 px right of the ram's middle (x 4 or -4, z -4.3, at the ram's height; DeployClient uses these)
LEVER_PIVOT = {"center": 4.0, "seam": -4.0}
FLOOR_BOLTS = [(3, 3), (13, 3), (3, 13), (13, 13)]
BIG_BOLTS = [(3, 3), (16, 3), (29, 3), (3, 16), (29, 16), (3, 29), (16, 29), (29, 29)]   # over a 2 x 2 hatch
BIG3_BOLTS = [(3, 3), (24, 3), (45, 3), (3, 24), (45, 24), (3, 45), (24, 45), (45, 45)]    # over a 3 x 3
ALL_FACES = ("north", "south", "east", "west", "up", "down")


def slat_rows(im, rnd, x0=0, y0=0, x1=None, y1=None):
    """Rolled steel slats, 4 px each: a worn lip, the face, the seam."""
    x1 = im.width if x1 is None else x1
    y1 = im.height if y1 is None else y1
    light, dark = (150, 162, 170), (24, 29, 35)
    for y in range(y0, y1):
        r = y % 4
        row = [mix(STEEL, light, 0.38), mix(STEEL, light, 0.14), STEEL, dark][r]
        for x in range(x0, x1):
            c = row
            if r == 0 and rnd.random() < 0.09:
                c = mix(c, (176, 178, 180), 0.5)
            elif rnd.random() < 0.03:
                c = mix(c, (20, 24, 28), 0.4)
            im.putpixel((x, y), noisy(c, 4, rnd))


def tex_slats(seed, part):
    """The defenders' face of one cell (32 px): slats, hinge plates across the seams, red mounts under the anchors."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (32, 32))
    slat_rows(im, rnd)
    d = ImageDraw.Draw(im)
    keep = []
    for x, y in ANCHORS[part]:
        u, v = int(round(32 - 2 * x)), int(round(32 - 2 * y))
        keep.append((u - 6, v - 6, u + 6, v + 6))
    if part == "bottom":
        keep += [(0, 4, 32, 10), (0, 26, 32, 32)]      # the ram, the base
    if part == "top":
        keep.append((0, 0, 32, 7))                     # the header

    def free(b):
        return all(b[2] < k[0] or b[0] > k[2] or b[3] < k[1] or b[1] > k[3] for k in keep)
    for seam in range(3, 31, 4):
        for _ in range(3):
            x0 = rnd.randint(3, 23)
            b = (x0, seam - 1, x0 + 6, seam + 2)
            if not free(b):
                continue
            keep.append((b[0] - 3, b[1] - 1, b[2] + 3, b[3] + 1))
            d.rectangle(b, fill=HINGE + (255,))
            d.line([(x0, seam), (x0 + 6, seam)], fill=mix(HINGE, (0, 0, 0), 0.45) + (255,))   # the knuckle
            for px in (x0 + 1, x0 + 5):
                d.point((px, seam - 1), fill=(70, 22, 20, 255))
                d.point((px, seam + 2), fill=(70, 22, 20, 255))
    for x, y in ANCHORS[part]:
        u, v = int(round(32 - 2 * x)), int(round(32 - 2 * y))
        d.rectangle([u - 3, v - 3, u + 2, v + 2], fill=HINGE + (255,), outline=(90, 26, 22, 255))
    return im


def star(im, cx, cy):
    """A four-pointed anchor tip punched through steel."""
    tip, rim = (30, 30, 34, 255), (162, 164, 168, 255)
    pts = [(0, 0), (-1, 0), (0, -1), (-1, -1)]
    for k in range(1, 4):
        w = [(0, -1)] if k < 3 else [(0,)]
        for o in w:
            for oy in o:
                pts += [(k, oy), (-1 - k, oy), (oy, k), (oy, -1 - k)]
    for dx, dy in pts:
        if 0 <= cx + dx < im.width and 0 <= cy + dy < im.height:
            im.putpixel((cx + dx, cy + dy), tip)
    for dx, dy in ((-2, -2), (1, -2), (-2, 1)):
        if 0 <= cx + dx < im.width and 0 <= cy + dy < im.height:
            im.putpixel((cx + dx, cy + dy), rim)


def tex_back(seed, spots, size=32):
    """The attackers' side: brushed grey steel, a plate seam every 16 px, the anchor tips."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (size, size))
    for y in range(size):
        rowd = rnd.randint(-5, 5)
        for x in range(size):
            c = (120 + rowd, 124 + rowd, 128 + rowd)
            if y % 16 == 15:
                c = (86, 88, 92)
            elif y % 16 == 0:
                c = (148, 150, 154)
            im.putpixel((x, y), noisy(c, 3, rnd))
    for u, v in spots:
        star(im, int(round(u)), int(round(v)))
    return im


def tex_fill(seed, base, n=5, scratch=None):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy(base, n, rnd))
    if scratch:
        d = ImageDraw.Draw(im)
        for _ in range(5):
            x, y = rnd.randint(0, 13), rnd.randint(0, 15)
            d.line([(x, y), (x + rnd.randint(1, 3), y)], fill=scratch + (255,))
    return im


def tex_edge(seed):
    """The panel's ends: slat edges, 2 px each (a 4 px slat at 32 px)."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy((64, 78, 88) if y % 2 == 0 else (30, 36, 42), 3, rnd))
    return im


def tex_chrome(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        v = 210 - abs(y - 6.5) * 14
        for x in range(16):
            im.putpixel((x, y), noisy((v, v + 3, v + 8), 4, rnd))
    return im


def tex_housing(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (138, 124, 98) if x % 6 else (82, 74, 58)
            if y == 0:
                c = mix(c, (210, 200, 176), 0.4)
            im.putpixel((x, y), noisy(c, 4, rnd))
    return im


def tex_brass(seed):
    """A whole anchor head: shown at full size on the head's 2.5 px face."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            r = math.hypot(x - 7.5, y - 7.5)
            lit = max(0.0, min(1.0, 0.5 - ((x - 7.5) + (y - 7.5)) / 18))
            c = mix((150, 108, 48), (232, 194, 118), lit) if r < 7 else (112, 80, 36)
            if r < 2:
                c = (96, 68, 30)
            im.putpixel((x, y), noisy(c, 3, rnd))
    return im


def tex_floor_top(seed, size, bolts):
    """A reinforced hatch seen from above: a light steel rim, slats across, red bands, red mounts under the bolts."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (size, size))
    slat_rows(im, rnd)
    rim = 3 if size == 32 else 4
    for y in range(size):
        for x in range(size):
            edge = min(x, y, size - 1 - x, size - 1 - y)
            if edge < rim:
                im.putpixel((x, y), noisy((150, 152, 154) if 0 < edge < rim - 1 else (72, 74, 78), 4, rnd))
    d = ImageDraw.Draw(im)
    for b in ([size // 2 - 2] if size == 32 else [size // 3 - 2, 2 * size // 3 - 2] if size == 64 else [size // 2 - 2]):
        d.rectangle([rim, b, size - rim - 1, b + 3], fill=HINGE + (255,))
    for x, z in bolts:
        u, v = int(round(2 * x)), int(round(2 * z))
        d.rectangle([u - 4, v - 4, u + 3, v + 3], fill=HINGE + (255,), outline=(90, 26, 22, 255))
    return im


TX = os.path.join(A, "textures", "block")


def tx(**kw):
    t = {"e": f"{NS}:block/reinforced_edge", "f": f"{NS}:block/reinforced_frame", "h": f"{NS}:block/reinforced_housing",
         "c": f"{NS}:block/reinforced_chrome", "r": f"{NS}:block/reinforced_brass", "g": f"{NS}:block/reinforced_grip",
         "t": f"{NS}:block/reinforced_tip", "particle": f"{NS}:block/reinforced_frame"}
    t.update({k: f"{NS}:block/{v}" for k, v in kw.items()})
    return t


def uvs(face, f, t):
    """The face's uv from the element's coordinates, moved by whole blocks into the sprite (parts that stick out
    of the cell would otherwise sample the atlas next to it)."""
    x0, y0, z0 = f
    x1, y1, z1 = t
    r = {"north": [16 - x1, 16 - y1, 16 - x0, 16 - y0], "south": [x0, 16 - y1, x1, 16 - y0],
         "east": [16 - z1, 16 - y1, 16 - z0, 16 - y0], "west": [z0, 16 - y1, z1, 16 - y0],
         "up": [x0, z0, x1, z1], "down": [x0, 16 - z1, x1, 16 - z0]}[face]
    out = []
    for a, b in ((r[0], r[2]), (r[1], r[3])):
        k = math.floor(min(a, b) / 16 + 1e-6)
        a, b = a - 16 * k, b - 16 * k
        out.append((max(0.0, min(16.0, a)), max(0.0, min(16.0, b))))
    return [round(out[0][0], 3), round(out[1][0], 3), round(out[0][1], 3), round(out[1][1], 3)]


def ebox(f, t, tex, faces=ALL_FACES, full=(), texmap=None):
    fs = {}
    for k in faces:
        fs[k] = {"texture": (texmap or {}).get(k, tex), "uv": [0, 0, 16, 16] if k in full else uvs(k, f, t)}
    return {"from": list(f), "to": list(t), "faces": fs}


def cube(faces, uv=None):
    return {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {k: {"texture": v, "cullface": k, **({"uv": uv[k]} if uv and k in uv else {})}
                                                          for k, v in faces.items()}}


FRONT = ("north", "east", "west", "up", "down")
BASE = [ebox([0, 0, -3.5], [16, 2.5, 0], "#f", ("north", "east", "west", "up")),
        ebox([0, 0.9, -3.6], [16, 1.6, -3.5], "#h", ("north",))]


def ram_parts(c, cy, with_lever=False, angle=None):
    """A panel's ram centred at x c, height cy (wall coordinates: z is out of the wall, negative): the cylinder from its
    bracket on the left, the rod and clevis to the right, and (with_lever) the red lever on its pivot 4 px right of c,
    turned `angle` (LEVER_REST when placed; the ghost's is drawn unturned and DeployClient swings it from +90)."""
    els = [ebox([c + 5.5, cy - 2, -2.5], [c + 7, cy + 2, 0], "#f", FRONT), ebox([c + 0.5, cy - 1, -3.5], [c + 5.5, cy + 1, -1.5], "#h", FRONT),
           ebox([c - 3, cy - 0.5, -3], [c + 0.5, cy + 0.5, -2], "#c", FRONT), ebox([c - 5, cy - 1.25, -3.75], [c - 3, cy + 1.25, -1.25], "#f", FRONT),
           ebox([c - 6.5, cy - 2, -2.5], [c - 5, cy + 2, 0], "#f", FRONT)]
    if with_lever:
        els += lever_parts(c - 4, cy, LEVER_REST if angle is None else angle)
    return els


LEVER_REST = -22.5   # degrees about z at the pivot: the lever ends tipped down past the ram


def lever_parts(px, cy, angle):
    els = [ebox([px - 0.6, cy - 0.6, -4.9], [px + 9.5, cy + 0.6, -3.7], "#f"), ebox([px + 7.5, cy - 0.9, -5.2], [px + 10, cy + 0.9, -3.7], "#g")]
    if angle:
        for e in els:
            e["rotation"] = {"origin": [px, cy, -4.3], "axis": "z", "angle": angle}
    return els + [ebox([px - 0.9, cy - 0.9, -4.6], [px + 0.9, cy + 0.9, -3.4], "#c")]


def flat(els, cz):
    """Wall pieces laid flat on a floor plate: the wall's out (-z) becomes up (from just over the plate), its up becomes
    south; centred at z cz. Element rotations about z stay about z (the lever then turns up off the plate)."""
    out = []
    for e in els:
        (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
        f, t = [x0, 16.05 - z1, cz + (y0 - 8)], [x1, 16.05 - z0, cz + (y1 - 8)]
        faces = tuple(e["faces"].keys())
        n = ebox(f, t, next(iter(e["faces"].values()))["texture"], ("north", "south", "east", "west", "up"))
        if "rotation" in e:
            o = e["rotation"]["origin"]
            n["rotation"] = {"origin": [o[0], 16.05 - o[2], cz + (o[1] - 8)], "axis": "z", "angle": 0}
        out.append(n)
    return out


def frame_parts(part, side):
    els = []
    if side in ("left", "single", "left_pair"):
        els.append(ebox([14.5, 0, -1.5], [16, 16, 0], "#f", FRONT))
    if side in ("right", "single"):
        els.append(ebox([0, 0, -1.5], [1.5, 16, 0], "#f", FRONT))
    if part == "top":
        els.append(ebox([0, 13, -3], [16, 16, 0], "#f", FRONT))
    return els


def anchors(part):
    return [ebox([x - 1.1, y - 1.1, -0.7], [x + 1.1, y + 1.1, 0], "#r", FRONT, full=("north",)) for x, y in ANCHORS[part]]


def cross(x, a, z, plane):
    """An anchor tip: a short cross standing 0.35 px off a face. plane 'z': on the wall's far face (a = y),
    plane 'y': under a floor (a = z)."""
    if plane == "z":
        return [ebox([x - 1.6, a - 0.35, 16], [x + 1.6, a + 0.35, 16.35], "#t", full=ALL_FACES),
                ebox([x - 0.35, a - 1.6, 16], [x + 0.35, a + 1.6, 16.35], "#t", full=ALL_FACES),
                ebox([x - 0.6, a - 0.6, 16], [x + 0.6, a + 0.6, 16.5], "#t", full=ALL_FACES)]
    return [ebox([x - 1.6, -0.35, a - 0.35], [x + 1.6, 0, a + 0.35], "#t", full=ALL_FACES),
            ebox([x - 0.35, -0.35, a - 1.6], [x + 0.35, 0, a + 1.6], "#t", full=ALL_FACES),
            ebox([x - 0.6, -0.5, a - 0.6], [x + 0.6, 0, a + 0.6], "#t", full=ALL_FACES)]


def bolt(x, z):
    return ebox([x - 1.25, 16, z - 1.25], [x + 1.25, 16.6, z + 1.25], "#r", ("north", "south", "east", "west", "up"), full=("up",))


import make_wallhatch_assets
make_wallhatch_assets.main()

# deployable shield (2026-11-16): the block is drawn from the original mesh by its block entity's renderer
# (client/ShieldBlockRenderer, tools/make_mesh_assets.py), so its own model is empty and only names the particle; the
# two-cell cuboid plate, its ghost parts and their diagonal copies are gone (tools/make_gadgets5_assets.py drops the files).
# The 16 states (8 ways x 2 halves) stay: the shape and the renderer read them.
shield_tex = tex_steel(17)
d = ImageDraw.Draw(shield_tex)
for x in range(16):
    for y in (12, 13):
        if (x + y) // 2 % 2 == 0:
            shield_tex.putpixel((x, y), (210, 176, 40, 255))
shield_tex.save(os.path.join(A, "textures", "block", "deploy_shield.png"))
save_json("models/block/deploy_shield.json", {"textures": {"particle": f"{NS}:block/deploy_shield"}})
save_json("blockstates/deploy_shield.json", {"variants": {
    f"diagonal={str(dg).lower()},facing={f},half={h}": {"model": f"{NS}:block/deploy_shield"}
    for f in ("north", "east", "south", "west") for h in ("lower", "upper") for dg in (False, True)}})


# ---------------------------------------------------------------- gadget icons (16x16)
def icon(name, draw):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    draw(ImageDraw.Draw(im), im)
    im.save(os.path.join(A, "textures", "item", f"{name}.png"))
    save_json(f"models/item/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{name}"}})


def draw_breach(d, im):
    d.rectangle([2, 4, 13, 11], fill=(92, 88, 60, 255), outline=(40, 38, 28, 255))
    d.rectangle([4, 6, 11, 9], fill=(70, 66, 44, 255))
    d.rectangle([11, 2, 12, 4], fill=(30, 30, 30, 255))
    d.point((12, 2), fill=(230, 40, 30, 255))
    d.line([(3, 12), (12, 12)], fill=(40, 38, 28, 255))


def draw_hard(d, im):
    d.rectangle([3, 2, 12, 13], fill=(70, 72, 78, 255), outline=(30, 30, 34, 255))
    for y in range(4, 12, 2):
        d.line([(4, y), (11, y)], fill=(240, 140, 30, 255))
    d.rectangle([6, 0, 9, 2], fill=(200, 60, 30, 255))


def draw_cluster(d, im):
    d.ellipse([3, 3, 12, 12], fill=(86, 92, 80, 255), outline=(36, 38, 34, 255))
    for x, y in ((5, 5), (9, 5), (5, 9), (9, 9), (7, 7)):
        d.ellipse([x - 1, y - 1, x + 1, y + 1], fill=(40, 42, 38, 255))
    d.point((7, 3), fill=(230, 40, 30, 255))


def draw_reinforce(d, im):
    d.rectangle([2, 0, 13, 15], fill=(116, 34, 30, 255), outline=(66, 18, 16, 255))
    for y in range(3, 14):
        c = [(118, 132, 140), (68, 82, 92), (30, 36, 42)][(y - 3) % 3]
        d.line([(3, y), (12, y)], fill=c + (255,))
    d.rectangle([2, 0, 13, 2], fill=(150, 52, 44, 255), outline=(66, 18, 16, 255))
    d.rectangle([7, 6, 9, 7], fill=(190, 52, 42, 255))
    for x, y in ((5, 9), (10, 5)):
        d.rectangle([x - 1, y - 1, x, y], fill=(222, 180, 100, 255))
    d.line([(3, 12), (12, 12)], fill=(150, 130, 96, 255))


def draw_barricade(d, im):
    """the R6 barricade: olive boards, a yellow strap with a buckle down each side, the yellow X"""
    for y0 in (1, 5, 9):
        d.rectangle([1, y0, 14, y0 + 2], fill=(76, 86, 50, 255), outline=(38, 44, 24, 255))
        d.line([(2, y0), (13, y0)], fill=(96, 106, 66, 255))
    d.rectangle([1, 13, 14, 14], fill=(64, 72, 42, 255), outline=(38, 44, 24, 255))
    for x0 in (1, 13):
        d.rectangle([x0, 0, x0 + 1, 15], fill=(232, 190, 34, 255))
        d.rectangle([x0 - 0, 4, x0 + 1, 5], fill=(170, 174, 180, 255))
        d.rectangle([x0 - 0, 10, x0 + 1, 11], fill=(170, 174, 180, 255))
    for x in range(4, 12):
        for y in (x - 1, 14 - x):
            d.point((x, y), fill=(246, 206, 46, 255))


def draw_shield(d, im):
    d.rectangle([2, 3, 13, 13], fill=(90, 94, 100, 255), outline=(44, 46, 50, 255))
    d.rectangle([5, 5, 10, 6], fill=(30, 32, 36, 255))
    for x in range(2, 14):
        if (x // 2) % 2 == 0:
            d.point((x, 12), fill=(210, 176, 40, 255))


def draw_mine(d, im):
    d.ellipse([2, 4, 13, 12], fill=(64, 70, 58, 255), outline=(30, 32, 28, 255))
    d.ellipse([6, 7, 9, 9], fill=(44, 46, 40, 255))
    d.point((7, 8), fill=(240, 40, 30, 255))


for n, f in (("breach_charge", draw_breach), ("hard_breach", draw_hard), ("cluster_charge", draw_cluster),
             ("reinforcement", draw_reinforce), ("barricade_kit", draw_barricade),
             ("shield_kit", draw_shield), ("proximity_mine", draw_mine)):
    icon(n, f)
save_json("models/item/hostage_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})
save_json("models/item/trap.json", {"parent": "superbwarfare:item/claymore_mine"})     # SBW's claymore, our item (siege/Trap)

# ---------------------------------------------------------------- R6 charges (placed on walls and in hand)
def tex_fill(base, seed, band=None, every=4, dark=0.25):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = base
            if band and y % every == 0:
                c = mix(base, band, 0.6)
            elif y % every == every - 1:
                c = mix(base, (0, 0, 0), dark)
            im.putpixel((x, y), noisy(c, 4, rnd))
    return im


def tex_box(seed, screen=(60, 170, 90)):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy((40, 42, 44) if 0 < x < 15 and 0 < y < 15 else (24, 25, 27), 3, rnd))
    d = ImageDraw.Draw(im)
    d.rectangle([3, 3, 12, 7], fill=screen + (255,))
    for x in (4, 8, 12):
        d.point((x, 11), fill=(180, 180, 186, 255))
    return im


def tex_light(seed, color):
    im = Image.new("RGBA", (16, 16), color + (255,))
    d = ImageDraw.Draw(im)
    d.ellipse([4, 4, 11, 11], fill=tuple(min(255, v + 80) for v in color) + (255,))
    return im


for n, im in (("charge_box", tex_box(62)), ("charge_light", tex_light(63, (230, 30, 20))),
              ("thermite_light", tex_light(68, (255, 150, 30))), ("cluster_body", tex_fill((70, 76, 62), 69, every=5))):
    im.save(os.path.join(A, "textures", "block", f"{n}.png"))
# Thermite's cut, drawn emissive on the far face: bright core, orange edges, transparent rim
molten = Image.new("RGBA", (16, 16))
for y in range(16):
    for x in range(16):
        e = min(x, 15 - x, y, 15 - y) / 7.5
        molten.putpixel((x, y), (255, int(110 + 120 * e), int(20 + 120 * e * e), int(255 * min(1.0, 0.25 + e * 1.4))))
os.makedirs(os.path.join(A, "textures", "entity"), exist_ok=True)
molten.save(os.path.join(A, "textures", "entity", "molten.png"))


def el(f, t, tex):
    return {"from": f, "to": t, "faces": {k: {"texture": tex} for k in ("north", "south", "east", "west", "up", "down")}}


# 3x5 pixel letters for the little stencils (PRESS, TH3)
GLYPH = {"P": ["111", "101", "111", "100", "100"], "R": ["110", "101", "110", "101", "101"], "E": ["111", "100", "110", "100", "111"],
         "S": ["011", "100", "010", "001", "110"], "T": ["111", "010", "010", "010", "010"], "H": ["101", "101", "111", "101", "101"],
         "3": ["110", "001", "010", "001", "110"]}


def stencil(px, x, y, word, color):
    for i, ch in enumerate(word):
        for r, row in enumerate(GLYPH[ch]):
            for c, bit in enumerate(row):
                if bit == "1":
                    px[x + i * 4 + c, y + r] = color


def tex_breach_face(seed):
    """R6 soft breach (reference 2): khaki padded mat, tabs with mounting holes, two PRESS hand panels, a crossed
    circle between them, the shadow of the cord loop (the cord itself is raised geometry)."""
    rnd = random.Random(seed)
    W, H = 64, 96
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    khaki, edge = (148, 138, 106), (92, 84, 62)
    d.rounded_rectangle([2, 9, 61, 86], 5, fill=khaki + (255,), outline=edge + (255,))
    for x0 in (7, 39):                                     # tabs with mounting holes, top and bottom
        for y0, y1 in ((1, 12), (83, 94)):
            d.rounded_rectangle([x0, y0, x0 + 17, y1], 4, fill=khaki + (255,), outline=edge + (255,))
            cy = (y0 + y1) // 2
            d.ellipse([x0 + 5, cy - 4, x0 + 12, cy + 3], fill=(84, 78, 60, 255))
            d.ellipse([x0 + 7, cy - 2, x0 + 10, cy + 1], fill=(40, 38, 32, 255))
    px = im.load()
    for y in range(H):                                     # worn fabric
        for x in range(W):
            if px[x, y][3] and px[x, y][:3] == khaki:
                px[x, y] = noisy(khaki, 6, rnd)
    d.rounded_rectangle([7, 13, 56, 82], 6, outline=(118, 110, 84, 255), width=5)   # where the cord loop lies
    line = (204, 196, 166, 255)
    for top in (18, 54):                                   # PRESS panels with a hand print
        d.rectangle([16, top, 47, top + 26], outline=line)
        d.rectangle([28, top + 9, 35, top + 17], outline=line)            # palm
        for i, fx in enumerate((28, 30, 32, 34)):
            d.line([(fx, top + 9), (fx, top + 3 + (i % 2))], fill=line)   # fingers
        d.line([(27, top + 13), (25, top + 10)], fill=line)               # thumb
        stencil(px, 22, top + 19, "PRESS", line)
    d.line([(2, 48), (61, 48)], fill=edge + (255,))        # the fold between the panels
    d.ellipse([28, 44, 35, 51], outline=line)               # crossed circle
    d.line([(26, 48), (37, 48)], fill=line)
    for cx in (11, 52):
        d.polygon([(cx, 45), (cx + 3, 48), (cx, 51), (cx - 3, 48)], fill=(46, 44, 38, 255))
    return im


def tex_thermite_face(seed):
    """Thermite's exothermic charge (reference 1): a charcoal quilted pad in horizontal segments, a border of little
    blocks stamped TH3, chamfered corners, two straps crossing corner to corner."""
    rnd = random.Random(seed)
    W, H = 64, 96
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    ch = 7
    octagon = [(ch, 0), (W - 1 - ch, 0), (W - 1, ch), (W - 1, H - 1 - ch), (W - 1 - ch, H - 1), (ch, H - 1), (0, H - 1 - ch), (0, ch)]
    d.polygon(octagon, fill=(44, 46, 50, 255))
    px = im.load()
    for y in range(H):
        for x in range(W):
            if not px[x, y][3]:
                continue
            seg = (y - 6) % 9
            c = (44, 46, 50) if (x + y) % 2 else (40, 42, 46)   # carbon weave
            if seg == 0:
                c = (66, 68, 72)
            elif seg == 8:
                c = (26, 27, 30)
            px[x, y] = noisy(c, 2, rnd)
    for k in range(2):                                     # the straps, corner to corner
        a, b = ((9, 9), (54, 86)) if k == 0 else ((54, 9), (9, 86))
        for t in range(0, 200):
            fx = a[0] + (b[0] - a[0]) * t / 199
            fy = a[1] + (b[1] - a[1]) * t / 199
            for o in range(-2, 3):
                x, y = int(fx + o), int(fy)
                if 0 <= x < W and 0 <= y < H and px[x, y][3]:
                    px[x, y] = (84, 84, 90, 255) if (t // 4 + o) % 3 == 0 else (22, 22, 26, 255)
    # border: little blocks stamped TH3 inside the chamfer
    for y0, y1, horiz in ((1, 6, True), (H - 7, H - 2, True)):
        for x0 in range(ch + 1, W - ch - 11, 12):
            d.rectangle([x0, y0, x0 + 11, y1], fill=(70, 72, 78, 255), outline=(30, 31, 34, 255))
            stencil(px, x0 + 1, y0, "TH3", (150, 152, 158, 255))
    for x0, x1 in ((1, 6), (W - 7, W - 2)):
        for y0 in range(ch + 1, H - ch - 9, 10):
            d.rectangle([x0, y0, x1, y0 + 8], fill=(70, 72, 78, 255), outline=(30, 31, 34, 255))
    return im


def tex_cord(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (150, 150, 146) if (x + 2 * y) % 5 < 2 else (78, 78, 78)
            im.putpixel((x, y), noisy(c, 6, rnd))
    return im


tex_breach_face(81).save(os.path.join(A, "textures", "block", "breach_face.png"))
tex_thermite_face(82).save(os.path.join(A, "textures", "block", "thermite_face.png"))
tex_cord(83).save(os.path.join(A, "textures", "block", "det_cord.png"))
for n, col in (("tape_yellow", (222, 190, 92)), ("battery_pack", (196, 198, 204)), ("wire_blue", (40, 90, 200)),
               ("wire_yellow", (230, 200, 40)), ("breach_back", (110, 102, 78)), ("thermite_back", (30, 31, 34)),
               ("thermite_border", (70, 72, 78))):
    tex_fill(col, 84 + len(n), every=6, dark=0.12).save(os.path.join(A, "textures", "block", f"{n}.png"))


def box(f, t, tex, rot=None, front=None, back=None):
    """An element with explicit full-texture uvs on every face (they may sit outside the cell)."""
    faces = {k: {"texture": tex, "uv": [0, 0, 16, 16]} for k in ("north", "south", "east", "west", "up", "down")}
    if front:
        faces["south"]["texture"] = front
    if back:
        faces["north"]["texture"] = back
    e = {"from": f, "to": t, "faces": faces}
    if rot:
        e["rotation"] = rot
    return e


def pad(front, back, edge):
    """the portrait pad: 16 x 24 model units (1 x 1.5 blocks), front face painted, no side faces where tabs are cut"""
    return {"from": [0, -4, 7], "to": [16, 20, 8.2], "faces": {"south": {"texture": front, "uv": [0, 0, 16, 16]},
                                                               "north": {"texture": back, "uv": [0, 0, 16, 16]}}}


def corner(x, y, ang):
    return box([x - 0.6, y - 1.0, 8.2], [x + 0.6, y + 1.0, 9.4], "#c", {"origin": [x, y, 8.8], "axis": "z", "angle": ang})


CHARGES = {
    # R6 soft breach (reference 2): the mat, the braided cord loop taped down, loose cord ends and wires at the top,
    # the battery pack at the bottom
    "breach_charge": ({"f": f"{NS}:block/breach_face", "k": f"{NS}:block/breach_back", "c": f"{NS}:block/det_cord",
                       "t": f"{NS}:block/tape_yellow", "b": f"{NS}:block/battery_pack", "wb": f"{NS}:block/wire_blue",
                       "wy": f"{NS}:block/wire_yellow", "l": f"{NS}:block/charge_light"}, [
        pad("#f", "#k", "#k"),
        box([1.8, -0.6, 8.2], [3.0, 16.2, 9.4], "#c"), box([13.0, -0.6, 8.2], [14.2, 16.2, 9.4], "#c"),
        box([3.4, -2.2, 8.2], [12.6, -1.0, 9.4], "#c"),
        box([3.4, 16.6, 8.2], [6.6, 17.8, 9.4], "#c"), box([9.2, 16.6, 8.2], [12.6, 17.8, 9.4], "#c"),
        corner(2.8, -1.2, 45), corner(13.2, -1.2, -45), corner(2.8, 16.8, -45), corner(13.2, 16.8, 45),
        box([6.4, 15.0, 8.6], [7.6, 18.6, 9.6], "#c", {"origin": [7, 16.8, 9], "axis": "z", "angle": -22.5}),
        box([8.4, 14.6, 8.6], [9.6, 18.2, 9.6], "#c", {"origin": [9, 16.4, 9], "axis": "z", "angle": 22.5}),
        box([12.4, 13.0, 9.3], [14.8, 14.0, 9.7], "#t"), box([6.2, -2.6, 9.3], [7.2, -0.6, 9.7], "#t"),
        box([1.2, 7.4, 9.3], [3.6, 8.2, 9.6], "#t"), box([12.4, 3.4, 9.3], [14.8, 4.2, 9.6], "#t"),
        box([7.4, 17.8, 8.25], [7.7, 19.6, 8.6], "#wb"), box([8.0, 17.8, 8.25], [8.3, 19.4, 8.6], "#wy"),
        box([6.6, -3.7, 8.2], [9.4, -1.9, 9.0], "#b")],
        [box([8.5, -2.7, 9.0], [9.1, -2.2, 9.2], "#l")]),
    # Thermite's exothermic charge (reference 1): the quilted pad, the raised TH3 border, the detonator box in the
    # middle where the straps cross
    "hard_breach": ({"f": f"{NS}:block/thermite_face", "k": f"{NS}:block/thermite_back", "r": f"{NS}:block/thermite_border",
                     "d": f"{NS}:block/charge_box", "l": f"{NS}:block/thermite_light"}, [
        pad("#f", "#k", "#k"),
        box([1.8, 18.6, 8.2], [14.2, 19.6, 9.0], "#r"), box([1.8, -3.6, 8.2], [14.2, -2.6, 9.0], "#r"),
        box([0.4, -2.2, 8.2], [1.4, 18.2, 9.0], "#r"), box([14.6, -2.2, 8.2], [15.6, 18.2, 9.0], "#r"),
        box([6.4, 6.8, 8.2], [9.6, 9.2, 10.0], "#d"), box([7.4, 9.2, 8.6], [8.6, 10.2, 9.2], "#d")],
        [box([7.0, 8.0, 10.0], [8.0, 8.8, 10.25], "#l")]),
    # cluster charge: a squat canister that drills in, a control plate on its face
    "cluster_charge": ({"c": f"{NS}:block/cluster_body", "d": f"{NS}:block/charge_box", "l": f"{NS}:block/charge_light"}, [
        el([4, 4, 7], [12, 12, 10.5], "#c"), el([5, 5, 10.5], [11, 11, 11.5], "#d"),
        el([3, 7, 7.5], [4, 9, 9.5], "#c"), el([12, 7, 7.5], [13, 9, 9.5], "#c")],
        [el([7.5, 9.5, 11.5], [8.5, 10.4, 11.8], "#l")]),
}
for n, (tex, els, light) in CHARGES.items():
    tex = dict(tex, particle=list(tex.values())[0])
    save_json(f"models/item/{n}_placed.json", {"parent": "minecraft:block/block", "textures": tex, "elements": els,
        "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 2, 1], "scale": [0.42, 0.42, 0.42]},
                    "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 2, 1], "scale": [0.42, 0.42, 0.42]},
                    "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.34, 0.34, 0.34]},
                    "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.34, 0.34, 0.34]}}})
    save_json(f"models/item/{n}_light.json", {"parent": "minecraft:block/block", "textures": tex, "elements": light})
    save_json(f"models/item/{n}.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/{n}_placed"},
                                        "perspectives": {pp: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{n}"}}
                                                         for pp in ("gui", "ground", "fixed")}})


# ---------------------------------------------------------------- R6 detonator: the breach charges wait on the wall for it
FOLD_Y, FOLD_Z = 8.0, 9.7    # the soft breach folds across its middle, the hinge just in front of its cords


def copy(e):
    return json.loads(json.dumps(e))


def split_y(els, cut=FOLD_Y):
    """the soft breach's halves for its unfold on the wall: the elements below and above the fold (a box across it
    is cut in two, its side uvs cut to match; rotated bits go by their pivot)"""
    lower, upper = [], []
    for e in els:
        f, t = e["from"], e["to"]
        if "rotation" in e:
            (lower if e["rotation"]["origin"][1] < cut else upper).append(copy(e))
        elif t[1] <= cut:
            lower.append(copy(e))
        elif f[1] >= cut:
            upper.append(copy(e))
        else:
            lo, up = copy(e), copy(e)
            lo["to"] = [t[0], cut, t[2]]
            up["from"] = [f[0], cut, f[2]]
            k = (t[1] - cut) / (t[1] - f[1])    # the upper part's share of the side faces (v runs down from the top)
            for part, top in ((lo, False), (up, True)):
                for name, fc in part["faces"].items():
                    if name in ("up", "down") or "uv" not in fc:
                        continue
                    u0, v0, u1, v1 = fc["uv"]
                    vm = round(v0 + (v1 - v0) * k, 4)
                    fc["uv"] = [u0, v0, u1, vm] if top else [u0, vm, u1, v1]
            lower.append(lo)
            upper.append(up)
    return lower, upper


def folded(e, cut=FOLD_Y, hz=FOLD_Z):
    """an element of the upper half turned 180 degrees about the fold line: down over the lower half, its back out"""
    f, t = e["from"], e["to"]
    n = copy(e)
    n["from"] = [f[0], round(2 * cut - t[1], 4), round(2 * hz - t[2], 4)]
    n["to"] = [t[0], round(2 * cut - f[1], 4), round(2 * hz - f[2], 4)]
    swap = {"north": "south", "south": "north", "up": "down", "down": "up"}
    n["faces"] = {}
    for name, fc in e["faces"].items():
        fc = dict(fc)
        if "uv" in fc:
            u0, v0, u1, v1 = fc["uv"]
            fc["uv"] = [u1, v1, u0, v0]     # turned half way round in its own plane
        n["faces"][swap.get(name, name)] = fc
    if "rotation" in e:
        r = dict(e["rotation"])
        o = r["origin"]
        r["origin"] = [o[0], round(2 * cut - o[1], 4), round(2 * hz - o[2], 4)]
        if r["axis"] != "x":
            r["angle"] = -r["angle"]
        n["rotation"] = r
    return n


def moved(e, d):
    n = copy(e)
    n["from"] = [round(a + b, 4) for a, b in zip(e["from"], d)]
    n["to"] = [round(a + b, 4) for a, b in zip(e["to"], d)]
    if "rotation" in n:
        n["rotation"]["origin"] = [round(a + b, 4) for a, b in zip(n["rotation"]["origin"], d)]
    return n


HELD_DISPLAY = {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 2, 1], "scale": [0.42, 0.42, 0.42]},
                "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 2, 1], "scale": [0.42, 0.42, 0.42]},
                "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.34, 0.34, 0.34]},
                "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.34, 0.34, 0.34]}}
btex, bels, _ = CHARGES["breach_charge"]
btex = dict(btex, particle=f"{NS}:block/breach_face")
b_lo, b_up = split_y(bels)
save_json("models/item/breach_charge_lower.json", {"parent": "minecraft:block/block", "textures": btex, "elements": b_lo})
save_json("models/item/breach_charge_upper.json", {"parent": "minecraft:block/block", "textures": btex, "elements": b_up})
# carried folded (R6): the top half down over the bottom one, the whole centred in the model
save_json("models/item/breach_charge_folded.json", {"parent": "minecraft:block/block", "textures": btex, "display": HELD_DISPLAY,
                                                    "elements": [moved(e, (0, 6, -1.7)) for e in b_lo + [folded(e) for e in b_up]]})

# the detonator: a black clicker, its red button on top under the thumb (an open yellow safety cover behind it), the
# light on its face
for n, im in (("detonator_body", tex_fill((40, 41, 45), 90, every=16)), ("detonator_panel", tex_fill((25, 26, 29), 91, band=(52, 53, 58), every=3)),
              ("detonator_button", tex_fill((182, 34, 28), 92, every=16, dark=0.15))):
    im.save(os.path.join(A, "textures", "block", f"{n}.png"))
DET_TEX = {"b": f"{NS}:block/detonator_body", "p": f"{NS}:block/detonator_panel", "r": f"{NS}:block/detonator_button",
           "y": f"{NS}:block/tape_yellow", "l": f"{NS}:block/charge_light", "particle": f"{NS}:block/detonator_body"}
DET_BODY = [box([6.2, 3.5, 6.8], [9.8, 10.5, 9.2], "#b"), box([6.7, 4.6, 9.2], [9.3, 8.4, 9.35], "#p"),
            box([6.8, 10.5, 6.5], [9.2, 12.8, 6.9], "#y", {"origin": [8, 10.5, 6.9], "axis": "x", "angle": -22.5})]
DET_BUTTON = [box([7.0, 10.5, 7.2], [9.0, 11.3, 8.8], "#r")]
DET_LED = [box([7.5, 9.1, 9.2], [8.5, 9.8, 9.45], "#l")]
# held upright in the fist, the button up under the thumb (first person: ChargeClient draws it in the bare hand)
DET_DISPLAY = {"thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 1.5, 0.5], "scale": [0.55, 0.55, 0.55]},
               "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 1.5, 0.5], "scale": [0.55, 0.55, 0.55]},
               "firstperson_righthand": {"rotation": [0, -15, 0], "translation": [0, 2, 0], "scale": [0.6, 0.6, 0.6]},
               "firstperson_lefthand": {"rotation": [0, 15, 0], "translation": [0, 2, 0], "scale": [0.6, 0.6, 0.6]}}
save_json("models/item/charge_detonator_held.json", {"parent": "minecraft:block/block", "textures": DET_TEX, "display": DET_DISPLAY,
                                                     "elements": DET_BODY + DET_BUTTON + DET_LED})
save_json("models/item/charge_detonator_body.json", {"parent": "minecraft:block/block", "textures": DET_TEX, "elements": DET_BODY + DET_LED})
save_json("models/item/charge_detonator_button.json", {"parent": "minecraft:block/block", "textures": DET_TEX, "elements": DET_BUTTON})
save_json("models/item/charge_detonator_led.json", {"parent": "minecraft:block/block", "textures": DET_TEX, "elements": DET_LED})
for n in ("breach_charge", "hard_breach"):
    flat = {pp: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{n}"}} for pp in ("gui", "ground", "fixed")}
    # m6s:detonator: one of the holder's charges waits on a wall, so the item is its detonator (the icon stays);
    # m6s:placing: the charge has left the hands for the wall
    save_json(f"models/item/{n}_detonator.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/charge_detonator_held"},
                                                  "perspectives": flat})
    save_json(f"models/item/{n}_placing.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/reinforcement_empty"},
                                                "perspectives": flat})
    save_json(f"models/item/{n}.json", {"loader": "forge:separate_transforms",
                                        "base": {"parent": f"{NS}:item/" + ("breach_charge_folded" if n == "breach_charge" else f"{n}_placed")},
                                        "perspectives": flat,
                                        "overrides": [{"predicate": {f"{NS}:placing": 1}, "model": f"{NS}:item/{n}_placing"},
                                                      {"predicate": {f"{NS}:detonator": 1}, "model": f"{NS}:item/{n}_detonator"}]})

# ---------------------------------------------------------------- floor joists: what broken floorboards leave (R6)
def tex_joist(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy((50, 52, 57) if (y // 4) % 2 else (57, 59, 64), 4, rnd))
    for _ in range(6):   # rust freckles
        im.putpixel((rnd.randrange(16), rnd.randrange(16)), (92, 62, 44, 255))
    return im


tex_joist(95).save(os.path.join(A, "textures", "block", "floor_joist_steel.png"))


def ibeam(axis, c, top):
    """an I-beam right across the block along `axis`, centred at c across it, 8 px deep, its top flange up to `top`"""
    els = []
    for a, b, y0, y1 in ((c - 1.5, c + 1.5, top - 1, top), (c - 0.5, c + 0.5, top - 7, top - 1), (c - 1.5, c + 1.5, top - 8, top - 7)):
        els.append(ebox([0, y0, a], [16, y1, b], "#s") if axis == "x" else ebox([a, y0, 0], [b, y1, 16], "#s"))
    return els


import make_joist_models
JOISTS = [e for c in make_joist_models.BEAMS for e in ibeam("z", c, 16)]
save_json("models/block/floor_joists.json", {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "ambientocclusion": False,
                                             "textures": {"s": f"{NS}:block/floor_joist_steel", "particle": f"{NS}:block/floor_joist_steel"},
                                             "elements": JOISTS})
# splintered board stubs along the north edge (turned to each side that meets the floor left)
STUBS = [ebox([0.5, 14.5, 0], [3.5, 16, 2.5], "#w"), ebox([4, 14.5, 0], [6.5, 16, 1.5], "#w"), ebox([7, 14.5, 0], [10, 16, 3.2], "#w"),
         ebox([10.5, 14.5, 0], [13, 16, 1.2], "#w"), ebox([13.5, 14.5, 0], [15.5, 16, 2.2], "#w"),
         dict(ebox([3.6, 15, 0], [4.1, 15.8, 4.2], "#w"), rotation={"origin": [3.8, 15.4, 0], "axis": "y", "angle": 22.5}),
         dict(ebox([10.1, 15.1, 0], [10.5, 15.7, 4.8], "#w"), rotation={"origin": [10.3, 15.4, 0], "axis": "y", "angle": -22.5}),
         dict(ebox([6.6, 15.2, 0], [7.0, 15.9, 3.0], "#w"), rotation={"origin": [6.8, 15.5, 0], "axis": "x", "angle": 22.5})]
joist_parts = [{"when": {"axis": "x"}, "apply": {"model": f"{NS}:block/floor_joists"}},
               {"when": {"axis": "z"}, "apply": {"model": f"{NS}:block/floor_joists", "y": 90}}]
for wood in ("oak", "walnut"):
    save_json(f"models/block/floor_joists_stub_{wood}.json", {"parent": "minecraft:block/block", "render_type": "minecraft:cutout",
                                                              "textures": {"w": f"{NS}:block/floor_{wood}_0", "particle": f"{NS}:block/floor_{wood}_0"},
                                                              "elements": STUBS})
    # the boards' broken ends: only where they run into the hole (east/west for boards along x, north/south along z)
    for side, rot, axis in (("north", 0, "z"), ("east", 90, "x"), ("south", 180, "z"), ("west", 270, "x")):
        apply = {"model": f"{NS}:block/floor_joists_stub_{wood}"}
        if rot:
            apply["y"] = rot
        joist_parts.append({"when": {side: "true", "wood": wood, "axis": axis}, "apply": apply})
# 2026-11-17 (check 10): the beams' heads (a rim at a hatch, a cross piece into joists the other way, a bracket on a bare
# end) and the blockstate with them are tools/make_joist_models.py's: written there, so a run of this never drops them
make_joist_models.write(A, joist_parts)
save_json("models/item/floor_joists.json", {"parent": f"{NS}:block/floor_joists"})

# ---------------------------------------------------------------- R6 drone: a two-wheeled rover, camera eye at the front (+z)
def tex_drone_body(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (46, 48, 52)
            if y in (5, 10):
                c = (28, 29, 32)
            if 6 <= y <= 7:
                c = (214, 170, 40)
            im.putpixel((x, y), noisy(c, 3, rnd))
    return im


def tex_wheel(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (24, 24, 26) if (x + y) % 3 else (48, 48, 52)
            if 6 <= x <= 9 and 6 <= y <= 9:
                c = (110, 112, 118)
            im.putpixel((x, y), noisy(c, 2, rnd))
    return im


def tex_lens(seed):
    im = Image.new("RGBA", (16, 16), (18, 20, 26, 255))
    d = ImageDraw.Draw(im)
    d.ellipse([3, 3, 12, 12], fill=(40, 60, 90, 255))
    d.ellipse([6, 6, 9, 9], fill=(230, 40, 30, 255))
    d.point((5, 5), fill=(200, 220, 255, 255))
    return im


for n, im in (("drone_body", tex_drone_body(71)), ("drone_wheel", tex_wheel(72)), ("drone_lens", tex_lens(73)),
              ("drone_metal", tex_fill((120, 122, 128), 74, every=8))):
    im.save(os.path.join(A, "textures", "block", f"{n}.png"))
DRONE_TEX = {"b": f"{NS}:block/drone_body", "w": f"{NS}:block/drone_wheel", "l": f"{NS}:block/drone_lens",
             "a": f"{NS}:block/drone_metal", "particle": f"{NS}:block/drone_body"}
DRONE_EL = [el([4.2, 0, 5.5], [6, 4.4, 10.5], "#w"), el([10, 0, 5.5], [11.8, 4.4, 10.5], "#w"),
            el([3.8, 1.6, 7.4], [4.2, 2.8, 8.6], "#a"), el([11.8, 1.6, 7.4], [12.2, 2.8, 8.6], "#a"),
            el([6, 0.8, 5], [10, 3.6, 11], "#b"), el([6.8, 1.4, 11], [9.2, 3.2, 12], "#b"),
            el([7.3, 1.8, 12], [8.7, 2.8, 12.4], "#l"), el([8.8, 3.6, 6], [9.2, 7.5, 6.4], "#a"),
            el([8.6, 7.5, 5.8], [9.4, 8, 6.6], "#l"), el([7.5, 0.2, 4], [8.5, 0.8, 5], "#a")]
save_json("models/entity/drone.json", {"parent": "minecraft:block/block", "textures": DRONE_TEX, "elements": DRONE_EL})
save_json("models/item/drone_held.json", {"parent": "minecraft:block/block", "textures": DRONE_TEX, "elements": DRONE_EL,
    "display": {"firstperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 4, 0], "scale": [1.1, 1.1, 1.1]},
                "firstperson_lefthand": {"rotation": [0, 180, 0], "translation": [0, 4, 0], "scale": [1.1, 1.1, 1.1]},
                "thirdperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [0.9, 0.9, 0.9]},
                "thirdperson_lefthand": {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [0.9, 0.9, 0.9]}}})


def draw_drone(d, im):
    d.rectangle([1, 5, 4, 12], fill=(26, 26, 28, 255))
    d.rectangle([11, 5, 14, 12], fill=(26, 26, 28, 255))
    d.rectangle([4, 6, 11, 11], fill=(50, 52, 56, 255), outline=(20, 20, 22, 255))
    d.line([(4, 8), (11, 8)], fill=(214, 170, 40, 255))
    d.rectangle([6, 9, 9, 11], fill=(40, 60, 90, 255))
    d.point((7, 10), fill=(230, 40, 30, 255))
    d.line([(10, 6), (12, 1)], fill=(130, 132, 138, 255))
    d.point((12, 1), fill=(230, 40, 30, 255))


icon("drone", draw_drone)


def draw_rappel(d, im):
    """A coil of rope with its grapple hook."""
    for r, c in ((6, (150, 122, 80)), (4, (120, 94, 60)), (2, (150, 122, 80))):
        d.ellipse([7 - r, 9 - r, 7 + r, 9 + r], outline=c + (255,))
    d.point((7, 9), fill=(96, 74, 46, 255))
    d.line([(12, 6), (12, 1)], fill=(150, 152, 158, 255))
    d.line([(12, 1), (14, 3)], fill=(150, 152, 158, 255))
    d.line([(12, 1), (10, 3)], fill=(150, 152, 158, 255))
    d.line([(12, 6), (11, 8)], fill=(150, 122, 80, 255))


icon("rappel", draw_rappel)
save_json("models/item/drone.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/drone_held"},
                                     "perspectives": {pp: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/drone"}}
                                                      for pp in ("gui", "ground", "fixed")}})

# the barricade kit in hand: a strapped bundle of boards (3D); its flat icon stays for the inventory and the ground
board = {f: {"texture": "#b"} for f in ("north", "south", "east", "west", "up", "down")}
strap = {f: {"texture": "#s"} for f in ("north", "south", "east", "west", "up", "down")}
save_json("models/item/barricade_kit_held.json", {"parent": "minecraft:block/block", "textures": {
    "b": f"{NS}:block/barricade_board", "s": f"{NS}:block/barricade_strap", "particle": f"{NS}:block/barricade_board"}, "elements": [
    {"from": [1, 1, 6], "to": [15, 15, 8], "faces": board}, {"from": [0.5, 1.5, 8], "to": [15.5, 14.5, 10], "faces": board},
    {"from": [1, 1, 10], "to": [15, 15, 12], "faces": board},
    {"from": [3, 0.5, 5.5], "to": [5, 15.5, 12.5], "faces": strap}, {"from": [11, 0.5, 5.5], "to": [13, 15.5, 12.5], "faces": strap}],
    "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]},
                "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]},
                "head": {"rotation": [0, 0, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]}}})
save_json("models/item/reinforcement_held.json", {"parent": "minecraft:block/block",
                                                  "textures": tx(s="reinforced_slats_bm_l", b="reinforced_slats_bm_r"), "elements": [
    ebox([1, 2.5, 5.5], [15, 12, 9.5], "#s", texmap={"south": "#b", "east": "#f", "west": "#f", "up": "#f", "down": "#f"}),
    ebox([0.5, 0, 5], [15.5, 2.5, 10], "#f"), ebox([0.5, 12, 5], [15.5, 13.5, 10], "#f"), ebox([6, 13.5, 7], [10, 15, 8], "#h"),
    ebox([3.4, 8.4, 4.8], [5.6, 10.6, 5.5], "#r", full=("north",)), ebox([10.4, 3.9, 4.8], [12.6, 6.1, 5.5], "#r", full=("north",))],
    "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]},
                "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]}}})
save_json("models/item/reinforcement.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/reinforcement_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/reinforcement"}}
                                                              for p in ("gui", "ground", "fixed")},
                                             "overrides": [{"predicate": {f"{NS}:placed": 1}, "model": f"{NS}:item/reinforcement_placed"}]})
save_json("models/item/reinforcement_empty.json", {"parent": "minecraft:block/block", "textures": {"particle": f"{NS}:block/reinforced_frame"},
                                                   "elements": []})
save_json("models/item/reinforcement_placed.json", {"loader": "forge:separate_transforms",
                                                    "base": {"parent": f"{NS}:item/reinforcement_empty"},
                                                    "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/reinforcement"}}
                                                                     for p in ("gui", "ground", "fixed")}})
save_json("models/item/barricade_kit.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/barricade_kit_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/barricade_kit"}}
                                                              for p in ("gui", "ground", "fixed")},
                                             "overrides": [{"predicate": {f"{NS}:placed": 1}, "model": f"{NS}:item/barricade_kit_placed"}]})
save_json("models/item/barricade_kit_placed.json", {"loader": "forge:separate_transforms",
                                                    "base": {"parent": f"{NS}:item/reinforcement_empty"},
                                                    "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/barricade_kit"}}
                                                                     for p in ("gui", "ground", "fixed")}})

# the barricade deploy's ghosts (DeployClient): R6's yellow and black nail gun (held at its grip, the barrel
# toward -z), a nail head (on a face toward +z)
def solid_tex(name, colour, seed, n=6):
    rnd_t = random.Random(seed)
    t = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            t.putpixel((x, y), noisy(colour, n, rnd_t))
    t.save(os.path.join(A, "textures", "block", f"{name}.png"))


solid_tex("nailgun_yellow", (226, 186, 34), 1950)
solid_tex("nailgun_black", (34, 34, 38), 1951, 3)
solid_tex("nail_head", (150, 152, 158), 1952, 8)
if os.path.exists(os.path.join(A, "models", "block", "barricade_ghost_roll.json")):     # the roll is gone (the user's call)
    os.remove(os.path.join(A, "models", "block", "barricade_ghost_roll.json"))
yf = {f: {"texture": "#y"} for f in ("north", "south", "east", "west", "up", "down")}
kf = {f: {"texture": "#k"} for f in ("north", "south", "east", "west", "up", "down")}
save_json("models/block/barricade_ghost_nailgun.json", {"parent": "minecraft:block/block", "textures": {
    "y": f"{NS}:block/nailgun_yellow", "k": f"{NS}:block/nailgun_black", "particle": f"{NS}:block/nailgun_yellow"}, "elements": [
    {"from": [-0.8, -4, -1], "to": [0.8, 0, 1], "faces": kf},          # the grip
    {"from": [-1.1, 0, -5], "to": [1.1, 3, 2.5], "faces": yf},         # the body
    {"from": [-0.6, 3, -3], "to": [0.6, 3.8, 1.5], "faces": kf},       # the top rail
    {"from": [-0.5, 0.6, -8.5], "to": [0.5, 2, -5], "faces": kf},      # the nose
    {"from": [-0.6, -1.6, -4.6], "to": [0.6, 0, -1.2], "faces": kf}]})  # the magazine
# the crowbar a defender tears a barricade down with (PryClient, R6): red bar, steel ends, held at the origin; the
# gooseneck hook at the far end (-z) curls up (+y) and back, to go over the barricade's top edge (its inside at
# z -13.5, y 2); the flat end behind the hands (+z)
solid_tex("crowbar_red", (176, 36, 30), 1953, 5)
solid_tex("crowbar_steel", (66, 68, 74), 1954, 5)
rf = {f: {"texture": "#r"} for f in ("north", "south", "east", "west", "up", "down")}
sf = {f: {"texture": "#s"} for f in ("north", "south", "east", "west", "up", "down")}
save_json("models/block/barricade_ghost_crowbar.json", {"parent": "minecraft:block/block", "textures": {
    "r": f"{NS}:block/crowbar_red", "s": f"{NS}:block/crowbar_steel", "particle": f"{NS}:block/crowbar_red"}, "elements": [
    {"from": [-0.5, -0.5, -13], "to": [0.5, 0.5, 3], "faces": rf},                                       # the bar
    {"from": [-0.75, -0.25, 3], "to": [0.75, 0.25, 5.5],
     "rotation": {"origin": [0, 0, 3], "axis": "x", "angle": 22.5}, "faces": sf},                         # the flat end
    {"from": [-0.5, -0.5, -14], "to": [0.5, 3.5, -13], "faces": rf},                                  # the gooseneck
    {"from": [-0.75, 3.0, -14], "to": [0.75, 3.6, -10.5], "faces": sf}]})                             # the claw, back down the far side
save_json("models/block/barricade_ghost_nail.json", {"parent": "minecraft:block/block", "textures": {
    "n": f"{NS}:block/nail_head", "particle": f"{NS}:block/nail_head"}, "elements": [
    {"from": [-0.7, -0.7, 0], "to": [0.7, 0.7, 0.35], "faces": {f: {"texture": "#n"} for f in ("north", "south", "east", "west", "up", "down")}}]})

# ---------------------------------------------------------------- the gas grenade (R6 Smoke, siege/GasCloud)
# a throwable of lrtactical's as data: its smoke grenade's model, animation and hand motions, its uv and slot icon
# tinted yellow, breaking on the first floor it lands on (no smoke of its own: the entity's life ends before that)
def yellowed(path):
    with zipfile.ZipFile(os.path.join(ROOT, "libs", "lrtactical-1.20.1-0.4.3.jar")) as z:
        with z.open(path) as fh:
            im = Image.open(fh).convert("RGBA")
            im.load()
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = px[x, y]
            v = (r + g + b) / 3 / 255
            px[x, y] = (int(min(255, 70 + 250 * v)), int(min(255, 56 + 215 * v)), int(16 + 50 * v), a)
    return im


for rel, src in (("textures/throwable/gas_grenade_uv.png", "assets/lrtactical/textures/throwable/smoke_grenade_uv.png"),
                 ("textures/throwable/slot/gas_grenade.png", "assets/lrtactical/textures/throwable/slot/smoke_grenade.png")):
    os.makedirs(os.path.dirname(os.path.join(A, *rel.split("/"))), exist_ok=True)
    yellowed(src).save(os.path.join(A, *rel.split("/")))
save_json("display/throwable/gas_grenade.json", {
    "model": "lrtactical:throwable/smoke_grenade_geo", "animation": "lrtactical:throwable/smoke_grenade",
    "state_machine": "lrtactical:default_grenade_state_machine", "texture": f"{NS}:throwable/gas_grenade_uv",
    "slot_texture": f"{NS}:throwable/slot/gas_grenade",
    "sounds": {"death": "lrtactical:entity.grenade.smoke.start"},       # the hiss as it lands (the pack's: a placeholder)
    "transforms": {"thirdperson_righthand": {"translation": [0, 5, 0]}, "thirdperson_lefthand": {"translation": [0, 5, 0]},
                   "ground": {"rotation": [45, 0, 0], "translation": [0, 6.5, 0], "scale": [1.5, 1.5, 1.5]},
                   "gui": {"rotation": [0, 135, 0], "translation": [-1.25, 9.5, 0], "scale": [1.5, 1.5, 1.5]},
                   "head": {"translation": [0, 6, 0]},
                   "fixed": {"rotation": [0, 90, 0], "translation": [0, 10, 0], "scale": [1.5, 1.5, 1.5]}}})
DATA = os.path.join(RES, "data")


def save_data(rel, data):
    path = os.path.join(DATA, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"), ensure_ascii=False)


save_data(f"{NS}/index/throwable/gas_grenade.json", {
    "type": "lrtactical:smoke", "name": f"item.{NS}.gas_grenade", "tooltip": f"item.{NS}.gas_grenade.desc",
    "data": {"prepare_time": 16, "initial_speed": 1.1, "cooldown": 40, "cooldown_category": "lrtactical:grenade", "put_away_time": 380,
             "stack_size": 3,
             "entity": {"life_time": 36, "gravity": 0.07, "should_bounce": True, "broke_on_ground": True, "bounce_factor": 0.5,
                        "hit_damage": 1.0, "tail_particles": "minecraft:cloud"}}})
# the gas's own damage: past armour and the hit cooldown, no knockback (siege/GasCloud)
save_data(f"{NS}/damage_type/gas.json", {"exhaustion": 0.0, "message_id": "m6s_gas", "scaling": "never"})
for t in ("bypasses_armor", "bypasses_cooldown", "no_knockback"):
    save_data(f"minecraft/tags/damage_type/{t}.json", {"replace": False, "values": [f"{NS}:gas"]})

# ---------------------------------------------------------------- the hostage (GeckoLib)
TEX = 128
rnd = random.Random(21)
BONES = [("root", None, [0, 0, 0]), ("body", "root", [0, 12, 0]), ("head", "body", [0, 24, 0]),
         ("right_arm", "body", [-5, 22, 0]), ("left_arm", "body", [5, 22, 0]),
         ("right_leg", "root", [-2, 12, 0]), ("right_shin", "right_leg", [-2, 6, 0]),
         ("left_leg", "root", [2, 12, 0]), ("left_shin", "left_leg", [2, 6, 0])]
CUBES = [("body", [-4, 12, -2], [8, 12, 4], "shirt"),
         ("head", [-4, 24, -4], [8, 8, 8], "head"),
         ("head", [-4.25, 30, -4.25], [8.5, 2.5, 8.5], "hair"),
         ("right_arm", [-8, 12, -2], [4, 12, 4], "arm"),
         ("right_arm", [-8.25, 13.5, -2.25], [4.5, 1.25, 4.5], "rope"),
         ("left_arm", [4, 12, -2], [4, 12, 4], "arm"),
         ("left_arm", [3.75, 13.5, -2.25], [4.5, 1.25, 4.5], "rope"),
         ("right_leg", [-4, 6, -2], [4, 6, 4], "jeans"),
         ("right_shin", [-4, 0, -2], [4, 6, 4], "shin"),
         ("left_leg", [0, 6, -2], [4, 6, 4], "jeans"),
         ("left_shin", [0, 0, -2], [4, 6, 4], "shin")]
COL = {"shirt": (164, 188, 214), "head": (214, 168, 132), "hair": (74, 52, 36), "arm": (164, 188, 214), "rope": (186, 160, 110),
       "jeans": (54, 70, 104), "shin": (54, 70, 104)}


class Shelf:
    def __init__(self, size):
        self.size, self.x, self.y, self.h = size, 0, 0, 0

    def take(self, w, h):
        if self.x + w > self.size:
            self.x, self.y, self.h = 0, self.y + self.h + 1, 0
        r = (self.x, self.y)
        self.x += w + 1
        self.h = max(self.h, h)
        return r


def face_dims(size):
    w, h, dd = size
    return {"north": (w, h), "south": (w, h), "east": (dd, h), "west": (dd, h), "up": (w, dd), "down": (w, dd)}


K = 2
faces = []
for i, c in enumerate(CUBES):
    for f, (fw, fh) in face_dims(c[2]).items():
        faces.append((i, f, max(1, round(fw * K)), max(1, round(fh * K))))
shelf = Shelf(TEX)
placed = {}
for i, f, tw, th in sorted(faces, key=lambda t: -t[3]):
    placed[(i, f)] = shelf.take(tw, th) + (tw, th)
img = Image.new("RGBA", (TEX, TEX), (0, 0, 0, 0))
px = img.load()
for (i, f), (x0, y0, tw, th) in placed.items():
    mat = CUBES[i][3]
    for yy in range(th):
        for xx in range(tw):
            c = COL[mat]
            if mat == "shirt" and f in ("north", "south") and xx in (tw // 2 - 1, tw // 2) and f == "north":
                c = mix(c, (255, 255, 255), 0.35)  # button placket
            if mat == "shirt" and yy < 3 and f == "north" and (xx < 5 or xx > tw - 6):
                c = mix(c, (255, 255, 255), 0.25)  # collar
            if mat in ("arm",) and f in ("north", "south", "east", "west") and yy >= th - 6:
                c = COL["head"]  # hands
            if mat in ("arm",) and f == "down":
                c = COL["head"]
            if mat == "shin" and f in ("north", "south", "east", "west") and yy >= th - 4:
                c = (66, 46, 32)  # shoes
            if mat == "shin" and f == "down":
                c = (50, 34, 24)
            px[x0 + xx, y0 + yy] = noisy(c, 5, rnd)
    for xx in range(tw):
        for yy in (0, th - 1):
            px[x0 + xx, y0 + yy] = clamp(mix(px[x0 + xx, y0 + yy], (0, 0, 0), 0.15)) + (255,)
    if mat == "head" and f in ("north", "south", "east", "west"):
        dd = ImageDraw.Draw(img)
        # hair on the sides and back, blindfold across the eyes, tape over the mouth
        top = 4 if f == "north" else th - 2
        dd.rectangle([x0, y0, x0 + tw - 1, y0 + top - 1], fill=COL["hair"] + (255,))
        dd.rectangle([x0, y0 + 5, x0 + tw - 1, y0 + 7], fill=(46, 46, 50, 255))
        if f == "north":
            dd.rectangle([x0 + 5, y0 + 11, x0 + tw - 6, y0 + 12], fill=(170, 172, 176, 255))
            dd.point((x0 + 4, y0 + 9), fill=(150, 100, 80, 255))
            dd.point((x0 + tw - 5, y0 + 9), fill=(150, 100, 80, 255))
    if mat == "head" and f == "up":
        ImageDraw.Draw(img).rectangle([x0, y0, x0 + tw - 1, y0 + th - 1], fill=COL["hair"] + (255,))
img.save(os.path.join(A, "textures", "entity", "hostage.png"))

bones = []
for name, parent, pivot in BONES:
    b = {"name": name, "pivot": pivot}
    if parent:
        b["parent"] = parent
    cubes = []
    for i, c in enumerate(CUBES):
        if c[0] != name:
            continue
        uv = {}
        for f in ("north", "south", "east", "west", "up", "down"):
            x, y, tw, th = placed[(i, f)]
            if f == "up":
                uv[f] = {"uv": [x + tw, y + th], "uv_size": [-tw, -th]}
            elif f == "down":
                uv[f] = {"uv": [x + tw, y], "uv_size": [-tw, th]}
            else:
                uv[f] = {"uv": [x, y], "uv_size": [tw, th]}
        cubes.append({"origin": c[1], "size": c[2], "uv": uv})
    if cubes:
        b["cubes"] = cubes
    bones.append(b)
save_json("geo/entity/hostage.geo.json", {"format_version": "1.12.0", "minecraft:geometry": [{
    "description": {"identifier": "geometry.hostage", "texture_width": TEX, "texture_height": TEX,
                    "visible_bounds_width": 3, "visible_bounds_height": 3, "visible_bounds_offset": [0, 1, 0]},
    "bones": bones}]})


def track(frames):
    return {f"{t:.2f}".rstrip("0").rstrip(".") if t != int(t) else f"{t:.1f}": {"vector": v} for t, v in frames}


def anim(length, bones_):
    return {"animation_length": length, "loop": True,
            "bones": {bone: {ch: track(fr) for ch, fr in chans.items()} for bone, chans in bones_.items()}}


ANIM = {
    # kneeling, hands tied behind the back, head bowed, a little shiver
    "kneel": anim(2.0, {
        "root": {"position": [(0, [0, -6, 0]), (2.0, [0, -6, 0])]},
        "right_shin": {"rotation": [(0, [90, 0, 0]), (2.0, [90, 0, 0])]},
        "left_shin": {"rotation": [(0, [90, 0, 0]), (2.0, [90, 0, 0])]},
        "body": {"rotation": [(0, [6, 0, 0]), (1.0, [8, 0, 0.6]), (2.0, [6, 0, 0])]},
        "head": {"rotation": [(0, [18, 0, 0]), (1.0, [20, 4, 0]), (2.0, [18, 0, 0])]},
        "right_arm": {"rotation": [(0, [24, 0, -14]), (2.0, [24, 0, -14])]},
        "left_arm": {"rotation": [(0, [24, 0, 14]), (2.0, [24, 0, 14])]},
    }),
    # standing where the carrier put it down, tied hands in front
    "stand": anim(2.0, {
        "right_arm": {"rotation": [(0, [-28, 0, 16]), (2.0, [-28, 0, 16])]},
        "left_arm": {"rotation": [(0, [-28, 0, -16]), (2.0, [-28, 0, -16])]},
        "head": {"rotation": [(0, [10, 0, 0]), (1.0, [8, -6, 0]), (2.0, [10, 0, 0])]},
    }),
    # fireman's carry over the carrier's right shoulder: hips on the shoulder, torso down the back, legs in front
    "carried": anim(1.0, {
        "root": {"position": [(0, [-5, -11, 1]), (0.5, [-5, -11.4, 1]), (1.0, [-5, -11, 1])]},
        "body": {"rotation": [(0, [-150, 0, 0]), (0.5, [-147, 0, 2]), (1.0, [-150, 0, 0])]},
        "head": {"rotation": [(0, [-12, 0, 0]), (1.0, [-12, 0, 0])]},
        "right_arm": {"rotation": [(0, [-10, 0, 4]), (0.5, [-4, 0, 4]), (1.0, [-10, 0, 4])]},
        "left_arm": {"rotation": [(0, [-10, 0, -4]), (0.5, [-4, 0, -4]), (1.0, [-10, 0, -4])]},
        "right_leg": {"rotation": [(0, [-30, 0, 0]), (0.5, [-26, 0, 0]), (1.0, [-30, 0, 0])]},
        "left_leg": {"rotation": [(0, [-30, 0, 0]), (0.5, [-26, 0, 0]), (1.0, [-30, 0, 0])]},
        "right_shin": {"rotation": [(0, [24, 0, 0]), (1.0, [24, 0, 0])]},
        "left_shin": {"rotation": [(0, [24, 0, 0]), (1.0, [24, 0, 0])]},
    }),
    # shot down: on its back, breathing, one arm out
    "downed": anim(2.4, {
        "root": {"rotation": [(0, [-90, 0, 0]), (2.4, [-90, 0, 0])], "position": [(0, [0, 2, 12]), (2.4, [0, 2, 12])]},
        "body": {"rotation": [(0, [0, 0, 0]), (1.2, [-3, 0, 0]), (2.4, [0, 0, 0])]},
        "head": {"rotation": [(0, [-10, 22, 0]), (2.4, [-10, 22, 0])]},
        "right_arm": {"rotation": [(0, [0, 0, 34]), (2.4, [0, 0, 34])]},
        "left_arm": {"rotation": [(0, [-20, 0, -8]), (2.4, [-20, 0, -8])]},
        "right_leg": {"rotation": [(0, [0, 0, 6]), (2.4, [0, 0, 6])]},
        "left_shin": {"rotation": [(0, [14, 0, 0]), (2.4, [14, 0, 0])]},
        "left_leg": {"rotation": [(0, [-14, 0, 0]), (2.4, [-14, 0, 0])]},
    }),
}
save_json("animations/entity/hostage.animation.json",
          {"format_version": "1.8.0", "animations": {f"animation.hostage.{k}": v for k, v in ANIM.items()}})

# ---------------------------------------------------------------- Sledge's breaching hammer (siege/Sledge)
# in the hand a 15 px sledgehammer: the handle up the model's y, gripped a quarter of the way up (the display moves that
# point into the fist and tips it 50 degrees up from straight ahead), the head's two faces fore and aft; a flat icon
# for the inventory and the ground
solid_tex("sledge_steel", (58, 60, 66), 2301, 5)
solid_tex("sledge_grip", (30, 30, 34), 2302, 3)
solid_tex("sledge_yellow", (214, 170, 40), 2303, 5)


def all_faces(t):
    return {f: {"texture": t} for f in ("north", "south", "east", "west", "up", "down")}


SLEDGE_HAND = {"rotation": [50, 0, 0], "translation": [0, 2.6, 3.1], "scale": [1, 1, 1]}
SLEDGE_VIEW = {"rotation": [-8, 0, 0], "translation": [0, 2, 0], "scale": [0.8, 0.8, 0.8]}
save_json("models/item/sledgehammer_held.json", {"parent": "minecraft:block/block", "textures": {
    "s": f"{NS}:block/sledge_steel", "g": f"{NS}:block/sledge_grip", "y": f"{NS}:block/sledge_yellow",
    "particle": f"{NS}:block/sledge_steel"}, "elements": [
    {"from": [7.4, 0, 7.4], "to": [8.6, 6, 8.6], "faces": all_faces("#g")},          # the grip
    {"from": [7.5, 6, 7.5], "to": [8.5, 11.5, 8.5], "faces": all_faces("#y")},       # the shaft
    {"from": [6.5, 11.5, 4.4], "to": [9.5, 15, 11.6], "faces": all_faces("#s")},     # the head
    {"from": [6.2, 11.2, 3.6], "to": [9.8, 15.3, 4.4], "faces": all_faces("#s")},    # its two striking faces
    {"from": [6.2, 11.2, 11.6], "to": [9.8, 15.3, 12.4], "faces": all_faces("#s")}],
    "display": {"thirdperson_righthand": SLEDGE_HAND, "thirdperson_lefthand": SLEDGE_HAND,
                "firstperson_righthand": SLEDGE_VIEW, "firstperson_lefthand": SLEDGE_VIEW}})


def draw_sledge(d, im):
    d.line([(4, 12), (10, 6)], fill=(214, 170, 40, 255))
    d.line([(2, 14), (4, 12)], fill=(30, 30, 34, 255))
    d.polygon([(8, 2), (14, 8), (12, 10), (6, 4)], fill=(58, 60, 66, 255), outline=(28, 28, 32, 255))
    d.line([(8, 3), (13, 8)], fill=(96, 98, 106, 255))


icon("sledgehammer", draw_sledge)
save_json("models/item/sledgehammer.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/sledgehammer_held"},
                                            "perspectives": {pp: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/sledgehammer"}}
                                                             for pp in ("gui", "ground", "fixed")}})

# ---------------------------------------------------------------- Mute's signal disruptor (siege/Jammer)
# on the floor (GadgetRenderer, the model's foot at the entity): a flat grey box, a raised plate with the lamp, an
# aerial at each corner; the same in the hand; its field's ring and the jammed camera's static as plain textures
tex_fill((54, 58, 64), 2311, band=(96, 100, 108), every=8).save(os.path.join(A, "textures", "block", "jammer_body.png"))
tex_light(2312, (40, 120, 235)).save(os.path.join(A, "textures", "block", "jammer_light.png"))
JAM_TEX = {"b": f"{NS}:block/jammer_body", "a": f"{NS}:block/drone_metal", "l": f"{NS}:block/jammer_light",
           "particle": f"{NS}:block/jammer_body"}
JAM_EL = [el([5, 0, 5.5], [11, 2, 10.5], "#b"), el([6, 2, 6.5], [10, 2.6, 9.5], "#a")] + \
         [el([x, 2, z], [x + 0.6, 5, z + 0.6], "#a") for x in (5.2, 10.2) for z in (5.7, 9.7)]
JAM_LAMP = [el([7.4, 2.6, 7.4], [8.6, 3.2, 8.6], "#l")]
save_json("models/item/jammer_placed.json", {"parent": "minecraft:block/block", "textures": JAM_TEX, "elements": JAM_EL})
save_json("models/item/jammer_light.json", {"parent": "minecraft:block/block", "textures": JAM_TEX, "elements": JAM_LAMP})
JAM_HAND = {"rotation": [0, 0, 0], "translation": [0, 4, 0], "scale": [1, 1, 1]}
save_json("models/item/jammer_held.json", {"parent": "minecraft:block/block", "textures": JAM_TEX, "elements": JAM_EL + JAM_LAMP,
                                           "display": {k: JAM_HAND for k in ("firstperson_righthand", "firstperson_lefthand",
                                                                             "thirdperson_righthand", "thirdperson_lefthand")}})


def draw_jammer(d, im):
    d.rectangle([2, 9, 13, 13], fill=(54, 58, 64, 255), outline=(26, 28, 32, 255))
    d.line([(3, 11), (12, 11)], fill=(96, 100, 108, 255))
    for x in (3, 6, 9, 12):
        d.line([(x, 8), (x, 3)], fill=(124, 126, 132, 255))
    d.rectangle([7, 9, 8, 10], fill=(60, 150, 255, 255))


icon("jammer", draw_jammer)
save_json("models/item/jammer.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/jammer_held"},
                                      "perspectives": {pp: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/jammer"}}
                                                       for pp in ("gui", "ground", "fixed")}})
# the field's ring (tinted and faded by the renderer): white, soft across its width
field = Image.new("RGBA", (16, 16))
for y in range(16):
    for x in range(16):
        field.putpixel((x, y), (255, 255, 255, int(255 * (1 - abs(y - 7.5) / 8) ** 0.5)))
field.save(os.path.join(A, "textures", "entity", "jam_field.png"))
# a jammed drone camera's static (client/JamClient tiles it, shifted every frame): grey noise, mostly opaque
os.makedirs(os.path.join(A, "textures", "gui"), exist_ok=True)
rnd_s = random.Random(2313)
static = Image.new("RGBA", (64, 64))
for y in range(64):
    for x in range(64):
        v = rnd_s.choice((18, 40, 70, 110, 160, 215))
        static.putpixel((x, y), (v, v, min(255, v + 6), rnd_s.randint(150, 255)))
static.save(os.path.join(A, "textures", "gui", "static.png"))

# ---------------------------------------------------------------- lang + bullet_ignore tag
NAMES = {
    "drywall_white": ("Drywall (white)", "석고벽 (흰색)"), "drywall_cream": ("Drywall (cream)", "석고벽 (크림)"),
    "drywall_sage": ("Drywall (sage)", "석고벽 (세이지)"), "drywall_blue": ("Drywall (blue)", "석고벽 (파랑)"),
    "wallpaper_red": ("Wallpaper wall (red)", "벽지 벽 (빨강)"), "wallpaper_green": ("Wallpaper wall (green)", "벽지 벽 (초록)"),
    "siding_white": ("Wooden siding (white)", "나무 외벽 (흰색)"), "siding_blue": ("Wooden siding (blue)", "나무 외벽 (파랑)"),
    "floor_oak": ("Oak floorboards", "참나무 마루"), "floor_walnut": ("Walnut floorboards", "호두나무 마루"),
    "wood_hatch": ("Floor hatch", "바닥 해치"), "concrete_wall": ("Concrete wall", "콘크리트 벽"),
    "brick_wall": ("Brick wall", "벽돌 벽"), "cinder_wall": ("Cinder block wall", "블록 벽"),
    "barricade": ("Barricade", "바리케이드"), "reinforced_wall": ("Reinforced wall", "강화벽"),
    "deploy_shield": ("Deployable shield", "설치형 방패"),
    "siding_white_solid": ("Wooden siding (white, outer wall)", "나무 외벽 (흰색·안 부서짐)"),
    "siding_blue_solid": ("Wooden siding (blue, outer wall)", "나무 외벽 (파랑·안 부서짐)"),
    "brick_wall_solid": ("Brick wall (outer wall)", "벽돌 외벽 (안 부서짐)"),
    "drywall_white_solid": ("Drywall (white, unbreakable)", "석고벽 (흰색·안 부서짐)"),
    "outer_brick_cream": ("Outer wall (brick outside, cream drywall inside)", "외벽 (바깥 벽돌·안쪽 크림 석고)"),
    "outer_siding_white": ("Outer wall (white siding outside, white drywall inside)", "외벽 (바깥 흰 사이딩·안쪽 흰 석고)"),
    "outer_stucco_cream": ("Outer wall (tan stucco outside, cream drywall inside)", "외벽 (바깥 황토 회벽·안쪽 크림 석고)"),
    "outer_stucco_white": ("Outer wall (tan stucco outside, white drywall inside)", "외벽 (바깥 황토 회벽·안쪽 흰 석고)"),
    "outer_stone_cream": ("Outer wall (stone base outside, cream drywall inside)", "외벽 (바깥 돌 기초·안쪽 크림 석고)"),
    "gate_panel": ("Driveway gate panel", "대문 판"), "front_door": ("Front door (locked)", "정문 (잠김)"),
    "floor_joists": ("Floor joists (left by broken floorboards)", "바닥 장선 (부서진 마루 자리)"),
    "drywall_cream_solid": ("Drywall (cream, unbreakable)", "석고벽 (크림·안 부서짐)"),
    "drywall_sage_solid": ("Drywall (sage, unbreakable)", "석고벽 (세이지·안 부서짐)"),
    "drywall_blue_solid": ("Drywall (blue, unbreakable)", "석고벽 (파랑·안 부서짐)"),
    "wallpaper_red_solid": ("Wallpaper wall (red, unbreakable)", "벽지 벽 (빨강·안 부서짐)"),
    "wallpaper_green_solid": ("Wallpaper wall (green, unbreakable)", "벽지 벽 (초록·안 부서짐)"),
}
ITEMS = {
    "breach_charge": ("Breach charge", "돌파 폭약"), "hard_breach": ("Hard breach charge", "하드 브리처"),
    "cluster_charge": ("Remote cluster charge", "원격 폭약"), "reinforcement": ("Reinforcement", "보강판"),
    "barricade_kit": ("Barricade", "바리케이드"), "shield_kit": ("Deployable shield", "설치형 방패"), "trap": ("Trap bomb", "설치형 폭탄"),
    "proximity_mine": ("Proximity mine", "근접 지뢰"), "hostage_spawn_egg": ("Hostage spawn egg", "인질 생성 알"),
    "drone": ("Drone", "드론"),
    "rappel": ("Rappel rope", "레펠 로프"),
    "sledgehammer": ("Breaching hammer", "브리칭 해머"),
    "jammer": ("Signal disruptor", "신호 교란기"),
}
MSG = {
    "message.m6s.hostage.attackers_only": ("Only the attacking team can move the hostage", "인질은 공격팀만 옮길 수 있어요"),
    "message.m6s.hostage.carried": ("Carrying the hostage · hold [%s] 1.5 s to put it down · pistols only",
                                    "인질을 업었어요 · [%s] 1.5초 누르기 = 내려놓기 · 권총만 사용 가능"),
    "message.m6s.hostage.carry_hint": ("Hold [%s] + [%s] for 1.5 s to carry the hostage", "[%s] + [%s] 을(를) 1.5초 누르고 있으면 업어요"),
    "message.m6s.hostage.revived": ("Hostage back on its feet", "인질을 살렸어요"),
    "message.m6s.hostage.busy": ("Someone else is already on it", "다른 사람이 인질을 돌보고 있어요"),
    "message.m6s.hostage.carry_cancelled": ("Stopped picking up the hostage", "인질 업기 취소"),
    "message.m6s.hostage.revive_cancelled": ("Stopped reviving the hostage", "인질 치료 취소"),
    "message.m6s.hostage.pistol_only": ("Only pistols while carrying the hostage", "인질을 업은 동안에는 권총만 쏠 수 있어요"),
    "message.m6s.gadget.steel": ("Reinforced walls need a hard breach charge", "강화벽은 하드 브리처로만 뚫을 수 있어요"),
    "message.m6s.gadget.not_breakable": ("This block can't be breached: use wood (wallpaper, siding, floorboards) or a concrete/brick wall",
                                         "이 블록은 못 뚫어요 · 나무(벽지·사이딩·마루)나 콘크리트·벽돌 벽에 붙이세요"),
    "message.m6s.gadget.outer_wall": ("Outer walls can't be breached · go for an inner wall or a floor",
                                      "외벽은 뚫을 수 없어요 · 안쪽 벽이나 바닥을 노리세요"),
    "message.m6s.gadget.charge_cancelled": ("Charge not placed: keep looking at the wall and hold right click",
                                            "설치 취소 · 벽을 계속 보며 우클릭을 누르고 있으세요"),
    "message.m6s.gadget.too_far": ("Get right up to the wall to put the charge on", "벽에 바짝 붙어서 설치하세요"),
    "message.m6s.gadget.detonator": ("Charge set · right click to detonate", "폭약 설치 · 우클릭으로 기폭"),
    "message.m6s.gadget.detonator_more": ("Charge set · right click to detonate · sneak and hold right click to put on another",
                                          "폭약 설치 · 우클릭으로 기폭 · 웅크리고 우클릭을 누르고 있으면 하나 더 설치"),
    "message.m6s.gadget.charge_destroyed": ("Your breach charge was destroyed", "설치한 돌파 폭약이 파괴됐어요"),
    "message.m6s.drone.max": ("You already have two drones out", "드론은 2대까지 배치할 수 있어요"),
    "message.m6s.rappel.no_edge": ("Nowhere to rappel · look out from a roof edge or an open window, or face an outer wall with a roof above",
                                   "레펠할 곳이 없어요 · 지붕 끝이나 열린 창문에서 바깥을 보거나, 위에 지붕이 있는 외벽을 바라보세요"),
    "message.m6s.rappel.busy": ("You can't rappel right now", "지금은 레펠할 수 없어요"),
    "message.m6s.rappel.hint": ("Rappel: forward/back up and down · strafe along the wall, round corners · sprint faster · %s drops fast · %s upside down · jump crashes through the window in front · tap %s to let go",
                                "레펠: 앞/뒤 오르내리기 · 좌우 벽 따라 이동(모서리도) · 달리기 빠르게 · %s 빠른 하강 · %s 거꾸로 · 점프로 앞 창문 돌입 · %s 짧게 눌러 놓기"),
    "hud.m6s.rappel.prompt": ("Rappel [%s]", "레펠 [%s]"),
    "hud.m6s.rappel.controls": ("[%s] let go · [%s] flip · [%s] crash in · [%s] drop fast", "[%s] 놓기 · [%s] 거꾸로 · [%s] 돌입 · [%s] 빠르게 내려가기"),
    "hud.m6s.rappel.controls_inverted": ("[%s] down · [%s] up · [%s] let go · [%s] upright · [%s] crash in · [%s] drop fast",
                                         "[%s] 내려가기 · [%s] 올라가기 · [%s] 놓기 · [%s] 똑바로 · [%s] 돌입 · [%s] 빠르게 내려가기"),
    "message.m6s.rappel.cancelled": ("Rappel cancelled", "레펠 취소"),
    "key.m6s.rappel": ("Rappel (hold to hook on, tap to let go)", "레펠 걸기"),
    "key.m6s.rappel_flip": ("Rappel: upside down", "레펠 거꾸로 전환"),
    "message.m6s.rappel.barricaded": ("The barricade holds · knock out its lower boards first (shots, melee or a charge), then crash in",
                                      "바리케이드가 막고 있어요 · 아래쪽 판자를 먼저 부수고(사격·근접·폭약) 돌입하세요"),
    "message.m6s.drone.none": ("No drone out", "배치된 드론이 없어요"),
    "message.m6s.drone.hit": ("You were hit! Back in your body", "공격받아 드론 연결이 끊겼어요"),
    "message.m6s.drone.lost": ("Drone destroyed", "드론이 파괴됐어요"),
    "hud.m6s.drone": ("DRONE %s/%s", "드론 %s/%s"),
    "hud.m6s.drone.controls": ("%s move · %s jump · hold %s scan · %s back · %s next drone",
                               "%s 이동 · %s 점프 · %s 꾹 스캔 · %s 복귀 · %s 다음 드론"),
    "hud.m6s.gauge.drone_scan": ("Scanning", "스캔 중"),
    "message.m6s.drone.no_target": ("Nothing detected", "감지된 대상 없음"),
    "key.m6s.ping": ("Ping", "핑"),
    # the dead's view (client/SpectateClient)
    "hud.m6s.spectate.killed": ("Killed by %s", "처치: %s"),
    "hud.m6s.spectate.watching": ("Watching %s (%s/%s)", "관전: %s (%s/%s)"),
    "hud.m6s.spectate.drone": ("Drone of %s (%s/%s)", "%s의 드론 (%s/%s)"),
    "hud.m6s.spectate.switch": ("Left / right click to switch", "좌클릭·우클릭으로 전환"),
    "hud.m6s.spectate.nobody": ("No one left to watch", "관전할 대상이 없어요"),
    # the hostage mode's round HUD (client/RoundClient)
    "hud.m6s.round.phase1": ("Prep · round %s", "준비 · %s라운드"),
    "hud.m6s.round.phase2": ("Action · round %s", "교전 · %s라운드"),
    "hud.m6s.round.phase3": ("Round %s over", "%s라운드 종료"),
    "hud.m6s.round.attack": ("ATK", "공격"),
    "hud.m6s.round.defend": ("DEF", "수비"),
    "hud.m6s.round.hostage.safe": ("Hostage: safe", "인질: 안전"),
    "hud.m6s.round.hostage.carried": ("Hostage: carried", "인질: 이송 중"),
    "hud.m6s.round.hostage.dropped": ("Hostage: dropped", "인질: 떨어짐"),
    "hud.m6s.round.hostage.downed": ("Hostage: downed", "인질: 쓰러짐"),
    "hud.m6s.round.hostage.dead": ("Hostage: dead", "인질: 사망"),
    "key.m6s.drone": ("Drone: reconnect / next", "드론: 재연결 / 다음 드론"),
    "key.categories.m6s": ("M6S", "M6S"),
    "itemGroup.m6s.main": ("M6S Siege gear", "M6S 시즈 장비"),
    "message.m6s.gadget.solid_wall": ("This wall can't be breached · put it on a breakable wall",
                                      "이 벽은 뚫을 수 없어요 · 부서지는 벽에 붙이세요"),
    "message.m6s.door.locked": ("The front door is locked", "정문은 잠겨 있어요"),
    "message.m6s.gadget.front_door": ("The front door can't be breached · go for a window or a breakable wall",
                                      "정문은 뚫을 수 없어요 · 창문이나 부서지는 벽을 노리세요"),
    "message.m6s.gadget.not_on_rope": ("Not while rappelling", "레펠 중에는 설치할 수 없어요"),
    "message.m6s.gadget.occupied": ("There is already a charge here", "여기에는 이미 폭약이 붙어 있어요"),
    "message.m6s.gadget.floor_only": ("Place it on top of a floor with room above", "바닥 윗면에 놓으세요 (위가 비어 있어야 해요)"),
    "message.m6s.gadget.barricade_hint": ("Face a door or window from inside and crouch (%s) to put it up",
                                          "안쪽에서 문이나 창문을 바라보고 웅크리면(%s) 설치돼요"),
    "message.m6s.gadget.reinforce_hint": ("Crouch (%s) facing a wooden wall, or looking down at a wooden floor, to reinforce it",
                                          "나무 벽을 보고(바닥은 내려다보고) 웅크리면(%s) 보강돼요"),
    "message.m6s.reinforce.no_wood": ("Reinforcement: look at a wooden wall or a hatch and crouch", "보강판: 나무 벽이나 해치를 보고 웅크리세요"),
    "message.m6s.reinforce.hatch_only": ("Only hatches can be reinforced", "일반 바닥은 강화할 수 없어요 · 해치만 돼요"),
    # the shared progress gauge (client/HoldGauge): every deploy and hold
    "hud.m6s.gauge.barricade": ("Barricade going up", "바리케이드 설치"),
    "hud.m6s.gauge.reinforce": ("Reinforcing", "보강 중"),
    "hud.m6s.gauge.reinforce_hatch": ("Reinforcing the hatch", "해치 보강 중"),
    "hud.m6s.gauge.breach_charge": ("Placing the breach charge", "돌파 폭약 설치"),
    "hud.m6s.gauge.hard_breach": ("Placing the hard breach", "하드 브리처 설치"),
    "hud.m6s.gauge.cluster_charge": ("Placing the remote charge", "원격 폭약 설치"),
    "hud.m6s.gauge.shield_kit": ("Setting up the shield", "방패 설치"),
    "hud.m6s.gauge.shield_pick": ("Picking up the shield", "방패 회수"),
    "hud.m6s.gauge.trap": ("Placing the trap", "설치형 폭탄 설치"),
    "hud.m6s.gauge.trap_pick": ("Picking up the trap", "설치형 폭탄 회수"),
    "message.m6s.gadget.trap_cancelled": ("Trap not placed", "설치형 폭탄 설치 취소"),
    "message.m6s.trap.not_yours": ("You can't pick up the other team's trap", "다른 팀 폭탄은 주울 수 없어요"),
    "message.m6s.trap.pick_cancelled": ("Trap pick-up cancelled", "설치형 폭탄 회수 취소"),
    "hud.m6s.gauge.proximity_mine": ("Proximity mine arming", "근접 지뢰 작동 준비"),
    "hud.m6s.gauge.hostage_carry": ("Picking up the hostage", "인질 업는 중"),
    "hud.m6s.gauge.hostage_revive": ("Reviving the hostage", "인질 치료 중"),
    "message.m6s.reinforce.cancelled": ("Reinforcement cancelled", "보강 취소"),
    "message.m6s.reinforce.done": ("Wall reinforced", "보강 완료"),
    "message.m6s.reinforce.narrow": ("This wall can't be reinforced (too narrow)", "강화할 수 없는 벽이에요 (폭이 너무 좁아요)"),
    "message.m6s.barricade.no_opening": ("Barricade: face a door or window up close and crouch", "바리케이드: 문이나 창문을 바로 앞에서 바라보고 웅크리세요"),
    "message.m6s.barricade.no_room": ("Barricade: something is in the way in front of the opening", "바리케이드: 문이나 창문 앞을 물건이 막고 있어요"),
    "message.m6s.barricade.already": ("There is a barricade here already", "이미 바리케이드가 있어요"),
    "message.m6s.barricade.bad_width": ("Barricades only go on 2- or 4-wide doors and windows", "이 문·창문엔 바리케이드를 칠 수 없어요 (2칸·4칸 폭만 돼요)"),
    "message.m6s.barricade.cancelled": ("Barricade cancelled", "바리케이드 설치 취소"),
    "message.m6s.barricade.done": ("Barricade up", "바리케이드 설치 완료"),
    "message.m6s.shield.not_yours": ("You can't pick up the other team's shield", "다른 팀 방패는 주울 수 없어요"),
    "message.m6s.shield.pick_cancelled": ("Shield pick-up cancelled", "방패 줍기 취소"),
    "message.m6s.gadget.shield_cancelled": ("Shield not put down", "방패 설치 취소"),
    "message.m6s.barricade.weak": ("Barricade broken open · up close, %s vaults through (or sprint into it)", "뚫린 바리케이드 · 가까이서 %s로 넘어가세요 (달려서 부수기도 돼요)"),
    "message.m6s.vault.hint": ("[%s] Vault through", "[%s] 넘어가기"),
    "item.m6s.gas_grenade": ("Gas grenade", "독가스 연막탄"),
    "item.m6s.gas_grenade.desc": ("Lays a yellow gas cloud where it lands, 10 s · hurts everyone in it, teammates too, not the thrower",
                                  "떨어진 자리에 노란 독가스를 10초간 깔아요 · 안에 있으면 팀원도 피해, 던진 사람은 면역"),
    "death.attack.m6s_gas": ("%1$s choked on gas", "%1$s이(가) 독가스에 질식했습니다"),
    "death.attack.m6s_gas.player": ("%1$s choked on %2$s's gas", "%1$s이(가) %2$s의 독가스에 질식했습니다"),
    "hud.m6s.pry.prompt": ("Pry the barricade off (hold %s)", "바리케이드 철거 (%s 꾹)"),
    "hud.m6s.gauge.barricade_pry": ("Prying the barricade off", "바리케이드 철거"),
    "message.m6s.barricade.defenders_only": ("Only defenders can pry a barricade off", "바리케이드는 수비팀만 철거할 수 있어요"),
    "message.m6s.barricade.pry_cancelled": ("Barricade removal cancelled", "바리케이드 철거 취소"),
    "message.m6s.barricade.pried": ("Barricade removed", "바리케이드 철거 완료"),
    "message.m6s.barricade.weak_rappel": ("Barricade broken open · jump to crash in", "뚫린 바리케이드 · 점프로 돌입할 수 있어요"),
    "subtitles.m6s.barricade_hit": ("Barricade struck", "바리케이드가 맞음"),
    "subtitles.m6s.barricade_break": ("Barricade breaks", "바리케이드가 부서짐"),
    "subtitles.m6s.hard_breach": ("Hard breach burns", "하드 브리처가 타오름"),
    "subtitles.m6s.reinforce_deploy": ("Wall being reinforced", "벽 보강 중"),
    "subtitles.m6s.drone_whirr": ("Drone whirs", "드론 모터 소리"),
    "subtitles.m6s.rappel_hook": ("Rappel rope hooks on", "레펠 로프가 걸림"),
    "subtitles.m6s.barricade_deploy": ("Barricade going up", "바리케이드 설치"),
    "subtitles.m6s.rappel_step": ("Boots on the wall", "벽을 딛는 발소리"),
    "subtitles.m6s.rappel_move": ("Rappel rope runs fast", "레펠 로프가 빠르게 풀림"),
    "subtitles.m6s.rappel_entry": ("Rappel swings in", "레펠로 창문 돌입"),
    "subtitles.m6s.breach_blast": ("Breach charge blows", "돌파 폭약 폭발"),
    # the breaching hammer (siege/Sledge)
    "subtitles.m6s.sledge_swing": ("Hammer swings", "해머를 휘두름"),
    "subtitles.m6s.sledge_hit": ("Hammer smashes through", "해머가 부숨"),
    "subtitles.m6s.sledge_clang": ("Hammer rings off metal", "해머가 튕겨 나옴"),
    # the signal disruptor (siege/Jammer, client/JamClient)
    "hud.m6s.gauge.jammer": ("Placing the signal disruptor", "신호 교란기 설치"),
    "hud.m6s.gauge.jammer_pick": ("Picking up the signal disruptor", "신호 교란기 회수"),
    "message.m6s.gadget.jammer_cancelled": ("Signal disruptor not placed", "신호 교란기 설치 취소"),
    "message.m6s.jammer.not_yours": ("You can't pick up the other team's signal disruptor", "다른 팀 교란기는 주울 수 없어요"),
    "message.m6s.jammer.pick_cancelled": ("Signal disruptor pick-up cancelled", "신호 교란기 회수 취소"),
    "hud.m6s.drone.jammed": ("SIGNAL JAMMED", "신호 방해"),
    "message.m6s.drone.jammed": ("Signal jammed · the drone can't scan or ping here", "신호 방해 · 여기서는 스캔과 핑을 쓸 수 없어요"),
    "message.m6s.gadget.jammed": ("Signal jammed · can't detonate", "신호 방해로 기폭 불가"),
    "subtitles.m6s.jammer_hum": ("Signal disruptor hums", "교란기 작동음"),
    "subtitles.m6s.jammer_on": ("Signal disruptor switches on", "교란기가 켜짐"),
    "subtitles.m6s.jammer_off": ("Signal disruptor goes dead", "교란기가 꺼짐"),
    # Siege's lean and key profile, in the hostage mode only (match/Lean, client/LeanClient, client/SiegeKeys)
    "key.m6s.lean_left": ("Lean left (hostage mode)", "왼쪽으로 기울이기 (인질전)"),
    "key.m6s.lean_right": ("Lean right (hostage mode)", "오른쪽으로 기울이기 (인질전)"),
    "message.m6s.controls.on": ("Siege controls: [%s]/[%s] lean · [%s] sprint · [%s] crouch · [%s] prone · [%s] ping · [%s] drone · [%s] melee · [%s] inventory · [%s] rappel · [%s] interact (barricade, reinforce, hostage, pick up) · your own keys come back when you leave the mode",
                                "시즈 조작: [%s]/[%s] 기울이기 · [%s] 달리기 · [%s] 앉기 · [%s] 엎드리기 · [%s] 핑 · [%s] 드론 · [%s] 근접 공격 · [%s] 인벤토리 · [%s] 레펠 · [%s] 상호작용(바리케이드·강화·인질·회수) · 모드를 나가면 원래 키로 돌아가요"),
    "message.m6s.controls.unbound": ("Unbound while in the mode (their keys are taken): %s", "모드 동안 꺼 둔 키 (같은 키를 써서): %s"),
    "message.m6s.controls.lean_only": ("Lean: [%s] / [%s] · the Siege key profile is switched off in config/m6s-client.json · bind \"Interact\" yourself in Controls (M6S)",
                                       "기울이기: [%s] / [%s] · 시즈 키 프로필은 config/m6s-client.json 에서 꺼져 있어요 · \"상호작용\" 키는 조작 설정(M6S)에서 직접 지정하세요"),
    # R6's interact key, in the hostage mode (siege/Interact, client/InteractClient)
    "key.m6s.interact": ("Interact (hostage mode)", "상호작용 (인질전)"),
    "hud.m6s.interact.mate": ("[%s] Revive teammate", "[%s] 팀원 살리기"),
    "hud.m6s.interact.hostage_revive": ("[%s] Treat the hostage", "[%s] 인질 치료"),
    "hud.m6s.interact.hostage_carry": ("[%s] Pick up the hostage", "[%s] 인질 업기"),
    "hud.m6s.interact.hostage_down": ("[%s] Put the hostage down", "[%s] 인질 내려놓기"),
    "hud.m6s.interact.pick_up": ("[%s] Pick up", "[%s] 회수"),
    "hud.m6s.interact.pry": ("[%s] Remove barricade", "[%s] 바리케이드 철거"),
    "hud.m6s.interact.barricade": ("[%s] Barricade", "[%s] 바리케이드 설치"),
    "hud.m6s.interact.wall": ("[%s] Reinforce wall (%s left)", "[%s] 벽 강화 (남은 %s)"),
    "hud.m6s.interact.hatch": ("[%s] Reinforce hatch (%s left)", "[%s] 해치 강화 (남은 %s)"),
    "hud.m6s.gauge.mate_revive": ("Reviving teammate", "팀원 살리는 중"),
    "hud.m6s.gauge.hostage_down": ("Putting the hostage down", "인질 내려놓는 중"),
    "hud.m6s.gauge.drone_pick": ("Picking up the drone", "드론 회수"),
    "message.m6s.reinforce.none": ("No reinforcement left", "보강판이 없어요"),
    "message.m6s.reinforce.blocked": ("Someone is standing in the hole", "뚫린 곳에 누가 있어서 강화할 수 없어요"),
    "message.m6s.gadget.barricade_hint_key": ("Face a door or window from inside and hold %s to barricade it · no kit needed",
                                              "안쪽에서 문이나 창문을 바라보고 %s 키를 누르고 있으면 설치돼요 · 킷은 필요 없어요"),
    "message.m6s.gadget.reinforce_hint_key": ("Look at a wooden wall, or down at a hatch, and hold %s to reinforce it",
                                              "나무 벽을 보고(해치는 내려다보고) %s 키를 누르고 있으면 보강돼요"),
    "message.m6s.hostage.carry_hint_key": ("Hold [%s] for 1.5 s to carry the hostage", "[%s] 키를 1.5초 누르고 있으면 업어요"),
}
# texts nothing shows any more (the shared gauge replaced the deploy and hold status lines)
STALE_KEYS = ["message.m6s.hostage.carrying", "message.m6s.hostage.reviving", "message.m6s.rappel.hooking", "message.m6s.reinforce.deploying",
              "message.m6s.barricade.deploying", "message.m6s.shield.picking", "message.m6s.gadget.charge_hold"]
for lang, idx in (("en_us", 0), ("ko_kr", 1)):
    path = os.path.join(A, "lang", f"{lang}.json")
    data = json.load(open(path, encoding="utf-8")) if os.path.exists(path) else {}
    for k, v in NAMES.items():
        data[f"block.{NS}.{k}"] = v[idx]
    for k, v in ITEMS.items():
        data[f"item.{NS}.{k}"] = v[idx]
    for k, v in MSG.items():
        data[k] = v[idx]
    for k in STALE_KEYS:
        data.pop(k, None)
    data[f"entity.{NS}.hostage"] = ("Hostage", "인질")[idx]
    data[f"entity.{NS}.charge"] = ("Charge", "폭약")[idx]
    data[f"entity.{NS}.proximity_mine"] = ("Proximity mine", "근접 지뢰")[idx]
    data[f"entity.{NS}.drone"] = ("Drone", "드론")[idx]
    data[f"entity.{NS}.gas_cloud"] = ("Gas", "독가스")[idx]
    data[f"entity.{NS}.jammer"] = ("Signal disruptor", "신호 교란기")[idx]
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, indent=1, ensure_ascii=False)
tag = os.path.join(RES, "data", "tacz", "tags", "blocks")
os.makedirs(tag, exist_ok=True)
with open(os.path.join(tag, "bullet_ignore.json"), "w", encoding="utf-8") as fh:
    json.dump({"replace": False, "values": [f"{NS}:{w}" for w in WOOD] + [f"{NS}:barricade"]}, fh,
              separators=(",", ":"))
# the user's sounds (mono ogg in assets/m6s/sounds: cut by hand, reinforce_deploy and drone_whirr by tools/make_sounds.py)
# (what tools/make_step_sounds.py recorded over the vanilla steps, and its gear and landing sounds, is kept: see below)
with open(os.path.join(A, "sounds.json"), encoding="utf-8") as fh:
    RECORDED = {k: v for k, v in json.load(fh).items()
                if (k.startswith("step_") or k.startswith("gear_") or k == "land") and v["sounds"][0]["name"].startswith(f"{NS}:")}
save_json("sounds.json", {
    "barricade_hit": {"subtitle": "subtitles.m6s.barricade_hit", "sounds": [{"name": f"{NS}:barricade_hit{i}"} for i in (1, 2, 3)]},
    "barricade_break": {"subtitle": "subtitles.m6s.barricade_break", "sounds": [{"name": f"{NS}:barricade_break", "attenuation_distance": 20}]},
    "hard_breach": {"subtitle": "subtitles.m6s.hard_breach", "sounds": [{"name": f"{NS}:hard_breach", "attenuation_distance": 24}]},
    "reinforce_deploy": {"subtitle": "subtitles.m6s.reinforce_deploy", "sounds": [{"name": f"{NS}:reinforce_deploy", "attenuation_distance": 20}]},
    "drone_whirr": {"subtitle": "subtitles.m6s.drone_whirr", "sounds": [{"name": f"{NS}:drone_whirr", "attenuation_distance": 12}]},
    # rappel, cut from the user's R6 clip by tools/make_rappel_sounds.py
    "rappel_hook": {"subtitle": "subtitles.m6s.rappel_hook", "sounds": [{"name": f"{NS}:rappel_hook", "attenuation_distance": 16}]},
    # the R6 barricade deploy, 3 s (tools/make_barricade_sounds.py)
    "barricade_deploy": {"subtitle": "subtitles.m6s.barricade_deploy", "sounds": [{"name": f"{NS}:barricade_deploy", "attenuation_distance": 20}]},
    "rappel_step": {"subtitle": "subtitles.m6s.rappel_step", "sounds": [{"name": f"{NS}:rappel_step{i}", "attenuation_distance": 16}
                                                                       for i in range(1, 6)]},
    "rappel_move": {"subtitle": "subtitles.m6s.rappel_move", "sounds": [{"name": f"{NS}:rappel_move", "attenuation_distance": 16}]},
    "rappel_entry": {"subtitle": "subtitles.m6s.rappel_entry", "sounds": [{"name": f"{NS}:rappel_entry", "attenuation_distance": 24}]},
    # the user's breach blast (ref/breach_snd), both breach charges' bang
    "breach_blast": {"subtitle": "subtitles.m6s.breach_blast", "sounds": [{"name": f"{NS}:breach_blast", "attenuation_distance": 24}]},
    # the breaching hammer (siege/Sledge): vanilla files as placeholders until the user's clips
    "sledge_swing": {"subtitle": "subtitles.m6s.sledge_swing", "sounds": [{"name": f"minecraft:entity/player/attack/sweep{i}", "attenuation_distance": 12}
                                                                         for i in (1, 2, 3)]},
    "sledge_hit": {"subtitle": "subtitles.m6s.sledge_hit", "sounds": [{"name": "minecraft:mob/zombie/woodbreak", "attenuation_distance": 24}]},
    "sledge_clang": {"subtitle": "subtitles.m6s.sledge_clang", "sounds": [{"name": f"minecraft:mob/zombie/metal{i}", "attenuation_distance": 24}
                                                                         for i in (1, 2, 3)]},
    # the signal disruptor (siege/Jammer): placeholders too; the hum is a loop for anyone within a few blocks
    "jammer_hum": {"subtitle": "subtitles.m6s.jammer_hum", "sounds": [{"name": "minecraft:block/beacon/ambient", "attenuation_distance": 8}]},
    "jammer_on": {"subtitle": "subtitles.m6s.jammer_on", "sounds": [{"name": "minecraft:block/beacon/activate", "attenuation_distance": 12}]},
    "jammer_off": {"subtitle": "subtitles.m6s.jammer_off", "sounds": [{"name": "minecraft:block/beacon/deactivate", "attenuation_distance": 12}]},
})
# other players' steps by surface and gait (match/Footsteps): vanilla's files for now, each gait with its own reach
STEP_FILES = {"wood": [f"step/wood{i}" for i in range(1, 7)], "metal": [f"block/netherite/step{i}" for i in range(1, 7)],
              "carpet": [f"step/cloth{i}" for i in range(1, 5)], "stone": [f"step/stone{i}" for i in range(1, 7)],
              "glass": [f"random/glass{i}" for i in range(1, 4)],
              "grass": [f"step/grass{i}" for i in range(1, 7)] + [f"step/gravel{i}" for i in range(1, 5)]}
with open(os.path.join(A, "sounds.json"), encoding="utf-8") as fh:
    sound_defs = json.load(fh)
for surf, files in STEP_FILES.items():
    for gait, reach in (("sprint", 20), ("walk", 16), ("crouch", 6)):
        sound_defs[f"step_{surf}_{gait}"] = {"sounds": [{"name": f"minecraft:{f}", "attenuation_distance": reach, **({"volume": 0.35} if surf == "glass" else {})}
                                                        for f in files]}
sound_defs.update(RECORDED)
save_json("sounds.json", sound_defs)

# contact sheet of the block textures
cs = Image.new("RGBA", (16 * 4 * 4 + 12, 16 * 4 * len(BASES)), (40, 40, 44, 255))
for i, t in enumerate(sheet):
    cs.paste(t.resize((64, 64), Image.NEAREST), ((i % 4) * 68, (i // 4) * 64))
cs.save(os.path.join(ROOT, "tools", "siege_blocks_preview.png"))
img.resize((TEX * 4, TEX * 4), Image.NEAREST).save(os.path.join(ROOT, "tools", "hostage_texture_preview.png"))
print("blocks", len(BASES), "hostage faces", len(placed), "texture rows", shelf.y + shelf.h)
