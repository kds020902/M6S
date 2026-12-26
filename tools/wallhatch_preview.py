"""Pictures of the reinforced wall and hatch models as they are in the tree: a plain orthographic rasteriser of the
block models' elements with their textures (no lighting). out/wallhatch_20261115/:
  wall_2x3.png, wall_3x3.png, wall_2x2.png   the finished panel, room side and far side
  wall_rise.png                              the leaves at five moments of the rise (DeployClient's own arithmetic)
  hatch.png                                  the finished 1 x 1, 2 x 2 and 3 x 3 from above and from below
  hatch_unfold.png                           the 2 x 2 unit unfolding, from above and in section
Usage: py -3.13 tools/wallhatch_preview.py
"""
import json, math, os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
OUT = os.path.join(ROOT, "out", "wallhatch_20261115")
K = 8            # picture px a model px
_tex, _models = {}, {}


def load(name):
    if name not in _models:
        _models[name] = json.load(open(os.path.join(A, "models", "block", name + ".json"), encoding="utf-8"))
    return _models[name]


def tex(m, ref):
    path = m["textures"][ref[1:]].split(":")[1]
    if path not in _tex:
        _tex[path] = Image.open(os.path.join(A, "textures", path + ".png")).convert("RGBA")
    return _tex[path]


def faces(m, view, off=(0, 0, 0)):
    """(depth, x0, y0, x1, y1, texture, uv, rotation) in model px for the faces turned to the viewer; x right, y down"""
    out = []
    for e in m["elements"]:
        (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
        x0, x1, y0, y1, z0, z1 = x0 + off[0], x1 + off[0], y0 + off[1], y1 + off[1], z0 + off[2], z1 + off[2]
        f = e["faces"].get(view)
        if not f:
            continue
        uv, t, r = f.get("uv", [0, 0, 16, 16]), tex(m, f["texture"]), f.get("rotation", 0)
        if view == "north":      # the room side: the defender's left (+x) on the left
            out.append((-z0, -x1, -y1, -x0, -y0, t, uv, r))
        elif view == "south":
            out.append((z1, x0, -y1, x1, -y0, t, uv, r))
        elif view == "up":
            out.append((y1, x0, z0, x1, z1, t, uv, r))
        else:                    # from below, turned over about the x axis: north stays up
            out.append((-y0, x0, z0, x1, z1, t, [uv[0], uv[3], uv[2], uv[1]], r))
    return out


def paint(fs, box):
    """box: (x0, y0, x1, y1) of the picture in model px"""
    w, h = int(round((box[2] - box[0]) * K)), int(round((box[3] - box[1]) * K))
    im = Image.new("RGBA", (w, h), (24, 28, 38, 255))
    px = im.load()
    for depth, x0, y0, x1, y1, t, uv, r in sorted(fs, key=lambda f: f[0]):
        tp, tw, th = t.load(), t.width, t.height
        for py in range(max(0, int(math.floor((y0 - box[1]) * K))), min(h, int(math.ceil((y1 - box[1]) * K)))):
            fy = ((py + 0.5) / K + box[1] - y0) / (y1 - y0)
            if not 0 <= fy < 1:
                continue
            for qx in range(max(0, int(math.floor((x0 - box[0]) * K))), min(w, int(math.ceil((x1 - box[0]) * K)))):
                fx = ((qx + 0.5) / K + box[0] - x0) / (x1 - x0)
                if not 0 <= fx < 1:
                    continue
                a, b = (fy, 1 - fx) if r == 90 else (fx, fy)
                u = (uv[0] + (uv[2] - uv[0]) * a) / 16 * tw
                v = (uv[1] + (uv[3] - uv[1]) * b) / 16 * th
                c = tp[min(tw - 1, max(0, int(u))), min(th - 1, max(0, int(v)))]
                if c[3] > 20:
                    px[qx, py] = c[:3] + (255,)
    return im


# ---------------------------------------------------------------- the wall, as ReinforcedWallBlock shapes a panel
def side_of(i, width):
    """i counted from the defender's left"""
    if width == 1:
        return "single"
    return ("left_pair" if width == 2 else "left") if i == 0 else "right" if i == width - 1 else "inner"


def part_of(row, height):
    return "bottom" if row == 0 else "top" if row == height - 1 else "middle"


def ram_row(height):
    return height // 2 if height % 2 else height // 2 - 1


def wall(width, height, view):
    fs = []
    for i in range(width):
        for row in range(height):
            side, part = side_of(i, width), part_of(row, height)
            x = (width - 1 - i) * 16            # the defender's left is +x
            fs += faces(load(f"reinforced_wall_{part}_{side}"), view, (x, row * 16, 0))
            if side in ("single", "inner", "left_pair") and row == ram_row(height):
                where = "seam" if side == "left_pair" else "mid"
                fs += faces(load(f"reinforced_ram_{where}_{'center' if height % 2 else 'edge'}"), view, (x, row * 16, 0))
    box = (-16 * width - 1, -16 * height - 1, 1, 1) if view == "north" else (-1, -16 * height - 1, 16 * width + 1, 1)
    return paint(fs, box)


def rise(width, height, r, lever):
    """the leaves at rise r (0 folded .. 1 up), the lever at `lever` degrees: as DeployClient.wall draws them"""
    fs = []
    n = 2 * height
    for i in range(width):
        for row in range(height):
            side, part = side_of(i, width), part_of(row, height)
            x = (width - 1 - i) * 16
            for s, half in enumerate(("lo", "hi")):
                k = 2 * row + s
                y = 8 * k * r                              # the leaf's foot, px over the floor
                out = k * 0.8 * (1 - r)                    # the upper leaves stand in front until they are up
                fs += faces(load(f"reinforced_ghost_leaf_{part}_{side}_{half}"), "north", (x, y - 8 * s, -out))
            if side in ("single", "inner", "left_pair") and row == ram_row(height):
                where = "seam" if side == "left_pair" else "mid"
                k = 2 * row + 1 if height % 2 else 2 * row + 2
                y = 8 * k * r
                fs += faces(load(f"reinforced_ghost_ram_{where}"), "north", (x, y - 8, -k * 0.8 * (1 - r)))
                c = (8.0 if where == "mid" else 0.0) - 2.4 + x
                a = math.radians(lever)
                # the lever turned about its pivot: drawn as its two ends (the picture has no turned boxes)
                lv = load(f"reinforced_ghost_lever_{where}")
                steps = 18
                for q in range(steps):
                    d = 8.5 * (q + 0.5) / steps
                    px, py = c + d * math.cos(a), y + 0.5 + d * math.sin(a)
                    t = tex(lv, "#g" if q >= steps - 4 else "#f")
                    fs.append((99, -px - 0.4, -py - 0.4, -px + 0.4, -py + 0.4, t, [0, 0, 16, 16], 0))
    return paint(fs, (-16 * width - 1, -16 * height - 1, 1, 1))


def sheet(ims, labels, name, pad=14):
    w = sum(i.width for i in ims) + pad * (len(ims) + 1)
    h = max(i.height for i in ims) + 2 * pad + 14
    out = Image.new("RGB", (w, h), (24, 28, 38))
    d = ImageDraw.Draw(out)
    x = pad
    for im, label in zip(ims, labels):
        out.paste(im.convert("RGB"), (x, pad + 14))
        d.text((x, 6), label, fill=(220, 224, 232))
        x += im.width + pad
    out.save(os.path.join(OUT, name))
    return os.path.join(OUT, name)


# ---------------------------------------------------------------- the hatch
def hatch_cells(size):
    if size == 1:
        return {"reinforced_floor": (0, 0)}
    if size == 2:
        return {f"reinforced_floor_{q}": (c, r) for q, (c, r) in {"nw": (0, 0), "ne": (1, 0), "sw": (0, 1), "se": (1, 1)}.items()}
    return {f"reinforced_floor3_{q}": (c, r) for q, (c, r) in {"nw": (0, 0), "n": (1, 0), "ne": (2, 0), "w": (0, 1), "c": (1, 1),
                                                               "e": (2, 1), "sw": (0, 2), "s": (1, 2), "se": (2, 2)}.items()}


def hatch(size, view):
    fs = []
    for name, (c, r) in hatch_cells(size).items():
        fs += faces(load(name), view, (16 * c, 0, 16 * r))
    return paint(fs, (-1, -1, 16 * size + 1, 16 * size + 1))


def unfold(size, theta):
    """the unit with its panels at `theta` degrees, from above (each panel's width foreshortened by its turn) and in
    section across the beam: as DeployClient.floor places them"""
    n = 16.0 * size
    hb = 0.074 * n
    w = (n / 2 - hb) / 3
    g = (16, 16) if size == 3 else (0, 0)
    a = math.radians(theta)
    fs = faces(load(f"reinforced_ghost_hatch{size}_beam"), "up", (g[0], 0, g[1]))
    sec = Image.new("RGBA", (int((n + 2) * K), int(10 * K)), (24, 28, 38, 255))
    d = ImageDraw.Draw(sec)
    floor = 9 * K
    d.line([(0, floor), (sec.width, floor)], fill=(90, 96, 110), width=1)
    d.rectangle([(1 + n / 2 - hb) * K, floor - 1.2 * K, (1 + n / 2 + hb) * K, floor], fill=(150, 52, 48))
    for sgn, key in ((-1, "n"), (1, "s")):
        for j in range(3):
            m = load(f"reinforced_ghost_hatch{size}_panel_{key}{j}")
            for depth, x0, z0, x1, z1, t, uv, r in faces(m, "up", (g[0], 0, g[1])):
                inner = n / 2 + sgn * (hb + j * w * math.cos(a))          # where its hinge toward the beam is now
                outer = inner + sgn * w * math.cos(a)
                fs.append((depth + (0.01 * (3 - j)), x0, min(inner, outer), x1, max(inner, outer), t, uv if sgn > 0 else uv, r))
            h0 = 0 if j % 2 == 0 else w * math.sin(a)
            h1 = w * math.sin(a) if j % 2 == 0 else 0
            z_in = n / 2 + sgn * (hb + j * w * math.cos(a))
            z_out = z_in + sgn * w * math.cos(a)
            d.line([((1 + z_in) * K, floor - h0 * K - 2), ((1 + z_out) * K, floor - h1 * K - 2)], fill=(170, 176, 184), width=3)
    top = paint(fs, (-1, -1, n + 1, n + 1))
    out = Image.new("RGBA", (top.width, top.height + sec.height + 6), (24, 28, 38, 255))
    out.paste(top, (0, 0))
    out.paste(sec, (0, top.height + 6))
    return out


def main():
    os.makedirs(OUT, exist_ok=True)
    made = []
    for w, h in ((2, 3), (3, 3), (2, 2)):
        made.append(sheet([wall(w, h, "north"), wall(w, h, "south")], ["room side", "far side"], f"wall_{w}x{h}.png"))
    made.append(sheet([rise(2, 3, r, a) for r, a in ((0, 0), (0.3, 0), (0.65, 0), (1, 0), (1, 90))],
                      ["folded", "rise 0.3", "rise 0.65", "up", "locked"], "wall_rise.png"))
    made.append(sheet([hatch(s, v) for s in (1, 2, 3) for v in ("up", "down")],
                      [f"{s}x{s} {v}" for s in (1, 2, 3) for v in ("top", "below")], "hatch.png"))
    made.append(sheet([unfold(2, t) for t in (78, 55, 30, 0)], ["folded 78", "55", "30", "flat"], "hatch_unfold.png"))
    made.append(sheet([unfold(3, t) for t in (78, 40, 0)] + [unfold(1, t) for t in (78, 40, 0)],
                      ["3x3 folded", "40", "flat", "1x1", "40", "flat"], "hatch_unfold_sizes.png"))
    print("\n".join(made))


if __name__ == "__main__":
    main()
