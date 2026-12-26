"""Side-by-side preview of the solid (plain) and breakable (pinstriped) walls from the generated textures: each a
3 wide x 3 high wall at 16 px a block, scaled up without smoothing, with a doorway-height human mark for scale.
Usage: wall_kinds_preview.py [out.png]"""
import os
import sys

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEX = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s", "textures", "block")
OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "tools", "wall_kinds_preview.png")
S = 6          # screen px per texture px
W, H = 3, 3    # blocks

PANELS = [
    ("drywall_white_solid", "흰 석고벽 · 안 부서짐 (|)", "drywall_white_solid"),
    ("drywall_white_0", "흰 석고벽 · 돌파/보강 가능 (Y)", "drywall_white"),
    ("drywall_white_2", "흰 · 돌파 가능, 금 2단계", "drywall_white"),
    ("drywall_cream_solid", "크림 석고벽 · 안 부서짐 (|)", "drywall_cream_solid"),
    ("drywall_cream_0", "크림 석고벽 · 돌파/보강 가능 (Y)", "drywall_cream"),
    ("drywall_cream_3", "크림 · 돌파 가능, 금 3단계", "drywall_cream"),
]


def wall(tex):
    t = Image.open(os.path.join(TEX, tex + ".png")).convert("RGB")
    im = Image.new("RGB", (16 * W, 16 * H))
    for i in range(W):
        for j in range(H):
            im.paste(t, (16 * i, 16 * j))
    return im.resize((16 * W * S, 16 * H * S), Image.NEAREST)


def font(size):
    for f in ("malgun.ttf", "C:/Windows/Fonts/malgun.ttf"):
        try:
            from PIL import ImageFont
            return ImageFont.truetype(f, size)
        except OSError:
            continue
    return None


pw, ph = 16 * W * S, 16 * H * S
pad, top = 24, 40
sheet = Image.new("RGB", (3 * pw + 4 * pad, 2 * (ph + top) + 3 * pad + 30), (36, 38, 42))
d = ImageDraw.Draw(sheet)
f = font(20)
d.text((pad, 8), "M6S 벽 구분: 왼쪽 = 안 부서지는 벽(민무늬) · 가운데/오른쪽 = 돌파·보강 가능한 벽(세로 줄무늬)", fill=(235, 235, 235), font=f)
for k, (tex, label, _) in enumerate(PANELS):
    col, row = k % 3, k // 3
    x = pad + col * (pw + pad)
    y = 30 + pad + row * (ph + top + pad)
    d.text((x, y), label, fill=(235, 235, 235), font=f)
    sheet.paste(wall(tex), (x, y + top - 6))
    d.rectangle([x - 1, y + top - 7, x + pw, y + top - 6 + ph], outline=(90, 92, 96))
sheet.save(OUT)
print("saved", OUT, sheet.size)
