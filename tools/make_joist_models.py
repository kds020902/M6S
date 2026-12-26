"""The floor joists' heads (2026-11-17, check 10): what the beams' ends run into, drawn, and the joists' blockstate with them.
FloorJoistsBlock works the heads out (HEAD_NEG / HEAD_POS: the beams' end toward -z and +z for boards along x, -x and +x
for boards along z) from the neighbour there:

  rim      a hatch (whole, reinforced, or gone: a hole): a steel rim beam across the edge INSIDE the joists' own cell
           (3 px wide, the joists' 8 px depth) that the beam ends sit in. Nothing of it is in the hatch's cell, so the
           way down is as wide as before. FloorJoistsBlock.rim is the same box (it is steel to bullets and grenades).
  cross    joists the other way (a room whose boards ran across): each beam goes on 2.5 px (the flanges) / 3.5 px (the
           web) into the next cell, to the nearest cross beam's flange and web: framed into it, no gap.
  bracket  anything that holds nothing up (a slab, a pane, a door): an end plate on each beam end and a bearing cleat
           under it.

Each is drawn at the north edge for boards along x (beams along z at x 4, 12, make_siege_assets' ibeam) and turned
by the blockstate (y 180: south; boards along z: y 270 west, y 90 east). The base beams, the board stubs and their
blockstate parts are make_siege_assets.py's, unchanged; that script calls write() here for the blockstate so a run of it
never drops the heads.

    py -3.13 tools/make_joist_models.py [ASSETS_DIR]     (default: src/main/resources/assets/m6s; writes only the three
                                                          head models and blockstates/floor_joists.json)
"""
import json
import math
import os
import sys

NS = "m6s"
ALL = ("north", "south", "east", "west", "up", "down")
TEX = {"s": f"{NS}:block/floor_joist_steel", "particle": f"{NS}:block/floor_joist_steel"}
# a hair proud of the beams where a head shares their planes (no two faces in one plane: no flicker)
E = 0.02
# 한 칸에서 장선의 가운데 위치 (FloorJoistsBlock.beams와 같음)
BEAMS = (4, 12)


def uvs(face, f, t):
    """make_siege_assets.uvs: the face's uv from the element's coordinates, moved by whole blocks into the sprite"""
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


def ebox(f, t, faces=ALL):
    return {"from": [round(v, 3) for v in f], "to": [round(v, 3) for v in t],
            "faces": {k: {"texture": "#s", "uv": uvs(k, f, t)} for k in faces}}


def rim():
    """the rim beam along the north edge, x 0..16: top flange z 0..3, web z 1..2, bottom flange z 0..3"""
    return [ebox([0, 15, -E], [16, 16 + E, 3]), ebox([0, 9, 1], [16, 15, 2]), ebox([0, 8 - E, -E], [16, 9, 3])]


def cross():
    """each beam (x 4, 12) on past the north face into the next cell: flanges 2.5 px, web 3.5 px (the cross beam's)"""
    els = []
    for c in BEAMS:
        els += [ebox([c - 1.5, 15, -2.5], [c + 1.5, 16, 0], ("east", "west", "up", "down")),
                ebox([c - 0.5, 9, -3.5], [c + 0.5, 15, 0], ("east", "west")),
                ebox([c - 1.5, 8, -2.5], [c + 1.5, 9, 0], ("east", "west", "up", "down"))]
    return els


def bracket():
    """each beam end (x 4, 12) at the north face: an end plate over the whole section and a cleat under the bottom flange"""
    els = []
    for c in BEAMS:
        els += [ebox([c - 2, 7.5, -0.5], [c + 2, 16, 0]),
                ebox([c - 2, 6, -0.5], [c + 2, 7.5, 3]),
                ebox([c - 0.25, 6.5, 0], [c + 0.25, 8 - E, 2.5], ("east", "west"))]
    return els


HEADS = {"rim": rim, "cross": cross, "bracket": bracket}
# head property -> (axis, its turn): -z / +z for boards along x, -x / +x for boards along z
TURNS = {("x", "head_neg"): 0, ("x", "head_pos"): 180, ("z", "head_neg"): 270, ("z", "head_pos"): 90}


def base_parts():
    """make_siege_assets' parts for the beams and the stubs, exactly as it writes them"""
    parts = [{"when": {"axis": "x"}, "apply": {"model": f"{NS}:block/floor_joists"}},
             {"when": {"axis": "z"}, "apply": {"model": f"{NS}:block/floor_joists", "y": 90}}]
    for wood in ("oak", "walnut"):
        for side, rot, axis in (("north", 0, "z"), ("east", 90, "x"), ("south", 180, "z"), ("west", 270, "x")):
            apply = {"model": f"{NS}:block/floor_joists_stub_{wood}"}
            if rot:
                apply["y"] = rot
            parts.append({"when": {side: "true", "wood": wood, "axis": axis}, "apply": apply})
    return parts


def save(root, rel, data):
    path = os.path.join(root, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"), ensure_ascii=False)


def write(root, parts=None):
    """the three head models and blockstates/floor_joists.json (`parts`: the beams' and stubs' parts, base_parts() if None)"""
    parts = list(base_parts() if parts is None else parts)
    for name, make in HEADS.items():
        save(root, f"models/block/floor_joists_{name}.json", {"parent": "minecraft:block/block", "render_type": "minecraft:cutout",
                                                             "ambientocclusion": False, "textures": TEX, "elements": make()})
    for (axis, prop), rot in TURNS.items():
        for name in HEADS:
            apply = {"model": f"{NS}:block/floor_joists_{name}"}
            if rot:
                apply["y"] = rot
            parts.append({"when": {"axis": axis, prop: name}, "apply": apply})
    save(root, "blockstates/floor_joists.json", {"multipart": parts})


if __name__ == "__main__":
    here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    write(sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, "src", "main", "resources", "assets", NS))
