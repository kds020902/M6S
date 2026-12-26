"""Checks on the reinforced wall / hatch rework that need no game (2026-11-15). Reads the sources and the models in
the tree:
  - DeployClient's numbers for the two units are the ones tools/make_wallhatch_assets.py builds the models with;
  - the motion's phases are in order and Cues.REINFORCE's pieces sit on them;
  - the unit a deploy ends on is the finished block: the lever turned by the pose stack lands on the block's lever;
  - the hands' points on the unit (a port of DeployClient.contact) never jump, for every panel and hatch size;
  - no deploy changes the camera type, and the reinforcement is drawn without any scaling.
Usage: py -3.13 tools/validate_wallhatch.py
"""
import json, math, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "tools"))
import make_wallhatch_assets as G

J = os.path.join(ROOT, "src", "main", "java", "com", "portvalkyrie", "m6s")
A = os.path.join(ROOT, "src", "main", "resources", "assets", "m6s")
dc = open(os.path.join(J, "client", "DeployClient.java"), encoding="utf-8").read()
kit = open(os.path.join(J, "client", "KitClientExtensions.java"), encoding="utf-8").read()
cues = open(os.path.join(J, "siege", "Cues.java"), encoding="utf-8").read()
deploys = open(os.path.join(J, "siege", "Deploys.java"), encoding="utf-8").read()
bad = []


def check(ok, what):
    if not ok:
        bad.append(what)


def num(name):
    m = re.search(r"\b" + name + r" = (-?[\d.]+)f?( \* PX)?[,;]", dc)
    if not m:
        bad.append(f"DeployClient: no {name}")
        return float("nan")
    return float(m.group(1)) / (16 if m.group(2) else 1)


def model(name):
    return json.load(open(os.path.join(A, "models", "block", name + ".json"), encoding="utf-8"))


# ---- the numbers
C = {k: num(k) for k in ("LOWER", "PLACED", "GRIP", "TOP", "LEVER", "LOCK", "SETTLED", "LEAF_GAP", "BEAM_OUT", "RAM_Y", "LEVER_OFF",
                         "LEVER_LEN", "LEVER_Z", "BEAM_HALF", "KNOB_X", "LEVER_ARM", "PANEL_T", "BEAM_T", "TOP_Y", "FOLD", "CARRY_TILT",
                         "CARRY_OUT", "CARRY_UP", "CARRY_FAR")}
for k, v in (("BEAM_OUT", G.BEAM_OUT / 16), ("RAM_Y", G.RAM_Y / 16), ("LEVER_OFF", G.LEVER_OFF / 16), ("LEVER_LEN", G.LEVER_LEN / 16),
             ("LEVER_Z", G.LEVER_Z / 16), ("BEAM_HALF", G.BEAM_HALF), ("KNOB_X", G.KNOB_X), ("LEVER_ARM", G.LEVER_ARM),
             ("PANEL_T", G.PANEL_T / 16), ("BEAM_T", G.BEAM_T / 16), ("TOP_Y", G.TOP_Y / 16)):
    check(abs(C[k] - v) < 1e-6, f"DeployClient.{k} = {C[k]} but the models are built with {v}")
check(C["LEAF_GAP"] * 16 > max(G.RAIL_OUT, G.BRACE_OUT, 0.45), "a folded leaf's rails would stand through the leaf in front of it")
order = [0, C["LOWER"], C["PLACED"], C["GRIP"], C["TOP"], C["LEVER"], C["LOCK"], C["SETTLED"], 1]
check(order == sorted(order) and len(set(order)) == len(order), f"the phases are out of order: {order}")
check("WALL(40), FLOOR(40)" in deploys, "the reinforcement's server duration is no longer 40 ticks")
D = 40
m = re.search(r"REINFORCE\(new Cue\((\d+), M6S\.REINFORCE_CONTACT, 1f\), new Cue\((\d+), M6S\.REINFORCE_RISE, 1f\),.*?new Cue\((\d+), M6S\.REINFORCE_LOCK",
              cues, re.S)
