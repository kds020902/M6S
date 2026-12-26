import re
"""Check every m6s block and item has its blockstate, models, textures and names, and the sounds resolve.
Usage: m6s_audit.py build/libs/m6s-1.0.0.jar
"""
import json, sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
names = set(z.namelist())
NS = "m6s"
A = f"assets/{NS}/"
wood = ["drywall_white", "drywall_cream", "drywall_sage", "drywall_blue", "wallpaper_red", "wallpaper_green", "siding_white",
        "siding_blue", "floor_oak", "floor_walnut", "wood_hatch"]
conc = ["concrete_wall", "brick_wall", "cinder_wall"]
solid = ["siding_white_solid", "siding_blue_solid", "brick_wall_solid", "drywall_white_solid", "drywall_cream_solid", "drywall_sage_solid", "drywall_blue_solid", "wallpaper_red_solid", "wallpaper_green_solid"]
outer = ["outer_brick_cream", "outer_siding_white", "outer_stucco_cream", "outer_stucco_white", "outer_stone_cream"]
cctv = ["cctv", "cctv_pole", "cctv_arm"]     # the security camera and what it hangs from (tools/make_cctv_assets.py)
blocks = wood + conc + solid + outer + ["barricade", "reinforced_wall", "deploy_shield", "gate_panel", "front_door", "floor_joists"] + cctv
pilot = ["pilot_drywall"]    # 2026-11-17, PILOT ONLY: the thin soft wall (siege/softwall), drawn by its block entity
blocks += pilot
items = wood + conc + solid + outer + cctv + ["barricade", "reinforced_wall", "gate_panel", "front_door", "floor_joists", "breach_charge", "hard_breach", "cluster_charge", "reinforcement",
                       "barricade_kit", "shield_kit", "proximity_mine", "trap", "hostage_spawn_egg", "drone", "rappel", "sledgehammer", "jammer",
                       "adrenal_surge"]
items += ["pilot_drywall", "pilot_drywall_reinforced"]
probs = []
SIEGE_SOUNDS = ["reinforce_contact", "reinforce_rise", "reinforce_lock", "barricade_slap", "barricade_unfold", "barricade_shot1", "barricade_shot2",
                "barricade_knock", "hard_install_contact", "hard_install_set", "hard_install_corner1", "breach_install", "breach_press", "breach_trigger", "cluster_stick", "cluster_arm", "cluster_launch",
                "cluster_bomblet", "drone_throw", "drone_land", "drone_jammed", "c4_blast", "gadget_draw", "c4_idle"]


def model(ref):
    ns, _, path = ref.partition(":") if ":" in ref else ("minecraft", "", ref)
    if ns != NS:
        return
    p = f"{A}models/{path}.json"
    if p not in names:
        probs.append(f"missing model {ref}")
        return
    m = json.loads(z.read(p))
    for k, t in m.get("textures", {}).items():
        tns, _, tp = t.partition(":") if ":" in t else ("minecraft", "", t)
        if not t.startswith("#") and tns == NS and f"{A}textures/{tp}.png" not in names:
            probs.append(f"{ref}: missing texture {t}")
    for part in [m.get("base")] + list(m.get("perspectives", {}).values()):
        if part:
            for t in part.get("textures", {}).values():
                tns, _, tp = t.partition(":")
                if tns == NS and f"{A}textures/{tp}.png" not in names:
                    probs.append(f"{ref}: missing texture {t}")
            if "parent" in part:
                model(part["parent"])
    if "parent" in m:
        model(m["parent"])
    for o in m.get("overrides", []):
        model(o["model"])
    tex = dict(m.get("textures", {}))
    par = m.get("parent")
    while par and par.startswith(NS + ":"):
        pm = json.loads(z.read(f"{A}models/{par.split(':')[1]}.json"))
        tex = {**pm.get("textures", {}), **tex}
        par = pm.get("parent")
    for e in m.get("elements", []):
        for fn, fc in e["faces"].items():
            if fc["texture"].startswith("#") and fc["texture"][1:] not in tex:
                probs.append(f"{ref}: face {fn} uses undefined {fc['texture']}")
            if any(not (-1e-6 <= u <= 16 + 1e-6) for u in fc.get("uv", [0, 0, 16, 16])):
                probs.append(f"{ref}: face {fn} uv out of the sprite {fc['uv']}")
        r = e.get("rotation")
        if r and r["angle"] not in (-45, -22.5, 0, 22.5, 45):
            probs.append(f"{ref}: rotation {r['angle']}")


for b in blocks:
    p = f"{A}blockstates/{b}.json"
    if p not in names:
        probs.append(f"missing blockstate {b}")
        continue
    bsd = json.loads(z.read(p))
    for k, v in bsd.get("variants", {}).items():
        model(v["model"])
    seen_models = set()
    for part in bsd.get("multipart", []):
        for ap in (part["apply"] if isinstance(part["apply"], list) else [part["apply"]]):
            if ap["model"] not in seen_models:
                seen_models.add(ap["model"])
                model(ap["model"])
    if b in outer:
        sides = {s2: {w["when"][s2] for w in bsd["multipart"] if "when" in w and s2 in w["when"]} for s2 in ("north", "east", "south", "west")}
        if any(v != {"true", "false"} for v in sides.values()) or len(bsd["multipart"]) != 9:
            probs.append(f"{b}: multipart does not cover every face both ways")
# the reinforced wall and hatch (tools/make_wallhatch_assets.py): every piece DeployClient moves has its model (the
# wall's half-cell leaves, anchor heads and crosses by part and side, the lock bar and lever; the hatch unit's beam,
# six panels, lever, bolts and tips at each size); the finished cells are cut from the same shapes; nothing of the old
# square design is left, and no 1024 px original is in the jar
RW_PARTS, RW_SIDES = ("bottom", "middle", "top"), ("single", "left", "right", "inner", "left_pair")
HATCH_PIECES = ["beam", "bolts", "lever", "tips"] + [f"panel_{k}{j}" for k in "ns" for j in range(3)]
ghosts = ["ram_mid", "ram_seam", "lever_mid", "lever_seam"] + [f"hatch{n}_{k}" for n in (1, 2, 3) for k in HATCH_PIECES] +          [f"{k}_{p}_{sd}" for k in ("heads", "crosses") for p in RW_PARTS for sd in RW_SIDES] +          [f"leaf_{p}_{sd}_{h}" for p in RW_PARTS for sd in RW_SIDES for h in ("lo", "hi")]
for g in ghosts:
    model(f"{NS}:block/reinforced_ghost_{g}")
have = {n[len(f"{A}models/block/reinforced_ghost_"):-5] for n in names if n.startswith(f"{A}models/block/reinforced_ghost_")}
if have != set(ghosts):
    probs.append(f"reinforced ghosts: not the set DeployClient draws ({sorted(have ^ set(ghosts))[:6]})")
bs = json.loads(z.read(f"{A}blockstates/reinforced_wall.json"))["multipart"]
if len(bs) != 91:
    probs.append(f"reinforced_wall has {len(bs)} multipart parts, want 91")
rw_states = [(f, p, sd) for f in ("north", "east", "south", "west") for p in RW_PARTS for sd in RW_SIDES]
for f, p, sd in rw_states:
    if sum(1 for w in bs if w["when"] == {"facing": f, "part": p, "side": sd}) != 1:
        probs.append(f"reinforced_wall: no cell for {f}/{p}/{sd}")
for p in RW_PARTS:
    for sd in RW_SIDES:
        full = json.loads(z.read(f"{A}models/block/reinforced_wall_{p}_{sd}.json"))["elements"]
        cut = [e for h in ("lo", "hi") for e in json.loads(z.read(f"{A}models/block/reinforced_ghost_leaf_{p}_{sd}_{h}.json"))["elements"][1:]]
        cut += [e for k in ("heads", "crosses") for e in json.loads(z.read(f"{A}models/block/reinforced_ghost_{k}_{p}_{sd}.json"))["elements"]
                if e["to"][0] - e["from"][0] > 0.05]
        if sorted(json.dumps(e, sort_keys=True) for e in full[1:]) != sorted(json.dumps(e, sort_keys=True) for e in cut):
            probs.append(f"reinforced_wall_{p}_{sd}: the finished cell is not its deploy pieces put together")
        if p != "top" and not any(e["from"][1] == 8 and e["to"][1] == 9 and e["to"][0] - e["from"][0] == 16 for e in full):
            probs.append(f"reinforced_wall_{p}_{sd}: no brace half way up")
        if (p == "top") != any(e["from"][1] == 13 and e["to"][1] == 16 and e["from"][2] < -2 for e in full):
            probs.append(f"reinforced_wall_{p}_{sd}: the top beam is on the top cell only")
for n in (1, 2, 3):
    cells = {1: ["reinforced_floor"], 2: [f"reinforced_floor_{q}" for q in ("nw", "ne", "sw", "se")],
             3: [f"reinforced_floor3_{q}" for q in ("nw", "n", "ne", "w", "c", "e", "sw", "s", "se")]}[n]
    area = 0.0
    for c in cells:
        for e in json.loads(z.read(f"{A}models/block/{c}.json"))["elements"]:
            if abs(e["from"][1] - 16.02) < 1e-6 and e["faces"].get("up", {}).get("texture") == "#p":   # the beam and the panels, flat
                area += (e["to"][0] - e["from"][0]) * (e["to"][2] - e["from"][2])
    if abs(area - (16 * n) ** 2) > 0.5:
        probs.append(f"reinforced hatch {n} x {n}: its beam and panels cover {area:.1f} px2 of {(16 * n) ** 2}")
    for k in ("top", "bottom"):
        t = z.read(f"{A}textures/block/reinforced_hatch_{k}_{n}.png")
        if int.from_bytes(t[16:20], "big") != 32 * n or int.from_bytes(t[20:24], "big") != 32 * n:
            probs.append(f"reinforced_hatch_{k}_{n}.png is not {32 * n} px")
for n in sorted(names):
    if n.startswith(f"{A}textures/block/reinforced_") and n.endswith(".png"):
        t = z.read(n)
        if max(int.from_bytes(t[16:20], "big"), int.from_bytes(t[20:24], "big")) > 96:
            probs.append(f"{n}: larger than a 3 x 3 unit at 32 px a block (an original?)")
for old in ("reinforced_ghost_base", "reinforced_ghost_floor_big", "reinforced_floor_ram_single", "reinforced_ghost_panel_top_single"):
    if f"{A}models/block/{old}.json" in names:
        probs.append(f"old reinforced model left: {old}")
for old in ("reinforced_slats_middle", "reinforced_back_middle", "reinforced_floor_top", "reinforced_hatch_big", "reinforced_hatch_big3"):
    if f"{A}textures/block/{old}.png" in names:
        probs.append(f"old reinforced texture left: {old}")
wh = json.loads(z.read(f"{A}blockstates/wood_hatch.json"))["variants"]
if len(wh) != 80 or not all("size=" in k for k in wh):
    probs.append(f"wood_hatch has {len(wh)} variants")
gp = json.loads(z.read(f"{A}blockstates/gate_panel.json"))["variants"]
if len(gp) != 128 or len({v["model"] for v in gp.values()}) != 32:
    probs.append(f"gate_panel has {len(gp)} variants")
fd = json.loads(z.read(f"{A}blockstates/front_door.json"))["variants"]
if len(fd) != 16:
    probs.append(f"front_door has {len(fd)} variants")
# the five gadgets reworked on 2026-11-16 (tools/make_gadgets5_assets.py): every part client/G5 draws has its model, the
# gas grenade has its own bedrock model, nothing of the old shapes is left (the shield: its original mesh, checked below)
for g in ("jammer_body", "jammer_antenna", "jammer_handle_l", "jammer_handle_r", "jammer_lever", "jammer_screen_off", "jammer_screen_on",
          "jammer_placing", "cluster_charge_placed", "cluster_charge_pins", "cluster_charge_drum", "cluster_charge_light", "cluster_charge_held",
          "cluster_charge_placing", "cluster_drill_tip", "gas_canister", "gas_canister_light", "sledgehammer_held"):
    model(f"{NS}:item/{g}")
for old in ["models/block/deploy_shield_ghost_plate.json", "models/block/deploy_shield_ghost_leg.json", "models/item/jammer_placed.json",
            "models/item/shield_kit_held.json", "models/item/shield_kit_placing.json"] \
        + [f"models/block/deploy_shield_ghost_{g}.json" for g in ("spine", "leaf_l", "leaf_r", "foot_l", "foot_r")] \
        + [f"models/block/deploy_shield_{g}.json" for g in ("lower", "upper", "lower_diagonal", "upper_diagonal")] \
        + [f"textures/block/g5_shield_{g}.png" for g in ("front", "back", "frame", "grip")]:
    if A + old in names:
        probs.append(f"an old gadget model is still there: {old}")
if f"{A}geo_models/throwable/gas_grenade_geo.json" not in names:
    probs.append("the gas grenade's own model is missing")
else:
    gd = json.loads(z.read(f"{A}display/throwable/gas_grenade.json"))
    gb = {b["name"] for b in json.loads(z.read(f"{A}geo_models/throwable/gas_grenade_geo.json"))["minecraft:geometry"][0]["bones"]}
    if gd["model"] != f"{NS}:throwable/gas_grenade_geo" or gd["animation"] != "lrtactical:throwable/smoke_grenade" or gd["state_machine"] != "lrtactical:default_grenade_state_machine":
        probs.append("the gas grenade's display does not use its own model with the pack's animation and state machine")
    if not {"root", "r", "l", "righthand", "lefthand", "righthand_pos", "lefthand_pos", "grenade", "ring", "main", "camera"} <= gb:
        probs.append("the gas grenade's model lacks a bone the pack's animation moves")
for it_, ov in (("jammer", {"placing"}), ("shield_kit", set()), ("cluster_charge", {"placing", "detonator"})):
    got = {k.split(":")[1] for o in json.loads(z.read(f"{A}models/item/{it_}.json")).get("overrides", []) for k in o["predicate"]}
    if got != ov:
        probs.append(f"{it_}: overrides {sorted(got)}, want {sorted(ov)}")
# ---- the original meshes (tools/make_mesh_assets.py -> assets/m6s/meshes/*.m6mesh, drawn by client/mesh), 2026-11-16
def read_mesh(name):
    """a .m6mesh from the jar, checked as client/mesh/Meshes reads it: {materials, parts, points, min, max} or None"""
    import struct
    path = f"{A}meshes/{name}.m6mesh"
    if path not in names:
        probs.append(f"mesh {name}: missing {path}")
        return None
    d = z.read(path)
    o = [0]

    def take(fmt):
        v = struct.unpack_from("<" + fmt, d, o[0])
        o[0] += struct.calcsize("<" + fmt)
        return v

    def text():
        n, = take("H")
        v = d[o[0]:o[0] + n].decode("utf-8")
        o[0] += n
        return v
    try:
        if d[:4] != b"M6MS":
            raise ValueError("no M6MS header")
        o[0] = 4
        if take("H")[0] != 1:
            raise ValueError("not version 1")
        mats = []
        for _ in range(take("H")[0]):
            tex = text()
            mode, double, r, g, b, al = take("BB4B")
            mats.append({"tex": tex, "mode": mode, "tint": (r, g, b, al)})
            if mode not in (0, 1, 2):                     # 2: kept in the file, not drawn (make_mesh_assets.HIDDEN)
                probs.append(f"mesh {name}: material mode {mode}")
            if tex:
                tns, _, tp = tex.partition(":")
                if tns != NS or f"{A}{tp}" not in names:
                    probs.append(f"mesh {name}: missing texture {tex}")
                else:                       # a mesh's texture is shipped at its source size: never the 16 / 32 px of a block texture
                    png = z.read(f"{A}{tp}")
                    w, h = struct.unpack(">II", png[16:24])
                    if png[:8] != b"\x89PNG\r\n\x1a\n" or min(w, h) < 128 or w & (w - 1) or h & (h - 1):
                        probs.append(f"mesh {name}: texture {tex} is {w} x {h}")
                    mats[-1]["size"] = (w, h)
            elif f"{A}textures/mesh/white.png" not in names:
                probs.append(f"mesh {name}: an untextured material and no textures/mesh/white.png")
        parts, tris, lo, hi = [], 0, [1e9] * 3, [-1e9] * 3
        for _ in range(take("H")[0]):
            pname = text()
            parent, px, py, pz, ax, ay, az = take("h3f3f")
            verts = []
            for _ in range(take("H")[0]):
                mi, nv, ni = take("HII")
                if mi >= len(mats) or ni % 3 or not nv or not ni:
                    raise ValueError(f"part {pname}: a broken batch")
                vs = struct.unpack_from(f"<{nv * 8}f", d, o[0])
                o[0] += nv * 32
                ix = struct.unpack_from(f"<{ni}I", d, o[0])
                o[0] += ni * 4
                if max(ix) >= nv:
                    raise ValueError(f"part {pname}: an index past its vertices")
                if any(v != v or abs(v) > 64 for v in vs):
                    raise ValueError(f"part {pname}: a vertex that is not a number or far outside")
                bad = sum(1 for i in range(0, nv * 8, 8) if abs(vs[i + 3] ** 2 + vs[i + 4] ** 2 + vs[i + 5] ** 2 - 1) > 0.02)
                if bad:
                    probs.append(f"mesh {name}: part {pname} has {bad} normals that are not unit length")
                for i in range(0, nv * 8, 8):
                    for k in range(3):
                        lo[k], hi[k] = min(lo[k], vs[i + k]), max(hi[k], vs[i + k])
                    verts.append((vs[i], vs[i + 1], vs[i + 2], mi))
                tris += ni // 3
            if parent >= len(parts):
                probs.append(f"mesh {name}: part {pname} rides on a later part")
            parts.append({"name": pname, "parent": parent, "pivot": (px, py, pz), "axis": (ax, ay, az), "verts": verts})
        points = {}
        for _ in range(take("H")[0]):
            k = text()
            points[k] = take("h3f")[1:]
        bounds = take("6f")
        if o[0] != len(d):
            raise ValueError(f"{len(d) - o[0]} bytes left over")
        if any(abs(bounds[k] - lo[k]) > 1e-4 or abs(bounds[3 + k] - hi[k]) > 1e-4 for k in range(3)):
            probs.append(f"mesh {name}: its bounds are not its vertices'")
        if len({pt["name"] for pt in parts}) != len(parts) or not tris:
            probs.append(f"mesh {name}: parts {[pt['name'] for pt in parts]}, {tris} triangles")
        return {"materials": mats, "parts": parts, "points": points, "min": lo, "max": hi, "triangles": tris}
    except (ValueError, struct.error, IndexError) as e:
        probs.append(f"mesh {name}: {e}")
        return None


