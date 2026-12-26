"""Offline check (2026-11-17, check 10 item 1): the cluster charge's grenade (ClusterGrenadeEntity: a 0.2 box, gravity 0.04,
drag 0.98, bounce 0.45 / slide 0.75, moved by Entity.move) against FloorJoistsBlock's steel (BEAMS_X: beams along z at
x 4, 12 px of each cell, top flange 3 px, web 1 px, bottom flange 3 px; the rim when a head is RIM), with Minecraft's
swept AABB collision (Shapes.collide: y first, then the larger of x / z, each the furthest move before a face, 1e-7
tolerance). Nothing of the game is run; this is the same arithmetic. Writes a table and exits non-zero on a failure.

    py -3.13 tools/check10_joist_sim.py
"""
import random
import sys

PX = 1 / 16
EPS = 1e-7


def beams_cell(cx, cy, cz, rim_north=False):
    out = []
    for c in (4, 12):
        for x0, x1, y0, y1 in ((c - 1.5, c + 1.5, 15, 16), (c - 0.5, c + 0.5, 9, 15), (c - 1.5, c + 1.5, 8, 9)):
            out.append((cx + x0 * PX, cy + y0 * PX, cz, cx + x1 * PX, cy + y1 * PX, cz + 1))
    if rim_north:
        for z0, z1, y0, y1 in ((0, 3, 15, 16), (1, 2, 9, 15), (0, 3, 8, 9)):
            out.append((cx, cy + y0 * PX, cz + z0 * PX, cx + 1, cy + y1 * PX, cz + z1 * PX))
    return out


# a 6 x 6 patch of joists at y 0 (boards along x), a solid floor 3 blocks down
WORLD = [b for x in range(-2, 4) for z in range(-2, 4) for b in beams_cell(x, 0, z)]
WORLD.append((-10, -4, -10, 10, -3, 10))


def collide(axis, box, boxes, d):
    a, o1, o2 = axis, (axis + 1) % 3, (axis + 2) % 3
    for s in boxes:
        if s[o1 + 3] - EPS <= box[o1] or s[o1] + EPS >= box[o1 + 3] or s[o2 + 3] - EPS <= box[o2] or s[o2] + EPS >= box[o2 + 3]:
            continue
        if d > 0 and s[a] >= box[a + 3] - EPS:
            d = min(d, s[a] - box[a + 3])
        elif d < 0 and s[a + 3] <= box[a] + EPS:
            d = max(d, s[a + 3] - box[a])
    return d


def move(box, v):
    v = list(v)
    out = [0.0, 0.0, 0.0]
    order = [1] + ([2, 0] if abs(v[0]) < abs(v[2]) else [0, 2])
    for a in order:
        if v[a] == 0:
            continue
        d = collide(a, box, WORLD, v[a])
        box = tuple(box[k] + (d if k % 3 == a else 0) for k in range(6))
        out[a] = d
    return box, out


def inside(box):
    for s in WORLD:
        if all(s[k] + 1e-6 < box[k + 3] and box[k] < s[k + 3] - 1e-6 for k in range(3)):
            return s
    return None


def fly(x, y, z, vx, vy, vz, ticks=80, size=0.2):
    h = size / 2
    box = (x - h, y, z - h, x + h, y + size, z + h)
    v = (vx, vy, vz)
    for _ in range(ticks):
        v = (v[0], v[1] - 0.04, v[2])
        box, m = move(box, v)
        b = [abs(m[k] - v[k]) > 1e-5 for k in range(3)]
        v = tuple(-v[k] * 0.45 if b[k] else v[k] * (0.75 if any(b) else 1) for k in range(3))
        v = tuple(c * 0.98 for c in v)
        if inside(box):
            return box, "INSIDE " + str(inside(box))
    return box, None


fails = []
rows = []


def case(name, want_below, *args):
    box, err = fly(*args)
    below = box[1] < 0.5 - 1e-6
    ok = err is None and below == want_below
    rows.append(f"{'ok  ' if ok else 'FAIL'} {name}: ends at y {box[1]:.3f} ({'below the joists' if below else 'on them'}){' ' + err if err else ''}")
    if not ok:
        fails.append(name)


# 중앙 틈 5.5~10.5픽셀
case("gap centre, dropped", True, 0.5, 1.5, 0.5, 0, 0, 0)
case("gap across the block boundary (x 1.0), dropped", True, 1.0, 1.5, 0.5, 0, 0, 0)
case("beam centre, dropped", False, 0.25, 1.5, 0.5, 0, 0, 0)
case("box half over a flange's edge, dropped", False, 5.5 / 16 + 0.05, 1.5, 0.5, 0, 0, 0)
case("box just clear of the flange (0.01 px margin), dropped", True, 5.5 / 16 + 0.1 + 0.001, 1.5, 0.5, 0, 0, 0)
case("thrown down fast into a gap (0.8 a tick)", True, 0.5, 2.5, 0.5, 0, -0.8, 0)
case("thrown down fast onto a beam (0.8 a tick)", False, 0.75, 2.5, 0.5, 0, -0.8, 0)

# fast throws across the beams: never inside steel, whatever the speed; how many find a gap
random.seed(7)
n_in = n_through = 0
N = 3000
for i in range(N):
    vx = random.uniform(0.05, 2.0) * random.choice((-1, 1))
    vz = random.uniform(-0.3, 0.3)
    box, err = fly(random.uniform(-1.5, 2.5), random.uniform(1.0, 2.5), random.uniform(-1.5, 2.5), vx, random.uniform(-0.6, 0.2), vz, ticks=60)
    if err:
        n_in += 1
        fails.append(f"random throw {i}: {err}")
    elif box[1] < 0.5:
        n_through += 1
rows.append(f"{'ok  ' if n_in == 0 else 'FAIL'} {N} random throws across the joists (0.05 .. 2 blocks a tick): {n_in} ended inside steel, "
            f"{n_through} fell through a gap ({100 * n_through / N:.0f} %)")

# a point (a ray-cast throwable: lrtactical, Superb Warfare, TACZ) dropped straight down: through where no beam is
hits = sum(1 for i in range(1600) if any(s[0] < (i + 0.5) / 1600 < s[3] and s[2] < 0.5 < s[5] and s[4] > 0.5 for s in WORLD))
rows.append(f"info a vertical ray over one cell: {100 * (1600 - hits) / 1600:.1f} % of the cell's width passes (2 gaps, 10/16 = 62.5 %)")
print("\n".join(rows))
if fails:
    print("FAILED:", fails[:10])
    sys.exit(1)
