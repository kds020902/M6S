"""The five gadgets reworked on 2026-11-16 (look and motion only): Sledge's hammer, Smoke's gas grenade, Fuze's cluster
charge, Mute's jammer and (until it became its original mesh the same day: tools/make_mesh_assets.py) the deployable
shield, of which only the kit's item model is still written here. Textures, models, the gas grenade's bedrock model and
the rig's numbers.

One element list per part. The finished things (the shield's block cells, the items in the hand) are cut from the same
lists as the pieces the client moves (client/SetClient, GadgetRenderer), so nothing changes shape when a hand model
becomes a thing in the world. The rig (pivots, offsets) goes to client/G5Rig.java, written here, so the code and the
previews (tools/gadgets5_preview.py) read the same numbers.

Three have reference meshes (05_5종_가젯_개정자료): proportions and part breakdown are read from them, and a few faces
are baked from the mesh with its own diffuse texture, seen straight on and downsampled to Minecraft resolution (the
jammer's deck at 16, the cluster's disc at 32). The originals are never shipped and
no mesh is embedded. The hammer and the gas grenade have no mesh: designed here.
Baked textures are only remade when the reference folder is there:
    py -3.13 tools/make_gadgets5_assets.py [reference folder]
Without it the textures in the tree are kept and everything else is written.
"""
import json, math, os, random, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
TX = os.path.join(A, "textures", "block")
JAVA = os.path.join(ROOT, "src", "main", "java", "com", "portvalkyrie", "m6s", "client", "G5Rig.java")
NS = "m6s"
REF_DEFAULT = r"D:\.codex\2026-11-11\referenced-chatgpt-conversation-this-is-an\outputs\Claude_M6S_선택17종_통합본\05_5종_가젯_개정자료"
ALL = ("north", "south", "east", "west", "up", "down")


