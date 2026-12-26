"""The reinforced wall and the reinforced hatch (2026-11-15): textures, block models, deploy ghosts and the blockstate.

One master shape each. Every model here is cut from the same element lists: the finished block's cells, and the
pieces DeployClient moves while it goes up (the wall's half-cell leaves, the hatch's beam and its six panels).

The wall: the user-approved vertical unit (geometry 417911083019, about 2.0 x 3.0 x 0.5): horizontal metal slats, a red
top beam, red horizontal braces, red side rails, small red clamps, gold anchor heads, a lock lever on a horizontal bar
on the room side; the anchors' red crosses on the far side. Laid out per cell (PART x SIDE) so that it tiles over any
panel the mod puts up (2 or 3 wide, any height), never the old square design stretched.

The hatch: the square unit (geometry 408369178876, usage unverified): a red beam across the middle with its slot and
lock lever, three slat panels to each side, bolts at the beam's ends. 1 x 1, 2 x 2 and 3 x 3 are the same unit at
three sizes (3 x 3 is this mod's own).

Textures come from the two wall diffuse textures and the hatch model as extracted (downsampled and cropped to 32 px a
block); the 1024 px originals are never shipped. They are only remade when the reference folder is there:
    py -3.13 tools/make_wallhatch_assets.py [reference folder]
Without it the textures in the tree are kept and only the models are written.
"""
import json, math, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
TX = os.path.join(A, "textures", "block")
NS = "m6s"
REF_DEFAULT = r"D:\.codex\2026-11-11\referenced-chatgpt-conversation-this-is-an\outputs\Claude_M6S_선택17종_통합본"
ALL = ("north", "south", "east", "west", "up", "down")
FRONT = ("north", "east", "west", "up", "down")
PARTS = ("bottom", "middle", "top")
SIDES = ("single", "left", "right", "inner", "left_pair")


def save_json(rel, data):
    path = os.path.join(A, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"), ensure_ascii=False)


def drop(kind, names):
    for n in names:
        p = os.path.join(A, *kind.split("/"), n)
        if os.path.exists(p):
            os.remove(p)


# ---------------------------------------------------------------- textures, from the extracted originals
def gltf_top(path, flip):
    """An orthographic picture of a glTF from above (flip: from below), with its own diffuse textures."""
    import numpy as np
    from PIL import Image
    g = json.load(open(path, encoding="utf-8"))
    base = os.path.dirname(path)
    bufs = [open(os.path.join(base, b["uri"]), "rb").read() for b in g["buffers"]]
    ct = {5120: "b", 5121: "B", 5122: "h", 5123: "H", 5125: "I", 5126: "f"}
    nc = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}

    def acc(i):
        a = g["accessors"][i]
        bv = g["bufferViews"][a["bufferView"]]
        n, dt = nc[a["type"]], np.dtype(ct[a["componentType"]])
        off = bv.get("byteOffset", 0) + a.get("byteOffset", 0)
        stride = bv.get("byteStride", 0) or dt.itemsize * n
        raw = np.frombuffer(bufs[bv["buffer"]], dtype=np.uint8, count=stride * (a["count"] - 1) + dt.itemsize * n, offset=off)
        arr = np.lib.stride_tricks.as_strided(raw, shape=(a["count"], dt.itemsize * n), strides=(stride, 1))
        return np.ascontiguousarray(arr).view(dt).reshape(a["count"], n)
    imgs = [Image.open(os.path.join(base, im["uri"])).convert("RGBA") for im in g["images"]]
    prims, lo, hi = [], None, None
    for m in g["meshes"]:
        for p in m["primitives"]:
            pos = acc(p["attributes"]["POSITION"]).astype(np.float64)
            uv = acc(p["attributes"]["TEXCOORD_0"]).astype(np.float64)
            idx = acc(p["indices"]).reshape(-1, 3)
            mat = g["materials"][p["material"]]
            tex = np.asarray(imgs[g["textures"][mat["pbrMetallicRoughness"]["baseColorTexture"]["index"]]["source"]]).astype(np.float64)
            P = np.stack([pos[:, 0], -pos[:, 2] if flip else pos[:, 2], -pos[:, 1] if flip else pos[:, 1]], 1)
            prims.append((P, uv, idx, tex, mat.get("alphaMode") == "MASK"))
            lo = P.min(0) if lo is None else np.minimum(lo, P.min(0))
            hi = P.max(0) if hi is None else np.maximum(hi, P.max(0))
    n = 768
    sx, sy = n / (hi[0] - lo[0]), n / (hi[1] - lo[1])
    col = np.zeros((n, n, 3))
    zb = np.full((n, n), -1e9)
    for P, uv, idx, tex, mask in prims:
        X, Y, Z = (P[:, 0] - lo[0]) * sx, n - (P[:, 1] - lo[1]) * sy, P[:, 2]
        th, tw = tex.shape[:2]
        for a, b, c in idx:
            x0, x1 = int(max(0, math.floor(min(X[a], X[b], X[c])))), int(min(n - 1, math.ceil(max(X[a], X[b], X[c]))))
            y0, y1 = int(max(0, math.floor(min(Y[a], Y[b], Y[c])))), int(min(n - 1, math.ceil(max(Y[a], Y[b], Y[c]))))
            den = (Y[b] - Y[c]) * (X[a] - X[c]) + (X[c] - X[b]) * (Y[a] - Y[c])
            if x1 < x0 or y1 < y0 or abs(den) < 1e-9:
                continue
            xs, ys = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
            w0 = ((Y[b] - Y[c]) * (xs - X[c]) + (X[c] - X[b]) * (ys - Y[c])) / den
            w1 = ((Y[c] - Y[a]) * (xs - X[c]) + (X[a] - X[c]) * (ys - Y[c])) / den
            w2 = 1 - w0 - w1
            z = w0 * Z[a] + w1 * Z[b] + w2 * Z[c]
            u = w0 * uv[a, 0] + w1 * uv[b, 0] + w2 * uv[c, 0]
            v = w0 * uv[a, 1] + w1 * uv[b, 1] + w2 * uv[c, 1]
            t = tex[np.clip(((v % 1) * th).astype(int), 0, th - 1), np.clip(((u % 1) * tw).astype(int), 0, tw - 1)]
            ok = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4) & (z > zb[y0:y1 + 1, x0:x1 + 1])
            if mask:
                ok &= t[..., 3] > 25
            col[y0:y1 + 1, x0:x1 + 1][ok] = t[ok][:, :3]
            zb[y0:y1 + 1, x0:x1 + 1][ok] = z[ok]
    return Image.fromarray(col.astype(np.uint8))


