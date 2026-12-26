"""One-off: the big 2 x 2 hatch (wood and steel) in the M6S asset generator."""
import os

p = os.path.join(os.path.dirname(os.path.abspath(__file__)), "make_siege_assets.py")
s = open(p, encoding="utf-8").read()


def rep(old, new, count=1):
    global s
    n = s.count(old)
    assert n == count, (n, old[:100])
    s = s.replace(old, new)


# wood: after the breakable blocks are written, the hatch gets its quadrant models and a crack x quad blockstate
rep('''tex_steel(17)''', '''tex_steel(17)''')  # anchor check only
rep('''# ---------------------------------------------------------------- outer walls: the same look, never break''',
    '''# ---------------------------------------------------------------- the big hatch: one trapdoor across a 2 x 2
QUADS = {"nw": (0, 0), "ne": (8, 0), "sw": (0, 8), "se": (8, 8)}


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
    variants[f"crack={k},quad=single"] = {"model": f"{NS}:block/wood_hatch_{k}"}
    for q in QUADS:
        m = quad_model("#t", "#s", "#t", q)
        m["textures"].update({"t": f"{NS}:block/wood_hatch_big_{k}", "s": f"{NS}:block/floor_oak_{k}"})
        save_json(f"models/block/wood_hatch_{k}_{q}.json", m)
        variants[f"crack={k},quad={q}"] = {"model": f"{NS}:block/wood_hatch_{k}_{q}"}
save_json("blockstates/wood_hatch.json", {"variants": variants})

# ---------------------------------------------------------------- outer walls: the same look, never break''')
# steel: quadrant floor plates and the facing x part x quad blockstate
rep('''variants = {}
for f, r in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
    for part in parts:
        variants[f"facing={f},part={part}"] = {"model": f"{NS}:block/reinforced_wall_{part}", **({"y": r} if r else {})}
for part in parts:
    variants[f"facing=up,part={part}"] = {"model": f"{NS}:block/reinforced_floor"}
save_json("blockstates/reinforced_wall.json", {"variants": variants})''',
    '''big_hatch(tex_reinforced_inner(51, hazard=False), 0, 0, steel=True).save(os.path.join(A, "textures", "block", "reinforced_hatch_big.png"))
for q in QUADS:
    m = quad_model("#h", "#e", "#o", q)
    m["textures"].update({"h": f"{NS}:block/reinforced_hatch_big", "e": f"{NS}:block/reinforced_edge", "o": f"{NS}:block/reinforced_outer",
                          "particle": f"{NS}:block/reinforced_outer"})
    save_json(f"models/block/reinforced_floor_{q}.json", m)
variants = {}
QS = ["single"] + list(QUADS)
for f, r in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
    for part in parts:
        for q in QS:
            variants[f"facing={f},part={part},quad={q}"] = {"model": f"{NS}:block/reinforced_wall_{part}", **({"y": r} if r else {})}
for part in parts:
    for q in QS:
        variants[f"facing=up,part={part},quad={q}"] = {"model": f"{NS}:block/reinforced_floor" + ("" if q == "single" else f"_{q}")}
save_json("blockstates/reinforced_wall.json", {"variants": variants})''')
open(p, "w", encoding="utf-8").write(s)
print("hatch assets patched")
