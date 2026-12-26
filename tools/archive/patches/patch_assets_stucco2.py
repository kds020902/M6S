"""One-off: stucco without visible repeats over whole facades: softer specks spread apart, two texture draws, and each
block picks one of 8 looks (2 textures x 4 turns) for all its outside faces (multipart lists of alternatives)."""
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''    for _ in range(4):
        x, y = rnd.randrange(16), rnd.randrange(16)
        c = im.getpixel((x, y))
        im.putpixel((x, y), clamp((c[0] - 16, c[1] - 17, c[2] - 15)) + (255,))
    return im


tex_stucco(73).save(os.path.join(A, "textures", "block", "stucco_tan.png"))''', '''    specks = []
    while len(specks) < 3:
        x, y = rnd.randrange(16), rnd.randrange(16)
        if all(min(abs(x - a), 16 - abs(x - a)) + min(abs(y - b), 16 - abs(y - b)) >= 7 for a, b in specks):
            specks.append((x, y))
    for x, y in specks:
        c = im.getpixel((x, y))
        im.putpixel((x, y), clamp((c[0] - 9, c[1] - 10, c[2] - 9)) + (255,))
    return im


tex_stucco(73).save(os.path.join(A, "textures", "block", "stucco_tan.png"))
tex_stucco(91).save(os.path.join(A, "textures", "block", "stucco_tan_b.png"))
# stucco blocks: one of 8 looks per block (2 draws x 4 turns), the same look on all its outside faces
STUCCO_LOOKS = [("stucco_tan" if k < 4 else "stucco_tan_b", (k % 4) * 90) for k in range(8)]''')
rep('''    parts = [{"apply": {"model": f"{NS}:block/{oid}_ends"}}]
    save_json(f"models/block/{oid}_ends.json", {"parent": "minecraft:block/block", "textures": tex, "elements": [
        {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {f: {"texture": "#o", "cullface": f} for f in ("up", "down")}}]})
    for side in ("north", "east", "south", "west"):
        for look, key in (("out", "#o"), ("in", "#i")):
            save_json(f"models/block/{oid}_{side}_{look}.json", {"parent": "minecraft:block/block", "textures": tex, "elements": [
                {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {side: {"texture": key, "cullface": side}}}]})
            parts.append({"when": {side: "true" if look == "out" else "false"}, "apply": {"model": f"{NS}:block/{oid}_{side}_{look}"}})''',
    '''    looks = STUCCO_LOOKS if outside == "stucco_tan" else [(outside, 0)]

    def face(fname, key, k):
        t, rot = looks[k] if key == "#o" else (None, 0)
        return {"texture": key, "cullface": fname, **({"rotation": rot} if rot else {})}

    def variants(name, faces_of):
        """the model under `name` (one per look when there are several) and the multipart apply for it"""
        out = []
        for k in range(len(looks)):
            mname = name if len(looks) == 1 else f"{name}_{k}"
            t = dict(tex, o=f"{NS}:block/{looks[k][0]}", particle=f"{NS}:block/{looks[k][0]}")
            save_json(f"models/block/{mname}.json", {"parent": "minecraft:block/block", "textures": t, "elements": [
                {"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces_of(k)}]})
            out.append({"model": f"{NS}:block/{mname}"})
        return out[0] if len(out) == 1 else out

    parts = [{"apply": variants(f"{oid}_ends", lambda k: {f: face(f, "#o", k) for f in ("up", "down")})}]
    for side in ("north", "east", "south", "west"):
        for look, key in (("out", "#o"), ("in", "#i")):
            if key == "#i":
                save_json(f"models/block/{oid}_{side}_in.json", {"parent": "minecraft:block/block", "textures": tex, "elements": [
                    {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {side: {"texture": key, "cullface": side}}}]})
                apply = {"model": f"{NS}:block/{oid}_{side}_in"}
            else:
                apply = variants(f"{oid}_{side}_out", lambda k, sd=side: {sd: face(sd, "#o", k)})
            parts.append({"when": {side: "true" if look == "out" else "false"}, "apply": apply})''')
open(p, "w", encoding="utf-8").write(s)
print("stucco looks patched")
