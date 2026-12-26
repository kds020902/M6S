"""Original triangle meshes for the gadgets (2026-11-16): glTF (+ .bin) -> assets/m6s/meshes/<name>.m6mesh and the
diffuse textures at their source size (assets/m6s/textures/mesh/). No Blender: the accessors are read with numpy.
The meshes are never re-boxed, voxelised or decimated here and the textures are never shrunk.

    py -3.13 tools/make_mesh_assets.py            convert everything in MESHES, write previews
    py -3.13 tools/make_mesh_assets.py shield     only that one
    py -3.13 tools/make_mesh_assets.py --info X   print a source's bones, materials and bounds (to write its MESHES entry)

Shipped meshes ("ship": True) go into src/main/resources; the others are only staged under out/mesh_20261116/staging
(converted and previewed, in no jar) until a gadget uses them. Previews: out/mesh_20261116/<name>_*.png, drawn by
tools/mesh_preview.py FROM THE CONVERTED FILE, so they show what the game's renderer (client/mesh) will read.

Model space of a converted mesh (blocks; 1 source metre = 1 block, never rescaled):
    +x  the right of someone standing behind it (at +z) and looking at its back
    +y  up
    +z  its back: the side its owner stands on (handles, grips, screens)
    origin: on the floor under its middle, so a placed one is drawn at its cell's (0.5, 0, 0.5)
The supplied glTFs already carry the Siege (x, y, z) -> glTF (x, z, -y) fix; whether +z really is the back is checked
per mesh on the previews ("turn": degrees about y applied on top when it is not; "origin": the source point that
becomes the model's origin). See tools/MESH_PIPELINE.md.

File format (.m6mesh, little endian; client/mesh/MeshLoader reads it):
    "M6MS" u16 version(1)
    u16 materials: str texture ("" = none: the tint alone), u8 mode (0 cutout, 1 translucent, 2 not drawn), u8 double sided, 4 x u8 tint rgba
    u16 parts:     str name, i16 parent (-1), 3 f32 pivot, 3 f32 hinge axis (0 0 0: none),
                   u16 batches: u16 material, u32 vertices, u32 indices,
                                vertices x (3 f32 position, 3 f32 normal, 2 f32 uv), indices x u32
    u16 points:    str name, i16 part (-1: the model), 3 f32
    6 f32 bounds (min xyz, max xyz)
    str = u16 length + utf-8
"""
import json
import os
import shutil
import struct
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources/assets/m6s"
OUT = ROOT / "out/mesh_20261116"
SRC = Path(os.environ.get("M6S_MESH_SRC",
                          r"D:\.codex\2026-11-11\referenced-chatgpt-conversation-this-is-an\outputs\Claude_신규4종_방패_ASH기존런처_수정본"))

CUTOUT, TRANSLUCENT, HIDDEN = 0, 1, 2      # HIDDEN: its triangles are in the file and are not drawn

# material: source material index -> {"tex": shipped texture name (None: untextured), "mode", "double", "tint" rgba 0..255}
# parts:    None (one part "body") or {"name": {"bones": [...], "pivot": (x, y, z) source coords, "axis": (x, y, z)}}:
#           every vertex goes to the part that owns its heaviest bone; a triangle to the part most of its corners are in
# points:   {"name": (x, y, z) in source coords} or {"name": ("bone", index)}: that bone's vertices' middle
# Mira's Black Mirror, source coordinates (lying flat: y its thickness): the middles of the two black handles at its
# ends (measured from the wings' vertices that stand more than 0.08 above the frame; +x is the installer's right), and
# two opposite corners of each of its three panes (what client/MirrorMesh lays the crack sheet over).
MIRA_POINTS = {
    "grip_l": (-0.766, 0.135, 0.02), "grip_r": (0.772, 0.135, -0.02),
    "pane_c_a": (-0.4990, 0.0401, -0.2375), "pane_c_b": (0.4990, 0.0491, 0.2373),
    "pane_l_a": (-0.7276, 0.0491, -0.2437), "pane_l_b": (-0.4689, 0.0581, 0.2434),
    "pane_r_a": (0.4689, 0.0491, -0.2437), "pane_r_b": (0.7276, 0.0581, 0.2434),
    # the canister (2026-11-16, measured from its red-textured vertices: model x -0.196 .. 0.187, y -0.309 .. -0.236,
    # z 0.070 .. 0.142) and its valve and gauge at its left end: siege/MirrorGeom.CANISTER and VALVE must hold them
    # (tools/m6s_audit.py), the server's hit box and the hands are those
    "canister_a": (-0.1958, 0.0402, 0.3085), "canister_b": (0.1865, 0.1126, 0.2361), "valve": (-0.17, 0.0856, 0.265),
}

