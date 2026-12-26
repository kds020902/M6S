"""One-off: the reinforced wall rebuilt after R6 Siege's (slats, hinges, brass anchors, rails, header, base, ram and
lever; anchor tips on the attackers' side), its deploy ghosts, the folded unit in hand, and the two new sounds."""
import os

p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


start = s.index("# ---------------------------------------------------------------- R6 reinforced wall")
end = s.index("# deployable shield: a steel plate")
NEW = r'''# ---------------------------------------------------------------- R6 reinforced wall
# Built after Siege's (R6 wiki "Reinforcement", Ubisoft's "Behind the wall: tools of defense" blog, in-game
# screenshots). The defenders' side (FACING): rolled steel slats joined by red hinge plates, brass anchor heads on
# red mounts, oxblood rails down the panel's outer edges, a header cap on the top cell, the base the folded unit
# stands on in the bottom cell, and across the bottom cell a horizontal ram whose red lever fires the anchors. The
# attackers' side: flat grey steel with the four-pointed tips of the anchors that went through.
# PART and SIDE (left / right as the defender sees it, single, inner) pick the model. DeployClient draws the same
# pieces (the reinforced_ghost_* models) while the panel goes up.
STEEL = (58, 72, 82)
OXBLOOD = (116, 34, 30)
HINGE = (176, 46, 38)
PARTS = ("bottom", "middle", "top")
SIDES = ("single", "left", "right", "inner")
# anchor heads per part in model px of the north model: x from its west edge, y up
ANCHORS = {"bottom": [(4, 6.5), (12, 8.5)], "middle": [(4.5, 9.5), (11.5, 5)], "top": [(4, 6), (12, 9.5)]}
LEVER_PIVOT = {"right": 4.75, "single": 3.0}   # x of the lever's pivot; y 12.5, z -4.3 (DeployClient uses these)
FLOOR_BOLTS = [(3, 3), (13, 3), (3, 13), (13, 13)]
BIG_BOLTS = [(3, 3), (16, 3), (29, 3), (3, 16), (29, 16), (3, 29), (16, 29), (29, 29)]   # over a 2 x 2 hatch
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
        d.rectangle([u - 4, v - 4, u + 3, v + 3], fill=HINGE + (255,), outline=(90, 26, 22, 255))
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
    for b in ([size // 2 - 2] if size == 32 else [size // 3 - 2, 2 * size // 3 - 2]):
        d.rectangle([rim, b, size - rim - 1, b + 3], fill=HINGE + (255,))
    for x, z in bolts:
        u, v = int(round(2 * x)), int(round(2 * z))
        d.rectangle([u - 4, v - 4, u + 3, v + 3], fill=HINGE + (255,), outline=(90, 26, 22, 255))
    return im


TX = os.path.join(A, "textures", "block")
for part in PARTS:
    tex_slats(60 + len(part), part).save(os.path.join(TX, f"reinforced_slats_{part}.png"))
    tex_back(70 + len(part), [(2 * x, 32 - 2 * y) for x, y in ANCHORS[part]]).save(os.path.join(TX, f"reinforced_back_{part}.png"))
tex_fill(81, OXBLOOD, 6, (156, 76, 62)).save(os.path.join(TX, "reinforced_frame.png"))
tex_fill(82, (36, 36, 40), 3).save(os.path.join(TX, "reinforced_tip.png"))
tex_fill(83, (28, 28, 30), 2).save(os.path.join(TX, "reinforced_grip.png"))
tex_edge(84).save(os.path.join(TX, "reinforced_edge.png"))
tex_chrome(85).save(os.path.join(TX, "reinforced_chrome.png"))
tex_housing(86).save(os.path.join(TX, "reinforced_housing.png"))
tex_brass(87).save(os.path.join(TX, "reinforced_brass.png"))
tex_floor_top(88, 32, FLOOR_BOLTS).save(os.path.join(TX, "reinforced_floor_top.png"))
tex_back(89, [(2 * x, 32 - 2 * z) for x, z in FLOOR_BOLTS]).save(os.path.join(TX, "reinforced_floor_back.png"))
tex_floor_top(90, 64, BIG_BOLTS).save(os.path.join(TX, "reinforced_hatch_big.png"))
tex_back(91, [(2 * x, 64 - 2 * z) for x, z in BIG_BOLTS], 64).save(os.path.join(TX, "reinforced_hatch_big_back.png"))
for old in ("reinforced_outer", "reinforced_inner", "reinforced_inner_plain", "reinforced_piston"):
    if os.path.exists(os.path.join(TX, f"{old}.png")):
        os.remove(os.path.join(TX, f"{old}.png"))
for old in ("reinforced_wall_bottom", "reinforced_wall_middle", "reinforced_wall_top", "reinforced_ghost_plate",
            "reinforced_ghost_strut", "reinforced_ghost_floor"):
    if os.path.exists(os.path.join(A, "models", "block", f"{old}.json")):
        os.remove(os.path.join(A, "models", "block", f"{old}.json"))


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


def ram(side):
    """The horizontal ram across the bottom cells: its cylinder from the left bracket, the rod and clevis on the right."""
    if side == "left":
        return [ebox([12, 10.5, -2.5], [14, 14.5, 0], "#f", FRONT), ebox([0, 11.5, -3.5], [12, 13.5, -1.5], "#h", FRONT)]
    if side == "inner":
        return [ebox([0, 11.5, -3.5], [16, 13.5, -1.5], "#h", ("north", "up", "down"))]
    if side == "right":
        return [ebox([6, 12, -3], [16, 13, -2], "#c", FRONT), ebox([3.5, 11.25, -3.75], [6, 13.75, -1.25], "#f", FRONT),
                ebox([2, 10.5, -2.5], [3.5, 14.5, 0], "#f", FRONT)]
    return [ebox([12, 10.5, -2.5], [14, 14.5, 0], "#f", FRONT), ebox([7, 11.5, -3.5], [12, 13.5, -1.5], "#h", FRONT),
            ebox([4, 12, -3], [7, 13, -2], "#c", FRONT), ebox([2, 11.25, -3.75], [4, 13.75, -1.25], "#f", FRONT)]


def lever(side):
    """The red lever, at rest along the ram (pulled down from straight up, which is how DeployClient starts it)."""
    px = LEVER_PIVOT[side]
    return [ebox([px - 0.6, 11.9, -4.9], [px + 9.5, 13.1, -3.7], "#f"), ebox([px + 7.5, 11.6, -5.2], [px + 10, 13.4, -3.7], "#g"),
            ebox([px - 0.9, 11.6, -4.6], [px + 0.9, 13.4, -3.4], "#c")]


def frame_parts(part, side):
    els = []
    if side in ("left", "single"):
        els.append(ebox([14.5, 0, -1.5], [16, 16, 0], "#f", FRONT))
    if side in ("right", "single"):
        els.append(ebox([0, 0, -1.5], [1.5, 16, 0], "#f", FRONT))
    if part == "top":
        els.append(ebox([0, 13, -3], [16, 16, 0], "#f", FRONT))
    if part == "bottom":
        els += ram(side)
    return els


def anchors(part):
    return [ebox([x - 1.25, y - 1.25, -0.7], [x + 1.25, y + 1.25, 0], "#r", FRONT, full=("north",)) for x, y in ANCHORS[part]]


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


for part in PARTS:
    for side in SIDES:
        els = [cube({"north": "#s", "south": "#b", "east": "#e", "west": "#e", "up": "#e", "down": "#e"})]
        els += (BASE if part == "bottom" else []) + frame_parts(part, side) + anchors(part)
        if part == "bottom" and side in LEVER_PIVOT:
            els += lever(side)
        save_json(f"models/block/reinforced_wall_{part}_{side}.json", {"parent": "minecraft:block/block", "elements": els,
                  "textures": tx(s=f"reinforced_slats_{part}", b=f"reinforced_back_{part}")})
        # the ghost: the same front without the wall behind it, a hair in front of the wood it covers
        save_json(f"models/block/reinforced_ghost_panel_{part}_{side}.json", {"parent": "minecraft:block/block",
                  "textures": tx(s=f"reinforced_slats_{part}"),
                  "elements": [ebox([0, 0, -0.06], [16, 16, -0.05], "#s", ("north",))] + frame_parts(part, side)})
    save_json(f"models/block/reinforced_ghost_anchors_{part}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                     "elements": anchors(part)})
    save_json(f"models/block/reinforced_ghost_tips_{part}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                  "elements": [e for x, y in ANCHORS[part] for e in cross(x, y, 0, "z")]})
save_json("models/block/reinforced_ghost_base.json", {"parent": "minecraft:block/block", "textures": tx(), "elements": BASE})
for side in LEVER_PIVOT:
    save_json(f"models/block/reinforced_ghost_lever_{side}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                   "elements": lever(side)})

# floors and hatches: the plate laid on top, bolted down; one plate over a 2 x 2 (QUAD)
FT = tx(k="reinforced_floor_back", p="reinforced_floor_top")
save_json("models/block/reinforced_floor.json", {"parent": "minecraft:block/block", "textures": FT, "elements": [
    cube({"north": "#e", "south": "#e", "east": "#e", "west": "#e", "up": "#p", "down": "#k"})] + [bolt(x, z) for x, z in FLOOR_BOLTS]})
for q, (u0, v0) in QUADS.items():
    ox, oz = 2 * u0, 2 * v0
    els = [cube({"north": "#e", "south": "#e", "east": "#e", "west": "#e", "up": "#p", "down": "#k"},
                {"up": [u0, v0, u0 + 8, v0 + 8], "down": [u0, 16 - v0 - 8, u0 + 8, 16 - v0]})]
    for x, z in BIG_BOLTS:
        if (16 if x >= 16 else 0) == ox and (16 if z >= 16 else 0) == oz:
            els.append(bolt(x - ox, z - oz))
    save_json(f"models/block/reinforced_floor_{q}.json", {"parent": "minecraft:block/block", "elements": els,
              "textures": tx(k="reinforced_hatch_big_back", p="reinforced_hatch_big")})
save_json("models/block/reinforced_ghost_floor_single.json", {"parent": "minecraft:block/block", "textures": FT, "elements": [
    ebox([0, 16.02, 0], [16, 16.3, 16], "#p", ("up", "north", "south", "east", "west"), full=("up",), texmap={"north": "#e", "south": "#e", "east": "#e", "west": "#e"})]})
save_json("models/block/reinforced_ghost_floor_big.json", {"parent": "minecraft:block/block",
          "textures": tx(p="reinforced_hatch_big"), "elements": [
    {"from": [0, 16.02, 0], "to": [32, 16.3, 32], "faces": {"up": {"texture": "#p", "uv": [0, 0, 16, 16]},
                                                            **{k: {"texture": "#e", "uv": [0, 0, 16, 0.3]} for k in ("north", "south", "east", "west")}}}]})
save_json("models/block/reinforced_ghost_bolts_single.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                              "elements": [bolt(x, z) for x, z in FLOOR_BOLTS]})
save_json("models/block/reinforced_ghost_bolts_big.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                           "elements": [bolt(x, z) for x, z in BIG_BOLTS]})
save_json("models/block/reinforced_ghost_tips_floor_single.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                   "elements": [e for x, z in FLOOR_BOLTS for e in cross(x, z, 0, "y")]})
save_json("models/block/reinforced_ghost_tips_floor_big.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                "elements": [e for x, z in BIG_BOLTS for e in cross(x, z, 0, "y")]})

variants = {}
QS = ["single"] + list(QUADS)
for f, r in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
    for part in PARTS:
        for side in SIDES:
            for q in QS:
                variants[f"facing={f},part={part},quad={q},side={side}"] = {"model": f"{NS}:block/reinforced_wall_{part}_{side}", **({"y": r} if r else {})}
for part in PARTS:
    for side in SIDES:
        for q in QS:
            variants[f"facing=up,part={part},quad={q},side={side}"] = {"model": f"{NS}:block/reinforced_floor" + ("" if q == "single" else f"_{q}")}
save_json("blockstates/reinforced_wall.json", {"variants": variants})
save_json("models/item/reinforced_wall.json", {"parent": f"{NS}:block/reinforced_wall_middle_single"})

'''
s = s[:start] + NEW + s[end:]

