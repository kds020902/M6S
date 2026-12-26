"""Generate the security camera's assets (m6s:cctv, cctv_pole, cctv_arm): 16x16 textures, block models, blockstates,
item models, and its lang entries merged into en_us / ko_kr (existing keys of other things are left alone).
Writes into src/main/resources/. Deterministic: run it again after changing a shape or a text.
Usage: make_cctv_assets.py
"""
import json
import os
import random

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
NS = "m6s"


def save_json(rel, data):
    path = os.path.join(A, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"), ensure_ascii=False)


def save_png(name, im):
    path = os.path.join(A, "textures", "block", name + ".png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    im.save(path)


def shade(c, k):
    return tuple(max(0, min(255, int(v * k))) for v in c[:3]) + (255,)


# ---------------------------------------------------------------- textures
def housing():
    """dark grey painted metal: a little grain, a lighter top edge, a darker bottom, a seam"""
    r = random.Random(7)
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    base = (58, 61, 66)
    for y in range(16):
        for x in range(16):
            k = 1.0 + (r.random() - 0.5) * 0.10
            k *= 1.12 if y == 0 else 0.86 if y == 15 else 1.0
            k *= 0.90 if x in (0, 15) else 1.0
            k *= 0.80 if y == 8 else 1.0          # the seam round the housing
            px[x, y] = shade(base, k)
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):   # screws
        px[x, y] = shade(base, 1.5)
    return im


def lens(broken):
    """the glass: black with a blue-grey ring and a highlight; broken: cracks from a hole"""
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    for y in range(16):
        for x in range(16):
            d = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            if d < 3.2:
                c = (10, 12, 18)
            elif d < 5.2:
                c = (34, 44, 62)
            elif d < 6.6:
                c = (18, 20, 26)
            else:
                c = (30, 32, 36)
            px[x, y] = c + (255,)
    if not broken:
        for x, y in ((5, 5), (6, 5), (5, 6)):
            px[x, y] = (150, 180, 215, 255)
        px[9, 10] = (60, 80, 110, 255)
    else:
        for x, y in ((7, 7), (8, 7), (7, 8), (8, 8), (9, 8)):
            px[x, y] = (0, 0, 0, 255)
        cracks = [(6, 6), (5, 5), (4, 4), (3, 4), (9, 6), (10, 5), (11, 4), (12, 4), (6, 9), (5, 10), (4, 11), (4, 12),
                  (10, 9), (11, 10), (12, 11), (8, 10), (8, 11), (9, 12), (7, 5), (7, 4), (6, 3)]
        for x, y in cracks:
            px[x, y] = (190, 196, 205, 255)
    return im


def led(c):
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    for y in range(16):
        for x in range(16):
            edge = x in (0, 15) or y in (0, 15)
            px[x, y] = shade(c, 0.75 if edge else 1.0)
    return im


def pole():
    """galvanised pole: lighter down the middle, a weld band"""
    r = random.Random(11)
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    base = (112, 116, 122)
    for y in range(16):
        for x in range(16):
            k = 1.0 + (r.random() - 0.5) * 0.08
            k *= 1.0 - abs(x - 7.5) / 7.5 * 0.28
            k *= 0.82 if y in (0, 15) else 1.0
            px[x, y] = shade(base, k)
    return im


save_png("cctv_body", housing())
save_png("cctv_lens", lens(False))
save_png("cctv_lens_broken", lens(True))
save_png("cctv_led_off", led((52, 20, 20)))
save_png("cctv_led_red", led((255, 48, 40)))
save_png("cctv_led_white", led((245, 248, 255)))
save_png("cctv_pole", pole())


# ---------------------------------------------------------------- models
def cl(v):
    return max(0.0, min(16.0, v))


def box(f, t, tex, faces=None, shade_=True):
    """an element with every face on `tex` (or per face in `faces`), its uv the face's own place on the sprite"""
    x1, y1, z1 = f
    x2, y2, z2 = t
    uv = {
        "north": [cl(16 - x2), cl(16 - y2), cl(16 - x1), cl(16 - y1)],
        "south": [cl(x1), cl(16 - y2), cl(x2), cl(16 - y1)],
        "west": [cl(z1), cl(16 - y2), cl(z2), cl(16 - y1)],
        "east": [cl(16 - z2), cl(16 - y2), cl(16 - z1), cl(16 - y1)],
        "up": [cl(x1), cl(z1), cl(x2), cl(z2)],
        "down": [cl(x1), cl(16 - z2), cl(x2), cl(16 - z1)],
    }
    e = {"from": list(f), "to": list(t),
         "faces": {d: {"uv": uv[d], "texture": "#" + ((faces or {}).get(d, tex))} for d in uv}}
    if not shade_:
        e["shade"] = False
    return e


def face_all(f, t, tex):
    """an element showing the whole sprite on every face (lens glass, the LED)"""
    e = box(f, t, tex)
    for fc in e["faces"].values():
        fc["uv"] = [0, 0, 16, 16]
    return e


def model(name, textures, elements):
    save_json(f"models/block/{name}.json", {"parent": "minecraft:block/block", "ambientocclusion": False,
                                            "textures": {**textures, "particle": f"{NS}:block/cctv_body"}, "elements": elements})


BODY = {"body": f"{NS}:block/cctv_body"}
for broken in (False, True):
    glass = f"{NS}:block/cctv_lens_broken" if broken else f"{NS}:block/cctv_lens"
    suffix = "_broken" if broken else ""
    # on a wall, looking north; the wall is to the south (z = 16)
    model("cctv_wall" + suffix, {**BODY, "lens": glass}, [
        box((5, 5, 15), (11, 11, 16), "body"),             # the plate on the wall
        box((7, 7, 11.5), (9, 9, 15), "body"),             # the neck
        box((5, 6, 3), (11, 11, 12), "body"),              # the housing
        box((4.5, 11, 2), (11.5, 12, 12.5), "body"),       # its hood, out over the lens
        face_all((6, 6.75, 2.6), (10, 10.25, 3), "lens"),  # the glass
    ])
    # hanging from a ceiling or an arm: a dome
    model("cctv_ceiling" + suffix, {**BODY, "lens": glass}, [
        box((5, 15, 5), (11, 16, 11), "body"),             # the plate on the ceiling
        box((7, 12, 7), (9, 15, 9), "body"),               # the stem
        box((4, 8, 4), (12, 12, 12), "body"),              # the housing
        face_all((5, 5, 5), (11, 8, 11), "lens"),          # the dome
    ])
for state in ("off", "red", "white"):
    tex = {"led": f"{NS}:block/cctv_led_{state}"}
    model(f"cctv_wall_led_{state}", tex, [face_all((10.1, 10.1, 2.75), (10.8, 10.8, 3.02), "led")])
    model(f"cctv_ceiling_led_{state}", tex, [face_all((7.6, 9.6, 3.75), (8.4, 10.4, 4.02), "led")])
for m in ("wall", "ceiling"):                              # the light is not shaded: it glows the same from every side
    for state in ("off", "red", "white"):
        p = os.path.join(A, "models", "block", f"cctv_{m}_led_{state}.json")
        d = json.load(open(p, encoding="utf-8"))
        for e in d["elements"]:
            e["shade"] = False
        save_json(f"models/block/cctv_{m}_led_{state}.json", d)

save_json("models/block/cctv_pole.json", {"parent": "minecraft:block/block", "ambientocclusion": False,
                                          "textures": {"pole": f"{NS}:block/cctv_pole", "particle": f"{NS}:block/cctv_pole"},
                                          "elements": [box((6, 0, 6), (10, 16, 10), "pole")]})
# the arm points north; what it is fixed to (a pole's middle, a wall) is to the south, and the bar runs on into it
save_json("models/block/cctv_arm.json", {"parent": "minecraft:block/block", "ambientocclusion": False,
                                         "textures": {"pole": f"{NS}:block/cctv_pole", "body": f"{NS}:block/cctv_body",
                                                      "particle": f"{NS}:block/cctv_pole"},
                                         "elements": [box((7, 0.5, 0), (9, 2.5, 22), "pole"),
                                                      box((6, 0, 5), (10, 3.5, 11), "body"),      # the box the camera hangs from
                                                      box((6.5, 0, 0), (9.5, 3, 1), "body")]})    # the end cap

# ---------------------------------------------------------------- blockstates
ROT = {"north": 0, "east": 90, "south": 180, "west": 270}


def turned(model_, facing):
    return {"model": f"{NS}:block/{model_}", **({"y": ROT[facing]} if ROT[facing] else {})}


parts = []
for mount in ("wall", "ceiling"):
    for facing in ROT:
        for broken in ("false", "true"):
            parts.append({"when": {"mount": mount, "facing": facing, "broken": broken},
                          "apply": turned(f"cctv_{mount}" + ("_broken" if broken == "true" else ""), facing)})
        for state in ("off", "red", "white"):
            parts.append({"when": {"mount": mount, "facing": facing, "led": state}, "apply": turned(f"cctv_{mount}_led_{state}", facing)})
save_json("blockstates/cctv.json", {"multipart": parts})
save_json("blockstates/cctv_pole.json", {"variants": {"": {"model": f"{NS}:block/cctv_pole"}}})
save_json("blockstates/cctv_arm.json", {"variants": {f"facing={f}": turned("cctv_arm", f) for f in ROT}})

# ---------------------------------------------------------------- item models
save_json("models/item/cctv.json", {"parent": f"{NS}:block/cctv_wall"})
save_json("models/item/cctv_pole.json", {"parent": f"{NS}:block/cctv_pole"})
save_json("models/item/cctv_arm.json", {"parent": f"{NS}:block/cctv_arm"})

# ---------------------------------------------------------------- lang (en, ko)
LANG = {
    "block.m6s.cctv": ("Security camera", "CCTV 카메라"),
    "block.m6s.cctv_pole": ("Camera pole", "CCTV 기둥"),
    "block.m6s.cctv_arm": ("Camera arm", "CCTV 거치대"),
    "tooltip.m6s.cctv.use": ("On a wall, under a ceiling or under a camera arm · the defenders watch it with the drone key",
                             "벽·천장·거치대 아래에 설치 · 수비팀이 드론 키로 봐요"),
    "tooltip.m6s.cctv.warn": ("Operator only (creative) · one bullet breaks it", "운영자 전용 (크리에이티브) · 총알 한 발에 부서져요"),
    "tooltip.m6s.cctv_pole.use": ("Outdoor pole for a camera arm · stack it as high as needed", "야외용 기둥 · 필요한 높이만큼 쌓아요"),
    "tooltip.m6s.cctv_arm.use": ("Sticks out from a pole or a wall · hang a camera under it", "기둥이나 벽에서 옆으로 뻗어요 · 그 아래 칸에 카메라를 달아요"),
    "key.m6s.scan": ("Scan (drone / camera, hold)", "스캔 (드론·카메라, 꾹 누르기)"),
    "hud.m6s.gauge.scan": ("Scanning", "스캔 중"),
    "hud.m6s.spotted": ("Your position has been revealed to the enemy", "적에게 위치가 발각됨"),
    "hud.m6s.cctv": ("CCTV %s/%s", "CCTV %s/%s"),
    "hud.m6s.cctv.control": ("CONTROL", "조종 중"),
    "hud.m6s.cctv.watch": ("WATCH ONLY", "관전 전용"),
    "hud.m6s.cctv.controls": ("Mouse look · hold %s scan · %s ping · %s back · %s next camera",
                              "마우스 시점 · %s 꾹 스캔 · %s 핑 · %s 복귀 · %s 다음 카메라"),
    "hud.m6s.cctv.lost": ("CAMERA DESTROYED", "카메라 파괴됨"),
    "hud.m6s.cctv.disabled": ("NO SIGNAL", "신호 없음"),
    "hud.m6s.spectate.cctv": ("CCTV (%s/%s)", "CCTV (%s/%s)"),
    "message.m6s.cctv.none": ("No working camera", "사용할 수 있는 카메라가 없어요"),
    "message.m6s.cctv.busy": ("You can't open the cameras right now", "지금은 카메라에 연결할 수 없어요"),
    "message.m6s.cctv.hit": ("You were hit! Back in your body", "공격받아 카메라 연결이 끊겼어요"),
    "message.m6s.cctv.lost": ("No camera left", "남은 카메라가 없어요"),
    "message.m6s.cctv.no_signal": ("No signal · the camera can't scan or ping now", "신호 없음 · 지금은 스캔과 핑을 쓸 수 없어요"),
    "message.m6s.cctv.operator_only": ("Only the operator (creative) can place this", "운영자(크리에이티브)만 설치할 수 있어요"),
    "screen.m6s.help.cctv_ctl": ("Security cameras (defenders)", "CCTV 카메라 (수비팀)"),
    "screen.m6s.help.cctv_enter": ("With no drone out: open the cameras / next camera · mouse turns it (first one in)",
                                   "드론이 없을 때: 카메라 연결 / 다음 카메라 · 마우스로 돌려요 (먼저 연 사람만)"),
    "screen.m6s.help.cctv_scan": ("Hold 1 s: mark the enemies and the hostage in view", "1초 꾹: 화면 안의 적과 인질 표시"),
    "screen.m6s.help.cctv_ping": ("Ping what the camera looks at", "카메라가 보는 곳에 핑"),
    "screen.m6s.help.cctv_back": ("Back to your body", "몸으로 돌아오기"),
    # changed with the scan key (the drone's scan was the left click)
    "screen.m6s.help.drone_scan": ("Hold 1 s: mark the enemies and the hostage in view", "1초 꾹: 화면 안의 적과 인질 표시"),
    "screen.m6s.help.ping": ("Ping (an enemy's gadget shows as a red mark with its picture)", "핑 찍기 (적 가젯은 빨간 표시와 그림)"),
}
for lang, idx in (("en_us", 0), ("ko_kr", 1)):
    path = os.path.join(A, "lang", f"{lang}.json")
    data = json.load(open(path, encoding="utf-8"))
    for k, v in LANG.items():
        data[k] = v[idx]
    with open(path, "w", encoding="utf-8") as fh:        # as make_siege_assets.py leaves them: indented, no last newline
        json.dump(data, fh, indent=1, ensure_ascii=False)
print("cctv assets written")
