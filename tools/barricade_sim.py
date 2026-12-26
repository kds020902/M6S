"""Port of Deploys.findBarricade over the built R6 House: every standing cell, all four facings.
Usage: barricade_sim.py <pv dir> [new]"""
import collections
import os
import sys

pv = sys.argv[1]
NEW = len(sys.argv) > 2
sys.path.insert(0, pv)
import door_check as d
import hs_house as h
import hs_house_spec as spec

lines = []
for f in ("hs/b01", "hs/b02", "hs/b03", "hs/b04"):
    lines += open(f"{pv}/codmap/data/codmap/functions/{f}.mcfunction", encoding="utf-8").read().splitlines()
w = d.replay_lines(lines)


def nm(p):
    v = w.get(p)
    return (v[0] if isinstance(v, tuple) else v).split(":")[-1] if v else "air"


PARTIAL = ("slab", "stairs", "carpet", "fence", "pane", "door", "bars", "wall_sign", "sign", "torch", "lantern", "button",
           "pressure", "rail", "flower", "lever", "barricade", "chain", "skull", "head", "bed", "ladder", "candle", "pot",
           "banner", "campfire", "hopper", "cauldron", "anvil", "scaffold", "snow", "joists", "shield")
SOFT = ("light", "grass", "fern", "flower", "torch", "snow", "vine")


def is_air(p):
    n = nm(p)
    return n in ("air", "cave_air", "light", "void_air")


def glass(p):
    return "glass" in nm(p)


def opn(p):
    return is_air(p) or glass(p) or NEW and carpet(p)


def full(p):
    n = nm(p)
    if is_air(p) or any(k in n for k in PARTIAL) and "wall" not in n.replace("wall_sign", ""):
        return False
    return True


def carpet(p):
    return "carpet" in nm(p)


def room(p):
    n = nm(p)
    return is_air(p) or carpet(p) or any(k in n for k in SOFT)


def add(p, v, k=1):
    return (p[0] + v[0] * k, p[1], p[2] + v[1] * k)


def up(p, k=1):
    return (p[0], p[1] + k, p[2])


FACE = {"E": (1, 0), "W": (-1, 0), "S": (0, 1), "N": (0, -1)}


def opening(start, along):
    floor = start
    for _ in range(3):
        if not opn(up(floor, -1)):
            break
        floor = up(floor, -1)
    if opn(up(floor, -1)):
        return None
    back = (-along[0], -along[1])
    lo = hi = floor
    width = 1
    while opn(add(lo, back)) and width <= 4:
        lo = add(lo, back)
        width += 1
    while opn(add(hi, along)) and width <= 4:
        hi = add(hi, along)
        width += 1
    if width > 4 or opn(add(lo, back)) or opn(add(hi, along)):
        return None
    hh = 0
    while hh < 4 and opn(up(floor, hh)):
        hh += 1
    if hh < 1 or hh > 3:
        return None
    normal = (-along[1], along[0])
    for s in (normal, (-normal[0], -normal[1])):
        p = add(floor, s)
        if not glass(p) and full(p):
            return None
    cells = []
    x0, x1 = sorted((lo[0], hi[0]))
    z0, z1 = sorted((lo[2], hi[2]))
    if NEW:
        ends = (add(lo, back), add(hi, along))
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                under = (x, lo[1] - 1, z)
                if opn(under) or "stairs" in nm(under) or opn((x, lo[1] + hh, z)):
                    return None
        for e in ends:
            for k in range(hh):
                if opn(up(e, k)):
                    return None
        faces = False
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                top = (x, lo[1] + hh, z)
                for s in (normal, (-normal[0], -normal[1])):
                    if opn(add(top, s)):
                        faces = True
        for e in ends:
            for k in range(hh):
                for s in (normal, (-normal[0], -normal[1])):
                    if opn(add(up(e, k), s)):
                        faces = True
        if not faces:
            return None
    for y in range(lo[1], lo[1] + hh):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if not opn((x, y, z)):
                    return None
                cells.append((x, y, z))
    return cells


def find(feet, facing):
    """-> (kind, hole, cells or message)"""
    f = FACE[facing]
    along = (abs(f[1]), abs(f[0]))
    fail = None
    for dd in (1, 2):
        for dy in (0, 1):
            c = up(add(feet, f, dd), dy)
            if not opn(c):
                continue
            hole = opening(c, along)
            if hole is None:
                continue
            wide = len({(o[0] * along[0] + o[2] * along[1]) for o in hole})
            if wide not in (2, 4):
                if NEW:
                    fail = ("bad_width", hole, None)
                    continue
                return ("bad_width", hole, None)
            cells = []
            for o in hole:
                r = add(o, (-f[0], -f[1]))
                if "barricade" in nm(r):
                    return ("already", hole, None)
                if not room(r):
                    return ("no_room", hole, nm(r))
                cells.append(r)
            return ("ok", hole, cells)
    return fail


def storey(y):
    for st in ("basement", "ground", "upper"):
        y0 = h.FY[st]
        if y0 < y <= y0 + 4:
            return st
    return None


def char(p):
    st = storey(p[1])
    if st is None:
        return "?"
    return h.ch(st, p[0] + 22, p[2] + 23)


def stand(p):
    return not opn(up(p, -1)) and room(p) and room(up(p)) or carpet(p) and room(up(p))


res = collections.defaultdict(list)
for st in ("basement", "ground", "upper"):
    y = h.FY[st] + 1
    for j in range(spec.H):
        for i in range(spec.W):
            p = (i - 22, y, j - 23)
            if not stand(p):
                continue
            for fc in FACE:
                r = find(p, fc)
                if r:
                    key = (r[0], tuple(sorted(r[1])), fc)
                    res[key].append((p, r[2]))

kinds = collections.Counter()
for (kind, hole, fc), v in sorted(res.items(), key=lambda kv: kv[0][1][0]):
    chars = "".join(sorted({char(c) for c in hole}))
    real = set(chars) <= set("DEW") and chars != ""
    ys = sorted({c[1] for c in hole})
    xs = sorted({c[0] for c in hole})
    zs = sorted({c[2] for c in hole})
    tag = "진짜" if real else "가짜"
    extra = ""
    if kind == "ok":
        cells = v[0][1]
        y0 = min(c[1] for c in cells)
        win = all(not (not room(up(c, -1)) and True) for c in cells if c[1] == y0)
        if NEW:
            bottom = [c for c in cells if c[1] == y0]
            rows = len({c[1] for c in cells})
            win = rows < 3 or win
        below = sorted({nm(up(c, -1)) for c in cells if c[1] == y0})
        extra = f"window={win} 아래={below}"
        if "W" in chars and not win:
            tag = "창문인데 문처리"
        if "D" in chars and win:
            tag = "문인데 창문처리"
        if "D" in chars and len(ys) != 3:
            tag = f"문인데 높이{len(ys)}"
        fy = h.FY[storey(ys[0])] + 1 if storey(ys[0]) else None
        if "D" in chars and ys[0] != fy:
            tag = "문인데 바닥에서 뜸"
    kinds[(tag, kind)] += 1
    print(f"{tag:10} {kind:9} {fc} x{xs[0]}..{xs[-1]} y{ys[0]}..{ys[-1]} z{zs[0]}..{zs[-1]} 칸={chars!r} 예:{v[0][0]} n={len(v)} {extra}"
          + (f" 막힘={v[0][1]}" if kind == "no_room" else ""))
print()
for k, n in sorted(kinds.items()):
    print(k, n)