def make_textures(ref):
    import glob
    import numpy as np
    from PIL import Image, ImageDraw, ImageEnhance
    wall = glob.glob(os.path.join(ref, "02_*", "textures"))[0]
    hatch = glob.glob(os.path.join(ref, "03_*"))[0]
    slat = Image.open(os.path.join(wall, "405682669827.png")).convert("RGB")     # the slats and the red brace band
    atlas = Image.open(os.path.join(wall, "405682665264.png")).convert("RGB")    # the red fixings, the lock, the fasteners

    def small(im, size, sharp=1.0):
        out = im.resize(size, Image.BOX)
        if sharp != 1.0:
            out = ImageEnhance.Contrast(out).enhance(sharp)
        return out.convert("RGBA")

    # the slat sheet: two sections of seven slats and a red band (rows 0-445 / 445-508 and 508-960 / 960-1024 of the
    # original). One section is half a block here: 14 px of slats (2 px a slat: its lit lip, its face) and 2 px of band
    def slats(box):
        """seven slats in 14 rows; a slat's worn lip is a 6 px line of the original, lost in a plain average: the lit
        row takes the brightest tenth of its 32 rows instead"""
        src = np.asarray(slat.crop(box).resize((64, 448), Image.BOX)).astype(float).reshape(14, 32, 64, 3)
        mean, lit = src.mean(1), np.sort(src, 1)[:, -4:].mean(1)
        rows = [0.45 * mean[i] + 0.55 * lit[i] if i % 2 == 0 else 0.96 * mean[i] for i in range(14)]
        return Image.fromarray(np.clip(np.stack(rows), 0, 255).astype(np.uint8)).convert("RGBA")
    sa, sb = slats((0, 0, 1024, 445)), slats((0, 508, 1024, 960))
    band = small(slat.crop((0, 452, 1024, 494)), (64, 2))
    for name, x0 in (("l", 0), ("m", 16), ("r", 32)):
        bm = Image.new("RGBA", (32, 32))
        top = Image.new("RGBA", (32, 32))
        a, b, r = (im.crop((x0, 0, x0 + 32, im.height)) for im in (sa, sb, band))
        for y, im in ((0, a), (14, r), (16, b), (30, r)):      # braces at 8-9 and 0-1 px of the cell
            bm.paste(im, (0, y))
        # the top cell: the beam over its upper 3 px, slats down to the brace at its foot
        for y in range(0, 6, 2):
            top.paste(r, (0, y))
        top.paste(a.crop((0, 0, 32, 10)), (0, 6))
        top.paste(b, (0, 16))
        top.paste(r, (0, 30))
        bm.save(os.path.join(TX, f"reinforced_slats_bm_{name}.png"))
        top.save(os.path.join(TX, f"reinforced_slats_top_{name}.png"))
    edge = small(slat.crop((500, 0, 524, 445)), (1, 16), 1.2).resize((16, 16), Image.NEAREST)
    ImageEnhance.Brightness(edge.convert("RGB")).enhance(0.62).convert("RGBA").save(os.path.join(TX, "reinforced_edge.png"))
    # from the fixings' atlas: the red paint, the lock's olive housing, its yellow parts, the gold anchor head, a clamp
    small(atlas.crop((20, 630, 260, 810)), (16, 16), 1.15).save(os.path.join(TX, "reinforced_frame.png"))
    small(atlas.crop((545, 718, 705, 768)), (16, 16), 1.2).save(os.path.join(TX, "reinforced_housing.png"))
    small(atlas.crop((505, 646, 675, 668)), (16, 16), 1.1).save(os.path.join(TX, "reinforced_grip.png"))
    small(atlas.crop((953, 642, 1019, 706)), (16, 16), 1.2).save(os.path.join(TX, "reinforced_brass.png"))
    small(atlas.crop((300, 822, 515, 878)), (16, 16), 1.1).save(os.path.join(TX, "reinforced_chrome.png"))
    ImageEnhance.Brightness(small(atlas.crop((300, 822, 515, 878)), (16, 16)).convert("RGB")).enhance(1.25).convert("RGBA").save(
        os.path.join(TX, "reinforced_tip.png"))
    clamp = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    clamp.paste(small(atlas.crop((20, 630, 260, 810)), (16, 16), 1.15), (0, 0))
    clamp.paste(small(atlas.crop((752, 644, 944, 676)), (10, 4), 1.3), (0, 0))      # one bracket, its bolts at the ends
    clamp.save(os.path.join(TX, "reinforced_clamp.png"))

    # the hatch: the unit seen from above and from below, at 32 px a block for each size. The lock lever is taken out
    # of the picture (it is a part of its own, thrown at the lock): its arm lies over the south panels, which mirror
    # the north ones; its knob sits on the beam at the end of the slot
    top = gltf_top(glob.glob(os.path.join(hatch, "models", "*", "*.gltf"))[0], False)
    under = gltf_top(glob.glob(os.path.join(hatch, "models", "*", "*.gltf"))[0], True)
    n = top.width
    lever = top.crop((int(0.672 * n), int(0.585 * n), int(0.700 * n), int(0.835 * n))).rotate(90, expand=True)
    arm = (int(0.660 * n), int(0.572 * n), int(0.712 * n), int(0.850 * n))
    top.paste(top.transpose(Image.FLIP_TOP_BOTTOM).crop(arm), arm[:2])
    knob = (int(0.655 * n), int(0.455 * n), int(0.725 * n), int(0.545 * n))
    top.paste(top.transpose(Image.FLIP_LEFT_RIGHT).crop(knob), knob[:2])
    d = ImageDraw.Draw(top)
    d.rectangle([int(0.34 * n), int(0.489 * n), int(0.675 * n), int(0.508 * n)], fill=(22, 22, 24))     # the slot, whole
    for size in (1, 2, 3):
        small(top, (32 * size, 32 * size), 1.15).save(os.path.join(TX, f"reinforced_hatch_top_{size}.png"))
        small(under, (32 * size, 32 * size), 1.1).save(os.path.join(TX, f"reinforced_hatch_bottom_{size}.png"))
    lv = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    lv.paste(small(lever, (16, 2), 1.2).resize((16, 16), Image.NEAREST), (0, 0))
    lv.save(os.path.join(TX, "reinforced_hatch_lever.png"))
    small(top.crop((int(0.047 * n), int(0.432 * n), int(0.085 * n), int(0.470 * n))), (16, 16), 1.2).save(os.path.join(TX, "reinforced_hatch_bolt.png"))
    plate = Image.open(os.path.join(hatch, "textures", "0000005E11070591.png")).convert("RGB")
    ImageEnhance.Brightness(plate.resize((16, 16), Image.BOX)).enhance(0.8).convert("RGBA").save(os.path.join(TX, "reinforced_hatch_under.png"))


