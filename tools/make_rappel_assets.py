"""전술 레펠링(SWAT/군용) 텍스처와 3D 아이템 모델 생성기.
생성 대상:
- textures/entity/rappel_rope.png : 32x64 무광 차콜·블랙 편조 컨맨틀(Kernmantle) 로프 (심리스 타일)
- textures/entity/rappel_gear.png : 64x64 무광 아노다이징 건메탈(갈고리·8자 하강기·카라비너) + 전술 웨빙·코브라 버클
- textures/item/rappel.png        : 32x32 인벤토리 아이콘 (4발 전술 갈고리 + 감긴 검은 로프 + 카라비너)
- models/item/rappel_held.json    : 손에 들었을 때 3D 전술 4발 그래플링 훅 + 로프 번들 모델
- models/item/rappel.json         : GUI는 32x32 아이콘, 1인칭/3인칭은 3D 모델 분리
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


def make_rope_tex(seed=4101):
    """32x64 심리스 편조 컨맨틀 전술 로프 텍스처 (무광 차콜/블랙 + 은은한 올리브 트레이서 가닥)"""
    rnd = random.Random(seed)
    W, H = 32, 64
    im = Image.new("RGBA", (W, H))
    px = im.load()
    for y in range(H):
        for x in range(W):
            # 사선 편조(체브론/다이아몬드 브레이드) 패턴
            u = (x + y * 0.5) % 8.0
            v = (x - y * 0.5) % 8.0
            weave = 0.5 * (math.sin(u * math.pi / 4.0) + math.sin(v * math.pi / 4.0))
            # 원통 음영을 살짝 넣어 입체감 보강
            cyl = 0.85 + 0.15 * math.sin(x * math.pi / W)
            # 16픽셀마다 들어가는 어두운 레인저 그린/스텔스 그레이 트레이서 가닥
            tracer = ((x + y // 2) % 16) in (0, 1)
            base = (44, 48, 44) if tracer else (34, 36, 40)
            shade = (0.78 + 0.28 * (weave * 0.5 + 0.5)) * cyl
            n = rnd.uniform(-4, 4)
            px[x, y] = rgb(base[0] * shade + n, base[1] * shade + n, base[2] * shade + n)
    return im


def make_gear_tex(seed=4102):
    """64x64 전술 금속·하네스 아틀라스
    - (0..31, 0..31)  : 무광 파커라이즈드/아노다이징 블랙 강철 (갈고리·8자 하강기) + 미세 마모
    - (32..63, 0..31) : 건메탈 알루미늄 + 은빛 마찰 스크래치 (카라비너·링)
    - (0..31, 32..63) : 밀스펙 코요테/다크 올리브 나일론 웨빙 + 바택 스티칭 (하네스 벨트)
    - (32..63, 32..63): AustriAlpin 코브라 버클 (무광 블랙 프레임 + 황동/탄 릴리스 탭)
    """
    rnd = random.Random(seed)
    im = Image.new("RGBA", (64, 64))
    px = im.load()

    # 1. 좌상: 무광 블랙 단조 강철
    for y in range(32):
        for x in range(32):
            edge = x in (0, 31) or y in (0, 31)
            b = 58 if edge else 40 + rnd.uniform(-4, 4)
            if (x * 3 + y * 7) % 29 == 0:
                b += 10
            px[x, y] = rgb(b, b + 2, b + 5)

    # 2. 우상: 건메탈 알루미늄 + 미세 마찰 하이라이트
    for y in range(32):
        for x in range(32, 64):
            lx = x - 32
            b = 72 + 12 * math.sin(lx * math.pi / 31.0) + rnd.uniform(-4, 4)
            if y in (1, 30) or lx in (1, 30):
                b += 26  # 마모된 은빛 모서리
            px[x, y] = rgb(b, b + 3, b + 7)

    # 3. 좌하: 전술 나일론 웨빙 (다크 레인저 그린/차콜) + 스티칭
    for y in range(32, 64):
        for x in range(32):
            ly = y - 32
            rib = 1.0 if (ly % 2 == 0) else 0.86
            stitch = ly in (3, 28) and (x % 3 != 0)
            if stitch:
                c = (86, 82, 68)
            else:
                c = (48 * rib, 52 * rib, 44 * rib)
            n = rnd.uniform(-3, 3)
            px[x, y] = rgb(c[0] + n, c[1] + n, c[2] + n)

    # 4. 우하: 코브라 버클 (블랙 바디 + 황동 릴리스 탭)
    for y in range(32, 64):
        for x in range(32, 64):
            lx, ly = x - 32, y - 32
            in_tab = (8 <= lx <= 23) and (ly in (4, 5, 6, 25, 26, 27))
            in_slot = (11 <= lx <= 20) and (11 <= ly <= 20)
            if in_tab:
                c = (176, 144, 72)  # 무광 황동 탭
            elif in_slot:
                c = (24, 26, 30)
            else:
                c = (44, 47, 52)
            n = rnd.uniform(-3, 3)
            px[x, y] = rgb(c[0] + n, c[1] + n, c[2] + n)
    return im


def make_item_icon():
    """32x32 전술 레펠 키트 아이콘 (4발 무광 블랙 갈고리 + 감긴 편조 로프 + 카라비너)"""
    im = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)

    # 감긴 검은 편조 로프 번들 (좌하~중하)
    rope_dark = (32, 35, 40, 255)
    rope_mid = (52, 56, 62, 255)
    rope_hi = (78, 84, 92, 255)
    for off in (-3, 0, 3):
        d.ellipse([4 + off, 14, 18 + off, 29], outline=rope_dark, width=3)
        d.ellipse([4 + off, 14, 18 + off, 29], outline=rope_mid, width=1)
    # 로프 묶음 스트랩 (코요테/올리브)
    d.rectangle([9, 19, 14, 25], fill=(104, 92, 62, 255), outline=(44, 38, 26, 255))

    # 우상단: 4발 전술 그래플링 훅 (사선 배치)
    steel_dk = (28, 30, 35, 255)
    steel_md = (68, 73, 82, 255)
    steel_hi = (128, 136, 148, 255)
    # 샤프트
    d.line([(16, 17), (25, 8)], fill=steel_dk, width=4)
    d.line([(16, 17), (25, 8)], fill=steel_md, width=2)
    d.line([(17, 16), (25, 8)], fill=steel_hi, width=1)
    # 아일렛 링 + 카라비너
    d.ellipse([12, 15, 18, 21], outline=steel_hi, width=1)
    # 4개 갈고리 발톱 (좌상/우하/상/우)
    prongs = [
        [(24, 9), (20, 4), (17, 6)],
        [(24, 9), (28, 13), (26, 16)],
        [(25, 8), (24, 3), (21, 3)],
        [(25, 8), (29, 9), (29, 12)],
    ]
    for pts in prongs:
        d.line(pts, fill=steel_dk, width=3)
        d.line(pts, fill=steel_hi, width=1)
    return im


def save_json(rel, obj):
    p = os.path.join(A, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        json.dump(obj, f, separators=(",", ":"))


def make_held_model():
    """손에 들었을 때 3D 전술 그래플링 훅 + 감긴 로프 모델"""
    g_metal = {f: {"uv": [0, 0, 8, 8], "texture": "#g"} for f in ("north", "south", "east", "west", "up", "down")}
    g_ring = {f: {"uv": [8, 0, 16, 8], "texture": "#g"} for f in ("north", "south", "east", "west", "up", "down")}
    g_rope = {f: {"uv": [0, 0, 16, 16], "texture": "#r"} for f in ("north", "south", "east", "west", "up", "down")}
    g_web = {f: {"uv": [0, 8, 8, 16], "texture": "#g"} for f in ("north", "south", "east", "west", "up", "down")}

    els = [
        # 메인 강철 샤프트
        {"from": [7.2, 4, 7.2], "to": [8.8, 13.5, 8.8], "faces": g_metal},
        # 상단 갈고리 허브
        {"from": [6.8, 12.2, 6.8], "to": [9.2, 14.0, 9.2], "faces": g_metal},
        # 4방향 갈고리 팔 + 끝 발톱
        {"from": [3.6, 12.6, 7.5], "to": [7.0, 13.7, 8.5], "rotation": {"origin": [7.0, 13.1, 8.0], "axis": "z", "angle": 22.5}, "faces": g_metal},
        {"from": [3.0, 10.6, 7.55], "to": [4.1, 13.0, 8.45], "rotation": {"origin": [3.6, 12.6, 8.0], "axis": "z", "angle": -22.5}, "faces": g_ring},
        {"from": [9.0, 12.6, 7.5], "to": [12.4, 13.7, 8.5], "rotation": {"origin": [9.0, 13.1, 8.0], "axis": "z", "angle": -22.5}, "faces": g_metal},
        {"from": [11.9, 10.6, 7.55], "to": [13.0, 13.0, 8.45], "rotation": {"origin": [12.4, 12.6, 8.0], "axis": "z", "angle": 22.5}, "faces": g_ring},
        {"from": [7.5, 12.6, 3.6], "to": [8.5, 13.7, 7.0], "rotation": {"origin": [8.0, 13.1, 7.0], "axis": "x", "angle": -22.5}, "faces": g_metal},
        {"from": [7.55, 10.6, 3.0], "to": [8.45, 13.0, 4.1], "rotation": {"origin": [8.0, 12.6, 3.6], "axis": "x", "angle": 22.5}, "faces": g_ring},
        {"from": [7.5, 12.6, 9.0], "to": [8.5, 13.7, 12.4], "rotation": {"origin": [8.0, 13.1, 9.0], "axis": "x", "angle": 22.5}, "faces": g_metal},
        {"from": [7.55, 10.6, 11.9], "to": [8.45, 13.0, 13.0], "rotation": {"origin": [8.0, 12.6, 12.4], "axis": "x", "angle": -22.5}, "faces": g_ring},
        # 하단 아일렛 링 + 감긴 검은 편조 로프 번들 + 웨빙 고정띠
        {"from": [7.0, 2.4, 7.4], "to": [9.0, 4.2, 8.6], "faces": g_ring},
        {"from": [5.8, 0.4, 6.2], "to": [10.2, 3.4, 9.8], "faces": g_rope},
        {"from": [5.6, 1.4, 6.0], "to": [10.4, 2.3, 10.0], "faces": g_web},
    ]
    save_json("models/item/rappel_held.json", {
        "parent": "minecraft:block/block",
        "textures": {
            "g": f"{NS}:item/rappel_gear",
            "r": f"{NS}:item/rappel_rope",
            "particle": f"{NS}:item/rappel_gear",
        },
        "elements": els,
        "display": {
            "firstperson_righthand": {"rotation": [8, -15, 6], "translation": [1.5, 2.5, 0.5], "scale": [0.75, 0.75, 0.75]},
            "firstperson_lefthand": {"rotation": [8, 15, -6], "translation": [1.5, 2.5, 0.5], "scale": [0.75, 0.75, 0.75]},
            "thirdperson_righthand": {"rotation": [12, 0, 0], "translation": [0, 2, 1], "scale": [0.65, 0.65, 0.65]},
            "thirdperson_lefthand": {"rotation": [12, 0, 0], "translation": [0, 2, 1], "scale": [0.65, 0.65, 0.65]},
        },
    })
    save_json("models/item/rappel.json", {
        "loader": "forge:separate_transforms",
        "base": {"parent": f"{NS}:item/rappel_held"},
        "perspectives": {
            p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/rappel"}}
            for p in ("gui", "ground", "fixed")
        },
    })


def main():
    ent_dir = os.path.join(A, "textures", "entity")
    os.makedirs(ent_dir, exist_ok=True)
    rope = make_rope_tex()
    gear = make_gear_tex()
    icon = make_item_icon()
    rope.save(os.path.join(ent_dir, "rappel_rope.png"))
    gear.save(os.path.join(ent_dir, "rappel_gear.png"))
    # 블록/아이템 아틀라스(3D 손 모델용)에도 동일 텍스처 저장
    rope.save(os.path.join(A, "textures", "item", "rappel_rope.png"))
    gear.save(os.path.join(A, "textures", "item", "rappel_gear.png"))
    icon.save(os.path.join(A, "textures", "item", "rappel.png"))
    make_held_model()

    # 미리보기 시트 생성 (확대 비교용)
    prev = Image.new("RGBA", (384, 160), (28, 30, 34, 255))
    prev.paste(rope.resize((64, 128), Image.NEAREST), (16, 16))
    prev.paste(gear.resize((128, 128), Image.NEAREST), (104, 16))
    prev.paste(icon.resize((128, 128), Image.NEAREST), (248, 16), icon.resize((128, 128), Image.NEAREST))
    prev.save(os.path.join(ROOT, "tools", "rappel_assets_preview.png"))
    print("rappel assets generated ok")


if __name__ == "__main__":
    main()