# the reinforcement in hand: the folded unit (slat stack on its base, header folded on top, carry handle)
rep('''save_json("models/item/reinforcement_held.json", {"parent": "minecraft:block/block", "textures": RT, "elements": [
    {"from": [1, 1, 6], "to": [15, 15, 9], "faces": {"north": {"texture": "#i"}, "south": {"texture": "#o"}, "east": {"texture": "#e"},
                                                     "west": {"texture": "#e"}, "up": {"texture": "#e"}, "down": {"texture": "#e"}}},
    box([6.5, 1, 3.5], [9.5, 15, 6], "#p")],''',
    '''save_json("models/item/reinforcement_held.json", {"parent": "minecraft:block/block",
                                                  "textures": tx(s="reinforced_slats_middle", b="reinforced_back_middle"), "elements": [
    ebox([1, 2.5, 5.5], [15, 12, 9.5], "#s", texmap={"south": "#b", "east": "#f", "west": "#f", "up": "#f", "down": "#f"}),
    ebox([0.5, 0, 5], [15.5, 2.5, 10], "#f"), ebox([0.5, 12, 5], [15.5, 13.5, 10], "#f"), ebox([6, 13.5, 7], [10, 15, 8], "#h"),
    ebox([2, 6, 4.8], [4.5, 8.5, 5.5], "#r", full=("north",)), ebox([11.5, 8, 4.8], [14, 10.5, 5.5], "#r", full=("north",))],''')