mesh_files = sorted(n[len(A) + 7:-7] for n in names if n.startswith(f"{A}meshes/") and n.endswith(".m6mesh"))
meshes = {n: read_mesh(n) for n in mesh_files}
for cls in ("client/mesh/Mesh", "client/mesh/Meshes", "client/mesh/MeshRenderer", "client/mesh/MeshRenderTypes", "client/mesh/MeshTexture",
            "client/ShieldMesh", "client/ShieldAnim", "client/ShieldBlockRenderer", "siege/DeployShieldBlockEntity"):
    if f"com/portvalkyrie/m6s/{cls}.class" not in names:
        probs.append(f"missing class {cls}")
# the deployable shield: the original standing mesh as supplied (6105 triangles, 1.21 x 1.25 x 0.41 blocks, standing on
# the floor, its two grips at the back), its body texture at the source's 2048 px, its glazed strips see-through; the
# block's own model empty (the mesh is all there is to see); the kit's item never a model in the hand
sm = meshes.get("shield") or read_mesh("shield")
if sm:
    size = [round(sm["max"][k] - sm["min"][k], 3) for k in range(3)]
    if sm["triangles"] != 6105 or size != [1.212, 1.252, 0.41]:
        probs.append(f"shield mesh: {sm['triangles']} triangles, {size} blocks (want 6105, [1.212, 1.252, 0.41]: as supplied, never reduced or rescaled)")
    if abs(sm["min"][1]) > 0.005 or abs(sm["min"][2] + sm["max"][2]) > 0.002 or abs(sm["min"][0] + sm["max"][0]) > 0.002:
        probs.append(f"shield mesh: not standing on the floor in the middle of its cell {sm['min']} {sm['max']}")
    gl, gr = sm["points"].get("grip_l"), sm["points"].get("grip_r")
    if not gl or not gr or not (gl[0] < -0.2 and gr[0] > 0.2 and gl[2] > 0 and gr[2] > 0 and 0.9 < gl[1] < 1.15):
        probs.append(f"shield mesh: its grips are not at its back, one a side {gl} {gr}")
    by_tex = {m["tex"].rsplit("/", 1)[-1]: m for m in sm["materials"]}
    if by_tex.get("shield_body.png", {}).get("size") != (2048, 2048) or by_tex.get("shield_window.png", {}).get("size") != (1024, 1024):
        probs.append("shield mesh: its textures are not the source's size")
    win = by_tex.get("shield_window.png")
    if not win or win["mode"] != 1 or not 0 < win["tint"][3] < 255:
        probs.append("shield mesh: its glazed strips are not see-through (they would be painted plates)")
    # what is drawn is what blocks: DeployShieldBlock.BOXES (read from the source beside this tool) against the mesh
    import os
    src = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "java", "com", "portvalkyrie", "m6s", "siege", "DeployShieldBlock.java")
    if os.path.exists(src):
        java = open(src, encoding="utf-8").read()
        body = java[java.index("double[][] BOXES"):]
        body = body[:body.index("};")].replace("HEIGHT", re.search(r"double HEIGHT = ([\d.]+)", java).group(1))
        boxes = [[float(v) for v in row.split(",")] for row in re.findall(r"\{([^{}]+)\}", body)]
        out, body_mat = 0, [i for i, m in enumerate(sm["materials"]) if m["tex"].endswith("shield_body.png")]
        vs = [v for pt in sm["parts"] for v in pt["verts"] if v[3] in body_mat]
        for x, y, zz, _ in vs:
            px, py, pz = abs(x) * 16, y * 16, zz * 16
            if not any(b[0] - 0.4 <= px <= b[1] + 0.4 and b[2] - 0.4 <= pz <= b[3] + 0.4 and b[4] - 0.4 <= py <= b[5] + 0.4 for b in boxes):
                out += 1
        if out > len(vs) * 0.002:
            probs.append(f"deploy_shield: {out} of the mesh's {len(vs)} plate vertices are outside its collision boxes by more than 0.4 px")
        reach = [max(b[1] for b in boxes), max(b[5] for b in boxes), min(b[2] for b in boxes), max(b[3] for b in boxes)]
        real = [sm["max"][0] * 16, sm["max"][1] * 16, sm["min"][2] * 16, sm["max"][2] * 16]
        if any(abs(reach[k] - real[k]) > 0.5 for k in range(4)):
            probs.append(f"deploy_shield: its collision boxes reach {reach}, the mesh {[round(v, 2) for v in real]} (px: half width, height, front, back)")
        if not re.search(r"SHIELD_PLANT = (\d+)", open(os.path.join(os.path.dirname(src), "GadgetItem.java"), encoding="utf-8").read()):
            probs.append("GadgetItem.SHIELD_PLANT is gone: the Plant cue has no tick")
# ---- the deployable shield, 2026-11-16 (shieldcrouch): the user's approved finished shield, unchanged to the corner and the
# uv (tools/mesh_canon.py: every triangle as drawn, sorted, hashed; parts and their order do not enter it), split into the
# plates that slide (top with the grips riding on it, two middle plates, the base); the free placement's one transform
# (ShieldGeom) used by the collision, the renderer, the pick-up and the record; the channel at 27
SHIELD_FINISHED = "6ccbf55df240790e852650c1410275c689729cacb0a016f620c4be7570b15fba"   # the approved mesh (backup m6s_src_before_shieldcrouch_20261116)
try:
    import importlib.util as _ilu
    _sp = _ilu.spec_from_file_location("mesh_canon", os.path.join(os.path.dirname(os.path.abspath(__file__)), "mesh_canon.py"))
    _mc = _ilu.module_from_spec(_sp)
    _sp.loader.exec_module(_mc)
    _h, _n = _mc.canon(z.read(f"{A}meshes/shield.m6mesh"))
    if _h != SHIELD_FINISHED or _n != 6105:
        probs.append(f"shield mesh: the finished look changed (canonical hash {_h[:12]}.., {_n} triangles; want {SHIELD_FINISHED[:12]}.., 6105): the user approved it as it is")
    else:
        print("finished shield mesh unchanged (canonical hash " + _h[:16] + "..)")
except (OSError, KeyError, ValueError) as _e:
    probs.append(f"shield mesh: could not hash its finished look ({_e})")
if sm:
    _pn = [pt["name"] for pt in sm["parts"]]
    if _pn != ["top", "mid_hi", "mid_lo", "base", "grips"]:
        probs.append(f"shield mesh: parts {_pn}, want the plates top, mid_hi, mid_lo, base and the grips (make_mesh_assets.py split)")
    elif sm["parts"][4].get("parent", 0) != 0:
        probs.append("shield mesh: its grips do not ride on the top plate")
_JS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "java", "com", "portvalkyrie", "m6s")
if os.path.exists(os.path.join(_JS, "siege", "ShieldGeom.java")):
    _r = lambda *q: open(os.path.join(_JS, *q), encoding="utf-8").read()
    _geo, _blk, _ren, _anim, _cues, _item, _sc = (_r("siege", "ShieldGeom.java"), _r("siege", "DeployShieldBlock.java"), _r("client", "ShieldBlockRenderer.java"),
                                                  _r("client", "ShieldAnim.java"), _r("siege", "Cues.java"), _r("siege", "GadgetItem.java"), _r("client", "SetClient.java"))
    for want, where, why in (("GRID = 64", _geo, "positions snapped to 1/64"), ("Math.round(yaw)", _geo, "the yaw snapped to 1 degree"),
                             ("public float turn()", _geo, "the one turn"), ("be.shape()", _blk, "the cell's shape from its block entity"),
                             ("e.pose().turn()", _ren, "the renderer turning by the pose"), ("ShieldGeom.check", _item, "the server's placement check"),
                             ("ShieldOwners.place(", _item, "the placement through the record"), ("ShieldGeom.plan(", _sc, "the client's unit and ghost from the same plan"),
                             ("SHIELD_EXPAND, M6S.S17_SHIELD_EXPAND", _cues, "the Expand clip on the plates' travel"),
                             ("EXPAND = GadgetItem.SHIELD_EXPAND", _anim, "the plates' travel on the Expand tick"),
                             ("SET_DOWN = GadgetItem.SHIELD_PLANT", _anim, "the base on the floor on the Plant tick")):
        if want not in where:
            probs.append(f"deploy_shield free placement / plates: {why} is gone ('{want}')")
    if "facingFor" in _blk or "8 ways, from the yaw" in _item:
        probs.append("deploy_shield: the 8-way snap is back")
    if ".dynamicShape()" not in _r("siege", "Siege.java"):
        probs.append("deploy_shield: its block is not dynamicShape (the state cache would bake one shape for every pose)")
    # the plates out = every shift zero (the finished mesh), stowed inside the top plate, never a gap between two plates
    _hi, _lo, _ba = 0.6895 - 0.4465, 0.6895 - 0.1640, 0.6895
    _lh, _hh = 0.3205 - 0.1640 - 0.02, 0.4845 - 0.4465 - 0.01
    for _a in [i / 20 for i in range(21)]:
        for _st in ((0, 0, 0), (0.0, 0.0, 0.3), (0.6, 0.2, 0.0)):
            _b = _ba * (1 - min(1, _a + _st[2])); _l = min(max(_lo * (1 - min(1, _a + _st[1])), _b - 0.1640), _b + _lh)
            _h = min(max(_hi * (1 - min(1, _a + _st[0])), _l - 0.2825), _l + _hh)
            if 0.3205 + _b < 0.1640 + _l or 0.4845 + _l < 0.4465 + _h or 0.7369 + _h < 0.6895 or _h < 0 or _l < 0 or _b < 0                     or 0.1640 + _l < _b - 1e-6 or 0.4465 + _h < 0.1640 + _l - 1e-6:
                probs.append("shield plates: a gap opens between two plates (ShieldAnim.plates' drag)")
                break
    if "Math.min(Math.max(l, b - LO_NEST), b + LO_HOLD)" not in _anim or "Math.min(Math.max(h, l - HI_NEST), l + HI_HOLD)" not in _anim:
        probs.append("shield plates: the telescope's drag and nesting are gone (ShieldAnim.plates)")
    if "HI_UP = 0.6895f - 0.4465f, LO_UP = 0.6895f - 0.1640f, BASE_UP = 0.6895f" not in _anim:
        probs.append("shield plates: their stowed travel is not the rig's (ShieldAnim.HI_UP / LO_UP / BASE_UP)")
    # the set-down's order (2026-11-17, 방패_설치순서_정정): the folded unit's foot on the floor first (Plant), then the
    # top plate pulled up over the base locked on its contact (Expand); no plate dropped from a raised top plate
    _pt = re.search(r"SHIELD_PLANT = (\d+);", _item)
    _et = re.search(r"SHIELD_EXPAND = (\d+);", _item)
    _ht = re.search(r"SHIELD_HOLD = (\d+);", _item)
    _pe = re.search(r"PULL_END = ([\d.]+)f", _anim)
    if not (_pt and _et and _ht and _pe) or not (0 < int(_pt.group(1)) < int(_et.group(1)) < float(_pe.group(1)) <= int(_ht.group(1))):
        probs.append("shield set-down order: want SHIELD_PLANT < SHIELD_EXPAND < ShieldAnim.PULL_END <= SHIELD_HOLD (foot down, then the pull)")
    elif float(_pe.group(1)) - int(_et.group(1)) < 6:
        probs.append("shield set-down: the pull is squeezed under 6 ticks (the plates would jump)")
    if _cues.find("Cue(GadgetItem.SHIELD_PLANT, M6S.S17_SHIELD_SET,") > _cues.find("Cue(GadgetItem.SHIELD_EXPAND, M6S.S17_SHIELD_EXPAND,"):
        probs.append("shield cues: Plant must come before Expand (in tick order)")
    for want, where, why in (("static Pose planted(", _anim, "the base locked on its contact (ShieldAnim.planted)"),
                             ("ShieldAnim.planted(", _sc, "the set-down / pick-up through the locked base (SetClient)"),
                             ("ps.translate(0, -plates.baseY, -plates.baseZ)", _ren, "the block's pick-up with its base held on the floor"),
                             ("static Plates pulled(", _anim, "the pull (ShieldAnim.pulled)")):
        if want not in where:
            probs.append(f"shield set-down order: {why} is gone ('{want}')")
    if "fall(" in _anim or "SET_AT" in _anim or "SET_AT" in _sc:
        probs.append("shield set-down order: the old raised-top-plate set-down (SET_AT / fall) is back")
# ---- the Siege mode's one gate, the low crouch and the vault (2026-11-16)
if os.path.exists(os.path.join(_JS, "match", "SiegeMode.java")):
    _r = lambda *q: open(os.path.join(_JS, *q), encoding="utf-8").read()
    _gates = {("siege", "Vault.java"): "SiegeMode.on(p)", ("client", "VaultClient.java"): "SiegeMode.on(p)", ("match", "LowCrouch.java"): "SiegeMode.on(p)",
              ("siege", "GadgetEvents.java"): "SiegeMode.gadgets(", ("siege", "GadgetItem.java"): "SiegeMode.gadgets(", ("siege", "ShieldPickup.java"): "SiegeMode.gadgets(",
              ("siege", "Deploys.java"): "SiegeMode.gadgets(", ("match", "Pings.java"): "SiegeMode.on(p)", ("drone", "Drones.java"): "SiegeMode.on(p)",
              ("rappel", "Rappel.java"): "SiegeMode.gadgets(p)", ("client", "PingClient.java"): "SiegeMode.on(", ("client", "HelpClient.java"): "SiegeMode.on(",
              ("match", "Lean.java"): "SiegeMode.active(p)", ("match", "Lean.java#changed"): "SiegeMode.changed("}
    for (d_, f_), want in _gates.items():
        if want not in _r(d_, f_.split("#")[0]):
            probs.append(f"Siege mode gate: {d_}/{f_} no longer asks {want}")
    _sm = _r("match", "SiegeMode.java")
    if 'new ResourceLocation("codmap", "hostage")' not in _sm or "Rounds.running()" not in _sm:
        probs.append("SiegeMode: the hostage dimension or the running mode is no longer part of the answer")
    _lc = _r("match", "LowCrouch.java")
    if "HEIGHT = 1.15f, EYE = 1.0f" not in _lc:
        probs.append("LowCrouch: the low crouch is no longer 1.15 high with its eyes at 1.0 (the shield is 1.25)")
    if "PlayerSizeMixin" not in z.read("m6s.mixins.json").decode():
        probs.append("m6s.mixins.json: PlayerSizeMixin (the low crouch's size and eyes) is not listed")
    _v = _r("siege", "Vault.java")
    if "LOW_MIN = 0.6, LOW_MAX = 1.5" not in _v:
        probs.append("Vault: the low obstacles are no longer up to 1.5 (the user's block + half block)")
