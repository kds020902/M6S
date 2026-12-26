"""One-off: the R6 barricade deploy (3 s, m6s:barricade_deploy cut by tools/make_barricade_sounds.py): the rolled boards
brought up to the top of the opening and pressed on (tick 10), unrolled down to the bottom (30), the left hand braced
while the right fires a nail gun twice (34, 44), a fist knock on the boards (52), placed at 60."""
import shutil

ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"
shutil.copyfile(ROOT + "ref/barricade_snd/out/barricade_deploy.ogg", ROOT + "src/main/resources/assets/m6s/sounds/barricade_deploy.ogg")


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "M6S.java", [
    ("""    public static final RegistryObject<SoundEvent> RAPPEL_HOOK = sound("rappel_hook");""",
     """    public static final RegistryObject<SoundEvent> RAPPEL_HOOK = sound("rappel_hook");
    public static final RegistryObject<SoundEvent> BARRICADE_DEPLOY = sound("barricade_deploy");"""),
])
patch(J + "siege/Deploys.java", [
    ("""        BARRICADE(30), WALL(40), FLOOR(40);""", """        BARRICADE(60), WALL(40), FLOOR(40);   // the barricade as m6s:barricade_deploy, 3 s"""),
    ("""        if (kit) {
            level.playSound(null, plan.at(), SoundEvents.WOOD_PLACE, SoundSource.PLAYERS, 0.9f, 0.7f);
        } else {
            level.playSound(null, plan.at(), M6S.REINFORCE_DEPLOY.get(), SoundSource.PLAYERS, 1f, 1f);
        }""", """        level.playSound(null, plan.at(), (kit ? M6S.BARRICADE_DEPLOY : M6S.REINFORCE_DEPLOY).get(), SoundSource.PLAYERS, 1f, 1f);"""),
    ("""            if (kind != Kind.BARRICADE && job != null) {   // the panel drops back: cut its sound for everyone in earshot
                Vec3 c = job.plan.centre();
                ClientboundStopSoundPacket cut = new ClientboundStopSoundPacket(M6S.REINFORCE_DEPLOY.getId(), SoundSource.PLAYERS);""",
     """            if (job != null) {   // the panel drops back, the roll goes: cut its sound for everyone in earshot
                Vec3 c = job.plan.centre();
                ClientboundStopSoundPacket cut = new ClientboundStopSoundPacket(
                        (kind == Kind.BARRICADE ? M6S.BARRICADE_DEPLOY : M6S.REINFORCE_DEPLOY).getId(), SoundSource.PLAYERS);"""),
])
# the old knocks during the barricade's progress go: its sound has them now
s = open(J + "siege/Deploys.java", encoding="utf-8").read()
a = s.index("        BlockPos at = job.plan.at();\n        int t = job.ticks;\n        if (kind == Kind.BARRICADE) {")
b = s.index("    private static void finish(")
seg = s[a:b]
assert "WOOD_HIT" in seg and "LADDER_STEP" in seg
end = seg.rindex("    }\n")
s = s[:a] + "    }\n\n" + s[b:]
open(J + "siege/Deploys.java", "w", encoding="utf-8").write(s)

