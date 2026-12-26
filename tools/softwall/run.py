"""Compile the pilot soft wall's core with its offline test and preview renderer (javac only, no Minecraft) and run them.
Usage: py -3.13 tools/softwall/run.py [test|preview|all]   (from E:/CurseForge/m6s-mod; default all)
Previews go to out/softwall_20261117/.
"""
import os, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
JDK = r"C:/Program Files/Java/jdk-17/bin"
CORE = os.path.join(ROOT, "src/main/java/com/portvalkyrie/m6s/siege/softwall")
HERE = os.path.join(ROOT, "tools/softwall")
OUT = os.path.join(ROOT, "out/softwall_20261117")
CLS = os.path.join(OUT, "classes")


def main():
    what = sys.argv[1] if len(sys.argv) > 1 else "all"
    os.makedirs(CLS, exist_ok=True)
    srcs = [os.path.join(CORE, "SoftWallCore.java"), os.path.join(CORE, "SoftWallProfiles.java")] + \
           [os.path.join(HERE, f) for f in sorted(os.listdir(HERE)) if f.endswith(".java")]
    subprocess.check_call([os.path.join(JDK, "javac"), "-encoding", "UTF-8", "-d", CLS] + srcs)
    rc = 0
    if what in ("test", "all"):
        rc |= subprocess.call([os.path.join(JDK, "java"), "-cp", CLS, "softwalltest.SoftWallTest"])
    if what in ("preview", "all"):
        rc |= subprocess.call([os.path.join(JDK, "java"), "-Djava.awt.headless=true", "-cp", CLS, "softwalltest.SoftWallPreview", OUT])
    sys.exit(rc)


if __name__ == "__main__":
    main()