def save_json(rel, data):
    path = os.path.join(A, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"), ensure_ascii=False)


def drop(rel):
    p = os.path.join(A, *rel.split("/"))
    if os.path.exists(p):
        os.remove(p)


# ---------------------------------------------------------------- textures
def flat(name, rgb, var=6, size=16, paint=None):
    """a small plain texture: the colour with a little grain, then `paint(px, size)` for its detail"""
    from PIL import Image
    rnd = random.Random(name)
    im = Image.new("RGBA", (size, size))
    px = im.load()
    for y in range(size):
        for x in range(size):
            d = rnd.randint(-var, var)
            px[x, y] = tuple(max(0, min(255, c + d)) for c in rgb) + (255,)
    if paint:
        paint(px, size)
    im.save(os.path.join(TX, name + ".png"))


def shade(px, x, y, k):
    r, g, b, a = px[x, y]
    px[x, y] = (max(0, min(255, int(r * k))), max(0, min(255, int(g * k))), max(0, min(255, int(b * k))), a)


def ribs(step, k):
    def paint(px, n):
        for y in range(n):
            if y % step == 0:
                for x in range(n):
                    shade(px, x, y, k)
    return paint


def edges(k):
    def paint(px, n):
        for i in range(n):
            for x, y in ((i, 0), (i, n - 1), (0, i), (n - 1, i)):
                shade(px, x, y, k)
    return paint


def plain_textures():
    # the hammer (no mesh: the mod's own colours kept, a black composite shaft, a worn steel head)
    flat("g5_sledge_head", (58, 60, 64), 5, paint=edges(1.35))
    flat("g5_sledge_face", (150, 152, 156), 10, paint=edges(0.7))
    flat("g5_sledge_shaft", (28, 28, 30), 3)
    flat("g5_sledge_grip", (40, 40, 42), 3, paint=ribs(2, 0.6))
    flat("g5_sledge_band", (214, 170, 40), 6)
    # the gas canister where it landed (the same colours as the thrown one's texture below)
    flat("g5_gas_body", GAS_YELLOW, 6, paint=gas_band)
    flat("g5_gas_black", (26, 26, 28), 3)
    flat("g5_gas_metal", (120, 124, 128), 6, paint=ribs(4, 0.8))
    flat("g5_gas_led", (255, 60, 40), 0)
    # the cluster charge: the mesh's olive disc, black mounts, bare steel drum with its red band
    flat("g5_cluster_olive", (102, 102, 69), 6, paint=edges(0.75))
    flat("g5_cluster_black", (38, 39, 38), 4)
    flat("g5_cluster_steel", (190, 190, 190), 8, paint=ribs(4, 0.86))
    flat("g5_cluster_red", (112, 34, 30), 5)
    flat("g5_cluster_led", (255, 48, 32), 0)
    # the jammer: black frame and handles, light fins and feet, brass antenna sockets, dark antennas
    flat("g5_jammer_black", (36, 36, 37), 4)
    flat("g5_jammer_fin", (224, 224, 222), 4, paint=ribs(2, 0.55))
    flat("g5_jammer_foot", (228, 228, 226), 4)
    flat("g5_jammer_gold", (200, 184, 150), 6)
    flat("g5_jammer_antenna", (30, 30, 31), 3)
    flat("g5_jammer_screen_off", (14, 16, 18), 2, paint=edges(2.4))


GAS_YELLOW = (214, 178, 42)


def gas_band(px, n):
    for y in range(n):
        for x in range(n):
            if 5 <= y <= 6 or 11 <= y <= 12:
                px[x, y] = (24, 24, 26, 255)
            elif 7 <= y <= 10 and (x + y) % 4 < 2:
                px[x, y] = (30, 30, 30, 255)


# ---------------------------------------------------------------- textures baked from the reference meshes
def load_obj(path):
    import numpy as np
    v, vt, f, ft = [], [], [], []
    for line in open(path, encoding="utf-8", errors="ignore"):
        if line.startswith("v "):
            v.append([float(x) for x in line.split()[1:4]])
        elif line.startswith("vt "):
            vt.append([float(x) for x in line.split()[1:3]])
        elif line.startswith("f "):
            t = [x.split("/") for x in line.split()[1:]]
            for i in range(1, len(t) - 1):
                f.append([int(t[0][0]) - 1, int(t[i][0]) - 1, int(t[i + 1][0]) - 1])
                ft.append([int(t[0][1]) - 1, int(t[i][1]) - 1, int(t[i + 1][1]) - 1])
    return np.array(v), np.array(vt), np.array(f), np.array(ft)


def bake(ref, gadget, uid, tex, ax, ay, ad, sign, xr, yr, out, size, keep=None):
    """The mesh seen straight along axis `ad` (sign: from which side), a..b of axes ax (right) and ay (up), coloured by
    its diffuse texture (a triangle's colour at the middle of its UVs), downsampled to size x size."""
    import numpy as np
    from PIL import Image
    v, vt, f, ft = load_obj(os.path.join(ref, "models", gadget, uid, uid + "_raw.obj"))
    T = np.array(Image.open(os.path.join(ref, "textures", tex + ".png")).convert("RGB").resize((256, 256)))
    uvc = vt[ft].mean(1)
    cols = T[np.clip((1 - uvc[:, 1] % 1) * 256, 0, 255).astype(int), np.clip((uvc[:, 0] % 1) * 256, 0, 255).astype(int)]
    R = 256
    img = np.zeros((R, R, 3), np.float32)
    hit = np.zeros((R, R), bool)
    zb = np.full((R, R), -1e9)
    tri = v[f]
    if keep is not None:
        m = keep(tri.mean(1))
        tri, cols = tri[m], cols[m]
    n = np.cross(tri[:, 1] - tri[:, 0], tri[:, 2] - tri[:, 0])
    n = n / (np.linalg.norm(n, axis=1) + 1e-12)[:, None]
    for t, nn, c in zip(tri, n, cols):
        xs = (t[:, ax] - xr[0]) / (xr[1] - xr[0]) * R
        ys = R - (t[:, ay] - yr[0]) / (yr[1] - yr[0]) * R
        zs = t[:, ad] * sign
        x0, x1 = int(max(0, xs.min())), int(min(R - 1, xs.max())) + 1
        y0, y1 = int(max(0, ys.min())), int(min(R - 1, ys.max())) + 1
        if x1 <= x0 or y1 <= y0:
            continue
        gx, gy = np.meshgrid(np.arange(x0, x1) + .5, np.arange(y0, y1) + .5)
        d = (ys[1] - ys[2]) * (xs[0] - xs[2]) + (xs[2] - xs[1]) * (ys[0] - ys[2])
        if abs(d) < 1e-9:
            continue
        a = ((ys[1] - ys[2]) * (gx - xs[2]) + (xs[2] - xs[1]) * (gy - ys[2])) / d
        b = ((ys[2] - ys[0]) * (gx - xs[2]) + (xs[0] - xs[2]) * (gy - ys[2])) / d
        cc = 1 - a - b
        m = (a >= -0.01) & (b >= -0.01) & (cc >= -0.01)
        z = a * zs[0] + b * zs[1] + cc * zs[2]
        sub = zb[y0:y1, x0:x1]
        m &= z > sub
        sub[m] = z[m]
        img[y0:y1, x0:x1][m] = np.array(c, np.float32) * (0.7 + 0.3 * abs(nn[ad]))
        hit[y0:y1, x0:x1][m] = True
    if hit.any():
        img[~hit] = img[hit].mean(0)
    im = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).resize((size, size), Image.BOX)
    im.convert("RGBA").save(os.path.join(TX, out + ".png"))
    return im


