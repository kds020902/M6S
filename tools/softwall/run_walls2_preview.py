"""walls2 previews (2026-11-17): Walls2Preview compiled against the 16 x 16 core backed up before walls2 and against the
live 8 x 8 one (the same shots, side by side), and Walls2After (the sledge's one hit on both wall kinds with the crouching
bodies, the 8 x 8 zones) against the live one. Writes out/walls2_20261117/.
Usage: py -3.13 tools/softwall/run_walls2_preview.py   (from E:/CurseForge/m6s-mod)
"""
import os, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
JDK = r"C:/Program Files/Java/jdk-17/bin"
BACKUP = r"E:/CurseForge/backups/m6s_src_before_walls2_20261117"
OUT = os.path.join(ROOT, "out/walls2_20261117")


def build(label, core, helpers, extra):
    cls = os.path.join(OUT, "classes_preview_" + label)
    os.makedirs(cls, exist_ok=True)
    srcs = [os.path.join(core, "SoftWallCore.java"), os.path.join(core, "SoftWallProfiles.java")] + \
           [os.path.join(helpers, f) for f in ("SoftWallMap.java", "SoftWallTest.java", "SoftWallPreview.java")] + extra
    subprocess.check_call([os.path.join(JDK, "javac"), "-encoding", "UTF-8", "-nowarn", "-d", cls] + srcs)
    return cls


def run(cls, main, *args):
    return subprocess.call([os.path.join(JDK, "java"), "-Djava.awt.headless=true", "-cp", cls, main] + list(args))


def main():
    here = os.path.join(ROOT, "tools/softwall")
    live_core = os.path.join(ROOT, "src/main/java/com/portvalkyrie/m6s/siege/softwall")
    old = build("16x16", os.path.join(BACKUP, "src/main/java/com/portvalkyrie/m6s/siege/softwall"), os.path.join(BACKUP, "tools/softwall"),
                [os.path.join(here, "Walls2Preview.java")])
    new = build("8x8", live_core, here, [os.path.join(here, "Walls2Preview.java"), os.path.join(here, "Walls2After.java")])
    rc = run(old, "softwalltest.Walls2Preview", OUT, "before_16x16")
    rc |= run(new, "softwalltest.Walls2Preview", OUT, "after_8x8")
    rc |= run(new, "softwalltest.Walls2After", OUT)
    try:
        from PIL import Image
        a = Image.open(os.path.join(OUT, "pilot_guns_before_16x16.png"))
        b = Image.open(os.path.join(OUT, "pilot_guns_after_8x8.png"))
        c = Image.new("RGB", (a.width + b.width + 12, max(a.height, b.height)), "white")
        c.paste(a, (0, 0))
        c.paste(b, (a.width + 12, 0))
        c.save(os.path.join(OUT, "pilot_guns_before_after.png"))
    except ImportError:
        pass
    sys.exit(rc)


if __name__ == "__main__":
    main()
