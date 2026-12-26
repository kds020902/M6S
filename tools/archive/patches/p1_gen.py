P = 'E:/CurseForge/m6s-mod/tools/make_siege_assets.py'
s = open(P, encoding='utf-8').read()


def rep(a, b):
    global s
    n = s.count(a)
    assert n == 1, (n, a[:90])
    s = s.replace(a, b)


rep('''# R6 barricade boards: (texture rows top..bottom, tone, nail columns); the model's boards sit on these rows
BOARD_ROWS = [((1, 3), 1.04, (1, 13)), ((5, 7), 0.86, (2, 14)), ((9, 11), 1.0, (1, 12)), ((13, 15), 0.92, (3, 14))]


def tex_barricade(seed):
    """Rough pine boards with grain, dark edges and nail heads; the gaps between boards are left out by the model."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    base = (176, 138, 88)
    for (y0, y1), tone, nails in BOARD_ROWS:
        knot = rnd.randint(3, 12)
        for y in range(y0, y1 + 1):
            for x in range(16):
                c = tuple(v * tone for v in base)
                if (x + y * 3 + rnd.randint(0, 1)) % 7 == 0:
                    c = mix(c, (0, 0, 0), 0.14)           # grain
                if y in (y0, y1):
                    c = mix(c, (0, 0, 0), 0.22)
                if abs(x - knot) <= 1 and y == (y0 + y1) // 2:
                    c = mix(c, (60, 36, 18), 0.55)
                im.putpixel((x, y), noisy(c, 5, rnd))
        for x in nails:
            im.putpixel((x, (y0 + y1) // 2), (64, 64, 70, 255))
            im.putpixel((x, (y0 + y1) // 2 - 1), (150, 150, 158, 255))
    for y in (0, 4, 8, 12):        # gap rows, never shown on the boards
        for x in range(16):
            im.putpixel((x, y), (110, 82, 50, 255))
    return im


''', '')

rep('''        if s == 3:  # holes
            for _ in range(3):
                cx, cy = rnd.randint(3, 12), rnd.randint(3, 12)
                for dx in (-1, 0, 1):
                    for dy in (-1, 0):
                        xi, yi = (cx + dx) % 16, (cy + dy) % 16
                        if px[xi, yi][3] > 0:
                            if kind == "barricade":
                                px[xi, yi] = (0, 0, 0, 0)
                            else:
                                px[xi, yi] = (24, 18, 14, 255) if kind == "wood" else (52, 52, 52, 255)''',
'''        if s == 3:  # holes
            for _ in range(3):
                cx, cy = rnd.randint(3, 12), rnd.randint(3, 12)
                for dx in (-1, 0, 1):
                    for dy in (-1, 0):
                        xi, yi = (cx + dx) % 16, (cy + dy) % 16
                        if px[xi, yi][3] > 0:
                            px[xi, yi] = (24, 18, 14, 255) if kind == "wood" else (52, 52, 52, 255)''')

rep('''    "cinder_wall": lambda: tex_cinder(14),
    "barricade": lambda: tex_barricade(15),
}''', '''    "cinder_wall": lambda: tex_cinder(14),
}''')

