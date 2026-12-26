"""Preview of the R6 barricade as the generator draws it (make_siege_assets.py), seen from the defenders' side:
the house's 3-tall doors (2 and 4 wide, the gap at the floor), windows (2 x 2 and 4 x 2, the panel running on
half a block under the sill), a shot-up door (holes, boards gone) and a torn-down one (only the straps).
Flat, 64 px a block.
Usage: barricade_preview.py  ->  tools/barricade_preview.png
"""
import os

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEX = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s", "textures", "block")
S = 64          # px a block
P = S / 16      # px a model pixel


def tex(name):
    return Image.open(os.path.join(TEX, name + ".png")).convert("RGBA")


BOARD, HOLED, STRAP, METAL = tex("barricade_board"), tex("barricade_board_holed"), tex("barricade_strap"), tex("barricade_metal")


def paste(im, src, box, at):
    """src's box (model px) stretched onto im at `at` = (x0, y0, x1, y1) in image px"""
    part = src.crop(box)
    w, h = max(1, round(at[2] - at[0])), max(1, round(at[3] - at[1]))
    part = part.resize((w, h), Image.NEAREST)
    im.alpha_composite(part, (round(at[0]), round(at[1])))


def barricade(w, h, window=False, boards=None, holed=()):
    """boards: {(ix, iy): mask} (default all four; a door's bottom row without its lowest)"""
    pad = S
    im = Image.new("RGBA", (w * S + 2 * pad, h * S + 2 * pad), (58, 58, 62, 255))
    d = ImageDraw.Draw(im)
    top = pad
    d.rectangle([pad, top, pad + w * S - 1, top + h * S - 1], fill=(26, 28, 32, 255))      # the opening behind
    floor = top + h * S
    if window:
        d.rectangle([0, floor, im.width, im.height], fill=(94, 84, 70, 255))                # the wall under the sill (far side)
    else:
        d.rectangle([0, floor, im.width, im.height], fill=(120, 96, 64, 255))               # the floor
    xtex = tex(f"barricade_{'xw' if window else 'x'}_{w}x{h}")
    ph = h + 0.5 if window else h                      # the panel the X is centred on (a window's runs over the skirt)
    v = lambda iy, y: (h - (iy + y / 16)) / ph * xtex.height
    for iy in range(h):
        for ix in range(w):
            mask = (boards or {}).get((ix, iy), 15 if window or iy > 0 else 14)
            x0, ycell = pad + ix * S, top + (h - 1 - iy) * S
            for k in range(4):
                if not mask & (1 << k):
                    continue
                b = HOLED if (ix, iy) in holed else BOARD
                spans = [(4 * k, 4 * k + 4, k)]
                if k == 0 and window and iy == 0:      # 창문 하단 스커트 판자(빈틈 없이 밀착)
                    spans += [(-4, 0, 1), (-8, -4, 2)]
                u0, u1 = ix / w * xtex.width, (ix + 1) / w * xtex.width
                for y0, y1, strip in spans:
                    at = (x0, ycell + (16 - y1) * P, x0 + S, ycell + (16 - y0) * P)
                    paste(im, b, (0, (3-strip)*b.height//4, b.width, (4-strip)*b.height//4), at)
                    paste(im, xtex, (round(u0), round(v(iy, y1)), round(u1), round(v(iy, y0))), at)
    # 모델과 같은 양면 띠에서 정면만 그림
    from barricade_trim import strap_els
    for right in (False, True):
        x0 = pad + (w-1)*S if right else pad
        for iy in range(h):
            for el in strap_els(w,h,iy,window,right):
                a,b,z = el["from"]
                c,e,_ = el["to"]
                if z < 2:
                    continue
                f = el["faces"]["south"]
                img = STRAP if f["texture"] == "#s" else METAL
                uv = tuple(round(v*img.width/16) for v in f["uv"])
                paste(im,img,uv,(x0+a*P,floor-iy*S-e*P,x0+c*P,floor-iy*S-b*P))
    return im


shots = [barricade(2, 3), barricade(4, 3), barricade(2, 2, window=True), barricade(4, 2, window=True),
         barricade(2, 3, boards={(0, 0): 0b1000, (1, 0): 0b1000, (0, 1): 0b1001, (1, 1): 0b1100}, holed={(0, 1), (0, 2), (1, 2)}),
         barricade(2, 3, boards={(ix, iy): 0 for ix in range(2) for iy in range(3)})]
W = sum(s.width for s in shots) + 8 * (len(shots) + 1)
H = max(s.height for s in shots) + 16
out = Image.new("RGBA", (W, H), (32, 32, 36, 255))
x = 8
for s in shots:
    out.alpha_composite(s, (x, H - 8 - s.height))
    x += s.width + 8
out.save(os.path.join(ROOT, "tools", "barricade_preview.png"))
print("ok", out.size)