def baked_textures(ref):
    from PIL import Image
    # the jammer's deck from above, turned to the model (x = -X, z = +Y: the antennas' edge away from who set it down)
    im = bake(ref, "재머", "22439849305", "368014230500", 0, 1, 2, 1, (-0.165, 0.165), (-0.118, 0.118), "g5_jammer_top", 16,
              keep=lambda c: c[:, 2] < 0.125)                 # without the antennas
    im.rotate(180).convert("RGBA").save(os.path.join(TX, "g5_jammer_top.png"))
    # its screen: the mesh's own waveform picture, 16 px
    wave = Image.open(os.path.join(ref, "textures", "14393238808.png")).convert("RGB").resize((16, 16), Image.BOX)
    px = wave.load()
    for y in range(16):
        for x in range(16):
            r, g, b = px[x, y]
            k = min(255, int(max(r, g, b) * 2.2))
            px[x, y] = (int(k * 0.35), int(k * 0.85), k) if k > 24 else (10, 16, 24)
    wave.convert("RGBA").save(os.path.join(TX, "g5_jammer_screen_on.png"))
    # the cluster's disc as the installer sees it (Siege +Z out of the wall)
    bake(ref, "집속탄", "22439849172", "14393160537", 0, 1, 2, 1, (-0.105, 0.105), (-0.105, 0.105), "g5_cluster_face", 32,
         keep=lambda c: c[:, 2] < 0.075)                      # the disc and its mounts, not the drum over them


# ---------------------------------------------------------------- elements
def _uv(a0, a1, b0, b1):
    """a face a0..a1 across and b0..b1 down (px): its piece of a 16 px texture laid over the model's own grid"""
    w, h = min(16, a1 - a0), min(16, b1 - b0)
    u = a0 % 16
    v = b0 % 16
    if u + w > 16:
        u = 16 - w
    if v + h > 16:
        v = 16 - h
    return [round(u, 3), round(v, 3), round(u + w, 3), round(v + h, 3)]


def box(x0, y0, z0, x1, y1, z1, t, **over):
    """An element textured `t` all round (faces laid on the model's grid); over: face=texture or face=(texture, uv)"""
    faces = {
        "north": _uv(16 - x1, 16 - x0, 32 - y1, 32 - y0), "south": _uv(x0, x1, 32 - y1, 32 - y0),
        "east": _uv(16 - z1, 16 - z0, 32 - y1, 32 - y0), "west": _uv(z0, z1, 32 - y1, 32 - y0),
        "up": _uv(x0, x1, z0, z1), "down": _uv(x0, x1, 16 - z1, 16 - z0)}
    e = {"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": {}}
    for k in ALL:
        o = over.get(k, t)
        e["faces"][k] = {"texture": "#" + o[0], "uv": [round(c, 3) for c in o[1]]} if isinstance(o, tuple) else {"texture": "#" + o, "uv": faces[k]}
    return e


