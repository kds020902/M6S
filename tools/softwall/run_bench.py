"""16 x 16 cells against 8 x 8 zones, offline (tools/softwall/mc/SoftWallBench.java): the bench compiled once against the
16 x 16 core backed up before walls2 (E:/CurseForge/backups/m6s_src_before_walls2_20261117, its own test map and helpers)
and once against the live core, each run on the same scenes with the Minecraft VoxelShape classes (as run_mc.py).
Usage: py -3.13 tools/softwall/run_bench.py   (from E:/CurseForge/m6s-mod)
"""
import os, subprocess, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import run_mc  # noqa: E402  (its classpath finder)

ROOT = run_mc.ROOT
BACKUP = r"E:/CurseForge/backups/m6s_src_before_walls2_20261117"
OUT = os.path.join(ROOT, "out/walls2_20261117/bench")


def build_and_run(label, core, helpers, cp):
    cls = os.path.join(OUT, label)
    os.makedirs(cls, exist_ok=True)
    srcs = [os.path.join(core, "SoftWallCore.java"), os.path.join(core, "SoftWallProfiles.java"),
            os.path.join(helpers, "SoftWallMap.java"), os.path.join(helpers, "SoftWallTest.java"),
            os.path.join(helpers, "mc/SoftWallVoxelCheck.java"), os.path.join(ROOT, "tools/softwall/mc/SoftWallBench.java")]
    sep = ";" if os.name == "nt" else ":"
    subprocess.check_call([os.path.join(run_mc.JDK, "javac"), "-encoding", "UTF-8", "-nowarn", "-cp", sep.join(cp), "-d", cls] + srcs)
    return subprocess.call([os.path.join(run_mc.JDK, "java"), "-cp", sep.join([cls] + cp), "softwalltest.SoftWallBench", label])


def main():
    cp = run_mc.classpath()
    rc = build_and_run("16x16", os.path.join(BACKUP, "src/main/java/com/portvalkyrie/m6s/siege/softwall"), os.path.join(BACKUP, "tools/softwall"), cp)
    rc |= build_and_run("8x8", os.path.join(ROOT, "src/main/java/com/portvalkyrie/m6s/siege/softwall"), os.path.join(ROOT, "tools/softwall"), cp)
    sys.exit(rc)


if __name__ == "__main__":
    main()