# ---------------------------------------------------------------- elements
def uvs(face, f, t):
    """a face's uv from its element's coordinates, moved by whole blocks into the sprite"""
    x0, y0, z0 = f
    x1, y1, z1 = t
    r = {"north": [16 - x1, 16 - y1, 16 - x0, 16 - y0], "south": [x0, 16 - y1, x1, 16 - y0],
         "east": [16 - z1, 16 - y1, 16 - z0, 16 - y0], "west": [z0, 16 - y1, z1, 16 - y0],
         "up": [x0, z0, x1, z1], "down": [x0, 16 - z1, x1, 16 - z0]}[face]
    out = []
    for a, b in ((r[0], r[2]), (r[1], r[3])):
        k = math.floor(min(a, b) / 16 + 1e-6)
        a, b = a - 16 * k, b - 16 * k
        out.append((max(0.0, min(16.0, a)), max(0.0, min(16.0, b))))
    return [round(out[0][0], 3), round(out[1][0], 3), round(out[0][1], 3), round(out[1][1], 3)]


def ebox(f, t, tex, faces=ALL, texmap=None, uv=None):
    """uv: {face: [u0, v0, u1, v1]} where the coordinates' own would not do"""
    fs = {}
    for k in faces:
        fs[k] = {"texture": (texmap or {}).get(k, tex), "uv": (uv or {}).get(k) or uvs(k, f, t)}
    return {"from": [round(v, 3) for v in f], "to": [round(v, 3) for v in t], "faces": fs}