check(m is not None, "Cues.REINFORCE: not contact, rise, lock")
if m:
    contact, rise, lock = (int(g) for g in m.groups())
    check(contact == round(C["PLACED"] * D), f"the contact piece is at tick {contact}, the unit is set down at {C['PLACED'] * D}")
    check(rise == round(C["GRIP"] * D), f"the rise piece is at tick {rise}, the unit starts to unfold at {C['GRIP'] * D}")
    check(rise + 16.8 <= C["LEVER"] * D, "the rise piece (0.84 s) runs past the hand reaching the lever")
    check(abs(lock + 3.6 - C["LOCK"] * D) <= 1, f"the lock piece's hit (0.18 s in, from tick {lock}) is not on LOCK ({C['LOCK'] * D})")
    print(f"cues: contact {contact}, rise {rise} (to {rise + 16.8:.1f}), lock {lock} (hit {lock + 3.6:.1f}); phases (ticks):",
          ", ".join(f"{k} {C[k] * D:g}" for k in ("LOWER", "PLACED", "GRIP", "TOP", "LEVER", "LOCK", "SETTLED")))

# ---- the sources
check("CameraHold" not in dc and "setCameraType" not in dc and "THIRD_PERSON" not in dc, "DeployClient still changes the camera type")
for fn in ("wall", "floor", "leaf", "ownHands", "arm"):
    # arm is package-visible since 2026-11-16: SetClient and SledgeClient draw their own arms with it
    i = dc.find(f"    static void {fn}(") if fn == "arm" else dc.find(f"    private static void {fn}(")
    check(i >= 0, f"DeployClient.{fn} is gone")
    body = dc[i:dc.find("\n    }\n", i)]
    check(".scale(" not in body, f"DeployClient.{fn} scales what it draws")
check("setXRot" not in dc and "xRotO" not in dc, "DeployClient writes the player's pitch")
check("event.setPitch(event.getPitch() + (want - event.getPitch())" in dc, "the view's lean is not worked out from the frame's own pitch")
check("RISE_FROM" not in kit and "wallRise" not in kit and "DeployClient.contact(" in kit, "KitClientExtensions: the third-person arms do not follow DeployClient.contact")
check("FirstPersonCompat" not in dc and "drawsHands" in dc, "DeployClient.drawsHands (First Person Model's stand-down) is gone")


# ---- the unit a deploy ends on is the finished block
def boxes(els):
    return sorted((tuple(round(v, 3) for v in e["from"]), tuple(round(v, 3) for v in e["to"])) for e in els)


def turned(e, f):
    pts = [f(x, y, z) for x in (e["from"][0], e["to"][0]) for y in (e["from"][1], e["to"][1]) for z in (e["from"][2], e["to"][2])]
    return (tuple(round(min(p[i] for p in pts), 3) for i in range(3)), tuple(round(max(p[i] for p in pts), 3) for i in range(3)))


for where, c in (("mid", 8.0), ("seam", 0.0)):
    px, py = c + G.LEVER_OFF, G.RAM_Y
    ghost = model(f"reinforced_ghost_ram_{where}")["elements"] + model(f"reinforced_ghost_lever_{where}")["elements"]
    n_bar = len(model(f"reinforced_ghost_ram_{where}")["elements"])
    up = [turned(e, lambda x, y, z: (px - (y - py), py + (x - px), z)) if i >= n_bar else (tuple(e["from"]), tuple(e["to"]))
          for i, e in enumerate(ghost)]           # the lever a quarter turn about z at its pivot: Axis.ZP 90
    check(sorted(up) == boxes(model(f"reinforced_ram_{where}_center")["elements"]),
          f"the wall's lever, thrown, is not the block's lever ({where})")
