"""One-off: R6 charge models in the M6S asset generator - the soft breach's frame of strips, Thermite's frame of canisters,
the cluster charge - placed on walls and held in hand, their lights, Thermite's molten glow, the hold-to-place texts."""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
p = os.path.join(HERE, "make_siege_assets.py")
s = open(p, encoding="utf-8").read()


def rep(old, new, count=1):
    global s
    n = s.count(old)
    assert n == count, (n, old[:100])
    s = s.replace(old, new)


rep('''# the barricade kit in hand: a strapped bundle of boards (3D); its flat icon stays for the inventory and the ground''',
    '''# ---------------------------------------------------------------- R6 charges (placed on walls and in hand)
def tex_fill(base, seed, band=None, every=4, dark=0.25):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = base
            if band and y % every == 0:
                c = mix(base, band, 0.6)
            elif y % every == every - 1:
                c = mix(base, (0, 0, 0), dark)
            im.putpixel((x, y), noisy(c, 4, rnd))
    return im


def tex_mesh(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (96, 72, 52) if (x + y) % 4 and (x - y) % 4 else (150, 96, 50)
            im.putpixel((x, y), noisy(c, 4, rnd))
    return im


def tex_box(seed, screen=(60, 170, 90)):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), noisy((40, 42, 44) if 0 < x < 15 and 0 < y < 15 else (24, 25, 27), 3, rnd))
    d = ImageDraw.Draw(im)
    d.rectangle([3, 3, 12, 7], fill=screen + (255,))
    for x in (4, 8, 12):
        d.point((x, 11), fill=(180, 180, 186, 255))
    return im


def tex_canister(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (150, 152, 156)
            if 6 <= y <= 9:
                c = (220, 120, 30)
            if y <= 1:
                c = (70, 72, 76)
            if x in (0, 15):
                c = mix(c, (0, 0, 0), 0.35)
            im.putpixel((x, y), noisy(c, 3, rnd))
    return im


def tex_igniter(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            r = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            c = (255, 210, 90) if r < 3 else (240, 120, 30) if r < 5 else (30, 30, 32)
            im.putpixel((x, y), noisy(c, 3, rnd))
    return im


def tex_light(seed, color):
    im = Image.new("RGBA", (16, 16), color + (255,))
    d = ImageDraw.Draw(im)
    d.ellipse([4, 4, 11, 11], fill=tuple(min(255, v + 80) for v in color) + (255,))
    return im


for n, im in (("charge_strip", tex_fill((84, 88, 60), 61, band=(150, 150, 120))), ("charge_box", tex_box(62)),
              ("charge_light", tex_light(63, (230, 30, 20))), ("thermite_frame", tex_fill((112, 114, 118), 64, every=8)),
              ("thermite_fill", tex_mesh(65)), ("thermite_canister", tex_canister(66)), ("thermite_igniter", tex_igniter(67)),
              ("thermite_light", tex_light(68, (255, 150, 30))), ("cluster_body", tex_fill((70, 76, 62), 69, every=5))):
    im.save(os.path.join(A, "textures", "block", f"{n}.png"))
# Thermite's cut, drawn emissive on the far face: bright core, orange edges, transparent rim
molten = Image.new("RGBA", (16, 16))
for y in range(16):
    for x in range(16):
        e = min(x, 15 - x, y, 15 - y) / 7.5
        molten.putpixel((x, y), (255, int(110 + 120 * e), int(20 + 120 * e * e), int(255 * min(1.0, 0.25 + e * 1.4))))
os.makedirs(os.path.join(A, "textures", "entity"), exist_ok=True)
molten.save(os.path.join(A, "textures", "entity", "molten.png"))


def el(f, t, tex):
    return {"from": f, "to": t, "faces": {k: {"texture": tex} for k in ("north", "south", "east", "west", "up", "down")}}


CHARGES = {
    # R6 soft breach: a frame of explosive strips with a cross, the detonator box low in the middle
    "breach_charge": ({"s": f"{NS}:block/charge_strip", "d": f"{NS}:block/charge_box", "l": f"{NS}:block/charge_light"}, [
        el([1, 13.5, 7], [15, 15.5, 8.5], "#s"), el([1, 0.5, 7], [15, 2.5, 8.5], "#s"),
        el([1, 2.5, 7], [3, 13.5, 8.5], "#s"), el([13, 2.5, 7], [15, 13.5, 8.5], "#s"),
        el([3, 7.25, 7.2], [13, 8.75, 8.2], "#s"), el([7.25, 2.5, 7.2], [8.75, 13.5, 8.2], "#s"),
        el([5.5, 3, 8.5], [10.5, 6.5, 10.5], "#d"), el([7.75, 6.5, 8.2], [8.25, 7.25, 9], "#d")],
        [el([9, 5.4, 10.5], [10, 6.2, 10.8], "#l")]),
    # Thermite's exothermic charge: a big steel frame over the breach, thermite mesh, canisters along the top, an igniter
    "hard_breach": ({"f": f"{NS}:block/thermite_frame", "t": f"{NS}:block/thermite_fill", "k": f"{NS}:block/thermite_canister",
                     "i": f"{NS}:block/thermite_igniter", "l": f"{NS}:block/thermite_light"}, [
        el([0, 12.5, 7], [16, 13.5, 9], "#f"), el([0, 0, 7], [16, 1, 9], "#f"),
        el([0, 1, 7], [1, 12.5, 9], "#f"), el([15, 1, 7], [16, 12.5, 9], "#f"),
        el([1, 1, 7.3], [15, 12.5, 8.3], "#t"),
        el([3.5, 1, 8.3], [4.5, 12.5, 8.8], "#f"), el([11.5, 1, 8.3], [12.5, 12.5, 8.8], "#f")]
        + [el([x0, 13.5, 7.3], [x0 + 3, 16, 10.3], "#k") for x0 in (0.5, 4.5, 8.5, 12.5)]
        + [el([6, 5, 8.3], [10, 8.5, 10.8], "#i")],
        [el([7, 6, 10.8], [9, 7.5, 11.1], "#l")]),
    # cluster charge: a squat canister that drills in, a control plate on its face
    "cluster_charge": ({"c": f"{NS}:block/cluster_body", "d": f"{NS}:block/charge_box", "l": f"{NS}:block/charge_light"}, [
        el([4, 4, 7], [12, 12, 10.5], "#c"), el([5, 5, 10.5], [11, 11, 11.5], "#d"),
        el([3, 7, 7.5], [4, 9, 9.5], "#c"), el([12, 7, 7.5], [13, 9, 9.5], "#c")],
        [el([7.5, 9.5, 11.5], [8.5, 10.4, 11.8], "#l")]),
}
for n, (tex, els, light) in CHARGES.items():
    tex = dict(tex, particle=list(tex.values())[0])
    save_json(f"models/item/{n}_placed.json", {"parent": "minecraft:block/block", "textures": tex, "elements": els,
        "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 3, 1], "scale": [0.6, 0.6, 0.6]},
                    "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 3, 1], "scale": [0.6, 0.6, 0.6]},
                    "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.5, 0.5, 0.5]},
                    "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.5, 0.5, 0.5]}}})
    save_json(f"models/item/{n}_light.json", {"parent": "minecraft:block/block", "textures": tex, "elements": light})
    save_json(f"models/item/{n}.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/{n}_placed"},
                                        "perspectives": {pp: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{n}"}}
                                                         for pp in ("gui", "ground", "fixed")}})

# the barricade kit in hand: a strapped bundle of boards (3D); its flat icon stays for the inventory and the ground''')
# icon() writes models/item/<name>.json for every gadget; the charges get theirs above, so keep the icon texture only
rep('''for n, f in (("breach_charge", draw_breach), ("hard_breach", draw_hard), ("cluster_charge", draw_cluster),''',
    '''for n, f in (("breach_charge", draw_breach), ("hard_breach", draw_hard), ("cluster_charge", draw_cluster),''')
rep('''    "message.m6s.gadget.occupied":''',
    '''    "message.m6s.gadget.charge_hold": ("Hold right click on the wall for a second to place the charge",
                                       "벽에 대고 우클릭을 1초 누르고 있으면 설치돼요"),
    "message.m6s.gadget.charge_cancelled": ("Charge not placed: keep looking at the wall and hold right click",
                                            "설치 취소 · 벽을 계속 보며 우클릭을 누르고 있으세요"),
    "message.m6s.gadget.occupied":''')
open(p, "w", encoding="utf-8").write(s)
print("charges patched")