def mirror_x(es):
    """the same elements on the other side of x = 8"""
    out = []
    for e in es:
        (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
        f = {}
        for k, v in e["faces"].items():
            k2 = {"east": "west", "west": "east"}.get(k, k)
            uv = v["uv"]
            f[k2] = {"texture": v["texture"], "uv": [uv[2], uv[1], uv[0], uv[3]]}
        m = {"from": [16 - x1, y0, z0], "to": [16 - x0, y1, z1], "faces": f}
        if "rotation" in e:
            r = e["rotation"]
            o = r["origin"]
            m["rotation"] = {"origin": [16 - o[0], o[1], o[2]], "axis": r["axis"], "angle": r["angle"] if r["axis"] == "x" else -r["angle"]}
        out.append(m)
    return out


def shift(es, dx=0, dy=0, dz=0):
    out = []
    for e in es:
        m = json.loads(json.dumps(e))
        m["from"] = [m["from"][0] + dx, m["from"][1] + dy, m["from"][2] + dz]
        m["to"] = [m["to"][0] + dx, m["to"][1] + dy, m["to"][2] + dz]
        if "rotation" in m:
            o = m["rotation"]["origin"]
            m["rotation"]["origin"] = [o[0] + dx, o[1] + dy, o[2] + dz]
        out.append(m)
    return out


# which face a face becomes when the element is turned a quarter about an axis (right-handed, as PoseStack turns)
_TURN = {"y": {"south": "east", "east": "north", "north": "west", "west": "south", "up": "up", "down": "down"},
         "x": {"up": "south", "south": "down", "down": "north", "north": "up", "east": "east", "west": "west"},
         "z": {"east": "up", "up": "west", "west": "down", "down": "east", "north": "north", "south": "south"}}


def quarter(es, axis, pivot, turns):
    """The elements turned `turns` quarter turns about `axis` through `pivot` (px), as boxes again (a static model can
    only hold a box turned by 45 at most): the folded state of a part the client turns freely."""
    out = es
    for _ in range(turns % 4):
        nxt = []
        for e in out:
            pts = []
            for p in (e["from"], e["to"]):
                x, y, z = p[0] - pivot[0], p[1] - pivot[1], p[2] - pivot[2]
                if axis == "y":
                    x, z = z, -x
                elif axis == "x":
                    y, z = -z, y
                else:
                    x, y = -y, x
                pts.append((x + pivot[0], y + pivot[1], z + pivot[2]))
            lo = [round(min(pts[0][i], pts[1][i]), 4) for i in range(3)]
            hi = [round(max(pts[0][i], pts[1][i]), 4) for i in range(3)]
            nxt.append({"from": lo, "to": hi, "faces": {_TURN[axis][k]: v for k, v in e["faces"].items()}})
        out = nxt
    return out


def turned(es, axis, angle, origin=(8, 8, 8)):
    out = json.loads(json.dumps(es))
    for e in out:
        e["rotation"] = {"origin": list(origin), "axis": axis, "angle": angle}
    return out


def cut_y(es, lo, hi, dy):
    """the part of the elements between heights lo and hi, moved by dy: one cell of a thing taller than a block"""
    out = []
    for e in es:
        (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
        a, b = max(y0, lo), min(y1, hi)
        if b - a < 1e-6:
            continue
        f = {}
        for k, v in e["faces"].items():
            if k == "up" and y1 > hi or k == "down" and y0 < lo:
                continue
            uv = list(v["uv"])
            if k not in ("up", "down"):           # the same piece of the picture as before the cut
                v0, v1 = uv[1], uv[3]
                uv[1] = v0 + (v1 - v0) * (y1 - b) / (y1 - y0)
                uv[3] = v0 + (v1 - v0) * (y1 - a) / (y1 - y0)
            f[k] = {"texture": v["texture"], "uv": [round(c, 3) for c in uv]}
        out.append({"from": [x0, a + dy, z0], "to": [x1, b + dy, z1], "faces": f})
    return out


def model(rel, elements, textures, display=None):
    used = sorted({f["texture"][1:] for e in elements for f in e["faces"].values()})
    tex = {k: f"{NS}:block/{textures[k]}" for k in used}
    tex["particle"] = f"{NS}:block/{textures[used[0]] if used else next(iter(textures.values()))}"
    m = {"parent": "minecraft:block/block", "textures": tex, "elements": elements}
    if display:
        m["display"] = display
    save_json("models/" + rel + ".json", m)


def item(name, base, icon, overrides=()):
    """the item: its 3D model in the hands, its flat icon everywhere else"""
    flat_ = {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{icon}"}}
    m = {"loader": "forge:separate_transforms", "base": {"parent": f"{NS}:item/{base}"},
         "perspectives": {"gui": flat_, "ground": flat_, "fixed": flat_}}
    if overrides:
        m["overrides"] = [{"predicate": {f"{NS}:{p}": 1}, "model": f"{NS}:item/{mdl}"} for p, mdl in overrides]
    save_json(f"models/item/{name}.json", m)


def hands(fp, tp):
    """display: {first person (rotation, translation, scale), third person}; the left hand's is mirrored by the game"""
    d = {}
    for key, (r, t, s) in (("firstperson", fp), ("thirdperson", tp)):
        for side in ("righthand", "lefthand"):
            d[f"{key}_{side}"] = {"rotation": list(r), "translation": list(t), "scale": [s, s, s]}
    return d


RIG = {}       # name -> number or list, written to G5Rig.java


# ---------------------------------------------------------------- 1. the hammer
def sledge():
    T = {"h": "g5_sledge_head", "f": "g5_sledge_face", "s": "g5_sledge_shaft", "g": "g5_sledge_grip", "y": "g5_sledge_band"}
    es = [
        box(7.1, 0, 7.1, 8.9, 0.7, 8.9, "g"),                      # the grip: pommel and the lower hand's rubber
        box(7.3, 0.7, 7.3, 8.7, 4.6, 8.7, "g"),
        box(7.5, 4.6, 7.5, 8.5, 12.2, 8.5, "s"),                   # the handle
        box(7.35, 7.6, 7.35, 8.65, 10.4, 8.65, "g"),               # the upper hand's sleeve
        box(7.4, 10.9, 7.4, 8.6, 11.5, 8.6, "y"),
        box(7.2, 11.7, 7.2, 8.8, 12.4, 8.8, "h"),                  # the head: collar, block, striking face, poll, eye
        box(6.5, 12.4, 5.2, 9.5, 15.4, 10.8, "h"),
        box(6.2, 12.1, 4.2, 9.8, 15.7, 5.2, "h", north="f"),
        box(6.8, 12.7, 10.8, 9.2, 15.1, 11.9, "h", south="f"),
        box(7.5, 15.4, 7.5, 8.5, 15.7, 8.5, "s"),
    ]
    model("item/sledgehammer_held", es, T, hands(((-8, 0, 0), (0, 2, 0), 0.8), ((50, 0, 0), (0, 2.6, 3.1), 1)))
    # where the hands hold it (model px along the handle): the main hand low on the grip, the other on the sleeve,
    # sliding up to under the head as the hammer is raised
    RIG["SLEDGE_GRIP_LOW"] = 2.6
    RIG["SLEDGE_GRIP_HIGH"] = 8.8
    RIG["SLEDGE_GRIP_TOP"] = 10.6
    RIG["SLEDGE_FP"] = [-8, 2, 0.8]       # the model's own first-person turn (x, degrees), lift (px) and scale


# ---------------------------------------------------------------- 2. the gas grenade
# the canister, upright, about its own axis (px): the same boxes for the thrown one (a bedrock model, as the pack's
# throwables are) and the one lying where it landed (a block model GadgetRenderer draws at the cloud)
GAS = [  # (x0, y0, z0, x1, y1, z1, colour key, turned 45 about y)
    (-1.3, 0.0, -1.3, 1.3, 0.4, 1.3, "k", False), (-1.3, 0.0, -1.3, 1.3, 0.4, 1.3, "k", True),        # foot ring
    (-1.25, 0.4, -1.25, 1.25, 5.5, 1.25, "y", False), (-1.25, 0.4, -1.25, 1.25, 5.5, 1.25, "y", True),  # body
    (-1.1, 5.5, -1.1, 1.1, 6.0, 1.1, "k", False), (-1.1, 5.5, -1.1, 1.1, 6.0, 1.1, "k", True),        # shoulder
    (-0.7, 6.0, -0.7, 0.7, 6.5, 0.7, "m", False),                                                    # neck
    (-0.8, 6.5, -0.7, 0.8, 7.5, 0.7, "m", False),                                                    # control head
    (0.8, 6.7, -0.3, 1.1, 7.3, 0.3, "k", False),                                                     # its dial
    (-0.45, 2.8, -1.97, 0.45, 7.1, -1.75, "m", False),                                               # the lever down the side
    (-0.45, 7.1, -1.97, 0.45, 7.32, -0.7, "m", False),                                               # and over the head
]
GAS_LED = (-0.25, 7.5, -0.25, 0.25, 7.75, 0.25, "l", False)
GAS_CLIP = [(-0.5, 6.95, 0.7, 0.5, 7.2, 1.05, "c", False), (0.5, 6.8, 0.75, 1.4, 7.35, 0.95, "c", False)]   # the safety clip


def gas():
    # where it landed: block models (the lamp on its own, drawn full bright when lit)
    T = {"y": "g5_gas_body", "k": "g5_gas_black", "m": "g5_gas_metal", "l": "g5_gas_led"}

    def as_elements(cubes):
        out = []
        for x0, y0, z0, x1, y1, z1, k, diag in cubes:
            e = box(8 + x0, y0, 8 + z0, 8 + x1, y1, 8 + z1, k)
            if k == "y":
                for f in ("north", "south", "east", "west"):
                    e["faces"][f]["uv"] = [0, 0, 16, 16]
            if diag:
                e["rotation"] = {"origin": [8, 0, 8], "axis": "y", "angle": 45}
            out.append(e)
        return out
    model("item/gas_canister", as_elements(GAS), T)
    model("item/gas_canister_light", as_elements([GAS_LED]), T)
    RIG["GAS_RADIUS"] = 1.3
    RIG["GAS_HEIGHT"] = 7.75

    # in the hand and thrown: the pack's own rig (bones, hands, camera: lrtactical's smoke grenade animation and
    # state machine drive it unchanged), with this canister as its `main` and the safety clip as its `ring`
    from PIL import Image
    path = os.path.join(A, "textures", "throwable", "gas_grenade_uv.png")
    old = Image.open(path).convert("RGBA")
    im = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    im.paste(old.crop((0, 0, 16, 16)), (0, 0))               # the rig's hand placeholders keep their corner
    px = im.load()
    rnd = random.Random("gas_uv")
    cells = {"y": (16, 0, GAS_YELLOW), "k": (32, 0, (26, 26, 28)), "m": (40, 0, (120, 124, 128)), "l": (48, 0, (255, 60, 40)),
             "c": (40, 8, (200, 70, 30))}
    for k, (u, v, rgb) in cells.items():
        w = 16 if k == "y" else 8
        for y in range(16 if k == "y" else 8):
            for x in range(w):
                d = 0 if k == "l" else rnd.randint(-6, 6)
                px[u + x, v + y] = tuple(max(0, min(255, c + d)) for c in rgb) + (255,)
        if k == "y":                                          # the hazard band round the body
            for y in range(16):
                for x in range(16):
                    if y in (4, 5, 11, 12) or 6 <= y <= 10 and (x + y) % 4 < 2:
                        px[u + x, v + y] = (26, 26, 28, 255)
    im.save(path)
    cx, cy, cz = 0.33884, -2.1875, 0.24266                     # the pack's grenade: its axis and its foot

    def cube(c):
        x0, y0, z0, x1, y1, z1, k, diag = c
        u, v, _ = cells[k]
        w, h = (8, 8) if k == "y" else (4, 4)                  # uv units are 2 px (texture_width 32 over a 64 px picture)
        face = {"uv": [u / 2, v / 2], "uv_size": [w, h]}
        out = {"origin": [round(cx + x0, 5), round(cy + y0, 5), round(cz + z0, 5)],
               "size": [round(x1 - x0, 5), round(y1 - y0, 5), round(z1 - z0, 5)],
               "uv": {f: dict(face) for f in ALL}}
        if diag:
            out["pivot"] = [cx, cy, cz]
            out["rotation"] = [0, 45, 0]
        return out

    def hand(x):
        uv = {"north": {"uv": [0, 0], "uv_size": [1, 3]}, "east": {"uv": [1, 0], "uv_size": [1, 3]}, "south": {"uv": [2, 0], "uv_size": [1, 3]},
              "west": {"uv": [0, 3], "uv_size": [1, 3]}, "up": {"uv": [3, 0], "uv_size": [1, 1]}, "down": {"uv": [1, 4], "uv_size": [1, 1]}}
        return {"origin": [x, 8, -6], "size": [3, 12, 4], "uv": uv}
    ring = [0.43259, 4.88878, 0.91238]
    bones = [
        {"name": "root", "pivot": [0, 2, 0]},
        {"name": "r", "parent": "root", "pivot": [0, 2, 0]},
        {"name": "righthand", "parent": "r", "pivot": [6, 19, -4]},
        {"name": "righthand_pos", "parent": "righthand", "pivot": [0, 8, -4], "cubes": [hand(4)]},
        {"name": "grenade", "parent": "r", "pivot": [cx, cy, cz]},
        {"name": "ring", "parent": "grenade", "pivot": ring},
        {"name": "entity_hide", "parent": "ring", "pivot": ring, "cubes": [cube(c) for c in GAS_CLIP]},   # pulled before it flies
        {"name": "bone2", "parent": "ring", "pivot": [1.40134, 4.3125, 0.91453]},
        {"name": "main", "parent": "grenade", "pivot": [0.21384, 4.3125, -0.25734], "cubes": [cube(c) for c in GAS + [GAS_LED]]},
        {"name": "l", "parent": "root", "pivot": [10, 2, 0]},
        {"name": "lefthand", "parent": "l", "pivot": [-6, 19, -4]},
        {"name": "lefthand_pos", "parent": "lefthand", "pivot": [0, 8, -4], "cubes": [hand(-7)]},
        {"name": "idle_view", "pivot": [5, 9, 12]},
        {"name": "camera", "pivot": [5, 9, 12]},
    ]
    save_json("geo_models/throwable/gas_grenade_geo.json", {"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": "geometry.m6s.gas_grenade", "texture_width": 32, "texture_height": 32, "visible_bounds_width": 4,
                        "visible_bounds_height": 3, "visible_bounds_offset": [0, 0.5, 0]}, "bones": bones}]})
    p = os.path.join(A, "display", "throwable", "gas_grenade.json")
    d = json.load(open(p, encoding="utf-8"))
    d["model"] = f"{NS}:throwable/gas_grenade_geo"
    save_json("display/throwable/gas_grenade.json", d)