# while the folded unit stands on the floor (DeployClient.placed) the hand is empty; the inventory keeps the icon
rep('''save_json("models/item/reinforcement.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/reinforcement_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/reinforcement"}}
                                                              for p in ("gui", "ground", "fixed")}})''',
    '''save_json("models/item/reinforcement.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/reinforcement_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/reinforcement"}}
                                                              for p in ("gui", "ground", "fixed")},
                                             "overrides": [{"predicate": {f"{NS}:placed": 1}, "model": f"{NS}:item/reinforcement_placed"}]})
save_json("models/item/reinforcement_empty.json", {"parent": "minecraft:block/block", "textures": {"particle": f"{NS}:block/reinforced_frame"},
                                                   "elements": []})
save_json("models/item/reinforcement_placed.json", {"loader": "forge:separate_transforms",
                                                    "base": {"parent": f"{NS}:item/reinforcement_empty"},
                                                    "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/reinforcement"}}
                                                                     for p in ("gui", "ground", "fixed")}})''')
# the icon: the slatted panel in its red frame, brass heads, a hinge
rep('''def draw_reinforce(d, im):
    d.rectangle([2, 1, 13, 14], fill=(96, 100, 106, 255), outline=(48, 50, 54, 255))
    for x, y in ((3, 2), (12, 2), (3, 13), (12, 13)):
        d.point((x, y), fill=(170, 174, 180, 255))
    for x in range(2, 14):
        if (x // 2) % 2 == 0:
            d.point((x, 8), fill=(210, 176, 40, 255))''',
    '''def draw_reinforce(d, im):
    d.rectangle([2, 0, 13, 15], fill=(116, 34, 30, 255), outline=(66, 18, 16, 255))
    for y in range(3, 14):
        c = [(118, 132, 140), (68, 82, 92), (30, 36, 42)][(y - 3) % 3]
        d.line([(3, y), (12, y)], fill=c + (255,))
    d.rectangle([2, 0, 13, 2], fill=(150, 52, 44, 255), outline=(66, 18, 16, 255))
    d.rectangle([7, 6, 9, 7], fill=(190, 52, 42, 255))
    for x, y in ((5, 9), (10, 5)):
        d.rectangle([x - 1, y - 1, x, y], fill=(222, 180, 100, 255))
    d.line([(3, 12), (12, 12)], fill=(150, 130, 96, 255))''')