def _mbox(lo, hi):
    """a box given in the Black Mirror's MODEL space (x right, y up, z out of the wall) as the source box the claims read
    (the mesh lies flat in its source: model (x, y, z) = source (x, -z, y + 0.0294))"""
    return (lo[0], lo[2] - 0.0294, -hi[1]), (hi[0], hi[2] - 0.0294, -lo[1])


def _rod(x, y):
    """the rod of the Black Mirror's anchor pin whose axis is at model (x, y): within 14 mm of it, in front of the contact plane"""
    return _mbox((x - 0.014, y - 0.014, -0.10), (x + 0.014, y + 0.014, -0.004))


MESHES = {
    # the deployable shield as it stands (V2, geometry 160908906114): the one mesh drawn in the hands, during the
    # set-down and standing, so nothing is ever swapped. 0.0707: its footprint (z -0.134 .. 0.276) centred on the cell.
    # 2026-11-16 "split": the SAME triangles (every corner, uv and material as before: tools/mesh_canon.py's hash of the
    # finished look is unchanged, the audit holds it) put into the parts that slide: each vertex goes with the bone of
    # the nearest vertex of the skinned deploy mesh 160908789952 (the same geometry: every static vertex has one within
    # 0.05 mm; no triangle straddles two parts). Its bones' regions (방패_본별정점_재검증.json): 0/2 the top plate
    # (y 0.69-1.25), 7/9 the upper middle plate (0.45-0.74), 6/8 the lower middle plate (0.16-0.48), 1/3 the base and
    # its floor rails (0-0.32), 4/5 the two grips (on the top plate: they ride on it). No pivot, no hinge: the plates
    # slide (client/ShieldAnim gives them their shifts; at rest every shift is zero and the mesh is the finished one).
    "shield": {
        "gltf": "models/DeployableShield/160908906114/0000002576EB0E82.gltf",
        "ship": True,
        "origin": (0.0, 0.0, 0.0707),
        "split": {"ref": "models/DeployableShield/160908789952/0000002576E948C0.gltf", "tolerance": 0.001,
                  "parts": {"top": [0, 2], "mid_hi": [7, 9], "mid_lo": [6, 8], "base": [1, 3], "grips": [4, 5]},
                  "parent": {"grips": "top"}},
        "materials": {
            0: {"tex": "shield_body", "mode": CUTOUT, "double": True},
            # the 14 narrow diagonal strips are real openings in the plates, glazed (previews/_probe_window.png): its
            # diffuse is an opaque green-grey, so drawn as it is they would be painted plates. See-through instead.
            1: {"tex": "shield_window", "mode": TRANSLUCENT, "double": True, "tint": (255, 255, 255, 96)},
            2: {"tex": "shield_decal", "mode": CUTOUT, "double": True},
        },
        # the two grips at the back: the middles of the deploy mesh's handle bones 5 (left) and 4 (right), see --info
        "points": {"grip_l": (-0.3095, 1.027, 0.082), "grip_r": (0.3090, 1.027, 0.0825),
                   "top": (0.0, 1.25, 0.0), "base": (0.0, 0.0, 0.0707)},
    },
    # the same shield's skinned deploy mesh (160908789952, 10 bones, no animation clip): split into its two wings about
    # the real centre hinge (every bone's pivot is on x = 0, z = 0). Staged only: the shipped motion is rigid, because
    # no hinge travel could be confirmed (tools/MESH_PIPELINE.md).
    "shield_deploy": {
        "gltf": "models/DeployableShield/160908789952/0000002576E948C0.gltf",
        "ship": False,
        "origin": (0.0, 0.0, 0.0707),
        "materials": {
            0: {"tex": "shield_body", "mode": CUTOUT, "double": True},
            1: {"tex": None, "mode": CUTOUT, "double": False, "tint": (120, 150, 140, 255)},
            2: {"tex": "shield_decal", "mode": CUTOUT, "double": True},
        },
        "parts": {
            "wing_l": {"bones": [0, 1, 5, 6, 7], "pivot": (0, 0, 0), "axis": (0, 1, 0)},
            "wing_r": {"bones": [2, 3, 4, 8, 9], "pivot": (0, 0, 0), "axis": (0, 1, 0)},
        },
        "points": {"grip_l": ("bone", 5), "grip_r": ("bone", 4)},
    },
    # ---- the other supplied meshes: static conversions for later workers (staged, no feature, orientation as supplied)
    # Rook's armour pack (22439849202, 12 bones, no animation clip), shipped 2026-11-16 (siege/ArmorPackEntity). As
    # supplied it is CLOSED (the carried state). Its bones: 4 the bag, 5-8 the back buckles, 3 and 9 its soft top
    # cover (skinned across both), 2 the carry handle on that cover, 0 and 1 TWO plates lying inside (the mesh has
    # two, not five), 10 and 11 two empty bones at its two ends (x = +-0.402: used as where the hands hold it).
    # "lid" = the cover with its handle as ONE rigid part (cut along the bones it would tear: the cover is skinned to
    # both), turned about bone 9's own pivot at the back top edge. The pivot is the rig's; that the axis runs along x
    # (the long edge) and how far it opens are this mod's design: there is no clip to read either from.
    "rook_armor_pack": {
        "gltf": "models/Rook/22439849202/000000053984ECF2.gltf", "ship": True,
        # turned half round: the cover's hinge (the source's +z edge) is AWAY from whoever carries and sets it down, so
        # the open cover stands behind the plates and does not hide them from the one who put it there
        "turn": 180,
        "materials": {0: {"tex": "rook_armor_pack", "mode": CUTOUT, "double": True}},
        "parts": {
            "body": {"bones": [4, 5, 6, 7, 8]},
            "lid": {"bones": [2, 3, 9], "pivot": (0.0, 0.245, 0.147), "axis": (1, 0, 0)},
            "plate_a": {"bones": [0]},
            "plate_b": {"bones": [1]},
        },
        # (source coordinates; after the turn the source's +x end is the carrier's left)
        "points": {"grip_l": (0.402, 0.103, 0.005), "grip_r": (-0.402, 0.103, 0.005),      # bones 10 and 11: the bag's two ends
                   "lid_edge": (0.0, 0.235, -0.155),                                        # the cover's free edge, its middle
                   "plate_a": ("bone", 0), "plate_b": ("bone", 1)},
    },
    # Thunderbird's Kona station (357483124940, 12 bones, no clip), shipped 2026-11-16 (siege/KonaEntity): one rigid
    # part, as supplied (legs out: the deployed state). Bones 3-11 are its three legs (three segments each, real
    # pivots), 1 a barrel on its left side, 2 a strap over its top: none is moved, there is nothing to read their
    # travel from. Material 1 (82 untextured, uv-less, single sided triangles: a disc and a flared plus-shaped
    # column standing 0.35 above the box) is kept in the file and NOT DRAWN (mode HIDDEN): it has no texture in the
    # source and no counterpart on the gadget; kona_station_views.png shows the mesh without it,
    # out/rookkona_20261116/kona_material1.png with it. To draw it: mode CUTOUT.
    "kona_station": {
        "gltf": "models/Thunderbird/357483124940/000000533BA798CC.gltf", "ship": True,
        "materials": {0: {"tex": "kona_station", "mode": CUTOUT, "double": True},
                      1: {"tex": None, "mode": HIDDEN, "double": False, "tint": (70, 72, 74, 255)},
                      2: {"tex": "kona_station", "mode": CUTOUT, "double": True}},
        "points": {"grip_l": ("bone", 1), "grip_r": (0.147, 0.16, 0.04),                    # the barrel on its left, the box's right side
                   "lamp": (0.0, 0.232, 0.04)},                                             # on top of the box, its middle
    },
    "kona_station_extra": {
        "gltf": "models/Thunderbird/364434139671/00000054D9F7AA17.gltf", "ship": False,
        "materials": {0: {"tex": None, "mode": CUTOUT, "double": False, "tint": (70, 72, 74, 255)},
                      1: {"tex": None, "mode": CUTOUT, "double": False, "tint": (70, 72, 74, 255)},
                      2: {"tex": "kona_station", "mode": CUTOUT, "double": True}},
    },
    # Mira's Black Mirror (42501503868, 17 bones, no clip), shipped 2026-11-16 (siege/MirrorBlock, client/MirrorClient).
    # Supplied LYING FLAT (source y = its thickness, -0.237 .. 0.232): "tilt" 90 stands it on a wall, the source's +y
    # (canister, hoses, lever: the installer's side) to the model's +z and its +z edge (the canister's) down; the origin
    # is the middle of the frame's own contact plane (source y = -0.0294: the big flat faces that lie on the wall), so
    # the model's z = 0 is the wall's face on the installer's side and everything at z < 0 (the eight anchor pins, the
    # four pistons' tips) is inside the wall. Bones: 0 the centre frame, 1 its four pistons, 9 / 14 the left / right
    # wing (hinge pivots at x = -+0.506, y = 0.088), 3-8, 13, 16 the anchor pins, 10-12, 15, 2 small levers and a valve.
    # "pane": the three window slabs (centre 0.998 x 0.475 x 0.009, each wing 0.259 x 0.487 x 0.009; 12 triangles each)
    # are in the frame's one material and bones in the source; carved out into a part of their own so the renderer can
    # leave them out for a viewer behind the mirror (client/MirrorRenderer). Their diffuse (a brown board with worn
    # edges, alpha 255) is drawn as supplied (2026-11-17: only as the opaque working surface before it is in a wall).
    # 2026-11-17 "miracorr": re-split into the parts that move (client/MirrorAnim), from the rig's own bones, every
    # vertex, uv and size as before (tools/mesh_canon.py's hash of the finished look is the same: the audit holds it):
    # body (bone 0), the side wings 9 / 14 about their real hinge pivots (x -+0.506, source y 0.088; axis upright),
    # the handles (the wing vertices standing out behind the wing ends: a box each, riding on their wing), the lock
    # lever on the left handle (bones 10-12, about bone 10's pivot) and the catch on the right one (15), the canister
    # (bone 0's vertices in MirrorGeom.CANISTER's box) with its gauge's needle (bone 2: a flat 36 x 23 mm piece on the dial
    # at the canister's left end, the valve, turned about its own pivot; the valve's housing itself is frame), the four pistons
    # (bone 1, one box a corner) and the eight anchor pins (3-8 on the centre frame, 13 / 16 on the wings), each with
    # its rod (skinned to the frame or the wing: the vertices of that bone within 14 mm of the pin's axis in front of the
    # contact plane). How far and in what order any of them moves is this mod's design (no clip, no footage).
    "mira_mirror": {
        "gltf": "models/Mira/42501503868/00000009E5497B7C.gltf", "ship": True,
        "tilt": 90, "origin": (0.0, -0.0294, 0.0),
        "materials": {**{i: {"tex": "mira_mirror", "mode": CUTOUT, "double": True} for i in range(4)},
                      "pane": {"tex": "mira_mirror", "mode": CUTOUT, "double": True}},
        "parts": {
            "body": {"bones": [0]},
            "wing_l": {"bones": [9], "pivot": (-0.506, 0.088, 0.0), "axis": (0, 0, -1)},
            "wing_r": {"bones": [14], "pivot": (0.506, 0.088, 0.0), "axis": (0, 0, -1)},
            "handle_l": {"bones": [], "parent": "wing_l", "claims": [([9], _mbox((-0.80, -0.25, 0.105), (-0.735, 0.10, 0.30)))]},
            "handle_r": {"bones": [], "parent": "wing_r", "claims": [([14], _mbox((0.735, -0.10, 0.105), (0.80, 0.25, 0.30)))]},
            "lever_l": {"bones": [10, 11, 12], "parent": "handle_l", "pivot": (-0.761, 0.135, 0.089), "axis": (1, 0, 0)},
            "catch_r": {"bones": [15], "parent": "handle_r", "pivot": (0.773, 0.116, -0.085), "axis": (1, 0, 0)},
            "canister": {"bones": [], "claims": [([0], _mbox((-0.205, -0.318, 0.062), (0.195, -0.228, 0.152)))]},
            "needle": {"bones": [2], "parent": "canister", "pivot": (-0.171, 0.104, 0.275), "axis": (0, 1, 0)},
            "piston_tl": {"bones": [1]},
            "piston_tr": {"bones": [], "claims": [([1], _mbox((0.2, 0.2, -0.2), (0.5, 0.5, 0.3)))]},
            "piston_bl": {"bones": [], "claims": [([1], _mbox((-0.5, -0.5, -0.2), (-0.2, -0.2, 0.3)))]},
            "piston_br": {"bones": [], "claims": [([1], _mbox((0.2, -0.5, -0.2), (0.5, -0.2, 0.3)))]},
            **{f"pin_{k}": {"bones": [b], "claims": [([0], _rod(x, y))]}
               for k, b, x, y in (("tl", 3, -0.44, 0.267), ("tc", 4, 0.0, 0.267), ("tr", 5, 0.44, 0.267),
                                  ("bl", 8, -0.44, -0.262), ("bc", 7, 0.0, -0.262), ("br", 6, 0.44, -0.262))},
            "pin_l": {"bones": [13], "parent": "wing_l", "claims": [([9], _rod(-0.75, -0.004))]},
            "pin_r": {"bones": [16], "parent": "wing_r", "claims": [([14], _rod(0.75, -0.004))]},
        },
        "carve": [{"part": "pane", "material": "pane", "expect": 36,
                   "boxes": [((-0.4995, 0.0399, -0.2385), (0.4995, 0.0495, 0.2380)),
                             ((-0.7280, 0.0489, -0.2445), (-0.4685, 0.0585, 0.2440)),
                             ((0.4685, 0.0489, -0.2445), (0.7280, 0.0585, 0.2440))]}],
        "points": MIRA_POINTS,
    },
    # the thin three-piece plate (42501503883, 36 triangles, 2 bones): the same three slabs as the body's own panes
    # (same UVs, same brown diffuse, MASK, alpha 255), 0.018 thick instead of 0.009 and 0.045-0.055 nearer the wall.
    # Nothing in its material or the previews says it is the glass (or the pane that is thrown out, or a wall cover):
    # staged only, used nowhere.
    "mira_mirror_plate": {
        "gltf": "models/Mira/42501503883/00000009E5497B8B.gltf", "ship": False,
        "tilt": 90, "origin": (0.0, -0.0294, 0.0),
        "materials": {0: {"tex": "mira_mirror", "mode": CUTOUT, "double": True}},
    },
}