# ---- Rook's armour pack and the Kona station (2026-11-16): their original meshes as supplied (every triangle, the source's
# size, textures at the source's 512 px), the pack split only into the parts that are used (body, cover, its two plates),
# the station's untextured helper shape in the file and not drawn; their items never a model in a hand; their classes,
# texts, cue ticks and the channel's version
for cls in ("client/KitClient", "client/KitAnim", "client/KitRenderer", "siege/ArmorPackEntity", "siege/ArmorPlates", "siege/KonaEntity",
            "siege/Kona", "net/KitMessage"):
    if f"com/portvalkyrie/m6s/{cls}.class" not in names:
        probs.append(f"missing class {cls}")
pk = meshes.get("rook_armor_pack") or read_mesh("rook_armor_pack")
if pk:
    size = [round(pk["max"][k] - pk["min"][k], 3) for k in range(3)]
    if pk["triangles"] != 6260 or size != [0.831, 0.287, 0.346]:
        probs.append(f"armour pack mesh: {pk['triangles']} triangles, {size} blocks (want 6260, [0.831, 0.287, 0.346]: as supplied)")
    if [pt["name"] for pt in pk["parts"]] != ["body", "lid", "plate_a", "plate_b"]:
        probs.append(f"armour pack mesh: parts {[pt['name'] for pt in pk['parts']]}")
    lid = next((pt for pt in pk["parts"] if pt["name"] == "lid"), None)
    if lid and not (abs(abs(lid["axis"][0]) - 1) < 1e-4 and lid["pivot"][1] > 0.2 and lid["pivot"][2] < -0.1):
        probs.append(f"armour pack mesh: its cover's hinge {lid['pivot']} {lid['axis']} is not along its far top edge")
    if abs(pk["min"][1]) > 0.005 or any(m["mode"] != 0 or m.get("size", (0, 0))[0] < 512 for m in pk["materials"]):
        probs.append("armour pack mesh: not on the floor, or its texture is not the source's")
    gl, gr = pk["points"].get("grip_l"), pk["points"].get("grip_r")
    if not gl or not gr or not (gl[0] < -0.35 and gr[0] > 0.35) or any(k not in pk["points"] for k in ("lid_edge", "plate_a", "plate_b")):
        probs.append(f"armour pack mesh: its points {sorted(pk['points'])}")
    for pn in ("plate_a", "plate_b"):          # each plate lies inside the bag's opening: it can come straight up out of it
        pv = [v for pt in pk["parts"] if pt["name"] == pn for v in pt["verts"]]
        if not pv or max(abs(v[0]) for v in pv) > 0.26 or max(abs(v[2]) for v in pv) > 0.16:
            probs.append(f"armour pack mesh: {pn} is not inside the bag's opening")
kn = meshes.get("kona_station") or read_mesh("kona_station")
if kn:
    shown = [v for pt in kn["parts"] for v in pt["verts"] if kn["materials"][v[3]]["mode"] != 2]
    size = [round(max(v[k] for v in shown) - min(v[k] for v in shown), 3) for k in range(3)]
    if kn["triangles"] != 2520 or len(kn["parts"]) != 1 or size != [0.502, 0.224, 0.436]:
        probs.append(f"Kona mesh: {kn['triangles']} triangles, {len(kn['parts'])} parts, what is drawn {size} blocks (want 2520, 1, [0.502, 0.224, 0.436])")
    hidden = [m for m in kn["materials"] if m["mode"] == 2]
    if len(hidden) != 1 or hidden[0]["tex"]:
        probs.append("Kona mesh: its one untextured helper material should be the only one not drawn")
    if any(m.get("size", (512, 512))[0] < 512 for m in kn["materials"]) or any(k not in kn["points"] for k in ("grip_l", "grip_r", "lamp")):
        probs.append("Kona mesh: its texture or its points")
for it in ("armor_pack", "kona_station"):
    p = f"{A}models/item/{it}.json"
    im = json.loads(z.read(p)) if p in names else {}
    if im.get("base", {}).get("parent") != f"{NS}:item/reinforcement_empty" or set(im.get("perspectives", {})) != {"gui", "ground", "fixed"}:
        probs.append(f"{it}: a model in the hand (in the hands it is its mesh, client/KitClient)")
    if f"{A}textures/item/{it}.png" not in names:
        probs.append(f"{it}: missing its icon")
for l in ("en_us", "ko_kr"):
    d = json.loads(z.read(f"{A}lang/{l}.json"))
    for k in ["item.m6s.armor_pack", "item.m6s.kona_station", "entity.m6s.armor_pack", "entity.m6s.kona_station", "hud.m6s.gauge.armor_pack",
              "hud.m6s.gauge.kona_station", "hud.m6s.gauge.plate_take", "hud.m6s.gauge.kona_pick", "hud.m6s.interact.plate",
              "hud.m6s.interact.plate_empty", "hud.m6s.interact.plate_done", "hud.m6s.pack.left", "hud.m6s.pack.empty", "hud.m6s.kona.ready",
              "hud.m6s.kona.cooling", "message.m6s.gadget.pack_cancelled", "message.m6s.gadget.kona_cancelled", "message.m6s.gadget.no_room",
              "message.m6s.plate.empty", "message.m6s.plate.already", "message.m6s.plate.defenders_only", "message.m6s.plate.cancelled",
              "message.m6s.kona.not_yours", "message.m6s.kona.pick_cancelled", "tooltip.m6s.armor_pack.use", "tooltip.m6s.kona_station.use"]:
        if k not in d:
            probs.append(f"{l}: missing {k}")
    if d.get("hud.m6s.interact.plate", "").count("%s") != 2 or d.get("hud.m6s.pack.left", "").count("%s") != 1 or d.get("hud.m6s.kona.cooling", "").count("%s") != 1:
        probs.append(f"{l}: the pack's or the station's placeholders")
ko = json.loads(z.read(f"{A}lang/ko_kr.json"))
if "비어 있음" not in ko.get("hud.m6s.interact.plate_empty", "") or "방탄판 받기 · 남은" not in ko.get("hud.m6s.interact.plate", ""):
    probs.append("ko_kr: the armour pack's prompt texts")
import os as _os
_J = _os.path.join(_os.path.dirname(_os.path.abspath(__file__)), "..", "src", "main", "java", "com", "portvalkyrie", "m6s")
if _os.path.exists(_os.path.join(_J, "siege", "ArmorPlates.java")):
    _rd = lambda *p: open(_os.path.join(_J, *p), encoding="utf-8").read()
    ap, ke, gi, cu, net = _rd("siege", "ArmorPlates.java"), _rd("siege", "KonaEntity.java"), _rd("siege", "GadgetItem.java"), _rd("siege", "Cues.java"), _rd("net", "M6SNet.java")
    for src_, want in ((ap, "PLATES = 5"), (ap, "BONUS_DISPLAY = 30, DISPLAY_PER_HP = 5"), (ap, "TAKE = 60, ENTRY = 0, INTERACT = 22, EXIT = 44"),
                       (ke, "RANGE = 4.0"), (ke, "HEAL_DISPLAY = 30"), (ke, "COOLDOWN = 35 * 20"), (ke, "UNITS = 1"),
                       (gi, "PACK_HOLD = 30, PACK_CUE = 6, PACK_DOWN = 11, PACK_LID0 = 21, PACK_LID1 = 27"), (gi, "KONA_HOLD = 24, KONA_DOWN = 15"),
                       (net, 'VERSION = "29"'), (net, "registerMessage(37, KitMessage.class")):
        if want not in src_:
            probs.append(f"armour pack / Kona: '{want}' is no longer in the source (the user's numbers, the cue ticks, the channel)")
    if not re.search(r"PACK_SET\(new Cue\(GadgetItem\.PACK_CUE, M6S\.S17_PACK_SET", cu) or not re.search(
            r"PACK_TAKE\(new Cue\(ArmorPlates\.ENTRY, M6S\.S17_PACK_ENTRY, 1f\), new Cue\(ArmorPlates\.INTERACT, M6S\.S17_PACK_INTERACT, 1f\),\s*new Cue\(ArmorPlates\.EXIT, M6S\.S17_PACK_EXIT", cu) \
            or "KONA_SET(new Cue(0, M6S.S17_KONA_DEPLOY" not in cu or "KONA_PICK(new Cue(0, M6S.S17_KONA_PICKUP" not in cu:
        probs.append("Cues: the armour pack's or the Kona station's cue sets have changed")
    if "PLATE_ID" not in ap or "addPermanentModifier" not in ap or ap.count("new AttributeModifier(") != 1:
        probs.append("ArmorPlates: the plate should be one attribute modifier with its fixed id")
_snd = json.loads(z.read(f"{A}sounds.json"))
for ev in ("s17_pack_equip", "s17_pack_set", "s17_pack_entry", "s17_pack_interact", "s17_pack_exit", "s17_kona_equip", "s17_kona_deploy", "s17_kona_pickup",
           "s17_kona_activated", "s17_kona_activation", "s17_kona_deactivate", "s17_kona_destruction"):
    want = {"s17_pack_equip": 2, "s17_pack_set": 2, "s17_pack_interact": 2, "s17_pack_exit": 3, "s17_kona_destruction": 2}.get(ev, 1)
    got = [s2["name"] for s2 in _snd.get(ev, {}).get("sounds", [])]
    folder = "armor_crate" if "_pack_" in ev else "kona"
    if len(got) != want or any(not g.startswith(f"{NS}:s17/{folder}/") for g in got):
        probs.append(f"sound {ev}: {got} (want {want} of the selected set's {folder} clips)")
if any(k.startswith("s17_kona_idle") for k in _snd):
    probs.append("the Kona station's Idle has no clip in the set: nothing may stand in for it")
shm = json.loads(z.read(f"{A}models/block/deploy_shield.json")) if f"{A}models/block/deploy_shield.json" in names else None
if shm is None or shm.get("elements") or not shm.get("textures", {}).get("particle"):
    probs.append("deploy_shield: its block model should be empty with a particle (the mesh is drawn by its block entity)")
else:
    model(f"{NS}:block/deploy_shield")
if {v["model"] for v in json.loads(z.read(f"{A}blockstates/deploy_shield.json"))["variants"].values()} != {f"{NS}:block/deploy_shield"}:
    probs.append("deploy_shield: a state is drawn by a block model (the cuboid plates are gone)")
skm = json.loads(z.read(f"{A}models/item/shield_kit.json"))
if skm.get("base", {}).get("parent") != f"{NS}:item/reinforcement_empty" or set(skm.get("perspectives", {})) != {"gui", "ground", "fixed"}:
    probs.append("shield_kit: a model in the hand (the shield in the hands is the mesh, client/SetClient)")
for g in ("nailgun", "nail", "crowbar"):
    model(f"{NS}:block/barricade_ghost_{g}")
model(f"{NS}:item/barricade_kit_placed")
# the R6 barricade: per facing, each drawn PART gets its edges' straps, each board its own decal, board 0 one model
# either way (plain or a window's skirt); the old crack-stage models are gone
BAR_PARTS = [(w, h, ix, iy, win) for widths in ((1, 2, 3), (4,)) for win in (False, True) for w in widths
             for h in (1, 2, 3) for iy in range(h) for ix in range(w)]
BAR_W = (1, 2, 4)      # drawn widths (3 wide: boards only)
bm = json.loads(z.read(f"{A}blockstates/barricade.json"))["multipart"]
if len(bm) != 1672:
    probs.append(f"barricade multipart has {len(bm)} parts, want 1672")
hits = {}              # (facing, part) -> [(when, model)]
for e in bm:
    w = e["when"]
    for pt in (w["part"].split("|") if "part" in w else [str(i) for i in range(len(BAR_PARTS))]):
        hits.setdefault((w["facing"], int(pt)), []).append((w, e["apply"]["model"]))


def bar_hits(facing, part, extra):
    return [m for w, m in hits.get((facing, part), [])
            if all(w.get(k, v) == v for k, v in extra.items()) and all(k in ("facing", "part") or k in extra for k in w)]


for facing in ("north", "east", "south", "west"):
    for i, p in enumerate(BAR_PARTS):
        straps = bar_hits(facing, i, {})
        if sorted(m.split("_strap_")[1][0] for m in straps) != ((["l"] if p[2] == 0 else []) + (["r"] if p[2] == p[0] - 1 else []) if p[0] in BAR_W else []):
            probs.append(f"barricade {facing} part {i}: straps {straps}")
        for k in range(4):
            xs = [m for m in bar_hits(facing, i, {f"b{k}": "true"}) if ("_xw_" if p[4] else "_x_") in m]
            if len(xs) != (1 if p[0] in BAR_W else 0) or xs and not xs[0].endswith(f"_{k}"):
                probs.append(f"barricade {facing} part {i} board {k}: decals {xs}")
            for holed in ("false", "true"):
                bd = [m for m in bar_hits(facing, i, {f"b{k}": "true", "holed": holed}) if "_board" in m]
                if len(bd) != 1 or (holed == "true") != bd[0].endswith("_holed") or k == 0 and (p[4] and p[3] == 0) != ("_low" in bd[0]):
                    probs.append(f"barricade {facing} part {i} board {k} holed={holed}: {bd}")
for w in BAR_W:
    for h in (1, 2, 3):
        for t in (f"{A}textures/block/barricade_x_{w}x{h}.png", f"{A}textures/block/barricade_xw_{w}x{h}.png"):
            if t not in names:
                probs.append(f"missing {t}")
for k in range(4):
    for old in (f"{A}textures/block/barricade_{k}.png", f"{A}models/block/barricade_{k}.json"):
        if old in names:
            probs.append(f"stale {old}")
model(f"{NS}:block/barricade_whole")
if BAR_PARTS[37] != (1, 2, 0, 0, True) or BAR_PARTS[38] != (1, 2, 0, 1, True) or len(BAR_PARTS) != 120:
    probs.append("barricade parts moved: the zombie windows' displays use 37 / 38")
sh = json.loads(z.read(f"{A}blockstates/deploy_shield.json"))["variants"]
if len(sh) != 16 or not any("diagonal=true" in k for k in sh):
    probs.append("deploy_shield lacks its 8 ways")
for old in ("charge_strip", "thermite_frame", "thermite_fill", "thermite_canister", "thermite_igniter", "reinforced_outer", "reinforced_inner", "reinforced_piston", "reinforced_ghost_strut", "reinforced_ghost_plate", "reinforced_ghost_lever_right"):
    if any(old in n for n in names):
        probs.append(f"stale {old}")
model(f"{NS}:entity/drone")
for c in ("breach_charge", "hard_breach", "cluster_charge"):
    model(f"{NS}:item/{c}_placed")
    model(f"{NS}:item/{c}_light")
for m in ("breach_charge_lower", "breach_charge_upper", "breach_charge_folded", "charge_detonator_body", "charge_detonator_button",
          "charge_detonator_led", "charge_detonator_held", "breach_charge_detonator", "hard_breach_detonator", "breach_charge_placing", "hard_breach_placing"):
    model(f"{NS}:item/{m}")
for c in ("breach_charge", "hard_breach"):
    ov = {k for o in json.loads(z.read(f"{A}models/item/{c}.json")).get("overrides", []) for k in o["predicate"]}
    if ov != {f"{NS}:detonator", f"{NS}:placing"}:
        probs.append(f"{c}: overrides {ov}")
# the cluster charge: the same detonator in hand (no pad on the wall, so no m6s:placing), its grenade and its drill tip
for m in ("cluster_charge_detonator", "cluster_grenade", "cluster_grenade_light", "cluster_drill_tip"):
    model(f"{NS}:item/{m}")
ov = {k for o in json.loads(z.read(f"{A}models/item/cluster_charge.json")).get("overrides", []) for k in o["predicate"]}
if ov != {f"{NS}:detonator", f"{NS}:placing"}:      # placing since 2026-11-16: the unit is in the world from when it leaves the hand
    probs.append(f"cluster_charge: overrides {ov}")