def model(textures, els):
    return {"parent": "minecraft:block/block", "textures": textures, "elements": els}


# ---------------------------------------------------------------- the wall
WT = {"e": f"{NS}:block/reinforced_edge", "f": f"{NS}:block/reinforced_frame", "h": f"{NS}:block/reinforced_housing",
      "c": f"{NS}:block/reinforced_chrome", "r": f"{NS}:block/reinforced_brass", "g": f"{NS}:block/reinforced_grip",
      "t": f"{NS}:block/reinforced_tip", "k": f"{NS}:block/reinforced_clamp", "particle": f"{NS}:block/reinforced_frame"}
BEAM_Y = 13.0          # the top beam: 13-16 px of the top cell, 2.5 px proud of the slats
BEAM_OUT = 2.5
BRACE_OUT = 0.5
RAIL_OUT = 0.7
# the lock: its bar centred on the panel, on the brace half way up; the lever's pivot 2.4 px to the defender's right of
# the bar's middle, the lever 8.5 px long (DeployClient: LEVER_*)
RAM_Y = 8.5
LEVER_OFF, LEVER_LEN, LEVER_Z = -2.4, 8.5, -2.55
# clamps by half cell, as (distance from the panel's outer edge, y); an inner cell's as (x, y)
CLAMPS = {
    "top": {"lo": [(6.4, 5.6), (10.5, 3.2)], "hi": [(7.5, 9.0), (3.6, 11.9)]},
    "middle": {"lo": [(6.7, 6.2), (11.5, 6.2), (9.3, 3.3), (13.6, 3.3)], "hi": [(3.5, 14.4), (8.5, 14.4), (5.5, 11.4), (10.5, 11.4)]},
    "bottom": {"lo": [(7.5, 6.0), (3.8, 3.2)], "hi": [(5.4, 14.2), (10.6, 14.2), (4.0, 11.2), (8.4, 11.2)]},
}
INNER_CLAMPS = {
    "top": {"lo": [(5.0, 4.0), (11.0, 4.0)], "hi": [(4.5, 10.5), (11.5, 10.5)]},
    "middle": {"lo": [(5.5, 2.8), (10.5, 2.8)], "hi": [(3.5, 13.6), (12.5, 13.6)]},
    "bottom": {"lo": [(3.0, 4.6), (13.0, 4.6)], "hi": [(4.5, 11.8), (11.5, 11.8)]},
}
# the anchors (a gold head on the room side, a red cross on the far side): by the panel's edge rails, on the braces
# further in, and up the panel's middle
EDGE_ANCHOR = {"bottom": 8.5, "middle": 8.5, "top": 9.6}         # 3.2 px in from the panel's edge, at this height
PAIR_ANCHOR = {"middle": 0.5, "top": 0.5}                         # 8 px in, on the brace at the cell's foot
MID_ANCHOR = {"bottom": [12.5], "middle": [4.5, 12.5], "top": [5.0]}


def at(side, d):
    """x for a distance d from the panel's outer edge: the defender's left is +x"""
    return 16 - d if side in ("left", "left_pair") else d


