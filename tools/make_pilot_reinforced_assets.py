"""The pilot soft wall's reinforcement look (2026-11-17, walls2 section 6): the APPROVED Siege-style vertical reinforced
wall (reinforced_wall_<part>_<side>.json, made by make_siege_assets.py / make_wallhatch_assets.py) set on the thin wall's
face instead of filling a whole cell. Reads those models only and writes new pilot_reinforced_* models next to them; it
never rewrites an existing asset.

Per variant (part x side, 15):
  pilot_reinforced_<part>_<side>.json       the steel plate and everything on the defenders' face:
      the full cube [0,16]^3 -> the plate [0,0,0]..[16,16,1] (ST = 1/16: the pilot's steel layer), north face #s (the
      slats, unchanged texture and uv), the four edges #e, no south face (it lies on the drywall); every element with
      to.z <= 0 (rails, clamps, hinge plates, brass heads, header cap, base) unchanged, byte for byte.
  pilot_reinforced_tips_<part>_<side>.json  the attackers' side: every element with from.z >= 16 (the anchors' crosses and
      tips that came through) moved by -11 along z: the cube's far face (16) lands on the thin wall's attacker face, 5
      cells behind the steel's outer face (steel n 5..6, drywall n 6..10). Drawn only while that drywall is whole.
No element of the source models crosses z 0 or z 16 (checked: the script stops if one does) and none is rotated.
The ram and lever models (reinforced_ram_*) have no cube and nothing on the far side: they are drawn as they are
(registered as additional models by ClientSetup), so nothing is written for them.
SoftWallRenderer draws these turned to the defenders' side like the blockstate and moved 5/16 into the cell, so the
models' z = 0 plane is the steel's outer face.
Usage: py -3.13 tools/make_pilot_reinforced_assets.py
"""
import json
import os
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "m6s", "models", "block")
PARTS = ("bottom", "middle", "top")
SIDES = ("single", "left", "right", "inner", "left_pair")
SHIFT = -11.0    # attacker face: 16 -> 5


def load(name):
    with open(os.path.join(ROOT, name + ".json"), encoding="utf-8") as f:
        return json.load(f)


def save(name, data):
    path = os.path.join(ROOT, name + ".json")
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=1)
        f.write("\n")


def strip_cull(faces):
    return {k: {kk: vv for kk, vv in v.items() if kk != "cullface"} for k, v in faces.items()}


def main():
    table = []
    for part in PARTS:
        for side in SIDES:
            src = f"reinforced_wall_{part}_{side}"
            m = load(src)
            if m.get("parent") != "minecraft:block/block":
                sys.exit(f"{src}: unexpected parent {m.get('parent')}")
            near, far = [], []
            cube = 0
            for e in m["elements"]:
                if e.get("rotation"):
                    sys.exit(f"{src}: a rotated element, not handled: {e}")
                z0, z1 = e["from"][2], e["to"][2]
                if e["from"] == [0, 0, 0] and e["to"] == [16, 16, 16]:
                    cube += 1
                    f = e["faces"]
                    plate = {"from": [0, 0, 0], "to": [16, 16, 1], "faces": strip_cull({
                        "north": f["north"],
                        "east": {**f["east"], "uv": [15, 0, 16, 16]},
                        "west": {**f["west"], "uv": [0, 0, 1, 16]},
                        "up": {**f["up"], "uv": [0, 0, 16, 1]},
                        "down": {**f["down"], "uv": [0, 15, 16, 16]},
                    })}
                    near.insert(0, plate)
                elif z1 <= 0:
                    near.append(e)
                elif z0 >= 16:
                    moved = json.loads(json.dumps(e))
                    moved["from"][2] = round(z0 + SHIFT, 4)
                    moved["to"][2] = round(z1 + SHIFT, 4)
                    far.append(moved)
                else:
                    sys.exit(f"{src}: an element crosses z 0 or 16, not handled: {e['from']} {e['to']}")
            if cube != 1:
                sys.exit(f"{src}: {cube} full cubes")
            tex = m["textures"]
            save(f"pilot_reinforced_{part}_{side}", {"parent": "minecraft:block/block", "textures": tex, "elements": near})
            save(f"pilot_reinforced_tips_{part}_{side}", {"parent": "minecraft:block/block",
                                                          "textures": {k: v for k, v in tex.items() if k != "s"}, "elements": far})
            table.append((src, len(near) - 1, len(far)))
    for src, n, f in table:
        print(f"{src}: cube -> plate z 0..1, {n} defender elements kept, {f} attacker elements z-11 -> tips")
    print(f"{len(table) * 2} models written (pilot_reinforced_*)")


if __name__ == "__main__":
    main()
