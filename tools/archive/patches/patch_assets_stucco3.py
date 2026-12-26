"""One-off: stucco looks that join seamlessly in any mix: one wrapping base pattern shared by all, plus a different
mottle per look that fades out toward the block's edges (the edges are the shared base); 4 looks, no turning."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()
a = s.index("def tex_stucco(seed):")
b = s.index("OUTER = {")
NEW = '''def tex_stucco(look):
    """Tan stucco, calm enough for whole facades: a warm sandy beige. A base mottle (value noise on 4 and 8 px lattices
    that wrap at 16 px) shared by every look, so blocks join without a seam in any mix; each look adds its own mottle
    and 3 soft darker specks inside, fading out to nothing at the block's edges, so a wall doesn't repeat."""
    base = (214, 178, 136)

    def lattice(n, rnd):
        g = [[rnd.uniform(-1, 1) for _ in range(n)] for _ in range(n)]

        def at(x, y):
            fx, fy = x * n / 16, y * n / 16
            x0, y0 = int(fx) % n, int(fy) % n
            x1, y1 = (x0 + 1) % n, (y0 + 1) % n
            tx, ty = fx - int(fx), fy - int(fy)
            tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
            u = g[y0][x0] + (g[y0][x1] - g[y0][x0]) * tx
            v = g[y1][x0] + (g[y1][x1] - g[y1][x0]) * tx
            return u + (v - u) * ty
        return at
    shared = random.Random(73)
    low, mid, tint = lattice(4, shared), lattice(8, shared), lattice(4, shared)
    own = random.Random(500 + look)
    olow, omid = lattice(4, own), lattice(8, own)
    fine = random.Random(900 + look)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            fade = math.sin(math.pi * (x + 0.5) / 16) * math.sin(math.pi * (y + 0.5) / 16)
            v = 3.5 * low(x, y) + 1.8 * mid(x, y) + fade * (4.0 * olow(x, y) + 2.0 * omid(x, y)) + fine.uniform(-1.2, 1.2)
            warm = 1.5 * tint(x, y)                       # a touch more peach here and there
            im.putpixel((x, y), clamp((base[0] + v + warm, base[1] + v, base[2] + v - warm)) + (255,))
    specks = []
    while len(specks) < 3:
        x, y = own.randrange(3, 13), own.randrange(3, 13)
        if all(abs(x - c) + abs(y - d) >= 6 for c, d in specks):
            specks.append((x, y))
    for x, y in specks:
        c = im.getpixel((x, y))
        im.putpixel((x, y), clamp((c[0] - 9, c[1] - 10, c[2] - 9)) + (255,))
    return im


STUCCO_LOOKS = []
for k in range(4):
    name = "stucco_tan" if k == 0 else f"stucco_tan_{k}"
    tex_stucco(k).save(os.path.join(A, "textures", "block", f"{name}.png"))
    STUCCO_LOOKS.append((name, 0))
if os.path.exists(os.path.join(A, "textures", "block", "stucco_tan_b.png")):
    os.remove(os.path.join(A, "textures", "block", "stucco_tan_b.png"))
'''
s = s[:a] + NEW + s[b:]
open(p, "w", encoding="utf-8").write(s)
print("stucco v3")
