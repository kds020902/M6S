"""Offline preview of a converted mesh (.m6mesh, tools/make_mesh_assets.py): a small software rasteriser (z-buffer,
the mesh's own UVs and textures, the game's two-light entity shading, cutout alpha, back-face culling where the
material is one sided). It reads the SAME file the mod's renderer reads, so a preview that is the right way round
proves the converted asset, not just the source.

    py -3.13 tools/mesh_preview.py <file.m6mesh> <out.png>       six-view sheet
Used as a module by make_mesh_assets.py (sheet) and tools/shield_mesh_preview.py (poses, the collision boxes).
"""
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

# Minecraft's entity lighting (Lighting.setupLevel: two lights, min(1, (d0 + d1) * 0.6 + 0.4))
_L0 = np.array([0.2, 1.0, -0.7]) / np.linalg.norm([0.2, 1.0, -0.7])
_L1 = np.array([-0.2, 1.0, 0.7]) / np.linalg.norm([-0.2, 1.0, 0.7])


class Mesh:
    def __init__(self, path):
        self.path = Path(path)
        d = self.path.read_bytes()
        self.o = 0

        def take(fmt):
            v = struct.unpack_from("<" + fmt, d, self.o)
            self.o += struct.calcsize("<" + fmt)
            return v

        def s():
            n, = take("H")
            v = d[self.o:self.o + n].decode("utf-8")
            self.o += n
            return v

        if d[:4] != b"M6MS":
            raise SystemExit(f"{path}: not an m6mesh")
        self.o = 4
        version, = take("H")
        self.materials = []
        for _ in range(take("H")[0]):
            tex = s()
            mode, double, r, g, b, a = take("BB4B")
            self.materials.append({"tex": tex, "mode": mode, "double": bool(double), "tint": (r, g, b, a), "image": None})
        self.parts = []
        for _ in range(take("H")[0]):
            name = s()
            parent, px, py, pz, ax, ay, az = take("h3f3f")
            batches = []
            for _ in range(take("H")[0]):
                mi, nv, ni = take("HII")
                v = np.frombuffer(d, "<f4", nv * 8, self.o).reshape(nv, 8).astype(np.float64)
                self.o += nv * 32
                ix = np.frombuffer(d, "<u4", ni, self.o).reshape(-1, 3).astype(np.int64)
                self.o += ni * 4
                batches.append((mi, v, ix))
            self.parts.append({"name": name, "parent": parent, "pivot": np.array([px, py, pz]), "axis": np.array([ax, ay, az]), "batches": batches})
        self.points = {}
        for _ in range(take("H")[0]):
            name = s()
            part, x, y, z = take("h3f")
            self.points[name] = np.array([x, y, z], np.float64)
        b = take("6f")
        self.min, self.max = np.array(b[:3]), np.array(b[3:])
        for m in self.materials:
            if m["tex"]:
                rel = m["tex"].split(":", 1)[1]                      # textures/mesh/x.png, beside meshes/
                m["image"] = np.asarray(Image.open(self.path.parent.parent / rel).convert("RGBA"), np.float64) / 255.0

    def triangles(self):
        return sum(len(ix) for p in self.parts for _, _, ix in p["batches"])


def hinge(part, degrees):
    """the 4 x 4 that turns `part` about its own pivot and axis"""
    a = np.radians(degrees)
    x, y, z = part["axis"] / (np.linalg.norm(part["axis"]) or 1)
    c, s_, t = np.cos(a), np.sin(a), 1 - np.cos(a)
    r = np.array([[t * x * x + c, t * x * y - s_ * z, t * x * z + s_ * y], [t * x * y + s_ * z, t * y * y + c, t * y * z - s_ * x],
                  [t * x * z - s_ * y, t * y * z + s_ * x, t * z * z + c]])
    m = np.eye(4)
    m[:3, :3] = r
    m[:3, 3] = part["pivot"] - r @ part["pivot"]
    return m


def ortho(fwd, up, centre, half):
    """a camera looking along `fwd`, `half` blocks from the middle to the picture's edge"""
    fwd = np.asarray(fwd, float) / np.linalg.norm(fwd)
    right = np.cross(fwd, up)
    right /= np.linalg.norm(right)
    return {"kind": "ortho", "right": right, "up": np.cross(right, fwd), "fwd": fwd, "centre": np.asarray(centre, float), "half": half}


def persp(eye, fwd, up=(0, 1, 0), fov=70):
    fwd = np.asarray(fwd, float) / np.linalg.norm(fwd)
    right = np.cross(fwd, up)
    right /= np.linalg.norm(right)
    return {"kind": "persp", "right": right, "up": np.cross(right, fwd), "fwd": fwd, "centre": np.asarray(eye, float), "t": np.tan(np.radians(fov) / 2)}


