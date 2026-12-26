"""One-off (user: "하드브리쳐 작동 시간은 전과 같이"): the hard breach, once its detonator is pressed, burns as the old
one did from placing: m6s:hard_breach in full from the press (the sizzle, its burst at 2.93 s), the far-side cut line
burning for HARD_FUSE (59) ticks, then the steel-cutting hole, with no m6s:breach_blast on top. The soft breach keeps
its 0.3 s and breach_blast."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/ChargeEntity.java", [
    (""" * HARD (hard breacher): waits for its detonator too; on the press the thermite flashes through for {@link #TRIGGER}
 * ticks, then the same hole through anything, steel included.""",
     """ * HARD (hard breacher): waits for its detonator too; on the press the thermite burns through as it always did (the
 * user's m6s:hard_breach from the press, {@link #HARD_FUSE} ticks), then the same hole through anything, steel included."""),
    ("""    /** set off: {@link #TRIGGER} ticks to the bang */
    public static final int SET_OFF = 2;
    /** the detonator's press to the bang (R6: the click, about 0.3 s, the boom) */
    public static final int TRIGGER = 6;""", """    /** set off: {@link #TRIGGER} ticks to the bang (the hard breach {@link #HARD_FUSE}) */
    public static final int SET_OFF = 2;
    /** the detonator's press to the bang (R6: the click, about 0.3 s, the boom) */
    public static final int TRIGGER = 6;
    /** the hard breach's sound bursts 2.93 s after the press; that is when the wall goes */
    public static final int HARD_FUSE = 59;"""),
    ("""    /** the press reached it: the bang in TRIGGER ticks (a beep, or the thermite's crackle, meanwhile; placeholders) */
    private void setOff(ServerLevel level) {
        entityData.set(STATE, SET_OFF);
        fuse = TRIGGER;
        setOffTick = tickCount;
        if (kind() == Kind.HARD) {
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.2f, 1.5f);
        } else {""", """    /**
     * The press reached it: the soft breach's bang in TRIGGER ticks (a beep meanwhile, placeholder); the hard breach
     * burns HARD_FUSE ticks to the user's thermite, its burst the bang (nothing stops it now).
     */
    private void setOff(ServerLevel level) {
        entityData.set(STATE, SET_OFF);
        fuse = kind() == Kind.HARD ? HARD_FUSE : TRIGGER;
        setOffTick = tickCount;
        if (kind() == Kind.HARD) {
            level.playSound(null, getX(), getY(), getZ(), M6S.HARD_BREACH.get(), SoundSource.PLAYERS, 1.6f, 1f);
        } else {"""),
    ("""            if (kind() == Kind.HARD) {   // the thermite flashing through
                level.sendParticles(ParticleTypes.LAVA, getX(), getY(), getZ(), 3, 0.2, 0.25, 0.2, 0.0);
                level.sendParticles(ParticleTypes.FLAME, getX(), getY(), getZ(), 8, 0.3, 0.4, 0.3, 0.02);
                farSide(level);
            }""", """            if (kind() == Kind.HARD) {   // the thermite burning through
                level.sendParticles(ParticleTypes.LAVA, getX(), getY(), getZ(), 2, 0.15, 0.15, 0.15, 0.0);
                level.sendParticles(ParticleTypes.FLAME, getX(), getY(), getZ(), 4, 0.2, 0.3, 0.2, 0.01);
                farSide(level);
            }"""),
    ("""    /** 0..1 of the hard breach's flash through the wall once set off (the client draws the far-side cut line by it) */
    public float burn(float partialTick) {
        return state() != SET_OFF ? 0 : Math.max(0, Math.min(1f, (tickCount - setOffTick + partialTick) / TRIGGER));
    }

    /**
     * Thermite seen from the defenders' side in the flash before the bang: sparks, lava and smoke spitting out of
     * the far face along the cut line burning through (the glowing line itself is drawn by GadgetRenderer).
     */
    private void farSide(ServerLevel level) {
        Direction face = face();
        Vec3 far = farCentre(position(), face).subtract(face.getStepX() * 0.06, face.getStepY() * 0.06, face.getStepZ() * 0.06);
        Vec3[] uv = planeAxes(face);
        double[] r = holeRect(position(), face);
        float b = Math.max(0.15f, burn(0));
        for (int i = 0; i < 4; i++) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.LAVA, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
            level.sendParticles(ParticleTypes.SMALL_FLAME, p.x, p.y, p.z, 2, 0.03, 0.03, 0.03, 0.01);
            level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0.01);
        }
        if (tickCount % 2 == 0) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.FALLING_LAVA, p.x, p.y, p.z, 2, 0.05, 0.0, 0.05, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 1, 0.1, 0.1, 0.1, 0.005);
        }
    }""", """    /** 0..1 of the hard breach's burn once set off (the client draws the far-side cut line by it) */
    public float burn(float partialTick) {
        return state() != SET_OFF ? 0 : Math.max(0, Math.min(1f, (tickCount - setOffTick + partialTick) / HARD_FUSE));
    }

    /**
     * Thermite seen from the defenders' side: sparks, lava drips and smoke spitting out of the far face along the
     * cut line that is burning through (the glowing line itself is drawn by GadgetRenderer).
     */
    private void farSide(ServerLevel level) {
        if (tickCount % 2 != 0) {
            return;
        }
        Direction face = face();
        Vec3 far = farCentre(position(), face).subtract(face.getStepX() * 0.06, face.getStepY() * 0.06, face.getStepZ() * 0.06);
        Vec3[] uv = planeAxes(face);
        double[] r = holeRect(position(), face);
        float b = burn(0);
        for (int i = 0; i < 2; i++) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.LAVA, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
            level.sendParticles(ParticleTypes.SMALL_FLAME, p.x, p.y, p.z, 2, 0.03, 0.03, 0.03, 0.01);
            level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0.01);
        }
        if (tickCount % 6 == 0) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));
            level.sendParticles(ParticleTypes.FALLING_LAVA, p.x, p.y, p.z, 2, 0.05, 0.0, 0.05, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 1, 0.1, 0.1, 0.1, 0.005);
        }
        if (tickCount % 12 == 0) {
            level.playSound(null, far.x, far.y, far.z, SoundEvents.LAVA_POP, SoundSource.PLAYERS, 0.8f, 0.7f);
        }
    }"""),
    ("""            case BREACH -> {
                openHole(level, false, 2);
                effects(level, position(), true);
                blast(level, 1.5, 4.5, 0.5f);
                discard();
            }
            case HARD -> {
                openHole(level, true, 3);
                effects(level, position(), true);
                blast(level, 1.5, 5.0, 0.5f);
                discard();
            }""", """            case BREACH -> {
                openHole(level, false, 2);
                effects(level, position(), true, true);
                blast(level, 1.5, 4.5, 0.5f);
                discard();
            }
            case HARD -> {
                openHole(level, true, 3);
                effects(level, position(), true, false);   // the bang is in its own sound, playing since the press
                blast(level, 1.5, 5.0, 0.5f);
                discard();
            }"""),
    ("""    /** smoke and the user's breach blast (both breach charges) */
    private static void effects(ServerLevel level, Vec3 c, boolean big) {
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, big ? 30 : 10, 0.6, 0.6, 0.6, 0.02);
        level.playSound(null, c.x, c.y, c.z, M6S.BREACH_BLAST.get(), SoundSource.PLAYERS, 2f, 1f);
    }""", """    /** smoke and (loud) the user's breach blast (the hard breach's own sound has its burst) */
    private static void effects(ServerLevel level, Vec3 c, boolean big, boolean loud) {
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, big ? 30 : 10, 0.6, 0.6, 0.6, 0.02);
        if (loud) {
            level.playSound(null, c.x, c.y, c.z, M6S.BREACH_BLAST.get(), SoundSource.PLAYERS, 2f, 1f);
        }
    }"""),
])

patch(J + "client/GadgetRenderer.java", [
    ("""        if (c.kind() == ChargeEntity.Kind.HARD && c.state() == ChargeEntity.SET_OFF) {   // the flash through once set off""",
     """        if (c.kind() == ChargeEntity.Kind.HARD && c.state() == ChargeEntity.SET_OFF) {   // burning through once set off"""),
    (""" * detonator, Thermite's big frame of canisters), mines as their item on the floor. A hard breach set off also
 * shows its cut line glowing on the far side of the wall, spreading as it flashes through.""",
     """ * detonator, Thermite's big frame of canisters), mines as their item on the floor. A hard breach set off also
 * shows its cut line glowing on the far side of the wall, spreading as it burns through."""),
])
print("hard breach burn restored")
