package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.BlackMirror;
import com.portvalkyrie.m6s.siege.BlackMirrorBlock;
import com.portvalkyrie.m6s.siege.GadgetItem;
import com.portvalkyrie.m6s.siege.MirrorGeom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.HashMap;
import java.util.Map;

/**
 * Mira's Black Mirror on the client before it is a block (2026-11-16), for every player in sight: its original mesh
 * (client/MirrorMesh) in the hands from the moment its item is the one held (the item has no model in a hand), carried
 * to the wall while the use key is held, and from then on drawn by its block (client/MirrorRenderer) in the very pose
 * the hands left it in. Nothing is scaled, nothing is drawn twice, no other model stands in. Where it is at each tick:
 * client/MirrorAnim.
 * <ul>
 *   <li>carried: {@link #CARRIED}. Its carrier also sees a see-through one on the wall where it would go if the hold
 *   began now (the two cells BlackMirror.plan gives, checked as the server checks them), and on the far face of those
 *   cells a see-through outline of the panes: the window's front, where the other side will see it;</li>
 *   <li>put in: {@link #UNITS}, read from the item's own use. Which two cells and which way come with the hold's start
 *   message (BlackMirror.fromCue), so every client has the server's; until it arrives, this client's own reading. Let
 *   go early, it comes back into the hands and nothing stays on the wall; held to the end, it stays where it is until
 *   the real block has arrived.</li>
 * </ul>
 * The same one-way rule as in the wall holds in the hands: a viewer behind the panes' plane does not get them drawn.
 * The hands: our own first-person arms are drawn on the two handles at its back ({@link #contact}); other viewers see
 * the arms aimed at the same points (SetClient.hands / contact hand these on to KitClientExtensions.SET).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class MirrorClient {
    /** ticks a finished put-in's unit waits for the real block */
    private static final int LINGER = 12;
    /** our own first-person hands: this far to their own side of the point they hold (SetClient.HAND_SPREAD's reason) */
    private static final float HAND_SPREAD = 0.12f;

    /** one being put in: by whom, where it goes, how far the hold is */
    private static final class Unit {
        final int player;
        BlackMirror.Plan plan;
        float k;
        long stoppedAt = -1;
        boolean done;

        Unit(int player, BlackMirror.Plan plan) {
            this.player = player;
            this.plan = plan;
        }
    }

    private static final Map<Integer, Unit> UNITS = new HashMap<>();
    /** who has one in the hands (its item is the one held), and the game time it came up into them */
    private static final Map<Integer, Long> CARRIED = new HashMap<>();
    /** the server's plan for a hold whose unit this client has not made yet: player -> {plan, game time} */
    private static final Map<Integer, Object[]> PINNED = new HashMap<>();
    /**
     * Who works a mirror's canister by hand now (the server's hold, BlackMirror.startEject; its start message carries
     * the valve): the right hand goes onto the valve, the left onto the bottle, by BlackMirror.EJECT_CONTACT, and they
     * come off when the hold ends. A canister set off by a shot has no hands (nothing here).
     */
    private static final class Eject {
        final int attempt;
        final Vec3 valve, bottle;
        /** the mirror whose canister it is (null: not found in this client's world: the hands go to the message's point) */
        final Vec3 center;
        final net.minecraft.core.Direction back;
        final long start;
        long stoppedAt = -1;
        boolean done;

        Eject(int attempt, Vec3 valve, Vec3 bottle, Vec3 center, net.minecraft.core.Direction back, long start) {
            this.attempt = attempt;
            this.valve = valve;
            this.bottle = bottle;
            this.center = center;
            this.back = back;
            this.start = start;
        }
    }

    private static final Map<Integer, Eject> EJECT = new HashMap<>();
    /** ticks the hands take to come off the canister */
    private static final float EJECT_OFF = 4f;
    private static final Matrix4f VIEW = new Matrix4f(), PROJ = new Matrix4f();
    private static Vec3 viewCam = Vec3.ZERO;
    private static long viewAt = -1;

    private MirrorClient() {
    }

    // ---------------------------------------------------------------- what an entity holds and does

    private static boolean mirror(ItemStack stack) {
        return stack.getItem() instanceof GadgetItem g && g.mirror();
    }

    /** this entity has a mirror in the hands (the item in the main hand, or the one being put in from) */
    private static boolean held(Entity e) {
        return e instanceof LivingEntity l && l.isAlive() && (l.isUsingItem() && mirror(l.getUseItem()) || mirror(l.getMainHandItem()));
    }

    private static boolean setting(LivingEntity e) {
        return e.isUsingItem() && mirror(e.getUseItem());
    }

    private static boolean own(Entity e) {
        Minecraft mc = Minecraft.getInstance();
        return e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
    }

    /** our own first-person hands are up for this entity (SetClient.drawsHands, FirstPersonCompat) */
    static boolean active(Entity e) {
        return UNITS.containsKey(e.getId()) || CARRIED.containsKey(e.getId()) || EJECT.containsKey(e.getId());
    }

    // ---------------------------------------------------------------- the server's word

    /** a put-in's start message (CueMessage, Cues.MIRROR_SET): where it sounds from says which two cells and which way */
    public static void cue(int player, double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        BlackMirror.Plan plan = BlackMirror.fromCue(x, y, z);
        if (mc.level == null || plan == null) {
            return;
        }
        Unit u = UNITS.get(player);
        if (u != null && u.stoppedAt < 0) {
            u.plan = plan;
        } else {
            PINNED.put(player, new Object[]{plan, mc.level.getGameTime()});
        }
    }

    /** a canister hold began (CueMessage, Cues.MIRROR_EJECT): `player`'s hands go to the valve at x y z and to its bottle */
    public static void ejectStart(int player, int attempt, double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Vec3 valve = new Vec3(x, y, z), bottle = valve, center = null;
        net.minecraft.core.Direction back = null;
        BlockPos at = BlockPos.containing(valve);
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, 1, 2))) {
            if (mc.level.getBlockEntity(q) instanceof com.portvalkyrie.m6s.siege.BlackMirrorBlockEntity be && be.anchor() && be.center() != null
                    && MirrorGeom.canister(be.center(), be.back()).inflate(0.05).contains(valve)) {
                bottle = MirrorGeom.world(be.center(), be.back(), MirrorGeom.BOTTLE);
                center = be.center();
                back = be.back();
                break;
            }
        }
        EJECT.put(player, new Eject(attempt, valve, bottle, center, back, mc.level.getGameTime()));
    }

    /**
     * Third person: a canister hold has the arms aimed at the valve and the bottle (KitClientExtensions.SET, the same
     * aiming the units use) whatever is in the hand: a gadget's own arm pose comes from its item, a gun's would not.
     * Set after the renderer has set the item's poses (RenderPlayerEvent.Pre comes after setModelProperties).
     */
    @SubscribeEvent
    public static void onRenderPlayer(net.minecraftforge.client.event.RenderPlayerEvent.Pre event) {
        Player p = event.getEntity();
        if (EJECT.containsKey(p.getId()) && ejectHands(p, event.getPartialTick()) > 0) {
            net.minecraft.client.model.PlayerModel<?> m = event.getRenderer().getModel();
            m.rightArmPose = KitClientExtensions.SET;
            m.leftArmPose = KitClientExtensions.SET;
        }
    }

    /** that hold ended (done: the valve stays open; let go: it springs back): the hands come off */
    public static void ejectStop(int player, int attempt, boolean cancelled) {
        Eject j = EJECT.get(player);
        Minecraft mc = Minecraft.getInstance();
        if (j != null && j.attempt == attempt && j.stoppedAt < 0 && mc.level != null) {
            j.stoppedAt = mc.level.getGameTime();
            j.done = !cancelled;
        }
    }

    /**
     * 0..1: how far someone's hand has twisted the valve of the mirror centred at `center` (client/MirrorRenderer starts
     * the gauge's needle falling so; the pressure going drops it the rest of the way, MirrorAnim.eject). 0: nobody works it.
     */
    static float valveTurn(Vec3 center, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (EJECT.isEmpty() || mc.level == null) {
            return 0;
        }
        long now = mc.level.getGameTime();
        float best = 0;
        for (Eject j : EJECT.values()) {
            if (j.center != null && j.center.distanceToSqr(center) < 1e-6) {
                best = Math.max(best, MirrorAnim.valveByHand(now - j.start + partial, j.stoppedAt < 0 ? -1 : now - j.stoppedAt + partial, j.done));
            }
        }
        return best;
    }

    /** 0..1: how far `e`'s hands are on a canister, or -1: it works none */
    private static float ejectHands(Entity e, float partial) {
        Eject j = EJECT.get(e.getId());
        Minecraft mc = Minecraft.getInstance();
        if (j == null || mc.level == null) {
            return -1;
        }
        long now = mc.level.getGameTime();
        float on = Anim.easeOut(Anim.phase(now - j.start + partial, 0, BlackMirror.EJECT_CONTACT));
        return j.stoppedAt < 0 ? on : on * (1 - Anim.easeInOut(Anim.phase(now - j.stoppedAt + partial, 0, EJECT_OFF)));
    }

    // ---------------------------------------------------------------- each tick

    private static void clear() {
        UNITS.clear();
        CARRIED.clear();
        PINNED.clear();
        EJECT.clear();
        viewAt = -1;
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            clear();
            return;
        }
        long now = mc.level.getGameTime();
        PINNED.values().removeIf(o -> now < (long) o[1] || now - (long) o[1] > 10);
        EJECT.entrySet().removeIf(en -> !(mc.level.getEntity(en.getKey()) instanceof LivingEntity l) || !l.isAlive()
                || now < en.getValue().start || now - en.getValue().start > BlackMirror.EJECT_HOLD + 40
                || en.getValue().stoppedAt >= 0 && now - en.getValue().stoppedAt > Math.max(EJECT_OFF, MirrorAnim.VALVE_BACK) + 1);
        for (Player p : mc.level.players()) {
            Unit u = UNITS.get(p.getId());
            if (setting(p)) {
                if (u == null || u.stoppedAt >= 0) {                      // a new hold: where it goes is pinned now
                    Object[] pinned = PINNED.remove(p.getId());
                    BlackMirror.Plan plan = pinned != null ? (BlackMirror.Plan) pinned[0] : read(mc, p);
                    if (plan == null) {
                        UNITS.remove(p.getId());
                        continue;
                    }
                    UNITS.put(p.getId(), u = new Unit(p.getId(), plan));
                }
                u.k = BlackMirror.HOLD - p.getUseItemRemainingTicks();
            } else if (u != null && u.stoppedAt < 0) {
                u.stoppedAt = now;
                u.done = u.k >= BlackMirror.HOLD - 2;                     // held to the end, not let go
            }
        }
        UNITS.values().removeIf(u -> !(mc.level.getEntity(u.player) instanceof LivingEntity)
                || u.stoppedAt >= 0 && (now < u.stoppedAt || (u.done ? now - u.stoppedAt > (arrived(mc, u) ? MirrorAnim.POST : LINGER)
                : now - u.stoppedAt >= MirrorAnim.RETURN)));
        // who carries one: it comes up into the hands when its item is taken out, and again after one has gone into a wall
        CARRIED.keySet().removeIf(id -> !held(mc.level.getEntity(id)));
        for (Player p : mc.level.players()) {
            if (!held(p)) {
                continue;
            }
            Unit u = UNITS.get(p.getId());
            boolean busy = u != null && u.stoppedAt >= 0 && u.done;
            if (busy || !CARRIED.containsKey(p.getId())) {
                CARRIED.put(p.getId(), now + (busy ? 1 : 0));
            }
        }
    }

    /** this client's own reading of where `p`'s hold goes (the server's comes with its start message) */
    private static BlackMirror.Plan read(Minecraft mc, Player p) {
        HitResult hit = p == mc.player ? mc.hitResult : p.pick(p.getBlockReach(), 1f, false);
        return hit instanceof BlockHitResult b ? BlackMirror.plan(mc.level, b, null) : null;
    }

    /** the real thing is in the client's world now */
    private static boolean arrived(Minecraft mc, Unit u) {
        return mc.level.getBlockState(u.plan.anchor()).getBlock() instanceof BlackMirrorBlock;
    }

    // ---------------------------------------------------------------- where it is this frame

    /** one with hands on it, worked out for a frame */
    private static final class Ctx {
        final ShieldAnim.Pose pose = new ShieldAnim.Pose();
        /** 0..1: the hands are on it; 0..1: they have let go (out to the sides) */
        float hands, release;
        boolean drawn = true;
        /** the put-in's tick (0: carried) and where its parts are (client/MirrorAnim.install) */
        float k;
        MirrorMesh.Rig rig;

        Vec3 at(Vector3f m, float dx, float dz) {
            Vector3f v = pose.rot.transform(new Vector3f(m.x + dx, m.y, m.z + dz));
            return new Vec3(pose.x + v.x, pose.y + v.y, pose.z + v.z);
        }
    }

    private static ShieldAnim.Pose inHands(Entity e, float partial, float drop) {
        return MirrorAnim.carry(new ShieldAnim.Pose(), e.getEyePosition(partial), e.getPosition(partial), e.getViewYRot(partial), e.getViewXRot(partial),
                own(e), e.isCrouching(), drop);
    }

    private static void copy(ShieldAnim.Pose to, ShieldAnim.Pose from) {
        to.x = from.x;
        to.y = from.y;
        to.z = from.z;
        to.rot.set(from.rot);
    }

    private static Ctx carried(Entity e, long since, float partial) {
        Ctx c = new Ctx();
        float up = Anim.easeOut(Anim.phase(Minecraft.getInstance().level.getGameTime() - since + partial, 0, MirrorAnim.DRAW));
        copy(c.pose, inHands(e, partial, MirrorAnim.DRAW_FROM * (1 - up)));
        c.hands = up;
        c.rig = MirrorAnim.install(MirrorMesh.parts(), 0);      // carried: cocked, the working surface
        return c;
    }

    private static Ctx ctx(Unit u, float partial) {
        Minecraft mc = Minecraft.getInstance();
        Entity e = mc.level.getEntity(u.player);
        long now = mc.level.getGameTime();
        Ctx c = new Ctx();
        ShieldAnim.Pose wall = MirrorAnim.wall(new ShieldAnim.Pose(), u.plan.center(), u.plan.back());
        float k;
        if (u.stoppedAt < 0) {
            k = e instanceof LivingEntity l && setting(l) ? BlackMirror.HOLD - l.getUseItemRemainingTicks() + partial : u.k;
        } else if (u.done) {
            k = BlackMirror.HOLD;
            c.release = MirrorAnim.released(now - u.stoppedAt + partial);
            c.drawn = !arrived(mc, u);                                    // the real one is here: never both
        } else {
            k = u.k * (1 - Anim.easeInOut((now - u.stoppedAt + partial) / MirrorAnim.RETURN));
        }
        if (e == null || k >= MirrorAnim.SET_ON) {
            copy(c.pose, wall);                                           // exactly as its block is drawn
        } else {
            MirrorAnim.set(c.pose, inHands(e, partial, 0), wall, u.plan.back(), k);
        }
        c.hands = 1 - c.release;
        c.k = k;
        c.rig = MirrorAnim.install(MirrorMesh.parts(), k);
        return c;
    }

    /** what this entity has its hands on right now, or null */
    private static Ctx of(Entity e, float partial) {
        Unit u = UNITS.get(e.getId());
        if (u != null) {
            return ctx(u, partial);
        }
        Long since = CARRIED.get(e.getId());
        return since == null || !held(e) || since > Minecraft.getInstance().level.getGameTime() ? null : carried(e, since, partial);
    }

    // ---------------------------------------------------------------- the hands on it

    /** 0..1: how far this entity's hands are on a mirror (0: none) */
    static float hands(Entity e, float partial) {
        if (!active(e)) {
            return 0;
        }
        float eject = ejectHands(e, partial);
        if (eject >= 0) {
            return eject;
        }
        Ctx c = of(e, partial);
        return c == null ? 0 : c.hands;
    }

    /** where this entity's hand is on the mirror's handle (or its canister's valve and bottle), in the world; null when it has none */
    static Vec3 contact(Entity e, HumanoidArm arm, float partial) {
        if (!active(e)) {
            return null;
        }
        Eject j = EJECT.get(e.getId());
        if (j != null) {
            if (arm != HumanoidArm.RIGHT) {
                return j.bottle;
            }
            if (j.center == null) {
                return j.valve;
            }
            // the right hand on the valve, twisting it (MirrorAnim.valveByHand: from the touch on)
            Minecraft mc = Minecraft.getInstance();
            long now = mc.level == null ? j.start : mc.level.getGameTime();
            float turn = MirrorAnim.valveByHand(now - j.start + partial, j.stoppedAt < 0 ? -1 : now - j.stoppedAt + partial, j.done);
            Vector3f tip = MirrorAnim.valveHand(turn);
            return MirrorGeom.world(j.center, j.back, tip.x, tip.y, tip.z);
        }
        Ctx c = of(e, partial);
        if (c == null) {
            return null;
        }
        boolean right = arm == HumanoidArm.RIGHT;
        Vector3f on = MirrorAnim.installHand(MirrorMesh.parts(), c.rig, right, c.k);
        return c.at(on, (right ? 1 : -1) * MirrorAnim.RELEASE_SIDE * c.release, MirrorAnim.RELEASE_BACK * c.release);
    }

    // ---------------------------------------------------------------- drawing

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || mc.level == null) {
            return;
        }
        if (mc.player != null && active(mc.player)) {
            VIEW.set(event.getPoseStack().last().pose());     // for our own hands, later this frame
            PROJ.set(event.getProjectionMatrix());
            viewCam = event.getCamera().getPosition();
            viewAt = mc.level.getGameTime();
        }
        if (UNITS.isEmpty() && CARRIED.isEmpty()) {
            return;
        }
        float partial = event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        long now = mc.level.getGameTime();
        for (Unit u : UNITS.values()) {
            Ctx c = ctx(u, partial);
            if (c.drawn) {
                draw(mc, ps, buffers, cam, c.pose, 1f, c.rig);
            }
        }
        for (Map.Entry<Integer, Long> en : CARRIED.entrySet()) {          // carried: not while it is on its way to a wall
            Entity e = mc.level.getEntity(en.getKey());
            if (e == null || !held(e) || en.getValue() > now || UNITS.containsKey(en.getKey())) {
                continue;
            }
            Ctx c = carried(e, en.getValue(), partial);
            draw(mc, ps, buffers, cam, c.pose, 1f, c.rig);
            if (e == mc.player) {
                ghost(mc, ps, buffers, cam);
            }
        }
        MirrorMesh.finish(buffers);
    }

    private static int light(Minecraft mc, ShieldAnim.Pose p, float z) {
        Vector3f v = p.rot.transform(new Vector3f(0, 0, z));              // off the wall, on the side `z` is
        return LevelRenderer.getLightColor(mc.level, BlockPos.containing(p.x + v.x, p.y + v.y, p.z + v.z));
    }

    /**
     * The mesh at `p`, its parts where `rig` has them. Not in a wall yet (rig.board): the slabs are the opaque working
     * surface from both sides. The placement ghost (no rig): the finished look, its panes for this camera only if the
     * camera is in front of their plane (the one-way rule, as in the wall).
     */
    private static void draw(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, ShieldAnim.Pose p, float alpha, MirrorMesh.Rig rig) {
        Vector3f local = new Quaternionf(p.rot).conjugate().transform(new Vector3f((float) (cam.x - p.x), (float) (cam.y - p.y), (float) (cam.z - p.z)));
        boolean front = local.z < MirrorMesh.PANE_Z;
        ps.pushPose();
        ps.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
        ps.mulPose(p.rot);
        int behind = light(mc, p, 0.3f);
        MirrorMesh.draw(ps, buffers, behind, behind, front, BlackMirrorBlock.Glass.NORMAL, alpha, rig);
        ps.popPose();
    }

    /**
     * For the one carrying it: a see-through one on the wall where it would go if the hold began now (the cells and the
     * checks are the server's own, BlackMirror.check), and the panes alone, see-through, on the far face of those two
     * cells: the window's front as the other side will have it.
     */
    private static void ghost(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam) {
        if (!(mc.hitResult instanceof BlockHitResult b) || BlackMirror.check(mc.level, mc.player, b) != null) {
            return;
        }
        BlackMirror.Plan plan = BlackMirror.plan(mc.level, b, null);
        if (plan == null) {
            return;
        }
        ShieldAnim.Pose wall = MirrorAnim.wall(new ShieldAnim.Pose(), plan.center(), plan.back());
        draw(mc, ps, buffers, cam, wall, MirrorAnim.GHOST_ALPHA, null);
        ps.pushPose();
        ps.translate(wall.x - cam.x, wall.y - cam.y, wall.z - cam.z);
        ps.mulPose(wall.rot);
        float depth = (float) plan.depth();          // 벽 두께만큼 뒤: 얇은 벽이면 그 벽의 반대쪽 면
        MirrorMesh.farGhost(ps, buffers, light(mc, wall, -depth - 0.3f), MirrorAnim.GHOST_ALPHA, depth);   // the far bezel and pane, on the far face
        ps.popPose();
    }

    /**
     * First person: while a mirror is in our hands or on its way to the wall, the hand pass is ours: nothing else draws
     * a hand or an item (TACZ skips a cancelled event), and both own arms are drawn with their hands on its handles.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || !active(p) || DeployClient.drawsHands(p)) {
            return;
        }
        event.setCanceled(true);          // (its item has no model in a hand anyway: no empty fist either; a canister hold: both hands on it)
        if ((of(p, event.getPartialTick()) != null || EJECT.containsKey(p.getId())) && event.getHand() == InteractionHand.MAIN_HAND
                && viewAt >= 0 && mc.level.getGameTime() - viewAt <= 2) {
            ownHands(mc, p, event);
        }
    }

    /** as SetClient.ownHands: each arm's hand on its point of the mesh as the world was just drawn, coming in from below */
    private static void ownHands(Minecraft mc, LocalPlayer p, RenderHandEvent event) {
        float partial = event.getPartialTick();
        Matrix4f hand = RenderSystem.getProjectionMatrix();
        float in = hands(p, partial);
        PoseStack ps = event.getPoseStack();
        for (HumanoidArm arm : HumanoidArm.values()) {
            float sx = arm == HumanoidArm.RIGHT ? 1 : -1;
            Vector3f at = new Vector3f(sx * 0.4f, -0.8f, -0.42f);
            Vec3 w = contact(p, arm, partial);
            if (w != null && in > 0) {
                Vector4f clip = new Vector4f((float) (w.x - viewCam.x), (float) (w.y - viewCam.y), (float) (w.z - viewCam.z), 1).mul(VIEW).mul(PROJ);
                if (clip.w > 0.1f) {
                    float depth = Mth.clamp(clip.w, 0.34f, 0.62f);
                    at.lerp(new Vector3f(clip.x / clip.w * depth / hand.m00() + sx * HAND_SPREAD, clip.y / clip.w * depth / hand.m11(), -depth), in);
                }
            }
            Vector3f dir = new Vector3f(at).sub(sx * 0.36f, -0.66f, 0.2f).normalize();
            ps.pushPose();
            ps.last().pose().identity();
            ps.last().normal().identity();
            ps.translate(at.x, at.y, at.z);
            ps.mulPose(new Quaternionf().rotationTo(0, 1, 0, dir.x, dir.y, dir.z));
            DeployClient.arm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), p, arm);
            ps.popPose();
        }
    }
}