if f"{A}textures/entity/molten.png" not in names:
    probs.append("missing molten texture")
model(f"{NS}:item/sledgehammer_held")
for m in ("jammer_body", "jammer_light", "jammer_held"):
    model(f"{NS}:item/{m}")
for t in ("textures/entity/jam_field.png", "textures/gui/static.png"):
    if A + t not in names:
        probs.append(f"missing {t}")
for i in items:
    if f"{A}models/item/{i}.json" not in names:
        probs.append(f"missing item model {i}")
    else:
        model(f"{NS}:item/{i}")
# the gas grenade: a throwable of lrtactical's as data, its own uv and slot icon, its damage type and tags
for n in (f"data/{NS}/index/throwable/gas_grenade.json", f"{A}display/throwable/gas_grenade.json", f"{A}textures/throwable/gas_grenade_uv.png",
          f"{A}textures/throwable/slot/gas_grenade.png", f"data/{NS}/damage_type/gas.json", "data/minecraft/tags/damage_type/bypasses_armor.json",
          "data/minecraft/tags/damage_type/bypasses_cooldown.json", "data/minecraft/tags/damage_type/no_knockback.json"):
    if n not in names:
        probs.append(f"missing {n}")
for l in ("en_us", "ko_kr"):
    d = json.loads(z.read(f"{A}lang/{l}.json"))
    want = [f"block.{NS}.{b}" for b in blocks] + [f"item.{NS}.{i}" for i in items if i not in blocks] + \
           [f"entity.{NS}.{e}" for e in ("hostage", "charge", "proximity_mine", "drone", "jammer", "cluster_grenade", "cluster_drill")]
    want += ["message.m6s.gadget.cluster_destroyed"] + [f"tooltip.{NS}.cluster_charge.{k}" for k in ("use", "warn", "detail1", "detail2", "detail3")]
    if l == "ko_kr" and any(d.get(f"tooltip.{NS}.cluster_charge.{k}", "").rstrip().endswith("요") or "요 ·" in d.get(f"tooltip.{NS}.cluster_charge.{k}", "")
                            for k in ("use", "warn", "detail1", "detail2", "detail3")):
        probs.append("ko_kr: the cluster charge's tooltips are in the plain manual tone")
    want += [f"message.{NS}.gadget.{k}" for k in ("steel", "not_breakable", "occupied", "floor_only", "barricade_hint", "reinforce_hint", "outer_wall", "solid_wall", "charge_cancelled", "too_far", "detonator", "detonator_more", "charge_destroyed")]
    want += [f"message.{NS}.barricade.{k}" for k in ("no_opening", "no_room", "already", "bad_width", "cancelled", "done", "weak", "weak_rappel", "defenders_only", "pry_cancelled", "pried")]
    want += [f"hud.m6s.round.{k}" for k in ("phase1", "phase2", "phase3", "attack", "defend", "hostage.safe", "hostage.carried", "hostage.dropped", "hostage.downed", "hostage.dead")]
    want += [f"hud.m6s.spectate.{k}" for k in ("killed", "watching", "drone", "switch", "nobody")]
    want += ["hud.m6s.gauge.drone_scan", "message.m6s.drone.no_target", "key.m6s.ping"]
    want += [f"subtitles.{NS}.{s}" for s in ("sledge_swing", "sledge_hit", "sledge_clang", "jammer_hum", "jammer_on", "jammer_off", "drone_jump", "gadget_deny")]
    want += ["message.m6s.drone.busy"]
    # the interact key: its name, a prompt for everything it does (Interact.What), its own gauges, its messages
    want += ["key.m6s.interact", "message.m6s.reinforce.none", "message.m6s.reinforce.blocked"]
    want += [f"hud.m6s.interact.{k}" for k in ("hostage_down", "mate", "hostage_revive", "hostage_carry", "pick_up", "pry", "barricade", "wall", "hatch")]
    want += [f"hud.m6s.gauge.{k}" for k in ("mate_revive", "hostage_down", "drone_pick")]
    want += ["key.m6s.lean_left", "key.m6s.lean_right", "message.m6s.controls.on", "message.m6s.controls.unbound", "message.m6s.controls.lean_only"]
    # hints name keys as they are bound: none may spell a key out
    for k, n in (("hud.m6s.drone.controls", 5), ("message.m6s.hostage.carry_hint", 2), ("message.m6s.gadget.barricade_hint", 1),
                 ("message.m6s.gadget.reinforce_hint", 1), ("message.m6s.rappel.hint", 2), ("message.m6s.controls.on", 2),
                 ("message.m6s.hostage.carried", 1), ("message.m6s.hostage.carry_hint_key", 1), ("message.m6s.gadget.barricade_hint_key", 1),
                 ("message.m6s.gadget.reinforce_hint_key", 1), ("hud.m6s.interact.wall", 2), ("hud.m6s.interact.hatch", 2)):
        if len(re.findall(r"%(?:\d+\$)?s", d.get(k, ""))) != n or "Shift" in d.get(k, "") or "WASD" in d.get(k, ""):
            probs.append(f"{l}: {k} should take {n} key names")
    want += ["hud.m6s.gauge.jammer", "hud.m6s.gauge.jammer_pick", "message.m6s.gadget.jammer_cancelled", "message.m6s.jammer.not_yours",
             "message.m6s.jammer.pick_cancelled", "hud.m6s.drone.jammed", "message.m6s.drone.jammed", "message.m6s.gadget.jammed"]
    want += ["hud.m6s.gauge.trap", "hud.m6s.gauge.trap_pick", "message.m6s.gadget.trap_cancelled", "message.m6s.trap.not_yours", "message.m6s.trap.pick_cancelled"]
    want += ["message.m6s.vault.hint", "hud.m6s.pry.prompt", "hud.m6s.gauge.barricade_pry", "item.m6s.gas_grenade", "item.m6s.gas_grenade.desc", "death.attack.m6s_gas", "death.attack.m6s_gas.player"]
    want += [f"message.{NS}.reinforce.{k}" for k in ("no_wood", "cancelled", "done", "narrow", "hatch_only")]
    want += [f"message.{NS}.hostage.{k}" for k in ("attackers_only", "carried", "pistol_only", "carry_hint", "revived", "busy", "carry_cancelled", "revive_cancelled")]
    want += [f"message.{NS}.rappel.{k}" for k in ("no_edge", "busy", "hint", "barricaded", "cancelled")]
    want += [f"message.{NS}.drone.{k}" for k in ("max", "none", "hit", "lost")] + ["hud.m6s.drone", "hud.m6s.drone.controls", "key.m6s.drone", "key.categories.m6s", "key.m6s.rappel", "key.m6s.rappel_flip", "message.m6s.shield.not_yours", "message.m6s.shield.pick_cancelled", "message.m6s.gadget.shield_cancelled", "hud.m6s.rappel.prompt", "hud.m6s.rappel.controls", "hud.m6s.rappel.controls_inverted", "message.m6s.door.locked", "message.m6s.gadget.front_door", "itemGroup.m6s.main"]
    want += [f"subtitles.{NS}.{s}" for s in ("barricade_hit", "barricade_break", "hard_breach", "drone_whirr", "rappel_hook", "rappel_step", "rappel_move", "rappel_entry", "breach_blast")]
    want += [f"subtitles.{NS}.{s}" for s in SIEGE_SOUNDS]
    for k in ("subtitles.m6s.reinforce_deploy", "subtitles.m6s.barricade_deploy"):   # one clip each once; now pieces (siege/Cues)
        if k in d:
            probs.append(f"{l}: stale key {k}")
    want += [f"hud.{NS}.gauge.{k}" for k in ("barricade", "reinforce", "reinforce_hatch", "breach_charge", "hard_breach", "cluster_charge",
                                              "shield_kit", "shield_pick", "proximity_mine", "hostage_carry", "hostage_revive")]
    for k in want:
        if k not in d:
            probs.append(f"{l}: missing {k}")
    for k in ("message.m6s.hostage.carrying", "message.m6s.hostage.reviving", "message.m6s.rappel.hooking", "message.m6s.reinforce.deploying",
              "message.m6s.barricade.deploying", "message.m6s.shield.picking", "message.m6s.gadget.charge_hold"):
        if k in d:
            probs.append(f"{l}: stale key {k}")
    for k in d:
        if "wire_kit" in k or "tagilla" in k or "not_wood" in k:
            probs.append(f"{l}: stale key {k}")
snd = json.loads(z.read(f"{A}sounds.json"))
# the siege sounds cut from the user's clips (tools/make_siege_sounds.py): every event there with its subtitle, every
# file a mono Vorbis that some event uses, the two loops streamed, and none of the clips that are reference only
for ev in SIEGE_SOUNDS:
    e = snd.get(ev)
    if e is None or e.get("subtitle") != f"subtitles.{NS}.{ev}" or len(e["sounds"]) != 1 or not e["sounds"][0]["name"].startswith(NS + ":siege/"):
        probs.append(f"siege sound {ev}: sounds.json")
for ev, f in (("breach_blast", "breach_blast"), ("barricade_break", "barricade_break"), ("jammer_hum", "jammer_loop"), ("drone_jammed", "drone_jammed_loop")):
    if [s2["name"] for s2 in snd.get(ev, {}).get("sounds", [])] != [f"{NS}:siege/{f}"]:
        probs.append(f"sound {ev}: should be the user's clip siege/{f}")
for ev in ("jammer_hum", "drone_jammed", "c4_idle"):
    if not all(s2.get("stream") for s2 in snd.get(ev, {}).get("sounds", [{}])):
        probs.append(f"sound {ev}: its loop should be streamed")
# the user's own clips (2026-11-15): each event on its file, the C4 loop quiet and short ranged, and the hard breach's
# older corner clicks gone but for the one the cluster drill still ticks with
for ev, f, reach in (("hard_install_contact", "hard_install_contact", 16), ("hard_install_set", "hard_install_set", 16),
                     ("drone_land", "drone_land", 12), ("gadget_draw", "gadget_draw", 12), ("c4_idle", "c4_idle_loop", 8)):
    if [(s2["name"], s2.get("attenuation_distance")) for s2 in snd.get(ev, {}).get("sounds", [])] != [(f"{NS}:siege/{f}", reach)]:
        probs.append(f"sound {ev}: should be siege/{f}, heard to {reach}")
for k in (2, 3, 4):      # 2026-11-15: the four corner clicks are back (the user chose the earlier install sounds)
    if f"hard_install_corner{k}" not in snd or f"{A}sounds/siege/hard_install_corner{k}.ogg" not in names:
        probs.append(f"missing sound hard_install_corner{k}")
for c in ("net/C4MarkMessage", "client/C4IdleClient", "siege/GadgetDraw"):
    if f"com/portvalkyrie/m6s/{c}.class" not in names:
        probs.append(f"missing class {c}")
for ev in ("reinforce_deploy", "barricade_deploy"):
    if ev in snd or f"{A}sounds/{ev}.ogg" in names:
        probs.append(f"stale sound {ev}")
used = {s2["name"].split(":")[1] for v in snd.values() for s2 in v["sounds"] if s2["name"].startswith(NS + ":")}
for n in sorted(names):
    if n.startswith(f"{A}sounds/siege/") and n.endswith(".ogg"):
        head = z.read(n)[:64]
        i = head.find(b"vorbis")
        if i < 0 or head[i + 11] != 1:
            probs.append(f"{n}: not a mono Vorbis")
        if n[len(f"{A}sounds/"):-4] not in used:
            probs.append(f"{n}: no sound event uses it")
    if n.startswith(f"{A}sounds/") and any(r in n for r in ("explosion_ring", "c4_reference", "thermite_reference", "lion_scan", "vigil", "plant",
                                                              "footsteps", "door_break", "thermite_install", "_extended", "c4_placement_alarm")):
        probs.append(f"{n}: a reference clip (or a whole source clip) is in the jar")
for ev, v in snd.items():
    if "subtitle" in v:
        for l in ("en_us", "ko_kr"):
            if v["subtitle"] not in json.loads(z.read(f"{A}lang/{l}.json")):
                probs.append(f"{l}: sound {ev} has no {v['subtitle']}")
for surf in ("wood", "metal", "carpet", "stone", "glass", "grass"):
    for gait, reach in (("sprint", 20), ("walk", 16), ("crouch", 6)):
        e = snd.get(f"step_{surf}_{gait}")
        if e is None or any(s.get("attenuation_distance") != reach or not s["name"].startswith(("minecraft:", NS + ":step/")) for s in e["sounds"]):
            probs.append(f"step_{surf}_{gait}: sounds.json")
for ev in ("sledge_swing", "sledge_hit", "sledge_clang", "jammer_hum", "jammer_on", "jammer_off", "drone_jump", "gadget_deny"):
    if ev not in snd:
        probs.append(f"sound {ev}: not in sounds.json")
for ev, v in snd.items():
    for s in v["sounds"]:
        p = f"{A}sounds/{s['name'].split(':')[1]}.ogg"
        if s["name"].startswith(NS + ":") and p not in names:
            probs.append(f"sound {ev}: missing {p}")
# the security camera: every mount, facing, light and broken state has its model; the scan key, the camera's HUD and
# messages, the scanned warning and the help rows have their texts; its classes and packets are in the jar
cc = json.loads(z.read(f"{A}blockstates/cctv.json"))["multipart"]
for mount in ("wall", "ceiling"):
    for facing in ("north", "east", "south", "west"):
        for broken in ("false", "true"):
            if sum(1 for w in cc if w["when"] == {"mount": mount, "facing": facing, "broken": broken}) != 1:
                probs.append(f"cctv blockstate: no body for {mount}/{facing}/broken={broken}")
        for led in ("off", "red", "white"):
            if sum(1 for w in cc if w["when"] == {"mount": mount, "facing": facing, "led": led}) != 1:
                probs.append(f"cctv blockstate: no light for {mount}/{facing}/led={led}")
if len(cc) != 40:
    probs.append(f"cctv blockstate: {len(cc)} parts, not 40")
if set(json.loads(z.read(f"{A}blockstates/cctv_arm.json"))["variants"]) != {f"facing={f}" for f in ("north", "east", "south", "west")}:
    probs.append("cctv_arm blockstate: not the four facings")
for t in ("cctv_body", "cctv_lens", "cctv_lens_broken", "cctv_led_off", "cctv_led_red", "cctv_led_white", "cctv_pole"):
    if f"{A}textures/block/{t}.png" not in names:
        probs.append(f"missing textures/block/{t}.png")
for l in ("en_us", "ko_kr"):
    d = json.loads(z.read(f"{A}lang/{l}.json"))
    for k in ["key.m6s.scan", "hud.m6s.gauge.scan", "hud.m6s.spotted", "hud.m6s.cctv", "hud.m6s.cctv.control", "hud.m6s.cctv.watch",
              "hud.m6s.cctv.controls", "hud.m6s.cctv.lost", "hud.m6s.cctv.disabled", "hud.m6s.spectate.cctv", "tooltip.m6s.cctv.use",
              "tooltip.m6s.cctv.warn"] + [f"message.m6s.cctv.{k}" for k in ("none", "busy", "hit", "lost", "no_signal", "operator_only")] + \
             [f"screen.m6s.help.cctv_{k}" for k in ("ctl", "enter", "scan", "ping", "back")]:
        if k not in d:
            probs.append(f"{l}: missing {k}")
    if d.get("hud.m6s.cctv.controls", "").count("%s") != 4 or d.get("hud.m6s.cctv", "").count("%s") != 2:
        probs.append(f"{l}: the camera HUD's placeholders")
if json.loads(z.read(f"{A}lang/ko_kr.json")).get("hud.m6s.spotted") != "적에게 위치가 발각됨":
    probs.append("ko_kr: the scanned warning's text")
for n in ("cctv/Cctv", "cctv/CctvBlock", "cctv/CctvBlockEntity", "cctv/CctvPoleBlock", "cctv/CctvArmBlock", "client/CctvClient", "client/ScanClient",
          "match/Scan", "match/Rounds", "match/Objectives", "match/Gadgets", "net/CctvMessages$View", "net/CctvMessages$Control",
          "net/CctvMessages$Rot", "net/CctvMessages$Static", "net/CctvMessages$Look", "net/PingMessages$Spotted", "net/PingMessages$Clear"):
    if f"com/portvalkyrie/m6s/{n}.class" not in names:
        probs.append(f"missing class {n}")
