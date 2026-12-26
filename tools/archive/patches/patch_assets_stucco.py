"""One-off: tan stucco outer walls (R6 House 2026's warm sandy facades): the stucco_tan texture and two more two-faced
outer wall blocks, outer_stucco_cream (ground floor) and outer_stucco_white (upper floor)."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''OUTER = {"outer_brick_cream": ("brick_wall", "drywall_cream"), "outer_siding_white": ("siding_white", "drywall_white")}
for oid, (outside, inside) in OUTER.items():
    tex = {"o": f"{NS}:block/{outside}_0", "i": f"{NS}:block/{inside}_0", "particle": f"{NS}:block/{outside}_0"}''',
    '''def tex_stucco(seed):
    """Tan stucco, calm enough for whole facades: a warm sandy beige with soft plaster mottling (value noise on 4 and
    8 px lattices that wrap at 16 px, so it tiles without a seam) and a few darker specks; no lines."""
    rnd = random.Random(seed)
    base = (214, 178, 136)

    def lattice(n):
        g = [[rnd.uniform(-1, 1) for _ in range(n)] for _ in range(n)]

        def at(x, y):
            fx, fy = x * n / 16, y * n / 16
            x0, y0 = int(fx) % n, int(fy) % n
            x1, y1 = (x0 + 1) % n, (y0 + 1) % n
            tx, ty = fx - int(fx), fy - int(fy)
            tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
            a = g[y0][x0] + (g[y0][x1] - g[y0][x0]) * tx
            b = g[y1][x0] + (g[y1][x1] - g[y1][x0]) * tx
            return a + (b - a) * ty
        return at
    low, mid = lattice(4), lattice(8)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v = 5.0 * low(x, y) + 2.5 * mid(x, y) + rnd.uniform(-1.5, 1.5)
            warm = 1.5 * low((x + 8) % 16, (y + 5) % 16)       # a touch more peach here and there
            im.putpixel((x, y), clamp((base[0] + v + warm, base[1] + v, base[2] + v - warm)) + (255,))
    for _ in range(4):
        x, y = rnd.randrange(16), rnd.randrange(16)
        c = im.getpixel((x, y))
        im.putpixel((x, y), clamp((c[0] - 16, c[1] - 17, c[2] - 15)) + (255,))
    return im


tex_stucco(73).save(os.path.join(A, "textures", "block", "stucco_tan.png"))
OUTER = {"outer_brick_cream": ("brick_wall_0", "drywall_cream_0"), "outer_siding_white": ("siding_white_0", "drywall_white_0"),
         "outer_stucco_cream": ("stucco_tan", "drywall_cream_0"), "outer_stucco_white": ("stucco_tan", "drywall_white_0")}
for oid, (outside, inside) in OUTER.items():
    tex = {"o": f"{NS}:block/{outside}", "i": f"{NS}:block/{inside}", "particle": f"{NS}:block/{outside}"}''')
rep('''    save_json(f"models/item/{oid}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{outside}_0"}})''',
    '''    save_json(f"models/item/{oid}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{outside}"}})''')
rep('''    "outer_siding_white": ("Outer wall (white siding outside, white drywall inside)", "외벽 (바깥 흰 사이딩·안쪽 흰 석고)"),''',
    '''    "outer_siding_white": ("Outer wall (white siding outside, white drywall inside)", "외벽 (바깥 흰 사이딩·안쪽 흰 석고)"),
    "outer_stucco_cream": ("Outer wall (tan stucco outside, cream drywall inside)", "외벽 (바깥 황토 회벽·안쪽 크림 석고)"),
    "outer_stucco_white": ("Outer wall (tan stucco outside, white drywall inside)", "외벽 (바깥 황토 회벽·안쪽 흰 석고)"),''')
open(p, "w", encoding="utf-8").write(s)

J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/siege/Siege.java"
s = open(J, encoding="utf-8").read()
rep('''    /** outer walls in one block: brick or siding outside, drywall inside (OuterWallBlock) */
    public static final String[] OUTER = {"outer_brick_cream", "outer_siding_white"};''',
    '''    /** outer walls in one block: brick, siding or tan stucco outside, drywall inside (OuterWallBlock) */
    public static final String[] OUTER = {"outer_brick_cream", "outer_siding_white", "outer_stucco_cream", "outer_stucco_white"};''')
rep('''            boolean brick = id.contains("brick");
            OUTER_WALLS.put(id,''', '''            boolean brick = id.contains("brick") || id.contains("stucco");   // masonry: stone sound and hardness
            OUTER_WALLS.put(id,''')
open(J, "w", encoding="utf-8").write(s)
print("stucco patched")
