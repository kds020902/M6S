"""One-off: the unbreakable outer-wall look-alikes in the M6S asset generator, and the barricade-as-one-unit texts."""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
p = os.path.join(HERE, "make_siege_assets.py")
s = open(p, encoding="utf-8").read()


def rep(old, new, count=1):
    global s
    n = s.count(old)
    assert n == count, (n, old[:100])
    s = s.replace(old, new)


rep('''# ---------------------------------------------------------------- R6 reinforced wall''',
    '''# ---------------------------------------------------------------- outer walls: the same look, never break
SOLID = {"siding_white_solid": "siding_white", "siding_blue_solid": "siding_blue", "brick_wall_solid": "brick_wall"}
for sid, base in SOLID.items():
    save_json(f"models/block/{sid}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{base}_0"}})
    save_json(f"blockstates/{sid}.json", {"variants": {"": {"model": f"{NS}:block/{sid}"}}})
    save_json(f"models/item/{sid}.json", {"parent": f"{NS}:block/{sid}"})

# ---------------------------------------------------------------- R6 reinforced wall''')
rep('''    "deploy_shield": ("Deployable shield", "설치형 방패"),
}''', '''    "deploy_shield": ("Deployable shield", "설치형 방패"),
    "siding_white_solid": ("Wooden siding (white, outer wall)", "나무 외벽 (흰색·안 부서짐)"),
    "siding_blue_solid": ("Wooden siding (blue, outer wall)", "나무 외벽 (파랑·안 부서짐)"),
    "brick_wall_solid": ("Brick wall (outer wall)", "벽돌 외벽 (안 부서짐)"),
}''')
rep('''    "message.m6s.gadget.occupied":''',
    '''    "message.m6s.gadget.outer_wall": ("Outer walls can't be breached · go for an inner wall or a floor",
                                      "외벽은 뚫을 수 없어요 · 안쪽 벽이나 바닥을 노리세요"),
    "message.m6s.gadget.occupied":''')
open(p, "w", encoding="utf-8").write(s)
print("solid patched")
