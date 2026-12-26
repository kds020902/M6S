"""One-off: turn the copied tagilla siege asset generator into M6S's (namespace m6s, R6 barricade panel, two-block
shield, no barbed wire, sounds.json, the new barricade messages)."""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
p = os.path.join(HERE, "make_siege_assets.py")
s = open(p, encoding="utf-8").read()


def rep(old, new, count=1):
    global s
    n = s.count(old)
    assert n == count, (n, old[:100])
    s = s.replace(old, new)


rep('''"""Generate the hostage mode's assets: breakable block textures (4 crack stages each), blockstates and models,
steel and shield, gadget item icons, the hostage's GeckoLib model / texture / animations, lang entries and the
tacz:bullet_ignore tag (wood and barricades let bullets through). Writes into src/main/resources/.''',
    '''"""Generate M6S's assets: breakable block textures (4 crack stages each), blockstates and models, the R6 barricade
panel, steel and the two-block shield, gadget item icons, the hostage's GeckoLib model / texture / animations,
lang entries, sounds.json and the tacz:bullet_ignore tag (wood and barricades let bullets through).
Writes into src/main/resources/.''')
rep('A = os.path.join(RES, "assets", "tagilla")', 'NS = "m6s"\nA = os.path.join(RES, "assets", NS)')

# ---- barricade: R6 boards instead of a cube
rep('''def tex_barricade(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    base = (132, 98, 58)
    for y0, y1, tone in ((1, 4, 1.0), (6, 9, 0.9), (11, 14, 1.06)):
        for y in range(y0, y1 + 1):
            for x in range(16):
                c = tuple(v * tone for v in base)
                if y in (y0, y1):
                    c = mix(c, (0, 0, 0), 0.28)
                im.putpixel((x, y), noisy(c, 6, rnd))
        for x in (2, 13):
            im.putpixel((x, (y0 + y1) // 2), (70, 70, 74, 255))
    return im''',
    '''# R6 barricade boards: (texture rows top..bottom, tone, nail columns); the model's boards sit on these rows
BOARD_ROWS = [((1, 3), 1.04, (1, 13)), ((5, 7), 0.86, (2, 14)), ((9, 11), 1.0, (1, 12)), ((13, 15), 0.92, (3, 14))]


def tex_barricade(seed):
    """Rough pine boards with grain, dark edges and nail heads; the gaps between boards are left out by the model."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    base = (176, 138, 88)
    for (y0, y1), tone, nails in BOARD_ROWS:
        knot = rnd.randint(3, 12)
        for y in range(y0, y1 + 1):
            for x in range(16):
                c = tuple(v * tone for v in base)
                if (x + y * 3 + rnd.randint(0, 1)) % 7 == 0:
                    c = mix(c, (0, 0, 0), 0.14)           # grain
                if y in (y0, y1):
                    c = mix(c, (0, 0, 0), 0.22)
                if abs(x - knot) <= 1 and y == (y0 + y1) // 2:
                    c = mix(c, (60, 36, 18), 0.55)
                im.putpixel((x, y), noisy(c, 5, rnd))
        for x in nails:
            im.putpixel((x, (y0 + y1) // 2), (64, 64, 70, 255))
            im.putpixel((x, (y0 + y1) // 2 - 1), (150, 150, 158, 255))
    for y in (0, 4, 8, 12):        # gap rows, never shown on the boards
        for x in range(16):
            im.putpixel((x, y), (110, 82, 50, 255))
    return im''')
rep('''        model = {"parent": "minecraft:block/cube_all", "textures": {"all": f"tagilla:block/{bid}_{k}"}}
        if kind == "barricade":
            model["render_type"] = "minecraft:cutout"
        save_json(f"models/block/{bid}_{k}.json", model)
        variants[f"crack={k}"] = {"model": f"tagilla:block/{bid}_{k}"}
        sheet.append(t)
    save_json(f"blockstates/{bid}.json", {"variants": variants})
    save_json(f"models/item/{bid}.json", {"parent": f"tagilla:block/{bid}_0"})''',
    '''        if kind == "barricade":
            save_json(f"models/block/{bid}_{k}.json", barricade_model(f"{NS}:block/{bid}_{k}"))
            for axis, rot in (("x", 0), ("z", 90)):
                variants[f"axis={axis},crack={k}"] = {"model": f"{NS}:block/{bid}_{k}", **({"y": rot} if rot else {})}
        else:
            save_json(f"models/block/{bid}_{k}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{bid}_{k}"}})
            variants[f"crack={k}"] = {"model": f"{NS}:block/{bid}_{k}"}
        sheet.append(t)
    save_json(f"blockstates/{bid}.json", {"variants": variants})
    save_json(f"models/item/{bid}.json", {"parent": f"{NS}:block/{bid}_0"})''')
