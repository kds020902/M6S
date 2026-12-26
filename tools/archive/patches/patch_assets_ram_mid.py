"""One-off: the ram and lever sit in the middle of each panel, half way up the wall (a separate multipart piece on the
cell at that height, RAM=center or edge), and lie flat in the middle of floor and hatch plates."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


a = s.index('def ram(side):')
b = s.index('def frame_parts(part, side):')
s = s[:a] + '''def ram_parts(c, cy, with_lever=False, angle=None):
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


''' + s[b:]
rep('''    if part == "top":
        els.append(ebox([0, 13, -3], [16, 16, 0], "#f", FRONT))
    if part == "bottom":
        els += ram(side)
    return els''', '''    if part == "top":
        els.append(ebox([0, 13, -3], [16, 16, 0], "#f", FRONT))
    return els''')
rep('''        els += (BASE if part == "bottom" else []) + frame_parts(part, side) + anchors(part)
        if part == "bottom" and side in RAM_X:
            els += lever("seam" if side == "left_pair" else "center")''', '''        els += (BASE if part == "bottom" else []) + frame_parts(part, side) + anchors(part)''')
rep('''for where in LEVER_PIVOT:
    save_json(f"models/block/reinforced_ghost_lever_{where}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                    "elements": lever(where, 0)})''', '''# each panel's ram, half way up the wall: on the cell at that height, in its middle (an odd number of rows) or at its
# top edge (an even number); mid: centred in the cell, seam: on the seam of a 2-wide panel
for where, c in (("mid", 8.0), ("seam", 0.0)):
    for row, cy in (("center", 8.0), ("edge", 16.0)):
        save_json(f"models/block/reinforced_ram_{where}_{row}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                      "elements": ram_parts(c, cy, True)})
    save_json(f"models/block/reinforced_ghost_ram_{where}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                  "elements": ram_parts(c, 8.0)})
for where, px in LEVER_PIVOT.items():
    save_json(f"models/block/reinforced_ghost_lever_{where}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                    "elements": lever_parts(px, 8.0, 0)})
for old in ("reinforced_ram_center", "reinforced_ram_edge"):
    if os.path.exists(os.path.join(A, "models", "block", f"{old}.json")):
        os.remove(os.path.join(A, "models", "block", f"{old}.json"))''')
rep('''save_json("models/block/reinforced_ghost_tips_floor_single.json",''', '''# the floor's ram lies flat in the middle of the plate: a single cell's, or the 2 x 2's (drawn from its north-west cell)
for size, c in (("single", 8.0), ("big", 16.0)):
    save_json(f"models/block/reinforced_floor_ram_{size}.json", {"parent": "minecraft:block/block", "textures": tx(),
              "elements": flat(ram_parts(c, 8.0) + lever_parts(c - 4, 8.0, 0), c)})
    save_json(f"models/block/reinforced_ghost_floor_ram_{size}.json", {"parent": "minecraft:block/block", "textures": tx(),
              "elements": flat(ram_parts(c, 8.0), c)})
    save_json(f"models/block/reinforced_ghost_floor_lever_{size}.json", {"parent": "minecraft:block/block", "textures": tx(),
              "elements": flat(lever_parts(c - 4, 8.0, 0), c)})
save_json("models/block/reinforced_ghost_tips_floor_single.json",''')
rep('''variants = {}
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
save_json("blockstates/reinforced_wall.json", {"variants": variants})''', '''# multipart: the wall cell by part and side, the panel's ram where RAM says, the floor plate by quad and its ram
QS = ["single"] + list(QUADS)
parts = []
for f, r in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
    rot = {"y": r} if r else {}
    for part in PARTS:
        for side in SIDES:
            parts.append({"when": {"facing": f, "part": part, "side": side}, "apply": {"model": f"{NS}:block/reinforced_wall_{part}_{side}", **rot}})
    for row in ("center", "edge"):
        for where, sides in (("mid", "single|inner"), ("seam", "left_pair")):
            parts.append({"when": {"facing": f, "ram": row, "side": sides}, "apply": {"model": f"{NS}:block/reinforced_ram_{where}_{row}", **rot}})
for q in QS:
    parts.append({"when": {"facing": "up", "quad": q}, "apply": {"model": f"{NS}:block/reinforced_floor" + ("" if q == "single" else f"_{q}")}})
parts.append({"when": {"facing": "up", "quad": "single"}, "apply": {"model": f"{NS}:block/reinforced_floor_ram_single"}})
parts.append({"when": {"facing": "up", "quad": "nw"}, "apply": {"model": f"{NS}:block/reinforced_floor_ram_big"}})
save_json("blockstates/reinforced_wall.json", {"multipart": parts})''')
rep('''# each panel's ram is centred on it: x of its middle in the cell that draws it (single / the middle of 3: the cell's
# middle; the left of 2: its right edge, the seam), and the lever's pivot 4 px right of that (y 12.5, z -4.3; DeployClient)
RAM_X = {"single": 8.0, "inner": 8.0, "left_pair": 0.0}
LEVER_PIVOT = {"center": 4.0, "seam": -4.0}''', '''# each panel's ram is centred on it: in the middle of a single cell or of the middle cell of 3, on the seam of 2; the
# lever's pivot 4 px right of the ram's middle (x 4 or -4, z -4.3, at the ram's height; DeployClient uses these)
LEVER_PIVOT = {"center": 4.0, "seam": -4.0}''')
open(p, "w", encoding="utf-8").write(s)
print("ram mid patched")
