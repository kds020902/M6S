"""One-off: the breach charge and hard breach rebuilt from the user's reference pictures (R6 soft breach mat, Thermite's
exothermic charge): portrait pads 1 x 1.5 blocks with painted faces and raised details."""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
p = os.path.join(HERE, "make_siege_assets.py")
s = open(p, encoding="utf-8").read()

start = s.index("CHARGES = {")
end = s.index("for n, (tex, els, light) in CHARGES.items():")
NEW = r'''# 3x5 pixel letters for the little stencils (PRESS, TH3)
GLYPH = {"P": ["111", "101", "111", "100", "100"], "R": ["110", "101", "110", "101", "101"], "E": ["111", "100", "110", "100", "111"],
         "S": ["011", "100", "010", "001", "110"], "T": ["111", "010", "010", "010", "010"], "H": ["101", "101", "111", "101", "101"],
         "3": ["110", "001", "010", "001", "110"]}


def stencil(px, x, y, word, color):
    for i, ch in enumerate(word):
        for r, row in enumerate(GLYPH[ch]):
            for c, bit in enumerate(row):
                if bit == "1":
                    px[x + i * 4 + c, y + r] = color


def tex_breach_face(seed):
    """R6 soft breach (reference 2): khaki padded mat, tabs with mounting holes, two PRESS hand panels, a crossed
    circle between them, the shadow of the cord loop (the cord itself is raised geometry)."""
    rnd = random.Random(seed)
    W, H = 64, 96
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    khaki, edge = (148, 138, 106), (92, 84, 62)
    d.rounded_rectangle([2, 9, 61, 86], 5, fill=khaki + (255,), outline=edge + (255,))
    for x0 in (7, 39):                                     # tabs with mounting holes, top and bottom
        for y0, y1 in ((1, 12), (83, 94)):
            d.rounded_rectangle([x0, y0, x0 + 17, y1], 4, fill=khaki + (255,), outline=edge + (255,))
            cy = (y0 + y1) // 2
            d.ellipse([x0 + 5, cy - 4, x0 + 12, cy + 3], fill=(84, 78, 60, 255))
            d.ellipse([x0 + 7, cy - 2, x0 + 10, cy + 1], fill=(40, 38, 32, 255))
    px = im.load()
    for y in range(H):                                     # worn fabric
        for x in range(W):
            if px[x, y][3] and px[x, y][:3] == khaki:
                px[x, y] = noisy(khaki, 6, rnd)
    d.rounded_rectangle([7, 13, 56, 82], 6, outline=(118, 110, 84, 255), width=5)   # where the cord loop lies
    line = (204, 196, 166, 255)
    for top in (18, 54):                                   # PRESS panels with a hand print
        d.rectangle([16, top, 47, top + 26], outline=line)
        d.rectangle([28, top + 9, 35, top + 17], outline=line)            # palm
        for i, fx in enumerate((28, 30, 32, 34)):
            d.line([(fx, top + 9), (fx, top + 3 + (i % 2))], fill=line)   # fingers
        d.line([(27, top + 13), (25, top + 10)], fill=line)               # thumb
        stencil(px, 22, top + 19, "PRESS", line)
    d.line([(2, 48), (61, 48)], fill=edge + (255,))        # the fold between the panels
    d.ellipse([28, 44, 35, 51], outline=line)               # crossed circle
    d.line([(26, 48), (37, 48)], fill=line)
    for cx in (11, 52):
        d.polygon([(cx, 45), (cx + 3, 48), (cx, 51), (cx - 3, 48)], fill=(46, 44, 38, 255))
    return im


def tex_thermite_face(seed):
    """Thermite's exothermic charge (reference 1): a charcoal quilted pad in horizontal segments, a border of little
    blocks stamped TH3, chamfered corners, two straps crossing corner to corner."""
    rnd = random.Random(seed)
    W, H = 64, 96
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    ch = 7
    octagon = [(ch, 0), (W - 1 - ch, 0), (W - 1, ch), (W - 1, H - 1 - ch), (W - 1 - ch, H - 1), (ch, H - 1), (0, H - 1 - ch), (0, ch)]
    d.polygon(octagon, fill=(44, 46, 50, 255))
    px = im.load()
    for y in range(H):
        for x in range(W):
            if not px[x, y][3]:
                continue
            seg = (y - 6) % 9
            c = (44, 46, 50) if (x + y) % 2 else (40, 42, 46)   # carbon weave
            if seg == 0:
                c = (66, 68, 72)
            elif seg == 8:
                c = (26, 27, 30)
            px[x, y] = noisy(c, 2, rnd)
    for k in range(2):                                     # the straps, corner to corner
        a, b = ((9, 9), (54, 86)) if k == 0 else ((54, 9), (9, 86))
        for t in range(0, 200):
            fx = a[0] + (b[0] - a[0]) * t / 199
            fy = a[1] + (b[1] - a[1]) * t / 199
            for o in range(-2, 3):
                x, y = int(fx + o), int(fy)
                if 0 <= x < W and 0 <= y < H and px[x, y][3]:
                    px[x, y] = (58, 58, 62, 255) if (t // 4 + o) % 3 == 0 else (32, 32, 36, 255)
    # border: little blocks stamped TH3 inside the chamfer
    for y0, y1, horiz in ((1, 6, True), (H - 7, H - 2, True)):
        for x0 in range(ch + 1, W - ch - 9, 10):
            d.rectangle([x0, y0, x0 + 8, y1], fill=(70, 72, 78, 255), outline=(30, 31, 34, 255))
            stencil(px, x0 + 1, y0, "TH3", (150, 152, 158, 255))
    for x0, x1 in ((1, 6), (W - 7, W - 2)):
        for y0 in range(ch + 1, H - ch - 9, 10):
            d.rectangle([x0, y0, x1, y0 + 8], fill=(70, 72, 78, 255), outline=(30, 31, 34, 255))
    return im


def tex_cord(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (150, 150, 146) if (x + 2 * y) % 5 < 2 else (78, 78, 78)
            im.putpixel((x, y), noisy(c, 6, rnd))
    return im


tex_breach_face(81).save(os.path.join(A, "textures", "block", "breach_face.png"))
tex_thermite_face(82).save(os.path.join(A, "textures", "block", "thermite_face.png"))
tex_cord(83).save(os.path.join(A, "textures", "block", "det_cord.png"))
for n, col in (("tape_yellow", (222, 190, 92)), ("battery_pack", (196, 198, 204)), ("wire_blue", (40, 90, 200)),
               ("wire_yellow", (230, 200, 40)), ("breach_back", (110, 102, 78)), ("thermite_back", (30, 31, 34)),
               ("thermite_border", (70, 72, 78))):
    tex_fill(col, 84 + len(n), every=6, dark=0.12).save(os.path.join(A, "textures", "block", f"{n}.png"))


def box(f, t, tex, rot=None, front=None, back=None):
    """An element with explicit full-texture uvs on every face (they may sit outside the cell)."""
    faces = {k: {"texture": tex, "uv": [0, 0, 16, 16]} for k in ("north", "south", "east", "west", "up", "down")}
    if front:
        faces["south"]["texture"] = front
    if back:
        faces["north"]["texture"] = back
    e = {"from": f, "to": t, "faces": faces}
    if rot:
        e["rotation"] = rot
    return e


def pad(front, back, edge):
    """the portrait pad: 16 x 24 model units (1 x 1.5 blocks), front face painted, no side faces where tabs are cut"""
    return {"from": [0, -4, 7], "to": [16, 20, 8.2], "faces": {"south": {"texture": front, "uv": [0, 0, 16, 16]},
                                                               "north": {"texture": back, "uv": [0, 0, 16, 16]}}}


def corner(x, y, ang):
    return box([x - 0.6, y - 1.0, 8.2], [x + 0.6, y + 1.0, 9.4], "#c", {"origin": [x, y, 8.8], "axis": "z", "angle": ang})


CHARGES = {
    # R6 soft breach (reference 2): the mat, the braided cord loop taped down, loose cord ends and wires at the top,
    # the battery pack at the bottom
    "breach_charge": ({"f": f"{NS}:block/breach_face", "k": f"{NS}:block/breach_back", "c": f"{NS}:block/det_cord",
                       "t": f"{NS}:block/tape_yellow", "b": f"{NS}:block/battery_pack", "wb": f"{NS}:block/wire_blue",
                       "wy": f"{NS}:block/wire_yellow", "l": f"{NS}:block/charge_light"}, [
        pad("#f", "#k", "#k"),
        box([1.8, -0.6, 8.2], [3.0, 16.2, 9.4], "#c"), box([13.0, -0.6, 8.2], [14.2, 16.2, 9.4], "#c"),
        box([3.4, -2.2, 8.2], [12.6, -1.0, 9.4], "#c"),
        box([3.4, 16.6, 8.2], [6.6, 17.8, 9.4], "#c"), box([9.2, 16.6, 8.2], [12.6, 17.8, 9.4], "#c"),
        corner(2.8, -1.2, 45), corner(13.2, -1.2, -45), corner(2.8, 16.8, -45), corner(13.2, 16.8, 45),
        box([6.4, 15.0, 8.6], [7.6, 18.6, 9.6], "#c", {"origin": [7, 16.8, 9], "axis": "z", "angle": -22.5}),
        box([8.4, 14.6, 8.6], [9.6, 18.2, 9.6], "#c", {"origin": [9, 16.4, 9], "axis": "z", "angle": 22.5}),
        box([12.4, 13.0, 9.3], [14.8, 14.0, 9.7], "#t"), box([6.2, -2.6, 9.3], [7.2, -0.6, 9.7], "#t"),
        box([1.2, 7.4, 9.3], [3.6, 8.2, 9.6], "#t"), box([12.4, 3.4, 9.3], [14.8, 4.2, 9.6], "#t"),
        box([7.4, 17.8, 8.25], [7.7, 19.6, 8.6], "#wb"), box([8.0, 17.8, 8.25], [8.3, 19.4, 8.6], "#wy"),
        box([6.6, -3.7, 8.2], [9.4, -1.9, 9.0], "#b")],
        [box([8.5, -2.7, 9.0], [9.1, -2.2, 9.2], "#l")]),
    # Thermite's exothermic charge (reference 1): the quilted pad, the raised TH3 border, the detonator box in the
    # middle where the straps cross
    "hard_breach": ({"f": f"{NS}:block/thermite_face", "k": f"{NS}:block/thermite_back", "r": f"{NS}:block/thermite_border",
                     "d": f"{NS}:block/charge_box", "l": f"{NS}:block/thermite_light"}, [
        pad("#f", "#k", "#k"),
        box([1.8, 18.6, 8.2], [14.2, 19.6, 9.0], "#r"), box([1.8, -3.6, 8.2], [14.2, -2.6, 9.0], "#r"),
        box([0.4, -2.2, 8.2], [1.4, 18.2, 9.0], "#r"), box([14.6, -2.2, 8.2], [15.6, 18.2, 9.0], "#r"),
        box([6.4, 6.8, 8.2], [9.6, 9.2, 10.0], "#d"), box([7.4, 9.2, 8.6], [8.6, 10.2, 9.2], "#d")],
        [box([7.0, 8.0, 10.0], [8.0, 8.8, 10.25], "#l")]),
    # cluster charge: a squat canister that drills in, a control plate on its face
    "cluster_charge": ({"c": f"{NS}:block/cluster_body", "d": f"{NS}:block/charge_box", "l": f"{NS}:block/charge_light"}, [
        el([4, 4, 7], [12, 12, 10.5], "#c"), el([5, 5, 10.5], [11, 11, 11.5], "#d"),
        el([3, 7, 7.5], [4, 9, 9.5], "#c"), el([12, 7, 7.5], [13, 9, 9.5], "#c")],
        [el([7.5, 9.5, 11.5], [8.5, 10.4, 11.8], "#l")]),
}
'''
s = s[:start] + NEW + s[end:]
# smaller in hand: the pads are 1.5 blocks tall now
old = '''        "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 3, 1], "scale": [0.6, 0.6, 0.6]},
                    "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 3, 1], "scale": [0.6, 0.6, 0.6]},
                    "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.5, 0.5, 0.5]},
                    "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.5, 0.5, 0.5]}}})'''
assert s.count(old) == 1
s = s.replace(old, '''        "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 2, 1], "scale": [0.42, 0.42, 0.42]},
                    "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 2, 1], "scale": [0.42, 0.42, 0.42]},
                    "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.34, 0.34, 0.34]},
                    "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.34, 0.34, 0.34]}}})''')
open(p, "w", encoding="utf-8").write(s)
print("refs patched")
