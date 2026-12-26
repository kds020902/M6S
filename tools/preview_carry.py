"""Hostage in the carried pose on a stand-in carrier (the hostage model standing), side and back views."""
import os
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "preview.py"), encoding="utf-8").read()
src = src.replace('"assets", "tagilla")', '"assets", "m6s")')
src = src.replace('"tagilla.geo.json"', '"hostage.geo.json"').replace('"tagilla.png"', '"hostage.png"').replace('"tagilla.animation.json"', '"hostage.animation.json"')
src = src.replace('f"animation.tagilla.{name}"', 'f"animation.hostage.{name}"')
src = src.split("shots = [")[0]
src = src.replace("__file__", repr(os.path.join(os.path.dirname(os.path.abspath(__file__)), "preview.py")))
exec(compile(src, "preview_base", "exec"))


def polys_of(pose, yaw, lift, scale, size):
    out = []
    for b in geo["bones"]:
        for cube in b.get("cubes", []):
            for f, corners in faces_of(cube).items():
                uv = cube["uv"][f]
                (u, v), (uw, vh) = uv["uv"], uv["uv_size"]
                if uw < 0:
                    u, uw = u + uw, -uw
                if vh < 0:
                    v, vh = v + vh, -vh
                pts = [rot(tuple(a + d for a, d in zip(transform(c, b["name"], pose), (0, lift, 0))), (0, yaw, 0)) for c in corners]
                n = max(1, int(round(uw))), max(1, int(round(vh)))
                for j in range(n[1]):
                    for i in range(n[0]):
                        col = tex.getpixel((min(tex.width - 1, int(u + i)), min(tex.height - 1, int(v + j))))
                        if col[3] == 0:
                            continue
                        def at(a, bb):
                            top = [pts[0][k] + (pts[1][k] - pts[0][k]) * a for k in range(3)]
                            bot = [pts[3][k] + (pts[2][k] - pts[3][k]) * a for k in range(3)]
                            return [top[k] + (bot[k] - top[k]) * bb for k in range(3)]
                        q = [at(i / n[0], j / n[1]), at((i + 1) / n[0], j / n[1]), at((i + 1) / n[0], (j + 1) / n[1]), at(i / n[0], (j + 1) / n[1])]
                        depth = sum(p[2] for p in q) / 4
                        out.append((depth, [(size[0] / 2 + p[0] * scale, size[1] - 20 - p[1] * scale) for p in q], col))
    return out


W, H = 420, 560
sheet = Image.new("RGBA", (W * 3, H), (30, 30, 30, 255))
for k, yaw in enumerate((-90, 180, -40)):
    im = Image.new("RGBA", (W, H), (40, 44, 52, 255))
    d = ImageDraw.Draw(im)
    polys = polys_of(sample("stand", 0), yaw, 0, 8, (W, H)) + polys_of(sample("carried", 0), yaw, 21.6, 8, (W, H))
    for depth, pts, col in sorted(polys, key=lambda t: -t[0]):
        d.polygon(pts, fill=col)
    sheet.paste(im, (k * W, 0))
sheet.save(os.path.join(os.path.dirname(os.path.abspath(__file__)), "carry_preview.png"))
print("ok")
