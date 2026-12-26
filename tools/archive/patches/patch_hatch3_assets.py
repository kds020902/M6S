"""One-off: the generator's 3 x 3 hatch (one trapdoor over nine cells) and 3 x 3 steel plate (one plate, its ram and
lever on the centre cell, ghosts drawn from the centre cell); size=2|3 in the blockstates."""
G = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(G, [
    ('''# ---------------------------------------------------------------- the big hatch: one trapdoor across a 2 x 2
QUADS = {"nw": (0, 0), "ne": (8, 0), "sw": (0, 8), "se": (8, 8)}
''', '''# ---------------------------------------------------------------- the big hatch: one trapdoor across a 2 x 2 or 3 x 3
QUADS = {"nw": (0, 0), "ne": (8, 0), "sw": (0, 8), "se": (8, 8)}
# a 3 x 3's cells by column and row from the north-west (HatchBlock.Quad)
PARTS3 = {"nw": (0, 0), "n": (1, 0), "ne": (2, 0), "w": (0, 1), "c": (1, 1), "e": (2, 1), "sw": (0, 2), "s": (1, 2), "se": (2, 2)}
'''),
    ('''def quad_model(top, side, bottom, q, extra=None):''', '''def big_hatch3(stage, seed):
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


def quad_model(top, side, bottom, q, extra=None):'''),
    ('''hatch_base = BASES["wood_hatch"]()
variants = {}
for k in range(4):
    big_hatch(tex_planks((150, 112, 70), 11), k, 300 + k).save(os.path.join(A, "textures", "block", f"wood_hatch_big_{k}.png"))
    variants[f"crack={k},quad=single"] = {"model": f"{NS}:block/wood_hatch_{k}"}
    for q in QUADS:
        m = quad_model("#t", "#s", "#t", q)
        m["textures"].update({"t": f"{NS}:block/wood_hatch_big_{k}", "s": f"{NS}:block/floor_oak_{k}"})
        save_json(f"models/block/wood_hatch_{k}_{q}.json", m)
        variants[f"crack={k},quad={q}"] = {"model": f"{NS}:block/wood_hatch_{k}_{q}"}
save_json("blockstates/wood_hatch.json", {"variants": variants})''',
     '''hatch_base = BASES["wood_hatch"]()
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
save_json("blockstates/wood_hatch.json", {"variants": variants})'''),
    ('''    d = ImageDraw.Draw(im)
    for b in ([size // 2 - 2] if size == 32 else [size // 3 - 2, 2 * size // 3 - 2]):''',
     '''    d = ImageDraw.Draw(im)
    for b in ([size // 2 - 2] if size == 32 else [size // 3 - 2, 2 * size // 3 - 2] if size == 64 else [size // 2 - 2]):'''),
    ('''BIG_BOLTS = [(3, 3), (16, 3), (29, 3), (3, 16), (29, 16), (3, 29), (16, 29), (29, 29)]   # over a 2 x 2 hatch''',
     '''BIG_BOLTS = [(3, 3), (16, 3), (29, 3), (3, 16), (29, 16), (3, 29), (16, 29), (29, 29)]   # over a 2 x 2 hatch
BIG3_BOLTS = [(3, 3), (24, 3), (45, 3), (3, 24), (45, 24), (3, 45), (24, 45), (45, 45)]    # over a 3 x 3'''),
    ('''tex_back(91, [(2 * x, 64 - 2 * z) for x, z in BIG_BOLTS], 64).save(os.path.join(TX, "reinforced_hatch_big_back.png"))''',
     '''tex_back(91, [(2 * x, 64 - 2 * z) for x, z in BIG_BOLTS], 64).save(os.path.join(TX, "reinforced_hatch_big_back.png"))
tex_floor_top(92, 96, BIG3_BOLTS).save(os.path.join(TX, "reinforced_hatch_big3.png"))
tex_back(93, [(2 * x, 96 - 2 * z) for x, z in BIG3_BOLTS], 96).save(os.path.join(TX, "reinforced_hatch_big3_back.png"))'''),
    ('''save_json("models/block/reinforced_ghost_floor_single.json",''',
     '''for q, (col, row) in PARTS3.items():           # one plate over a 3 x 3, its bolts on the cells they fall in
    up, down = part_uv(col, row, 3)
    els = [cube({"north": "#e", "south": "#e", "east": "#e", "west": "#e", "up": "#p", "down": "#k"}, {"up": up, "down": down})]
    els += [bolt(x - 16 * col, z - 16 * row) for x, z in BIG3_BOLTS if x // 16 == col and z // 16 == row]
    save_json(f"models/block/reinforced_floor3_{q}.json", {"parent": "minecraft:block/block", "elements": els,
              "textures": tx(k="reinforced_hatch_big3_back", p="reinforced_hatch_big3")})
save_json("models/block/reinforced_ghost_floor_single.json",'''),
    ('''save_json("models/block/reinforced_ghost_bolts_single.json",''',
     '''# the 3 x 3's ghosts are drawn from the centre cell: -16..32 is as far as a model may reach
save_json("models/block/reinforced_ghost_floor_big3.json", {"parent": "minecraft:block/block",
          "textures": tx(p="reinforced_hatch_big3"), "elements": [
    {"from": [-16, 16.02, -16], "to": [32, 16.3, 32], "faces": {"up": {"texture": "#p", "uv": [0, 0, 16, 16]},
                                                                **{k: {"texture": "#e", "uv": [0, 0, 16, 0.3]} for k in ("north", "south", "east", "west")}}}]})
save_json("models/block/reinforced_ghost_bolts_big3.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                            "elements": [bolt(x - 16, z - 16) for x, z in BIG3_BOLTS]})
save_json("models/block/reinforced_ghost_tips_floor_big3.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                 "elements": [e for x, z in BIG3_BOLTS for e in cross(x - 16, z - 16, 0, "y")]})
save_json("models/block/reinforced_ghost_bolts_single.json",'''),
    ('''for q in QS:
    parts.append({"when": {"facing": "up", "quad": q}, "apply": {"model": f"{NS}:block/reinforced_floor" + ("" if q == "single" else f"_{q}")}})
parts.append({"when": {"facing": "up", "quad": "single"}, "apply": {"model": f"{NS}:block/reinforced_floor_ram_single"}})
parts.append({"when": {"facing": "up", "quad": "nw"}, "apply": {"model": f"{NS}:block/reinforced_floor_ram_big"}})''',
     '''# floors: by quad and size (2 x 2 or 3 x 3); an edge's middle in a 2 x 2 can't be, it shows the single plate
parts.append({"when": {"facing": "up", "quad": "single"}, "apply": {"model": f"{NS}:block/reinforced_floor"}})
for q in QUADS:
    parts.append({"when": {"facing": "up", "quad": q, "size": "2"}, "apply": {"model": f"{NS}:block/reinforced_floor_{q}"}})
parts.append({"when": {"facing": "up", "quad": "n|e|s|w|c", "size": "2"}, "apply": {"model": f"{NS}:block/reinforced_floor"}})
for q in PARTS3:
    parts.append({"when": {"facing": "up", "quad": q, "size": "3"}, "apply": {"model": f"{NS}:block/reinforced_floor3_{q}"}})
parts.append({"when": {"facing": "up", "quad": "single"}, "apply": {"model": f"{NS}:block/reinforced_floor_ram_single"}})
parts.append({"when": {"facing": "up", "quad": "nw", "size": "2"}, "apply": {"model": f"{NS}:block/reinforced_floor_ram_big"}})
parts.append({"when": {"facing": "up", "quad": "c", "size": "3"}, "apply": {"model": f"{NS}:block/reinforced_floor_ram_single"}})'''),
])
print("hatch3 assets patched")
