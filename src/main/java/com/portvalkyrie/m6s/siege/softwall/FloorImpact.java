package com.portvalkyrie.m6s.siege.softwall;

/** 마루 조각의 월드 좌표로 가장자리 모양을 고정 */
final class FloorImpact {
    private static final double CHIP = 0.75 / SoftWallCore.Z;
    static final double EDGE = CHIP + 1.5 / SoftWallCore.Z;

    private FloorImpact() {}

    static int damage(int x, int z, double cx, double cz, double radius) {
        double dx = (x + 0.5) / SoftWallCore.Z - cx;
        double dz = (z + 0.5) / SoftWallCore.Z - cz;
        double d2 = dx * dx + dz * dz;
        int h = x * 73856093 ^ z * 19349663;
        h = (h ^ (h >>> 16)) * 0x7feb352d;
        double edge = radius + ((h >>> 24) / 127.5 - 1) * CHIP;
        if (d2 <= edge * edge) {
            return SoftWallCore.SURF_HP;
        }
        double ring = edge + EDGE - CHIP;
        return d2 <= ring * ring ? 5 : 0;
    }
}
