"""시즈 철조망(Barbed Wire) 텍스처와 3D 손 모델 생성기.
생성 대상:
- textures/entity/barbed_wire.png : 64x64 아연도금 강철 와이어·면도날 가시 텍스처
- textures/item/barbed_wire.png   : 32x32 인벤토리 아이콘 (감긴 콘서티나 철조망 번들)
- textures/item/barbed_wire_coil.png : 3D 손 모델용 아이템 아틀라스 텍스처
- models/item/barbed_wire_held.json / barbed_wire.json : 3D 손 모델 + GUI 아이콘 분리
"""
import json
import math
import os
import random
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
NS = "m6s"


def clamp(v):
    return max(0, min(255, int(round(v))))


def rgb(r, g, b, a=255):
    return (clamp(r), clamp(g), clamp(b), clamp(a))


def make_wire_tex(seed=5201):
    """64x64 콘서티나 강철 와이어 텍스처 (좌반: 꼬인 강철선, 우반: 면도날 가시 금속)"""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    px = im.load()

    # 전체를 아연도금 강철 질감으로 채움 (꼬인 금속 하이라이트 + 미세 녹/마모)
    for y in range(64):
        for x in range(64):
            twist = math.sin((x + y * 0.7) * math.pi / 4.0)
            cyl = 0.72 + 0.35 * math.sin((x % 16) * math.pi / 15.0)
            rust = 1.0 if ((x * 5 + y * 11) % 37 == 0) else 0.0
            base = (142 + 28 * twist) * cyl + rnd.uniform(-6, 6)
            r = base + rust * 24
            g = base + 3 + rust * 6
            b = base + 9 - rust * 14
            px[x, y] = rgb(r, g, b, 255)

    # 우측 상단(x=32..63, y=0..31): 날카로운 면도날(razor barb) 하이라이트 줄
    for y in range(0, 32, 8):
        for dx in range(32, 64):
            px[dx, y] = rgb(210, 218, 226, 255)
            if y + 1 < 32:
                px[dx, y + 1] = rgb(78, 84, 92, 255)

    # 좌측 하단(x=0..31, y=32..63): 시즈 철조망 시그니처 청록색 결속 테이프 (영상 1·3)
    for y in range(32, 64):
        stripe = (y - 32) % 6 == 0
        for x in range(0, 32):
            v = rnd.uniform(-7, 7)
            px[x, y] = rgb((22 if stripe else 32) + v, (112 if stripe else 144) + v, (128 if stripe else 160) + v, 255)

    # 우측 하단(x=32..63, y=32..63): 어두운 금속 스풀/중앙 허브 (영상 1·3)
    for y in range(32, 64):
        for x in range(32, 64):
            ring = ((x - 32) % 4 == 0) or ((y - 32) % 4 == 0)
            v = rnd.uniform(-6, 6)
            c = (84 if ring else 60) + v
            px[x, y] = rgb(c - 2, c, c + 4, 255)
    return im


def make_icon():
    """32x32 감긴 원형 콘서티나 철조망 번들 아이콘"""
    im = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)

    dark = (58, 64, 72, 255)
    mid = (132, 140, 150, 255)
    hi = (206, 214, 224, 255)

    # 겹친 원형 강철 코일 5겹
    coils = [
        (4, 9, 22, 25),
        (7, 7, 25, 23),
        (10, 9, 28, 25),
        (6, 11, 24, 27),
        (9, 10, 27, 26),
    ]
    for box in coils:
        d.ellipse(box, outline=dark, width=3)
        d.ellipse(box, outline=mid, width=1)

    # 바깥쪽 하이라이트와 날카로운 면도날 가시(barbs)
    barbs = [
        (6, 10), (11, 7), (18, 7), (24, 9), (27, 15),
        (26, 22), (21, 26), (13, 26), (6, 22), (4, 15),
        (15, 13), (20, 17), (12, 19),
    ]
    for bx, by in barbs:
        d.line([(bx - 2, by - 1), (bx + 2, by + 1)], fill=dark, width=2)
        d.point((bx, by), fill=hi)
        d.point((bx + 1, by), fill=hi)

    # 중앙 올리브 묶음 스트랩
    d.rectangle([13, 14, 18, 20], fill=(78, 86, 56, 255), outline=(36, 40, 28, 255))
    return im