rep('''def barricade_model(tex):
    """R6 barricade cell, boards running along x across the middle of the cell (z 6..11), two diagonal braces."""
    els = []
    # (x from, x to, texture rows, z from, z to): boards alternate a little front and back, uneven ends
    for (x0, x1), ((r0, r1), _t, _n), (z0, z1) in zip(((0, 16), (0, 15), (1, 16), (0, 16)), BOARD_ROWS,
                                                       ((7, 9), (8, 10), (7, 9), (8, 10))):
        y0, y1 = 16 - (r1 + 1), 16 - r0
        faces = {f: {"texture": "#b"} for f in ("north", "south", "up", "down", "east", "west")}
        els.append({"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": faces})
    for (z0, z1), ang in (((9.5, 11), 22.5), ((5, 6.5), -22.5)):
        uv = {"north": [0, 5, 16, 8], "south": [0, 5, 16, 8], "up": [0, 5, 16, 6], "down": [0, 7, 16, 8],
              "east": [0, 5, 2, 8], "west": [14, 5, 16, 8]}
        els.append({"from": [-2.5, 6.5, z0], "to": [18.5, 9.5, z1], "rotation": {"origin": [8, 8, (z0 + z1) / 2], "axis": "z", "angle": ang},
                    "faces": {f: {"texture": "#b", "uv": uv[f]} for f in uv}})
    return {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "textures": {"b": tex, "particle": tex},
            "elements": els}


sheet = []
for i, (bid, make) in enumerate(BASES.items()):
    kind = "barricade" if bid == "barricade" else "concrete" if bid in CONCRETE else "wood"''',
'''sheet = []
for i, (bid, make) in enumerate(BASES.items()):
    kind = "concrete" if bid in CONCRETE else "wood"''')

