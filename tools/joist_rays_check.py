import json
M = json.load(open("E:/CurseForge/m6s-mod/src/main/resources/assets/m6s/models/block/floor_joists.json"))
model = [(tuple(e["from"]), tuple(e["to"])) for e in M["elements"]]
def rot90(b):   # blockstate y=90: (x, z) -> (16 - z, x)
    (x0, y0, z0), (x1, y1, z1) = b
    return ((16 - z1, y0, x0), (16 - z0, y1, x1))
def java(alongX):   # FloorJoistsBlock.beams
    out = []
    for c in (4, 12):
        for b0, b1, y0, y1 in ((c - 1.5, c + 1.5, 15, 16), (c - 0.5, c + 0.5, 9, 15), (c - 1.5, c + 1.5, 8, 9)):
            out.append(((0, y0, b0), (16, y1, b1)) if alongX else ((b0, y0, 0), (b1, y1, 16)))
    return out
norm = lambda bs: sorted(tuple(tuple(round(v, 4) for v in p) for p in b) for b in bs)
print("axis=x shape == model:", norm(java(False)) == norm(model))
print("axis=z shape == model turned:", norm(java(True)) == norm([rot90(b) for b in model]))
def hit(boxes, a, b):   # slab test, px units, segment a->b
    best = None
    for lo, hi in boxes:
        t0, t1 = 0.0, 1.0
        ok = True
        for i in range(3):
            d = b[i] - a[i]
            if abs(d) < 1e-9:
                if not (lo[i] <= a[i] <= hi[i]):
                    ok = False
                    break
                continue
            u, v = (lo[i] - a[i]) / d, (hi[i] - a[i]) / d
            t0, t1 = max(t0, min(u, v)), min(t1, max(u, v))
        if ok and t0 <= t1 and (best is None or t0 < best):
            best = t0
    return best
cases = [  # (name, from, to) in px around the block 0..16
    ("down, steep, through the gap", (8, 40, 8), (8.5, -24, 8.2)),
    ("down, steep, onto a beam", (4, 40, 8), (4.3, -24, 8.4)),
    ("up from below, steep, gap", (8, -24, 7), (8.2, 40, 7.5)),
    ("up from below, steep, beam", (12, -24, 5), (12.1, 40, 5.6)),
    ("down, shallow, across the beams", (-30, 20, 8), (46, 10, 8)),
    ("up, shallow, across the beams", (-30, 6, 8), (46, 16, 8)),
    ("up, shallow, under the beams", (-30, 2, 8), (46, 12, 8)),
    ("down, shallow, along a gap", (8, 20, -30), (8, 10, 46)),
    ("up, shallow, along a gap", (8, 2, -30), (8, 12, 46)),
]
for axis, boxes in (("x", java(False)), ("z", java(True))):
    for name, a, b in cases:
        if axis == "z":   # the same shots turned with the block
            a, b = (16 - a[2], a[1], a[0]), (16 - b[2], b[1], b[0])
        t = hit(boxes, a, b)
        print(f"axis={axis}: {name:34s} -> {'stops on a beam' if t is not None else 'goes through'}")
