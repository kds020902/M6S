"""One-off: R6 House's driveway gate (gate_panel), locked front door (front_door) and stone-base outer wall
(outer_stone_cream): registry, the charge's refusal, and their textures, models, blockstates and names."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/Siege.java", [
    ('public static final String[] OUTER = {"outer_brick_cream", "outer_siding_white", "outer_stucco_cream", "outer_stucco_white"};',
     'public static final String[] OUTER = {"outer_brick_cream", "outer_siding_white", "outer_stucco_cream", "outer_stucco_white",\n'
     '            "outer_stone_cream"};'),
    ("""    /** outer walls in one block: brick, siding or tan stucco outside, drywall inside (OuterWallBlock) */""",
     """    /** outer walls in one block: brick, siding, tan stucco or the stone base outside, drywall inside (OuterWallBlock) */"""),
    ("""            boolean brick = id.contains("brick") || id.contains("stucco");   // masonry: stone sound and hardness""",
     """            boolean brick = id.contains("brick") || id.contains("stucco") || id.contains("stone");   // masonry: stone sound and hardness"""),
    ("""            .mapColor(MapColor.METAL).strength(3f, 1200f).sound(SoundType.METAL).noLootTable().noOcclusion()));
""", """            .mapColor(MapColor.METAL).strength(3f, 1200f).sound(SoundType.METAL).noLootTable().noOcclusion()));
    /** R6 House's shut driveway gate and locked front door: solid as the walls, never open */
    public static final RegistryObject<Block> GATE_PANEL = BLOCKS.register("gate_panel", () -> new GatePanelBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WOOD).strength(1.0f, 3600000f).sound(SoundType.WOOD).noLootTable()));
    public static final RegistryObject<Block> FRONT_DOOR = BLOCKS.register("front_door", () -> new FrontDoorBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WOOD).strength(1.0f, 3600000f).sound(SoundType.WOOD).noLootTable().noOcclusion()));
"""),
    ("""        for (RegistryObject<Block> b : OUTER_WALLS.values()) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }""", """        for (RegistryObject<Block> b : OUTER_WALLS.values()) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }
        for (RegistryObject<Block> b : List.of(GATE_PANEL, FRONT_DOOR)) {
            BLOCK_ITEMS.add(M6S.ITEMS.register(b.getId().getPath(), () -> new BlockItem(b.get(), new Item.Properties())));
        }"""),
])
patch(J + "siege/SolidWallBlock.java", [
    ("""        this.outer = outer;
    }""", """        this.outer = outer;
    }

    /** the charge's refusal: message.m6s.gadget.<this> */
    public String refusal() {
        return outer ? "outer_wall" : "solid_wall";
    }"""),
])
patch(J + "siege/GadgetItem.java", [
    ("""            return w.outer ? "outer_wall" : "solid_wall";""", """            return w.refusal();"""),
])