mx = json.loads(z.read("m6s.mixins.json"))["mixins"]
for m in ("BlockRayTraceMixin", "BulletPierceMixin", "C4EntityMixin", "ClaymoreMixin", "LrtMeleeMixin", "SbwBulletMixin", "SbwExplosionSoundMixin", "TaczTweaksInteractionMixin"):
    if m not in mx or f"com/portvalkyrie/m6s/mixin/{m}.class" not in names:
        probs.append("mixin missing " + m)
if "LeanRenderMixin" not in json.loads(z.read("m6s.mixins.json")).get("client", []):
    probs.append("client mixin missing LeanRenderMixin (the lean's upper body)")
for n in ("m6s.mixins.json", "data/tacz/tags/blocks/bullet_ignore.json", "META-INF/mods.toml", "com/portvalkyrie/m6s/net/VaultMessage.class",
          "com/portvalkyrie/m6s/siege/Vault.class", "com/portvalkyrie/m6s/client/VaultClient.class", "com/portvalkyrie/m6s/net/PryMessage.class",
          "com/portvalkyrie/m6s/siege/BarricadePry.class", "com/portvalkyrie/m6s/client/PryClient.class", "com/portvalkyrie/m6s/siege/GasCloud.class",
          "com/portvalkyrie/m6s/siege/GasCanisterEntity.class",
          "com/portvalkyrie/m6s/client/GasClient.class", "com/portvalkyrie/m6s/mixin/BulletPierceMixin.class",
          "com/portvalkyrie/m6s/mixin/LrtMeleeMixin.class", "com/portvalkyrie/m6s/siege/Sledge.class",
          "com/portvalkyrie/m6s/siege/SledgeItem.class", "com/portvalkyrie/m6s/client/SledgeClient.class",
          "com/portvalkyrie/m6s/net/SledgeMessages$Swing.class", "com/portvalkyrie/m6s/net/SledgeMessages$Swung.class",
          "com/portvalkyrie/m6s/siege/Jammer.class", "com/portvalkyrie/m6s/siege/JammerEntity.class",
          "com/portvalkyrie/m6s/client/JamClient.class", "com/portvalkyrie/m6s/match/Lean.class",
          "com/portvalkyrie/m6s/client/LeanClient.class", "com/portvalkyrie/m6s/mixin/LeanRenderMixin.class",
          "com/portvalkyrie/m6s/siege/WallHoles.class", "com/portvalkyrie/m6s/net/HoleMessage.class",
          "com/portvalkyrie/m6s/client/ParCoolCrawl.class",
          "com/portvalkyrie/m6s/client/SiegeKeys.class", "com/portvalkyrie/m6s/net/LeanMessages$Controls.class",
          "com/portvalkyrie/m6s/net/LeanMessages$Ask.class", "com/portvalkyrie/m6s/net/LeanMessages$Sync.class",
          "com/portvalkyrie/m6s/siege/Interact.class", "com/portvalkyrie/m6s/client/InteractClient.class",
          "com/portvalkyrie/m6s/net/InteractMessage.class"):
    if n not in names:
        probs.append(f"missing {n}")
tag = json.loads(z.read("data/tacz/tags/blocks/bullet_ignore.json"))
if "m6s:floor_joists" in tag["values"]:
    probs.append("floor_joists must not be in bullet_ignore (its beams stop bullets)")
if any("solid" in v for v in tag["values"]):
    probs.append("solid walls must not be in bullet_ignore")
if any(not v.startswith(NS + ":") for v in tag["values"]):
    probs.append("bullet_ignore has non-m6s ids")
mf = z.read("META-INF/MANIFEST.MF").decode()
if "MixinConfigs: m6s.mixins.json" not in mf:
    probs.append("manifest lacks MixinConfigs")
toml = z.read("META-INF/mods.toml").decode()
if 'modId="m6s"' not in toml or "displayName=\"M6S\"" not in toml:
    probs.append("mods.toml not expanded for m6s")
if any("wire_kit" in n or "barbed" in n for n in names):
    probs.append("wire files left")
# ---- the user's selected 17-gadget sound set (tools/make_sound17.py, tools/sound17_manifest.json), 2026-11-16
# registered <-> sounds.json <-> files <-> manifest, each way round; nothing stored can be played; every s17 event is
# played from somewhere; and the hard breach's five install files are the ones the user had put back (2026-11-14 set)
import hashlib, os
HERE = os.path.dirname(os.path.abspath(__file__))
JAVA = os.path.join(HERE, "..", "src", "main", "java", "com", "portvalkyrie", "m6s")
src = {}
for d, _, fs in os.walk(JAVA):
    for fn in fs:
        if fn.endswith(".java"):
            src[os.path.relpath(os.path.join(d, fn), JAVA).replace(os.sep, "/")] = open(os.path.join(d, fn), encoding="utf-8").read()
fields = dict(re.findall(r'RegistryObject<SoundEvent>\s+([A-Z0-9_]+)\s*=\s*sound\("([a-z0-9_]+)"\)', src["M6S.java"]))
main_class = z.read("com/portvalkyrie/m6s/M6S.class")
for field, ev in fields.items():        # every registered sound: in the built class, in sounds.json, with every file in the jar
    if ev.encode() not in main_class:
        probs.append(f"sound {ev}: registered in M6S.java but not in the jar's M6S.class (stale build)")
    if ev not in snd:
        probs.append(f"sound {ev}: registered ({field}) but not in sounds.json")
    else:
        for s2 in snd[ev]["sounds"]:
            ns, _, path = s2["name"].partition(":")
            if ns == NS and f"{A}sounds/{path}.ogg" not in names:
                probs.append(f"sound {ev}: registered but its file {path}.ogg is not in the jar")
registered = set(fields.values())
steps = {k for k in snd if k.startswith("step_") or k in ("gear_sprint", "gear_walk", "land")}     # match/Footsteps registers its own
for ev in snd:
    if ev not in registered and ev not in steps:
        probs.append(f"sound {ev}: in sounds.json but not registered in M6S.java")
other = "\n".join(t for n, t in src.items() if n != "M6S.java")
# a set event deliberately left silent, with why (printed, never a problem). None now: the shield's Expand plays as its
# stacked plates really slide down (2026-11-16, siege/Cues.SHIELD), so it is held to the same rule as every other cue.
SILENT = {}
for field, ev in fields.items():        # every wired cue has a registration (javac's job), and every set event a cue
    if ev in SILENT and not re.search(r"\bM6S\." + field + r"\b", other):
        print(f"note: sound {ev} is registered and not played: {SILENT[ev]}")
        continue
    if ev.startswith("s17_") and not re.search(r"\bM6S\." + field + r"\b", other) \
            and f'"{NS}:{ev}"' not in z.read(f"{A}display/throwable/gas_grenade.json").decode():
        probs.append(f"sound {ev}: registered but nothing plays it")
for m2 in re.findall(r"\bM6S\.([A-Z0-9_]+)\b(?=\.get\(\)|\s*[,)])", other):
    if m2 in ("MODID", "LOG", "STEPS", "ITEMS", "ENTITIES", "SOUNDS", "TABS", "TAB") or m2 in fields:
        continue
    if re.search(r"RegistryObject<SoundEvent>\s+" + m2 + r"\b", src["M6S.java"]) is None and re.search(r"\b" + m2 + r"\s*=", src["M6S.java"]) is None:
        probs.append(f"cue M6S.{m2}: no such registration")
for ref in re.findall(r'"sounds"\s*:\s*\{([^}]*)\}', z.read(f"{A}display/throwable/gas_grenade.json").decode()):
    for ns_ev in re.findall(r':\s*"([a-z0-9_.:/]+)"', ref):
        if ns_ev.startswith(NS + ":") and ns_ev.split(":")[1] not in registered:
            probs.append(f"gas grenade display: sound {ns_ev} is not registered")
man = json.load(open(os.path.join(HERE, "sound17_manifest.json"), encoding="utf-8"))
by_ogg = {e["ogg"]: e for e in man["entries"]}
# 2026-11-25: the manifest also has Ash's 29 clips (tools/make_ash_sounds.py; each entry names its set). The selected
# set's 258 are counted as before, Ash's are checked in their own section at the end.
ASH_SET = "ASH_파쇄탄_추출_20261125"
ash_man = [e for e in man["entries"] if e.get("set") == ASH_SET]
if len(by_ogg) - len(ash_man) != 258 or man["files"] != len(man["entries"]) or len(by_ogg) != len(man["entries"]):
    probs.append(f"sound17 manifest: {len(by_ogg) - len(ash_man)} files of the selected set (it has 258), {man['files']} counted, {len(man['entries'])} entries")
for ogg, e in by_ogg.items():
    if ogg not in names:
        probs.append(f"sound17: {ogg} is in the manifest but not in the jar")
        continue
    data = z.read(ogg)
    if hashlib.sha256(data).hexdigest() != e["ogg_sha256"]:
        probs.append(f"sound17: {ogg} is not the file the manifest was written for")
    i = data[:64].find(b"vorbis")    # the identification header: 7 bytes, the version, then the channel count
    if i < 0 or data[i + 11] != 1:
        probs.append(f"sound17: {ogg} is not a mono Vorbis")
    wired = [k for k, v in snd.items() if any(s2["name"] == NS + ":" + ogg[len(A) + len("sounds/"):-4] for s2 in v["sounds"])]
    if sorted(NS + ":" + k for k in wired) != sorted(e["sound_events"]):
        probs.append(f"sound17: {ogg} is played by {wired}, the manifest says {e['sound_events']}")
    if (e["status"] == "wired") != bool(wired) or (e["status"] == "wired") != ogg.startswith(f"{A}sounds/s17/"):
        probs.append(f"sound17: {ogg} is {e['status']} but in the wrong place or wiring")
for n in names:
    if n.startswith((f"{A}sounds/s17/", f"{A}sounds/s17_store/")) and n.endswith(".ogg") and n not in by_ogg:
        probs.append(f"sound17: {n} is in the jar but not in the manifest")
for ev, v in snd.items():
    for s2 in v["sounds"]:
        if "s17_store/" in s2["name"]:
            probs.append(f"sound {ev}: plays a stored-only clip {s2['name']}")
        if s2["name"].startswith(NS + ":s17/") != ev.startswith("s17_"):
            probs.append(f"sound {ev}: {s2['name']} mixes the selected set with another source")
HARD_INSTALL = {"hard_install_contact": "3b70c0108cbe6b4e77b39387c62764d5e654eb1b12fd6f4ccba69e66f8664d74",
                "hard_install_corner1": "7eae902cf67d76c8879c28bcba5ce551bed346c76eb7086578343b4aff850927",
                "hard_install_corner2": "206203b0563566f8eb657c307b4348deb1bd50bd2b1072ef22bdd9c613e1ef7c",
                "hard_install_corner3": "2562871c468d5d751f70d3aa8c380f69cdab70300f390156d7e7821c44c6fa34",
                "hard_install_corner4": "da46515e7c916f93ca3aac28fe46e5129ab17e6e30fb7bd282a826e4b4c4df27"}
for ev, want in HARD_INSTALL.items():   # the user's restored install files and their cues: not to be replaced
    p = f"{A}sounds/siege/{ev}.ogg"
    if p not in names or hashlib.sha256(z.read(p)).hexdigest() != want:
        probs.append(f"{ev}.ogg is not the 2026-11-14 install file")
    if [s2["name"] for s2 in snd.get(ev, {}).get("sounds", [])] != [f"{NS}:siege/{ev}"]:
        probs.append(f"sound {ev}: should be siege/{ev} alone")
cue = re.search(r"\n\s*HARD\((.*?)\)\),", src["siege/Cues.java"], re.S)
if cue is None or re.findall(r"GadgetItem\.(HARD_CONTACT|HARD_CORNERS\[\d\]), M6S\.([A-Z0-9_]+)", cue.group(1)) != [
        ("HARD_CONTACT", "HARD_INSTALL_CONTACT"), ("HARD_CORNERS[0]", "HARD_INSTALL_CORNER1"), ("HARD_CORNERS[1]", "HARD_INSTALL_CORNER2"),
        ("HARD_CORNERS[2]", "HARD_INSTALL_CORNER3"), ("HARD_CORNERS[3]", "HARD_INSTALL_CORNER4")] \
        or "HARD_CONTACT = 8" not in src["siege/GadgetItem.java"] or "HARD_CORNERS = {15, 20, 25, 30}" not in src["siege/GadgetItem.java"]:
    probs.append("Cues.HARD: the hard breach's install cues or ticks have changed")
# ---- Mira's Black Mirror (2026-11-16, free placement, the glass thrown out): the block's particle models, the mesh and
# the numbers every side shares (siege/MirrorGeom), the glass's own materials, the far side's finish, its sounds by the
# bank's grouping, and the hooks the wall's bullets, blasts and charges go through
_bm = lambda *q: open(_os.path.join(_J, *q), encoding="utf-8").read() if _os.path.exists(_os.path.join(_J, *q)) else ""
bmj, bmb, bmm, bmc, bmg = _bm("siege", "BlackMirror.java"), _bm("siege", "BlackMirrorBlock.java"), _bm("client", "MirrorMesh.java"), \
    _bm("siege", "Cues.java"), _bm("siege", "MirrorGeom.java")
if not bmj or not bmg:
    probs.append("Black Mirror: siege/BlackMirror.java or siege/MirrorGeom.java is missing")