rep('''        t.save(os.path.join(A, "textures", "block", f"{bid}_{k}.png"))
        if kind == "barricade":
            save_json(f"models/block/{bid}_{k}.json", barricade_model(f"{NS}:block/{bid}_{k}"))
            for axis, rot in (("x", 0), ("z", 90)):
                variants[f"axis={axis},crack={k}"] = {"model": f"{NS}:block/{bid}_{k}", **({"y": rot} if rot else {})}
        else:
            save_json(f"models/block/{bid}_{k}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{bid}_{k}"}})
            if bid in ("floor_oak", "floor_walnut"):   # the boards run along `axis`: x as drawn, z turned a quarter
                for axis, rot in (("x", 0), ("z", 90)):
                    variants[f"axis={axis},crack={k}"] = {"model": f"{NS}:block/{bid}_{k}", **({"y": rot} if rot else {})}
            else:
                variants[f"crack={k}"] = {"model": f"{NS}:block/{bid}_{k}"}
        sheet.append(t)
    save_json(f"blockstates/{bid}.json", {"variants": variants})
    save_json(f"models/item/{bid}.json", {"parent": f"{NS}:block/{bid}_0"})
''', '''        t.save(os.path.join(A, "textures", "block", f"{bid}_{k}.png"))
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
# buckles down each side (on both faces, nailed to the frame beside the opening), one big yellow X sprayed across the
# whole barricade. Model space faces north: the panel z 0.5..2 against the cell's north face (the opening), the
# defenders' side +z; boards B0..B3 bottom up (y 4k+0.25..4k+3.75); a window's bottom row (PART's low places) has a
# skirt board hanging below the sill. Each cell draws its part of the X and the straps by its place (PART: w x h,
# column ix from the defenders' left = west, row iy from the bottom), so a barricade is one picture.
for k in range(4):
    for ext in ("png",):
        for old in (f"textures/block/barricade_{k}.{ext}", f"models/block/barricade_{k}.json"):
            if os.path.exists(os.path.join(A, *old.split("/"))):      # the old crack-stage barricade
                os.remove(os.path.join(A, *old.split("/")))

OLIVE = (72, 80, 48)
YELLOW = (232, 190, 34)


def tex_board(seed, holed):
    """four board faces, strip k (rows 12-4k..15-4k) for board k: olive with grain, a lit top edge and a dark bottom
    one, darker ends; holed: shot through, small holes with raw wood round them (cutout: see-through)"""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for k in range(4):
        tone, y0 = (1.06, 0.9, 1.0, 0.94)[k], 12 - 4 * k
        knot = rnd.randint(2, 13)
        for y in range(y0, y0 + 4):
            for x in range(16):
                c = tuple(v * tone for v in OLIVE)
                if (x * 2 + y * 5 + rnd.randint(0, 2)) % 9 == 0:
                    c = mix(c, (0, 0, 0), 0.2)              # grain
                if y == y0:
                    c = mix(c, (255, 255, 255), 0.1)
                if y == y0 + 3:
                    c = mix(c, (0, 0, 0), 0.32)
                if x in (0, 15):
                    c = mix(c, (0, 0, 0), 0.22)
                if abs(x - knot) <= 1 and y == y0 + 1 + k % 2:
                    c = mix(c, (28, 32, 16), 0.5)
                im.putpixel((x, y), noisy(c, 4, rnd))
    if holed:
        hr = random.Random(seed + 7)
        for k in range(4):
            y0 = 12 - 4 * k
            for n in range(3):
                x, y = hr.randint(2, 13), y0 + hr.randint(1, 2)
                holes = [(x, y)] + ([(x + 1, y)] if n == 0 else [])
                for hx, hy in holes:
                    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, -1)):
                        xx, yy = hx + dx, hy + dy
                        if 0 <= xx < 16 and y0 <= yy < y0 + 4 and im.getpixel((xx, yy))[3] and (xx, yy) not in holes:
                            im.putpixel((xx, yy), clamp(mix(im.getpixel((xx, yy)), (156, 132, 88), 0.55)) + (255,))
                for hx, hy in holes:
                    im.putpixel((hx, hy), (0, 0, 0, 0))
    return im


def tex_strap(seed):
    """yellow webbing: columns 0..3 the strap's face (stitched edges, a steel rivet every 4 rows), the rest plain"""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = YELLOW if (x + y) % 2 else mix(YELLOW, (0, 0, 0), 0.08)    # the weave
            if x in (0, 3):
                c = mix(YELLOW, (90, 60, 10), 0.35)                       # stitching
            im.putpixel((x, y), noisy(c, 5, rnd))
    for y in (1, 5, 9, 13):
        im.putpixel((1, y), (196, 198, 204, 255))
        im.putpixel((2, y), (128, 130, 138, 255))
        im.putpixel((1, y + 1), (96, 98, 104, 255))
        im.putpixel((2, y + 1), (70, 72, 78, 255))
    return im


def tex_metal(seed):
    """steel; its top-left 4 x 3 is a buckle's face (a frame round a dark slot with the prong across)"""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy((150, 154, 160) if (x + y) % 5 else (178, 182, 188), 4, rnd))
    for x, y in ((1, 1), (2, 1)):
        im.putpixel((x, y), (40, 40, 44, 255))
    im.putpixel((1, 1), (96, 98, 104, 255))       # the prong
    for x in range(4):
        im.putpixel((x, 0), (196, 200, 206, 255))
    return im


def tex_x(w, h, seed):
    """one big X sprayed corner to corner over a w x h barricade (32 px a block): soft overspray, a few drips"""
    W, H = 32 * w, 32 * h
    rnd = random.Random(seed)
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    px = im.load()
    half = 2.6 + 0.8 * max(w, h)
    m = 4.0
    lines = (((m, m), (W - m, H - m)), ((W - m, m), (m, H - m)))

    def dist(x, y, a, b):
        ax, ay = a
        bx, by = b
        dx, dy = bx - ax, by - ay
        t = max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)))
        return math.hypot(x - ax - t * dx, y - ay - t * dy)

    for y in range(H):
        for x in range(W):
            d = min(dist(x + 0.5, y + 0.5, a, b) for a, b in lines)
            if d < half - 0.8 or d < half + 1.6 and rnd.random() < (half + 1.6 - d) / 2.6 * 0.7:
                px[x, y] = clamp(mix(YELLOW, (255, 236, 120), 0.25) if d < half * 0.4 else YELLOW) + (255,)
                px[x, y] = noisy(px[x, y][:3], 6, rnd)
    for _ in range(3 + w * h):                     # drips under the strokes
        (ax, ay), (bx, by) = lines[rnd.randint(0, 1)]
        t = rnd.uniform(0.15, 0.85)
        x, y = int(ax + (bx - ax) * t), int(ay + (by - ay) * t + half)
        for dy in range(rnd.randint(2, 7)):
            if 0 <= y + dy < H and 0 <= x < W:
                px[x, y + dy] = noisy(YELLOW, 6, rnd)
    for _ in range(18 * w * h):                    # specks of overspray
        x, y = rnd.randint(0, W - 1), rnd.randint(0, H - 1)
        if min(dist(x, y, a, b) for a, b in lines) < half + 4:
            px[x, y] = noisy(YELLOW, 8, rnd)
    return im


tex_board(1501, False).save(os.path.join(A, "textures", "block", "barricade_board.png"))
tex_board(1501, True).save(os.path.join(A, "textures", "block", "barricade_board_holed.png"))
tex_strap(1502).save(os.path.join(A, "textures", "block", "barricade_strap.png"))
tex_metal(1503).save(os.path.join(A, "textures", "block", "barricade_metal.png"))
for w in (1, 2, 3):
    for h in (1, 2, 3):
        tex_x(w, h, 1510 + 3 * w + h).save(os.path.join(A, "textures", "block", f"barricade_x_{w}x{h}.png"))

# BarricadeBlock.PARTS, in its order: each size's cells row by row, then each size's window bottom row
BAR_PARTS = [(w, h, ix, iy, False) for w in (1, 2, 3) for h in (1, 2, 3) for iy in range(h) for ix in range(w)]
BAR_PARTS += [(w, h, ix, 0, True) for w in (1, 2, 3) for h in (1, 2, 3) for ix in range(w)]
SIX = ("north", "south", "east", "west", "up", "down")


def bar_model(textures, els):
    return {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "ambientocclusion": False,
            "textures": {**textures, "particle": f"{NS}:block/barricade_board"}, "elements": els}


def board_el(k, y0=None, y1=None):
    """board k across the cell (or the skirt, y0..y1); its two faces show the same texture at the same spots"""
    y0 = 4 * k + 0.25 if y0 is None else y0
    y1 = 4 * k + 3.75 if y1 is None else y1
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
    # a window's bottom board with the skirt below it, hanging under the sill
    save_json(f"models/block/barricade_board0_low{sfx}.json", bar_model({"b": BOARD_TEX[holed]},
                                                                     [board_el(0), board_el(1, -3.75, -0.25)]))


def x_els(w, h, ix, iy, k):
    """board k's part of the X, on both faces just off the boards (the attackers' face mirrored to line up)"""
    u0, u1 = 16 * ix / w, 16 * (ix + 1) / w
    y0, y1 = 4 * k + 0.25, 4 * k + 3.75
    v = lambda y: 16 * (h - 1 - iy) / h + (16 - y) / h
    return [{"from": [0, y0, 0.45], "to": [16, y1, 0.45], "faces": {"north": {"uv": [u1, v(y1), u0, v(y0)], "texture": "#x"}}},
            {"from": [0, y0, 2.05], "to": [16, y1, 2.05], "faces": {"south": {"uv": [u0, v(y1), u1, v(y0)], "texture": "#x"}}}]


for w in (1, 2, 3):
    for h in (1, 2, 3):
        for iy in range(h):
            for ix in range(w):
                for k in range(4):
                    save_json(f"models/block/barricade_x_{w}{h}_{ix}{iy}_{k}.json",
                              bar_model({"x": f"{NS}:block/barricade_x_{w}x{h}"}, x_els(w, h, ix, iy, k)))


def strap_els(h, iy, low, right):
    """a side's strap down this cell: over the boards on both faces, on out across the frame beside the opening on
    the attackers' face (nailed on), and its buckles where 0.3 and 0.7 of the barricade's height fall in this cell"""
    lo = -3.75 if low else 0
    m = (lambda a, b: [16 - b, 16 - a]) if right else (lambda a, b: [a, b])
    f6 = lambda tex, uw: {f: {"uv": [0, 0, uw, 16] if f in ("north", "south") else [4, 0, 5, 16], "texture": tex} for f in SIX}
    els = []
    xa, xb = m(-1.5, 2.5)
    els.append({"from": [xa, lo, 0.05], "to": [xb, 16, 0.5], "faces": f6("#s", 4)})
    xa, xb = m(0.5, 2.5)
    els.append({"from": [xa, lo, 2.0], "to": [xb, 16, 2.45], "faces": f6("#s", 2)})
    for frac in (0.3, 0.7):
        yc = (frac * h - iy) * 16
        if not 1.5 <= yc <= 14.5:
            continue
        for (a, b), (z0, z1) in (((-0.5, 3.5), (-0.3, 0.05)), ((0, 3), (2.45, 2.85))):
            xa, xb = m(a, b)
            els.append({"from": [xa, yc - 1.5, z0], "to": [xb, yc + 1.5, z1],
                        "faces": {f: {"uv": [0, 0, 4, 3] if f in ("north", "south") else [8, 8, 9, 11], "texture": "#m"} for f in SIX}})
    return els


for side in ("l", "r"):
    for h in (1, 2, 3):
        for iy in range(h):
            for low in ((False, True) if iy == 0 else (False,)):
                save_json(f"models/block/barricade_strap_{side}_{h}{iy}{'_low' if low else ''}.json",
                          bar_model({"s": f"{NS}:block/barricade_strap", "m": f"{NS}:block/barricade_metal"},
                                    strap_els(h, iy, low, side == "r")))


def bar_parts(pred):
    return "|".join(str(i) for i, p in enumerate(BAR_PARTS) if pred(*p))


multipart = []
for facing, rot in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
    r = {"y": rot} if rot else {}
    for k in range(4):
        for holed in (False, True):
            sfx = "_holed" if holed else ""
            when = {"facing": facing, f"b{k}": "true", "holed": str(holed).lower()}
            if k == 0:
                multipart.append({"when": {**when, "part": bar_parts(lambda w, h, ix, iy, low: not low)},
                                  "apply": {"model": f"{NS}:block/barricade_board0{sfx}", **r}})
                multipart.append({"when": {**when, "part": bar_parts(lambda w, h, ix, iy, low: low)},
                                  "apply": {"model": f"{NS}:block/barricade_board0_low{sfx}", **r}})
            else:
                multipart.append({"when": when, "apply": {"model": f"{NS}:block/barricade_board{k}{sfx}", **r}})
    for w in (1, 2, 3):
        for h in (1, 2, 3):
            for iy in range(h):
                for ix in range(w):
                    parts = bar_parts(lambda pw, ph, pix, piy, low: (pw, ph, pix, piy) == (w, h, ix, iy))
                    for k in range(4):
                        multipart.append({"when": {"facing": facing, "part": parts, f"b{k}": "true"},
                                          "apply": {"model": f"{NS}:block/barricade_x_{w}{h}_{ix}{iy}_{k}", **r}})
    for side in ("l", "r"):
        for h in (1, 2, 3):
            for iy in range(h):
                for low in ((False, True) if iy == 0 else (False,)):
                    parts = bar_parts(lambda pw, ph, pix, piy, plow: ph == h and piy == iy and plow == low
                                      and pix == (0 if side == "l" else pw - 1))
                    multipart.append({"when": {"facing": facing, "part": parts},
                                      "apply": {"model": f"{NS}:block/barricade_strap_{side}_{h}{iy}{'_low' if low else ''}", **r}})
save_json("blockstates/barricade.json", {"multipart": multipart})
# the block's item: a whole one-block barricade
save_json("models/block/barricade_whole.json", bar_model(
    {"b": BOARD_TEX[False], "x": f"{NS}:block/barricade_x_1x1", "s": f"{NS}:block/barricade_strap", "m": f"{NS}:block/barricade_metal"},
    [board_el(k) for k in range(4)] + [e for k in range(4) for e in x_els(1, 1, 0, 0, k)]
    + strap_els(1, 0, False, False) + strap_els(1, 0, False, True)))
save_json("models/item/barricade.json", {"parent": f"{NS}:block/barricade_whole"})
''')

