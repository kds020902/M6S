"""캅칸 장비와 영상 4 기준 문틀 부착형 모델 생성."""
import json
import os
import random
from PIL import Image, ImageDraw

ROOT = r"E:\CurseForge\m6s-mod"
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
NS = "m6s"


def save_json(rel, obj):
    path = os.path.join(A, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, separators=(",", ":"))


def make_atlas():
    """64x64 EDD + 전동 드릴 통합 아틀라스 생성 (UV 0..16 좌표계 대응)"""
    rng = random.Random(20261225)
    img = Image.new("RGBA", (64, 64), (36, 38, 36, 255))
    px = img.load()
    d = ImageDraw.Draw(img)

    # (0..32, 0..32): EDD 본체 전면(어두운 차콜/올리브 케이스 + 은색 베젤 + 녹색 PCB + 금색 콘덴서 + 적/청 배선)
    for y in range(32):
        for x in range(32):
            v = rng.randint(-5, 5)
            px[x, y] = (44 + v, 47 + v, 42 + v, 255)
    # 케이스 외곽 음영 + 리벳
    d.rectangle([0, 0, 31, 31], outline=(26, 28, 25, 255))
    d.rectangle([1, 1, 30, 30], outline=(62, 65, 58, 255))
    for rx, ry in ((3, 3), (28, 3), (3, 28), (28, 28)):
        d.rectangle([rx - 1, ry - 1, rx + 1, ry + 1], fill=(130, 134, 132, 255))
    # 은색 PCB 테두리 프레임 (중앙)
    d.rectangle([7, 7, 24, 24], fill=(145, 150, 148, 255), outline=(92, 96, 94, 255))
    # 녹색 PCB 기판
    d.rectangle([9, 9, 22, 22], fill=(32, 108, 52, 255), outline=(22, 74, 36, 255))
    # PCB 구리 패턴/칩
    for cx, cy in ((11, 11), (15, 11), (19, 12), (11, 16), (19, 16)):
        d.rectangle([cx, cy, cx + 1, cy + 1], fill=(18, 22, 20, 255))
    d.line([(10, 14), (21, 14)], fill=(58, 152, 78, 255))
    d.line([(14, 10), (14, 21)], fill=(58, 152, 78, 255))
    # 금색/황동 원통 콘덴서 + 적/청 배선 (1번 이미지 특징)
    d.ellipse([15, 16, 20, 21], fill=(208, 154, 52, 255), outline=(145, 98, 28, 255))
    d.line([(12, 20), (15, 19), (14, 23)], fill=(215, 48, 42, 255))
    d.line([(18, 21), (20, 23), (12, 23)], fill=(45, 118, 220, 255))
    # 상단 슬롯 통풍구
    d.rectangle([18, 3, 26, 4], fill=(20, 22, 20, 255))
    d.rectangle([18, 5, 25, 5], fill=(20, 22, 20, 255))

    # (32..64, 0..32): EDD 측면/뒷면 (올리브-브라운 외장 + 결속 철사 + 레이저 발신 렌즈)
    for y in range(32):
        for x in range(32, 64):
            v = rng.randint(-5, 5)
            px[x, y] = (76 + v, 68 + v, 48 + v, 255)
    d.rectangle([32, 0, 63, 31], outline=(42, 38, 28, 255))
    # 세로 보강대 + 금속 결속선 (3~5번 이미지 특징)
    d.rectangle([36, 1, 39, 30], fill=(56, 52, 38, 255))
    d.rectangle([56, 1, 59, 30], fill=(56, 52, 38, 255))
    d.line([(33, 9), (62, 9)], fill=(168, 174, 176, 255))
    d.line([(33, 22), (62, 22)], fill=(168, 174, 176, 255))
    # 중앙 붉은 레이저 렌즈 눈
    d.rectangle([45, 13, 50, 18], fill=(30, 32, 34, 255))
    d.rectangle([46, 14, 49, 17], fill=(225, 38, 32, 255))
    d.point((47, 15), fill=(255, 145, 130, 255))

    # (0..16, 32..48): 붉은 나선 앵커 나사 & 4갈래 갈고리 (1번 이미지)
    for y in range(32, 48):
        for x in range(0, 16):
            stripe = ((x + y * 2) % 4) < 2
            c = (196, 62, 48, 255) if stripe else (142, 36, 28, 255)
            px[x, y] = c

    # (16..32, 32..48): 노란/황토 마운팅 플레이트 & 상단 탭 (1, 5번 이미지)
    for y in range(32, 48):
        for x in range(16, 32):
            v = rng.randint(-6, 6)
            px[x, y] = (198 + v, 148 + v, 54 + v, 255)
    d.rectangle([16, 32, 31, 47], outline=(138, 96, 30, 255))

    # (32..48, 32..48): 강철 드릴 비트/척 (짙은 건메탈 + 은색 링)
    for y in range(32, 48):
        for x in range(32, 48):
            v = ((x * 3 + y) % 5) * 8
            px[x, y] = (48 + v, 54 + v, 62 + v, 255)
    d.line([(32, 38), (47, 38)], fill=(165, 175, 185, 255))
    d.line([(32, 42), (47, 42)], fill=(165, 175, 185, 255))

    # (48..64, 32..48): 드릴 본체 청록/시안 (2~3번 이미지 Makita 스타일)
    for y in range(32, 48):
        for x in range(48, 64):
            v = rng.randint(-5, 5)
            px[x, y] = (38 + v, 136 + v, 164 + v, 255)
    d.rectangle([48, 32, 63, 47], outline=(24, 92, 114, 255))
    # 통풍 슬롯
    for vy in (36, 39, 42):
        d.line([(52, vy), (59, vy)], fill=(22, 44, 52, 255))

    # (0..32, 48..64): 드릴 빨간 배터리 팩 + 노란 CAUTION 경고 스티커 (2~3번 이미지)
    for y in range(48, 64):
        for x in range(0, 32):
            v = rng.randint(-5, 5)
            px[x, y] = (196 + v, 48 + v, 40 + v, 255)
    d.rectangle([0, 48, 31, 63], outline=(128, 28, 24, 255))
    # 노란 CAUTION 스티커
    d.rectangle([14, 51, 28, 60], fill=(235, 198, 42, 255), outline=(30, 28, 20, 255))
    d.line([(16, 53), (26, 53)], fill=(28, 26, 20, 255))
    d.line([(16, 55), (25, 55)], fill=(28, 26, 20, 255))
    d.line([(16, 57), (26, 57)], fill=(28, 26, 20, 255))
    # 노란 삼각 경고 마크
    d.polygon([(4, 60), (8, 52), (12, 60)], fill=(235, 198, 42, 255), outline=(30, 28, 20, 255))
    d.line([(8, 55), (8, 58)], fill=(30, 28, 20, 255))

    # (32..64, 48..64): 검은 고무 그립 & 브래킷
    for y in range(48, 64):
        for x in range(32, 64):
            v = rng.randint(-4, 4)
            px[x, y] = (36 + v, 38 + v, 40 + v, 255)
    for gy in range(50, 63, 3):
        d.line([(33, gy), (62, gy)], fill=(54, 56, 60, 255))

    return img