_CT = {5120: np.int8, 5121: np.uint8, 5122: np.int16, 5123: np.uint16, 5125: np.uint32, 5126: np.float32}
_NC = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}


class Gltf:
    """a glTF 2.0 file with external buffers: accessors as numpy arrays (interleaved views too)"""

    def __init__(self, path):
        self.path = Path(path)
        self.j = json.loads(self.path.read_text(encoding="utf-8"))
        self.bufs = [(self.path.parent / b["uri"]).read_bytes() for b in self.j["buffers"]]

    def acc(self, i):
        a = self.j["accessors"][i]
        bv = self.j["bufferViews"][a["bufferView"]]
        dt, n = np.dtype(_CT[a["componentType"]]), _NC[a["type"]]
        off, stride, size = bv.get("byteOffset", 0) + a.get("byteOffset", 0), bv.get("byteStride", 0), dt.itemsize * n
        buf = self.bufs[bv["buffer"]]
        if stride and stride != size:
            raw = np.frombuffer(buf, np.uint8, count=stride * (a["count"] - 1) + size, offset=off)
            idx = np.arange(a["count"])[:, None] * stride + np.arange(size)[None, :]
            return raw[idx].copy().view(dt).reshape(a["count"], n)
        return np.frombuffer(buf, dt, count=a["count"] * n, offset=off).reshape(a["count"], n)

    def node_matrix(self):
        """the mesh node's own transform (the supplied files have none; a file that has one is not silently ignored)"""
        for n in self.j["nodes"]:
            if "mesh" in n:
                for k in ("matrix", "translation", "rotation", "scale"):
                    if k in n:
                        raise SystemExit(f"{self.path.name}: the mesh node has a {k}; apply it here first")
        return np.eye(4)

    def primitives(self):
        if len(self.j["meshes"]) != 1:
            raise SystemExit(f"{self.path.name}: {len(self.j['meshes'])} meshes, expected one")
        for p in self.j["meshes"][0]["primitives"]:
            if p.get("mode", 4) != 4:
                raise SystemExit(f"{self.path.name}: primitive mode {p.get('mode')} is not triangles")
            yield p

    def texture_file(self, material):
        m = self.j["materials"][material]
        t = m.get("pbrMetallicRoughness", {}).get("baseColorTexture")
        if t is None:
            return None
        img = self.j["images"][self.j["textures"][t["index"]]["source"]]
        return (self.path.parent / img["uri"]).resolve()

    def skin(self, prim):
        if "JOINTS_0" not in prim["attributes"]:
            return None
        joints, weights = self.acc(prim["attributes"]["JOINTS_0"]), self.acc(prim["attributes"]["WEIGHTS_0"]).astype(np.float64)
        if weights.dtype != np.float64:
            weights = weights.astype(np.float64)
        return joints[np.arange(len(joints)), weights.argmax(1)]


