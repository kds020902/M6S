P = 'E:/CurseForge/m6s-mod/tools/make_siege_assets.py'
s = open(P, encoding='utf-8').read()


def rep(a, b):
    global s
    n = s.count(a)
    assert n == 1, (n, a[:90])
    s = s.replace(a, b)


rep('''# R6's X, measured from the user's screenshots: not corner to corner but about square (1 : 1.1, a little taller than
# wide), centred on the panel, 70 % of the panel's width wide yet never over 45 % of its height tall
X_PX = 64          # the decal's pixels a block


def x_size(w, h):
    """the X's width and height in blocks on a w x h barricade"""
    xh = min(0.7 * w * 1.1, 0.45 * h)
    return xh / 1.1, xh


def tex_x(w, h, seed):
    """the X sprayed on a w x h barricade (X_PX a block, transparent round it): soft overspray, a few drips"""
    W, H = X_PX * w, X_PX * h''',
'''# R6's X, measured from the user's screenshots: not corner to corner but about square (1 : 1.1, a little taller than
# wide), centred on the panel, 70 % of the panel's width wide yet never over 45 % of its height tall. A window's
# panel runs on down over its skirt: SKIRT under the sill (the user: half a block, two boards' worth)
X_PX = 64          # the decal's pixels a block
SKIRT = 0.5


def x_size(w, ph):
    """the X's width and height in blocks on a panel w wide and ph tall"""
    xh = min(0.7 * w * 1.1, 0.45 * ph)
    return xh / 1.1, xh


def tex_x(w, ph, seed):
    """the X sprayed on a panel w x ph (X_PX a block, transparent round it): soft overspray, a few drips"""
    W, H = int(X_PX * w), int(X_PX * ph)''')
