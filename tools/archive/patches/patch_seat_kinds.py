"""One-off: the rappel's start and end as seat motions too: over the roof edge onto the wall, the grapple thrown up and
the pull up off the ground, and the climb over the edge at the top."""
p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/rappel/RappelSeat.java"
s = open(p, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a[:80])
    s = s.replace(a, b)


rep("""    public static final int CRASH = 0, BOUNCE = 1;
    public static final int CRASH_TICKS = 18, BOUNCE_TICKS = 21;""", """    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4;
    public static final int CRASH_TICKS = 18, BOUNCE_TICKS = 21, ABOVE_TICKS = 16, BELOW_TICKS = 18, CLIMB_TICKS = 14;
    /** from the roof: at the edge (back to the drop) by this tick, then over and down onto the wall */
    public static final int AT_EDGE = 5;
    /** from below: the grapple is in the air until this tick, then it catches and the rope pulls the player up */
    public static final int CAUGHT = 6;
    /** the climb: hands on the edge and pulled up by this tick, then a leg over and onto the roof */
    public static final int PULLED = 6;""")
rep("""    public int duration() {
        return kind() == CRASH ? CRASH_TICKS : BOUNCE_TICKS;
    }""", """    public int duration() {
        return switch (kind()) {
            case CRASH -> CRASH_TICKS;
            case BOUNCE -> BOUNCE_TICKS;
            case START_ABOVE -> ABOVE_TICKS;
            case START_BELOW -> BELOW_TICKS;
            default -> CLIMB_TICKS;
        };
    }

    /** the rope's tie on the edge (START_BELOW: where the thrown grapple flies to) */
    public Vec3 target() {
        return new Vec3(entityData.get(LAND));
    }

    private static float easeInOut(float x) {
        return x * x * (3 - 2 * x);
    }

    /** the start and end motions: FROM where they stand, ENTRY the next point, LAND the end (see each kind) */
    private Vec3 move(float k, Vec3 from, Vec3 entry, Vec3 land, Vec3 n) {
        switch (kind()) {
            case START_ABOVE -> {        // FROM on the roof, LAND at the edge, ENTRY the hanging spot below it
                if (k < AT_EDGE) {
                    return from.lerp(land, easeInOut(k / AT_EDGE));
                }
                float u = (k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE);
                return bezier(land, land.add(n.scale(0.55)).add(0, 0.2, 0), entry, easeOut(u));
            }
            case START_BELOW -> {        // FROM on the ground, ENTRY the hanging spot 1.5 up (LAND is the grapple's tie)
                if (k < CAUGHT) {
                    return from;
                }
                return from.lerp(entry, easeInOut((k - CAUGHT) / (BELOW_TICKS - CAUGHT)));
            }
            default -> {                 // CLIMB: FROM at the top of the rope, ENTRY just over the edge, LAND on the roof
                Vec3 up = new Vec3(from.x, entry.y - 0.45, from.z);
                if (k < PULLED) {
                    return from.lerp(up, easeInOut(k / PULLED));
                }
                float u = (k - PULLED) / (CLIMB_TICKS - PULLED);
                return bezier(up, entry.add(0, 0.35, 0), land, easeInOut(u));
            }
        }
    }""")
rep("""        Vec3 n = Vec3.atLowerCornerOf(Direction.from3DDataValue(entityData.get(OUT)).getNormal());
        Vec3 out = from.add(n.scale(1.4)).add(0, 0.35, 0);
        boolean crash = kind() == CRASH;""", """        Vec3 n = Vec3.atLowerCornerOf(Direction.from3DDataValue(entityData.get(OUT)).getNormal());
        if (kind() >= START_ABOVE) {
            return move(Mth.clamp(ticks, 0, duration()), from, entry, land, n);
        }
        Vec3 out = from.add(n.scale(1.4)).add(0, 0.35, 0);
        boolean crash = kind() == CRASH;""")
rep("""    public float lean(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        if (k < PUSHED) {""", """    public float lean(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        switch (kind()) {
            case START_ABOVE -> {       // back to the drop, leaning out over it onto the rope
                return k < AT_EDGE ? 10 * k / AT_EDGE : 10 + 25 * (float) Math.sin(Math.PI * (k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE)) + 0 * k;
            }
            case START_BELOW -> {
                return k < CAUGHT ? 0 : 20 * (float) Math.sin(Math.PI * 0.5 * (k - CAUGHT) / (BELOW_TICKS - CAUGHT));
            }
            case CLIMB -> {             // over the edge chest first, a leg swung up
                return k < PULLED ? 5 * k / PULLED : -40 * (float) Math.sin(Math.PI * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }
            default -> {
            }
        }
        if (k < PUSHED) {""")
rep("""    public float camPitch(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        if (k < PUSHED) {""", """    public float camPitch(float partial) {
        float k = Mth.clamp(tickCount + partial, 0, duration());
        switch (kind()) {
            case START_ABOVE -> {       // looking down the wall as you go over, then level on the rope
                return k < AT_EDGE ? 18 * k / AT_EDGE : 18 * (1 - (k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE)) + 8;
            }
            case START_BELOW -> {       // up after the grapple, then down as the rope takes you
                return k < CAUGHT ? -28 * easeOut(k / CAUGHT) : -28 * (1 - easeInOut((k - CAUGHT) / (BELOW_TICKS - CAUGHT)));
            }
            case CLIMB -> {             // up at the edge, then forward over it
                return k < PULLED ? -15 * k / PULLED : -15 + 40 * (float) Math.sin(Math.PI * 0.5 * (k - PULLED) / (CLIMB_TICKS - PULLED))
                        * (1 - 0.6f * (k - PULLED) / (CLIMB_TICKS - PULLED));
            }
            default -> {
            }
        }
        if (k < PUSHED) {""")
rep("""    public float camRoll(float partial) {
        return 6 * (float) Math.sin(progress(partial) * Math.PI * 2);
    }""", """    public float camRoll(float partial) {
        return (kind() >= START_ABOVE ? 3 : 6) * (float) Math.sin(progress(partial) * Math.PI * 2);
    }""")
rep(""" * slime block, out and springing back onto the rope, 21 ticks. The server's seat is
 * the truth: it breaks the window and lets the player off (Rappel.swingTick / swingDone).""", """ * slime block, out and springing back onto the rope, 21 ticks. The rope's start and end ride it too: from the roof,
 * back to the drop, over the edge and down onto the wall (16 ticks); from below, the grapple thrown up to the edge
 * and the pull up off the ground (18); the climb at the top, pulled up to the edge and over onto the roof (14).
 * The server's seat is the truth: it breaks the window and lets the player off (onBreak / onDone).""")
open(p, "w", encoding="utf-8").write(s)
print("seat kinds")