def info(path):
    g = Gltf(path)
    prims = list(g.primitives())
    pos = g.acc(prims[0]["attributes"]["POSITION"])
    print(f"{path}\n vertices {len(pos)}  min {pos.min(0).round(4)}  max {pos.max(0).round(4)}")
    for p in prims:
        idx = g.acc(p["indices"]).ravel()
        v = np.unique(idx)
        m = g.j["materials"][p["material"]]
        tex = g.texture_file(p["material"])
        print(f" material {p['material']}: {len(idx) // 3} triangles, {m.get('alphaMode', 'OPAQUE')}, double sided {m.get('doubleSided', False)}, "
              f"texture {tex.name if tex else None}, bounds {pos[v].min(0).round(3)} .. {pos[v].max(0).round(3)}")
    dom = g.skin(prims[0])
    if dom is not None:
        ibm = g.acc(g.j["skins"][0]["inverseBindMatrices"]).reshape(-1, 4, 4)
        for b, node in enumerate(g.j["skins"][0]["joints"]):
            sel = dom == b
            bind = np.linalg.inv(ibm[b].T)
            name = g.j["nodes"][node]["name"].split("_join_")[-1]
            if sel.any():
                print(f" bone {b} {name}: {sel.sum()} vertices, bounds {pos[sel].min(0).round(3)} .. {pos[sel].max(0).round(3)}, "
                      f"middle {((pos[sel].min(0) + pos[sel].max(0)) / 2).round(4)}, pivot {bind[:3, 3].round(3)}, x axis {bind[:3, 0].round(2)}")
            else:
                print(f" bone {b} {name}: no vertices, pivot {bind[:3, 3].round(3)}")


