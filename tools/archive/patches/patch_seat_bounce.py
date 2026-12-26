"""One-off: one motion for both entries. The push-off and swing-in are shared, timed in ticks; at the moment of contact
(tick 12, when the glass bursts on a crash) a crash carries on through, a bounce rebounds off the barricade like
off a slime block: fast out, then a springy settle back onto the hanging spot (9 ticks)."""
p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/rappel/RappelSeat.java"
s = open(p, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a[:80])
    s = s.replace(a, b)


rep("""    public static final int CRASH_TICKS = 18, BOUNCE_TICKS = 12;""",
    """    public static final int CRASH_TICKS = 18, BOUNCE_TICKS = 21;
    /** the shared motion, in ticks: push off until OUT, swing in until CONTACT (the glass bursts, or the barricade is hit) */
    public static final int OUT = 6, CONTACT = 12;
    /** a crash: the feet in the window opening at this tick, landed at CRASH_TICKS */
    private static final int THROUGH = 13;""")
i = s.index("    /** where the rider's feet are at `ticks` into the move */")
j = s.index("    public float camRoll(float partial) {")
s = s[:i] + '''    /**
     * Where the rider's feet are at `ticks` into the move. Both kinds share the push off (to 1.4 out, a little up) and
     * the swing back in feet first; a crash goes on through the window opening and drops to the landing, a bounce
     * meets the barricade at CONTACT and springs back off it onto the rope.
     */
    public Vec3 feet(float ticks) {
        Vec3 from = new Vec3(entityData.get(FROM)), entry = new Vec3(entityData.get(ENTRY)), land = new Vec3(entityData.get(LAND));
        Vec3 n = Vec3.atLowerCornerOf(Direction.from3DDataValue(entityData.get(OUT)).getNormal());
        Vec3 out = from.add(n.scale(1.4)).add(0, 0.35, 0);
        boolean crash = kind() == CRASH;
        Vec3 hit = crash ? entry : entry.add(n.scale(0.35));       // the barricade's face, just outside the window
        float k0 = Mth.clamp(ticks, 0, duration());
        if (k0 < OUT) {
            return from.lerp(out, easeOut(k0 / OUT));
        }
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k0 < swingEnd) {
            float k = (k0 - OUT) / (swingEnd - OUT);
            Vec3 low = out.add(hit).scale(0.5).add(0, -0.55, 0);
            return bezier(out, low, hit, k * k);
        }
        if (crash) {
            float k = (k0 - THROUGH) / (CRASH_TICKS - THROUGH);
            Vec3 h = entry.lerp(land, easeOut(k));
            return new Vec3(h.x, Mth.lerp(k * k, entry.y, land.y), h.z);
        }
        // the rebound: fast out to 0.7 past the rope's line, then a damped spring back onto it (a small overshoot)
        float tau = (k0 - CONTACT) / (BOUNCE_TICKS - CONTACT);
        double d0 = hit.subtract(from).dot(n);
        double d;
        if (tau < 0.3f) {
            d = Mth.lerp(easeOut(tau / 0.3f), d0, 0.7);
        } else {
            double u = (tau - 0.3) / 0.7;
            d = 0.7 * (1 - u) * (1 - u) * Math.cos(2.2 * Math.PI * u);
        }
        Vec3 side = hit.subtract(n.scale(hit.subtract(from).dot(n))).lerp(from, easeOut(Math.min(1, tau * 1.6f)));
        double y = Mth.lerp(easeOut(Math.min(1, tau * 1.4f)), hit.y, from.y) + 0.12 * Math.sin(Math.PI * Math.min(1, tau * 1.6));
        return side.add(n.scale(d)).with(Direction.Axis.Y, y);
    }

    /** the rider's lean back in degrees (feet first at the window), 0 upright */
    public float lean(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        if (k < OUT) {
            return 25 * k / OUT;
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return 25 + 45 * (k - OUT) / (swingEnd - OUT);
        }
        int end = crash ? CRASH_TICKS : BOUNCE_TICKS;
        return 70 * (1 - (k - swingEnd) / (end - swingEnd));
    }

    /** first person: the view lifts as you push off, drops toward the window as you swing in, dips on landing (jolts on a bounce) */
    public float camPitch(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        if (k < OUT) {
            return -14 * easeOut(k / OUT);
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return -14 + 34 * (k - OUT) / (swingEnd - OUT);
        }
        int end = crash ? CRASH_TICKS : BOUNCE_TICKS;
        float u = (k - swingEnd) / (end - swingEnd);
        return crash ? 20 * (1 - u) + 10 * (float) Math.sin(u * Math.PI) : 20 * (1 - u) - 12 * (float) Math.sin(u * Math.PI) * (1 - u);
    }

''' + s[j:]
rep("""            if (!broke && onBreak != null && tickCount >= (kind() == CRASH ? 9 : 8)) {""",
    """            if (!broke && onBreak != null && tickCount >= CONTACT) {""")
rep(""" * window (the glass bursts just before the feet get there) and land inside in a crouch, 18 ticks (0.9 s); or, at a
 * barricade that still holds, swing in, hit it and swing back to where the rope hung, 12 ticks.""",
    """ * window (the glass bursts just before the feet get there, at CONTACT) and land inside in a crouch, 18 ticks (0.9 s);
 * or, at a barricade that still holds, the same push off and swing in, then at CONTACT a rebound off it like off a
 * slime block, out and springing back onto the rope, 21 ticks.""")
open(p, "w", encoding="utf-8").write(s)

p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/rappel/Rappel.java"
s = open(p, encoding="utf-8").read()
rep("""                level.playSound(null, b, M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.3f, 0.8f);
                tell(p, "barricaded");""", """                level.playSound(null, b, M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.3f, 0.8f);   // no damage to it
                level.playSound(null, b, SoundEvents.SLIME_BLOCK_HIT, SoundSource.PLAYERS, 1f, 0.8f);
                level.playSound(null, b, SoundEvents.SLIME_SQUISH, SoundSource.PLAYERS, 0.8f, 1f);
                tell(p, "barricaded");""")
open(p, "w", encoding="utf-8").write(s)
print("bounce patched")