def box(f, t, uv_map, rot=None):
    """요소 딕셔너리 생성 헬퍼 (uv_map은 6면 공통 [u0,v0,u1,v1] 또는 dict)"""
    if isinstance(uv_map, list):
        faces = {k: {"uv": uv_map, "texture": "#0"} for k in ("north", "south", "east", "west", "up", "down")}
    else:
        faces = {k: {"uv": v, "texture": "#0"} for k, v in uv_map.items()}
    el = {"from": f, "to": t, "faces": faces}
    if rot is not None:
        el["rotation"] = rot
    return el


# UV 영역 상수 (64x64 기준 0..16 스케일)
UV_PCB = [0, 0, 8, 8]        # 본체 전면 + 녹색 PCB
UV_CASE = [8, 0, 16, 8]      # 올리브-브라운 외장 + 레이저 렌즈
UV_SCREW = [0, 8, 4, 12]     # 붉은 나선 앵커 나사
UV_PLATE = [4, 8, 8, 12]     # 노란 마운팅 플레이트
UV_STEEL = [8, 8, 12, 12]    # 강철 척/드릴 비트
UV_TEAL = [12, 8, 16, 12]    # 청록 드릴 본체
UV_BATT = [0, 12, 8, 16]     # 빨간 배터리 + CAUTION 스티커
UV_GRIP = [8, 12, 16, 16]    # 검은 고무 그립/브래킷


