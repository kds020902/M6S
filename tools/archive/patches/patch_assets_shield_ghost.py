"""One-off: the deployable shield's deploy ghost pieces (the plate without its legs, one leg) and its texts."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''save_json("models/block/deploy_shield_upper.json", {"parent": "minecraft:block/block", "textures": tex_s, "elements": [''',
    '''# the deploy ghost (ShieldClient): the plate without its legs, and one leg (unfolding at the hinge, z 9.5, y 2)
save_json("models/block/deploy_shield_ghost_plate.json", {"parent": "minecraft:block/block", "textures": tex_s, "elements": [
    steel_box([-2, 0, 6.5], [18, 16, 9.5], 0, 16)]})
save_json("models/block/deploy_shield_ghost_leg.json", {"parent": "minecraft:block/block", "textures": tex_s, "elements": [leg(1), leg(13)]})
save_json("models/block/deploy_shield_upper.json", {"parent": "minecraft:block/block", "textures": tex_s, "elements": [''')
rep('''    "message.m6s.shield.not_yours": ("You can't pick up the other team's shield", "다른 팀 방패는 주울 수 없어요"),''',
    '''    "message.m6s.shield.not_yours": ("You can't pick up the other team's shield", "다른 팀 방패는 주울 수 없어요"),
    "message.m6s.shield.picking": ("Picking up the shield", "방패 줍는 중"),
    "message.m6s.shield.pick_cancelled": ("Shield pick-up cancelled", "방패 줍기 취소"),
    "message.m6s.gadget.shield_cancelled": ("Shield not put down", "방패 설치 취소"),''')
open(p, "w", encoding="utf-8").write(s)
print("shield ghost assets")