for size in (1, 2, 3):
    n = 16.0 * size
    gx, gz = (16, 16) if size == 3 else (0, 0)
    kx, kz = G.KNOB_X * n - gx, n / 2 - gz
    ghost = [turned(e, lambda x, y, z: (kx + (z - kz), y, kz - (x - kx))) for e in model(f"reinforced_ghost_hatch{size}_lever")["elements"]]
    # Axis.YP 90 takes -x to +z; the knob is square about the pivot and stays
    ghost = sorted(((a[0] + gx, a[1], a[2] + gz), (b[0] + gx, b[1], b[2] + gz)) for a, b in ghost)
    found = False
    for name, (col, row) in ({1: {"reinforced_floor": (0, 0)}, 2: {f"reinforced_floor_{q}": v for q, v in G.QUADS.items()},
                              3: {f"reinforced_floor3_{q}": v for q, v in G.PARTS3.items()}}[size]).items():
        lev = [e for e in model(name)["elements"] if e["faces"].get("up", {}).get("texture") in ("#l",) or
               (e["faces"].get("up", {}).get("texture") == "#b" and abs(e["from"][1] - (G.TOP_Y + G.BEAM_T)) < 1e-6 and e["to"][1] - e["from"][1] > 0.6)]
        if any(e["faces"]["up"]["texture"] == "#l" for e in lev):
            found = True
            cell = sorted((tuple(round(v + o, 3) for v, o in zip(e["from"], (16 * col, 0, 16 * row))),
                           tuple(round(v + o, 3) for v, o in zip(e["to"], (16 * col, 0, 16 * row)))) for e in lev)
            check(all(max(abs(p - q) for p, q in zip(a[0] + a[1], b[0] + b[1])) < 0.002 for a, b in zip(ghost, cell)) and len(ghost) == len(cell),
                  f"the {size} x {size} hatch's lever, thrown, is not the block's lever")
    check(found, f"the {size} x {size} hatch block has no lever")


# ---- the hands never jump (DeployClient.contact, ported)
def ease(x):
    x = max(0.0, min(1.0, x))
    return x * x * (3 - 2 * x)


def phase(t, a, b):
    return max(0.0, min(1.0, (t - a) / (b - a)))


def rise(t):
    return ease(phase(t, C["GRIP"], C["TOP"]))


def carried(t):
    return 1 - ease(phase(t, C["LOWER"], C["PLACED"]))


def kick(t):
    k = (t - C["LOCK"]) / 0.08
    return 0 if k < 0 or k > 1 else math.sin(k * math.pi)


def lerp(a, b, w):
    return tuple(p + (q - p) * w for p, q in zip(a, b))


def wall_contact(t, height, main, su):
    """(u, v, n) in the panel's frame"""
    r, c, k = rise(t), carried(t), 2 * height - 1
    v, n = 0.5 * k * r + 6.5 / 16, k * (C["LEAF_GAP"] * (1 - r) + 0.02 / 16 * min(1, (1 - r) * 50)) + C["BEAM_OUT"]
    a = math.radians(C["CARRY_TILT"] * c)
    beam = (su * 0.36, v * math.cos(a) - n * math.sin(a) + C["CARRY_UP"] * c, n * math.cos(a) + v * math.sin(a) + C["CARRY_OUT"] * c + 0.01)
    if t < C["TOP"]:
        return beam
    over = ease(phase(t, C["TOP"], C["LEVER"]))
    if not main:
        return lerp(beam, (su * 0.45, min(height - 0.45, 1.5) + 0.03, 0.06), over)
    la = math.radians(90 * ease(phase(t, C["LEVER"], C["LOCK"])))
    ram_row = height // 2 if height % 2 else height // 2 - 1
    pv = ram_row + (C["RAM_Y"] if height % 2 else C["RAM_Y"] + 0.5)
    tip = (C["LEVER_OFF"] + C["LEVER_LEN"] * math.cos(la), pv + C["LEVER_LEN"] * math.sin(la), -C["LEVER_Z"] + 0.04 + 0.03 * kick(t))
    p = lerp(beam, tip, over)
    return (p[0], p[1], p[2] + 0.12 * math.sin(math.pi * over))