patch(J + "client/DeployClient.java", [
    ("""        boolean fired;      // the lock's dust is out""", """        boolean fired;      // the lock's dust is out
        int shots;          // the barricade's nails in"""),
    ("""    /** The folded reinforcement has left the entity's hands: it stands at the wall (or lies on the floor). */
    public static boolean placed(Entity e) {""", """    /** the barricade's nail gun shots (ticks of its 60) and its fist knock */
    public static final int SLAP = 10, DOWN = 30, SHOT1 = 34, SHOT2 = 44, GUN_AWAY = 48, KNOCK = 52;
    public static final ResourceLocation ROLL = new ResourceLocation(M6S.MODID, "block/barricade_ghost_roll");
    public static final ResourceLocation NAILGUN = new ResourceLocation(M6S.MODID, "block/barricade_ghost_nailgun");
    public static final ResourceLocation NAIL = new ResourceLocation(M6S.MODID, "block/barricade_ghost_nail");

    static {
        GHOSTS.add(ROLL);
        GHOSTS.add(NAILGUN);
        GHOSTS.add(NAIL);
    }

    /** the hands are the player's own now (the held item hidden): the barricade all along, the reinforcement once it is down */
    public static boolean handsFree(Entity e) {
        Deploys.Kind k = kind(e);
        return k == Deploys.Kind.BARRICADE ? progress(e, 0) >= 0 : placed(e);
    }

    /** the nail gun is out: 0 (none) .. 1, drawn in the right hand from DOWN to GUN_AWAY */
    public static float gun(Entity e, float partial) {
        if (kind(e) != Deploys.Kind.BARRICADE) {
            return 0;
        }
        float k = progress(e, partial) * Deploys.Kind.BARRICADE.duration;
        return k < DOWN || k > GUN_AWAY ? 0 : Math.min(1, Math.min((k - DOWN) / 2, (GUN_AWAY - k) / 2));
    }

    /** The folded reinforcement has left the entity's hands: it stands at the wall (or lies on the floor). */
    public static boolean placed(Entity e) {"""),
    ("""        for (Deploy d : ACTIVE.values()) {
            if (d.kind == Deploys.Kind.BARRICADE || d.fired || d.t(now, 0) < LOCK) {
                continue;
            }""", """        for (Deploy d : ACTIVE.values()) {
            if (d.kind == Deploys.Kind.BARRICADE) {      // a little sawdust where each nail goes in
                float k = d.t(now, 0) * d.duration;
                if (d.shots < 2 && k >= (d.shots == 0 ? SHOT1 : SHOT2)) {
                    Vec3 at = nailSpot(mc, d, d.shots);
                    BlockState planks = net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState();
                    for (int i = 0; i < 6; i++) {
                        mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, planks), at.x, at.y, at.z,
                                (rnd.nextDouble() - 0.5) * 0.1, 0.05, (rnd.nextDouble() - 0.5) * 0.1);
                    }
                    mc.level.addParticle(ParticleTypes.SMOKE, at.x, at.y, at.z, 0, 0.01, 0);
                    d.shots++;
                }
                continue;
            }
            if (d.fired || d.t(now, 0) < LOCK) {
                continue;
            }"""),
    ("""        LocalPlayer p = mc.player;
        if (p == null || !placed(p)) {
            return;
        }
        event.setCanceled(true);""", """        LocalPlayer p = mc.player;
        if (p == null || !handsFree(p)) {
            return;
        }
        event.setCanceled(true);"""),
    ("""            KitClientExtensions.hands(ps, kind(p), t, arm, arm == p.getMainArm());
            if (arm == HumanoidArm.RIGHT) {
                renderer.renderRightHand(ps, event.getMultiBufferSource(), event.getPackedLight(), p);
            } else {
                renderer.renderLeftHand(ps, event.getMultiBufferSource(), event.getPackedLight(), p);
            }
            ps.popPose();""", """            KitClientExtensions.hands(ps, kind(p), t, arm, arm == p.getMainArm());
            if (arm == HumanoidArm.RIGHT) {
                renderer.renderRightHand(ps, event.getMultiBufferSource(), event.getPackedLight(), p);
                float g = gun(p, event.getPartialTick());
                if (g > 0) {                       // the nail gun in the right hand
                    renderer.getModel().rightArm.translateAndRotate(ps);
                    gunInHand(mc, ps, event.getMultiBufferSource(), g, event.getPackedLight());
                }
            } else {
                renderer.renderLeftHand(ps, event.getMultiBufferSource(), event.getPackedLight(), p);
            }
            ps.popPose();"""),
    ("""    /** The boards rise into the frame for the first third (held up), then slide down out of the wall above and seat. */
    private static void barricade(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, Deploy d, float t) {
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (BlockPos c : d.cells) {
            minY = Math.min(minY, c.getY());
            maxY = Math.max(maxY, c.getY());
        }
        float ease = easeOut(t < 0.3f ? 0 : (t - 0.3f) / 0.7f);
        int h = maxY - minY + 1;
        BlockPos top = d.cells.get(0).atY(maxY);
        int room = 0;  // solid wall above the opening the boards can come out of
        while (room < h && !mc.level.getBlockState(top.above(room + 1)).isAir()) {
            room++;
        }
        double drop = (1 - ease) * room;
        BlockState state = Siege.BARRICADE.get().defaultBlockState().setValue(BarricadeBlock.AXIS, d.dir.getAxis());
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        for (BlockPos c : d.cells) {
            ps.pushPose();
            ps.translate(c.getX() - cam.x, c.getY() + drop - cam.y, c.getZ() - cam.z);
            if (room == 0) {  // nothing to hide them in: they unroll downward from the lintel
                double rel = maxY + 1 - c.getY();
                ps.translate(0, rel, 0);
                ps.scale(1, Math.max(0.02f, ease), 1);
                ps.translate(0, -rel, 0);
            }
            blocks.renderSingleBlock(state, ps, buffers, LevelRenderer.getLightColor(mc.level, c), OverlayTexture.NO_OVERLAY,
                    ModelData.EMPTY, RenderType.cutout());
            ps.popPose();
        }
    }""", """    /** the opening of a barricade deploy: its rows, its span across and the boards' plane, and which side the player is on */
    private record Opening(int minY, int maxY, Direction.Axis normal, Direction.Axis across, double lo, double hi, double plane, double side) {
        Vec3 at(double u, double y, double n) {   // u across (0..1 of the span), y, n out of the plane toward the player
            double a = Mth.lerp(u, lo, hi), b = plane + side * n;
            return normal == Direction.Axis.X ? new Vec3(b, y, a) : new Vec3(a, y, b);
        }
    }

    private static Opening opening(Minecraft mc, Deploy d) {
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        Direction.Axis normal = d.dir.getAxis();
        Direction.Axis across = normal == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (BlockPos c : d.cells) {
            minY = Math.min(minY, c.getY());
            maxY = Math.max(maxY, c.getY());
            lo = Math.min(lo, c.get(across));
            hi = Math.max(hi, c.get(across));
        }
        double plane = d.cells.get(0).get(normal) + 0.5;
        Entity e = mc.level.getEntity(d.entity);
        double side = e == null || e.position().get(normal) >= plane ? 1 : -1;
        return new Opening(minY, maxY, normal, across, lo, hi + 1, plane, side);
    }

    /** where nail i goes: on the boards' face toward the player, high in the middle, then low */
    private static Vec3 nailSpot(Minecraft mc, Deploy d, int i) {
        Opening o = opening(mc, d);
        return i == 0 ? o.at(0.55, o.maxY + 0.62, 0.17) : o.at(0.45, o.minY + 0.4, 0.17);
    }

    /** R6: the rolled boards up to the top of the opening, pressed on, unrolled down to the bottom; two nails; a knock. */
    private static void barricade(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, Deploy d, float t) {
        Opening o = opening(mc, d);
        float k = t * d.duration;
        double top = o.maxY + 1, bottom = o.minY;
        float r0 = 0.27f, r1 = 0.12f, r = r0;
        Vec3 roll;
        double reveal;          // the boards are out down to here
        if (k < SLAP) {         // brought up from the chest to the top of the frame
            Entity e = mc.level.getEntity(d.entity);
            Vec3 topAt = o.at(0.5, top - r0, 0.3);
            Vec3 chest = e == null ? topAt : e.position().add(0, e.getBbHeight() * 0.6, 0).lerp(topAt, 0.45);
            roll = chest.lerp(topAt, easeInOut(k / SLAP));
            reveal = top;
        } else if (k < DOWN) {  // unrolled down, the boards left behind it
            float u = easeInOut((k - SLAP) / (DOWN - SLAP));
            r = Mth.lerp(u, r0, r1);
            roll = o.at(0.5, Mth.lerp(u, top - r0, bottom + r1), 0.3 - 0.1 * u);
            reveal = roll.y;
        } else {                // the last of it in at the bottom
            r = Math.max(0, r1 * (1 - (k - DOWN) / 2));
            roll = o.at(0.5, bottom + r1, 0.2);
            reveal = bottom;
        }
        double shake = k >= KNOCK && k < KNOCK + 3 ? 0.03 * Math.sin(Math.PI * (k - KNOCK) / 3) : 0;   // the fist's knock
        Vec3 jolt = o.at(0, 0, -shake).subtract(o.at(0, 0, 0));
        BlockState state = Siege.BARRICADE.get().defaultBlockState().setValue(BarricadeBlock.AXIS, o.normal);
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        for (BlockPos c : d.cells) {
            float f = (float) Math.max(0, Math.min(1, c.getY() + 1 - reveal));
            if (f <= 0.01f) {
                continue;
            }
            ps.pushPose();
            ps.translate(c.getX() - cam.x + jolt.x, c.getY() - cam.y, c.getZ() - cam.z + jolt.z);
            ps.translate(0, 1, 0);
            ps.scale(1, f, 1);       // the row the roll is going down: its boards out to the roll
            ps.translate(0, -1, 0);
            blocks.renderSingleBlock(state, ps, buffers, LevelRenderer.getLightColor(mc.level, c), OverlayTexture.NO_OVERLAY,
                    ModelData.EMPTY, RenderType.cutout());
            ps.popPose();
        }
        int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(roll));
        if (r > 0.01f) {        // the roll: its model runs 1 block along x with a radius of 0.25
            Vec3 start = o.at(0, roll.y, 0).add(roll.subtract(o.at(0.5, roll.y, 0)));
            ps.pushPose();
            ps.translate(start.x - cam.x, start.y - cam.y, start.z - cam.z);
            if (o.across == Direction.Axis.Z) {
                ps.mulPose(Axis.YP.rotationDegrees(-90));
            }
            ps.scale((float) (o.hi - o.lo), r / 0.25f, r / 0.25f);
            model(mc, ps, buffers, ROLL, light);
            ps.popPose();
        }
        for (int i = 0; i < 2; i++) {    // the nail heads, in as each shot goes
            if (k < (i == 0 ? SHOT1 : SHOT2)) {
                continue;
            }
            Vec3 n = nailSpot(mc, d, i).add(jolt);
            ps.pushPose();
            ps.translate(n.x - cam.x, n.y - cam.y, n.z - cam.z);
            ps.mulPose(Axis.YP.rotationDegrees(o.normal == Direction.Axis.X ? (o.side > 0 ? 90 : -90) : (o.side > 0 ? 0 : 180)));
            model(mc, ps, buffers, NAIL, light);
            ps.popPose();
        }
    }

    /** the nail gun at the hand of an arm whose part transform is on `ps`, grown in and out by `g` */
    static void gunInHand(Minecraft mc, PoseStack ps, MultiBufferSource buffers, float g, int light) {
        ps.pushPose();
        ps.translate(-1 / 16f, 10 / 16f, 0);        // the hand
        ps.mulPose(Axis.XP.rotationDegrees(90));     // the barrel out along the arm
        ps.scale(0.6f * g, 0.6f * g, 0.6f * g);
        model(mc, ps, buffers, NAILGUN, light);
        ps.popPose();
    }

    /** Third person: the nail gun in a barricading player's right hand (the arm as the model last posed it). */
    @SubscribeEvent
    public static void onPlayerPost(net.minecraftforge.client.event.RenderPlayerEvent.Post event) {
        net.minecraft.world.entity.player.Player p = event.getEntity();
        float g = gun(p, event.getPartialTick());
        if (g <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(event.getPartialTick(), p.yBodyRotO, p.yBodyRot)));
        ps.scale(-1, -1, 1);
        ps.scale(0.9375f, 0.9375f, 0.9375f);
        ps.translate(0, -1.501f, 0);
        event.getRenderer().getModel().rightArm.translateAndRotate(ps);
        gunInHand(mc, ps, event.getMultiBufferSource(), g, event.getPackedLight());
        ps.popPose();
    }"""),
])
s = open(J + "client/DeployClient.java", encoding="utf-8").read()
if "import net.minecraft.util.Mth;" not in s:
    s = s.replace("import net.minecraft.util.RandomSource;", "import net.minecraft.util.Mth;\nimport net.minecraft.util.RandomSource;")
