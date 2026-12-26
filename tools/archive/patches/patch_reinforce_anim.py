"""One-off: the wall reinforcement's deploy after R6's first person: lifted from the wall's foot by its top rail, pushed
the rest of the way up with the palms, then the central lever pulled left and pushed up (the lock); first person, the
arms do it with the view tipped down at the start; others see the same with the arms."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/client/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "DeployClient.java", [
    ("""    /** shares of the 2 s reinforcement: m6s:reinforce_deploy's slam is at tick 4 (PLACED), its clank at tick 30 (LOCK) */
    public static final float PLACED = 0.1f, RISE_FROM = 0.2f, RISE_TO = 0.62f, LOCK = 0.75f;""",
     """    /** shares of the 2 s reinforcement: m6s:reinforce_deploy's slam is at tick 4 (PLACED), its clank at tick 30 (LOCK) */
    public static final float PLACED = 0.1f, RISE_FROM = 0.2f, RISE_TO = 0.62f, LOCK = 0.75f;
    /**
     * the wall, after R6's first person: the hands on the top rail at the foot of the wall by GRIP and lifting it with
     * them to HALF (half way up), then the palms pushing it the rest of the way to TOP; the main hand on the lever at
     * LEVER, pulled left by PULLED, pushed up to LOCK (the lock); the lever drops back to rest by SETTLED
     */
    public static final float GRIP = 0.15f, HALF = 0.38f, TOP = 0.58f, LEVER = 0.62f, PULLED = 0.68f, SETTLED = 0.85f;"""),
    ("""        ACTIVE.put(m.entityId(), new Deploy(m.entityId(), m.kind(), m.cells(), m.dir(), now, m.duration()));
        if (local && savedCamera == null && mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {""",
     """        ACTIVE.put(m.entityId(), new Deploy(m.entityId(), m.kind(), m.cells(), m.dir(), now, m.duration()));
        // the wall is done in first person, as in R6 (the arms and the view follow the panel); the floor in third
        if (local && m.kind() == Deploys.Kind.FLOOR && savedCamera == null && mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {"""),
    ("""    /** The folded reinforcement has left the entity's hands: it stands at the wall (or lies on the floor). */""",
     """    /** how far up the wall's panel is (0 at the foot, 1 at the top): lifted with the hands to half way, then pushed */
    public static float wallRise(float t) {
        return t < HALF ? 0.5f * easeInOut((t - GRIP) / (HALF - GRIP)) : 0.5f + 0.5f * easeOut((t - HALF) / (TOP - HALF));
    }

    /** the lever (degrees about its pivot, 90 up): up while the panel rises, pulled left down, pushed up to the lock, back to rest */
    public static float leverAngle(float t) {
        if (t < LEVER) {
            return 90;
        }
        if (t < PULLED) {
            return 90 + (LEVER_REST - 90) * easeInOut((t - LEVER) / (PULLED - LEVER));
        }
        if (t < LOCK) {
            return LEVER_REST + (35 - LEVER_REST) * easeInOut((t - PULLED) / (LOCK - PULLED));
        }
        return 35 + (LEVER_REST - 35) * easeInOut((t - LOCK) / (SETTLED - LOCK));
    }

    /** First person, the wall: the view tipped down to the foot of the wall as the unit goes down, back to the player's own by the lever. */
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()
                || kind(mc.player) != Deploys.Kind.WALL) {
            return;
        }
        float t = progress(mc.player, (float) event.getPartialTick());
        if (t < 0) {
            return;
        }
        float w = t < GRIP ? easeOut(t / PLACED) : 1 - easeInOut((t - GRIP) / (LEVER - GRIP));
        event.setPitch(event.getPitch() + 20 * w);
    }

    /** The folded reinforcement has left the entity's hands: it stands at the wall (or lies on the floor). */"""),
    ("""        double drop = t < PLACED ? 0.6 * (1 - (t / PLACED) * (t / PLACED)) : 0;   // falls from the hands
        double rise = (1 - easeOut((t - RISE_FROM) / (RISE_TO - RISE_FROM)) * keep) * (maxY - minY + 1);
        float angle = 90 + (LEVER_REST - 90) * easeInOut((t - RISE_TO) / (LOCK - RISE_TO));""",
     """        double drop = t < PLACED ? 0.6 * (1 - (t / PLACED) * (t / PLACED)) : 0;   // falls from the hands
        double rise = (1 - wallRise(t) * keep) * (maxY - minY + 1);
        float angle = leverAngle(t);"""),
    ("""            if (t <= RISE_FROM || keep <= 0) {
                continue;
            }""", """            if (t <= GRIP || keep <= 0) {
                continue;
            }"""),
    ("""     * The wall: the base drops to the floor, the slats come up out of it (the part still below the floor is hidden
     * by the floor), the lever swings down from straight up, the anchors seat and their tips show on the far side.""",
     """     * The wall: the base drops to the floor, the slats come up out of it (the part still below the floor is hidden
     * by the floor) lifted by the top rail and pushed (wallRise), the lever is pulled left and pushed up (leverAngle),
     * the anchors seat and their tips show on the far side."""),
    ("""    private static float easeOut(float x) {
        x = clamp01(x);
        return 1 - (1 - x) * (1 - x);
    }

    private static float easeInOut(float x) {""", """    static float easeOut(float x) {
        x = clamp01(x);
        return 1 - (1 - x) * (1 - x);
    }

    static float easeInOut(float x) {"""),
])
s = open(J + "DeployClient.java", encoding="utf-8").read()
if "import net.minecraftforge.client.event.ViewportEvent;" not in s:
    s = s.replace("import net.minecraftforge.client.event.RenderHandEvent;",
                  "import net.minecraftforge.client.event.RenderHandEvent;\nimport net.minecraftforge.client.event.ViewportEvent;")
    open(J + "DeployClient.java", "w", encoding="utf-8").write(s)

patch(J + "KitClientExtensions.java", [
    ("""        float down = Math.min(1, t / DeployClient.PLACED);
        float up = phase(t, DeployClient.RISE_FROM, DeployClient.RISE_TO);
        float pull = phase(t, DeployClient.RISE_TO, DeployClient.LOCK);
        float both = -0.75f + 0.3f * down - 2.0f * up;   // lowered with the unit, then pushing the slats up overhead
        float main = both + 1.25f * pull;                   // down onto the lever's handle and pulling it to the ram
        float off = both + 0.9f * pull;                     // flat on the panel at chest height
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        ModelPart m = right ? model.rightArm : model.leftArm;
        ModelPart o = right ? model.leftArm : model.rightArm;
        float s = right ? 1 : -1;
        m.xRot = main - 0.12f * kick - c;
        o.xRot = off - 0.12f * kick - c;
        m.yRot = -s * (0.15f + 0.35f * pull);              // the pull sweeps in across the body
        o.yRot = s * (0.15f + 0.2f * pull);
        m.zRot = s * 0.06f;
        o.zRot = -s * 0.06f;""", """        // the wall, as R6: down to the top rail at the wall's foot, up with it to half way, the palms push it overhead;
        // then the off hand flat on the panel and the main hand on the lever, pulled left and pushed up
        float down = Math.min(1, t / DeployClient.PLACED);
        float reach = phase(t, DeployClient.PLACED, DeployClient.GRIP);
        float rail = DeployClient.wallRise(t) / 0.5f;                       // 0..1 lifting the rail, 1..2 pushing
        float toLever = phase(t, DeployClient.TOP, DeployClient.LEVER);
        float pull = phase(t, DeployClient.LEVER, DeployClient.PULLED);
        float push = phase(t, DeployClient.PULLED, DeployClient.LOCK);
        float after = phase(t, DeployClient.LOCK, 1);
        float both = -0.75f + 0.3f * down - 0.05f * reach - 1.1f * Math.min(1, rail) - 1.0f * Math.max(0, rail - 1);
        float main = Mth.lerp(toLever, both, -1.35f) - 0.45f * push + 0.55f * after;
        float off = Mth.lerp(toLever, both, -1.3f) + 0.45f * after;
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        ModelPart m = right ? model.rightArm : model.leftArm;
        ModelPart o = right ? model.leftArm : model.rightArm;
        float s = right ? 1 : -1;
        m.xRot = main - 0.12f * kick - c;
        o.xRot = off - 0.12f * kick - c;
        m.yRot = -s * (0.25f - 0.1f * toLever + 0.4f * pull * (1 - after));   // the pull sweeps it left, across the body
        o.yRot = s * (0.25f + 0.1f * toLever);
        m.zRot = s * 0.06f;
        o.zRot = -s * 0.06f;"""),
    ("""        } else {
            float up = phase(t, DeployClient.RISE_FROM, DeployClient.RISE_TO);
            float pull = phase(t, DeployClient.RISE_TO, DeployClient.LOCK);
            dx = -0.16f;
            dy = -0.2f + 0.75f * up * (1 - pull);
            dz = -0.18f + 0.04f * kick;
            pitch = 40 * up * (1 - pull);
            if (pull > 0) {
                if (main) {         // the lever: from up high down to the ram
                    dx = -0.05f;
                    dy += 0.35f * (1 - pull) - 0.12f * pull;
                } else {            // the hand on the slats
                    dx = -0.26f;
                    dy = 0.02f;
                }
            }
        }""", """        } else {
            // R6: both hands down on the top rail at the wall's foot, up with it (the view tipped down meanwhile,
            // DeployClient.onCamera), let go half way and push it overhead with the palms flat; then the off hand flat on
            // the slats and the main hand on the lever in the middle: pulled left, pushed up (the lock), and away
            float reach = phase(t, DeployClient.PLACED, DeployClient.GRIP);
            float lift = phase(t, DeployClient.GRIP, DeployClient.HALF);
            float palm = phase(t, DeployClient.HALF, DeployClient.TOP);
            float toLever = phase(t, DeployClient.TOP, DeployClient.LEVER);
            float pull = phase(t, DeployClient.LEVER, DeployClient.PULLED);
            float push = phase(t, DeployClient.PULLED, DeployClient.LOCK);
            float away = phase(t, 0.82f, 1);
            dx = -0.2f + 0.04f * lift;
            dy = -0.42f + 0.1f * reach + 0.5f * DeployClient.easeInOut(lift) + 0.55f * DeployClient.easeOut(palm);
            dz = -0.12f - 0.12f * reach + 0.06f * palm;
            pitch = 15 * lift + 55 * palm;                           // the palms turn up to push
            if (toLever > 0) {
                float hx, hy;
                if (main) {         // to the lever, pulled left, pushed up
                    hx = -0.08f - 0.16f * pull;
                    hy = -0.12f + 0.14f * push;
                } else {            // flat on the slats, out to the side
                    hx = -0.34f;
                    hy = 0.02f;
                }
                dx = Mth.lerp(toLever, dx, hx);
                dy = Mth.lerp(toLever, dy, hy) - 0.5f * away;
                dz = Mth.lerp(toLever, dz, -0.2f) + 0.04f * kick;
                pitch = Mth.lerp(toLever, pitch, main ? 5 : 20);
            }
        }"""),
])
s = open(J + "KitClientExtensions.java", encoding="utf-8").read()
if "import net.minecraft.util.Mth;" not in s:
    s = s.replace("import net.minecraft.world.InteractionHand;", "import net.minecraft.util.Mth;\nimport net.minecraft.world.InteractionHand;")
    open(J + "KitClientExtensions.java", "w", encoding="utf-8").write(s)
print("reinforce animation patched")
