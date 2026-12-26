"""One-off (user-approved slimming): the asset generator writes compact JSON, no longer makes the old charge models'
five textures, drops the six status texts the shared gauge replaced (and the unreachable charge_hold) from both
lang files."""
P = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(P, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, a[:90]
    s = s.replace(a, b)


rep('''def save_json(rel, data):
    path = os.path.join(A, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, indent=1, ensure_ascii=False)''', '''def save_json(rel, data):
    """compact: the jar carries hundreds of these (the lang files stay indented to be read)"""
    path = os.path.join(A, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"), ensure_ascii=False)''')
rep('''    json.dump({"replace": False, "values": [f"{NS}:{w}" for w in WOOD] + [f"{NS}:barricade", f"{NS}:floor_joists"]}, fh, indent=1)''',
    '''    json.dump({"replace": False, "values": [f"{NS}:{w}" for w in WOOD] + [f"{NS}:barricade", f"{NS}:floor_joists"]}, fh,
              separators=(",", ":"))''')
rep('''def tex_mesh(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (96, 72, 52) if (x + y) % 4 and (x - y) % 4 else (150, 96, 50)
            im.putpixel((x, y), noisy(c, 4, rnd))
    return im


''', "")
rep('''def tex_canister(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (150, 152, 156)
            if 6 <= y <= 9:
                c = (220, 120, 30)
            if y <= 1:
                c = (70, 72, 76)
            if x in (0, 15):
                c = mix(c, (0, 0, 0), 0.35)
            im.putpixel((x, y), noisy(c, 3, rnd))
    return im


def tex_igniter(seed):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            r = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            c = (255, 210, 90) if r < 3 else (240, 120, 30) if r < 5 else (30, 30, 32)
            im.putpixel((x, y), noisy(c, 3, rnd))
    return im


''', "")
rep('''for n, im in (("charge_strip", tex_fill((84, 88, 60), 61, band=(150, 150, 120))), ("charge_box", tex_box(62)),
              ("charge_light", tex_light(63, (230, 30, 20))), ("thermite_frame", tex_fill((112, 114, 118), 64, every=8)),
              ("thermite_fill", tex_mesh(65)), ("thermite_canister", tex_canister(66)), ("thermite_igniter", tex_igniter(67)),
              ("thermite_light", tex_light(68, (255, 150, 30))), ("cluster_body", tex_fill((70, 76, 62), 69, every=5))):''',
    '''for n, im in (("charge_box", tex_box(62)), ("charge_light", tex_light(63, (230, 30, 20))),
              ("thermite_light", tex_light(68, (255, 150, 30))), ("cluster_body", tex_fill((70, 76, 62), 69, every=5))):''')
for k in ('''    "message.m6s.hostage.carrying": ("Picking up the hostage", "인질 업는 중"),
''', '''    "message.m6s.hostage.reviving": ("Reviving the hostage", "인질 치료 중"),
''', '''    "message.m6s.rappel.hooking": ("Hooking the rope", "레펠 거는 중"),
''', '''    "message.m6s.reinforce.deploying": ("Reinforcing", "보강 중"),
''', '''    "message.m6s.barricade.deploying": ("Putting up the barricade", "바리케이드 설치 중"),
''', '''    "message.m6s.shield.picking": ("Picking up the shield", "방패 줍는 중"),
'''):
    rep(k, "")
i = s.index('    "message.m6s.gadget.charge_hold":')
j = s.index("\n", s.index("),", i)) + 1
s = s[:i] + s[j:]
rep('''    for k, v in MSG.items():
        data[k] = v[idx]''', '''    for k, v in MSG.items():
        data[k] = v[idx]
    for k in STALE_KEYS:
        data.pop(k, None)''')
rep('''for lang, idx in (("en_us", 0), ("ko_kr", 1)):''', '''# texts nothing shows any more (the shared gauge replaced the deploy and hold status lines)
STALE_KEYS = ["message.m6s.hostage.carrying", "message.m6s.hostage.reviving", "message.m6s.rappel.hooking", "message.m6s.reinforce.deploying",
              "message.m6s.barricade.deploying", "message.m6s.shield.picking", "message.m6s.gadget.charge_hold"]
for lang, idx in (("en_us", 0), ("ko_kr", 1)):''')
open(P, "w", encoding="utf-8").write(s)
print("generator slimmed")
