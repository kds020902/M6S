"""wallres2 (2026-11-26): the user's four pilot wall cases (mined after the sledge, a breached block to build in, the steel of
a wall reinforced after it was shot, marks left after breaking) drawn before and after, from the current core (javac only).
Usage: py -3.13 tools/softwall/run_wallres2_preview.py   (from E:/CurseForge/m6s-mod)
Sheets go to out/wallres2_20261126/.
"""
import os, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
JDK = r"C:/Program Files/Java/jdk-17/bin"
OUT = os.path.join(ROOT, "out/wallres2_20261126")
CORE = os.path.join(ROOT, "src/main/java/com/portvalkyrie/m6s/siege/softwall")
HERE = os.path.join(ROOT, "tools/softwall")


def main():
    cls = os.path.join(OUT, "classes")
    os.makedirs(cls, exist_ok=True)
    srcs = [os.path.join(CORE, "SoftWallCore.java"), os.path.join(CORE, "SoftWallProfiles.java")]
    srcs += [os.path.join(HERE, f) for f in ("SoftWallMap.java", "SoftWallTest.java", "SoftWallPreview.java", "Wallres2Preview.java")]
    subprocess.check_call([os.path.join(JDK, "javac"), "-encoding", "UTF-8", "-d", cls] + srcs)
    sys.exit(subprocess.call([os.path.join(JDK, "java"), "-Djava.awt.headless=true", "-cp", cls, "softwalltest.Wallres2Preview", OUT]))


if __name__ == "__main__":
    main()
