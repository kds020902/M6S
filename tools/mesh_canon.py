"""The canonical hash of an .m6mesh's finished look (2026-11-16): every triangle as drawn (its three corners' position,
normal and uv as the file's float32 bytes, its material's texture, mode, sides and tint), sorted, hashed. Parts, their
order, pivots, axes and the order of triangles do not enter it: splitting a mesh into moving parts (the deployable
shield's plates) leaves it the same; moving, adding, dropping or changing a single corner, uv or material does not.

    py -3.13 tools/mesh_canon.py FILE.m6mesh        prints the hash and the triangle count
"""
import hashlib
import struct
import sys


def canon(data: bytes):
    o = 4

    def take(fmt):
        nonlocal o
        v = struct.unpack_from("<" + fmt, data, o)
        o += struct.calcsize("<" + fmt)
        return v

    def s():
        nonlocal o
        n, = take("H")
        v = data[o:o + n]
        o += n
        return v

    if data[:4] != b"M6MS":
        raise ValueError("not an m6mesh")
    take("H")
    mats = []
    for _ in range(take("H")[0]):
        tex = s()
        mats.append(tex + bytes(take("BB4B")))
    tris = []
    for _ in range(take("H")[0]):
        s()
        take("h3f3f")
        for _ in range(take("H")[0]):
            mi, nv, ni = take("HII")
            verts = data[o:o + nv * 32]
            o += nv * 32
            idx = struct.unpack_from(f"<{ni}I", data, o)
            o += ni * 4
            for t in range(0, ni, 3):
                tris.append(mats[mi] + b"|" + b"".join(verts[idx[t + k] * 32:(idx[t + k] + 1) * 32] for k in range(3)))
    tris.sort()
    h = hashlib.sha256()
    for t in tris:
        h.update(t)
    return h.hexdigest(), len(tris)


if __name__ == "__main__":
    for f in sys.argv[1:]:
        print(f, *canon(open(f, "rb").read()))
