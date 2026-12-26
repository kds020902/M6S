"""One-off: the rappel sounds cut from the user's R6 clip (ref/rappel_snd/out, tools/make_rappel_sounds.py): the hook-on,
a step per foot contact, the fast drop's loop, the window entry (the CRASH seat retimed so its crash lands at 0.80 s)."""
import shutil

ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"
SND = ROOT + "src/main/resources/assets/m6s/sounds/"
for n in ["rappel_hook", "rappel_move", "rappel_entry"] + [f"rappel_step{i}" for i in range(1, 6)]:
    shutil.copyfile(ROOT + f"ref/rappel_snd/out/{n}.ogg", SND + f"{n}.ogg")


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "M6S.java", [
    ("""    public static final RegistryObject<SoundEvent> DRONE_WHIRR = sound("drone_whirr");""",
     """    public static final RegistryObject<SoundEvent> DRONE_WHIRR = sound("drone_whirr");
    public static final RegistryObject<SoundEvent> RAPPEL_HOOK = sound("rappel_hook");
    public static final RegistryObject<SoundEvent> RAPPEL_STEP = sound("rappel_step");
    public static final RegistryObject<SoundEvent> RAPPEL_MOVE = sound("rappel_move");
    public static final RegistryObject<SoundEvent> RAPPEL_ENTRY = sound("rappel_entry");"""),
])
patch(J + "rappel/Rappel.java", [
    ("""        if (over != null) {
            level.playSound(null, over.x, over.y, over.z, SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 1f, 0.9f);   // over the sill
        } else if (fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
        } else {
            level.playSound(null, p.getX(), p.getY() + 1.5, p.getZ(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 1f, 0.7f);
            seat.onCaught = () -> level.playSound(null, anchor.x, anchor.y, anchor.z, SoundEvents.CHAIN_HIT, SoundSource.PLAYERS, 1f, 1.3f);
        }
        level.addFreshEntity(seat);
        p.startRiding(seat, true);
        level.playSound(null, anchor.x, anchor.y, anchor.z, SoundEvents.TRIPWIRE_ATTACH, SoundSource.PLAYERS, 1f, 0.8f);
        level.playSound(null, anchor.x, anchor.y, anchor.z, SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.8f, 1.2f);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1f, 1f);""",
     """        if (over == null && fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
        }
        level.addFreshEntity(seat);
        p.startRiding(seat, true);
        // the hook-on (the throw and the hook's bite from below, at CAUGHT, 0.3 s in; the clip-on otherwise), for everyone near
        level.playSound(null, p.getX(), p.getY() + 1.2, p.getZ(), M6S.RAPPEL_HOOK.get(), SoundSource.PLAYERS, 1f, 1f);"""),
    ("""        level.playSound(null, from.x, from.y + 1, from.z, SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 1f, 0.6f);
""", """        // the swing's sound is each client's (RappelSound: m6s:rappel_entry, timed to the seat)
"""),
])
patch(J + "client/RappelPose.java", [
    ("""    /** a foot meets the wall (the rappel sounds hook in here) */
    static void contact(Player p, float loud) {
    }""", """    /** a foot meets the wall */
    static void contact(Player p, float loud) {
        RappelSound.step(p, loud);
    }"""),
    ("""            if (!seat) {
                // a foot on the wall: each bounce's landing going down, each step climbing or sideways""",
     """            RappelSound.slide(p, seat ? 0 : s.fast);
            if (!seat) {
                // a foot on the wall: each bounce's landing going down, each step climbing or sideways"""),
])
patch(J + "client/RappelClient.java", [
    ("""        if (!mc.isPaused()) {
            RappelPose.tick(mc);
        }""", """        if (!mc.isPaused()) {
            RappelPose.tick(mc);
            RappelSound.tick(mc);
        }"""),
])
patch(J + "rappel/RappelSeat.java", [
    ("""    public static final int CRASH_TICKS = 18, BOUNCE_TICKS = 21, ABOVE_TICKS = 16, BELOW_TICKS = 18, CLIMB_TICKS = 14, LEAN_TICKS = 14;""",
     """    public static final int CRASH_TICKS = 21, BOUNCE_TICKS = 21, ABOVE_TICKS = 16, BELOW_TICKS = 18, CLIMB_TICKS = 14, LEAN_TICKS = 14;"""),
    ("""    /** the shared motion, in ticks: push off until PUSHED, swing in until CONTACT (the glass bursts, or the barricade is hit) */
    public static final int PUSHED = 6, CONTACT = 12;
    /** a crash: the feet in the window opening at this tick, landed at CRASH_TICKS */
    private static final int THROUGH = 13;""", """    /** the shared motion, in ticks: push off until PUSHED, swing in until CONTACT (the glass bursts, or the barricade is hit) */
    public static final int PUSHED = 6, CONTACT = 12;
    /**
     * a crash runs a little longer, to m6s:rappel_entry (its swing out 0.05-0.4 s, its crash in at 0.80 s): pushed off
     * by CRASH_PUSHED, the glass bursts at CRASH_CONTACT, the feet in the opening at THROUGH (0.80 s), landed at CRASH_TICKS
     */
    private static final int CRASH_PUSHED = 8, CRASH_CONTACT = 15, THROUGH = 16;

    private int pushed() {
        return kind() == CRASH ? CRASH_PUSHED : PUSHED;
    }

    private int contact() {
        return kind() == CRASH ? CRASH_CONTACT : CONTACT;
    }"""),
    ("""        float k0 = Mth.clamp(ticks, 0, duration());
        if (k0 < PUSHED) {
            return from.lerp(out, easeOut(k0 / PUSHED));
        }
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k0 < swingEnd) {
            float k = (k0 - PUSHED) / (swingEnd - PUSHED);""", """        float k0 = Mth.clamp(ticks, 0, duration());
        int pushed = pushed();
        if (k0 < pushed) {
            return from.lerp(out, easeOut(k0 / pushed));
        }
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k0 < swingEnd) {
            float k = (k0 - pushed) / (swingEnd - pushed);"""),
    ("""        if (k < PUSHED) {
            return 25 * k / PUSHED;
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return 25 + 45 * (k - PUSHED) / (swingEnd - PUSHED);
        }""", """        int pushed = pushed();
        if (k < pushed) {
            return 25 * k / pushed;
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return 25 + 45 * (k - pushed) / (swingEnd - pushed);
        }"""),
    ("""        if (k < PUSHED) {
            return -14 * easeOut(k / PUSHED);
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return -14 + 34 * (k - PUSHED) / (swingEnd - PUSHED);
        }""", """        int pushed = pushed();
        if (k < pushed) {
            return -14 * easeOut(k / pushed);
        }
        boolean crash = kind() == CRASH;
        int swingEnd = crash ? THROUGH : CONTACT;
        if (k < swingEnd) {
            return -14 + 34 * (k - pushed) / (swingEnd - pushed);
        }"""),
    ("""            if (!broke && onBreak != null && tickCount >= CONTACT) {""", """            if (!broke && onBreak != null && tickCount >= contact()) {"""),
])
patch(ROOT + "tools/make_siege_assets.py", [
    ('''    "drone_whirr": {"subtitle": "subtitles.m6s.drone_whirr", "sounds": [{"name": f"{NS}:drone_whirr", "attenuation_distance": 12}]},
})''', '''    "drone_whirr": {"subtitle": "subtitles.m6s.drone_whirr", "sounds": [{"name": f"{NS}:drone_whirr", "attenuation_distance": 12}]},
    # rappel, cut from the user's R6 clip by tools/make_rappel_sounds.py
    "rappel_hook": {"subtitle": "subtitles.m6s.rappel_hook", "sounds": [{"name": f"{NS}:rappel_hook", "attenuation_distance": 16}]},
    "rappel_step": {"subtitle": "subtitles.m6s.rappel_step", "sounds": [{"name": f"{NS}:rappel_step{i}", "attenuation_distance": 16}
                                                                       for i in range(1, 6)]},
    "rappel_move": {"subtitle": "subtitles.m6s.rappel_move", "sounds": [{"name": f"{NS}:rappel_move", "attenuation_distance": 16}]},
    "rappel_entry": {"subtitle": "subtitles.m6s.rappel_entry", "sounds": [{"name": f"{NS}:rappel_entry", "attenuation_distance": 24}]},
})'''),
    ('''    "subtitles.m6s.drone_whirr": ("Drone whirs", "드론 모터 소리"),''', '''    "subtitles.m6s.drone_whirr": ("Drone whirs", "드론 모터 소리"),
    "subtitles.m6s.rappel_hook": ("Rappel rope hooks on", "레펠 로프가 걸림"),
    "subtitles.m6s.rappel_step": ("Boots on the wall", "벽을 딛는 발소리"),
    "subtitles.m6s.rappel_move": ("Rappel rope runs fast", "레펠 로프가 빠르게 풀림"),
    "subtitles.m6s.rappel_entry": ("Rappel swings in", "레펠로 창문 돌입"),'''),
])
print("rappel sounds wired")