G = ROOT + "tools/make_siege_assets.py"
patch(G, [
    ('''STUCCO_LOOKS = []''', '''def tex_stone(look):
    """The house's beige stone base: rough cut stone in tan courses (4, 5 and 4 px, a 1 px joint under each), the
    joints staggered; every stone its own tone, its top and left edge caught by the light and its bottom and right in
    shade, pits and chipped corners. The stones that run over the block's side edge are the same in every look (tone,
    grain, pits), so looks mix without a seam; the rest change from look to look."""
    base, mortar = (200, 168, 124), (146, 124, 96)
    courses = [(0, 3, [3, 11]), (5, 9, [7, 15]), (11, 14, [1, 6, 12])]   # stone rows from..to (a joint under), joint columns
    shared, own = random.Random(41), random.Random(4100 + look)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):                                     # the joints, the same in every look
        for x in range(16):
            im.putpixel((x, y), noisy(mortar, 4, shared))
    for top, bottom, joints in courses:
        for i, j in enumerate(joints):
            nxt = joints[(i + 1) % len(joints)]
            xs = [(j + 1 + k) % 16 for k in range((nxt - j - 1) % 16)]
            wraps = any(xs[k + 1] < xs[k] for k in range(len(xs) - 1))
            rnd = shared if wraps else own
            tone = rnd.uniform(-11, 11)
            warm = rnd.uniform(-4, 4)
            for k, x in enumerate(xs):
                for y in range(top, bottom + 1):
                    v = tone + rnd.uniform(-5, 5)
                    if y == top or k == 0:
                        v += 10 if y == top else 5           # the lit edge
                    if y == bottom or k == len(xs) - 1:
                        v -= 12 if y == bottom else 7        # the shaded edge
                    if rnd.random() < 0.08:
                        v -= 16                              # a pit
                    im.putpixel((x, y), clamp((base[0] + v + warm, base[1] + v, base[2] + v - warm)) + (255,))
            if not wraps and len(xs) > 3 and own.random() < 0.6:   # a chipped corner
                x = xs[0] if own.random() < 0.5 else xs[-1]
                im.putpixel((x, top if own.random() < 0.5 else bottom), noisy(mortar, 4, own))
    return im


STONE_LOOKS = []
for k in range(3):
    name = "stone_tan" if k == 0 else f"stone_tan_{k}"
    tex_stone(k).save(os.path.join(A, "textures", "block", f"{name}.png"))
    STONE_LOOKS.append((name, 0))
STUCCO_LOOKS = []'''),
    ('''         "outer_stucco_cream": ("stucco_tan", "drywall_cream_0"), "outer_stucco_white": ("stucco_tan", "drywall_white_0")}''',
     '''         "outer_stucco_cream": ("stucco_tan", "drywall_cream_0"), "outer_stucco_white": ("stucco_tan", "drywall_white_0"),
         "outer_stone_cream": ("stone_tan", "drywall_cream_0")}'''),
    ('''    looks = STUCCO_LOOKS if outside == "stucco_tan" else [(outside, 0)]''',
     '''    looks = {"stucco_tan": STUCCO_LOOKS, "stone_tan": STONE_LOOKS}.get(outside, [(outside, 0)])'''),
    ('''# ---------------------------------------------------------------- R6 reinforced wall
''', '''# ---------------------------------------------------------------- R6 House: the driveway gate and the front door
# gate_panel (GatePanelBlock): diagonal boards, a groove every 4 px along the diagonal so they run on across blocks;
# the dark frame on the leaf's border only (top, bottom, left, right as seen from the front). Models are made facing
# north: the front is the north face (seen from the north its left is east), the back the south face, where the
# boards and the frame read mirrored as they would through the gate.
GATE_WOOD, GATE_FRAME = (107, 74, 46), (43, 38, 34)      # #6B4A2E, #2B2622
EDGES = ("top", "bottom", "left", "right")


def tex_gate(mirror, mask):
    """mask: 1 top, 2 bottom, 4 left, 8 right framed (as the image shows them); mirror runs the boards / not \\\\"""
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

# front_door (FrontDoorBlock): dark wood, frosted glass behind a dark-metal grille of rectangles above, a sunk panel
# below, a pull bar by the meeting edge. Made facing north with the panel where a shut vanilla door stands (z 13..16);
# the hinge on the left is the west edge. Face images: "a" has the meeting edge on its right, "b" is it mirrored.
DOOR_WOOD, DOOR_METAL, FROST = (74, 50, 34), (38, 38, 41), (198, 206, 208)


def tex_door(seed):
    """16 x 32, the upper half on top"""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 32))
    for y in range(32):
        for x in range(16):
            c = tuple(v * (1.0, 1.05, 0.95)[(x * 5 + y // 9) % 3] for v in DOOR_WOOD)   # vertical grain
            if rnd.random() < 0.12:
                c = mix(c, (0, 0, 0), 0.14)
            im.putpixel((x, y), noisy(c, 3, rnd))
    for y in range(3, 14):                               # frosted glass, a little darker toward the bottom
        for x in range(3, 13):
            im.putpixel((x, y), noisy(mix(FROST, (168, 178, 182), 0.45 * (y - 3) / 10), 3, rnd))
    bars = [(3, 3, 3, 13), (12, 12, 3, 13), (3, 12, 3, 3), (3, 12, 13, 13),   # the grille's border
            (7, 7, 3, 13), (3, 7, 6, 6), (3, 7, 10, 10), (7, 12, 8, 8)]         # narrow side in 3, wide side in 2
    for x0, x1, y0, y1 in bars:
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                im.putpixel((x, y), noisy(DOOR_METAL, 3, rnd))
    for x in range(3, 13):                               # the shadow the top rail casts on the glass
        if im.getpixel((x, 4))[0] > 120:
            im.putpixel((x, 4), clamp(mix(im.getpixel((x, 4)), (0, 0, 0), 0.12)) + (255,))
    for y in range(18, 30):                              # the sunk panel below: shaded top and left, lit bottom and right
        for x in range(3, 13):
            c = im.getpixel((x, y))
            if y == 18 or x == 3:
                c = mix(c, (0, 0, 0), 0.38)
            elif y == 29 or x == 12:
                c = mix(c, (150, 112, 82), 0.25)
            im.putpixel((x, y), clamp(c) + (255,))
    for y in (19, 20):                                   # the lock by the meeting edge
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


def door_box(f, t, cull=()):
    faces = {}
    for s in ALL_FACES:
        faces[s] = {"texture": "#n" if s == "north" else "#s" if s == "south" else "#e"}
        if s in cull:
            faces[s]["cullface"] = s
    return {"from": f, "to": t, "faces": faces}


def pull_bar(x, y0, y1, stand):
    """the bar on both faces at x, from y0 to y1, standing off at y `stand`"""
    m = {s: {"texture": "#m"} for s in ALL_FACES}
    return [{"from": [x, y0, 17], "to": [x + 1, y1, 18], "faces": m}, {"from": [x, stand, 16], "to": [x + 1, stand + 1, 17], "faces": m},
            {"from": [x, y0, 11], "to": [x + 1, y1, 12], "faces": m}, {"from": [x, stand, 12], "to": [x + 1, stand + 1, 13], "faces": m}]


door_variants = {}
for hinge, south, north, bar in (("left", "a", "b", 13.5), ("right", "b", "a", 1.5)):
    for half in ("lower", "upper"):
        tex = {"n": f"{NS}:block/front_door_{north}_{half}", "s": f"{NS}:block/front_door_{south}_{half}",
               "e": f"{NS}:block/front_door_edge", "m": f"{NS}:block/front_door_metal", "particle": f"{NS}:block/front_door_edge"}
        if half == "lower":
            els = [door_box([0, 0, 13], [16, 16, 16], ("south", "east", "west", "down"))] + pull_bar(bar, 7, 16, 8)
        else:
            els = [door_box([0, 0, 13], [3, 16, 16], ("south", "west", "up")), door_box([13, 0, 13], [16, 16, 16], ("south", "east", "up")),
                   door_box([3, 13, 13], [13, 16, 16], ("south", "up")), door_box([3, 0, 13], [13, 2, 16], ("south",)),
                   door_box([3, 2, 14], [13, 13, 15])] + pull_bar(bar, 0, 7, 6)
        save_json(f"models/block/front_door_{half}_{hinge}.json", {"parent": "minecraft:block/block", "textures": tex, "elements": els})
        for fy, f in ((0, "north"), (90, "east"), (180, "south"), (270, "west")):
            door_variants[f"facing={f},half={half},hinge={hinge}"] = {"model": f"{NS}:block/front_door_{half}_{hinge}", **({"y": fy} if fy else {})}
save_json("blockstates/front_door.json", {"variants": door_variants})
save_json("models/item/front_door.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/front_door"}})

# ---------------------------------------------------------------- R6 reinforced wall
'''),
    ('''    "outer_stucco_white": ("Outer wall (tan stucco outside, white drywall inside)", "외벽 (바깥 황토 회벽·안쪽 흰 석고)"),
    "drywall_cream_solid"''', '''    "outer_stucco_white": ("Outer wall (tan stucco outside, white drywall inside)", "외벽 (바깥 황토 회벽·안쪽 흰 석고)"),
    "outer_stone_cream": ("Outer wall (stone base outside, cream drywall inside)", "외벽 (바깥 돌 기초·안쪽 크림 석고)"),
    "gate_panel": ("Driveway gate panel", "대문 판"), "front_door": ("Front door (locked)", "정문 (잠김)"),
    "drywall_cream_solid"'''),
    ('''    "message.m6s.gadget.occupied":''', '''    "message.m6s.door.locked": ("The front door is locked", "정문은 잠겨 있어요"),
    "message.m6s.gadget.front_door": ("The front door can't be breached · go for a window or a breakable wall",
                                      "정문은 뚫을 수 없어요 · 창문이나 부서지는 벽을 노리세요"),
    "message.m6s.gadget.occupied":'''),
    ('''"key.m6s.rappel": ("Rappel (hold to hook on, tap to let go)", "레펠 걸기"),''',
     '''"key.m6s.rappel": ("Rappel (press to hook on, tap to let go)", "레펠 걸기"),'''),
])
print("house blocks patched")