rep('''def draw_barricade(d, im):
    for y0 in (2, 7, 12):
        d.rectangle([1, y0, 14, y0 + 2], fill=(140, 104, 62, 255), outline=(84, 60, 34, 255))
    d.point((3, 3), fill=(70, 70, 74, 255))
    d.point((12, 8), fill=(70, 70, 74, 255))''',
'''def draw_barricade(d, im):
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
            d.point((x, y), fill=(246, 206, 46, 255))''')

rep('''save_json("models/item/barricade_kit_held.json", {"parent": "minecraft:block/block", "textures": {
    "b": f"{NS}:block/barricade_0", "s": f"{NS}:block/deploy_shield", "particle": f"{NS}:block/barricade_0"}, "elements": [''',
'''save_json("models/item/barricade_kit_held.json", {"parent": "minecraft:block/block", "textures": {
    "b": f"{NS}:block/barricade_board", "s": f"{NS}:block/barricade_strap", "particle": f"{NS}:block/barricade_board"}, "elements": [''')

# lang
rep('''    "message.m6s.rappel.barricaded": ("The barricade holds · hit it twice to weaken it, then crash in",
                                      "바리케이드가 막고 있어요 · 두 번 때려 약하게 만든 뒤 돌입하세요"),''',
'''    "message.m6s.rappel.barricaded": ("The barricade holds · knock out its lower boards first (shots, melee or a charge), then crash in",
                                      "바리케이드가 막고 있어요 · 아래쪽 판자를 먼저 부수고(사격·근접·폭약) 돌입하세요"),''')
