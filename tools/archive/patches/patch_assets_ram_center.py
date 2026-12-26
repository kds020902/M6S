"""One-off: one ram and lever per R6 panel, centred on it (the middle cell of 3, across the seam of 2)."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''SIDES = ("single", "left", "right", "inner")''', '''SIDES = ("single", "left", "right", "inner", "left_pair")''')
rep('''LEVER_PIVOT = {"right": 4.75, "single": 3.0}   # x of the lever's pivot; y 12.5, z -4.3 (DeployClient uses these)''',
    '''# each panel's ram is centred on it: x of its middle in the cell that draws it (single / the middle of 3: the cell's
# middle; the left of 2: its right edge, the seam), and the lever's pivot 4 px right of that (y 12.5, z -4.3; DeployClient)
RAM_X = {"single": 8.0, "inner": 8.0, "left_pair": 0.0}
LEVER_PIVOT = {"center": 4.0, "seam": -4.0}''')
i = s.index('def ram(side):')
j = s.index('LEVER_REST = -22.5')
s = s[:i] + '''def ram(side):
    """The panel's ram, centred on it: the cylinder from its bracket on the left, the rod and clevis to the right."""
    if side not in RAM_X:
        return []
    c = RAM_X[side]
    return [ebox([c + 5.5, 10.5, -2.5], [c + 7, 14.5, 0], "#f", FRONT), ebox([c + 0.5, 11.5, -3.5], [c + 5.5, 13.5, -1.5], "#h", FRONT),
            ebox([c - 3, 12, -3], [c + 0.5, 13, -2], "#c", FRONT), ebox([c - 5, 11.25, -3.75], [c - 3, 13.75, -1.25], "#f", FRONT),
            ebox([c - 6.5, 10.5, -2.5], [c - 5, 14.5, 0], "#f", FRONT)]


''' + s[j:]
rep('''def lever(side, angle=LEVER_REST):
    """The red lever along the ram, turned `angle` about its pivot (DeployClient pulls it from +90, straight up,
    down to LEVER_REST; its ghost is drawn unturned)."""
    px = LEVER_PIVOT[side]''', '''def lever(where, angle=LEVER_REST):
    """The red lever along the ram, turned `angle` about its pivot (DeployClient pulls it from +90, straight up,
    down to LEVER_REST; its ghost is drawn unturned). where: "center" or "seam" (LEVER_PIVOT)."""
    px = LEVER_PIVOT[where]''')
rep('''    if side in ("left", "single"):
        els.append(ebox([14.5, 0, -1.5], [16, 16, 0], "#f", FRONT))''', '''    if side in ("left", "single", "left_pair"):
        els.append(ebox([14.5, 0, -1.5], [16, 16, 0], "#f", FRONT))''')
rep('''        if part == "bottom" and side in LEVER_PIVOT:
            els += lever(side)''', '''        if part == "bottom" and side in RAM_X:
            els += lever("seam" if side == "left_pair" else "center")''')
rep('''for side in LEVER_PIVOT:
    save_json(f"models/block/reinforced_ghost_lever_{side}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                   "elements": lever(side, 0)})''', '''for where in LEVER_PIVOT:
    save_json(f"models/block/reinforced_ghost_lever_{where}.json", {"parent": "minecraft:block/block", "textures": tx(),
                                                                    "elements": lever(where, 0)})
for old in ("reinforced_ghost_lever_right", "reinforced_ghost_lever_single"):
    if os.path.exists(os.path.join(A, "models", "block", f"{old}.json")):
        os.remove(os.path.join(A, "models", "block", f"{old}.json"))''')
open(p, "w", encoding="utf-8").write(s)
print("ram centred")
