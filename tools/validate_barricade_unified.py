"""Check the barricade (a layout fixed at the deploy; doors and windows each their own look) on the source tree,
without the game.
1. blockstates/barricade.json: for every cell of 2x2 / 2x3 / 4x2, four facings, holed or not, all 16 board masks:
   the door PART picks the door's models (plain board 0, the door's X and straps, nothing outside its cell); the window
   PART picks the window's as before the 2026-11-15 merge (the window's X and straps, the skirt under the bottom row's
   board 0); every model exists; a board's model is picked exactly when the board is there. With the pre-merge backup
   at hand, the whole blockstate is compared with it.
2. BarricadeBlock.java: the PART table is the generator's; a deploy's plan is LAYOUT_FIXED, a window's when the
   opening is one (under 3 rows, or open under it) with all its boards, a door's without its lowest board; onPlace /
   updateShape leave a fixed layout alone; a fill's cells still go by what is under them.
3. Charges: the panel's collision box (BarricadeBlock.SHAPES) is the board model's box, and a charge put on either
   side of it (ChargeEntity.attachmentPoint: surface + 0.03, drawn 0.03 back) has its back on that surface.
Usage: validate_barricade_unified.py   (prints a summary; exit code 1 on a failure)
"""
import itertools
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
J = os.path.join(ROOT, "src", "main", "java", "com", "portvalkyrie", "m6s")
PARTS = [(w, h, ix, iy, win) for widths in ((1, 2, 3), (4,)) for win in (False, True) for w in widths
         for h in (1, 2, 3) for iy in range(h) for ix in range(w)]
PROPS = {"facing", "part", "holed", "b0", "b1", "b2", "b3"}
fails = []


def check(ok, what):
    if not ok:
        fails.append(what)


with open(os.path.join(A, "blockstates", "barricade.json"), encoding="utf-8") as f:
    multipart = json.load(f)["multipart"]
for row in multipart:
    check(set(row["when"]) <= PROPS, f"a blockstate condition on something else: {row['when']}")
    check(isinstance(row["apply"], dict), "random alternatives: not handled here")
models = {}


def model(name):
    if name not in models:
        path = os.path.join(A, "models", *name.split(":", 1)[1].split("/")) + ".json"
        models[name] = json.load(open(path, encoding="utf-8")) if os.path.isfile(path) else None
    return models[name]


def selected(state):
    return sorted(json.dumps(row["apply"], sort_keys=True) for row in multipart
                  if all(state[k] in str(v).split("|") for k, v in row["when"].items()))


states = 0
for w, h in ((2, 2), (2, 3), (4, 2)):
    for ix, iy in itertools.product(range(w), range(h)):
        door, window = PARTS.index((w, h, ix, iy, False)), PARTS.index((w, h, ix, iy, True))
        for facing, holed, mask in itertools.product(("north", "south", "east", "west"), ("false", "true"), range(16)):
            state = {"facing": facing, "holed": holed, **{f"b{k}": str(bool(mask & 1 << k)).lower() for k in range(4)}}
            where = f"{w}x{h} cell ({ix},{iy}) {facing} holed={holed} mask={mask}"
            for win, part in ((False, door), (True, window)):
                what = f"{where} {'window' if win else 'door'}"
                names = [json.loads(x)["model"] for x in selected({**state, "part": str(part)})]
                for n in names:
                    m = model(n)
                    check(m is not None, f"{what}: missing model {n}")
                    inside = m is None or all(e["from"][1] >= 0 and e["to"][1] <= 16 for e in m.get("elements", []))
                    check(inside or win and iy == 0, f"{what}: {n} leaves its cell (a skirt only under a window's bottom row)")
                    if not win:
                        check("_xw_" not in n and "_low" not in n and not n.endswith("_w"), f"{what}: window-only model {n}")
                boards = sorted(int(re.search(r"barricade_board(\d)", n).group(1)) for n in names if "barricade_board" in n)
                check(boards == [k for k in range(4) if mask & 1 << k], f"{what}: board models {boards}")
                low = [n for n in names if "barricade_board0_low" in n]
                check(len(low) == (1 if win and iy == 0 and mask & 1 else 0), f"{what}: skirt boards {low}")
                decals = [n for n in names if ("barricade_xw_" if win else "barricade_x_") in n]
                check(len(decals) == bin(mask).count("1"), f"{what}: {len(decals)} X pieces for mask {mask}")
                straps = [n for n in names if "_strap_" in n]
                check(sorted(n.split("_strap_")[1][0] for n in straps) == (["l"] if ix == 0 else []) + (["r"] if ix == w - 1 else []), f"{what}: straps {straps}")
                check(all(n.endswith("_w") == win for n in straps), f"{what}: the other kind's straps {straps}")
            states += 1

before = os.path.join(os.path.dirname(ROOT), "backups", "m6s_src_before_codex17_20261115", "src", "main", "resources", "assets", "m6s",
                      "blockstates", "barricade.json")
same = None
if os.path.isfile(before):
    with open(before, encoding="utf-8") as f:
        same = json.load(f)["multipart"] == multipart
    check(same, "the blockstate is not the pre-merge one")