def wall_half(part, side, half):
    """The red of one half cell (lo: 0-8 px, hi: 8-16 px): its brace, rails, beam and clamps."""
    y0, y1 = (0.0, 8.0) if half == "lo" else (8.0, 16.0)
    els = []
    if half == "lo" or part != "top":           # a brace along the foot of every half but under the beam
        els.append(ebox([0, y0, -BRACE_OUT], [16, y0 + 1, 0], "#f", FRONT))
    top = min(y1, BEAM_Y) if part == "top" else y1
    for edge in (("left", "left_pair", "single"), ("right", "single")):
        if side in edge:
            x = 15.2 if edge[0] == "left" else 1.6
            els.append(ebox([x - 0.8, y0, -RAIL_OUT], [x, top, 0], "#f", FRONT))
    if part == "top" and half == "hi":
        els.append(ebox([0, BEAM_Y, -BEAM_OUT], [16, 16, 0], "#f", FRONT))
    if side == "inner":
        spots = INNER_CLAMPS[part][half]
    elif side == "single":
        spots = [(8 + (2.5 if half == "lo" else -2.5), 4.5 if half == "lo" else 12.0)]
    else:
        spots = [(at(side, d), y) for d, y in CLAMPS[part][half]]
    for x, y in spots:
        els.append(ebox([x - 1.25, y - 0.5, -0.45], [x + 1.25, y + 0.5, 0], "#f", FRONT, texmap={"north": "#k"}, uv={"north": [0, 0, 10, 4]}))
    return els


def wall_anchors(part, side):
    spots = []
    if side in ("left", "left_pair", "right"):
        spots.append((at(side, 3.2), EDGE_ANCHOR[part]))
        if part in PAIR_ANCHOR:
            spots.append((at(side, 8.0), PAIR_ANCHOR[part]))
    if side in ("inner", "single"):
        spots += [(8.0, y) for y in MID_ANCHOR[part]]
    if side == "left_pair":                      # the middle of a panel of 2 is its seam
        spots += [(0.0, y) for y in MID_ANCHOR[part]]
    return spots


def heads(part, side):
    return [ebox([x - 0.65, y - 0.65, -1.0], [x + 0.65, y + 0.65, 0], "#r", FRONT, uv={"north": [0, 0, 16, 16]}) for x, y in wall_anchors(part, side)]


def crosses(part, side):
    """the anchors come out of the far side: a red cross each, its pin standing out of it"""
    els = []
    for x, y in wall_anchors(part, side):
        els += [ebox([x - 1.6, y - 0.35, 16], [x + 1.6, y + 0.35, 16.35], "#f", ("south", "east", "west", "up", "down")),
                ebox([x - 0.35, y - 1.6, 16], [x + 0.35, y + 1.6, 16.35], "#f", ("south", "east", "west", "up", "down")),
                ebox([x - 0.35, y - 0.35, 16.35], [x + 0.35, y + 0.35, 17.1], "#t", ("south", "east", "west", "up", "down"))]
    return els


def slat_tex(part, side):
    col = {"left": "l", "left_pair": "l", "single": "l", "inner": "m", "right": "r"}[side]
    return f"{NS}:block/reinforced_slats_{'top' if part == 'top' else 'bm'}_{col}"


def ram_bar(c, cy):
    """the lock's bar on its brace: olive housing between two red ends, the rod, the pivot's yellow boss"""
    px = c + LEVER_OFF
    return [ebox([c - 5.6, cy - 1, -2.2], [c + 5.6, cy + 1, -BRACE_OUT], "#h", FRONT),
            ebox([c - 7, cy - 1.2, -2.0], [c - 5.6, cy + 1.2, 0], "#f", FRONT), ebox([c + 5.6, cy - 1.2, -2.0], [c + 7, cy + 1.2, 0], "#f", FRONT),
            ebox([c + 0.5, cy - 0.3, -2.45], [c + 5.0, cy + 0.3, -2.2], "#c", FRONT),
            ebox([px - 0.8, cy - 0.8, -2.9], [px + 0.8, cy + 0.8, -2.2], "#g", FRONT)]


def lever(c, cy, up):
    """the lock lever on its pivot: stowed along the bar toward the defender's left, or thrown up (locked)"""
    px = c + LEVER_OFF
    if up:
        return [ebox([px - 0.35, cy, LEVER_Z - 0.35], [px + 0.35, cy + LEVER_LEN, LEVER_Z + 0.35], "#f"),
                ebox([px - 0.55, cy + LEVER_LEN - 2, LEVER_Z - 0.55], [px + 0.55, cy + LEVER_LEN, LEVER_Z + 0.55], "#g")]
    return [ebox([px, cy - 0.35, LEVER_Z - 0.35], [px + LEVER_LEN, cy + 0.35, LEVER_Z + 0.35], "#f"),
            ebox([px + LEVER_LEN - 2, cy - 0.55, LEVER_Z - 0.55], [px + LEVER_LEN, cy + 0.55, LEVER_Z + 0.55], "#g")]


