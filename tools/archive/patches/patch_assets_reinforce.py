"""One-off: R6 reinforced walls in the M6S asset generator - ribbed steel panel, pistons and floor struts on the
defenders' side, the floor/hatch plate, the deploy ghosts, the reinforcement in hand and the crouch-deploy texts."""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
p = os.path.join(HERE, "make_siege_assets.py")
s = open(p, encoding="utf-8").read()


def rep(old, new, count=1):
    global s
    n = s.count(old)
    assert n == count, (n, old[:100])
    s = s.replace(old, new)


rep('''tex_steel(16).save(os.path.join(A, "textures", "block", "reinforced_wall.png"))
save_json("models/block/reinforced_wall.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/reinforced_wall"}})
save_json("blockstates/reinforced_wall.json", {"variants": {"": {"model": f"{NS}:block/reinforced_wall"}}})
save_json("models/item/reinforced_wall.json", {"parent": f"{NS}:block/reinforced_wall"})''',
    '''# ---------------------------------------------------------------- R6 reinforced wall
def tex_reinforced_outer(seed):
    """The attackers' side: dark steel, a raised rib every 4 rows, rivets down both edges."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (58, 62, 68)
            if y % 4 == 0:
                c = (98, 102, 110)
            elif y % 4 == 3:
                c = (34, 36, 40)
            if x in (0, 15):
                c = mix(c, (0, 0, 0), 0.3)
            im.putpixel((x, y), noisy(c, 3, rnd))
    for y in (2, 6, 10, 14):
        for x in (2, 13):
            im.putpixel((x, y - 1), (160, 164, 170, 255))
            im.putpixel((x, y), (40, 42, 46, 255))
    return im


def tex_reinforced_inner(seed):
    """The defenders' side: a framed plate with a cross brace, bolts, a hazard band along the floor."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (50, 53, 58)
            if x in (0, 15) or y in (0, 15):
                c = (34, 36, 40)
            elif x in (1, 14) or y == 1:
                c = (72, 76, 82)
            if abs(x - y) <= 0 or abs(x + y - 15) <= 0:
                c = mix(c, (90, 94, 100), 0.5)
            im.putpixel((x, y), noisy(c, 3, rnd))
    for x, y in ((3, 3), (12, 3), (3, 11), (12, 11)):
        im.putpixel((x, y), (150, 154, 160, 255))
    for x in range(16):
        for y in (13, 14):
            im.putpixel((x, y), (214, 178, 40, 255) if (x + y) // 2 % 2 == 0 else (30, 30, 32, 255))
    return im


def tex_reinforced_edge(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy((66, 70, 76) if (x // 4) % 2 else (60, 64, 70), 3, rnd))
    return im


def tex_piston(seed):
    """Hydraulic piston: chrome rod down the middle, dark housing either side, ring joints."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            if 5 <= x <= 10:
                v = 150 + int(60 * (1 - abs(x - 7.5) / 3))
                c = (v, v + 4, v + 10)
            else:
                c = (40, 42, 46)
            if y % 8 == 0:
                c = (90, 92, 96)
            im.putpixel((x, y), noisy(c, 2, rnd))
    return im


for n, f in (("reinforced_outer", tex_reinforced_outer), ("reinforced_inner", tex_reinforced_inner),
             ("reinforced_edge", tex_reinforced_edge), ("reinforced_piston", tex_piston)):
    f(40 + len(n)).save(os.path.join(A, "textures", "block", f"{n}.png"))
RT = {"o": f"{NS}:block/reinforced_outer", "i": f"{NS}:block/reinforced_inner", "e": f"{NS}:block/reinforced_edge",
      "p": f"{NS}:block/reinforced_piston", "particle": f"{NS}:block/reinforced_outer"}


def box(f, t, tex, rot=None):
    """An element with explicit uvs on every face (they may lie outside the cell), all faces one texture."""
    w, h, d = t[0] - f[0], t[1] - f[1], t[2] - f[2]
    fit = lambda a: max(0.0, min(16.0, a))
    uv = {"north": [5, 0, 5 + fit(w), fit(h)], "south": [5, 0, 5 + fit(w), fit(h)],
          "east": [0, 0, fit(d), fit(h)], "west": [0, 0, fit(d), fit(h)],
          "up": [5, 0, 5 + fit(w), fit(d)], "down": [5, 0, 5 + fit(w), fit(d)]}
    el = {"from": f, "to": t, "faces": {k: {"texture": tex, "uv": v} for k, v in uv.items()}}
    if rot:
        el["rotation"] = rot
    return el


def plate(up_tex="#e", north_tex="#i", south_tex="#o", down_tex="#e"):
    faces = {"north": north_tex, "south": south_tex, "east": "#e", "west": "#e", "up": up_tex, "down": down_tex}
    return {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {k: {"texture": v, "cullface": k} for k, v in faces.items()}}


PISTON = box([6.5, 0, -2.5], [9.5, 16, 0], "#p")
# the strut, from the piston at 14.5 px down to the floor 13.5 px out, at 45 degrees (drawn only)
STRUT = box([7, -1.8, -9.75], [9, 17.3, -7.75], "#p", {"origin": [8, 7.75, -8.75], "axis": "x", "angle": 45})
FOOT = box([5.5, 0, -16], [10.5, 1, -13], "#e")
parts = {"bottom": [plate(), PISTON, box([5, 0, -3.5], [11, 2, 0], "#e"), STRUT, FOOT],
         "middle": [plate(), PISTON],
         "top": [plate(), PISTON, box([5, 13.5, -3.5], [11, 16, 0], "#e")]}
for part, els in parts.items():
    save_json(f"models/block/reinforced_wall_{part}.json", {"parent": "minecraft:block/block", "textures": RT, "elements": els})
HANDLES = [box([3, 16, 6], [5, 17, 10], "#e"), box([11, 16, 6], [13, 17, 10], "#e")]
save_json("models/block/reinforced_floor.json", {"parent": "minecraft:block/block", "textures": RT,
                                                 "elements": [plate(up_tex="#i", north_tex="#e", south_tex="#e", down_tex="#o")] + HANDLES})
variants = {}
for f, r in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
    for part in parts:
        variants[f"facing={f},part={part}"] = {"model": f"{NS}:block/reinforced_wall_{part}", **({"y": r} if r else {})}
for part in parts:
    variants[f"facing=up,part={part}"] = {"model": f"{NS}:block/reinforced_floor"}
save_json("blockstates/reinforced_wall.json", {"variants": variants})
save_json("models/item/reinforced_wall.json", {"parent": f"{NS}:block/reinforced_wall_middle"})
# deploy ghosts (client only): the panel in front of the wood, the folded strut hanging from its hinge, the floor plate
save_json("models/block/reinforced_ghost_plate.json", {"parent": "minecraft:block/block", "textures": RT, "elements": [
    box([0, 0, -1.5], [16, 16, 0], "#i"), box([6.5, 0, -4], [9.5, 16, -1.5], "#p")]})
save_json("models/block/reinforced_ghost_strut.json", {"parent": "minecraft:block/block", "textures": RT, "elements": [
    box([7, -4.6, -3], [9, 14.5, -1], "#p")]})
save_json("models/block/reinforced_ghost_floor.json", {"parent": "minecraft:block/block", "textures": RT, "elements": [
    box([0, 16, 0], [16, 17.5, 16], "#i"), box([3, 17.5, 6], [5, 18.5, 10], "#e"), box([11, 17.5, 6], [13, 18.5, 10], "#e")]})''')