else:
    HW, HH = float(re.search(r"HALF_W = ([\d.]+)", bmj).group(1)), float(re.search(r"HALF_H = ([\d.]+)", bmj).group(1))
    PZ = float(re.search(r"PANE_Z = ([\d.]+)f", bmm).group(1))
    FW, FH = (float(x) for x in re.search(r"FRAME_HW = ([\d.]+), FRAME_HH = ([\d.]+)", bmg).groups())
    CAN = [float(x) for x in re.search(r"CANISTER = \{([-\d., ]+)\}", bmg).group(1).split(",")]
    VALVE = [float(x) for x in re.search(r"VALVE = new Vec3\(([-\d., ]+)\)", bmg).group(1).split(",")]
    for want in ("HOLD = 60, CUE = 5, CONTACT = 7, PRESS_A = 26, PRESS_B = 43, LOCK = 58", 'LAUNCHERS = Set.of(new ResourceLocation("sfms", "mgl320"))',
                 "EJECT_HOLD = 20, EJECT_CONTACT = 6, POP = 6, LATE = 20", "OUT = 33 / 128.0",
                 "public static boolean shatter(ServerLevel level, BlockPos pos)", "public static boolean directHit(ServerLevel level, BlockPos pos, Vec3 at)",
                 "public static boolean requestEject(ServerLevel level, BlockPos pos, Cause cause", "public static void popDue(ServerLevel level, BlockPos anchor)",
                 "public static Surface surface(BlockGetter level, BlockPos pos, Direction face, Vec3 at)"):
        if want not in bmj:
            probs.append(f"Black Mirror: '{want}' is no longer in BlackMirror.java (the hold's ticks, the launcher list, the canister, the shared surface)")
    if "SoundEvents." in bmj or bmj.count("LAUNCHERS") < 2 or "mgl320" in "".join(v for k, v in src.items() if not k.endswith("BlackMirror.java")):
        probs.append("Black Mirror: a vanilla sound in BlackMirror.java, or the launcher named somewhere else than its one list")
    # the canister: Piston once as it goes off, the four Explosion layers once each at the pop.
    # 2026-11-26 (the user's decision: the install ends with the mirror's ejection sound): each ejection event now has
    # exactly TWO legitimate play sites and no third. Piston: a cue of the install hold (Cues.MIRROR_SET at
    # BlackMirror.DEPLOYED, so a cancel stops it) and requestEject. The four Explosion layers: one helper
    # (explosionLayers, the one List.of of them), called from place (the wall cut, at the Plant clip's point) and popDue.
    pd = bmj[bmj.find("public static boolean requestEject"):bmj.find("public static void popDue")]
    pp = bmj[bmj.find("public static void popDue"):bmj.find("public static boolean canisterHit")]
    pl = bmj[bmj.find("public static boolean place("):bmj.find("private static void explosionLayers")]
    _allsrc = "\n".join(src.values())
    if pd.count("S17_MIRROR_EJECT_PISTON") != 1 or "S17_MIRROR_EJECT_A" in pd or pp.count("explosionLayers(level, mid);") != 1 \
            or bmj.count("List.of(M6S.S17_MIRROR_EJECT_A, M6S.S17_MIRROR_EJECT_B, M6S.S17_MIRROR_EJECT_C, M6S.S17_MIRROR_EJECT_D)") != 1 \
            or "new Explosion(" in bmj or ".explode(" in bmj:
        probs.append("Black Mirror: the canister's sounds (Piston at requestEject, Explosion's four layers at popDue) or a real explosion in it")
    if pl.count("explosionLayers(level, at);") != 1 or "Vec3 at = cuePoint(plan);" not in pl or "S17_MIRROR_EJECT_PISTON" in pl \
            or len(re.findall(r"(?<!void )explosionLayers\(", bmj)) != 2 or "public static final int DEPLOYED = 54;" not in bmj:
        probs.append("Black Mirror install: Deployed_Explosion's four layers once at place (from cuePoint), its Piston a cue at DEPLOYED 54, nothing else")
    for _ev, _n in (("S17_MIRROR_EJECT_PISTON", 2), ("S17_MIRROR_EJECT_A", 1), ("S17_MIRROR_EJECT_B", 1), ("S17_MIRROR_EJECT_C", 1), ("S17_MIRROR_EJECT_D", 1)):
        _uses = sum(len(re.findall(r"\bM6S\." + _ev + r"\b", t)) for k, t in src.items() if k != "M6S.java")
        if _uses != _n:
            probs.append(f"Black Mirror: M6S.{_ev} is named {_uses} times in the source (want {_n}: the install's and the ejection's, no third site)")
    if "STEP = 1 / 64.0" not in bmg or any(abs(v * 64 - round(v * 64)) < 0.05 for v in (HW, HH)):
        probs.append("MirrorGeom: the centre's 1/64 grid, or a window edge that can fall on a cell boundary (a zero-width cut, a lining coplanar with a neighbour)")
    if not re.search(r"MIRROR_SET\(new Cue\(BlackMirror\.CUE, M6S\.S17_MIRROR_SET_A, 1f\), new Cue\(BlackMirror\.CUE, M6S\.S17_MIRROR_SET_B, 1f\),\s*"
                     r"new Cue\(BlackMirror\.DEPLOYED, M6S\.S17_MIRROR_EJECT_PISTON, 1f\)\),", bmc) \
            or not re.search(r"MIRROR_EJECT\(\)[,;]", bmc):     # 2026-11-25: ASH_RELOAD follows it (its number is unchanged)
        probs.append("Cues: MIRROR_SET (the Plant clip's two layers at BlackMirror.CUE, then Deployed_Piston at BlackMirror.DEPLOYED) and MIRROR_EJECT (no clip: hands only)")
    if 'GLASS = EnumProperty.create("broken", Glass.class)' not in bmb or 'NORMAL("false")' not in bmb or 'CRACKED("true")' not in bmb \
            or "RenderShape.ENTITYBLOCK_ANIMATED" not in bmb or "SIDE" in bmb:
        probs.append("BlackMirrorBlock: the glass property (named broken: false/true read back an older save), drawn by its block entity, no SIDE")
    _sg = src.get("siege/Siege.java", "")
    if ".dynamicShape()" not in _sg[_sg.find("BLACK_MIRROR ="):][:400]:
        probs.append("Siege.BLACK_MIRROR: dynamicShape (its shape is its block entity's: never cached by state)")
    walls = [w.strip().lower() for w in re.search(r"enum Wall implements StringRepresentable \{\s*([A-Z_,\s]+);", bmb).group(1).replace("\n", " ").split(",")]
    bs = json.loads(z.read(f"{A}blockstates/black_mirror.json")) if f"{A}blockstates/black_mirror.json" in names else {"multipart": []}
    if sorted(p_["when"].get("wall") for p_ in bs["multipart"]) != sorted(walls) or any(set(p_["when"]) != {"wall"}
            or p_["apply"].get("model") != f"{NS}:block/black_mirror_{p_['when']['wall']}" for p_ in bs["multipart"]):
        probs.append(f"black_mirror blockstate: {len(bs['multipart'])} parts (want one per wall: {len(walls)})")
    for w in walls:
        mp_ = f"{A}models/block/black_mirror_{w}.json"
        mj = json.loads(z.read(mp_)) if mp_ in names else None
        if mj is None or mj.get("elements") or set(mj.get("textures", {})) != {"particle"} \
                or f"{A}textures/{mj['textures']['particle'].split(':', 1)[1]}.png" not in names:
            probs.append(f"black_mirror_{w}: not a particle-only model of an existing texture (the cells are drawn by client/MirrorRenderer)")
    if any(n.startswith(f"{A}models/block/black_mirror_") and n.endswith(("_left.json", "_right.json")) for n in names):
        probs.append("black_mirror: a cut model of the two-cell mirror is still in the jar")
    for w in walls:                                     # the textures client/MirrorRenderer draws each wall with
        for t in (("reinforced_slats_bm_m", "reinforced_edge") if w == "steel" else tuple(f"{w}_{k}" for k in range(4))):
            if f"{A}textures/block/{t}.png" not in names:
                probs.append(f"black_mirror: the wall texture block/{t}.png is missing")
    mm = meshes.get("mira_mirror") or read_mesh("mira_mirror")
    # 2026-11-17 (miracorr): split into the parts that move (make_mesh_assets.py "claims"), the finished look the same to
    # the corner and the uv (tools/mesh_canon.py; the hash before the split, backup m6s_src_before_miracorr_20261117)
    MIRA_PARTS = ["body", "wing_l", "wing_r", "handle_l", "handle_r", "lever_l", "catch_r", "canister", "needle", "piston_tl", "piston_tr",
                  "piston_bl", "piston_br", "pin_tl", "pin_tc", "pin_tr", "pin_bl", "pin_bc", "pin_br", "pin_l", "pin_r", "pane"]
    MIRA_FINISHED = "9f152f5ca563195dd6844f2ec7a8d5e8fb91c94404415e2cd0559c6803a16a3c"
    try:
        _mh, _mn = _mc.canon(z.read(f"{A}meshes/mira_mirror.m6mesh"))
        if _mh != MIRA_FINISHED or _mn != 13608:
            probs.append(f"Black Mirror mesh: the finished look changed (canonical hash {_mh[:12]}.., {_mn} triangles; want {MIRA_FINISHED[:12]}.., 13608): a split must not move a corner or a uv")
        else:
            print("finished Black Mirror mesh unchanged (canonical hash " + _mh[:16] + "..)")
    except (NameError, OSError, KeyError, ValueError) as _e:
        probs.append(f"Black Mirror mesh: could not hash its finished look ({_e})")
    if mm:
        pane = [v for pt in mm["parts"] if pt["name"] == "pane" for v in pt["verts"]]
        body = [v for pt in mm["parts"] if pt["name"] != "pane" for v in pt["verts"]]
        allv = pane + body
        size = [round(max(v[k] for v in allv) - min(v[k] for v in allv), 3) for k in range(3)]
        _mp = [pt["name"] for pt in mm["parts"]]
        if mm["triangles"] != 13608 or _mp != MIRA_PARTS or size != [1.594, 0.747, 0.469]:
            probs.append(f"Black Mirror mesh: {mm['triangles']} triangles, parts {_mp}, {size} blocks (want 13608, the parts {MIRA_PARTS}, [1.594, 0.747, 0.469]: stood up, never scaled)")
        else:
            _par = {pt["name"]: (_mp[pt["parent"]] if pt.get("parent", -1) >= 0 else None) for pt in mm["parts"]}
            if (_par["handle_l"], _par["handle_r"], _par["lever_l"], _par["catch_r"], _par["needle"], _par["pin_l"], _par["pin_r"]) \
                    != ("wing_l", "wing_r", "handle_l", "handle_r", "canister", "wing_l", "wing_r"):
                probs.append(f"Black Mirror mesh: what rides on what {_par}")
        px, py, pz = [abs(v[0]) for v in pane], [abs(v[1]) for v in pane], [v[2] for v in pane]
        if not pane or max(px) > HW + 0.001 or max(py) > HH + 0.001 or max(px) < HW - 0.002 or max(py) < HH - 0.002:
            probs.append("Black Mirror mesh: its panes are not the window BlackMirror.HALF_W x HALF_H (the cells' opening is cut to them)")
        elif not (min(pz) < PZ < max(pz)) or min(pz) < 0.05:
            probs.append(f"Black Mirror mesh: the panes' plane (z {min(pz):.3f} .. {max(pz):.3f}) against MirrorMesh.PANE_Z {PZ}")
        if abs(max(abs(v[0]) for v in allv) - FW) > 0.002 or abs(max(abs(v[1]) for v in allv) - FH) > 0.002 or min(v[2] for v in allv) < -1.0:
            probs.append("Black Mirror mesh: its bounds are not MirrorGeom.FRAME_HW x FRAME_HH (the frame cells are worked out from them)")
        loose = [v for v in body if v[2] < -0.006 and abs(v[0]) < HW - 0.001 and abs(v[1]) < HH - 0.001]
        if loose:
            probs.append(f"Black Mirror mesh: {len(loose)} corners of the frame hang in the window's opening inside the wall")
        pts = mm["points"]
        if any(k not in pts for k in ("grip_l", "grip_r", "pane_c_a", "pane_c_b", "pane_l_a", "pane_l_b", "pane_r_a", "pane_r_b", "canister_a", "canister_b", "valve")) \
                or pts["grip_l"][0] > -0.7 or pts["grip_r"][0] < 0.7 or pts["grip_l"][2] < 0.1 or pts["grip_r"][2] < 0.1:
            probs.append("Black Mirror mesh: its points (the two handles, the panes' corners, the canister and its valve)")
        else:
            inside = lambda p: all(CAN[k] <= p[k] <= CAN[k + 3] for k in range(3))
            if not inside(pts["canister_a"]) or not inside(pts["canister_b"]) or any(abs(VALVE[k] - pts["valve"][k]) > 0.002 for k in range(3)):
                probs.append(f"MirrorGeom.CANISTER {CAN} / VALVE {VALVE} do not hold the mesh's canister {pts['canister_a']} .. {pts['canister_b']} and valve {pts['valve']}")
        if any(m.get("size", (512, 512))[0] < 512 for m in mm["materials"]) or any(m["mode"] != 0 for m in mm["materials"]):
            probs.append("Black Mirror mesh: its texture is shrunk, or a material is not the source's opaque one")
    # the source's brown slabs are never the window: drawn only as the working surface of one not yet in a wall
    # (client/MirrorAnim.install sets the board; the wall's renderer never does)
    _mr, _ma = _bm("client", "MirrorRenderer.java"), _bm("client", "MirrorAnim.java")
    if "long hide = pane < 0 || board ? 0 : 1L << pane;" not in bmm or "rig == null ? null : rig.turns, alpha, hide, rig == null ? null : rig.moves" not in bmm \
            or ".board" in _mr or _ma.count("r.board = true") != 1 or "board = true" in _ma[_ma.find("static MirrorMesh.Rig eject("):]:
        probs.append("MirrorMesh: the source's brown slabs must never be drawn in a wall (only as the working surface before it, MirrorAnim.install)")
    p_ = f"{A}models/item/black_mirror.json"
    im = json.loads(z.read(p_)) if p_ in names else {}
    if im.get("base", {}).get("parent") != f"{NS}:item/reinforcement_empty" or set(im.get("perspectives", {})) != {"gui", "ground", "fixed"}:
        probs.append("black_mirror: a model in the hand (in the hands it is its mesh, client/MirrorClient)")
    for f_ in ("textures/item/black_mirror.png", "textures/mesh/mira_glass.png", "textures/mesh/mira_glass_cracked.png", "textures/mesh/mira_mirror.png"):
        if f"{A}{f_}" not in names:
            probs.append(f"black_mirror: missing {f_}")
    if f"{A}textures/mesh/mira_crack.png" in names:
        probs.append("black_mirror: the old crack sheet over the brown board is still shipped")
    try:
        from PIL import Image as _Im
        import io as _io
        for f_ in ("mira_glass", "mira_glass_cracked"):
            g = _Im.open(_io.BytesIO(z.read(f"{A}textures/mesh/{f_}.png"))).convert("RGBA")
            import numpy as _np
            mean = _np.asarray(g, _np.float64).reshape(-1, 4).mean(0).tolist()
            if g.size[0] < 256 or mean[3] < 254.9 or mean[0] > mean[2] + 2 or (f_ == "mira_glass" and max(mean[:3]) > 70):
                probs.append(f"textures/mesh/{f_}.png: not opaque dark glass (mean rgba {[round(m) for m in mean]}, size {g.size})")
    except (ImportError, KeyError):
        pass
    for l in ("en_us", "ko_kr"):
        d = json.loads(z.read(f"{A}lang/{l}.json"))
        for k in ["item.m6s.black_mirror", "block.m6s.black_mirror", "hud.m6s.gauge.black_mirror", "hud.m6s.gauge.mirror_eject", "hud.m6s.interact.mirror_eject",
                  "message.m6s.gadget.mirror_cancelled", "message.m6s.gadget.mirror_wall", "message.m6s.gadget.mirror_no_room", "message.m6s.gadget.mirror_thick",
                  "message.m6s.gadget.mirror_overlap", "message.m6s.gadget.mirror_glass", "message.m6s.gadget.mirror_open",
                  "message.m6s.gadget.too_far", "message.m6s.gadget.not_on_rope", "tooltip.m6s.black_mirror.use", "tooltip.m6s.black_mirror.warn"] \
                + [f"subtitles.m6s.s17_mirror_eject_{x}" for x in ("piston", "a", "b", "c", "d")]:
            if k not in d:
                probs.append(f"{l}: missing {k}")
        if d.get("hud.m6s.interact.mirror_eject", "").count("%s") != 1:
            probs.append(f"{l}: hud.m6s.interact.mirror_eject wants the key (%s)")
    for ev, want in {"s17_mirror_equip": 1, "s17_mirror_set_a": 1, "s17_mirror_set_b": 1, "s17_mirror_break": 4, "s17_mirror_destruction_a": 3,
                     "s17_mirror_destruction_b": 5}.items():
        got = [s2["name"] for s2 in _snd.get(ev, {}).get("sounds", [])]
        if len(got) != want or any(not g.startswith(f"{NS}:s17/mirror/") or f"{A}sounds/{g.split(':', 1)[1]}.ogg" not in names for g in got):
            probs.append(f"sound {ev}: {got} (want {want} of the selected set's mirror clips)")
    # Deployed_Piston: one sound; Deployed_Explosion: its four actions, each its own event (two singles, two random containers)
    EJ = {"s17_mirror_eject_piston": ["s_onewaymirror_deployed_piston_01"], "s17_mirror_eject_a": ["s_onewaymirror_deployed_explosion_01"],
          "s17_mirror_eject_b": ["s_onewaymirror_deployed_explosion_04"],
          "s17_mirror_eject_c": [f"s_onewaymirror_deployed_explosion_{n:02d}" for n in (2, 5, 7, 9)],
          "s17_mirror_eject_d": [f"s_onewaymirror_deployed_explosion_{n:02d}" for n in (3, 6, 8, 10, 11)]}
    for ev, want in EJ.items():
        got = sorted(s2["name"] for s2 in _snd.get(ev, {}).get("sounds", []))
        if got != sorted(f"{NS}:s17/mirror/{w}" for w in want) or any(f"{A}sounds/s17/mirror/{w}.ogg" not in names for w in want):
            probs.append(f"sound {ev}: {got} (want {want}: the bank's action -> container grouping)")
    if any(n.startswith(f"{A}sounds/s17_store/future/mirror/") for n in names):
        probs.append("Black Mirror: a Deployed clip is still stored as well as wired")
    if sum(1 for v in _snd.values() for s2 in v.get("sounds", []) if "onewaymirror_deployed" in s2["name"]) != 12:
        probs.append("Black Mirror: each of the twelve Deployed clips in exactly one event")
    # the hooks (one surface for the charges; the cells in every blast and bullet path; one damage path for bullets)
    _rd2 = lambda *q: open(_os.path.join(_J, *q), encoding="utf-8").read() if _os.path.exists(_os.path.join(_J, *q)) else ""
    _gi, _ce, _bk, _br2, _tt2, _bp2, _it = _rd2("siege", "GadgetItem.java"), _rd2("siege", "ChargeEntity.java"), _rd2("siege", "Breakables.java"), \
        _rd2("mixin", "BlockRayTraceMixin.java"), _rd2("mixin", "TaczTweaksInteractionMixin.java"), _rd2("mixin", "BulletPierceMixin.java"), _rd2("siege", "Interact.java")
    for src_, want, what in ((_gi, "BlackMirror.surface(level, pos, face, hit.getLocation())", "GadgetItem.chargeCheck reads the mirror's surface"),
                             (_gi, '"mirror_glass"', "GadgetItem.chargeCheck: only Fuze on the mirror itself"),
                             (_ce, "BlackMirror.surface(level, anchor, face", "ChargeEntity.attachmentPoint reads the same surface"),
                             (_ce, "BlackMirror.holeIn(level, cell)", "ChargeEntity.clamp: the open window is no wall"),
                             (_ce, "BlackMirror.unsupported(level, anchor, face(), position())", "ChargeEntity: off when the glass under it is out"),
                             (_ce, "BlackMirror.fuzeDrill(", "ChargeEntity.setOff: Fuze drills on a mirror"),
                             (_ce, "return -BlackMirror.standoff(", "ChargeEntity.inset: on the frame's or pane's face"),
                             (_bk, "if (s.getBlock() instanceof BlackMirrorBlock) {", "Breakables: a mirror's cells in blast and bulletPass"),
                             (_bk, "return bulletPasses(s) && !explosive;", "Breakables.tweaksPierce: explosive rounds meet our wood"),
                             (_br2, "BlackMirror.bulletHit(", "BlockRayTraceMixin: glass and wall apart"),
                             (_br2, "!Breakables.tweaks()", "BlockRayTraceMixin: wood met with tacz-tweaks, as a pierce"),
                             (_tt2, "BulletFlags.explosive(bullet)", "TaczTweaksInteractionMixin: explosive rounds stop"),
                             (_bp2, "implements BulletFlags", "BulletPierceMixin: tells the traces it is explosive"),
                             (_it, "What.MIRROR_EJECT", "Interact: the canister by the interact key")):
        if want not in src_:
            probs.append(f"Black Mirror hook: {what} ('{want}' is not in the source)")
    _ml, _sl, _dbg = _rd2("siege", "Melee.java"), _rd2("siege", "Sledge.java"), _rd2("siege", "MirrorDebug.java")
    _pc, _pm = _rd2("client", "MirrorPunchClient.java"), _rd2("net", "M6SNet.java")
    for src_, want, what in ((_ml, "com.portvalkyrie.m6s.match.Lean.eye(player)", "Melee: the rays start at the leaning view (as the hammer's)"),
                             (_ml, 'BlackMirror.melee(level, player, eye, end, hit, "lrt_swing")', "Melee.swing: the knife"),
                             (_ml, 'BlackMirror.melee(level, player, eye, end, hit, "gun_bash")', "Melee.bashNow: the gun bash"),
                             (_ml, 'hit(level, player, pos, "fist_adv")', "Melee.punch: the adventure-mode punch"),
                             (_sl, 'BlackMirror.meleeBlock(level, p, com.portvalkyrie.m6s.match.Lean.eye(p), hit, "sledge")', "Sledge: the hammer on the glass"),
                             (_pc, "p.blockActionRestricted(mc.level, pos, mc.gameMode.getPlayerMode())", "MirrorPunchClient: only where vanilla sends nothing"),
                             (_pc, "EventPriority.LOWEST", "MirrorPunchClient: after the guns', knives' and hammer's own handling"),
                             (_pm, "registerMessage(42, MirrorPunchMessage.class", "M6SNet: MirrorPunchMessage (42)"),
                             (bmj, "LAST_BLOW", "BlackMirror.meleeBlock: one blow taken once"),
                             (bmj, "shatter(level, pos, at, eye)", "BlackMirror.meleeBlock: the Break at the struck face"),
                             (bmj, "BREAK_OUT = 0.2", "BlackMirror: the Break's distance off the struck face"),
                             (_dbg, 'private static boolean on = Boolean.getBoolean("m6s.mirrorDebug");', "MirrorDebug: off unless switched on")):
        if want not in src_:
            probs.append(f"Black Mirror melee: {what} ('{want}' is not in the source)")
    if "playSound" in bmj[bmj.find("public static boolean meleeBlock"):bmj.find("public static boolean cracksGlass")] \
            or bmj[bmj.find("public static boolean shatter(ServerLevel level, BlockPos pos, @Nullable Vec3 at"):bmj.find("public static Vec3 breakPoint")].count("S17_MIRROR_BREAK") != 1:
        probs.append("Black Mirror: Break is played once, by shatter alone (never again on a cracked pane, never by the melee paths)")
    if _bp2.count("Breakables.bulletPass(") != 1 or "damage(" in _br2 or "damage(" in _tt2:
        probs.append("bullets: wall damage must come from Breakables.bulletPass alone (once a tick), never from a trace")