rep('''sheet = []
for i, (bid, make) in enumerate(BASES.items()):''',
    '''def barricade_model(tex):
    """R6 barricade cell, boards running along x across the middle of the cell (z 6..11), two diagonal braces."""
    els = []
    # (x from, x to, texture rows, z from, z to): boards alternate a little front and back, uneven ends
    for (x0, x1), ((r0, r1), _t, _n), (z0, z1) in zip(((0, 16), (0, 15), (1, 16), (0, 16)), BOARD_ROWS,
                                                       ((7, 9), (8, 10), (7, 9), (8, 10))):
        y0, y1 = 16 - (r1 + 1), 16 - r0
        faces = {f: {"texture": "#b"} for f in ("north", "south", "up", "down", "east", "west")}
        els.append({"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": faces})
    for (z0, z1), ang in (((9.5, 11), 22.5), ((5, 6.5), -22.5)):
        uv = {"north": [0, 5, 16, 8], "south": [0, 5, 16, 8], "up": [0, 5, 16, 6], "down": [0, 7, 16, 8],
              "east": [0, 5, 2, 8], "west": [14, 5, 16, 8]}
        els.append({"from": [-2.5, 6.5, z0], "to": [18.5, 9.5, z1], "rotation": {"origin": [8, 8, (z0 + z1) / 2], "axis": "z", "angle": ang},
                    "faces": {f: {"texture": "#b", "uv": uv[f]} for f in uv}})
    return {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "textures": {"b": tex, "particle": tex},
            "elements": els}


sheet = []
for i, (bid, make) in enumerate(BASES.items()):''')

# ---- namespace everywhere else
rep('''save_json("models/block/reinforced_wall.json", {"parent": "minecraft:block/cube_all", "textures": {"all": "tagilla:block/reinforced_wall"}})
save_json("blockstates/reinforced_wall.json", {"variants": {"": {"model": "tagilla:block/reinforced_wall"}}})
save_json("models/item/reinforced_wall.json", {"parent": "tagilla:block/reinforced_wall"})''',
    '''save_json("models/block/reinforced_wall.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/reinforced_wall"}})
save_json("blockstates/reinforced_wall.json", {"variants": {"": {"model": f"{NS}:block/reinforced_wall"}}})
save_json("models/item/reinforced_wall.json", {"parent": f"{NS}:block/reinforced_wall"})''')

# ---- the shield: two blocks, 20 px wide, 27 px high, slit at crouching eye height
start = s.index("# deployable shield: steel plate across the cell")
end = s.index("# ---------------------------------------------------------------- gadget icons")
s = s[:start] + '''# deployable shield: a steel plate 20 px wide and 27 px high in two blocks (facing north = plate along x), the
# viewing slit at 19-22.5 px between two posts, legs at the back
shield_tex = tex_steel(17)
d = ImageDraw.Draw(shield_tex)
for x in range(16):
    for y in (12, 13):
        if (x + y) // 2 % 2 == 0:
            shield_tex.putpixel((x, y), (210, 176, 40, 255))
shield_tex.save(os.path.join(A, "textures", "block", "deploy_shield.png"))


def steel_box(f, t, v0, v1):
    """A box of the shield; the front and back show texture rows v0..v1 across the full width (the plate is wider
    than the cell, so every face gets an explicit uv)."""
    w = t[2] - f[2]
    return {"from": f, "to": t, "faces": {
        "north": {"texture": "#s", "uv": [0, v0, 16, v1]}, "south": {"texture": "#s", "uv": [16, v0, 0, v1]},
        "east": {"texture": "#s", "uv": [0, v0, w, v1]}, "west": {"texture": "#s", "uv": [0, v0, w, v1]},
        "up": {"texture": "#s", "uv": [0, 0, 16, w]}, "down": {"texture": "#s", "uv": [0, 0, 16, w]}}}


tex_s = {"s": f"{NS}:block/deploy_shield", "particle": f"{NS}:block/deploy_shield"}
leg = lambda x0: {"from": [x0, 0, 9.5], "to": [x0 + 2, 2, 14], "faces": {f: {"texture": "#s"} for f in ("north", "south", "east", "west", "up", "down")}}
save_json("models/block/deploy_shield_lower.json", {"parent": "minecraft:block/block", "textures": tex_s, "elements": [
    steel_box([-2, 0, 6.5], [18, 16, 9.5], 0, 16), leg(1), leg(13)]})
save_json("models/block/deploy_shield_upper.json", {"parent": "minecraft:block/block", "textures": tex_s, "elements": [
    steel_box([-2, 0, 6.5], [18, 3, 9.5], 13, 16), steel_box([-2, 3, 6.5], [5, 6.5, 9.5], 9.5, 13),
    steel_box([11, 3, 6.5], [18, 6.5, 9.5], 9.5, 13), steel_box([-2, 6.5, 6.5], [18, 11, 9.5], 10, 14.5)]})
save_json("blockstates/deploy_shield.json", {"variants": {f"facing={f},half={h}": {"model": f"{NS}:block/deploy_shield_{h}", "y": r}
                                                          for f, r in (("north", 0), ("east", 90), ("south", 180), ("west", 270))
                                                          for h in ("lower", "upper")}})


''' + s[end:]
rep('''    save_json(f"models/item/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"tagilla:item/{name}"}})''',
    '''    save_json(f"models/item/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{name}"}})''')