def make_models():
    tex = {"0": f"{NS}:item/edd_atlas", "particle": f"{NS}:item/edd_atlas"}

    # 고정판과 덮개는 닫힌 좌표를 공유
    kit = {"0": "m6s:item/edd_frame", "particle": "m6s:item/edd_frame"}
    frame, panel, dark = [0,0,8,8], [8,0,16,8], [0,8,4,12]
    rim, lens, bolt, board = [4,8,8,12], [8,8,12,12], [12,8,16,12], [0,12,8,16]
    base = [
        box([5.97,5.12,0], [10.25,10.88,.35], dark),
        box([5.87,5.02,.35], [10.35,10.98,1.43], frame),
        box([6.36,5.68,1.43], [9.92,10.32,1.52], board),
        box([7.02,6.99,1.52], [9.18,9.01,1.65], rim),
        box([7.27,7.24,1.65], [8.93,8.76,1.73], dark),
        box([7.68,7.58,1.73], [8.52,8.42,1.79], bolt),
        # 통로 쪽 렌즈와 보호턱
        box([5.62,6.03,.48], [5.87,9.97,1.76], dark),
        box([5.5,7.55,.83], [5.62,8.45,1.73], rim),
        box([5.44,7.68,.96], [5.5,8.32,1.60], lens),
    ]
    for y in (5.82,9.62):
        base.extend([box([5.45,y,.62], [5.96,y+.56,1.68], frame),
                     box([5.81,y-.12,1.52], [6.18,y+.68,2.32], dark)])
    cover = [
        box([6,4.92,1.94], [10.45,11.08,2.28], dark),
        box([6.35,5.35,2.28], [10.10,10.65,2.45], panel),
        box([6,4.92,2.28], [10.45,5.35,2.59], frame),
        box([6,10.65,2.28], [10.45,11.08,2.59], frame),
        box([6,5.35,2.28], [6.35,10.65,2.59], frame),
        box([10.10,5.35,2.28], [10.45,10.65,2.59], frame),
        box([10.35,7.48,1.12], [10.56,8.52,2.48], dark),
    ]
    for x in (6.19,10.26):
        for y in (5.14,10.86):
            cover.append(box([x-.098,y-.098,2.59], [x+.098,y+.098,2.62], bolt))
    for name, parts in (("proximity_mine_placed",base+cover), ("edd_folded",base), ("edd_flap",cover)):
        save_json(f"models/item/{name}.json", {"textures":kit, "elements":parts})

    # 3. 캅칸 전동 드릴 모델 (edd_drill.json: 2~3번 이미지 청록 본체 + 빨간 배터리 + CAUTION + 검은 척)
    drill_els = [
        # 드릴 비트 (앞쪽으로 돌출)
        box([7.65, 9.65, 1.0], [8.35, 10.35, 4.2], UV_STEEL),
        # 검은 드릴 척 (3단)
        box([7.0, 9.0, 4.2], [9.0, 11.0, 5.8], UV_STEEL),
        box([6.6, 8.6, 5.8], [9.4, 11.4, 7.0], UV_GRIP),
        # 청록색 모터 하우징 (메인 몸체)
        box([6.2, 8.3, 7.0], [9.8, 11.8, 13.0], UV_TEAL),
        # 상단 검은 기어 스위치
        box([7.1, 11.7, 8.2], [8.9, 12.2, 10.8], UV_GRIP),
        # 뒷면 검은 캡
        box([6.5, 8.6, 13.0], [9.5, 11.5, 13.8], UV_GRIP),
        # 손잡이 (청록 + 고무 그립, 약간 뒤로 기울어짐)
        box([6.9, 3.8, 9.2], [9.1, 8.5, 11.4], {
            "north": UV_GRIP, "south": UV_GRIP,
            "east": UV_TEAL, "west": UV_TEAL,
            "up": UV_TEAL, "down": UV_GRIP,
        }, {"origin": [8, 8.3, 10.3], "axis": "x", "angle": -22.5}),
        # 빨간 방아쇠
        box([7.5, 6.8, 8.3], [8.5, 8.1, 9.2], UV_BATT),
        # 하단 대형 빨간 배터리 팩 (노란 CAUTION 스티커 포함)
        box([5.6, 1.5, 8.0], [10.4, 4.4, 13.6], UV_BATT),
        # 배터리 상단 청록 테두리
        box([5.8, 4.2, 8.2], [10.2, 4.8, 13.4], UV_TEAL),
    ]
    save_json("models/item/edd_drill.json", {
        "textures": tex,
        "elements": drill_els,
        "gui_light": "front",
        "display": {
            "firstperson_righthand": {"rotation": [8, 8, -4], "translation": [0.5, 1.5, -1.0], "scale": [0.78, 0.78, 0.78]},
            "firstperson_lefthand": {"rotation": [8, -8, 4], "translation": [0.5, 1.5, -1.0], "scale": [0.78, 0.78, 0.78]},
            "thirdperson_righthand": {"rotation": [15, 0, 0], "translation": [0, 1.5, 1], "scale": [0.6, 0.6, 0.6]},
            "thirdperson_lefthand": {"rotation": [15, 0, 0], "translation": [0, 1.5, 1], "scale": [0.6, 0.6, 0.6]},
        },
    })

    # 아이템용으로 중심과 배율만 조정
    def centered(point):
        return [round(8+(v-c)*1.78,4) for v,c in zip(point,(8,8,1.31))]
    item_els = [box(centered(e["from"]), centered(e["to"]), e["faces"]["south"]["uv"]) for e in base+cover]
    save_json("models/item/proximity_mine.json", {
        "textures": kit,
        "elements": item_els,
        "overrides": [
            {"predicate": {f"{NS}:placing": 1}, "model": f"{NS}:item/edd_drill"},
        ],
        "gui_light": "front",
        "display": {
            "gui": {"rotation": [12, 25, -12], "translation": [0, 0, 0], "scale": [1.05, 1.05, 1.05]},
            "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.65, 0.65, 0.65]},
            "fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1.0, 1.0, 1.0]},
            "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 1.5, 0.5], "scale": [0.55, 0.55, 0.55]},
            "thirdperson_lefthand": {"rotation": [0, -90, 0], "translation": [0, 1.5, 0.5], "scale": [0.55, 0.55, 0.55]},
            "firstperson_righthand": {"rotation": [8, 18, -6], "translation": [1.0, 1.0, 0], "scale": [0.58, 0.58, 0.58]},
            "firstperson_lefthand": {"rotation": [8, -18, 6], "translation": [1.0, 1.0, 0], "scale": [0.58, 0.58, 0.58]},
        },
    })