# ---------------------------------------------------------------- 3. the cluster charge
def cluster():
    T = {"o": "g5_cluster_olive", "k": "g5_cluster_black", "s": "g5_cluster_steel", "r": "g5_cluster_red", "f": "g5_cluster_face",
         "l": "g5_cluster_led"}

    def face(x0, y0, x1, y1):                                  # the disc's picture over x, y 4.4 .. 11.6
        u = lambda x: (x - 4.4) / 7.2 * 16
        v = lambda y: (11.6 - y) / 7.2 * 16
        return ("f", [u(x0), v(y1), u(x1), v(y0)])

    def disc(x0, y0, x1, y1):
        return box(x0, y0, 7, x1, y1, 9.2, "o", south=face(x0, y0, x1, y1))
    base = [disc(4.4, 5.6, 11.6, 10.4), disc(5.6, 4.4, 10.4, 11.6), disc(5.0, 5.0, 11.0, 11.0)]
    for a in (45, -45):                                        # the four mounts: two bars across the disc
        base += turned([box(2.9, 7.15, 8.7, 13.1, 8.85, 9.6, "k")], "z", a)
    base += turned([box(2.9, 7.25, 9.6, 6.2, 8.75, 11.0, "o"), box(2.5, 7.4, 9.75, 2.9, 8.6, 10.85, "s")], "z", 45)   # the tube's housing, its muzzle
    pins = []
    for sx in (-1, 1):
        for sy in (-1, 1):
            x, y = 8 + sx * 3.15, 8 + sy * 3.15
            pins += [box(x - 0.55, y - 0.55, 5.8, x + 0.55, y + 0.55, 10.3, "s"), box(x - 0.75, y - 0.75, 10.3, x + 0.75, y + 0.75, 10.7, "s")]
    drum = []
    for a, b, z0, z1, k in ((6.0, 10.0, 9.2, 10.8, "s"), (6.3, 9.7, 10.8, 12.0, "r"), (6.7, 9.3, 12.0, 13.4, "s")):
        drum.append(box(a, a, z0, b, b, z1, k))
        drum += turned([box(a + 0.2, a + 0.2, z0, b - 0.2, b - 0.2, z1, k)], "z", 45)
    drum += [box(7.3, 7.3, 13.4, 8.7, 8.7, 13.9, "k"), box(7.6, 9.9, 9.6, 8.4, 10.5, 10.4, "k")]     # the cap, the index tab
    light = [box(10.5, 9.3, 9.2, 11.2, 10.0, 9.5, "l")]
    model("item/cluster_charge_placed", base, T)
    model("item/cluster_charge_pins", pins, T)
    model("item/cluster_charge_drum", drum, T)
    model("item/cluster_charge_light", light, T)
    RIG["CLUSTER_PIN_OUT"] = 1.4       # px the pins stand out of the wall before they are driven in
    RIG["CLUSTER_SINK"] = 2.2          # px the drum goes into the base as the tube is pushed through
    model("item/cluster_charge_held", base + shift(pins, dz=RIG["CLUSTER_PIN_OUT"]) + drum, T,
          hands(((8, 25, 0), (-2, 5.5, 0), 0.8), ((0, 90, 0), (0, 2, 2), 0.8)))
    item("cluster_charge", "cluster_charge_held", "cluster_charge", (("placing", "cluster_charge_placing"), ("detonator", "cluster_charge_detonator")))
    item("cluster_charge_placing", "reinforcement_empty", "cluster_charge")
    # the tube through the steel: its muzzle out of the far face (ClusterDrillEntity), +z the way it points
    tip = [box(7.2, 7.2, 3, 8.8, 8.8, 8, "s"), box(6.9, 6.9, 8, 9.1, 9.1, 9, "k"), box(7.45, 7.45, 9, 8.55, 8.55, 10.4, "s"),
           box(7.75, 7.75, 10.4, 8.25, 8.25, 11.5, "k")]
    tip += turned([box(7.3, 7.3, 8, 8.7, 8.7, 9, "k")], "z", 45)
    model("item/cluster_drill_tip", tip, T)