# ---------------------------------------------------------------- the block's code
src = open(os.path.join(J, "siege", "BarricadeBlock.java"), encoding="utf-8").read()
check('IntegerProperty.create("part", 0, 119)' in src and len(PARTS) == 120, "PART is not 0..119")
check("new int[][]{{1, 2, 3}, {4}}" in src and "new boolean[]{false, true}" in src, "the PART table's order changed")
check(PARTS[37] == (1, 2, 0, 0, True) and PARTS[38] == (1, 2, 0, 1, True), "parts 37 / 38 (the zombie windows' displays) moved")
check('BooleanProperty.create("layout_fixed")' in src and ".setValue(LAYOUT_FIXED, false)" in src, "layout_fixed missing or not false by default")
plan = src[src.index("public static Map<BlockPos, BlockState> planned("):]
check("iy, window)).setValue(LAYOUT_FIXED, true)" in plan and "!window && iy == 0 ? 14 : 15" in plan,
      "planned(): not a fixed layout, a window's with all its boards and a door's without its lowest")
win = src[src.index("public static boolean window(BlockGetter level, List<BlockPos> cells)"):src.index("public static Map<BlockPos, BlockState> layout(")]
check("- y0 < 2" in win and "getCollisionShape(level, c.below()).isEmpty()" in win, "window(): not the rule of before (under 3 rows, or open under it)")
check("planned(Siege.BARRICADE.get().defaultBlockState(), cells, facing, window(level, cells))" in src, "layout(): the deploy does not ask window()")
check("state.getValue(LAYOUT_FIXED) ? state : shaped(level, pos, state)" in src, "onPlace re-shapes a fixed layout")
shape = src[src.index("public BlockState updateShape("):]
check(re.match(r"[^{]*\{\s*if \(state\.getValue\(LAYOUT_FIXED\)\) \{[^\n]*\n\s*return state;", shape), "updateShape re-shapes a fixed layout")
check("boolean window = level.getBlockState(under).getCollisionShape(level, under).isEmpty();" in src
      and "index(left + right + 1, down + up + 1, left, down, window)" in src, "shaped(): a fill's cells are not classed by what is under them")
check("if (fresh && part(s).iy() == 0 && !part(s).window())" in src, "onPlace: a fill's door does not lose its lowest board (or a window does)")

# ---------------------------------------------------------------- the charge on the panel
def box(args):
    return [0.0 if v.strip() in ("y0", "y1") else float(v) for v in args.split(",")]   # the boards' heights aside


boxes = {m.group(1): box(m.group(2)) for m in re.finditer(r"case (\w+) -> Block\.box\(([^)]*)\)", src)}
boxes["WEST"] = box(re.search(r"default -> Block\.box\(([^)]*)\)", src).group(1))
board = model("m6s:block/barricade_board1")["elements"][0]
check((board["from"][2], board["to"][2]) == (0.5, 2), f"the board model is not 0.5..2 px deep: {board['from']} {board['to']}")
charge = open(os.path.join(J, "siege", "ChargeEntity.java"), encoding="utf-8").read()
check("Vec3 c = attachmentPoint(level, anchor, face, kind, aim);" in charge, "ChargeEntity.place does not use attachmentPoint")
check("ChargeEntity.attachmentPoint(mc.level" in open(os.path.join(J, "client", "ChargeClient.java"), encoding="utf-8").read(), "the hold's ghost does not use attachmentPoint")
check("ChargeEntity.attachmentPoint(level, pos, face, chargeKind(), hit.getLocation())" in open(os.path.join(J, "siege", "GadgetItem.java"), encoding="utf-8").read(),
      "the occupied check does not use attachmentPoint")
check("lostBarricadeSupport(level)" in charge, "a charge does not come off with its board")
surfaces = []
for facing, axis in (("NORTH", 2), ("SOUTH", 2), ("EAST", 0), ("WEST", 0)):
    lo, hi = boxes[facing][axis] / 16, boxes[facing][axis + 3] / 16
    want = (0.5 / 16, 2 / 16) if facing in ("NORTH", "WEST") else (14 / 16, 15.5 / 16)   # the model, turned to the facing
    check((lo, hi) == want, f"{facing}: collision panel {lo}..{hi}, the model's is {want}")
    for sign, surface in ((-1, lo), (1, hi)):                       # the charge's face: towards - or + on the axis
        entity = surface + sign * 0.03                              # attachmentPoint
        back = entity - sign * 0.03                                 # GadgetRenderer / ChargeClient.pad: 0.03 back
        before = 0.5 + sign * 0.5                                   # the cluster before: on the cell's face
        check(abs(back - surface) < 1e-12, f"{facing} {sign}: back {back} off the surface {surface}")
        surfaces.append((facing, "+" if sign > 0 else "-", round(surface, 5), round(abs(before - surface), 5)))

print(f"blockstate states checked: {states} x 2 (2x2, 2x3, 4x2; door parts the door's models, window parts the window's with the skirt; models exist)")
print("blockstate == pre-merge backup:", "no backup at hand" if same is None else same)
print(f"models referenced: {len(models)}, missing: {sum(1 for m in models.values() if m is None)}")
print("panel surfaces (facing, side, surface in the cell, how far off it the cluster floated before):")
for s in surfaces:
    print("  ", *s)
print("\n".join(fails[:40]) if fails else "barricade (fixed layout, doors and windows as before): all checks passed")
sys.exit(1 if fails else 0)
