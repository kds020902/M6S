"""Build a TACZ gun pack holding only what TACZ 1.2.0's default pack adds over the pack in use (which a sound mod
keeps resetting to its own 1.1.8-based copy). Usage: build_new_guns.py <extracted 1.2.0 pack> <pack in use> <out dir>"""
import hashlib
import json
import os
import re
import shutil
import sys

new_root, cur_root, out = sys.argv[1:4]


def files(root):
    res = {}
    for r, _, fs in os.walk(root):
        for f in fs:
            p = os.path.relpath(os.path.join(r, f), root).replace("\\", "/")
            res[p] = os.path.join(r, f)
    return res


def digest(p):
    return hashlib.sha1(open(p, "rb").read()).hexdigest()


new, cur = files(new_root), files(cur_root)
only_new = {p for p in new if p not in cur}
changed = sorted(p for p in new if p in cur and digest(new[p]) != digest(cur[p]))

# which ids are new
def ids(kind, fs):
    pre = f"data/tacz/index/{kind}/"
    return {p[len(pre):-5] for p in fs if p.startswith(pre) and p.endswith(".json")}


new_ids = {k: sorted(ids(k, new) - ids(k, cur)) for k in ("guns", "ammo", "attachments")}

# resource keys -> files, for resolving "tacz:..." strings
EXT = (".animation.json", ".geo.json", ".json", ".png", ".ogg", ".lua", ".mcmeta")
key_to = {}
for p in new:
    parts = p.split("/")
    if len(parts) < 4 or parts[1] != "tacz":
        continue
    rest = "/".join(parts[3:])
    for e in EXT:
        if rest.endswith(e):
            rest = rest[: -len(e)]
            break
    # TACZ looks ids up inside each type's folder (data/guns, display/guns, tacz_sounds, ...): any tail of the path
    segs = rest.split("/")
    for k in range(len(segs)):
        key_to.setdefault("/".join(segs[k:]), set()).add(p)

RL = re.compile(r'"(?:#)?tacz:([a-z0-9_./-]+)"')
take = set()
roots = []
for kind, lst in new_ids.items():
    for i in lst:
        roots.append(f"data/tacz/index/{kind}/{i}.json")
        for rk in ("gun", "attachments", "ammo"):
            p = f"data/tacz/recipes/{rk}/{i}.json"
            if p in new:
                roots.append(p)
roots += [p for p in only_new if p.startswith("data/tacz/tacz_tags/")]
todo = [p for p in roots if p in only_new]
unresolved = set()
while todo:
    p = todo.pop()
    if p in take:
        continue
    take.add(p)
    if not p.endswith((".json", ".lua")):
        continue
    text = open(new[p], encoding="utf-8", errors="replace").read()
    for ref in RL.findall(text):
        hits = key_to.get(ref, set())
        if not hits:
            unresolved.add(ref)
        for h in hits:
            if h in only_new and h not in take:
                todo.append(h)

closure = set(take)
# the new guns also lean on 1.2.0 files nothing names (the "renew" muzzle flash's particle definitions, shell
# models): every path the pack in use lacks goes in; none of them can shadow a file the sound mod's pack has
take = {p for p in only_new if not p.startswith("data/tacz/advancements/")}   # no achievement toasts mid-match

# lang: only the keys the pack in use lacks
lang = {}
for p in new:
    m = re.match(r"assets/tacz/lang/([a-z_]+)\.json$", p)
    if not m:
        continue
    try:
        nl = json.load(open(new[p], encoding="utf-8"))
    except ValueError:
        continue
    cl = {}
    if p in cur:
        try:
            cl = json.load(open(cur[p], encoding="utf-8"))
        except ValueError:
            pass
    missing = {k: v for k, v in nl.items() if k not in cl}
    if missing:
        lang[p] = missing

if os.path.exists(out):
    shutil.rmtree(out)
for p in sorted(take):
    dst = os.path.join(out, *p.split("/"))
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copy2(new[p], dst)
for p, d in lang.items():
    dst = os.path.join(out, *p.split("/"))
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    json.dump(d, open(dst, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
json.dump({"namespace": "tacz"}, open(os.path.join(out, "gunpack.meta.json"), "w", encoding="utf-8"), indent=2)
open(os.path.join(out, "README.txt"), "w", encoding="utf-8").write(
    "Guns, ammo and attachments that TACZ 1.2.0's default pack adds over the pack TACZ Sound Overhaul installs\n"
    "into tacz_default_gun on every start. Built on 2026-11-09 from tacz-forge-1.20.1-1.2.0.jar; only new files,\n"
    "plus the language keys the pack in use lacks. Delete this folder to remove them.\n")

print("new ids:", {k: len(v) for k, v in new_ids.items()})
print("guns:", new_ids["guns"])
print("ammo:", new_ids["ammo"])
print("files taken:", len(take), "of", len(only_new), "new paths;", "lang keys:", {k.rsplit("/", 1)[1]: len(v) for k, v in lang.items()})
left = sorted(only_new - closure)
print("new paths not named by the new content (taken anyway):", len(left))
dirs = {}
for p in left:
    d = "/".join(p.split("/")[:4])
    dirs[d] = dirs.get(d, 0) + 1
for d, n in sorted(dirs.items(), key=lambda kv: -kv[1])[:15]:
    print("   ", n, d)
print("changed shared files (kept as the sound mod's):", len(changed))
cd = {}
for p in changed:
    d = "/".join(p.split("/")[:4])
    cd[d] = cd.get(d, 0) + 1
for d, n in sorted(cd.items(), key=lambda kv: -kv[1])[:15]:
    print("   ", n, d)
print("refs with no file (ids, tags, built-ins):", len(unresolved), sorted(unresolved)[:60])