def make_wall():
    for part in PARTS:
        for side in SIDES:
            tex = dict(WT, s=slat_tex(part, side))
            cube = {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {
                "north": {"texture": "#s", "cullface": "north"}, "south": {"texture": "#s", "cullface": "south"},
                **{k: {"texture": "#e", "cullface": k} for k in ("east", "west", "up", "down")}}}
            lo, hi = wall_half(part, side, "lo"), wall_half(part, side, "hi")
            save_json(f"models/block/reinforced_wall_{part}_{side}.json", model(tex, [cube] + lo + hi + heads(part, side) + crosses(part, side)))
            # the deploy's leaves: the same half cells without the wall behind them. The slats a hair in front of the
            # wood, as a sheet half a px thick (its back is inside the wood once the leaf is up against the wall)
            for half, els, y0 in (("lo", lo, 0.0), ("hi", hi, 8.0)):
                sheet = ebox([0, y0, -0.05], [16, y0 + 8, 0.5], "#s", ALL, texmap={k: "#e" for k in ("up", "down", "east", "west")})
                save_json(f"models/block/reinforced_ghost_leaf_{part}_{side}_{half}.json", model(tex, [sheet] + els))
            save_json(f"models/block/reinforced_ghost_heads_{part}_{side}.json", model(WT, heads(part, side) or [
                ebox([8, 8, -0.01], [8.01, 8.01, 0], "#f", ("north",))]))
            save_json(f"models/block/reinforced_ghost_crosses_{part}_{side}.json", model(WT, crosses(part, side) or [
                ebox([8, 8, 16], [8.01, 8.01, 16.01], "#f", ("south",))]))
    for where, c in (("mid", 8.0), ("seam", 0.0)):
        for row, cy in (("center", RAM_Y), ("edge", RAM_Y + 8)):
            save_json(f"models/block/reinforced_ram_{where}_{row}.json", model(WT, ram_bar(c, cy) + lever(c, cy, True)))
        save_json(f"models/block/reinforced_ghost_ram_{where}.json", model(WT, ram_bar(c, RAM_Y)))
        save_json(f"models/block/reinforced_ghost_lever_{where}.json", model(WT, lever(c, RAM_Y, False)))


# ---------------------------------------------------------------- the hatch
BEAM_HALF = 0.074          # of the unit's size: the beam's half width (the original's)
PANEL_T, BEAM_T = 0.5, 1.2   # px: a panel's thickness, the beam's height over the floor
KNOB_X, LEVER_ARM = 0.684, 0.335    # of the size: the knob along the beam, the lever's length
TOP_Y = 16.02
HATCH_SIZES = {1: (0, 0), 2: (0, 0), 3: (-16, -16)}     # where the ghost's own cell is in the unit (3 x 3: its centre cell)


def hatch_dims(size):
    n = 16.0 * size
    hb = BEAM_HALF * n
    return n, hb, (n / 2 - hb) / 3          # the unit's span, the beam's half width, a panel's width


def hatch_tex(size):
    return {"p": f"{NS}:block/reinforced_hatch_top_{size}", "k": f"{NS}:block/reinforced_hatch_bottom_{size}",
            "u": f"{NS}:block/reinforced_hatch_under", "f": f"{NS}:block/reinforced_frame", "e": f"{NS}:block/reinforced_edge",
            "l": f"{NS}:block/reinforced_hatch_lever", "b": f"{NS}:block/reinforced_hatch_bolt", "t": f"{NS}:block/reinforced_tip",
            "particle": f"{NS}:block/reinforced_frame"}


def hatch_parts(size):
    """The unit laid flat, in its own px (0 .. 16 * size, x east, z south): name -> boxes (x0, y0, z0, x1, y1, z1, side
    texture). Every top face shows its own place in the picture of the whole unit."""
    n, hb, w = hatch_dims(size)
    c = n / 2
    parts = {"beam": [(0, 0, c - hb, n, BEAM_T, c + hb, "#f")]}
    for j in range(3):
        parts[f"panel_n{j}"] = [(0, 0, c - hb - (j + 1) * w, n, PANEL_T, c - hb - j * w, "#e")]
        parts[f"panel_s{j}"] = [(0, 0, c + hb + j * w, n, PANEL_T, c + hb + (j + 1) * w, "#e")]
    bw = 0.02 * n
    parts["bolts"] = [(x - bw, BEAM_T, z - bw, x + bw, BEAM_T + 0.5, z + bw, "#b")
                      for x in (0.075 * n, 0.925 * n) for z in (c - 0.045 * n, c + 0.045 * n)]
    return parts