# ---------------------------------------------------------------- 4. the jammer
JAM_ANT = (-1.2, -0.4, 0.4, 1.2)       # the four antennas across (px from the middle)


def jammer():
    T = {"k": "g5_jammer_black", "f": "g5_jammer_fin", "w": "g5_jammer_foot", "g": "g5_jammer_gold", "a": "g5_jammer_antenna",
         "t": "g5_jammer_top", "o": "g5_jammer_screen_off", "n": "g5_jammer_screen_on", "l": "jammer_light"}
    body = []
    for x in (5, 10):
        for z in (5.5, 9.5):
            body.append(box(x, 0, z, x + 1, 0.8, z + 1, "w"))
    body.append(box(5, 0.8, 5.5, 11, 2.0, 10.5, "k"))
    body.append(box(5.3, 2.0, 5.8, 10.7, 2.6, 10.2, "f", up=("t", [0, 0, 16, 16])))
    for x in (4.8, 10.3):
        for z in (5.3, 9.8):
            body.append(box(x, 0.8, z, x + 0.9, 2.8, z + 0.9, "k"))
    body.append(box(6.3, 2.6, 8.9, 9.7, 3.0, 9.7, "k"))            # the antennas' bar
    body.append(box(5.7, 2.6, 6.1, 6.3, 2.8, 6.7, "k"))            # the lever's foot
    antenna = [box(7.85, 3.0, 9.15, 8.15, 6.4, 9.45, "a"), box(7.75, 3.0, 9.05, 8.25, 3.6, 9.55, "g")]
    handle = [box(3.4, 2.0, 6.4, 4.8, 2.4, 6.8, "k"), box(3.4, 2.0, 9.2, 4.8, 2.4, 9.6, "k"), box(3.0, 1.85, 6.4, 3.5, 2.55, 9.6, "f")]
    lever = [box(5.85, 2.8, 6.25, 6.15, 3.9, 6.55, "f"), box(5.75, 3.7, 6.15, 6.25, 4.15, 6.65, "g")]
    screen = lambda k: [box(6.9, 2.6, 6.5, 9.1, 2.85, 7.9, "k", up=(k, [0, 4, 16, 12]))]
    light = [box(9.7, 2.6, 6.3, 10.3, 2.85, 6.9, "l")]
    model("item/jammer_body", body, T)
    model("item/jammer_antenna", antenna, T)
    model("item/jammer_handle_l", handle, T)
    model("item/jammer_handle_r", mirror_x(handle), T)
    model("item/jammer_lever", lever, T)
    model("item/jammer_screen_off", screen("o"), T)
    model("item/jammer_screen_on", screen("n"), T)
    model("item/jammer_light", light, T)
    RIG["JAM_ANT_X"] = list(JAM_ANT)
    RIG["JAM_ANT_PIVOT"] = [8, 3.0, 9.3]
    RIG["JAM_HANDLE_PIVOT"] = [4.8, 2.2, 8]        # the left one; the right one's is mirrored
    RIG["JAM_HANDLE_GRIP"] = [3.25, 2.2, 8]        # the middle of its grip, handle level
    RIG["JAM_LEVER_PIVOT"] = [6, 2.8, 6.4]
    RIG["JAM_LEVER_TIP"] = [6, 3.95, 6.4]
    # folded, as it is carried: antennas down over the deck, handles up, the lever lying, the screen dark
    folded = list(body) + screen("o")
    for dx in JAM_ANT:
        folded += quarter(shift(antenna, dx=dx), "x", (8 + dx, 3.0, 9.3), 3)
    folded += quarter(handle, "z", (4.8, 2.2, 8), 3) + quarter(mirror_x(handle), "z", (11.2, 2.2, 8), 1)
    folded += quarter(lever, "x", (6, 2.8, 6.4), 1)
    model("item/jammer_held", folded, T, hands(((25, 0, 0), (-1, 8, 0), 1), ((0, 0, 0), (0, 3.5, 0.5), 1)))
    item("jammer", "jammer_held", "jammer", (("placing", "jammer_placing"),))
    item("jammer_placing", "reinforcement_empty", "jammer")
    drop("models/item/jammer_placed.json")


