"""One-off: the R6 drone's model, textures, icon and texts in the M6S asset generator."""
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
    '''# ---------------------------------------------------------------- R6 drone: a two-wheeled rover, camera eye at the front (+z)
def tex_drone_body(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (46, 48, 52)
            if y in (5, 10):
                c = (28, 29, 32)
            if 6 <= y <= 7:
                c = (214, 170, 40)
            im.putpixel((x, y), noisy(c, 3, rnd))
    return im


def tex_wheel(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (24, 24, 26) if (x + y) % 3 else (48, 48, 52)
            if 6 <= x <= 9 and 6 <= y <= 9:
                c = (110, 112, 118)
            im.putpixel((x, y), noisy(c, 2, rnd))
    return im


def tex_lens(seed):
    im = Image.new("RGBA", (16, 16), (18, 20, 26, 255))
    d = ImageDraw.Draw(im)
    d.ellipse([3, 3, 12, 12], fill=(40, 60, 90, 255))
    d.ellipse([6, 6, 9, 9], fill=(230, 40, 30, 255))
    d.point((5, 5), fill=(200, 220, 255, 255))
    return im


for n, im in (("drone_body", tex_drone_body(71)), ("drone_wheel", tex_wheel(72)), ("drone_lens", tex_lens(73)),
              ("drone_metal", tex_fill((120, 122, 128), 74, every=8))):
    im.save(os.path.join(A, "textures", "block", f"{n}.png"))
DRONE_TEX = {"b": f"{NS}:block/drone_body", "w": f"{NS}:block/drone_wheel", "l": f"{NS}:block/drone_lens",
             "a": f"{NS}:block/drone_metal", "particle": f"{NS}:block/drone_body"}
DRONE_EL = [el([4.2, 0, 5.5], [6, 4.4, 10.5], "#w"), el([10, 0, 5.5], [11.8, 4.4, 10.5], "#w"),
            el([3.8, 1.6, 7.4], [4.2, 2.8, 8.6], "#a"), el([11.8, 1.6, 7.4], [12.2, 2.8, 8.6], "#a"),
            el([6, 0.8, 5], [10, 3.6, 11], "#b"), el([6.8, 1.4, 11], [9.2, 3.2, 12], "#b"),
            el([7.3, 1.8, 12], [8.7, 2.8, 12.4], "#l"), el([8.8, 3.6, 6], [9.2, 7.5, 6.4], "#a"),
            el([8.6, 7.5, 5.8], [9.4, 8, 6.6], "#l"), el([7.5, 0.2, 4], [8.5, 0.8, 5], "#a")]
save_json("models/entity/drone.json", {"parent": "minecraft:block/block", "textures": DRONE_TEX, "elements": DRONE_EL})
save_json("models/item/drone_held.json", {"parent": "minecraft:block/block", "textures": DRONE_TEX, "elements": DRONE_EL,
    "display": {"firstperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 4, 0], "scale": [1.1, 1.1, 1.1]},
                "firstperson_lefthand": {"rotation": [0, 180, 0], "translation": [0, 4, 0], "scale": [1.1, 1.1, 1.1]},
                "thirdperson_righthand": {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [0.9, 0.9, 0.9]},
                "thirdperson_lefthand": {"rotation": [0, 180, 0], "translation": [0, 3, 1], "scale": [0.9, 0.9, 0.9]}}})


def draw_drone(d, im):
    d.rectangle([1, 5, 4, 12], fill=(26, 26, 28, 255))
    d.rectangle([11, 5, 14, 12], fill=(26, 26, 28, 255))
    d.rectangle([4, 6, 11, 11], fill=(50, 52, 56, 255), outline=(20, 20, 22, 255))
    d.line([(4, 8), (11, 8)], fill=(214, 170, 40, 255))
    d.rectangle([6, 9, 9, 11], fill=(40, 60, 90, 255))
    d.point((7, 10), fill=(230, 40, 30, 255))
    d.line([(10, 6), (12, 1)], fill=(130, 132, 138, 255))
    d.point((12, 1), fill=(230, 40, 30, 255))


icon("drone", draw_drone)
save_json("models/item/drone.json", {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/drone_held"},
                                     "perspectives": {pp: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/drone"}}
                                                      for pp in ("gui", "ground", "fixed")}})

# the barricade kit in hand: a strapped bundle of boards (3D); its flat icon stays for the inventory and the ground''')
rep('''    "proximity_mine": ("Proximity mine", "근접 지뢰"), "hostage_spawn_egg": ("Hostage spawn egg", "인질 생성 알"),''',
    '''    "proximity_mine": ("Proximity mine", "근접 지뢰"), "hostage_spawn_egg": ("Hostage spawn egg", "인질 생성 알"),
    "drone": ("Drone", "드론"),''')
rep('''    "message.m6s.gadget.occupied":''',
    '''    "message.m6s.drone.max": ("You already have two drones out", "드론은 2대까지 배치할 수 있어요"),
    "message.m6s.drone.none": ("No drone out", "배치된 드론이 없어요"),
    "message.m6s.drone.hit": ("You were hit! Back in your body", "공격받아 드론 연결이 끊겼어요"),
    "message.m6s.drone.lost": ("Drone destroyed", "드론이 파괴됐어요"),
    "hud.m6s.drone": ("DRONE %s/%s", "드론 %s/%s"),
    "hud.m6s.drone.controls": ("WASD move · Space jump · Left click ping · Shift back · %s next drone",
                               "WASD 이동 · Space 점프 · 좌클릭 표시 · Shift 복귀 · %s 다음 드론"),
    "key.m6s.drone": ("Drone: reconnect / next", "드론: 재연결 / 다음 드론"),
    "key.categories.m6s": ("M6S", "M6S"),
    "message.m6s.gadget.occupied":''')
rep('''    data[f"entity.{NS}.proximity_mine"] = ("Proximity mine", "근접 지뢰")[idx]''',
    '''    data[f"entity.{NS}.proximity_mine"] = ("Proximity mine", "근접 지뢰")[idx]
    data[f"entity.{NS}.drone"] = ("Drone", "드론")[idx]''')
open(p, "w", encoding="utf-8").write(s)
print("drone patched")