# ---- no barbed wire
rep('''def draw_wire(d, im):
    d.ellipse([2, 3, 13, 12], outline=(150, 150, 156, 255))
    d.ellipse([4, 5, 11, 10], outline=(110, 110, 116, 255))
    for x, y in ((2, 7), (13, 7), (7, 3), (7, 12), (4, 4), (11, 11)):
        d.point((x, y), fill=(200, 200, 206, 255))


''', "")
rep('''("barricade_kit", draw_barricade), ("wire_kit", draw_wire),''', '''("barricade_kit", draw_barricade),''')
rep('''    icon(n, f)
save_json("models/item/hostage_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})''',
    '''    icon(n, f)
save_json("models/item/hostage_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})

# the barricade kit in hand: a strapped bundle of boards (3D); its flat icon stays for the inventory and the ground
board = {f: {"texture": "#b"} for f in ("north", "south", "east", "west", "up", "down")}
strap = {f: {"texture": "#s"} for f in ("north", "south", "east", "west", "up", "down")}
save_json("models/item/barricade_kit_held.json", {"parent": "minecraft:block/block", "textures": {
    "b": f"{NS}:block/barricade_0", "s": f"{NS}:block/deploy_shield", "particle": f"{NS}:block/barricade_0"}, "elements": [
    {"from": [1, 1, 6], "to": [15, 15, 8], "faces": board}, {"from": [0.5, 1.5, 8], "to": [15.5, 14.5, 10], "faces": board},
    {"from": [1, 1, 10], "to": [15, 15, 12], "faces": board},
    {"from": [3, 0.5, 5.5], "to": [5, 15.5, 12.5], "faces": strap}, {"from": [11, 0.5, 5.5], "to": [13, 15.5, 12.5], "faces": strap}],
    "display": {"firstperson_righthand": {"rotation": [0, 90, -8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "firstperson_lefthand": {"rotation": [0, 90, 8], "translation": [1, 3, 1], "scale": [0.7, 0.7, 0.7]},
                "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]},
                "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 2, 2], "scale": [0.55, 0.55, 0.55]},
                "head": {"rotation": [0, 0, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]}}})
save_json("models/item/barricade_kit.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/barricade_kit_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/barricade_kit"}}
                                                              for p in ("gui", "ground", "fixed")}})''')

# ---- lang: m6s keys, new barricade texts, no wire; sounds.json; tag
rep('''    "barricade_kit": ("Barricade", "바리케이드"), "wire_kit": ("Barbed wire", "철조망"), "shield_kit": ("Deployable shield", "설치형 방패"),''',
    '''    "barricade_kit": ("Barricade", "바리케이드"), "shield_kit": ("Deployable shield", "설치형 방패"),''')
