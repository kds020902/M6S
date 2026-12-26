"""One-off (group 3): R6's rappel breach. A swing at a barricaded window (the bounce) whose barricade is blown before
the contact (the breach charge on it set off from the rope) goes on in through the opening instead: the seat turns
into BREACH_IN, the same path up to the contact, then on in and down inside as a crash lands."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "rappel/RappelSeat.java", [
    (""" * leaning out of a window or over a ledge's rim, up onto the sill, out over it and down onto the wall (14).
 * The server's seat is the truth: it breaks the window and lets the player off (onBreak / onDone).
 */""", """ * leaning out of a window or over a ledge's rim, up onto the sill, out over it and down onto the wall (14).
 * R6's rappel breach: a bounce whose barricade is blown before the contact (a breach charge on it, set off from the
 * rope) turns into BREACH_IN, the same swing up to the contact and then on in through the opening and down inside.
 * The server's seat is the truth: it breaks the window and lets the player off (onBreak / onDone).
 */"""),
    ("""    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4, LEAN_OUT = 5;""",
     """    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4, LEAN_OUT = 5, BREACH_IN = 6;"""),
    ("""    private int contact() {
        return kind() == CRASH ? CRASH_CONTACT : CONTACT;
    }""", """    private int contact() {
        return kind() == CRASH ? CRASH_CONTACT : CONTACT;
    }

    /** a swing at a window (in through it, off its barricade, or in after blowing it), not a start or end of the rope */
    public boolean swing() {
        int k = kind();
        return k == CRASH || k == BOUNCE || k == BREACH_IN;
    }

    /** going in through the window: a crash, or a bounce whose barricade was blown in time */
    public boolean entering() {
        return kind() == CRASH || kind() == BREACH_IN;
    }

    /** 0..1 of the move when the feet go through the opening (the rope is let go) */
    public float through() {
        return kind() == CRASH ? 0.72f : (CONTACT + 1) / (float) BOUNCE_TICKS;
    }"""),
    ("""    /** server: what to break, and who rides */
    Runnable onBreak;
    Runnable onDone;
    Runnable onCaught;
    boolean broke;""", """    /** server: what to break, and who rides */
    Runnable onBreak;
    Runnable onDone;
    Runnable onCaught;
    boolean broke;
    /** server, a bounce: whether its barricade still holds; when it stops before the contact, these take over */
    java.util.function.BooleanSupplier barred;
    Runnable inBreak;
    Runnable inDone;"""),
    ("""            case BOUNCE -> BOUNCE_TICKS;""", """            case BOUNCE, BREACH_IN -> BOUNCE_TICKS;"""),
    ("""        if (kind() >= START_ABOVE) {
            return move(Mth.clamp(ticks, 0, duration()), from, entry, land, n);
        }""", """        if (!swing()) {
            return move(Mth.clamp(ticks, 0, duration()), from, entry, land, n);
        }"""),
    ("""        if (crash) {
            float k = (k0 - THROUGH) / (CRASH_TICKS - THROUGH);
            Vec3 h = entry.lerp(land, easeOut(k));
            return new Vec3(h.x, Mth.lerp(k * k, entry.y, land.y), h.z);
        }""", """        if (crash) {
            float k = (k0 - THROUGH) / (CRASH_TICKS - THROUGH);
            Vec3 h = entry.lerp(land, easeOut(k));
            return new Vec3(h.x, Mth.lerp(k * k, entry.y, land.y), h.z);
        }
        if (kind() == BREACH_IN) {   // the boards blew mid-swing: on in through the opening and down inside
            float k = (k0 - CONTACT) / (BOUNCE_TICKS - CONTACT);
            Vec3 h = hit.lerp(land, easeOut(k));
            return new Vec3(h.x, Mth.lerp(k * k, hit.y, land.y), h.z);
        }"""),
    ("""        return crash ? 20 * (1 - u) + 10 * (float) Math.sin(u * Math.PI) : 20 * (1 - u) - 12 * (float) Math.sin(u * Math.PI) * (1 - u);""",
     """        return kind() != BOUNCE ? 20 * (1 - u) + 10 * (float) Math.sin(u * Math.PI) : 20 * (1 - u) - 12 * (float) Math.sin(u * Math.PI) * (1 - u);"""),
    ("""        return (kind() >= START_ABOVE ? 3 : 6) * (float) Math.sin(progress(partial) * Math.PI * 2);""",
     """        return (swing() ? 6 : 3) * (float) Math.sin(progress(partial) * Math.PI * 2);"""),
    ("""            if (getPassengers().isEmpty() && tickCount > 2) {
                discard();
                return;
            }""", """            if (getPassengers().isEmpty() && tickCount > 2) {
                discard();
                return;
            }
            if (kind() == BOUNCE && barred != null && tickCount < CONTACT && !barred.getAsBoolean()) {   // blown in time: in we go
                entityData.set(KIND, BREACH_IN);
                onBreak = inBreak;
                onDone = inDone;
            }"""),
])

R = J + "rappel/Rappel.java"
s = open(R, encoding="utf-8").read()
a = s.index("        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, w.barred")
b = s.index("        level.addFreshEntity(seat);\n        p.startRiding(seat, true);", a)
assert s.count("w.barred ? RappelSeat.BOUNCE") == 1
s = s[:a] + """        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, w.barred ? RappelSeat.BOUNCE : RappelSeat.CRASH, out, p.position(),
                w.entry, w.land);
        Vec3 from = p.position();
        Runnable inBreak = () -> {     // in through it: the glass bursts, what is left of boards goes
            boolean glass = false;
            for (BlockPos c : w.breaks) {
                BlockState s = level.getBlockState(c);
                if (s.getBlock() instanceof BarricadeBlock) {
                    Breakables.destroy(level, c);     // the whole barricade, with its break sound
                } else if (RappelGeo.glass(s)) {
                    level.destroyBlock(c, false);
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5,
                            12, 0.3, 0.3, 0.3, 0.15);
                    glass = true;
                }
            }
            if (glass) {
                level.playSound(null, w.entry.x, w.entry.y + 1, w.entry.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.5f, 0.9f);
            }
        };
        Runnable inDone = () -> {      // landed inside, off the rope
            p.stopRiding();
            seat.discard();
            detach(p, Vec3.ZERO, false);
            p.connection.teleport(w.land.x, w.land.y, w.land.z, p.getYRot(), p.getXRot());
            p.setDeltaMovement(Vec3.atLowerCornerOf(out.getOpposite().getNormal()).scale(0.15));
            p.hurtMarked = true;
        };
        if (w.barred) {
            seat.onBreak = () -> {
                BlockPos b = w.breaks.isEmpty() ? BlockPos.containing(w.entry) : w.breaks.get(0);
                level.playSound(null, b, M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.3f, 0.8f);   // no damage to it
                tell(p, "barricaded");
            };
            seat.onDone = () -> {
                p.stopRiding();
                seat.discard();
                if (SERVER.containsKey(p.getUUID())) {
                    p.connection.teleport(from.x, from.y, from.z, p.getYRot(), p.getXRot());
                }
            };
            // R6's rappel breach: the breach charge on the boards set off mid-swing, and the swing carries on in
            seat.barred = () -> w.breaks.stream().anyMatch(c -> level.getBlockState(c).getBlock() instanceof BarricadeBlock
                    && level.getBlockState(c).getValue(BreakableBlock.CRACK) < 2);
            seat.inBreak = inBreak;
            seat.inDone = inDone;
        } else {
            seat.onBreak = inBreak;
            seat.onDone = inDone;
        }
""" + s[b:]
open(R, "w", encoding="utf-8").write(s)
print("rappel breach-in patched")