rep('''    "subtitles.m6s.hard_breach": ("Hard breach burns", "하드 브리처가 타오름"),''',
    '''    "subtitles.m6s.hard_breach": ("Hard breach burns", "하드 브리처가 타오름"),
    "subtitles.m6s.reinforce_deploy": ("Wall being reinforced", "벽 보강 중"),
    "subtitles.m6s.drone_whirr": ("Drone whirs", "드론 모터 소리"),''')
rep('''    "hard_breach": {"subtitle": "subtitles.m6s.hard_breach", "sounds": [{"name": f"{NS}:hard_breach", "attenuation_distance": 24}]},
})''', '''    "hard_breach": {"subtitle": "subtitles.m6s.hard_breach", "sounds": [{"name": f"{NS}:hard_breach", "attenuation_distance": 24}]},
    "reinforce_deploy": {"subtitle": "subtitles.m6s.reinforce_deploy", "sounds": [{"name": f"{NS}:reinforce_deploy", "attenuation_distance": 20}]},
    "drone_whirr": {"subtitle": "subtitles.m6s.drone_whirr", "sounds": [{"name": f"{NS}:drone_whirr", "attenuation_distance": 12}]},
})''')
rep('''# the user's sounds (mono ogg in assets/m6s/sounds, cut by hand)''',
    '''# the user's sounds (mono ogg in assets/m6s/sounds: cut by hand, reinforce_deploy and drone_whirr by tools/make_sounds.py)''')
open(p, "w", encoding="utf-8").write(s)
print("reinforce assets patched")