open(J + "client/DeployClient.java", "w", encoding="utf-8").write(s)

patch(J + "client/KitClientExtensions.java", [
    ("""    private static final HumanoidModel.ArmPose BARRICADE = HumanoidModel.ArmPose.create("M6S_BARRICADE", true, (model, entity, arm) -> {
        float t = DeployClient.progress(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        float x = -1.25f - 1.55f * lift(t) + knock(t, 0.35f) * 0.25f;
        pose(model, x - crouch(entity), 0.32f);
    });""", """    /**
     * R6's barricade: both arms bring the roll up overhead to the top of the frame (by SLAP), push it down as it unrolls
     * (to DOWN); then the left hand flat on the boards and the right one up with the nail gun, kicking at each shot;
     * the gun away, a fist knock on the boards (KNOCK), and the arms down.
     */
    private static final HumanoidModel.ArmPose BARRICADE = HumanoidModel.ArmPose.create("M6S_BARRICADE", true, (model, entity, arm) -> {
        float t = DeployClient.progress(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        float k = t * Deploys.Kind.BARRICADE.duration, c = crouch(entity);
        if (k < DeployClient.DOWN) {
            float x = k < DeployClient.SLAP ? -0.9f - 1.8f * DeployClient.easeInOut(k / DeployClient.SLAP)
                    : -2.7f + 1.8f * DeployClient.easeInOut((k - DeployClient.SLAP) / (DeployClient.DOWN - DeployClient.SLAP));
            pose(model, x - c, 0.3f);
            return;
        }
        float recoil = kick(k, DeployClient.SHOT1) + kick(k, DeployClient.SHOT2);
        float r;
        if (k < DeployClient.GUN_AWAY) {        // aiming the gun at the boards, kicked up at each shot
            r = -1.55f - 0.35f * recoil;
        } else if (k < DeployClient.KNOCK - 2) {
            r = -0.6f;
        } else {                                // the fist, then down
            r = -1.45f + 0.2f * kick(k, DeployClient.KNOCK) + 0.85f * phase(k, DeployClient.KNOCK + 3, 60);
        }
        float l = -1.35f + 0.75f * phase(k, DeployClient.KNOCK + 3, 60);   // braced flat on the boards
        model.rightArm.xRot = r - c;
        model.leftArm.xRot = l - c;
        model.rightArm.yRot = -0.15f;
        model.leftArm.yRot = 0.45f;
        model.rightArm.zRot = 0.06f;
        model.leftArm.zRot = -0.06f;
    });

    /** a kick at tick `at`, gone 3 ticks later */
    private static float kick(float k, float at) {
        float u = (k - at) / 3;
        return u < 0 || u > 1 ? 0 : (float) Math.sin(u * Math.PI);
    }"""),
    ("""    public static void hands(PoseStack ps, Deploys.Kind kind, float t, HumanoidArm arm, boolean main) {
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        float kick = lockKick(t);
        float dx, dy, dz, pitch;
        if (kind == Deploys.Kind.FLOOR) {""", """    public static void hands(PoseStack ps, Deploys.Kind kind, float t, HumanoidArm arm, boolean main) {
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        float kick = lockKick(t);
        float dx, dy, dz, pitch;
        if (kind == Deploys.Kind.BARRICADE) {
            // the roll up to the top of the frame and pressed on, both hands pushing it down as it unrolls; then the left
            // hand flat on the boards and the right one with the nail gun (two kicks), the gun away, a fist knock
            float k = t * Deploys.Kind.BARRICADE.duration;
            boolean right = arm == HumanoidArm.RIGHT;
            if (k < DeployClient.DOWN) {
                float up = k < DeployClient.SLAP ? DeployClient.easeInOut(k / DeployClient.SLAP)
                        : 1 - DeployClient.easeInOut((k - DeployClient.SLAP) / (DeployClient.DOWN - DeployClient.SLAP));
                dx = -0.14f;
                dy = -0.34f + 0.78f * up;
                dz = -0.22f - 0.05f * kick(k, DeployClient.SLAP);
                pitch = 45 * up;
            } else if (!right) {        // braced on the boards, then down
                float off = phase(k, DeployClient.KNOCK + 3, 60);
                dx = -0.32f;
                dy = -0.02f - 0.45f * off;
                dz = -0.22f;
                pitch = 12;
            } else if (k < DeployClient.GUN_AWAY) {
                float recoil = kick(k, DeployClient.SHOT1) + kick(k, DeployClient.SHOT2);
                dx = -0.1f;
                dy = 0.02f + 0.03f * recoil;
                dz = -0.26f + 0.07f * recoil;
                pitch = 8 + 14 * recoil;
            } else if (k < DeployClient.KNOCK - 2) {   // the gun away, the hand back down
                dx = -0.12f;
                dy = -0.42f;
                dz = -0.2f;
                pitch = 0;
            } else {                    // the fist on the boards, then down
                float punch = kick(k, DeployClient.KNOCK), off = phase(k, DeployClient.KNOCK + 3, 60);
                dx = -0.1f;
                dy = -0.06f - 0.4f * off;
                dz = -0.24f - 0.1f * punch;
                pitch = 6;
            }
        } else if (kind == Deploys.Kind.FLOOR) {"""),
])