def _project(cam, p, w, h):
    d = p - cam["centre"]
    x, y, z = d @ cam["right"], d @ cam["up"], d @ cam["fwd"]
    if cam["kind"] == "ortho":
        k = np.full_like(z, 1 / cam["half"])
        depth = z
    else:
        zc = np.maximum(z, 1e-4)
        k = 1 / (zc * cam["t"])
        depth = z
    s = min(w, h) / 2
    return np.stack([w / 2 + x * k * s, h / 2 - y * k * s, depth], 1)


class Canvas:
    def __init__(self, w, h, bg=(40, 44, 52)):
        self.w, self.h = w, h
        self.rgb = np.empty((h, w, 3))
        self.rgb[:] = np.array(bg) / 255.0
        self.z = np.full((h, w), np.inf)

    def draw(self, mesh, cam, model=None, part_models=None, flat=None, alpha=1.0):
        """model: 4 x 4 for the whole mesh; part_models: {part name: 4 x 4} applied first; flat: a colour instead of the textures"""
        model = np.eye(4) if model is None else model
        for translucent in (0, 1):                                    # the see-through materials last, as the game draws them
            for part in mesh.parts:
                m = model @ (part_models or {}).get(part["name"], np.eye(4))
                for mi, v, ix in part["batches"]:
                    mat = mesh.materials[mi]
                    if mat["mode"] != translucent:
                        continue
                    pos = v[:, :3] @ m[:3, :3].T + m[:3, 3]
                    nrm = v[:, 3:6] @ m[:3, :3].T
                    self._tris(cam, pos, nrm, v[:, 6:8], ix, mat, flat, alpha * (mat["tint"][3] / 255.0 if flat is None else 1))

    def boxes(self, cam, boxes, colour=(255, 80, 80), model=None, alpha=0.45):
        """axis-aligned boxes (x0 y0 z0 x1 y1 z1, blocks) under `model`, flat shaded and see-through"""
        model = np.eye(4) if model is None else model
        quads = [(0, 1, 3, 2, (0, 0, -1)), (4, 6, 7, 5, (0, 0, 1)), (0, 4, 5, 1, (0, -1, 0)), (2, 3, 7, 6, (0, 1, 0)), (0, 2, 6, 4, (-1, 0, 0)), (1, 5, 7, 3, (1, 0, 0))]
        for b in boxes:
            c = np.array([[b[0 + 3 * (i & 1)], b[1 + 3 * ((i >> 1) & 1)], b[2 + 3 * ((i >> 2) & 1)]] for i in range(8)], float)
            pos = c @ model[:3, :3].T + model[:3, 3]
            for a, b_, c_, d_, n in quads:
                nn = np.tile(np.array(n, float) @ model[:3, :3].T, (4, 1))
                self._tris(cam, pos[[a, b_, c_, d_]], nn, np.zeros((4, 2)), np.array([[0, 1, 2], [0, 2, 3]]),
                           {"image": None, "tint": (*colour, 255), "double": True, "mode": 0}, None, alpha)

    def _tris(self, cam, pos, nrm, uv, ix, mat, flat, alpha):
        sp = _project(cam, pos, self.w, self.h)
        shade = np.minimum(1.0, (np.maximum(0, nrm @ _L0) + np.maximum(0, nrm @ _L1)) * 0.6 + 0.4)
        img = None if flat is not None else mat["image"]
        tint = np.array(flat if flat is not None else mat["tint"][:3], float) / 255.0
        a_, b_, c_ = sp[ix[:, 0]], sp[ix[:, 1]], sp[ix[:, 2]]
        area = (b_[:, 0] - a_[:, 0]) * (c_[:, 1] - a_[:, 1]) - (b_[:, 1] - a_[:, 1]) * (c_[:, 0] - a_[:, 0])
        near = 0.02 if cam["kind"] == "persp" else -np.inf
        for t in range(len(ix)):
            ar = area[t]
            if abs(ar) < 1e-9 or (not mat["double"] and ar > 0):       # y is down on the picture: a front face is clockwise
                continue
            p0, p1, p2 = a_[t], b_[t], c_[t]
            if min(p0[2], p1[2], p2[2]) <= near:
                continue
            x0, x1 = max(int(np.floor(min(p0[0], p1[0], p2[0]))), 0), min(int(np.ceil(max(p0[0], p1[0], p2[0]))), self.w - 1)
            y0, y1 = max(int(np.floor(min(p0[1], p1[1], p2[1]))), 0), min(int(np.ceil(max(p0[1], p1[1], p2[1]))), self.h - 1)
            if x0 > x1 or y0 > y1:
                continue
            xs, ys = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
            w0 = ((p1[0] - xs) * (p2[1] - ys) - (p1[1] - ys) * (p2[0] - xs)) / ar
            w1 = ((p2[0] - xs) * (p0[1] - ys) - (p2[1] - ys) * (p0[0] - xs)) / ar
            w2 = 1 - w0 - w1
            inside = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
            if not inside.any():
                continue
            i0, i1, i2 = ix[t]
            if cam["kind"] == "persp":                                # perspective-correct weights
                q0, q1, q2 = w0 / p0[2], w1 / p1[2], w2 / p2[2]
                qs = q0 + q1 + q2
                w0, w1, w2 = q0 / qs, q1 / qs, q2 / qs
            depth = w0 * p0[2] + w1 * p1[2] + w2 * p2[2]
            zb = self.z[y0:y1 + 1, x0:x1 + 1]
            vis = inside & (depth < zb)
            if not vis.any():
                continue
            sh = (w0 * shade[i0] + w1 * shade[i1] + w2 * shade[i2])[..., None]
            if img is not None:
                u = w0 * uv[i0, 0] + w1 * uv[i1, 0] + w2 * uv[i2, 0]
                v = w0 * uv[i0, 1] + w1 * uv[i1, 1] + w2 * uv[i2, 1]
                th, tw = img.shape[:2]
                px = img[np.floor((v % 1.0) * th).astype(int) % th, np.floor((u % 1.0) * tw).astype(int) % tw]
                col, a = px[..., :3] * tint, px[..., 3]
                if mat["mode"] == 0:
                    vis &= a >= 0.1
                    a = np.ones_like(a)
            else:
                col, a = np.broadcast_to(tint, sh.shape[:2] + (3,)), np.ones(sh.shape[:2])
            a = (a * alpha)[..., None]
            dst = self.rgb[y0:y1 + 1, x0:x1 + 1]
            dst[vis] = (dst * (1 - a) + col * sh * a)[vis]
            if alpha >= 1 and mat["mode"] == 0:
                zb[vis] = depth[vis]

    def image(self):
        return Image.fromarray((np.clip(self.rgb, 0, 1) * 255).astype(np.uint8))