def _str(s):
    b = s.encode("utf-8")
    return struct.pack("<H", len(b)) + b


def convert(name, cfg):
    g = Gltf(SRC / cfg["gltf"])
    g.node_matrix()
    prims = list(g.primitives())
    attrs = prims[0]["attributes"]
    for p in prims:
        if p["attributes"] != attrs:
            raise SystemExit(f"{name}: primitives with different vertex buffers are not handled")
    pos = g.acc(attrs["POSITION"]).astype(np.float64)
    nrm = g.acc(attrs["NORMAL"]).astype(np.float64)
    uv = g.acc(attrs["TEXCOORD_0"]).astype(np.float64)
    length = np.linalg.norm(nrm, axis=1)
    if (length < 1e-6).any():
        raise SystemExit(f"{name}: {(length < 1e-6).sum()} zero normals")
    nrm = nrm / length[:, None]
    # the model's own space: the origin, then a turn about y if the back is not at +z
    origin = np.array(cfg.get("origin", (0, 0, 0)), np.float64)
    a = np.radians(cfg.get("turn", 0))
    turn = np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])
    # "tilt": degrees about x, before the turn (a mesh supplied lying flat stood up: 90 takes the source's +y to the
    # model's +z and its +z to the model's -y). A proper rotation: nothing is mirrored.
    t = np.radians(cfg.get("tilt", 0))
    tilt = np.array([[1, 0, 0], [0, np.cos(t), -np.sin(t)], [0, np.sin(t), np.cos(t)]])
    turn = turn @ tilt
    src_pos = pos.copy()                                             # (the carve boxes are in source coordinates)
    place = lambda p: (np.asarray(p, np.float64) - origin) @ turn.T
    pos, nrm = place(pos), nrm @ turn.T

    parts_cfg = cfg.get("parts") or {"body": {}}
    split = cfg.get("split")
    if split:
        parts_cfg = {k: {} for k in split["parts"]}
    part_names = list(parts_cfg)
    dom = g.skin(prims[0])
    vert_part = np.zeros(len(pos), np.int64)
    if split:
        # each vertex with the bone of the nearest vertex of the skinned reference (same source frame), its part
        ref = Gltf(SRC / split["ref"])
        rprim = list(ref.primitives())[0]
        rpos = ref.acc(rprim["attributes"]["POSITION"]).astype(np.float64)
        rdom = ref.skin(rprim)
        owner = {b: i for i, pn in enumerate(part_names) for b in split["parts"][pn]}
        missing = sorted(set(np.unique(rdom).tolist()) - set(owner))
        if missing:
            raise SystemExit(f"{name}: reference bones {missing} are in no part")
        near, dist = np.empty(len(src_pos), np.int64), np.empty(len(src_pos))
        for i in range(0, len(src_pos), 1000):
            d = ((src_pos[i:i + 1000, None, :] - rpos[None, :, :]) ** 2).sum(-1)
            near[i:i + 1000], dist[i:i + 1000] = d.argmin(1), np.sqrt(d.min(1))
        if dist.max() > split["tolerance"]:
            raise SystemExit(f"{name}: a vertex is {dist.max():.4f} from the reference: not the same geometry")
        vert_part = np.array([owner[b] for b in rdom[near].tolist()], np.int64)
        for p in prims:
            tp = vert_part[g.acc(p["indices"]).reshape(-1, 3).astype(np.int64)]
            if ((tp[:, 0] != tp[:, 1]) | (tp[:, 1] != tp[:, 2])).any():
                raise SystemExit(f"{name}: a triangle straddles two parts")
        print(f"{name}: split by {Path(split['ref']).name}, nearest reference vertex at most {dist.max() * 1000:.3f} mm away")
    elif cfg.get("parts"):
        if dom is None:
            raise SystemExit(f"{name}: parts by bones, but the mesh has no skin")
        owner = {}
        for i, pn in enumerate(part_names):
            for b in parts_cfg[pn]["bones"]:
                if b in owner:
                    raise SystemExit(f"{name}: bone {b} is in two parts")
                owner[b] = i
        missing = sorted(set(np.unique(dom).tolist()) - set(owner))
        if missing:
            raise SystemExit(f"{name}: bones {missing} are in no part")
        vert_part = np.array([owner[b] for b in dom.tolist()], np.int64)
        # 2026-11-17 "claims": [(bones, (lo, hi) source box)] of a part take, BEFORE the plain bone owners above, the
        # vertices of those bones that lie inside the box (a pin's rod skinned to the frame, a handle on a wing, one
        # piston of the four on one bone). A vertex two boxes want stops the conversion. Nothing is moved: a vertex only
        # changes the part it is in (tools/mesh_canon.py's hash of the finished look stays the same).
        claimed = np.full(len(pos), -1, np.int64)
        for i, pn in enumerate(part_names):
            for bones, (lo, hi) in parts_cfg[pn].get("claims", []):
                sel = np.isin(dom, bones) & (src_pos >= np.array(lo)).all(1) & (src_pos <= np.array(hi)).all(1)
                if (claimed[sel] >= 0).any():
                    raise SystemExit(f"{name}: part {pn} claims vertices another part's box has")
                if not sel.any():
                    raise SystemExit(f"{name}: part {pn}'s box {lo} .. {hi} takes no vertex")
                claimed[sel] = i
        vert_part = np.where(claimed >= 0, claimed, vert_part)

    # textures and materials (the order of first use)
    mats, mat_index = [], {}
    tex_dir = (RES if cfg["ship"] else OUT / "staging") / "textures/mesh"
    tex_dir.mkdir(parents=True, exist_ok=True)
    for p in prims:
        mi = p["material"]
        if mi in mat_index:
            continue
        mc = cfg["materials"][mi]
        src = g.texture_file(mi)
        if mc["tex"] is not None:
            if src is None or not src.exists():
                raise SystemExit(f"{name}: material {mi} has no texture file")
            dst = tex_dir / f"{mc['tex']}.png"
            if not dst.exists() or dst.read_bytes() != src.read_bytes():
                shutil.copyfile(src, dst)      # as supplied: the source size, the source bytes
        mat_index[mi] = len(mats)
        mats.append((f"m6s:textures/mesh/{mc['tex']}.png" if mc["tex"] else "", mc.get("mode", CUTOUT), 1 if mc.get("double") else 0,
                     tuple(mc.get("tint", (255, 255, 255, 255)))))
    # "carve": triangles of the source lying wholly inside a box (source coordinates) become a part of their own with a
    # material of their own (a pane inside a frame that the source keeps in one material and one bone). The triangles
    # are the source's, moved to another batch: none is added, dropped or changed. "expect": how many it must be.
    carves = cfg.get("carve", [])
    for cv in carves:
        mc = cfg["materials"][cv["material"]]
        mat_index[cv["material"]] = len(mats)
        mats.append((f"m6s:textures/mesh/{mc['tex']}.png" if mc["tex"] else "", mc.get("mode", CUTOUT), 1 if mc.get("double") else 0,
                     tuple(mc.get("tint", (255, 255, 255, 255)))))

    def carved(idx):
        out_ = np.full(len(idx), -1, np.int64)
        c = src_pos[idx]
        for ci, cv in enumerate(carves):
            for lo, hi in cv["boxes"]:
                out_[((c >= np.array(lo)) & (c <= np.array(hi))).all(axis=(1, 2)) & (out_ < 0)] = ci
        return out_

    for ci, cv in enumerate(carves):
        n = sum(int((carved(g.acc(p["indices"]).reshape(-1, 3).astype(np.int64)) == ci).sum()) for p in prims)
        if "expect" in cv and n != cv["expect"]:
            raise SystemExit(f"{name}: carve {cv['part']} took {n} triangles, expected {cv['expect']}")

    out = bytearray(b"M6MS" + struct.pack("<H", 1))
    out += struct.pack("<H", len(mats))
    for tex, mode, double, tint in mats:
        out += _str(tex) + struct.pack("<BB4B", mode, double, *tint)
    out += struct.pack("<H", len(part_names) + len(carves))
    tris_total, report = 0, []
    for pi, pn in enumerate(part_names + [cv["part"] for cv in carves]):
        ci = pi - len(part_names)                                    # >= 0: a carved part
        pc = parts_cfg[pn] if ci < 0 else {}
        pivot = place(pc.get("pivot", origin)) if "pivot" in pc else np.zeros(3)
        axis = np.asarray(pc.get("axis", (0, 0, 0)), np.float64) @ turn.T
        batches = []
        for p in prims:
            idx = g.acc(p["indices"]).reshape(-1, 3).astype(np.int64)
            tp = vert_part[idx]
            # a triangle whose corners are in two parts goes with most of them (the first corner's on a three-way tie)
            tri_part = np.where(tp[:, 1] == tp[:, 2], tp[:, 1], tp[:, 0])
            cut = carved(idx) if carves else np.full(len(idx), -1, np.int64)
            sel = idx[(tri_part == pi) & (cut < 0)] if ci < 0 else idx[cut == ci]
            if not len(sel):
                continue
            used, inv = np.unique(sel, return_inverse=True)
            v = np.hstack([pos[used], nrm[used], uv[used]]).astype("<f4")
            batches.append((mat_index[p["material"] if ci < 0 else carves[ci]["material"]], v, inv.reshape(-1).astype("<u4")))
            tris_total += len(sel)
        parent = part_names.index(split["parent"][pn]) if split and pn in split.get("parent", {}) else -1
        if ci < 0 and "parent" in pc:                                # a part riding on another (a handle on its wing)
            parent = part_names.index(pc["parent"])
            if parent >= pi:
                raise SystemExit(f"{name}: part {pn} is listed before its parent {pc['parent']}")
        out += _str(pn) + struct.pack("<h3f3f", parent, *pivot, *axis) + struct.pack("<H", len(batches))
        for mi, v, ix in batches:
            out += struct.pack("<HII", mi, len(v), len(ix)) + v.tobytes() + ix.tobytes()
        report.append(f"{pn} {sum(len(b[2]) for b in batches) // 3}")
    points = {}
    for k, v in cfg.get("points", {}).items():
        if isinstance(v[0], str):
            sel = dom == v[1]
            points[k] = (pos[sel].min(0) + pos[sel].max(0)) / 2
        else:
            points[k] = place(v)
    out += struct.pack("<H", len(points))
    for k, v in points.items():
        out += _str(k) + struct.pack("<h3f", -1, *v)
    out += struct.pack("<6f", *pos.min(0), *pos.max(0))

    src_tris = sum(g.j["accessors"][p["indices"]]["count"] // 3 for p in prims)
    if tris_total != src_tris:
        raise SystemExit(f"{name}: {tris_total} triangles written, the source has {src_tris}")
    dst = (RES if cfg["ship"] else OUT / "staging") / "meshes" / f"{name}.m6mesh"
    dst.parent.mkdir(parents=True, exist_ok=True)
    dst.write_bytes(out)
    print(f"{name}: {src_tris} triangles (all kept), {len(pos)} vertices, parts [{', '.join(report)}], "
          f"bounds {pos.min(0).round(4).tolist()} .. {pos.max(0).round(4).tolist()}, {len(out)} bytes -> {dst.relative_to(ROOT)}"
          + ("" if cfg["ship"] else "  (staged, not shipped)"))
    for k, v in points.items():
        print(f"   point {k}: {np.round(v, 4).tolist()}")
    return dst


def white():
    """the 4 x 4 white texture an untextured material is drawn with (its tint is the colour)"""
    from PIL import Image
    p = RES / "textures/mesh/white.png"
    if not p.exists():
        p.parent.mkdir(parents=True, exist_ok=True)
        Image.new("RGBA", (4, 4), (255, 255, 255, 255)).save(p)


def main(argv):
    if argv and argv[0] == "--info":
        info(SRC / MESHES[argv[1]]["gltf"] if argv[1] in MESHES else Path(argv[1]))
        return
    names = [a for a in argv if not a.startswith("-")] or list(MESHES)
    OUT.mkdir(parents=True, exist_ok=True)
    white()
    done = [(n, convert(n, MESHES[n])) for n in names]
    if "--no-preview" not in argv:
        import mesh_preview
        for n, path in done:
            mesh_preview.sheet(path, OUT / f"{n}_views.png", title=n)


if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    main(sys.argv[1:])
