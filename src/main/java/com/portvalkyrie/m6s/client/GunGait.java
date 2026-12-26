package com.portvalkyrie.m6s.client;

/** 이동 거리와 감속량으로 총기 자세를 계산함 */
final class GunGait {
    private float weight, move, run, brake, side, phase;
    private float lastWeight, lastMove, lastRun, lastBrake, lastSide, lastPhase;
    private float speed;
    private boolean pistol;

    void reset() {
        weight = move = run = brake = side = phase = speed = 0;
        lastWeight = lastMove = lastRun = lastBrake = lastSide = lastPhase = 0;
    }

    void tick(boolean handgun, boolean sprint, float distance, float lateral) {
        if (pistol != handgun || distance > 1.2f) reset();
        pistol = handgun;
        lastWeight = weight;
        lastMove = move;
        lastRun = run;
        lastBrake = brake;
        lastSide = side;
        lastPhase = phase;
        float v = distance > 1.2f ? 0 : Math.min(distance, 0.4f);
        float stride = Math.min(1, Math.max(0, (v - 0.012f) / 0.17f));
        weight += (1 - weight) * 0.47f;
        move += (stride - move) * 0.46f;
        run += ((sprint ? stride : 0) - run) * (sprint ? 0.32f : 0.48f);
        // 정지할 때만 총이 살짝 들렸다 내려옴
        float stop = Math.max(0, Math.min(1, (speed - v - 0.06f) * 5));
        brake = Math.max(brake * 0.53f, stop * lastRun);
        speed = v;
        side += (stride * Math.max(-1, Math.min(1, lateral)) - side) * 0.36f;
        phase += v * (pistol ? 2.65f : 2.38f);
        if (lastPhase >= 6.2831855f) {
            phase -= 6.2831855f;
            lastPhase -= 6.2831855f;
        }
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    float blend, lean, yaw, roll, bob, leg, legWeight;
    float gripX, gripY, gripZ, supportX, supportY, supportZ;

    void sample(float partial, float age, float pitch) {
        float walk = mix(lastMove, move, partial);
        float sprint = mix(lastRun, run, partial);
        float stop = mix(lastBrake, brake, partial);
        float lateral = mix(lastSide, side, partial);
        float step = mix(lastPhase, phase, partial);
        float swing = (float)Math.sin(step);
        float load = swing * swing;
        float breath = (float)Math.sin(age * 0.13f) * (1 - walk);
        float lag = (float)Math.sin(step * 2 - 0.58f) * walk;
        blend = mix(lastWeight, weight, partial);
        lean = 0.035f + 0.048f * walk + (pistol ? 0.12f : 0.235f) * sprint + 0.048f * stop;
        yaw = (pistol ? 0.065f : -0.12f) * sprint + 0.055f * swing * walk;
        roll = 0.078f * lateral + 0.026f * swing * sprint;
        bob = (0.12f + 0.31f * sprint) * walk * load + 0.045f * breath;
        legWeight = sprint;
        leg = (pistol ? 0.94f : 0.84f) * swing;
        float ready = Math.max(-0.85f, Math.min(0.85f, pitch)) * (1 - 0.8f * sprint)
                + 0.014f * breath + 0.027f * lag - 0.12f * stop;
        if (pistol) {
            gripX = mix(-1.24f, -0.69f + 0.12f * swing, sprint) + ready;
            gripY = mix(-0.39f, -0.14f, sprint);
            gripZ = 0.06f + 0.05f * sprint;
            // 왼팔과 오른다리가 같은 박자로 나감
            supportX = mix(-1.18f + ready, -0.24f + 0.84f * swing, sprint);
            supportY = mix(0.42f, 0.10f, sprint);
            supportZ = -0.08f;
        } else {
            gripX = mix(-1.32f, -0.87f, sprint) + ready;
            gripY = -0.25f - 0.34f * sprint + 0.045f * walk * swing;
            gripZ = 0.055f + 0.19f * sprint;
            supportX = gripX - 0.085f - 0.16f * sprint;
            supportY = 0.48f + 0.13f * sprint + 0.045f * walk * swing;
            supportZ = -0.10f - 0.1f * sprint;
        }
    }
}
