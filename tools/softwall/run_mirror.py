"""블랙 미러를 얇은 벽에 달 때의 계산(tools/softwall/mc/MirrorThinCheck.java)을 게임 없이 확인한다: 빌드된 모드 클래스
(build/classes/java/main)와 Gradle 캐시의 매핑된 Forge jar만 쓴다 (내려받는 것 없음).
Usage: py -3.13 tools/softwall/run_mirror.py   (E:/CurseForge/m6s-mod 에서, gradlew build 뒤에)
"""
import os, subprocess, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from run_mc import classpath, JDK, ROOT

OUT = os.path.join(ROOT, "out/softwall_20261117/classes_mirror")
MOD = os.path.join(ROOT, "build/classes/java/main")


def main():
    if not os.path.isdir(os.path.join(MOD, "com/portvalkyrie/m6s/siege")):
        sys.exit("no built classes in " + MOD + ": run gradlew build first")
    cp = [MOD] + classpath()
    os.makedirs(OUT, exist_ok=True)
    sep = ";" if os.name == "nt" else ":"
    src = os.path.join(ROOT, "tools/softwall/mc/MirrorThinCheck.java")
    subprocess.check_call([os.path.join(JDK, "javac"), "-encoding", "UTF-8", "-cp", sep.join(cp), "-d", OUT, src])
    sys.exit(subprocess.call([os.path.join(JDK, "java"), "-cp", sep.join([OUT] + cp), "softwalltest.MirrorThinCheck"]))


if __name__ == "__main__":
    main()