def frame_material():
    # 분체도장, 섬유판, 금속 테두리와 광학창
    rng = random.Random(425)
    mat = Image.new("RGB", (128,128))
    def grain(x0,y0,w,h,color,noise):
        for y in range(h):
            for x in range(w):
                v=rng.randint(-noise,noise)
                mat.putpixel((x+x0,y+y0), tuple(c+v for c in color))
    grain(0,0,64,64,(49,47,44),5)
    grain(64,0,64,64,(108,98,80),9)
    for i,c in enumerate(((30,29,28),(78,76,70),(18,23,26),(62,60,54))):
        grain(32*i,64,32,32,c,4)
    grain(0,96,64,32,(40,50,38),5)
    d=ImageDraw.Draw(mat)
    for n in range(140):
        x,y=rng.randrange(66,124),rng.randrange(2,62)
        d.line((x,y,x+rng.randrange(1,4),y),rng.choice([(87,79,66),(127,115,96)]))
    for i,c in enumerate(((60,55,44),(81,73,59),(122,111,89))):
        d.rectangle((64+i,i,127-i,63-i),outline=c)
    for x in (70,121):
        for y in range(6,58,4):
            d.line((x,y,x,y+1),(79,72,60))
    d.ellipse((67,67,92,92),fill=(11,14,16),outline=(111,108,97),width=2)
    d.ellipse((73,73,86,86),fill=(70,120,137))
    d.ellipse((75,74,80,79),fill=(184,224,224))
    d.ellipse((98,66,125,93),fill=(99,95,86),outline=(38,36,34),width=3)
    d.line((105,87,118,73),(35,31,29),4)
    for x in (5,50):
        for y in range(100,124,5):
            d.rectangle((x,y,x+7,y+2),fill=(148,128,81))
    mat.save(os.path.join(A,"textures","item","edd_frame.png"))


def main():
    frame_material()
    atlas = make_atlas()
    atlas.save(os.path.join(A, "textures", "item", "edd_atlas.png"))
    make_models()
    prev = atlas.resize((256, 256), Image.NEAREST)
    prev.save(os.path.join(ROOT, "tools", "edd_atlas_preview.png"))
    print("edd assets generated ok")


if __name__ == "__main__":
    main()
