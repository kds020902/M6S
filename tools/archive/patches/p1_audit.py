import glob

paths = ['C:/Users/02090/AppData/Local/Temp/m6sdis/m6s_audit.py'] + glob.glob(
    'C:/Users/02090/AppData/Local/Temp/claude/*/*/scratchpad/m6s_audit.py')
for P in paths:
    s = open(P, encoding='utf-8').read()
    if 'barricade multipart' in s:
        print('already', P)
        continue
    a = '''sh = json.loads(z.read(f"{A}blockstates/deploy_shield.json"))["variants"]'''
    b = '''# the R6 barricade: per facing, every PART gets one left and one right strap, each board its own decal, board 0 one
# model either way (plain or a window's skirt); the old crack-stage models are gone
BAR_PARTS = [(w, h, ix, iy, False) for w in (1, 2, 3) for h in (1, 2, 3) for iy in range(h) for ix in range(w)]
BAR_PARTS += [(w, h, ix, 0, True) for w in (1, 2, 3) for h in (1, 2, 3) for ix in range(w)]
bm = json.loads(z.read(f"{A}blockstates/barricade.json"))["multipart"]
if len(bm) != 688:
    probs.append(f"barricade multipart has {len(bm)} parts, want 688")
def bar_hits(facing, part, extra):
    out = []
    for e in bm:
        w = e["when"]
        if w.get("facing") != facing or "part" in w and str(part) not in w["part"].split("|"):
            continue
        if all(w.get(k, v) == v for k, v in extra.items()) and all(k in ("facing", "part") or k in extra for k in w):
            out.append(e["apply"]["model"])
    return out
for facing in ("north", "east", "south", "west"):
    for i, p in enumerate(BAR_PARTS):
        straps = bar_hits(facing, i, {})
        if sorted(m.split("_strap_")[1][0] for m in straps if "_strap_" in m) != ["l", "r"] if p[0] > 1 or True else False:
            probs.append(f"barricade {facing} part {i}: straps {straps}")
        for k in range(4):
            xs = [m for m in bar_hits(facing, i, {f"b{k}": "true"}) if "_x_" in m]
            if len(xs) != 1 or not xs[0].endswith(f"_{k}"):
                probs.append(f"barricade {facing} part {i} board {k}: decals {xs}")
            for holed in ("false", "true"):
                bd = [m for m in bar_hits(facing, i, {f"b{k}": "true", "holed": holed}) if "_board" in m]
                if len(bd) != 1 or (holed == "true") != bd[0].endswith("_holed") or k == 0 and p[4] != ("_low" in bd[0]):
                    probs.append(f"barricade {facing} part {i} board {k} holed={holed}: {bd}")
for w in (1, 2, 3):
    for h in (1, 2, 3):
        t = f"{A}textures/block/barricade_x_{w}x{h}.png"
        if t not in names:
            probs.append(f"missing {t}")
for k in range(4):
    for old in (f"{A}textures/block/barricade_{k}.png", f"{A}models/block/barricade_{k}.json"):
        if old in names:
            probs.append(f"stale {old}")
model(f"{NS}:block/barricade_whole")
sh = json.loads(z.read(f"{A}blockstates/deploy_shield.json"))["variants"]'''
    assert s.count(a) == 1
    s = s.replace(a, b)
    a = '''    want += [f"message.{NS}.barricade.{k}" for k in ("no_opening", "cancelled", "done", "weak", "weak_rappel")]'''
    b = '''    want += [f"message.{NS}.barricade.{k}" for k in ("no_opening", "no_room", "already", "cancelled", "done", "weak", "weak_rappel")]'''
    assert s.count(a) == 1
    s = s.replace(a, b)
    open(P, 'w', encoding='utf-8', newline='\n').write(s)
    print('patched', P)