# the reinforcement in hand: a folded steel panel with its piston
rep('''save_json("models/item/barricade_kit.json", {"loader": "forge:separate_transforms",''',
    '''save_json("models/item/reinforcement_held.json", {"parent": "minecraft:block/block", "textures": RT, "elements": [
    {"from": [1, 1, 6], "to": [15, 15, 9], "faces": {"north": {"texture": "#i"}, "south": {"texture": "#o"}, "east": {"texture": "#e"},
                                                     "west": {"texture": "#e"}, "up": {"texture": "#e"}, "down": {"texture": "#e"}}},
    box([6.5, 1, 3.5], [9.5, 15, 6], "#p")],
    "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]},
                "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]}}})
save_json("models/item/reinforcement.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/reinforcement_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/reinforcement"}}
                                                              for p in ("gui", "ground", "fixed")}})
save_json("models/item/barricade_kit.json", {"loader": "forge:separate_transforms",''')

# texts
rep('''    "message.m6s.gadget.not_wood": ("Reinforcements go on wooden walls and floors", "보강판은 나무 벽이나 바닥에만 댈 수 있어요"),
''', "")
rep('''    "message.m6s.barricade.no_opening":''',
    '''    "message.m6s.gadget.reinforce_hint": ("Crouch (Shift) facing a wooden wall, or looking down at a wooden floor, to reinforce it",
                                          "나무 벽을 보고(바닥은 내려다보고) 웅크리면(Shift) 보강돼요"),
    "message.m6s.reinforce.no_wood": ("Reinforcement: look at a wooden wall or floor and crouch", "보강판: 나무 벽이나 바닥을 보고 웅크리세요"),
    "message.m6s.reinforce.deploying": ("Reinforcing", "보강 중"),
    "message.m6s.reinforce.cancelled": ("Reinforcement cancelled", "보강 취소"),
    "message.m6s.reinforce.done": ("Wall reinforced", "보강 완료"),
    "message.m6s.barricade.no_opening":''')
open(p, "w", encoding="utf-8").write(s)
print("reinforce patched")