rep('''    xw, xh = (v * X_PX for v in x_size(w, h))''', '''    xw, xh = (v * X_PX for v in x_size(w, ph))''')
rep('''for w in (1, 2, 3):
    for h in (1, 2, 3):
        tex_x(w, h, 1510 + 3 * w + h).save(os.path.join(A, "textures", "block", f"barricade_x_{w}x{h}.png"))

# BarricadeBlock.PARTS, in its order: each size's cells row by row, then each size's window bottom row
BAR_PARTS = [(w, h, ix, iy, False) for w in (1, 2, 3) for h in (1, 2, 3) for iy in range(h) for ix in range(w)]
BAR_PARTS += [(w, h, ix, 0, True) for w in (1, 2, 3) for h in (1, 2, 3) for ix in range(w)]''',
'''for w in (1, 2, 3):
    for h in (1, 2, 3):      # a door's (the cells) and a window's (the cells and the skirt)
        tex_x(w, h, 1510 + 3 * w + h).save(os.path.join(A, "textures", "block", f"barricade_x_{w}x{h}.png"))
        tex_x(w, h + SKIRT, 1530 + 3 * w + h).save(os.path.join(A, "textures", "block", f"barricade_xw_{w}x{h}.png"))

# BarricadeBlock.PARTS, in its order: each size's cells row by row, a door's then a window's
BAR_PARTS = [(w, h, ix, iy, win) for win in (False, True) for w in (1, 2, 3) for h in (1, 2, 3) for iy in range(h) for ix in range(w)]
SKIRT_BOARDS = ((1, -3.75, -0.25), (2, -7.75, -4.25))    # (texture strip, y from, y to) under a window's bottom row''')
rep('''    # a window's bottom board with the skirt below it, hanging under the sill
    save_json(f"models/block/barricade_board0_low{sfx}.json", bar_model({"b": BOARD_TEX[holed]},
                                                                     [board_el(0), board_el(1, -3.75, -0.25)]))


def x_els(w, h, ix, iy, k):
    """board k's part of the X, on both faces just off the boards (the attackers' face mirrored to line up)"""
    u0, u1 = 16 * ix / w, 16 * (ix + 1) / w
    y0, y1 = 4 * k + 0.25, 4 * k + 3.75
    v = lambda y: 16 * (h - 1 - iy) / h + (16 - y) / h
    return [{"from": [0, y0, 0.35], "to": [16, y1, 0.35], "faces": {"north": {"uv": [u1, v(y1), u0, v(y0)], "texture": "#x"}}},
            {"from": [0, y0, 2.15], "to": [16, y1, 2.15], "faces": {"south": {"uv": [u0, v(y1), u1, v(y0)], "texture": "#x"}}}]


for w in (1, 2, 3):
    for h in (1, 2, 3):
        for iy in range(h):
            for ix in range(w):
                for k in range(4):
                    save_json(f"models/block/barricade_x_{w}{h}_{ix}{iy}_{k}.json",
                              bar_model({"x": f"{NS}:block/barricade_x_{w}x{h}"}, x_els(w, h, ix, iy, k)))''',
'''    # a window's bottom board with the skirt below it, two boards hanging under the sill (they go with board 0)
    save_json(f"models/block/barricade_board0_low{sfx}.json", bar_model({"b": BOARD_TEX[holed]},
                                                                     [board_el(0)] + [board_el(t, a, b) for t, a, b in SKIRT_BOARDS]))


def x_els(w, h, ix, iy, k, window):
    """board k's part of the X, on both faces just off the boards (the attackers' face mirrored to line up); a
    window's panel (its texture) runs from the skirt's bottom, and its bottom row's board 0 carries the skirt's part"""
    u0, u1 = 16 * ix / w, 16 * (ix + 1) / w
    base, ph = (-SKIRT, h + SKIRT) if window else (0, h)
    v = lambda y: 16 * (h - (iy + y / 16)) / ph              # y in the cell's pixels; the panel's top is v 0
    spans = [(4 * k + 0.25, 4 * k + 3.75)]
    if window and iy == 0 and k == 0:
        spans += [(a, b) for _, a, b in SKIRT_BOARDS]
    els = []
    for y0, y1 in spans:
        els.append({"from": [0, y0, 0.35], "to": [16, y1, 0.35], "faces": {"north": {"uv": [u1, v(y1), u0, v(y0)], "texture": "#x"}}})
        els.append({"from": [0, y0, 2.15], "to": [16, y1, 2.15], "faces": {"south": {"uv": [u0, v(y1), u1, v(y0)], "texture": "#x"}}})
    return els


def x_name(w, h, ix, iy, k, window):
    return f"barricade_{'xw' if window else 'x'}_{w}{h}_{ix}{iy}_{k}"


for window in (False, True):
    for w in (1, 2, 3):
        for h in (1, 2, 3):
            for iy in range(h):
                for ix in range(w):
                    for k in range(4):
                        save_json(f"models/block/{x_name(w, h, ix, iy, k, window)}.json",
                                  bar_model({"x": f"{NS}:block/barricade_{'xw' if window else 'x'}_{w}x{h}"}, x_els(w, h, ix, iy, k, window)))''')
rep('''def strap_els(w, h, iy, low, right):
    """a side's strap down this cell, about 10 % of the panel's width (R6): on the attackers' face over the panel's
    edge and out onto the frame beside the opening (nailed on), on the defenders' face over the boards; its buckles
    (scaled to it) where 0.3 and 0.7 of the barricade's height fall in this cell"""
    lo = -3.75 if low else 0''',
'''def strap_els(w, h, iy, window, right):
    """a side's strap down this cell, about 10 % of the panel's width (R6): on the attackers' face over the panel's
    edge and out onto the frame beside the opening (nailed on), on the defenders' face over the boards, and on down
    over a window's skirt; its buckles (scaled to it) where 0.3 and 0.7 of the panel's height fall in this cell"""
    lo = -SKIRT * 16 if window and iy == 0 else 0
    base, ph = (-SKIRT, h + SKIRT) if window else (0, h)''')