def hatch_lever(size, thrown):
    """the lock lever: its knob on the beam at the end of the slot, its arm over the slot (stowed) or square to the beam,
    out over the south panels (thrown: locked). (x0, y0, z0, x1, y1, z1)"""
    n, hb, w = hatch_dims(size)
    kx, c, arm, r, t = KNOB_X * n, n / 2, LEVER_ARM * n, 0.022 * n, 0.011 * n
    knob = (kx - r, BEAM_T, c - r, kx + r, BEAM_T + 0.7, c + r)
    if thrown:
        return [knob, (kx - t, BEAM_T + 0.1, c, kx + t, BEAM_T + 0.6, c + arm)]
    return [knob, (kx - arm, BEAM_T + 0.1, c - t, kx, BEAM_T + 0.6, c + t)]


def hatch_el(b, size, ox, oz, clip=None):
    """A box of the unit as an element of the cell at (ox, oz), cut to `clip` (the cell) when given."""
    x0, y0, z0, x1, y1, z1, side = b
    n = 16.0 * size
    if clip:
        x0, x1, z0, z1 = max(x0, clip[0]), min(x1, clip[2]), max(z0, clip[1]), min(z1, clip[3])
        if x1 - x0 < 1e-6 or z1 - z0 < 1e-6:
            return None
    up = [round(16 * x0 / n, 4), round(16 * z0 / n, 4), round(16 * x1 / n, 4), round(16 * z1 / n, 4)]
    f, t = [x0 - ox, TOP_Y + y0, z0 - oz], [x1 - ox, TOP_Y + y1, z1 - oz]
    e = ebox(f, t, side, ALL, texmap={"up": "#p", "down": "#u"}, uv={"up": up})
    if side == "#b":
        e["faces"]["up"] = {"texture": "#b", "uv": [0, 0, 16, 16]}
    return e


def lever_els(size, thrown, ox, oz):
    els = []
    for i, (x0, y0, z0, x1, y1, z1) in enumerate(hatch_lever(size, thrown)):
        long_x = (x1 - x0) > (z1 - z0)
        # the arm's picture runs along u: its length along x when stowed, along z when thrown (turned)
        up = {"texture": "#l", "uv": [0, 0, 16, 2]} if long_x or i == 0 else {"texture": "#l", "uv": [0, 0, 16, 2], "rotation": 90}
        e = ebox([x0 - ox, TOP_Y + y0, z0 - oz], [x1 - ox, TOP_Y + y1, z1 - oz], "#e")
        e["faces"]["up"] = up if i else {"texture": "#b", "uv": [0, 0, 16, 16]}
        els.append(e)
    return els


def tips(size, ox, oz):
    """the bolts' tips under the floor"""
    els = []
    for x0, _, z0, x1, _, z1, _ in hatch_parts(size)["bolts"]:
        x, z = (x0 + x1) / 2 - ox, (z0 + z1) / 2 - oz
        els += [ebox([x - 1.6, -0.35, z - 0.35], [x + 1.6, 0, z + 0.35], "#f", ("north", "south", "east", "west", "down")),
                ebox([x - 0.35, -0.35, z - 1.6], [x + 0.35, 0, z + 1.6], "#f", ("north", "south", "east", "west", "down")),
                ebox([x - 0.45, -1.1, z - 0.45], [x + 0.45, -0.35, z + 0.45], "#t", ("north", "south", "east", "west", "down"))]
    return els


QUADS = {"nw": (0, 0), "ne": (1, 0), "sw": (0, 1), "se": (1, 1)}
PARTS3 = {"nw": (0, 0), "n": (1, 0), "ne": (2, 0), "w": (0, 1), "c": (1, 1), "e": (2, 1), "sw": (0, 2), "s": (1, 2), "se": (2, 2)}


def make_hatch():
    for size in (1, 2, 3):
        tex = hatch_tex(size)
        parts = hatch_parts(size)
        n = 16.0 * size
        # the ghosts: every part whole, drawn from one cell of the unit
        gx, gz = (16, 16) if size == 3 else (0, 0)
        for name, boxes in parts.items():
            save_json(f"models/block/reinforced_ghost_hatch{size}_{name}.json", model(tex, [hatch_el(b, size, gx, gz) for b in boxes]))
        save_json(f"models/block/reinforced_ghost_hatch{size}_lever.json", model(tex, lever_els(size, False, gx, gz)))
        save_json(f"models/block/reinforced_ghost_hatch{size}_tips.json", model(tex, tips(size, gx, gz)))
        # the finished block: each cell's cut of the same parts on its cube
        cells = {1: {"": (0, 0)}, 2: QUADS, 3: PARTS3}[size]
        lv = hatch_lever(size, True)
        lcx, lcz = (lv[1][0] + lv[1][3]) / 2, (lv[1][2] + lv[1][5]) / 2
        for q, (col, row) in cells.items():
            ox, oz = 16.0 * col, 16.0 * row
            clip = (ox, oz, ox + 16, oz + 16)
            w = 16.0 / size
            cube = {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {
                "up": {"texture": "#p", "uv": [col * w, row * w, col * w + w, row * w + w], "cullface": "up"},
                "down": {"texture": "#k", "uv": [col * w, 16 - row * w - w, col * w + w, 16 - row * w], "cullface": "down"},
                **{k: {"texture": "#e", "cullface": k} for k in ("north", "south", "east", "west")}}}
            els = [cube]
            for name, boxes in parts.items():
                els += [e for e in (hatch_el(b, size, ox, oz, clip) for b in boxes) if e]
            if ox <= lcx < ox + 16 and oz <= lcz < oz + 16:      # the lever whole, on the cell its arm is over
                els += lever_els(size, True, ox, oz)
            els += [e for e in tips(size, ox, oz) if -2 < (e["from"][0] + e["to"][0]) / 2 <= 16 and 0 <= (e["from"][2] + e["to"][2]) / 2 < 16]
            name = "reinforced_floor" if size == 1 else f"reinforced_floor_{q}" if size == 2 else f"reinforced_floor3_{q}"
            save_json(f"models/block/{name}.json", model(tex, els))


