"""The five gadgets' motions as pictures (called by gadgets5_preview.py): the same arithmetic as client/SetClient.java
and client/SledgeClient.java, with their key tables read from those sources. A stand-in player (plain boxes) stands at
the origin looking along +z (yaw 0); the world pictures look at the scene from the side, the first-person ones through
the player's eyes with the hand pass's arms (boxes) where SetClient.ownHands / SledgeClient.fist put them.
Nothing here is a recording of the game: it is the code's geometry, drawn outside it.
"""
import math, os
import numpy as np

P = None          # gadgets5_preview, set by run()
SC, SL, SV = {}, {}, {}
SKIN, SLEEVE = (196, 150, 120), (70, 84, 110)


def ease_out(x):
    x = max(0, min(1, x))
    return 1 - (1 - x) * (1 - x)


def ease(x):
    x = max(0, min(1, x))
    return x * x * (3 - 2 * x)


def phase(t, a, b):
    return max(0, min(1, (t - a) / (b - a)))


def kick(t, at):
    u = (t - at) / 3
    return 0 if u < 0 or u > 1 else math.sin(u * math.pi)


# ---------------------------------------------------------------- quaternions (x, y, z, w), as JOML
def q_axis(axis, deg):
    a = math.radians(deg) / 2
    v = {"x": (1, 0, 0), "y": (0, 1, 0), "z": (0, 0, 1)}[axis]
    return np.array([v[0] * math.sin(a), v[1] * math.sin(a), v[2] * math.sin(a), math.cos(a)])


def q_mul(a, b):
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return np.array([aw * bx + ax * bw + ay * bz - az * by, aw * by - ax * bz + ay * bw + az * bx,
                     aw * bz + ax * by - ay * bx + az * bw, aw * bw - ax * bx - ay * by - az * bz])


def q_slerp(a, b, t):
    d = float(np.dot(a, b))
    if d < 0:
        b, d = -b, -d
    if d > 0.9995:
        q = a + (b - a) * t
    else:
        th = math.acos(d)
        q = (math.sin((1 - t) * th) * a + math.sin(t * th) * b) / math.sin(th)
    return q / np.linalg.norm(q)