patch(J + "client/ClientSetup.java", [
    ("""        event.enqueueWork(() -> ItemProperties.register(Siege.REINFORCEMENT.get(), new ResourceLocation(M6S.MODID, "placed"),
                (stack, level, entity, seed) -> entity != null && DeployClient.placed(entity) ? 1f : 0f));""",
     """        event.enqueueWork(() -> {
            ItemProperties.register(Siege.REINFORCEMENT.get(), new ResourceLocation(M6S.MODID, "placed"),
                    (stack, level, entity, seed) -> entity != null && DeployClient.placed(entity) ? 1f : 0f);
            // the barricade's boards are the roll in the world while it goes up: the hand is empty
            ItemProperties.register(Siege.BARRICADE_KIT.get(), new ResourceLocation(M6S.MODID, "placed"),
                    (stack, level, entity, seed) -> entity != null && DeployClient.handsFree(entity) ? 1f : 0f);
        });"""),
])

G = ROOT + "tools/make_siege_assets.py"
patch(G, [
    ('''save_json("models/item/barricade_kit.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/barricade_kit_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/barricade_kit"}}
                                                              for p in ("gui", "ground", "fixed")}})''',
     '''save_json("models/item/barricade_kit.json", {"loader": "forge:separate_transforms",
                                             "base": {"parent": f"{NS}:item/barricade_kit_held"},
                                             "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/barricade_kit"}}
                                                              for p in ("gui", "ground", "fixed")},
                                             "overrides": [{"predicate": {f"{NS}:placed": 1}, "model": f"{NS}:item/barricade_kit_placed"}]})
save_json("models/item/barricade_kit_placed.json", {"loader": "forge:separate_transforms",
                                                    "base": {"parent": f"{NS}:item/reinforcement_empty"},
                                                    "perspectives": {p: {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/barricade_kit"}}
                                                                     for p in ("gui", "ground", "fixed")}})

# the barricade deploy's ghosts (DeployClient): the rolled boards (1 block along x, radius 4 px, an octagon), R6's
# yellow and black nail gun (held at its grip, the barrel toward -z), a nail head (on a face toward +z)
def solid_tex(name, colour, seed, n=6):
    rnd_t = random.Random(seed)
    t = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            t.putpixel((x, y), noisy(colour, n, rnd_t))
    t.save(os.path.join(A, "textures", "block", f"{name}.png"))


solid_tex("nailgun_yellow", (226, 186, 34), 1950)
solid_tex("nailgun_black", (34, 34, 38), 1951, 3)
solid_tex("nail_head", (150, 152, 158), 1952, 8)
rf = {f: {"texture": "#t"} for f in ("north", "south", "east", "west", "up", "down")}
save_json("models/block/barricade_ghost_roll.json", {"parent": "minecraft:block/block", "textures": {
    "t": f"{NS}:block/barricade_0", "particle": f"{NS}:block/barricade_0"}, "elements": [
    {"from": [0, -4, -4], "to": [16, 4, 4], "faces": rf},
    {"from": [0.05, -4, -4], "to": [15.95, 4, 4], "rotation": {"origin": [8, 0, 0], "axis": "x", "angle": 45}, "faces": rf}]})
yf = {f: {"texture": "#y"} for f in ("north", "south", "east", "west", "up", "down")}
kf = {f: {"texture": "#k"} for f in ("north", "south", "east", "west", "up", "down")}
save_json("models/block/barricade_ghost_nailgun.json", {"parent": "minecraft:block/block", "textures": {
    "y": f"{NS}:block/nailgun_yellow", "k": f"{NS}:block/nailgun_black", "particle": f"{NS}:block/nailgun_yellow"}, "elements": [
    {"from": [-0.8, -4, -1], "to": [0.8, 0, 1], "faces": kf},          # the grip
    {"from": [-1.1, 0, -5], "to": [1.1, 3, 2.5], "faces": yf},         # the body
    {"from": [-0.6, 3, -3], "to": [0.6, 3.8, 1.5], "faces": kf},       # the top rail
    {"from": [-0.5, 0.6, -8.5], "to": [0.5, 2, -5], "faces": kf},      # the nose
    {"from": [-0.6, -1.6, -4.6], "to": [0.6, 0, -1.2], "faces": kf}]})  # the magazine
save_json("models/block/barricade_ghost_nail.json", {"parent": "minecraft:block/block", "textures": {
    "n": f"{NS}:block/nail_head", "particle": f"{NS}:block/nail_head"}, "elements": [
    {"from": [-0.7, -0.7, 0], "to": [0.7, 0.7, 0.35], "faces": {f: {"texture": "#n"} for f in ("north", "south", "east", "west", "up", "down")}}]})'''),
    ('''    "rappel_hook": {"subtitle": "subtitles.m6s.rappel_hook", "sounds": [{"name": f"{NS}:rappel_hook", "attenuation_distance": 16}]},''',
     '''    "rappel_hook": {"subtitle": "subtitles.m6s.rappel_hook", "sounds": [{"name": f"{NS}:rappel_hook", "attenuation_distance": 16}]},
    # the R6 barricade deploy, 3 s (tools/make_barricade_sounds.py)
    "barricade_deploy": {"subtitle": "subtitles.m6s.barricade_deploy", "sounds": [{"name": f"{NS}:barricade_deploy", "attenuation_distance": 20}]},'''),
    ('''    "subtitles.m6s.rappel_hook": ("Rappel rope hooks on", "레펠 로프가 걸림"),''',
     '''    "subtitles.m6s.rappel_hook": ("Rappel rope hooks on", "레펠 로프가 걸림"),
    "subtitles.m6s.barricade_deploy": ("Barricade going up", "바리케이드 설치"),'''),
])
print("barricade deploy patched")
