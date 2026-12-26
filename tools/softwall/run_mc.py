"""The pilot soft wall's boxes as Minecraft's own VoxelShape, offline (tools/softwall/mc/SoftWallVoxelCheck.java), compiled
and run against the mapped Forge jar and its libraries from the Gradle cache (nothing downloaded, no game started).
Usage: py -3.13 tools/softwall/run_mc.py   (from E:/CurseForge/m6s-mod)
"""
import glob, os, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
JDK = r"C:/Program Files/Java/jdk-17/bin"
HOME = os.path.expanduser("~")
CACHE = os.path.join(HOME, ".gradle/caches")
OUT = os.path.join(ROOT, "out/softwall_20261117/classes_mc")


def one(pattern):
    hits = sorted(glob.glob(os.path.join(CACHE, pattern), recursive=True))
    if not hits:
        sys.exit("not in the Gradle cache: " + pattern)
    return hits[-1]


def classpath():
    cp = [one("forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.28_mapped_official_1.20.1/forge-1.20.1-47.4.28_mapped_official_1.20.1.jar"),
          one("modules-2/files-2.1/it.unimi.dsi/fastutil/8.5.9/**/fastutil-8.5.9.jar"),
          one("modules-2/files-2.1/com.google.guava/guava/31.1-jre/**/guava-31.1-jre.jar"),
          one("modules-2/files-2.1/org.joml/joml/1.10.5/**/joml-1.10.5.jar"),
          one("modules-2/files-2.1/com.mojang/logging/1.1.1/**/logging-1.1.1.jar"),
          one("modules-2/files-2.1/org.slf4j/slf4j-api/2.0.1/**/slf4j-api-2.0.1.jar"),
          one("modules-2/files-2.1/com.mojang/datafixerupper/6.0.8/**/datafixerupper-6.0.8.jar"),
          one("modules-2/files-2.1/com.google.code.gson/gson/2.10.1/**/gson-2.10.1.jar"),
          one("modules-2/files-2.1/com.mojang/brigadier/1.1.8/**/brigadier-1.1.8.jar"),
          one("modules-2/files-2.1/org.apache.commons/commons-lang3/3.12.0/**/commons-lang3-3.12.0.jar")]
    for art in sorted(glob.glob(os.path.join(CACHE, "modules-2/files-2.1/com.mojang/*"))):    # the rest of Mojang's libraries, newest of each
        jars = [j for j in glob.glob(os.path.join(art, "*/*/*.jar")) if not j.endswith("-sources.jar")]
        if jars:
            cp.append(sorted(jars)[-1])
    return cp


def main():
    cp = classpath()
    os.makedirs(OUT, exist_ok=True)
    core = os.path.join(ROOT, "src/main/java/com/portvalkyrie/m6s/siege/softwall")
    here = os.path.join(ROOT, "tools/softwall")
    srcs = [os.path.join(core, "SoftWallCore.java"), os.path.join(core, "SoftWallProfiles.java"), os.path.join(here, "SoftWallMap.java"),
            os.path.join(here, "SoftWallTest.java"), os.path.join(here, "mc/SoftWallVoxelCheck.java")]
    sep = ";" if os.name == "nt" else ":"
    subprocess.check_call([os.path.join(JDK, "javac"), "-encoding", "UTF-8", "-cp", sep.join(cp), "-d", OUT] + srcs)
    sys.exit(subprocess.call([os.path.join(JDK, "java"), "-cp", sep.join([OUT] + cp), "softwalltest.SoftWallVoxelCheck"]))


if __name__ == "__main__":
    main()