# ---- Finka's Adrenal Surge and Ash's rounds (2026-11-16): the item and its texts, the set's three Finka clips wired
# one each (Stop is no clip), the user's numbers, the channel, and Ash's hooks: the launcher still named in
# BlackMirror.java alone (checked above), its id test through BlackMirror.cracksGlass, the mixins it needs
for cls in ("siege/AdrenalSurge", "siege/AdrenalSurgeItem", "siege/AshRounds", "net/AbilityMessages$Surge", "net/AbilityMessages$Status",
            "client/AbilityClient"):
    if f"com/portvalkyrie/m6s/{cls}.class" not in names:
        probs.append(f"missing class {cls}")
if f"{A}textures/item/adrenal_surge.png" not in names:
    probs.append("adrenal_surge: missing its icon")
for l in ("en_us", "ko_kr"):
    d = json.loads(z.read(f"{A}lang/{l}.json"))
    for k in ["item.m6s.adrenal_surge", "tooltip.m6s.adrenal_surge.use", "tooltip.m6s.adrenal_surge.warn", "message.m6s.surge.attackers_only",
              "message.m6s.surge.active", "message.m6s.surge.cooldown", "message.m6s.surge.no_uses", "message.m6s.ash.attackers_only",
              "message.m6s.ash.no_shots", "hud.m6s.surge.on", "hud.m6s.surge.given", "hud.m6s.surge.uses", "hud.m6s.surge.free", "hud.m6s.surge.wait",
              "hud.m6s.ash.left", "hud.m6s.ash.free", "hud.m6s.ash.attackers_only"]:
        if k not in d:
            probs.append(f"{l}: missing {k}")
    if d.get("hud.m6s.surge.uses", "").count("%s") != 2 or d.get("hud.m6s.surge.wait", "").count("%s") != 2 or d.get("hud.m6s.ash.left", "").count("%s") != 2 \
            or d.get("message.m6s.surge.cooldown", "").count("%s") != 1 or d.get("hud.m6s.surge.on", "").count("%s") != 1:
        probs.append(f"{l}: the surge's or Ash's placeholders")
for ev, slug in (("s17_adrenal_start", "s_adrenalineboost_start"), ("s17_adrenal_loop_intro", "s_adrenalineboost_loop_intro"),
                 ("s17_adrenal_loop_main", "s_adrenalineboost_loop_main")):
    got = [s2["name"] for s2 in _snd.get(ev, {}).get("sounds", [])]
    if got != [f"{NS}:s17/adrenaline/{slug}_01"]:
        probs.append(f"sound {ev}: {got} (want the set's one {slug} clip)")
if any("adrenalineboost" in n and "stop" in n for n in names) or any("adrenal" in k and "stop" in k for k in _snd):
    probs.append("Adrenal Surge: its Stop is a control event, not a clip")
_rd_ = lambda *q: open(_os.path.join(_J, *q), encoding="utf-8").read() if _os.path.exists(_os.path.join(_J, *q)) else ""
_as, _ar, _bp, _br, _tt = _rd_("siege", "AdrenalSurge.java"), _rd_("siege", "AshRounds.java"), _rd_("mixin", "BulletPierceMixin.java"), \
    _rd_("mixin", "BlockRayTraceMixin.java"), _rd_("mixin", "TaczTweaksInteractionMixin.java")
for src_, want in ((_as, "USES = 3"), (_as, "DURATION = 10 * 20, COOLDOWN = 18 * 20"), (_as, "BONUS_DISPLAY = 20"),
                   (_as, "ArmorPlates.DISPLAY_PER_HP"), (_ar, "SHOTS = 3, FUSE = 30"), (_ar, 'NBT = "M6sAsh", TAG = "m6s_ash"'),
                   (_ar, "BlackMirror.cracksGlass("), (_ar, "BlackMirror.directHit("), (_ar, "ChargeEntity.ashBreach("),
                   (_bp, "AshRounds.TAG"), (_br, "AshRounds.isAsh("), (_tt, "AshRounds.isAsh(")):
    if want not in src_:
        probs.append(f"Finka / Ash: '{want}' is no longer in the source (the user's numbers, the hooks)")
if "MAX_HEALTH" in _as or "AttributeModifier" in _as:
    probs.append("Adrenal Surge: it must not touch maximum health (Rook's +30 is a MAX_HEALTH modifier)")
_net = open(_os.path.join(_J, "net", "M6SNet.java"), encoding="utf-8").read()
if "registerMessage(38, AbilityMessages.Surge.class" not in _net or "registerMessage(39, AbilityMessages.Status.class" not in _net:
    probs.append("M6SNet: AbilityMessages.Surge (38) / Status (39)")
# ---- 2026-11-17: no code reads an array's last element (x[x.length - 1]) without a length test before it: the
# 2026-11-16 16:22 client crash was SoundCues.onTick reading cues[cues.length - 1] of the canister's hands-only set
_LAST_OK = {("client/G5.java", "keys"): "G5.at: its key tables are constants that are never empty (keys[0] is read first)"}
for _root, _dirs, _files in os.walk(_J):
    for _f in _files:
        if not _f.endswith(".java"):
            continue
        _path = os.path.join(_root, _f)
        _rel = os.path.relpath(_path, _J).replace(os.sep, "/")
        _lines = open(_path, encoding="utf-8").read().split("\n")
        for _i, _ln in enumerate(_lines):
            for _m in re.finditer(r"\b([A-Za-z_][A-Za-z0-9_.]*)\[\1\.length\s*-\s*1\]", _ln):
                _nm = _m.group(1)
                if (_rel, _nm) in _LAST_OK:
                    continue
                _before = "\n".join(_lines[max(0, _i - 25):_i + 1])
                _esc = re.escape(_nm)
                if not re.search(_esc + r"\.length\s*(==\s*0|<=\s*0|<\s*1|>\s*0|>=\s*1|!=\s*0)", _before):
                    probs.append(f"{_rel}:{_i + 1}: {_nm}[{_nm}.length - 1] with no length test before it (an empty array throws: the SoundCues crash)")
# ---- Ash's breaching round sounds (2026-11-25, tools/make_ash_sounds.py; the user's decisions of that day): the seven
# events on exactly their files (registered <-> sounds.json <-> file <-> manifest is the general check above, which these
# 29 entries go through like the rest), each event played from its one place, the four shell clips stored and unplayable,
# the breach charge still on its own blast and Ash's breach never on it, the gun pack's sounds kept off by the two mixins
# for a marked launcher only, no new packet. Nobody listened: this checks the wiring, not how it sounds.
ASH_FILES = {
    "s17_ash_fire": (32, ["fire_world_2583060348"]),
    "s17_ash_fire_own": (16, ["fire_own_2824345860"]),
    "s17_ash_reload": (12, ["reload_3010007093"]),
    "s17_ash_contact": (16, [f"contact_{g}_{c}" for g, cs in (("a", (19182553, 1221417417, 2524569597)), ("b", (263449023, 1019263233, 1145506958)),
                                                               ("c", (3034600182, 3033705954, 3485678156)), ("d", (1439178053, 845012448, 3130324709)))
                             for c in cs]),
    "s17_ash_explo_l1": (24, [f"explo_l1_{c}" for c in (579285745, 127541228, 1033509740)]),
    "s17_ash_explo_l2": (24, [f"explo_l2_{c}" for c in (1395956321, 3851101461, 3666514937)]),
    "s17_ash_explo_tail": (24, [f"explo_tail_{c}" for c in (3596582189, 1902492976, 513354645, 177748045)]),
}
for ev, (reach, files) in ASH_FILES.items():
    got = sorted((s2["name"], s2.get("attenuation_distance")) for s2 in snd.get(ev, {}).get("sounds", []))
    if got != sorted((f"{NS}:s17/ash/{f}", reach) for f in files) or any(s2.get("stream") for s2 in snd.get(ev, {}).get("sounds", [])):
        probs.append(f"Ash sound {ev}: {got} (want {len(files)} of s17/ash at {reach})")
    if snd.get(ev, {}).get("subtitle") != f"subtitles.{NS}.{ev}":
        probs.append(f"Ash sound {ev}: its subtitle")
for ev in snd:
    if ev.startswith("s17_ash") and ev not in ASH_FILES:
        probs.append(f"Ash sound {ev}: not one of the seven")
if sorted(e["ogg"] for e in ash_man if e["status"] == "wired") != sorted(f"{A}sounds/s17/ash/{f}.ogg" for _, fs in ASH_FILES.values() for f in fs) \
        or sorted(e["ogg"] for e in ash_man if e["status"] != "wired") != [f"{A}sounds/s17_store/candidate/ash/s_bonfirelauncher_shells/{n:02d}.ogg" for n in (1, 2, 3, 4)] \
        or any(e["status"] not in ("wired", "candidate") or e["channels_out"] != 1 or e["loop_kept_whole"] for e in ash_man) \
        or sorted(e["cache_id"] for e in ash_man if e["status"] != "wired") != sorted((2665092761, 1962543092, 3363980549, 2190554688)):
    probs.append("Ash manifest: 25 wired clips under s17/ash and the 4 shell clips stored under s17_store/candidate/ash, nothing else")
if [n for n in names if "/ash/" in n and n.endswith(".ogg") and n not in {e["ogg"] for e in ash_man}]:
    probs.append("Ash: an ogg under an ash folder that the manifest does not have")
if any("shell" in s2["name"] for v in snd.values() for s2 in v["sounds"]) or any("shell" in k for k in snd) or "SHELL" in src["M6S.java"]:
    probs.append("Ash: the shell clips are stored only (when a shell is heard is not decided): no event, no registration")
_ash, _chg, _cu2, _ac, _sc = src["siege/AshRounds.java"], src["siege/ChargeEntity.java"], src["siege/Cues.java"], src.get("client/AshSoundClient.java", ""), \
    src["client/SoundCues.java"]
_m1, _m2 = src.get("mixin/AshGunSoundMixin.java", ""), src.get("mixin/AshGunSoundSendMixin.java", "")
_all = "\n".join(t for n, t in src.items() if n != "M6S.java")


def _body(text, start, end):
    i = text.find(start)
    j = text.find(end, i + 1) if i >= 0 else -1
    return text[i:j] if i >= 0 and j > i else ""


for field, where, what in (("S17_ASH_FIRE", _body(_ash, "public static void onShoot", "// ----"), "AshRounds.onShoot (the accepted shot)"),
                           ("S17_ASH_FIRE_OWN", _ac, "client/AshSoundClient.ownShot"),
                           ("S17_ASH_RELOAD", _cu2, "Cues.ASH_RELOAD"),
                           ("S17_ASH_CONTACT", _body(_ash, "static void impact", "private static boolean holds"), "AshRounds.impact"),
                           ("S17_ASH_EXPLO_L1", _body(_chg, "private static void ashBlastSound", "private static boolean floor"), "ChargeEntity.ashBlastSound"),
                           ("S17_ASH_EXPLO_L2", _body(_chg, "private static void ashBlastSound", "private static boolean floor"), "ChargeEntity.ashBlastSound"),
                           ("S17_ASH_EXPLO_TAIL", _body(_chg, "private static void ashBlastSound", "private static boolean floor"), "ChargeEntity.ashBlastSound")):
    _use = r"\bM6S\." + field + r"\b(?=\.get\(\)|\s*[,)])"      # a use in code (a javadoc's M6S.S17_ASH_* is not one)
    if len(re.findall(_use, _all)) != 1 or len(re.findall(_use, where)) != 1:
        probs.append(f"Ash sound {field}: played {len(re.findall(_use, _all))} times in the source, want once, in {what}")
