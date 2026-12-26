"""wallres (2026-11-25): the user's pilot wall leftovers drawn before and after the fix, from the core alone (javac only).
Before: the core and tools of the backup E:/CurseForge/backups/m6s_src_before_wallres_20261118; after: the current ones.
Usage: py -3.13 tools/softwall/run_wallres_preview.py   (from E:/CurseForge/m6s-mod)
Sheets go to out/wallres_20261118/ (before_*.png, after_*.png).
"""
import os, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
JDK = r"C:/Program Files/Java/jdk-17/bin"
BACKUP = r"E:/CurseForge/backups/m6s_src_before_wallres_20261118"
OUT = os.path.join(ROOT, "out/wallres_20261118")
CORE_REL = "src/main/java/com/portvalkyrie/m6s/siege/softwall"


def build(base, tools, cls):
    os.makedirs(cls, exist_ok=True)
    srcs = [os.path.join(base, CORE_REL, "SoftWallCore.java"), os.path.join(base, CORE_REL, "SoftWallProfiles.java")]
    srcs += [os.path.join(tools, f) for f in ("SoftWallMap.java", "SoftWallTest.java", "SoftWallPreview.java")]
    srcs.append(os.path.join(ROOT, "tools/softwall/WallresPreview.java"))
    subprocess.check_call([os.path.join(JDK, "javac"), "-encoding", "UTF-8", "-d", cls] + srcs)


def main():
    rc = 0
    for tag, base, tools in (("before", BACKUP, os.path.join(BACKUP, "tools/softwall")), ("after", ROOT, os.path.join(ROOT, "tools/softwall"))):
        cls = os.path.join(OUT, "classes_" + tag)
        build(base, tools, cls)
        rc |= subprocess.call([os.path.join(JDK, "java"), "-Djava.awt.headless=true", "-cp", cls, "softwalltest.WallresPreview", OUT, tag])
    sys.exit(rc)


if __name__ == "__main__":
    main()