def make_blockstate():
    parts = []
    for f, r in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        rot = {"y": r} if r else {}
        for part in PARTS:
            for side in SIDES:
                parts.append({"when": {"facing": f, "part": part, "side": side}, "apply": {"model": f"{NS}:block/reinforced_wall_{part}_{side}", **rot}})
        for row in ("center", "edge"):
            for where, sides in (("mid", "single|inner"), ("seam", "left_pair")):
                parts.append({"when": {"facing": f, "ram": row, "side": sides}, "apply": {"model": f"{NS}:block/reinforced_ram_{where}_{row}", **rot}})
    # floors: by quad and size (2 x 2 or 3 x 3); an edge's middle in a 2 x 2 can't be, it shows the single unit
    parts.append({"when": {"facing": "up", "quad": "single"}, "apply": {"model": f"{NS}:block/reinforced_floor"}})
    for q in QUADS:
        parts.append({"when": {"facing": "up", "quad": q, "size": "2"}, "apply": {"model": f"{NS}:block/reinforced_floor_{q}"}})
    parts.append({"when": {"facing": "up", "quad": "n|e|s|w|c", "size": "2"}, "apply": {"model": f"{NS}:block/reinforced_floor"}})
    for q in PARTS3:
        parts.append({"when": {"facing": "up", "quad": q, "size": "3"}, "apply": {"model": f"{NS}:block/reinforced_floor3_{q}"}})
    save_json("blockstates/reinforced_wall.json", {"multipart": parts})
    save_json("models/item/reinforced_wall.json", {"parent": f"{NS}:block/reinforced_wall_middle_single"})


def clean():
    """what the square design left behind"""
    block = os.path.join(A, "models", "block")
    keep = set()
    for part in PARTS:
        for side in SIDES:
            keep |= {f"reinforced_wall_{part}_{side}", f"reinforced_ghost_heads_{part}_{side}", f"reinforced_ghost_crosses_{part}_{side}",
                     f"reinforced_ghost_leaf_{part}_{side}_lo", f"reinforced_ghost_leaf_{part}_{side}_hi"}
    for where in ("mid", "seam"):
        keep |= {f"reinforced_ram_{where}_center", f"reinforced_ram_{where}_edge", f"reinforced_ghost_ram_{where}", f"reinforced_ghost_lever_{where}"}
    keep |= {"reinforced_floor"} | {f"reinforced_floor_{q}" for q in QUADS} | {f"reinforced_floor3_{q}" for q in PARTS3}
    for size in (1, 2, 3):
        keep |= {f"reinforced_ghost_hatch{size}_{k}" for k in list(hatch_parts(size)) + ["lever", "tips"]}
    for f in os.listdir(block):
        if f.startswith("reinforced_") and f[:-5] not in keep:
            os.remove(os.path.join(block, f))
    drop("textures/block", [f"reinforced_{k}.png" for k in (
        "slats_bottom", "slats_middle", "slats_top", "back_bottom", "back_middle", "back_top", "floor_top", "floor_back",
        "hatch_big", "hatch_big_back", "hatch_big3", "hatch_big3_back")])
    return sorted(keep)


def main(ref=None):
    ref = ref or os.environ.get("M6S_WALLHATCH_REF") or REF_DEFAULT
    if os.path.isdir(ref):
        make_textures(ref)
    else:
        print("no reference folder: the reinforced textures in the tree are kept")
    make_wall()
    make_hatch()
    make_blockstate()
    return clean()


if __name__ == "__main__":
    print(len(main(sys.argv[1] if len(sys.argv) > 1 else None)), "reinforced models")