_shoot = _body(_ash, "public static void onShoot", "// ----")
if not re.search(r"playSound\(p, p\.getX\(\), p\.getEyeY\(\), p\.getZ\(\), M6S\.S17_ASH_FIRE\.get\(\)", _shoot) \
        or _shoot.rfind("setCanceled(true)") > _shoot.find("S17_ASH_FIRE") or _shoot.find("isServer()") > _shoot.find("S17_ASH_FIRE"):
    probs.append("Ash fire: the positional shot goes to everyone but the shooter, on the server, after every refusal of onShoot")
if "AshSoundClient.ownShot(entity)" not in _m1 or _m1.count("AshRounds.marked(entity.getMainHandItem())") != 3 \
        or sorted(re.findall(r'method = "(\w+)"', _m1)) != ["playReloadSound", "playShootSound", "playSilenceSound"] \
        or re.findall(r'method = "(\w+)"', _m2) != ["sendSoundToNearby"] or "AshRounds.marked(entity.getMainHandItem())" not in _m2 \
        or "instanceof ServerPlayer" not in _m2 or any(m.count("require = 0") != m.count("@Inject") for m in (_m1, _m2)):
    probs.append("Ash: the gun pack's shot and reload sounds are kept off by AshGunSoundMixin (the holder's client) and AshGunSoundSendMixin "
                 "(what TACZ sends the others), for a marked launcher only, neither required")
_mxj = json.loads(z.read("m6s.mixins.json"))
if "AshGunSoundSendMixin" not in _mxj["mixins"] or "AshGunSoundMixin" not in _mxj.get("client", []) or "AshGunSoundMixin" in _mxj["mixins"]:
    probs.append("Ash: AshGunSoundSendMixin is a common mixin, AshGunSoundMixin a client one (TACZ's SoundPlayManager is a client class)")
for cls in ("mixin/AshGunSoundMixin", "mixin/AshGunSoundSendMixin", "client/AshSoundClient"):
    if f"com/portvalkyrie/m6s/{cls}.class" not in names:
        probs.append(f"missing class {cls}")
_imp = _body(_ash, "static void impact", "private static boolean holds")
if not (0 < _imp.find("S17_ASH_CONTACT") < _imp.find("BlackMirror.directHit(")) or "* OUT" not in _imp or "OUT = 0.2" not in _ash:
    probs.append("Ash contact: once in impact, before the mirror's test (a pane that only cracks has the contact and its own Break), OUT off the face")
_ab = _body(_chg, "public static void ashBreach", "private static void ashBlastSound")
_det = _body(_chg, "private void detonate", "case HARD")
_eff = _body(_chg, "private static void effects", "private void blast")
if "effects(level, e.position(), true, false)" not in _ab or "true, true)" in _ab or _ab.count("ashBlastSound(level, at, face)") != 1 \
        or "BREACH_BLAST" in _ab or "S17_BREACH_EXPLO_TAIL" in _ab or _chg.count("ashBlastSound(") != 2:
    probs.append("Ash breach: its own three layers once (ashBlastSound), never the breach charge's blast and tail")
if "effects(level, position(), true, true)" not in _det or "M6S.BREACH_BLAST.get()" not in _eff or "M6S.S17_BREACH_EXPLO_TAIL.get()" not in _eff \
        or len(re.findall(r"\bM6S\.BREACH_BLAST\b", _all)) != 1 or len(re.findall(r"\bM6S\.S17_BREACH_EXPLO_TAIL\b", _all)) != 1:
    probs.append("breach charge: it still plays its own blast (m6s:breach_blast) and tail (s17_breach_explo_tail), from effects alone")
if [s2["name"] for s2 in snd.get("s17_breach_explo_tail", {}).get("sounds", [])] != [f"{NS}:s17/breach/s_sheetcharge_explo_{n:02d}" for n in (1, 2)]:
    probs.append("breach charge: s17_breach_explo_tail is no longer its two clips")
if not re.search(r"MIRROR_EJECT\(\),\s*/\*\*.*?\*/\s*ASH_RELOAD\(new Cue\(0, M6S\.S17_ASH_RELOAD, 1f\)\);", _cu2, re.S) \
        or "return this == ASH_RELOAD;" not in _cu2 or "b.set.follows()" not in _sc or "this.looping = false;" not in _sc \
        or "Cues.ASH_RELOAD" not in _body(_ash, "public static void onReload", "public static void onReloaded") \
        or "reloadStateType.isReloading()" not in _body(_ash, "private static void reloadTick", "// ----") \
        or "GunFinishReloadEvent" not in _ash or "reloadTick(p);" not in _ash:
    probs.append("Ash reload: Cues.ASH_RELOAD (last in the list, on the player, never a loop), begun by TACZ's GunReloadEvent, stopped when the "
                 "reload is broken off (reloadTick), closed when it runs out")
if 'VERSION = "29"' not in open(_os.path.join(_J, "net", "M6SNet.java"), encoding="utf-8").read() or re.search(r"class\s+Ash\w*Message", _all):
    probs.append("Ash sounds: no packet was added for them (vanilla sound packets and CueMessage), the channel stays 29")
# ---- 2026-11-26: the signal disruptor jams every electronic gadget and ability, by ONE tag and ONE test (siege/Jammer)
# (a) every gadget item and entity registered in siege/Siege.java is either in the tag m6s:electronic or in the explicit
#     list below of what a jammer does not jam, so a new gadget cannot be forgotten: registering one fails here until
#     it is put on one side or the other;
# (b) nothing but Jammer.blocks decides (the field test is private to Jammer; JAM_CHARGES is gone);
# (c) each electronic device asks it at its trigger, and Finka's surge at its press.
_sg = src["siege/Siege.java"]
_allsrc = "\n".join(src.values())
_reg_items =set(re.findall(r'M6S\.ITEMS\.register\("([a-z0-9_]+)"', _sg)) | set(re.findall(r'\bgadget\("([a-z0-9_]+)"', _sg))
_reg_ents = set(re.findall(r'M6S\.ENTITIES\.register\("([a-z0-9_]+)"', _sg))
# not jammed, each with why. To make one of these jammable: move it into the tag AND give it a rule in the code
# (an item: nothing more, the default refuses its use in a field; a placed device: its entity asks Jammer.blocks).
NOT_ELECTRONIC_ITEMS = {
    "reinforcement": "steel panel, by hand", "barricade_kit": "boards, by hand", "shield_kit": "a folding shield, mechanical",
    "trap": "a tripwire claymore (superbwarfare's), mechanical", "armor_pack": "a bag of plates", "kona_station": "the defenders' own; not jammed (no attackers' jammer yet)",
    "black_mirror": "glass and a gas canister, mechanical", "sledgehammer": "a hammer", "rappel": "a rope",
    "proximity_mine": "the defenders' own; not jammed (no attackers' jammer yet)", "jammer": "the jammer itself",
    "cctv": "the map's camera block, the defenders' own; not jammed", "hostage_spawn_egg": "not a gadget",
    "pilot_drywall": "a wall", "pilot_drywall_reinforced": "a wall"}
NOT_ELECTRONIC_ENTITIES = {
    "hostage": "a person", "rappel_seat": "a seat on a rope", "jammer": "the jammer itself", "armor_pack": "a bag of plates",
    "kona_station": "the defenders' own; not jammed", "proximity_mine": "the defenders' own; not jammed",
    "cluster_grenade": "a bomblet already fired: nothing left to trigger", "gas_cloud": "gas already out: nothing left to trigger"}
# electronic though no item tag can name it (lrtactical's throwable item, told apart by NBT): marked in Jammer.java
MARKED_STACKS = {"gas grenade": "mark(GasCanisterEntity::grenade, Rule.DEPLOYED);"}


def _tag(path):
    p = f"data/{NS}/tags/{path}.json"
    if p not in names:
        probs.append(f"jammer: the tag file {p} is missing")
        return set()
    t = json.loads(z.read(p))
    if t.get("replace") is not False:
        probs.append(f"jammer: {p} must not replace (a datapack adds to it)")
    bad = [v for v in t["values"] if not v.startswith(NS + ":")]
    if bad:
        probs.append(f"jammer: {p} names something that is not ours {bad}")
    return {v.split(":", 1)[1] for v in t["values"]}


_el_items, _el_dep, _el_ents = _tag("items/electronic"), _tag("items/electronic_deployed"), _tag("entity_types/electronic")
for _kind, _regd, _tagged, _not in (("item", _reg_items, _el_items, NOT_ELECTRONIC_ITEMS), ("entity", _reg_ents, _el_ents, NOT_ELECTRONIC_ENTITIES)):
    for _n in sorted(_regd):
        if (_n in _tagged) == (_n in _not):
            probs.append(f"jammer: the {_kind} {NS}:{_n} is registered in Siege.java and must be in exactly one of: the tag m6s:electronic, "
                         f"the audit's not-electronic list (now: {'both' if _n in _tagged else 'neither'})")
    for _n in sorted((_tagged | set(_not)) - _regd):
        probs.append(f"jammer: {_kind} {NS}:{_n} is in the tag or the not-electronic list but Siege.java registers no such {_kind}")
if not _el_dep <= _el_items:
    probs.append(f"jammer: electronic_deployed names items that are not in electronic: {sorted(_el_dep - _el_items)}")
if _el_items != {"breach_charge", "hard_breach", "cluster_charge", "drone", "adrenal_surge"} or _el_dep != {"breach_charge", "hard_breach", "cluster_charge", "drone"} \
        or _el_ents != {"charge", "cluster_drill", "drone", "gas_canister"}:
    print(f"note: the electronic tags changed: items {sorted(_el_items)}, deployed {sorted(_el_dep)}, entities {sorted(_el_ents)}")
_jm = src["siege/Jammer.java"]
for _what, _line in MARKED_STACKS.items():
    if _line not in _jm:
        probs.append(f"jammer: the {_what} is no longer marked electronic in Jammer.java ({_line})")
if "JAM_CHARGES" in _allsrc:
    probs.append("jammer: JAM_CHARGES is back (charge jamming is always on, by the tag)")
if "private static boolean inField(Level level, Vec3 at, @Nullable Entity owner)" not in _jm or len(re.findall(r"\binField\(", _jm)) != 3 \
        or re.search(r"\bJammer\.(jams|inField)\(", _allsrc) or "public static boolean jams(" in _jm:
    probs.append("jammer: the field test must stay private to Jammer and asked only by its two blocks(...) (the one decision point)")
for _file, _need, _why in (
        ("siege/ChargeEntity.java", "filter(c -> !Jammer.blocks(c, p))", "a charge in a field is not set off by its detonator"),
        ("siege/ChargeEntity.java", "boolean jam = Jammer.blocks(this,", "a waiting charge's jammed flag"),
        ("drone/DroneEntity.java", "Jammer.blocks(this, p)", "a drone in a field"),
        ("siege/GasCanisterEntity.java", "mine.removeIf(c -> Jammer.blocks(c, p));", "a gas canister in a field is not set off"),
        ("siege/GasCanisterEntity.java", "boolean jam = Jammer.blocks(this,", "a waiting canister's jammed flag"),
        ("siege/AdrenalSurge.java", "if (Jammer.refuseUse(p, device)) {", "Finka's press in a field is refused before anything is counted"),
        ("siege/AdrenalSurge.java", "!Jammer.blocksUse(t, device)", "a teammate in a field does not receive the surge")):
    if _need not in src[_file]:
        probs.append(f"jammer: {_file} no longer asks Jammer ({_why}): '{_need}'")
_as = src["siege/AdrenalSurge.java"]
if not (0 < _as.find("if (Jammer.refuseUse(p, device)) {") < _as.find("USED.merge(p.getUUID(), 1, Integer::sum);")):
    probs.append("jammer: Finka's refusal must come before the use is counted")
_cd = _chg[_chg.find("public static boolean detonateNext"):_chg.find("private void setOff")]
if not (0 < _cd.find('GadgetItem.tell(level, p, "message.m6s.gadget.jammed", true);') < _cd.find("next.setOff(level);") < _cd.find("held.shrink(1);")):
    probs.append("jammer: a jammed press must be refused (the red line and gadget_deny) before any charge is set off or used up")
if "onUse(PlayerInteractEvent.RightClickItem event)" not in _jm or "event.setCancellationResult(InteractionResult.FAIL);" not in _jm:
    probs.append("jammer: the default rule (an electronic item's right click refused in a field, both sides) is gone")
for l in ("en_us", "ko_kr"):
    _d = json.loads(z.read(f"{A}lang/{l}.json"))
    for k in ("message.m6s.gadget.jammed", "message.m6s.jam.use", "message.m6s.jam.surge_missed", "entity.m6s.gas_canister", "message.m6s.gas.destroyed",
              "subtitles.m6s.s17_gas_trigger"):
        if not _d.get(k):
            probs.append(f"{l}: missing {k}")
# ---- 2026-11-26: Smoke's gas grenade waits for its thrower's press (siege/GasCanisterEntity)
_gc, _gcl, _gk = src["siege/GasCanisterEntity.java"], src["siege/GasCloud.java"], src["siege/GadgetKeys.java"]
_gd = z.read(f"{A}display/throwable/gas_grenade.json").decode()
if '"sounds":{}' not in _gd or "s17_gas_explo" in _gd:
    probs.append("gas grenade: its display must play nothing at the landing (the burst's sound is the canister's, when it is set off)")
if "GasCanisterEntity.place(level, at, by, yaw);" not in _gcl or "addFreshEntity(at(" in _gcl or "M6S.S17_GAS_STICK.get()" not in _gcl \
        or "S17_GAS_EXPLO" in _gcl:
    probs.append("gas grenade: the landing puts a waiting canister down with the Stick clip, never the cloud or the burst's sound")
_gb = _gc[_gc.find("private void burst("):_gc.find("// ---------------------------------------------------------------- broken")]
_gdet = _gc[_gc.find("public static boolean detonate("):_gc.find("private static GasCanisterEntity aimed(")]
_gdes = _gc[_gc.find("public void destroyed()"):_gc.find("public static void roundReset(")]
if "GasCloud.at(level, position(), owner())" not in _gb or _gb.count("M6S.S17_GAS_EXPLO.get()") != 1 or _gdet.count("M6S.S17_GAS_TRIGGER.get()") != 1 \
        or len(re.findall(r"\bM6S\.S17_GAS_(EXPLO|TRIGGER)\b", _allsrc)) != 2 or "SoundEvents." in _gc or "GasCloud" in _gdes or "playSound" in _gdes:
    probs.append("gas grenade: Trigger once at the press, Explo once at the burst (with the cloud), a broken canister silent and without gas, no vanilla sound")
if "public static final int FUSE = 8;" not in _gc or "public static final double VIEW_DEG = 20;" not in _gc \
        or "public static final int GAS_HOLD = 6;" not in _gk or "GasCanisterEntity.detonate(p);   // let go before GAS_HOLD" not in _gk \
        or 'score(p, "hs_ab") == GAS_ABILITY' not in _gk or "GAS_ABILITY = 8;" not in _gk:
    probs.append("gas grenade: the key rule's numbers (tap under GAS_HOLD 6 ticks sets off, hold throws; FUSE 8; in view 20 degrees) changed: update the texts too")
_rn = src["match/Rounds.java"]
if _rn.count("GasCanisterEntity.roundReset(server);") != 2 or "GasCanisterEntity" not in src["match/Gadgets.java"] \
        or "Siege.GAS_CANISTER.get(), GadgetRenderer::new" not in src["client/ClientSetup.java"]:
    probs.append("gas grenade: waiting canisters go at a round's start and end, are pinged as gadgets, and are drawn")
_sgt = [s2["name"] for s2 in snd.get("s17_gas_trigger", {}).get("sounds", [])]
if _sgt != [f"{NS}:s17/gas/f_toxicsmoke_trigger_01"] or f"{A}sounds/s17_store/candidate/gas/f_toxicsmoke_trigger/01.ogg" in names \
        or by_ogg.get(f"{A}sounds/s17/gas/f_toxicsmoke_trigger_01.ogg", {}).get("ogg_sha256") != "de7140a812f583a7323b443c138b871c99e3e8caec19b3ea56f3914e03dc211c":
    probs.append("gas grenade: s17_gas_trigger is the stored ToxicSmoke_Trigger clip, moved as it was (same bytes), not stored any more")
print("\n".join(probs) or "no asset problems")
print("tag:", tag["values"])
print("sounds:", {k: [s["name"] for s in v["sounds"]] for k, v in snd.items()})
