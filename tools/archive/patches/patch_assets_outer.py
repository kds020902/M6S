"""One-off: two-faced outer walls (brick or siding outside, drywall inside): multipart models, item models, names."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''# ---------------------------------------------------------------- R6 reinforced wall''',
    '''# ---------------------------------------------------------------- outer walls in one block: outside / inside faces
# north/east/south/west=true: that face is the outside. Multipart: one single-face model per side and look, plus the
# top and bottom (always the outside). The item shows the outside all round.
OUTER = {"outer_brick_cream": ("brick_wall", "drywall_cream"), "outer_siding_white": ("siding_white", "drywall_white")}
for oid, (outside, inside) in OUTER.items():
    tex = {"o": f"{NS}:block/{outside}_0", "i": f"{NS}:block/{inside}_0", "particle": f"{NS}:block/{outside}_0"}
    parts = [{"apply": {"model": f"{NS}:block/{oid}_ends"}}]
    save_json(f"models/block/{oid}_ends.json", {"parent": "minecraft:block/block", "textures": tex, "elements": [
        {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {f: {"texture": "#o", "cullface": f} for f in ("up", "down")}}]})
    for side in ("north", "east", "south", "west"):
        for look, key in (("out", "#o"), ("in", "#i")):
            save_json(f"models/block/{oid}_{side}_{look}.json", {"parent": "minecraft:block/block", "textures": tex, "elements": [
                {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {side: {"texture": key, "cullface": side}}}]})
            parts.append({"when": {side: "true" if look == "out" else "false"}, "apply": {"model": f"{NS}:block/{oid}_{side}_{look}"}})
    save_json(f"blockstates/{oid}.json", {"multipart": parts})
    save_json(f"models/item/{oid}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{outside}_0"}})

# ---------------------------------------------------------------- R6 reinforced wall''')
rep('''    "drywall_white_solid": ("Drywall (white, unbreakable)", "석고벽 (흰색·안 부서짐)"),''',
    '''    "drywall_white_solid": ("Drywall (white, unbreakable)", "석고벽 (흰색·안 부서짐)"),
    "outer_brick_cream": ("Outer wall (brick outside, cream drywall inside)", "외벽 (바깥 벽돌·안쪽 크림 석고)"),
    "outer_siding_white": ("Outer wall (white siding outside, white drywall inside)", "외벽 (바깥 흰 사이딩·안쪽 흰 석고)"),''')
open(p, "w", encoding="utf-8").write(s)
print("outer walls patched")
