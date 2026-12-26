package com.portvalkyrie.m6s.rappel;

import com.portvalkyrie.m6s.net.RappelMessages;

/** All server state for one attachment to a rope. Removing the session clears it together. */
final class RappelSession {
    static final RappelMessages.Input IDLE = new RappelMessages.Input(0, 0, false, false, false);

    Hang hang;
    RappelMessages.Input input = IDLE;
    RappelMessages.Input previousInput = IDLE;
    double normalX;
    double normalZ;
    int lastCorrectionTick = -100;
    int groundTicks;
    /** 단차 하강 중 서버 강제 보정을 유예하는 남은 틱 */
    int slopeGraceTicks;
    double lastY = Double.NaN;

    RappelSession(Hang hang, double normalX, double normalZ) {
        this.hang = hang;
        this.normalX = normalX;
        this.normalZ = normalZ;
    }

    /** Descending onto ground detaches immediately; idle contact takes five ticks; climbing resets it. */
    boolean shouldLand(boolean standing, boolean descending, boolean climbing) {
        if (!standing || climbing) {
            groundTicks = 0;
        }
        return standing && (descending || !climbing && ++groundTicks >= 5);
    }
}