def floor_contact(t, size, main, su, yaw, player):
    n = float(size)
    hb = C["BEAM_HALF"] * n
    w = (n / 2 - hb) / 3
    c = carried(t)
    y = math.radians(yaw)
    frm = (player[0] - math.sin(y) * 0.4, player[1] + 0.8, player[2] + math.cos(y) * 0.4)
    off = [f - o for f, o in zip(frm, (n / 2, 1 + C["TOP_Y"], n / 2))]
    far = math.hypot(off[0], off[2])
    if far > C["CARRY_FAR"]:
        off = [off[0] * C["CARRY_FAR"] / far, off[1], off[2] * C["CARRY_FAR"] / far]
    off = tuple(v * c for v in off)
    lx, lz = math.cos(y), math.sin(y)
    along = abs(lz) >= abs(lx)
    sg = lambda v: (v > 0) - (v < 0)
    side = sg(lz) * su if along else (1 if main else -1) * sg(math.cos(y))
    th = math.radians(C["FOLD"] * (1 - rise(t)))
    ridge = (off[0] + (n / 2 if along else n / 2 + sg(lx) * su * 0.26), off[1] + 1 + C["TOP_Y"] + w * math.sin(th) + C["PANEL_T"] + 0.02,
             off[2] + n / 2 + (side or su) * (hb + w * math.cos(th)))
    if not main or t < C["TOP"]:
        return ridge
    over = ease(phase(t, C["TOP"], C["LEVER"]))
    la = math.radians(90 * ease(phase(t, C["LEVER"], C["LOCK"])))
    tip = (off[0] + (C["KNOB_X"] - C["LEVER_ARM"] * math.cos(la)) * n, off[1] + 1 + C["TOP_Y"] + C["BEAM_T"] + 0.7 / 16 + 0.02 - 0.03 * kick(t),
           off[2] + n / 2 + C["LEVER_ARM"] * math.sin(la) * n)
    p = lerp(ridge, tip, over)
    return (p[0], p[1] + 0.12 * math.sin(math.pi * over), p[2])


def reach(f, step):
    """the furthest the point moves in one step of `step` ticks, over the whole deploy"""
    t, prev, top = C["LOWER"], None, 0.0
    while t <= 1.0:
        p = f(t)
        if prev:
            top = max(top, math.dist(p, prev))
        prev, t = p, t + step / D
    return top


worst = 0.0
runs = [(f"wall {h} high, {'main' if mn else 'off'} hand", lambda t, h=h, mn=mn, su=su: wall_contact(t, h, mn, su))
        for h in (1, 2, 3, 4, 5) for mn in (True, False) for su in (1, -1)]
runs += [(f"hatch {s} x {s}, yaw {yaw}, {'main' if mn else 'off'} hand", lambda t, s=s, mn=mn, su=su, yaw=yaw: floor_contact(t, s, mn, su, yaw, (-0.8, 1, 0.4)))
         for s in (1, 2, 3) for mn in (True, False) for su in (1, -1) for yaw in (0, 37, 90, 180, 265)]
for name, f in runs:
    # a path without a jump: a step a hundred times shorter moves the hand about a hundred times less
    coarse, fine = reach(f, 0.1), reach(f, 0.001)
    worst = max(worst, coarse / 0.1)
    check(fine < 0.03 * coarse + 1e-5, f"{name}: the hand jumps ({fine:.4f} blocks in a thousandth of a tick)")
print(f"hands: {len(runs)} paths without a jump; the fastest moves {worst:.2f} blocks a tick (3 high wall: "
      f"{max(reach(lambda t, mn=mn: wall_contact(t, 3, mn, 1), 0.1) for mn in (True, False)) / 0.1:.2f})")
for h in (2, 3, 4):       # the hands are on the beam the leaves are drawn at: the top leaf's foot and the beam's height agree
    for t in (C["PLACED"], 0.4, C["TOP"]):
        v = wall_contact(t, h, True, 1)[1]
        check(abs(v - (0.5 * (2 * h - 1) * rise(t) + 6.5 / 16)) < 1e-6, f"wall {h} high: the hands are off the beam at t {t}")
    check(abs(wall_contact(1.0, h, True, 1)[1] - ((h // 2 if h % 2 else h // 2 - 1) + (0 if h % 2 else 0.5) + (G.RAM_Y + G.LEVER_LEN) / 16)) < 1e-6,
          f"wall {h} high: the main hand does not end on the thrown lever's end")

print("\n".join(bad) if bad else "wall / hatch rework: all checks passed")
sys.exit(1 if bad else 0)