def save_json(rel, obj):
    p = os.path.join(A, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        json.dump(obj, f, separators=(",", ":"))


def make_models():
    """손에 들었을 때 감긴 콘서티나 철조망 번들 3D 모델"""
    f_wire = {f: {"uv": [0, 0, 8, 8], "texture": "#w"} for f in ("north", "south", "east", "west", "up", "down")}
    f_barb = {f: {"uv": [8, 0, 16, 8], "texture": "#w"} for f in ("north", "south", "east", "west", "up", "down")}
    f_teal = {f: {"uv": [0, 8, 8, 16], "texture": "#w"} for f in ("north", "south", "east", "west", "up", "down")}
    f_hub = {f: {"uv": [8, 8, 16, 16], "texture": "#w"} for f in ("north", "south", "east", "west", "up", "down")}
    els = []
    # 시즈 손에 든 철조망 원형 스풀(금속 릴) + 내부 감긴 은색 철사 + 청록색 결속 테이프 (영상 1·3)
    for zc in (6.1, 9.9):
        for i in range(8):
            ang = i * math.pi / 4.0
            cx = 8.0 + math.cos(ang) * 3.5
            cy = 8.0 + math.sin(ang) * 3.5
            dx = 0.55 if abs(math.cos(ang)) > 0.5 else 1.45
            dy = 0.55 if abs(math.sin(ang)) > 0.5 else 1.45
            if abs(math.cos(ang)) > 0.5 and abs(math.sin(ang)) > 0.5:
                dx = dy = 0.95
            els.append({
                "from": [round(cx - dx, 2), round(cy - dy, 2), round(zc - 0.25, 2)],
                "to": [round(cx + dx, 2), round(cy + dy, 2), round(zc + 0.25, 2)],
                "faces": f_hub,
            })
    # 스풀 중앙 축
    els.append({"from": [6.9, 6.9, 5.8], "to": [9.1, 9.1, 10.2], "faces": f_hub})
    # 내부 감긴 은색 철조망 코일
    for i in range(8):
        ang = i * math.pi / 4.0
        cx = 8.0 + math.cos(ang) * 2.5
        cy = 8.0 + math.sin(ang) * 2.5
        els.append({
            "from": [round(cx - 0.65, 2), round(cy - 0.65, 2), 6.4],
            "to": [round(cx + 0.65, 2), round(cy + 0.65, 2), 9.6],
            "faces": f_barb if i % 2 == 0 else f_wire,
        })
    # 청록색 결속 스트랩 2줄 (영상 1·3 시그니처)
    els.append({"from": [7.3, 4.1, 5.85], "to": [8.7, 5.1, 10.15], "faces": f_teal})
    els.append({"from": [7.3, 10.9, 5.85], "to": [8.7, 11.9, 10.15], "faces": f_teal})
    save_json("models/item/barbed_wire_held.json", {
        "parent": "minecraft:block/block",
        "textures": {
            "w": f"{NS}:item/barbed_wire_coil",
            "particle": f"{NS}:item/barbed_wire_coil",
        },
        "elements": els,
        "display": {
            "firstperson_righthand": {"rotation": [10, 35, -8], "translation": [0.5, 1.0, 0.5], "scale": [0.42, 0.42, 0.42]},
            "firstperson_lefthand": {"rotation": [10, -35, 8], "translation": [0.5, 1.0, 0.5], "scale": [0.42, 0.42, 0.42]},
            "thirdperson_righthand": {"rotation": [20, 0, 0], "translation": [0, 1.5, 1], "scale": [0.38, 0.38, 0.38]},
            "thirdperson_lefthand": {"rotation": [20, 0, 0], "translation": [0, 1.5, 1], "scale": [0.38, 0.38, 0.38]},
        },
    })
    save_json("models/item/barbed_wire.json", {
        "loader": "forge:separate_transforms",
        "base": {"parent": f"{NS}:item/barbed_wire_held"},
        "perspectives": {
            p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/barbed_wire"}}
            for p in ("gui", "ground", "fixed")
        },
    })


def main():
    ent = os.path.join(A, "textures", "entity")
    os.makedirs(ent, exist_ok=True)
    wire = make_wire_tex()
    icon = make_icon()
    wire.save(os.path.join(ent, "barbed_wire.png"))
    wire.save(os.path.join(A, "textures", "item", "barbed_wire_coil.png"))
    icon.save(os.path.join(A, "textures", "item", "barbed_wire.png"))
    make_models()

    prev = Image.new("RGBA", (288, 160), (28, 30, 34, 255))
    prev.paste(wire.resize((128, 128), Image.NEAREST), (16, 16))
    prev.paste(icon.resize((128, 128), Image.NEAREST), (144, 16), icon.resize((128, 128), Image.NEAREST))
    prev.save(os.path.join(ROOT, "tools", "barbed_wire_preview.png"))
    print("barbed_wire assets generated ok")


if __name__ == "__main__":
    main()