# ---------------------------------------------------------------- 5. the deployable shield
def shield():
    """2026-11-16: the shield is its original mesh now (tools/make_mesh_assets.py -> assets/m6s/meshes/shield.m6mesh,
    drawn by client/mesh and client/ShieldMesh in the hands, on its way down and standing). Nothing of the cuboid one is
    made here any more: its part models, its two block cells, the item's hand model and their textures are dropped, and
    the kit's item model is the flat icon with an empty model in the hands (the shield in the hands is SetClient's)."""
    for g in ("spine", "leaf_l", "leaf_r", "foot_l", "foot_r", "plate", "leg"):
        drop(f"models/block/deploy_shield_ghost_{g}.json")
    for g in ("lower", "upper", "lower_diagonal", "upper_diagonal"):
        drop(f"models/block/deploy_shield_{g}.json")
    for t in ("front", "back", "frame", "grip"):
        drop(f"textures/block/g5_shield_{t}.png")
    drop("models/item/shield_kit_held.json")
    drop("models/item/shield_kit_placing.json")
    item("shield_kit", "reinforcement_empty", "shield_kit")


def rig_java():
    lines = ["package com.portvalkyrie.m6s.client;", "",
             "/** The five reworked gadgets' rig (model px): written by tools/make_gadgets5_assets.py, never by hand. */",
             "public final class G5Rig {", "    private G5Rig() {", "    }", ""]
    for k, v in RIG.items():
        if isinstance(v, list):
            lines.append(f"    public static final float[] {k} = {{{', '.join(repr(float(x)) + 'f' for x in v)}}};")
        else:
            lines.append(f"    public static final float {k} = {float(v)!r}f;")
    lines.append("}")
    with open(JAVA, "w", encoding="utf-8", newline="\n") as fh:
        fh.write("\n".join(lines) + "\n")


if __name__ == "__main__":
    ref = sys.argv[1] if len(sys.argv) > 1 else REF_DEFAULT
    plain_textures()
    if os.path.isdir(ref):
        baked_textures(ref)
        print("baked the reference faces from", ref)
    else:
        print("no reference folder: the baked textures in the tree are kept")
    sledge()
    gas()
    cluster()
    jammer()
    shield()
    rig_java()
    print("gadgets5 assets written")
