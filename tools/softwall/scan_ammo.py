"""설치된 총기팩의 탄약 id를 SoftWallProfiles 표와 대조함 (읽기 전용).
사용: py -3.13 tools/softwall/scan_ammo.py "E:/CurseForge/Instances/CoD Warfare 1.20.1"
"""
import glob, os, re, sys, zipfile

INST = sys.argv[1]
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
PROFILES = os.path.join(ROOT, "src/main/java/com/portvalkyrie/m6s/siege/softwall/SoftWallProfiles.java")

ammo = {}      # 탄약 id -> 출처
gunammo = {}   # 총 id -> (탄약 id, 펠릿 수, 구경 힌트, 출처)

AMMO_NEW = re.compile(r"(?:data/)?([a-z0-9_.-]+)/index/ammo/([a-z0-9_./-]+)\.json$")
AMMO_OLD = re.compile(r"(?:^|/)([a-z0-9_.-]+)/ammo/index/([a-z0-9_./-]+)\.json$")
GUN_NEW = re.compile(r"(?:data/)?([a-z0-9_.-]+)/data/guns/([a-z0-9_./-]+)\.json$")
GUN_OLD = re.compile(r"(?:^|/)([a-z0-9_.-]+)/guns/data/([a-z0-9_./-]+)\.json$")


def consider(path, read, src):
    p = path.replace(os.sep, "/")
    m = AMMO_NEW.search(p) or AMMO_OLD.search(p)
    if m:
        ammo.setdefault(f"{m.group(1)}:{m.group(2)}", src)
    m = GUN_NEW.search(p) or GUN_OLD.search(p)
    if m:
        try:
            t = re.sub(r"//.*", "", read().decode("utf-8", "replace"))
        except Exception:
            return
        a = re.search(r'"ammo"\s*:\s*"([^"]+)"', t)
        pel = re.search(r'"pellet_amount"\s*:\s*(\d+)', t)
        dmg = re.search(r'"damage"\s*:\s*([0-9.]+)', t)
        if a:
            gunammo[f"{m.group(1)}:{m.group(2)}"] = (a.group(1).lower(), int(pel.group(1)) if pel else 1,
                                                      float(dmg.group(1)) if dmg else -1, src)


def walk_zip(zp, src):
    try:
        z = zipfile.ZipFile(zp)
    except Exception:
        return
    for n in z.namelist():
        if n.endswith(".json") and ("ammo" in n or "guns" in n):
            consider(n, lambda n=n: z.read(n), src)


for root, _, fs in os.walk(os.path.join(INST, "tacz")):
    for f in fs:
        fp = os.path.join(root, f)
        src = os.path.relpath(fp, os.path.join(INST, "tacz")).replace(os.sep, "/").split("/")[0]
        if f.endswith(".json") and ("ammo" in fp or "guns" in fp):
            consider(fp, lambda fp=fp: open(fp, "rb").read(), src)
        elif f.endswith(".zip"):
            walk_zip(fp, src)
for j in glob.glob(os.path.join(INST, "mods", "*.jar")):
    walk_zip(j, os.path.basename(j))

known = set(re.findall(r'"([a-z0-9_.-]+:[a-z0-9_./-]+)"', open(PROFILES, encoding="utf-8").read()))
used = {}
for g, (a, p, d, s) in gunammo.items():
    used.setdefault(a, []).append((g, p, d, s))
print(f"탄약 정의 {len(ammo)}개, 총 {len(gunammo)}정, 총이 쓰는 탄약 id {len(used)}개")
miss = sorted(a for a in used if a not in known)
print(f"총이 쓰는데 표에 없는 탄약: {len(miss)}개")
for a in miss:
    gs = used[a]
    ds = sorted(d for _, _, d, _ in gs)
    print(f"  {a}  <- 총 {len(gs)}정, 피해 {ds[0]}~{ds[-1]}, 펠릿 {sorted(set(p for _, p, _, _ in gs))}, "
          f"예: {[g for g, _, _, _ in gs[:5]]} | {sorted(set(s for _, _, _, s in gs))}")
unused = sorted(a for a in ammo if a not in known and a not in used)
print(f"정의만 있고 쓰는 총이 없는 탄약(표에도 없음): {len(unused)}개 {unused[:60]}")
