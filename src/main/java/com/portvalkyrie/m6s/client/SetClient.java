package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.ChargeEntity;
import com.portvalkyrie.m6s.siege.DeployShieldBlock;
import com.portvalkyrie.m6s.siege.GadgetItem;
import com.portvalkyrie.m6s.siege.JammerEntity;
import com.portvalkyrie.m6s.siege.ShieldGeom;
import com.portvalkyrie.m6s.siege.ShieldPickup;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Setting down and taking back up the jammer, the deployable shield and the cluster charge (2026-11-16), for every
 * player in sight. The order of each motion is this mod's own design (the requirements' order; no original animation
 * exists and no footage was measured); every tick below is a tick of a hold whose length the server already had.
 * <p>
 * The thing is in the world from the moment it leaves the hand (as the reinforcement's unit is): the item in the hand
 * goes down out of view (by its OUT tick; then the item's m6s:placing model is empty), the unit comes up in the hands
 * in front of the body, is carried to its spot, and there its parts move (G5 draws them, at their real size the whole
 * way). It ends in exactly the pose the placed entity or block is drawn in and stays until that one has arrived, so
 * nothing jumps and nothing is drawn twice; a hold let go folds back into the hands and is gone.
 * <ul>
 *   <li>Jammer, 20 ticks: out by 3, on the floor at 10 (the server's thud), the handles drop 10-13, the antennas go up
 *   one after the other 12-16, the lever is thrown 14.5-16, the screen and lamp come on at 16.5, the hands leave from
 *   17. Picking it up (20) is that backwards: lever back 2-4, dark at 3.5, antennas down 5-9, handles up 9-12, lifted
 *   13-19.5.</li>
 *   <li>Shield (2026-11-16, the original mesh, its plates split out: ShieldMesh): it is in the hands in the world
 *   from the moment its kit is the item held (the kit's own model in the hand is empty), both hands on the two grips at
 *   its back, its lower plates stowed up against the top plate; the 18 ticks of its hold (2026-11-17 order) carry it,
 *   still folded, forward and down until its foot is on the floor at its free place (the server's, ShieldMessages.Plan),
 *   then, the foot locked there, pull the grips and the top plate up out of it, and the hands let go after the block is
 *   there. Picking it up (20, a proposal: the set-down's reverse): the hands out to the grips, the top plate pushed back
 *   down over the others, the base on the floor; when the server takes it (Fold) the folded unit comes up off the floor
 *   into the hands of whoever took it and goes down out of view. Every pose and tick of it is ShieldAnim's.</li>
 *   <li>Cluster charge, 20 ticks: out by 3, on the wall at 10 (its stick clip), the pins driven 10-11.5, the main hand
 *   turns the drum a quarter 12-16, armed at 16.5, the hands leave from 17.</li>
 * </ul>
 * The installer's own first-person hands are drawn on the points of the unit they hold ({@link #contact}), as
 * DeployClient does for a reinforcement; other viewers see the arms aimed at the same points (KitClientExtensions.SET).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SetClient {
    static final float[] JAM_CARRY = {3f, 1f, 10f, 0f};
    static final float[] JAM_HANDLES = {10f, 1f, 13f, 0f};
    static final float[] JAM_ANT = {12f, 0f, 14.8f, 1f};
    static final float[] JAM_LEVER = {14.5f, 0f, 16f, 1f};
    static final float JAM_ANT_GAP = 0.4f, JAM_ON = 16.5f, JAM_BACK = 17f, JAM_OUT = 3f;
    static final float[] JAM_PICK_LEVER = {2f, 1f, 4f, 0f};
    static final float[] JAM_PICK_ANT = {5f, 1f, 7.8f, 0f};
    static final float[] JAM_PICK_HANDLES = {9f, 0f, 12f, 1f};
    static final float[] JAM_PICK_LIFT = {13f, 0f, 19.5f, 1f};
    static final float JAM_PICK_OFF = 3.5f;
    /** the shield is never an item in the hand: it is out, a thing in the world, from tick 0 (its poses and ticks: ShieldAnim) */
    static final float SH_OUT = 0f;
    static final float[] CL_CARRY = {3f, 1f, 10f, 0f};
    static final float[] CL_PINS = {10f, 0f, 11.5f, 1f};
    static final float[] CL_SPIN = {12f, 0f, 16f, 90f};
    static final float CL_OUT = 3f, CL_ARMED = 16.5f, CL_BACK = 17f;
    /** the unit in the hands, from the feet: how far in front, how high (standing, crouching), per kind {jammer, -, cluster} (the shield: ShieldAnim) */
    static final float[] CARRY_AHEAD = {0.45f, 0f, 0.42f};
    static final float[] CARRY_UP = {0.95f, 0f, 1.2f};
    static final float[] CARRY_UP_LOW = {0.72f, 0f, 0.95f};
    /** it comes up into the hands from this far below, over RISE ticks; the jammer is carried tipped toward the carrier (degrees) */
    static final float CARRY_RISE = 0.35f, RISE = 2f, JAM_TIP = -25f;
    /**
     * our own first-person hands are drawn this far to their own side of the point they hold (the view's space): an
     * arm is wider than the jammer or the cluster charge is on the screen, and two of them would hide the shield
     */
    static final float HAND_SPREAD = 0.16f;
    /** ticks a hold let go takes to fold back into the hands; ticks a finished one waits for the real thing; a pick-up's ticks */
    private static final int RETURN = 5, LINGER = 10, PICK = 20;
    private static final float PX = 1 / 16f;

    private enum Kind {
        JAM_SET, JAM_PICK, SH_CARRY, SH_SET, SH_PICK, SH_FOLD, CL_SET;

        /** the shield's: its model space is the mesh's (blocks, the origin under its middle), not a block model's cell */
        boolean shield() {
            return this == SH_CARRY || this == SH_SET || this == SH_PICK || this == SH_FOLD;
        }
    }

    /** something being set down: by whom, where it goes, how far the hold is */
    private static final class Unit {
        final int player;
        final GadgetItem.Type type;
        final Vec3 spot;
        final Direction face;
        float k, yaw;
        /** a shield's free place: this client's guess at first, the server's (ShieldMessages.Plan) once it comes */
        ShieldGeom.Pose pose;
        long stoppedAt = -1;
        boolean done;

        Unit(int player, GadgetItem.Type type, Vec3 spot, Direction face) {
            this.player = player;
            this.type = type;
            this.spot = spot;
            this.face = face;
        }
    }

    /** someone bent over a jammer or a shield, taking it up (a shield: its id and free place) */
    private static final class Pick {
        final long start;
        final JammerEntity jammer;
        final long shield;
        final ShieldGeom.Pose pose;
        long endedAt = -1;
        float endedK;

        Pick(long start, JammerEntity jammer, long shield, ShieldGeom.Pose pose) {
            this.start = start;
            this.jammer = jammer;
            this.shield = shield;
            this.pose = pose;
        }
    }

    /** a shield just taken up: folding away into its taker's hands */
    private record Fold(long id, ShieldGeom.Pose pose, long start, int picker) {
    }

    /** one thing in motion, worked out for a frame: where it is and how its parts stand */
    private static final class Ctx {
        Kind kind;
        float k;
        Vec3 origin;
        Vector3f offset = new Vector3f();
        Quaternionf rot = new Quaternionf();
        float[] ant = {1, 1, 1, 1};
        float handles, lever = 1, pins = 1, spin = 90, hands;
        /** the shield's hands letting go, 0..1: out to their sides, off the grips */
        float release;
        /** the shield's plates (null: fully out, the finished mesh) */
        ShieldAnim.Plates plates;
        boolean on = true;

        /** this pose of the shield, from `origin` */
        void put(ShieldAnim.Pose p) {
            offset.set((float) (p.x - origin.x), (float) (p.y - origin.y), (float) (p.z - origin.z));
            rot.set(p.rot);
        }

        /** a point of the shield's mesh (blocks, its own space) in the world */
        Vec3 at(float x, float y, float z) {
            Vector3f p = rot.transform(new Vector3f(x, y, z)).add(offset);
            return origin.add(p.x, p.y, p.z);
        }

        /** the stack at `origin` (already taken) becomes the unit's own model space */
        void apply(PoseStack ps) {
            ps.translate(offset.x, offset.y, offset.z);
            ps.mulPose(rot);
            if (kind.shield()) {
                return;
            }
            if (kind == Kind.CL_SET) {
                ps.translate(0, 0, -0.03);
                ps.scale(0.8f, 0.8f, 0.8f);
                ps.translate(-0.5, -0.5, -7 / 16.0);
            } else {
                ps.translate(-0.5, 0, -0.5);
            }
        }

        /** a point of the unit (model px) in the world */
        Vec3 point(float x, float y, float z) {
            Matrix4f m = new Matrix4f().translate(offset).rotate(rot);
            if (kind == Kind.CL_SET) {
                m.translate(0, 0, -0.03f).scale(0.8f).translate(-0.5f, -0.5f, -7 / 16f);
            } else {
                m.translate(-0.5f, 0, -0.5f);
            }
            Vector3f p = m.transformPosition(new Vector3f(x * PX, y * PX, z * PX));
            return origin.add(p.x, p.y, p.z);
        }

        Vec3 point(float[] p) {
            return point(p[0], p[1], p[2]);
        }
    }

    private static final Map<Integer, Unit> UNITS = new HashMap<>();
    private static final Map<Integer, Pick> PICKS = new HashMap<>();
    private static final List<Fold> FOLDS = new ArrayList<>();
    /** who has a shield in the hands (its kit is the item held), and the game time it came up into them */
    private static final Map<Integer, Long> CARRIED = new HashMap<>();
    /** the server's pinned place for each player's shield set-down under way (ShieldMessages.Plan) */
    private static final Map<Integer, ShieldGeom.Pose> PLANS = new HashMap<>();
    /** standing shields drawn by their block (ShieldBlockRenderer), by place: the frame each was last drawn in */
    private static final Map<ShieldGeom.Pose, Integer> DRAWN = new HashMap<>();
    /** the ghost's place this tick, where it may stand (worked out once a tick, not every frame) */
    private static ShieldGeom.Pose ghostPose;
    private static long ghostAt = -1;
    /** frames drawn (one a level pass): a standing shield's block entity notes the one it was last drawn in */
    private static int frame;
    /** this frame's world view, kept while the local player's hands are ours (as DeployClient keeps its own) */
    private static final Matrix4f VIEW = new Matrix4f(), PROJ = new Matrix4f();
    private static Vec3 viewCam = Vec3.ZERO;
    private static long viewAt = -1;
    private static boolean lowering;

    private SetClient() {
    }

    static int frame() {
        return frame;
    }

    /** this entity has the shield's kit in the hand (the main one, or the one it is being set down from) */
    private static boolean holdsKit(Entity e) {
        return e instanceof LivingEntity l && l.isAlive() && (isKit(l.getMainHandItem()) || l.isUsingItem() && isKit(l.getUseItem()));
    }

    private static boolean isKit(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof GadgetItem g && g.type() == GadgetItem.Type.SHIELD;
    }

    /** we are looking out of this entity's own eyes */
    private static boolean own(Entity e) {
        Minecraft mc = Minecraft.getInstance();
        return e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
    }

    // ---------------------------------------------------------------- what an entity is doing

    /** the gadget this entity is setting down by holding the use key (one of ours), or null */
    private static GadgetItem setting(LivingEntity e) {
        if (!e.isUsingItem() || !(e.getUseItem().getItem() instanceof GadgetItem g)) {
            return null;
        }
        return g.type() == GadgetItem.Type.JAMMER || g.type() == GadgetItem.Type.SHIELD || g.type() == GadgetItem.Type.CLUSTER ? g : null;
    }

    private static float out(GadgetItem.Type type) {
        return type == GadgetItem.Type.SHIELD ? SH_OUT : type == GadgetItem.Type.JAMMER ? JAM_OUT : CL_OUT;
    }

    /** 0..1 of the item in the hand going down out of view as one of ours starts to be set down; -1 otherwise */
    static float lowering(LivingEntity e, float partial) {
        GadgetItem g = setting(e);
        if (g == null) {
            return -1;
        }
        float out = out(g.type());
        return out <= 0 ? 1 : Mth.clamp((g.holdTicks() - e.getUseItemRemainingTicks() + partial) / out, 0, 1);
    }

    /** the unit is out of this entity's hands, a thing in the world: the item in the hand is not drawn (m6s:placing) */
    public static boolean unitOut(LivingEntity e) {
        GadgetItem g = setting(e);
        if (g != null) {
            return g.holdTicks() - e.getUseItemRemainingTicks() >= out(g.type());
        }
        Unit u = UNITS.get(e.getId());
        if (u != null && u.stoppedAt >= 0 && !u.done) {
            return true;                                  // let go: on its way back into the hands
        }
        for (Fold f : FOLDS) {
            if (f.picker == e.getId()) {
                return true;                              // the shield just taken up is still folding into the hands
            }
        }
        return false;
    }

    /** m6s:placing for `stack` in this entity's hands: it is the one that is out */
    public static boolean unitOut(LivingEntity e, net.minecraft.world.item.ItemStack stack) {
        return (e.isUsingItem() ? e.getUseItem() == stack : e.getMainHandItem() == stack) && unitOut(e);
    }

    /** our own first-person hands are up for this entity (FirstPersonCompat) */
    static boolean drawsHands(Entity e) {
        return e instanceof LivingEntity l && (unitOut(l) || PICKS.containsKey(e.getId()) || CARRIED.containsKey(e.getId()))
                || KitClient.active(e)                        // the armour pack, the Kona station, a plate being taken
                || MirrorClient.active(e);                    // Mira's Black Mirror, carried or going into a wall
    }

    private static int total(GadgetItem.Type type) {
        return type == GadgetItem.Type.SHIELD ? GadgetItem.SHIELD_HOLD : GadgetItem.HOLD;
    }

    // ---------------------------------------------------------------- the server's word

    /** ShieldMessages.Pick: a player is (or stopped) bent over a shield (its id and place) or a jammer (shield 0) to take it up */
    static void pick(int entity, boolean on, long shield, ShieldGeom.Pose pose) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        if (!on) {
            Pick p = PICKS.get(entity);
            if (p != null && p.endedAt < 0) {
                p.endedK = Math.min(PICK, now - p.start);
                p.endedAt = now;
            }
            return;
        }
        if (!(mc.level.getEntity(entity) instanceof LivingEntity e)) {
            return;
        }
        Vec3 eye = e.getEyePosition(), look = e.getLookAngle();
        JammerEntity jammer = null;
        double best = shield != 0 ? -1 : 0.6;                 // a shield's pick-up says which shield: no jammer then
        for (JammerEntity j : ClientEntities.JAMMERS) {       // the jammer nearest the look
            Vec3 to = j.position().add(0, 0.15, 0).subtract(eye);
            double along = to.dot(look);
            if (!j.isRemoved() && along > 0 && along < 5) {
                double off = to.subtract(look.scale(along)).length();
                if (off < best) {
                    best = off;
                    jammer = j;
                }
            }
        }
        if (jammer != null || shield != 0 && pose != null) {
            PICKS.put(entity, new Pick(now, jammer, jammer != null ? 0 : shield, jammer != null ? null : pose));
        } else {
            PICKS.remove(entity);
        }
    }

    /** ShieldMessages.Fold: the shield `id` (at `pose`) was taken up; it folds away into the hands of who was on it */
    static void fold(long id, ShieldGeom.Pose pose) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        int picker = -1;
        for (Iterator<Map.Entry<Integer, Pick>> it = PICKS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Pick> en = it.next();
            if (en.getValue().shield == id) {
                picker = en.getKey();
                it.remove();
            }
        }
        FOLDS.add(new Fold(id, pose, mc.level.getGameTime(), picker));
    }

    /** ShieldMessages.Plan: the server pinned this player's shield there; a unit already going is put right */
    static void plan(int entity, ShieldGeom.Pose pose) {
        PLANS.put(entity, pose);
        Unit u = UNITS.get(entity);
        if (u != null && u.type == GadgetItem.Type.SHIELD && u.stoppedAt < 0) {
            u.pose = pose;
            PLANS.remove(entity);
        }
    }

    /** ShieldBlockRenderer: the standing shield at `pose` was drawn this frame */
    static void drawn(ShieldGeom.Pose pose) {
        if (DRAWN.size() > 256) {
            DRAWN.clear();
        }
        DRAWN.put(pose, frame);
    }

    /**
     * The plates of the standing shield `id` while someone takes it up (the top plate goes back down over them first;
     * folded once it is taken, for the frames its block is still there), else null: fully out. The block draws it with
     * its base held on the floor (ShieldAnim.planted).
     */
    static ShieldAnim.Plates platesOf(long id, float partial) {
        for (Pick p : PICKS.values()) {
            if (p.shield == id && p.jammer == null) {
                return ShieldAnim.stowing(time(p, partial));
            }
        }
        for (Fold f : FOLDS) {
            if (f.id == id) {
                return ShieldAnim.stowed();
            }
        }
        return null;
    }

    /** the shield `id` still stands in the client's world (its block not gone yet): any of its cells has it */
    private static boolean standing(Minecraft mc, long id, ShieldGeom.Pose pose) {
        net.minecraft.world.phys.AABB b = ShieldGeom.bounds(pose);
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(b.minX, b.minY - 1, b.minZ), BlockPos.containing(b.maxX, b.maxY, b.maxZ))) {
            if (mc.level.getBlockEntity(q) instanceof com.portvalkyrie.m6s.siege.DeployShieldBlockEntity be && be.entry(id) != null) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- each tick: who sets what down where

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
        for (Player p : mc.level.players()) {
            GadgetItem g = setting(p);
            Unit u = UNITS.get(p.getId());
            if (g != null) {
                if (u == null || u.stoppedAt >= 0 || u.type != g.type()) {     // a new hold: its spot is pinned now
                    u = unit(mc, p, g);
                    if (u == null) {
                        UNITS.remove(p.getId());
                        continue;
                    }
                    UNITS.put(p.getId(), u);
                }
                u.k = g.holdTicks() - p.getUseItemRemainingTicks();
                u.yaw = p.getYRot();
            } else if (u != null && u.stoppedAt < 0) {
                u.stoppedAt = now;
                u.done = u.k >= total(u.type) - 2;            // held to the end, not let go
                if (!u.done && u.k < out(u.type)) {
                    UNITS.remove(p.getId());                  // it never left the hand
                }
            }
        }
        // a shield's unit stays through its hands letting go (ShieldAnim.POST), though the block draws it by then
        UNITS.values().removeIf(u -> !(mc.level.getEntity(u.player) instanceof LivingEntity)
                || u.stoppedAt >= 0 && (now < u.stoppedAt || (!u.done ? now - u.stoppedAt >= RETURN
                : u.type == GadgetItem.Type.SHIELD ? now - u.stoppedAt >= ShieldAnim.POST : now - u.stoppedAt > LINGER || arrived(mc, u))));
        PICKS.entrySet().removeIf(en -> {
            Pick p = en.getValue();
            if (!(mc.level.getEntity(en.getKey()) instanceof LivingEntity) || now < p.start || now - p.start > PICK + 40) {
                return true;
            }
            if (p.endedAt < 0) {
                return false;
            }
            boolean taken = p.endedK >= PICK - 1;             // taken: the jammer goes with it, a shield's Fold takes over
            return now - p.endedAt >= (taken ? p.jammer != null && !p.jammer.isRemoved() ? LINGER : 2 : RETURN);
        });
        // a shield taken up: gone down out of view by FOLD, or carried on from FOLD_LIFT if its kit came into the hand
        FOLDS.removeIf(f -> now < f.start || now - f.start >= ShieldAnim.FOLD
                || now - f.start >= ShieldAnim.FOLD_LIFT && (f.picker < 0 || holdsKit(mc.level.getEntity(f.picker))));
        // who carries a shield: it comes up into the hands when its kit is taken out, and again after one was set down or
        // another taken up; one that came straight from the floor (a Fold) is up already
        CARRIED.keySet().removeIf(id -> !holdsKit(mc.level.getEntity(id)));
        for (Player p : mc.level.players()) {
            if (!holdsKit(p)) {
                continue;
            }
            Unit u = UNITS.get(p.getId());
            boolean busy = PICKS.containsKey(p.getId()) || u != null && u.stoppedAt >= 0 && u.done;
            boolean folding = false;
            for (Fold f : FOLDS) {
                folding |= f.picker == p.getId();
            }
            if (folding) {
                CARRIED.put(p.getId(), now - 100);
            } else if (busy || !CARRIED.containsKey(p.getId())) {
                CARRIED.put(p.getId(), now + (busy ? 1 : 0));
            }
        }
    }

    private static Unit unit(Minecraft mc, Player p, GadgetItem g) {
        if (g.type() == GadgetItem.Type.CLUSTER) {          // as ChargeEntity will sit (ChargeClient pins the other charges the same way)
            HitResult hit = Breakables.underCovering(mc.level, p.pick(GadgetItem.CHARGE_REACH + 0.5, 1f, false));
            if (hit instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
                return new Unit(p.getId(), g.type(), ChargeEntity.attachmentPoint(mc.level, b.getBlockPos(), b.getDirection(), ChargeEntity.Kind.CLUSTER,
                        b.getLocation()), b.getDirection());
            }
            return null;
        }
        if (g.type() == GadgetItem.Type.SHIELD) {             // the server's pinned place when it has come, else this client's own reading
            ShieldGeom.Pose pose = PLANS.remove(p.getId());
            if (pose == null) {
                HitResult aim = p == mc.player ? mc.hitResult : p.pick(p.getBlockReach(), 1f, false);
                pose = aim instanceof BlockHitResult ab && ab.getType() == HitResult.Type.BLOCK ? ShieldGeom.plan(ab, p.getYRot()) : null;
                if (pose == null || p == mc.player && ShieldGeom.check(mc.level, pose, p) != null) {
                    return null;
                }
            }
            Unit su = new Unit(p.getId(), g.type(), pose.origin(), Direction.UP);
            su.pose = pose;
            return su;
        }
        HitResult hit = p == mc.player ? mc.hitResult : p.pick(p.getBlockReach(), 1f, false);
        if (!(hit instanceof BlockHitResult b) || b.getType() != HitResult.Type.BLOCK || b.getDirection() != Direction.UP) {
            return null;
        }
        BlockPos pos = b.getBlockPos();
        return new Unit(p.getId(), g.type(), new Vec3(b.getLocation().x, pos.getY() + 1, b.getLocation().z), Direction.UP);   // JammerEntity.place
    }

    /** the real thing is in the client's world now */
    private static boolean arrived(Minecraft mc, Unit u) {
        switch (u.type) {
            case SHIELD: {    // its block draws it there AND did in the last frame (a new block entity is drawn once its chunk is rebuilt)
                Integer f = u.pose == null ? null : DRAWN.get(u.pose);
                if (f == null && u.pose != null) {
                    for (Map.Entry<ShieldGeom.Pose, Integer> d : DRAWN.entrySet()) {
                        if (d.getKey().same(u.pose)) {
                            f = d.getValue();
                        }
                    }
                }
                return f != null && f >= frame - 1;
            }
            case JAMMER:
                for (JammerEntity j : ClientEntities.JAMMERS) {
                    if (!j.isRemoved() && j.position().distanceToSqr(u.spot) < 0.35 * 0.35) {
                        return true;
                    }
                }
                return false;
            default:
                for (ChargeEntity c : ClientEntities.CHARGES) {
                    if (!c.isRemoved() && c.kind() == ChargeEntity.Kind.CLUSTER && c.position().distanceToSqr(u.spot) < 0.3 * 0.3) {
                        return true;
                    }
                }
                return false;
        }
    }

    private static void clear() {
        UNITS.clear();
        PICKS.clear();
        FOLDS.clear();
        CARRIED.clear();
        PLANS.clear();
        DRAWN.clear();
        ghostPose = null;
        viewAt = -1;
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
        }
    }

    // ---------------------------------------------------------------- where a unit is and how it stands

    private static int index(Kind kind) {
        return kind == Kind.CL_SET ? 2 : 0;
    }

    /** the unit in `e`'s hands: carried `c` (0 where it goes .. 1 in the hands), put into ctx's offset and turn */
    private static void carry(Ctx ctx, Entity e, float c, float rise, Quaternionf there, float partial) {
        if (c <= 0 || e == null) {
            ctx.rot.set(there);
            return;
        }
        int i = index(ctx.kind);
        float yawDeg = e.getViewYRot(partial), yaw = yawDeg * Mth.DEG_TO_RAD;
        double up = (e.isCrouching() ? CARRY_UP_LOW[i] : CARRY_UP[i]) - CARRY_RISE * (1 - rise);
        Vec3 hands = e.getPosition(partial).add(-Mth.sin(yaw) * CARRY_AHEAD[i], up, Mth.cos(yaw) * CARRY_AHEAD[i]);
        Vec3 off = hands.subtract(ctx.origin).scale(c);
        ctx.offset.set((float) off.x, (float) off.y, (float) off.z);
        Quaternionf here = i == 0 ? Axis.YP.rotationDegrees(-yawDeg).mul(Axis.XP.rotationDegrees(JAM_TIP)) : Axis.YP.rotationDegrees(180 - yawDeg);
        ctx.rot.set(there).slerp(here, c);
    }

    /** the shield in `e`'s hands this frame (ShieldAnim.carry): lowered by `drop`, lifted `raise` for a set-down */
    private static ShieldAnim.Pose inHands(Entity e, float partial, float drop, float raise) {
        return ShieldAnim.carry(new ShieldAnim.Pose(), e.getEyePosition(partial), e.getPosition(partial), e.getViewYRot(partial), e.getViewXRot(partial),
                own(e), e.isCrouching(), drop, raise);
    }

    /** the shield standing where its block is (or will be): its free place and turn (siege/ShieldGeom.Pose) */
    private static ShieldAnim.Pose standing(ShieldGeom.Pose pose) {
        return ShieldAnim.standing(new ShieldAnim.Pose(), pose);
    }

    /** a shield carried, neither being set down nor taken up: up into the hands since `since` */
    private static Ctx carried(Entity e, long since, float partial) {
        Ctx c = new Ctx();
        c.kind = Kind.SH_CARRY;
        c.origin = e.getPosition(partial);
        float up = Anim.easeOut(Anim.phase(Minecraft.getInstance().level.getGameTime() - since + partial, 0, ShieldAnim.DRAW));
        c.k = up;
        c.put(inHands(e, partial, ShieldAnim.DRAW_FROM * (1 - up), 0));
        c.hands = up;
        c.plates = ShieldAnim.stowed();
        return c;
    }

    private static Quaternionf faceTurn(Direction face) {       // GadgetRenderer.faceTo
        return switch (face) {
            case UP -> Axis.XP.rotationDegrees(-90);
            case DOWN -> Axis.XP.rotationDegrees(90);
            default -> Axis.YP.rotationDegrees(-face.toYRot());
        };
    }

    /** a unit being set down (or folding back after its hold was let go) at this frame */
    private static Ctx ctx(Unit u, float partial) {
        Minecraft mc = Minecraft.getInstance();
        Entity e = mc.level.getEntity(u.player);
        int total = total(u.type);
        float k;
        if (u.stoppedAt < 0) {
            k = e instanceof LivingEntity l && setting(l) != null ? total - l.getUseItemRemainingTicks() + partial : u.k;
        } else if (u.done) {
            k = total + (u.type == GadgetItem.Type.SHIELD ? mc.level.getGameTime() - u.stoppedAt + partial : 0);   // the shield's hands let go after it
        } else {
            k = u.k * (1 - Anim.easeInOut((mc.level.getGameTime() - u.stoppedAt + partial) / RETURN));
        }
        Ctx c = new Ctx();
        c.k = k;
        c.origin = u.spot;
        float out = out(u.type), rise = Anim.easeOut(Anim.phase(k, out, out + RISE));
        switch (u.type) {
            case JAMMER -> {
                c.kind = Kind.JAM_SET;
                for (int i = 0; i < 4; i++) {
                    c.ant[i] = G5.at(JAM_ANT, k - JAM_ANT_GAP * i);
                }
                c.handles = G5.at(JAM_HANDLES, k);
                c.lever = G5.at(JAM_LEVER, k);
                c.on = k >= JAM_ON;
                carry(c, e, G5.at(JAM_CARRY, k), rise, Axis.YP.rotationDegrees(-u.yaw), partial);
                c.hands = Anim.easeOut(Anim.phase(k, out, out + 1.5f)) * (1 - Anim.easeInOut(Anim.phase(k, JAM_BACK, total)));
            }
            case SHIELD -> {
                c.kind = Kind.SH_SET;
                c.origin = u.pose.origin();
                ShieldAnim.Pose stand = standing(u.pose);
                c.plates = k >= total ? null : ShieldAnim.deploying(k);   // (let go early: k runs back, the top plate goes back down)
                if (e == null || k >= ShieldAnim.SET_DOWN) {   // its foot on the floor: locked there (fully out: exactly as the block draws it)
                    c.put(ShieldAnim.planted(new ShieldAnim.Pose(), stand, c.plates));
                } else {
                    c.put(ShieldAnim.set(new ShieldAnim.Pose(), inHands(e, partial, 0, ShieldAnim.raise(k)), stand, k));
                }
                c.release = ShieldAnim.released(k - total);
                c.hands = 1 - c.release;
            }
            default -> {
                c.kind = Kind.CL_SET;
                c.pins = G5.at(CL_PINS, k);
                c.spin = G5.at(CL_SPIN, k);
                c.on = k >= CL_ARMED;
                carry(c, e, G5.at(CL_CARRY, k), rise, faceTurn(u.face), partial);
                c.hands = Anim.easeOut(Anim.phase(k, out, out + 1.5f)) * (1 - Anim.easeInOut(Anim.phase(k, CL_BACK, total)));
            }
        }
        return c;
    }

    /** ticks into a pick-up as it shows: counted, held at the end once taken, run back when let go */
    private static float time(Pick p, float partial) {
        long now = Minecraft.getInstance().level.getGameTime();
        if (p.endedAt < 0) {
            return Math.min(PICK, now - p.start + partial);
        }
        return p.endedK >= PICK - 1 ? PICK : p.endedK * (1 - Anim.easeInOut((now - p.endedAt + partial) / RETURN));
    }

    private static Ctx ctx(int player, Pick p, float partial) {
        Entity e = Minecraft.getInstance().level.getEntity(player);
        Ctx c = new Ctx();
        float k = c.k = time(p, partial);
        if (p.jammer != null) {
            c.kind = Kind.JAM_PICK;
            c.origin = p.jammer.getPosition(partial);
            for (int i = 0; i < 4; i++) {
                c.ant[i] = G5.at(JAM_PICK_ANT, k - JAM_ANT_GAP * (3 - i));
            }
            c.handles = G5.at(JAM_PICK_HANDLES, k);
            c.lever = G5.at(JAM_PICK_LEVER, k);
            c.on = k < JAM_PICK_OFF;
            carry(c, e, G5.at(JAM_PICK_LIFT, k), 1, Axis.YP.rotationDegrees(-p.jammer.getYRot()), partial);
            c.hands = Anim.easeOut(Anim.phase(k, 0, 2));
        } else {
            c.kind = Kind.SH_PICK;
            c.origin = p.pose.origin();
            c.plates = ShieldAnim.stowing(k);                 // (the block draws the shield: ShieldBlockRenderer asks platesOf)
            c.put(ShieldAnim.planted(new ShieldAnim.Pose(), standing(p.pose), c.plates));   // the base held on the floor, as the block draws it
            c.hands = Anim.easeInOut(Anim.phase(k, ShieldAnim.PICK_REACH0, ShieldAnim.PICK_REACH1));   // out to the grips; it does not move
        }
        return c;
    }

    private static Ctx ctx(Fold f, float partial) {
        Minecraft mc = Minecraft.getInstance();
        Ctx c = new Ctx();
        float k = c.k = mc.level.getGameTime() - f.start + partial;
        c.kind = Kind.SH_FOLD;
        c.origin = f.pose.origin();
        c.plates = ShieldAnim.stowed();
        Entity e = f.picker < 0 ? null : mc.level.getEntity(f.picker);
        ShieldAnim.Pose stand = ShieldAnim.planted(new ShieldAnim.Pose(), standing(f.pose), c.plates);   // folded, on the floor
        if (e == null) {
            c.put(stand);
            c.offset.add(0, 0.4f * Anim.easeInOut(Anim.phase(k, 0, ShieldAnim.FOLD_LIFT)), 0);   // nobody known to take it: it only leaves the floor
            return c;
        }
        boolean stays = holdsKit(e);                          // its kit came into the empty hand: it is carried on from here
        c.put(ShieldAnim.fold(new ShieldAnim.Pose(), stand, inHands(e, partial, ShieldAnim.stow(k, stays), 0), k));
        c.hands = stays ? 1 : 1 - Anim.easeInOut(Anim.phase(k, ShieldAnim.FOLD - 2, ShieldAnim.FOLD));
        return c;
    }

    /** what this entity has its hands on right now, or null */
    private static Ctx of(Entity e, float partial) {
        Unit u = UNITS.get(e.getId());
        if (u != null && (u.type == GadgetItem.Type.SHIELD || !(u.stoppedAt >= 0 && u.done))) {   // (a shield's hands let go after it is done)
            Ctx c = ctx(u, partial);
            return c.k >= out(u.type) ? c : null;
        }
        Pick p = PICKS.get(e.getId());
        if (p != null) {
            return ctx(e.getId(), p, partial);
        }
        for (Fold f : FOLDS) {
            if (f.picker == e.getId()) {
                return ctx(f, partial);
            }
        }
        Long since = CARRIED.get(e.getId());
        return since == null || since > Minecraft.getInstance().level.getGameTime() ? null : carried(e, since, partial);
    }

    /** the jammer as its renderer is to draw it while someone takes it up ({how its parts stand, where}), or null: as it stands */
    static JamPose jam(JammerEntity j, float partial) {
        for (Map.Entry<Integer, Pick> en : PICKS.entrySet()) {
            if (en.getValue().jammer == j) {
                Ctx c = ctx(en.getKey(), en.getValue(), partial);
                return new JamPose(c.ant, c.handles, c.lever, c.on, c.offset, c.rot);
            }
        }
        return null;
    }

    record JamPose(float[] ant, float handles, float lever, boolean on, Vector3f offset, Quaternionf rot) {
    }

    // ---------------------------------------------------------------- the hands on it

    /** 0..1: how far this entity's hands are on the unit (0: none of ours) */
    static float hands(Entity e, float partial) {
        float kit = KitClient.hands(e, partial);            // the armour pack's and the Kona station's (their own class)
        if (kit > 0) {
            return kit;
        }
        float mirror = MirrorClient.hands(e, partial);      // the Black Mirror's (its own class)
        if (mirror > 0) {
            return mirror;
        }
        Ctx c = of(e, partial);
        return c == null ? 0 : c.hands;
    }

    /**
     * Where this entity's hand is on the thing it sets down or takes up, in the world; null when it does neither.
     * (The carrier's left is the jammer's +x and the shield's and the cluster's -x: each hand takes its own side.)
     */
    static Vec3 contact(Entity e, HumanoidArm arm, float partial) {
        Vec3 kit = KitClient.contact(e, arm, partial);
        if (kit != null) {
            return kit;
        }
        Vec3 mirror = MirrorClient.contact(e, arm, partial);
        if (mirror != null) {
            return mirror;
        }
        Ctx c = of(e, partial);
        if (c == null) {
            return null;
        }
        boolean right = arm == HumanoidArm.RIGHT;
        boolean main = !(e instanceof LivingEntity l) || l.getMainArm() == arm;
        float k = c.k;
        switch (c.kind) {
            case JAM_SET: {
                Vec3 grip = c.point(G5.jammerGrip(!right, c.handles));
                if (right) {                                  // from its handle over to the lever, and round with it
                    return grip.lerp(c.point(G5.jammerLever(c.lever)), Anim.easeInOut(Anim.phase(k, 11, 13.5f)));
                }
                return grip.lerp(c.point(10.4f, 2.7f, 8.6f), Anim.easeInOut(Anim.phase(k, 12, 13.5f)));   // braced on the deck
            }
            case JAM_PICK: {
                Vec3 grip = c.point(G5.jammerGrip(!right, c.handles));
                if (right) {
                    return c.point(G5.jammerLever(c.lever)).lerp(grip, Anim.easeInOut(Anim.phase(k, 5, 10)));
                }
                return c.point(10.4f, 2.7f, 8.6f).lerp(grip, Anim.easeInOut(Anim.phase(k, 8, 11)));
            }
            case SH_CARRY:
            case SH_SET:
            case SH_PICK:
            case SH_FOLD: {                                   // each hand on its own grip at the back; letting go: out to its side and back
                Vector3f g = ShieldMesh.grip(right);
                float side = (right ? 1 : -1) * ShieldAnim.RELEASE_SIDE * c.release;
                return c.at(g.x + side, g.y - 0.05f * c.release, g.z + ShieldAnim.RELEASE_BACK * c.release);
            }
            default: {
                Vec3 side = c.point(right ? 12.2f : 3.8f, 8, 9.4f);
                if (!main) {
                    return side;
                }
                double a = Math.toRadians(c.spin + (right ? -30 : 210));          // on the drum's rim, round with it
                Vec3 drum = c.point(8 + 1.7f * (float) Math.cos(a), 8 + 1.7f * (float) Math.sin(a), 13.2f);
                return side.lerp(drum, Anim.easeInOut(Anim.phase(k, 10.5f, 12)));
            }
        }
    }

    // ---------------------------------------------------------------- drawing

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || mc.level == null) {
            return;
        }
        frame++;
        if (mc.player != null && (UNITS.containsKey(mc.player.getId()) || PICKS.containsKey(mc.player.getId()) || !FOLDS.isEmpty()
                || CARRIED.containsKey(mc.player.getId()))) {
            VIEW.set(event.getPoseStack().last().pose());     // for our own hands, later this frame
            PROJ.set(event.getProjectionMatrix());
            viewCam = event.getCamera().getPosition();
            viewAt = mc.level.getGameTime();
        }
        if (UNITS.isEmpty() && FOLDS.isEmpty() && CARRIED.isEmpty()) {
            return;
        }
        float partial = event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (Unit u : UNITS.values()) {
            if (u.stoppedAt >= 0 && u.done && arrived(mc, u)) {
                continue;                                     // the real one is here: never both
            }
            Ctx c = ctx(u, partial);
            if (c.k >= out(u.type)) {
                draw(mc, ps, buffers, cam, c);
            }
        }
        for (Fold f : FOLDS) {
            if (!standing(mc, f.id, f.pose)) {                // (its block is still drawn until it is gone)
                draw(mc, ps, buffers, cam, ctx(f, partial));
            }
        }
        long now = mc.level.getGameTime();
        for (Map.Entry<Integer, Long> en : CARRIED.entrySet()) {      // the shields carried: not while their carrier's hands are on another
            Entity e = mc.level.getEntity(en.getKey());
            if (e == null || UNITS.containsKey(en.getKey()) || en.getValue() > now) {
                continue;
            }
            boolean folding = false;
            for (Fold f : FOLDS) {
                folding |= f.picker == en.getKey();
            }
            Pick pick = PICKS.get(en.getKey());
            if (folding || pick != null && time(pick, partial) >= 3) {
                continue;
            }
            Ctx c = carried(e, en.getValue(), partial);
            if (pick != null) {                               // reaching for a standing one: the one carried goes down out of the way first
                c.put(inHands(e, partial, ShieldAnim.DRAW_FROM * Anim.easeInOut(time(pick, partial) / 3), 0));
            }
            draw(mc, ps, buffers, cam, c);
            if (pick == null && e == mc.player) {
                ghost(mc, ps, buffers, cam);
            }
        }
        buffers.endBatch(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        ShieldMesh.finish(buffers);
    }

    /**
     * For the one carrying a shield: a see-through one where it would stand if the hold began now (as unit() and the
     * server pin it: the point aimed at, the look's yaw, siege/ShieldGeom), only where it may stand. Worked out once a
     * tick. Not outside the Siege mode (nothing could be set down there).
     */
    private static void ghost(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam) {
        long now = mc.level.getGameTime();
        if (ghostAt != now) {
            ghostAt = now;
            ghostPose = null;
            if (com.portvalkyrie.m6s.match.SiegeMode.gadgets(mc.player) && mc.hitResult instanceof BlockHitResult b
                    && b.getType() == HitResult.Type.BLOCK) {
                ShieldGeom.Pose pose = ShieldGeom.plan(b, mc.player.getYRot());
                ghostPose = pose != null && ShieldGeom.check(mc.level, pose, mc.player) == null ? pose : null;
            }
        }
        ShieldGeom.Pose pose = ghostPose;
        if (pose == null) {
            return;
        }
        ps.pushPose();
        ps.translate(pose.x() - cam.x, pose.y() - cam.y, pose.z() - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(pose.turn()));
        ShieldMesh.draw(ps, buffers, LevelRenderer.getLightColor(mc.level, BlockPos.containing(pose.world(0, 0.3, 0))), ShieldAnim.GHOST_ALPHA);
        ps.popPose();
    }

    private static void draw(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, Ctx c) {
        int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(c.origin.add(c.offset.x, c.offset.y + 0.3, c.offset.z)));
        ps.pushPose();
        ps.translate(c.origin.x - cam.x, c.origin.y - cam.y, c.origin.z - cam.z);
        c.apply(ps);
        switch (c.kind) {
            case JAM_SET -> G5.jammer(ps, buffers, light, c.ant, c.handles, c.lever, c.on, c.on);
            case CL_SET -> G5.cluster(ps, buffers, light, c.pins, c.spin, 0, 0, c.on);
            default -> ShieldMesh.draw(ps, buffers, light, 1f, c.plates);
        }
        ps.popPose();
    }

    /**
     * First person: once the unit is out of the hand (or one is being taken up) the hand pass is ours: nothing else
     * draws a hand or an item (TACZ skips a cancelled event), and both own arms are drawn with their hands on the
     * unit. A pick-up starts with whatever is held going down out of view for two ticks.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || DeployClient.drawsHands(p)) {
            return;
        }
        Pick pick = PICKS.get(p.getId());
        if (pick != null && pick.endedAt < 0 && !UNITS.containsKey(p.getId())) {
            float k = time(pick, event.getPartialTick());
            if (k < 2) {
                if (!lowering) {
                    event.getPoseStack().pushPose();
                    event.getPoseStack().translate(0, -0.9f * k * k / 4, 0);
                    lowering = true;
                }
                return;
            }
        }
        if (of(p, event.getPartialTick()) == null) {
            return;
        }
        event.setCanceled(true);
        if (event.getHand() == InteractionHand.MAIN_HAND && viewAt >= 0 && mc.level.getGameTime() - viewAt <= 2) {
            ownHands(mc, p, event);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onRenderHandEnd(RenderHandEvent event) {
        if (lowering) {
            lowering = false;
            event.getPoseStack().popPose();
        }
    }

    /** as DeployClient.ownHands: each arm's hand on its point of the unit as the world was just drawn, coming in from below */
    private static void ownHands(Minecraft mc, LocalPlayer p, RenderHandEvent event) {
        float partial = event.getPartialTick();
        Matrix4f hand = RenderSystem.getProjectionMatrix();
        Ctx ctx = of(p, partial);
        if (ctx == null) {
            return;
        }
        float in = ctx.hands, spread = HAND_SPREAD;
        PoseStack ps = event.getPoseStack();
        for (HumanoidArm arm : HumanoidArm.values()) {
            float sx = arm == HumanoidArm.RIGHT ? 1 : -1;
            Vector3f at = new Vector3f(sx * 0.4f, -0.8f, -0.42f);
            Vec3 w = contact(p, arm, partial);
            if (w != null && in > 0) {
                Vector4f clip = new Vector4f((float) (w.x - viewCam.x), (float) (w.y - viewCam.y), (float) (w.z - viewCam.z), 1).mul(VIEW).mul(PROJ);
                if (clip.w > 0.1f) {
                    float depth = Mth.clamp(clip.w, 0.34f, 0.62f);
                    at.lerp(new Vector3f(clip.x / clip.w * depth / hand.m00() + sx * spread, clip.y / clip.w * depth / hand.m11(), -depth), in);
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

    /** a pick-up's own ticks (ShieldPickup's, Jammer's): the same second */
    static {
        assert PICK == ShieldPickup.TICKS;
    }
}