start = s.index("MSG = {")
end = s.index("for lang, idx in ((\"en_us\", 0), (\"ko_kr\", 1)):")
s = s[:start] + '''MSG = {
    "message.m6s.hostage.attackers_only": ("Only the attacking team can move the hostage", "인질은 공격팀만 옮길 수 있어요"),
    "message.m6s.hostage.carried": ("Carrying the hostage · hold sneak 1.5 s to put it down · pistols only",
                                    "인질을 업었어요 · 웅크리기 1.5초 = 내려놓기 · 권총만 사용 가능"),
    "message.m6s.hostage.pistol_only": ("Only pistols while carrying the hostage", "인질을 업은 동안에는 권총만 쏠 수 있어요"),
    "message.m6s.gadget.steel": ("Reinforced walls need a hard breach charge", "강화벽은 하드 브리처로만 뚫을 수 있어요"),
    "message.m6s.gadget.not_breakable": ("This block can't be breached: use wood (wallpaper, siding, floorboards) or a concrete/brick wall",
                                         "이 블록은 못 뚫어요 · 나무(벽지·사이딩·마루)나 콘크리트·벽돌 벽에 붙이세요"),
    "message.m6s.gadget.occupied": ("There is already a charge here", "여기에는 이미 폭약이 붙어 있어요"),
    "message.m6s.gadget.not_wood": ("Reinforcements go on wooden walls and floors", "보강판은 나무 벽이나 바닥에만 댈 수 있어요"),
    "message.m6s.gadget.floor_only": ("Place it on top of a floor with room above", "바닥 윗면에 놓으세요 (위가 비어 있어야 해요)"),
    "message.m6s.gadget.barricade_hint": ("Crouch (Shift) in front of a door or window to put it up", "문이나 창문 앞에서 웅크리면(Shift) 설치돼요"),
    "message.m6s.barricade.no_opening": ("Barricade: crouch right in front of a door or window", "바리케이드: 문이나 창문 바로 앞에서 웅크리세요"),
    "message.m6s.barricade.deploying": ("Putting up the barricade", "바리케이드 설치 중"),
    "message.m6s.barricade.cancelled": ("Barricade cancelled", "바리케이드 설치 취소"),
    "message.m6s.barricade.done": ("Barricade up", "바리케이드 설치 완료"),
    "subtitles.m6s.barricade_hit": ("Barricade struck", "바리케이드가 맞음"),
    "subtitles.m6s.barricade_break": ("Barricade breaks", "바리케이드가 부서짐"),
    "subtitles.m6s.hard_breach": ("Hard breach burns", "하드 브리처가 타오름"),
}
''' + s[end:]
rep('''    for k, v in NAMES.items():
        data[f"block.tagilla.{k}"] = v[idx]
    for k, v in ITEMS.items():
        data[f"item.tagilla.{k}"] = v[idx]''',
    '''    for k, v in NAMES.items():
        data[f"block.{NS}.{k}"] = v[idx]
    for k, v in ITEMS.items():
        data[f"item.{NS}.{k}"] = v[idx]''')
rep('''    data["entity.tagilla.hostage"] = ("Hostage", "인질")[idx]
    data["entity.tagilla.charge"] = ("Charge", "폭약")[idx]
    data["entity.tagilla.proximity_mine"] = ("Proximity mine", "근접 지뢰")[idx]''',
    '''    data[f"entity.{NS}.hostage"] = ("Hostage", "인질")[idx]
    data[f"entity.{NS}.charge"] = ("Charge", "폭약")[idx]
    data[f"entity.{NS}.proximity_mine"] = ("Proximity mine", "근접 지뢰")[idx]''')
rep('''    json.dump({"replace": False, "values": [f"tagilla:{w}" for w in WOOD] + ["tagilla:barricade"]}, fh, indent=1)''',
    '''    json.dump({"replace": False, "values": [f"{NS}:{w}" for w in WOOD] + [f"{NS}:barricade"]}, fh, indent=1)
# the user's sounds (mono ogg in assets/m6s/sounds, cut by hand)
save_json("sounds.json", {
    "barricade_hit": {"subtitle": "subtitles.m6s.barricade_hit", "sounds": [{"name": f"{NS}:barricade_hit{i}"} for i in (1, 2, 3)]},
    "barricade_break": {"subtitle": "subtitles.m6s.barricade_break", "sounds": [{"name": f"{NS}:barricade_break", "attenuation_distance": 20}]},
    "hard_breach": {"subtitle": "subtitles.m6s.hard_breach", "sounds": [{"name": f"{NS}:hard_breach", "attenuation_distance": 24}]},
})''')
assert "tagilla" not in s.replace("tagilla mod", ""), [l for l in s.splitlines() if "tagilla" in l]
open(p, "w", encoding="utf-8").write(s)
print("generator patched")