rep('''    "message.m6s.gadget.barricade_hint": ("Crouch (Shift) in front of a door or window to put it up", "문이나 창문 앞에서 웅크리면(Shift) 설치돼요"),''',
'''    "message.m6s.gadget.barricade_hint": ("Face a door or window from inside and crouch (Shift) to put it up",
                                          "안쪽에서 문이나 창문을 바라보고 웅크리면(Shift) 설치돼요"),''')
rep('''    "message.m6s.barricade.no_opening": ("Barricade: crouch right in front of a door or window", "바리케이드: 문이나 창문 바로 앞에서 웅크리세요"),''',
'''    "message.m6s.barricade.no_opening": ("Barricade: face a door or window up close and crouch", "바리케이드: 문이나 창문을 바로 앞에서 바라보고 웅크리세요"),
    "message.m6s.barricade.no_room": ("Barricade: something is in the way in front of the opening", "바리케이드: 문이나 창문 앞을 물건이 막고 있어요"),
    "message.m6s.barricade.already": ("There is a barricade here already", "이미 바리케이드가 있어요"),''')
rep('''    "message.m6s.barricade.weak": ("Weakened barricade · sprint or jump into it to break through", "약해진 바리케이드 · 달리거나 점프해서 부수고 들어가세요"),
    "message.m6s.barricade.weak_rappel": ("Weakened barricade · jump to crash in", "약해진 바리케이드 · 점프로 돌입할 수 있어요"),''',
'''    "message.m6s.barricade.weak": ("Barricade broken open · sprint or jump into it to break through", "뚫린 바리케이드 · 달리거나 점프해서 부수고 들어가세요"),
    "message.m6s.barricade.weak_rappel": ("Barricade broken open · jump to crash in", "뚫린 바리케이드 · 점프로 돌입할 수 있어요"),''')

open(P, 'w', encoding='utf-8', newline='\n').write(s)
print('ok')