def tile(images, labels, cols, title=None):
    w, h = images[0].size
    rows = (len(images) + cols - 1) // cols
    top = 26 if title else 0
    sheet = Image.new("RGB", (cols * w, rows * (h + 20) + top), (20, 22, 26))
    d = ImageDraw.Draw(sheet)
    if title:
        d.text((6, 6), title, fill=(255, 255, 255))
    for i, (im, lab) in enumerate(zip(images, labels)):
        x, y = (i % cols) * w, (i // cols) * (h + 20) + top
        sheet.paste(im, (x, y + 20))
        d.text((x + 6, y + 4), lab, fill=(230, 230, 120))
    return sheet


def sheet(mesh_path, out, title=None, size=420):
    """front, back, both sides, top and a three-quarter view from behind, at one scale, the mesh's own axes named"""
    mesh = Mesh(mesh_path)
    c = (mesh.min + mesh.max) / 2
    half = float(np.max(mesh.max - mesh.min)) * 0.56
    views = [("FRONT  (from -z: what the enemy sees)", ortho((0, 0, 1), (0, 1, 0), c, half)),
             ("BACK  (from +z: the owner's side; +x is on the right)", ortho((0, 0, -1), (0, 1, 0), c, half)),
             ("LEFT SIDE  (from -x; the back, +z, is on the left)", ortho((1, 0, 0), (0, 1, 0), c, half)),
             ("RIGHT SIDE  (from +x; the back, +z, is on the right)", ortho((-1, 0, 0), (0, 1, 0), c, half)),
             ("TOP  (from +y; the back, +z, is at the bottom)", ortho((0, -1, 0), (0, 0, -1), c, half)),
             ("3/4 from behind, right, above", ortho((-0.55, -0.45, -0.7), (0, 1, 0), c, half))]
    ims = []
    for lab, cam in views:
        cv = Canvas(size, size)
        cv.draw(mesh, cam)
        ims.append(cv.image())
    t = f"{title or mesh.path.stem}: {mesh.triangles()} triangles, {(mesh.max - mesh.min).round(3).tolist()} blocks (x y z), parts {[p['name'] for p in mesh.parts]}"
    tile(ims, [v[0] for v in views], 3, t).save(out)
    print(f"   preview {out}")


if __name__ == "__main__":
    sheet(sys.argv[1], sys.argv[2])