def q_mat(q):
    x, y, z, w = q
    m = np.eye(4)
    m[:3, :3] = [[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                 [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                 [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]]
    return m


def rot_to(d):
    """the turn that takes +y to d (Quaternionf.rotationTo(0, 1, 0, d))"""
    d = np.array(d) / np.linalg.norm(d)
    v = np.cross((0, 1, 0), d)
    s, c = np.linalg.norm(v), d[1]
    m = np.eye(4)
    if s < 1e-9:
        if c < 0:
            m[1, 1] = m[2, 2] = -1
        return m
    k = np.array([[0, -v[2], v[1]], [v[2], 0, -v[0]], [-v[1], v[0], 0]])
    m[:3, :3] = np.eye(3) + k + k @ k * ((1 - c) / (s * s))
    return m


# ---------------------------------------------------------------- SetClient, mirrored
KINDS = {"jammer": 0, "shield": 1, "cluster": 2}
TOTAL = {"jammer": 20, "shield": 18, "cluster": 20}
OUTK = {"jammer": "JAM_OUT", "shield": "SH_OUT", "cluster": "CL_OUT"}


class Ctx:
    def __init__(self, kind, k, origin):
        self.kind, self.k, self.origin = kind, k, np.array(origin, float)
        self.offset, self.rot = np.zeros(3), np.array([0, 0, 0, 1.0])
        self.ant, self.handles, self.lever, self.open, self.feet, self.pins, self.spin, self.hands, self.on = [1] * 4, 0, 1, 1, 1, 1, 90, 0, True

    def local(self):
        if self.kind == "cluster":
            return P.mul(P.T(0, 0, -0.03), P.S(0.8), P.T(-0.5, -0.5, -7 / 16))
        return P.T(-0.5, 0, -0.5)

    def matrix(self):
        return P.mul(P.T(*self.origin), P.T(*self.offset), q_mat(self.rot), self.local())

    def point(self, p):
        return (self.matrix() @ np.array([p[0] / 16, p[1] / 16, p[2] / 16, 1]))[:3]

    def quads(self):
        M = self.matrix()
        if self.kind == "jammer":
            return P.jammer(M, self.ant, self.handles, self.lever, self.on, self.on)
        if self.kind == "shield":
            return P.shield(M, self.open, self.feet)
        return P.cluster(M, self.pins, self.spin, 0, self.on)


def carry(ctx, player, yaw, crouch, c, rise, there):
    if c <= 0:
        ctx.rot = there
        return
    i = KINDS[ctx.kind]
    up = (SC["CARRY_UP_LOW"][i] if crouch else SC["CARRY_UP"][i]) - SC["CARRY_RISE"] * (1 - rise)
    a = math.radians(yaw)
    hands = np.array(player) + (-math.sin(a) * SC["CARRY_AHEAD"][i], up, math.cos(a) * SC["CARRY_AHEAD"][i])
    ctx.offset = (hands - ctx.origin) * c
    here = q_mul(q_axis("y", -yaw), q_axis("x", SC["JAM_TIP"])) if i == 0 else q_axis("y", 180 - yaw)
    ctx.rot = q_slerp(there, here, c)


def setting(kind, k, origin, there, player=(0, 0, 0), yaw=0, crouch=False):
    c = Ctx(kind, k, origin)
    total, out = TOTAL[kind], SC[OUTK[kind]]
    rise = ease_out(phase(k, out, out + SC["RISE"]))
    if kind == "jammer":
        c.ant = [P.track(SC["JAM_ANT"], k - SC["JAM_ANT_GAP"] * i) for i in range(4)]
        c.handles, c.lever, c.on = P.track(SC["JAM_HANDLES"], k), P.track(SC["JAM_LEVER"], k), k >= SC["JAM_ON"]
        carry(c, player, yaw, crouch, P.track(SC["JAM_CARRY"], k), rise, there)
        back = SC["JAM_BACK"]
    elif kind == "shield":
        c.open, c.feet = P.track(SC["SH_OPEN"], k), P.track(SC["SH_FEET"], k)
        carry(c, player, yaw, crouch, P.track(SC["SH_CARRY"], k), rise, there)
        back = SC["SH_BACK"]
    else:
        c.pins, c.spin, c.on = P.track(SC["CL_PINS"], k), P.track(SC["CL_SPIN"], k), k >= SC["CL_ARMED"]
        carry(c, player, yaw, crouch, P.track(SC["CL_CARRY"], k), rise, there)
        back = SC["CL_BACK"]
    c.hands = ease_out(phase(k, out, out + 1.5)) * (1 - ease(phase(k, back, total)))
    return c


def jam_pick(k, origin, there, player, yaw, crouch):
    c = Ctx("jammer", k, origin)
    c.mode = "pick"
    c.ant = [P.track(SC["JAM_PICK_ANT"], k - SC["JAM_ANT_GAP"] * (3 - i)) for i in range(4)]
    c.handles, c.lever, c.on = P.track(SC["JAM_PICK_HANDLES"], k), P.track(SC["JAM_PICK_LEVER"], k), k < SC["JAM_PICK_OFF"]
    carry(c, player, yaw, crouch, P.track(SC["JAM_PICK_LIFT"], k), 1, there)
    c.hands = ease_out(phase(k, 0, 2))
    return c


def shield_fold(k, origin, there, player, yaw, crouch):
    c = Ctx("shield", k, origin)
    c.open, c.feet = P.track(SC["SH_FOLD_OPEN"], k), P.track(SC["SH_FOLD_FEET"], k)
    carry(c, player, yaw, crouch, P.track(SC["SH_FOLD_LIFT"], k), 1, there)
    c.hands = 1 - ease(phase(k, SC["SH_FOLD"] - 2, SC["SH_FOLD"]))
    return c


def jammer_grip(right, handles):
    h, g = P.RIG["JAM_HANDLE_PIVOT"], P.RIG["JAM_HANDLE_GRIP"]
    a = math.radians(P.G5["JAM_HANDLE_REST"] + (P.G5["JAM_HANDLE_CARRY"] - P.G5["JAM_HANDLE_REST"]) * handles)
    ln = h[0] - g[0]
    x, y = h[0] - ln * math.cos(a), h[1] + ln * math.sin(a)
    return [16 - x if right else x, y, g[2]]


def jammer_lever(lever):
    p, t = P.RIG["JAM_LEVER_PIVOT"], P.RIG["JAM_LEVER_TIP"]
    a = math.radians(90 * (1 - lever))
    ln = t[1] - p[1]
    return [p[0], p[1] + ln * math.cos(a), p[2] + ln * math.sin(a)]


def shield_point(right, open_, x, y, z):
    hinge = P.RIG["SHIELD_HINGE_R"] if right else P.RIG["SHIELD_HINGE_L"]
    a = math.radians((-90 if right else 90) * (1 - open_))
    dx, dz = (16 - x if right else x) - hinge[0], z - hinge[1]
    return [hinge[0] + dx * math.cos(a) + dz * math.sin(a), y, hinge[1] - dx * math.sin(a) + dz * math.cos(a)]


def lerp(a, b, t):
    return np.array(a) + (np.array(b) - np.array(a)) * t


def contact(c, right, main=None):
    """SetClient.contact for a right-handed player"""
    main = right if main is None else main
    k = c.k
    if c.kind == "jammer":
        grip = c.point(jammer_grip(not right, c.handles))
        if getattr(c, "mode", "") == "pick":
            if right:
                return lerp(c.point(jammer_lever(c.lever)), grip, ease(phase(k, 5, 10)))
            return lerp(c.point([10.4, 2.7, 8.6]), grip, ease(phase(k, 8, 11)))
        if right:
            return lerp(grip, c.point(jammer_lever(c.lever)), ease(phase(k, 11, 13.5)))
        return lerp(grip, c.point([10.4, 2.7, 8.6]), ease(phase(k, 12, 13.5)))
    if c.kind == "shield":
        return c.point(shield_point(right, c.open, -1.45, 11, 9.6))
    side = c.point([12.2 if right else 3.8, 8, 9.4])
    if not main:
        return side
    a = math.radians(c.spin + (-30 if right else 210))
    return lerp(side, c.point([8 + 1.7 * math.cos(a), 8 + 1.7 * math.sin(a), 13.2]), ease(phase(k, 10.5, 12)))


# ---------------------------------------------------------------- the stand-in player and the cameras
def dummy(player, yaw, crouch, targets):
    """boxes for a player (px): legs, body, head, and each arm from its shoulder toward its target"""
    B = P.mul(P.T(*player), P.R("y", -yaw))
    top = 22 if crouch else 24
    qs = P.solid((-4, 0, -2), (4, 12, 2), (50, 56, 70), B) + P.solid((-4, 12, -2), (4, top, 2), SLEEVE, B)
    qs += P.solid((-4, top, -4), (4, top + 8, 4), SKIN, B)
    a = math.radians(yaw)
    fx, fz = -math.sin(a), math.cos(a)
    for sr, to in ((1, targets[0]), (-1, targets[1])):
        sh = np.array(player) + (-fz * 0.31 * sr, 1.1 if crouch else 1.38, fx * 0.31 * sr)
        d = (np.array(to) - sh) if to is not None else np.array([0, -1, 0.0])
        M = P.mul(P.T(*sh), rot_to(d))
        qs += P.solid((-2, 0, -2), (2, 12, 2), SKIN, M)
    return qs


def marks(points):
    qs = []
    for p, col in zip(points, ((255, 80, 80), (80, 160, 255))):
        if p is not None:
            qs += P.solid((-0.6, -0.6, -0.6), (0.6, 0.6, 0.6), col, P.T(*p))
    return qs


def eye_view(player, yaw, pitch, crouch):
    eye = np.array(player) + (0, 1.27 if crouch else 1.62, 0)
    return P.mul(P.R("x", pitch), P.R("y", yaw + 180), P.T(*(-eye))), eye


def fp_arms(view, points, weight, spread=0.0):
    """SetClient.ownHands: each arm's hand on its point as seen, an arm's reach away (the world and the hand pass taken
    as the same field of view), coming in from below; the boxes are in the camera's own space"""
    qs = []
    for sx, w in ((1, points[0]), (-1, points[1])):
        at = np.array([sx * 0.4, -0.8, -0.42])
        if w is not None and weight > 0:
            v = view @ np.array([w[0], w[1], w[2], 1])
            if -v[2] > 0.1:
                depth = max(0.34, min(0.62, -v[2]))
                at = lerp(at, [v[0] / -v[2] * depth + sx * spread, v[1] / -v[2] * depth, -depth], weight)
        d = at - np.array([sx * 0.36, -0.66, 0.2])
        M = P.mul(P.T(*at), rot_to(d))
        qs += P.solid((-2, -11.5, -2), (2, -4, 2), SLEEVE, M) + P.solid((-2, -4, -2), (2, 0.5, 2), SKIN, M)
    return qs


def to_camera(qs, view):
    return [(np.c_[pts, np.ones(4)] @ view.T[:, :3], t, uv, b) for pts, t, uv, b in qs]


def fp(qs_world, view, arms):
    return P.render(to_camera(qs_world, view) + arms, 400, 225, np.eye(4), proj=70)


def floor(y=0, z0=-1, z1=4):
    return P.solid((-40, y * 16 - 1, z0 * 16), (40, y * 16, z1 * 16), (92, 78, 60))


def wall(z):
    return P.solid((-40, 0, z * 16), (40, 48, z * 16 + 16), (150, 140, 120))


# ---------------------------------------------------------------- the sheets
def set_sheets():
    side = P.ortho(125, 18, (0.2, 0.8, 0.8))
    # the jammer: standing, looking down at a spot 1.3 ahead
    spot, there = (0.25, 0, 1.3), q_axis("y", 0)
    cells, fpc = [], []
    for k in (3, 5, 8, 10, 12, 13.5, 15, 16.5, 20):
        c = setting("jammer", k, spot, there)
        pts = [contact(c, True), contact(c, False)]
        live = [p if c.hands > 0.3 else None for p in pts]
        cells.append((f"jammer set, tick {k}", P.render(floor() + c.quads() + dummy((0, 0, 0), 0, False, live) + marks(pts), 300, 260, side, scale=120)))
        view, _ = eye_view((0, 0, 0), 0, 50, False)
        fpc.append((f"jammer set, own view, tick {k}", fp(floor() + c.quads(), view, fp_arms(view, pts, c.hands, SC["HAND_SPREAD"]))))
    P.sheet("jammer_set_world", cells, 3, 300, 260)
    P.sheet("jammer_set_first_person", fpc, 3, 400, 225)
    cells, fpc = [], []
    for k in (0, 3, 5, 8, 11, 14, 17, 20):
        c = jam_pick(k, spot, there, (0, 0, 0), 0, True)
        pts = [contact(c, True), contact(c, False)]
        cells.append((f"jammer pick-up, tick {k}", P.render(floor() + c.quads() + dummy((0, 0, 0), 0, True, pts) + marks(pts), 300, 260, side, scale=120)))
        view, _ = eye_view((0, 0, 0), 0, 45, True)
        fpc.append((f"jammer pick-up, own view, tick {k}", fp(floor() + c.quads(), view, fp_arms(view, pts, c.hands, SC["HAND_SPREAD"]))))
    P.sheet("jammer_pick_world", cells, 4, 300, 260)
    P.sheet("jammer_pick_first_person", fpc, 4, 400, 225)
    # (the deployable shield is its original mesh since 2026-11-16: tools/shield_mesh_preview.py draws it)
    # the cluster charge: on a wall 1.3 ahead, at chest height
    spot, there = (0, 1.35, 1.3 - 0.03), q_axis("y", -180)
    side3 = P.ortho(120, 12, (0.1, 1.2, 0.7))
    cells, fpc = [], []
    for k in (3, 6, 10, 11.5, 14, 16.5, 20):
        c = setting("cluster", k, spot, there)
        pts = [contact(c, True), contact(c, False)]
        live = [p if c.hands > 0.3 else None for p in pts]
        cells.append((f"cluster set, tick {k}", P.render(floor() + wall(1.3) + c.quads() + dummy((0, 0, 0), 0, False, live) + marks(pts), 300, 280, side3, scale=110)))
        view, _ = eye_view((0, 0, 0), 0, 10, False)
        fpc.append((f"cluster set, own view, tick {k}", fp(wall(1.3) + c.quads(), view, fp_arms(view, pts, c.hands, SC["HAND_SPREAD"]))))
    M = P.mul(P.T(*spot), q_mat(there), P.T(0, 0, -0.03), P.S(0.8), P.T(-0.5, -0.5, -7 / 16))
    close = P.ortho(140, 15, (0, 1.35, 1.2))
    for lab, spin, sink, kk in (("waiting", 90, 0, 0), ("drilling, 1 s in", 90 + 20 * G["DRILL_SPIN"], 20 / 60, 0), ("drilling, through", 90 + 60 * G["DRILL_SPIN"], 1, 0),
                                ("firing: a launch's jolt", 90 + G["SHOT_TURN"] * 0.6, 0, G["SHOT_KICK"])):
        qs = P.quads("item/cluster_charge_placed", M) + P.quads("item/cluster_charge_pins", M)
        qs += P.quads("item/cluster_charge_drum", P.mul(M, P.T(0, 0, (kk - P.RIG["CLUSTER_SINK"] * sink) / 16), P.about("z", spin, [8, 8, 8])))
        qs += P.quads("item/cluster_charge_light", M, True)
        cells.append(("cluster on the wall: " + lab, P.render(wall(1.3) + qs, 300, 280, close, scale=330)))
    P.sheet("cluster_set_world", cells, 4, 300, 280)
    P.sheet("cluster_set_first_person", fpc, 4, 400, 225)


def item_in_hand(name, extra=np.eye(4)):
    """vanilla's first-person held item: its place, the model's own display transform, the model about its middle"""
    d = P.load("item/" + name)["display"]["firstperson_righthand"]
    r, t, s = d["rotation"], d["translation"], d["scale"][0]
    return P.mul(extra, P.T(t[0] / 16, t[1] / 16, t[2] / 16), P.R("x", r[0]), P.R("y", r[1]), P.R("z", r[2]), P.S(s), P.T(-0.5, -0.5, -0.5))


def held_sheet():
    base = P.T(0.56, -0.52, -0.72)
    cells = []
    for name in ("jammer_held", "cluster_charge_held"):
        cells.append((name + " in the first-person hand", P.render(P.quads("item/" + name, item_in_hand(name, base)), 400, 225, np.eye(4), proj=70)))
    for low in (0.5, 1.0):
        M = P.mul(P.T(0.56, -0.52 - 0.8 * low * low, -0.72), P.R("x", -12 * low))
        cells.append((f"jammer going down, {low:.1f}", P.render(P.quads("item/jammer_held", item_in_hand("jammer_held", M)), 400, 225, np.eye(4), proj=70)))
    P.sheet("held_first_person", cells, 3, 400, 225)


def sledge_pose(k, floor_, draw=0, equip=0):
    top, strike, impact, settle, end = SL["TOP_AT"], SL["STRIKE_AT"], SV["IMPACT"], SL["SETTLE"], SV["TICKS"]
    rest = SL["FP_REST"]
    f, jolt = list(rest), 0
    if k >= 0:
        a, b = (SL["FP_FLOOR_TOP"], SL["FP_FLOOR_HIT"]) if floor_ else (SL["FP_WALL_TOP"], SL["FP_WALL_HIT"])
        if k < top:
            f = lerp(rest, a, ease(k / top))
        elif k < strike:
            f = lerp(a, b, -0.07 * math.sin(math.pi * phase(k, top, strike)))
        elif k < impact:
            u = phase(k, strike, impact)
            f = lerp(a, b, u * u)
        elif k < settle:
            f = np.array(b)
        else:
            f = lerp(b, rest, ease(phase(k, settle, end)))
        jolt = kick(k, impact)
    M = P.mul(P.T(0.56, -0.52 - 0.6 * equip - SL["DRAW_DROP"] * draw, -0.72), P.T(f[0], f[1] + 0.05 * jolt, f[2]),
              P.R("x", f[3] + 8 * jolt - SL["DRAW_TIP"] * draw), P.R("y", f[4]), P.R("z", f[5]))
    if k < 0 or k >= impact:
        slide = 0
    elif k < top:
        slide = ease(k / top)
    else:
        slide = 1 - phase(k, strike, impact) ** 2
    return item_in_hand("sledgehammer_held", M), slide


def sledge_frame(k, floor_, draw=0):
    M, slide = sledge_pose(k, floor_, draw)
    qs = P.quads("item/sledgehammer_held", M)
    high = P.RIG["SLEDGE_GRIP_HIGH"] + (P.RIG["SLEDGE_GRIP_TOP"] - P.RIG["SLEDGE_GRIP_HIGH"]) * slide
    sh, fist = SL["FP_SHOULDER"], SL["FP_FIST"]
    for sx, y in ((1, P.RIG["SLEDGE_GRIP_LOW"]), (-1, high)):
        g = (M @ np.array([0.5, y / 16, 0.5, 1]))[:3]
        d = g - np.array([sx * sh[0], sh[1], sh[2]])
        d /= np.linalg.norm(d)
        A = P.mul(P.T(*(g + d * fist)), rot_to(d))
        qs += P.solid((-2, -11.5, -2), (2, -4, 2), SLEEVE, A) + P.solid((-2, -4, -2), (2, 0.5, 2), SKIN, A)
    return P.render(qs, 400, 225, np.eye(4), proj=70)


def sledge_sheet():
    cells = [(f"draw, {int(round((1 - d) * 100))}% up", sledge_frame(-1, False, d)) for d in (0.85, 0.45, 0.12)]
    cells.append(("ready (the carry)", sledge_frame(-1, False)))
    for k in (1.5, 3.5, 4.5, 5.5, 6, 6.8, 8.5):
        cells.append((f"wall swing, tick {k}" + (" (contact)" if k == 6 else ""), sledge_frame(k, False)))
    for k in (2, 3.5, 5.5, 6, 8.5):
        cells.append((f"floor swing, tick {k}" + (" (contact)" if k == 6 else ""), sledge_frame(k, True)))
    P.sheet("sledge_first_person", cells, 4, 400, 225)


G = {}


def run(preview):
    global P
    P = preview
    SC.update(P.java_floats(os.path.join(P.SRC, "client", "SetClient.java")))
    SL.update(P.java_floats(os.path.join(P.SRC, "client", "SledgeClient.java")))
    SV.update(P.java_floats(os.path.join(P.SRC, "siege", "Sledge.java")))
    G.update(P.java_floats(os.path.join(P.SRC, "client", "GadgetRenderer.java")))
    held_sheet()
    sledge_sheet()
    set_sheets()
