#!/bin/sh
# Offline test of siege/HandSwap (the class the mod runs): compiled here with JDK 17, no Minecraft needed.
cd "$(dirname "$0")/../.." || exit 1
OUT="${TMPDIR:-/tmp}/m6s_handswap_test"
JDK="${M6S_JDK:-C:/Program Files/Java/jdk-17}"
rm -rf "$OUT" && mkdir -p "$OUT"
"$JDK/bin/javac" -encoding utf-8 -d "$OUT" src/main/java/com/portvalkyrie/m6s/siege/HandSwap.java tools/handswap/HandSwapTest.java || exit 1
"$JDK/bin/java" -cp "$OUT" HandSwapTest