rep('''        yc = (frac * h - iy) * 16''', '''        yc = (base + frac * ph - iy) * 16''')
rep('''for old in os.listdir(os.path.join(A, "models", "block")):     # the straps before they took the width
    if old.startswith("barricade_strap_") and len(old.split("_")[3].split(".")[0]) == 2:
        os.remove(os.path.join(A, "models", "block", old))
for side in ("l", "r"):
    for w in (1, 2, 3):
        for h in (1, 2, 3):
            for iy in range(h):
                for low in ((False, True) if iy == 0 else (False,)):
                    save_json(f"models/block/barricade_strap_{side}_{w}{h}{iy}{'_low' if low else ''}.json",
                              bar_model({"s": f"{NS}:block/barricade_strap", "m": f"{NS}:block/barricade_metal"},
                                        strap_els(w, h, iy, low, side == "r")))''',
'''for old in os.listdir(os.path.join(A, "models", "block")):     # straps of earlier layouts
    if old.startswith("barricade_strap_"):
        os.remove(os.path.join(A, "models", "block", old))
for side in ("l", "r"):
    for window in (False, True):
        for w in (1, 2, 3):
            for h in (1, 2, 3):
                for iy in range(h):
                    save_json(f"models/block/barricade_strap_{side}_{w}{h}{iy}{'_w' if window else ''}.json",
                              bar_model({"s": f"{NS}:block/barricade_strap", "m": f"{NS}:block/barricade_metal"},
                                        strap_els(w, h, iy, window, side == "r")))''')
rep('''            if k == 0:
                multipart.append({"when": {**when, "part": bar_parts(lambda w, h, ix, iy, low: not low)},
                                  "apply": {"model": f"{NS}:block/barricade_board0{sfx}", **r}})
                multipart.append({"when": {**when, "part": bar_parts(lambda w, h, ix, iy, low: low)},
                                  "apply": {"model": f"{NS}:block/barricade_board0_low{sfx}", **r}})''',
'''            if k == 0:
                multipart.append({"when": {**when, "part": bar_parts(lambda w, h, ix, iy, win: not (win and iy == 0))},
                                  "apply": {"model": f"{NS}:block/barricade_board0{sfx}", **r}})
                multipart.append({"when": {**when, "part": bar_parts(lambda w, h, ix, iy, win: win and iy == 0)},
                                  "apply": {"model": f"{NS}:block/barricade_board0_low{sfx}", **r}})''')
rep('''    for w in (1, 2, 3):
        for h in (1, 2, 3):
            for iy in range(h):
                for ix in range(w):
                    parts = bar_parts(lambda pw, ph, pix, piy, low: (pw, ph, pix, piy) == (w, h, ix, iy))
                    for k in range(4):
                        multipart.append({"when": {"facing": facing, "part": parts, f"b{k}": "true"},
                                          "apply": {"model": f"{NS}:block/barricade_x_{w}{h}_{ix}{iy}_{k}", **r}})
    for side in ("l", "r"):
        for w in (1, 2, 3):
            for h in (1, 2, 3):
                for iy in range(h):
                    for low in ((False, True) if iy == 0 else (False,)):
                        parts = bar_parts(lambda pw, ph, pix, piy, plow: (pw, ph, piy, plow) == (w, h, iy, low)
                                          and pix == (0 if side == "l" else pw - 1))
                        multipart.append({"when": {"facing": facing, "part": parts},
                                          "apply": {"model": f"{NS}:block/barricade_strap_{side}_{w}{h}{iy}{'_low' if low else ''}", **r}})''',
'''    for i, (w, h, ix, iy, window) in enumerate(BAR_PARTS):
        for k in range(4):
            multipart.append({"when": {"facing": facing, "part": str(i), f"b{k}": "true"},
                              "apply": {"model": f"{NS}:block/{x_name(w, h, ix, iy, k, window)}", **r}})
    for side in ("l", "r"):
        for window in (False, True):
            for w in (1, 2, 3):
                for h in (1, 2, 3):
                    for iy in range(h):
                        parts = bar_parts(lambda pw, ph, pix, piy, pwin: (pw, ph, piy, pwin) == (w, h, iy, window)
                                          and pix == (0 if side == "l" else pw - 1))
                        multipart.append({"when": {"facing": facing, "part": parts},
                                          "apply": {"model": f"{NS}:block/barricade_strap_{side}_{w}{h}{iy}{'_w' if window else ''}", **r}})''')
rep('''    [board_el(k) for k in range(4)] + [e for k in range(4) for e in x_els(1, 1, 0, 0, k)]''',
    '''    [board_el(k) for k in range(4)] + [e for k in range(4) for e in x_els(1, 1, 0, 0, k, False)]''')
open(P, 'w', encoding='utf-8', newline='\n').write(s)
print('ok')
