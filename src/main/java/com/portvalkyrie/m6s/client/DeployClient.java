package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.Anim;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.DeployMessage;
import com.portvalkyrie.m6s.siege.BarricadeBlock;
import com.portvalkyrie.m6s.siege.Deploys;
import com.portvalkyrie.m6s.siege.ReinforcedWallBlock;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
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
 * Who is putting up a barricade or a reinforcement right now, as the server told us (one message starts it, one stops
 * it: everything here hangs on that one attempt and its clock). Drives the hand motion and draws what is going up.
 * Barricade: the boards slide down out of the top of the frame.
 * <p>
 * Reinforcement (2026-11-15, after the footage record: weapon down, the folded unit set at the foot of the wall, both
 * hands on its top frame raising it as the slats unfold from the floor up, a hand over to the lever, the lock thrown,
 * the hands back). The unit is a thing in the world from the moment it leaves the hands (it is never handed from a
 * hand model to a world model): every viewer sees the same pieces, the finished block's own (the reinforced_ghost_*
 * models, cut from the same shapes by tools/make_wallhatch_assets.py), moved, never scaled:
 * <ul>
 *   <li>the wall: its half-cell leaves stand folded one behind the other at the wall's foot, and spread upward under
 *   the top beam (each leaf's foot rises in step, the leaves overlapping until they are up); the lock lever lies
 *   along its bar and is thrown upright at LOCK, when the anchor heads seat and their crosses punch out of the far
 *   side of the wood;</li>
 *   <li>the hatch: a beam with three slat panels to each side, folded up in a zigzag on their hinges; set down across
 *   the hatch, the panels turn flat outward; the lock lever is swung out square to the beam at LOCK, when the bolts
 *   go in. In first person, like the wall (no camera change for anyone).</li>
 * </ul>
 * The installer's own first-person hands are put where the world pieces they hold are on the screen
 * ({@link #contact}); other viewers see the arms aimed at the same points (KitClientExtensions). A cancelled unit
 * folds back and is gone; a finished one keeps its last frame until the steel blocks arrive.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class DeployClient {
    /**
     * shares of the 2 s reinforcement, wall and hatch alike (ticks of its 40): the weapon is down by LOWER (3), when the
     * folded unit comes out; it is on the floor at PLACED (6: the contact piece of Cues.REINFORCE), both hands on its
     * top frame by GRIP (9), it unfolds to TOP (24: the rise piece runs from 9 to 25.8), the main hand is on the lock
     * lever by LEVER (27), the lever thrown at LOCK (30: the lock piece's clank), the hands leave from SETTLED (33)
     */
    public static final float LOWER = 0.075f, PLACED = 0.15f, GRIP = 0.225f, TOP = 0.6f, LEVER = 0.675f, LOCK = 0.75f, SETTLED = 0.825f;
    private static final float PX = 1 / 16f;
    /**
     * the wall unit, as tools/make_wallhatch_assets.py builds it: how far a folded leaf stands in front of the one
     * under it, how proud the top beam is, the lock bar's height in its cell, the lever's pivot (from the panel's
     * middle, toward the defender's right), its length and how far out it is
     */
    private static final float LEAF_GAP = 0.8f * PX, BEAM_OUT = 2.5f * PX, RAM_Y = 8.5f * PX, LEVER_OFF = -2.4f * PX, LEVER_LEN = 8.5f * PX,
            LEVER_Z = -2.55f * PX;
    /**
     * the hatch unit, by the same script: the beam's half width, the knob's place along the beam and the lever's
     * length (shares of the unit's size); a panel's thickness, the beam's height, the unit's foot over the hatch;
     * how steep the folded panels stand (degrees)
     */
    private static final float BEAM_HALF = 0.074f, KNOB_X = 0.684f, LEVER_ARM = 0.335f, PANEL_T = 0.5f * PX, BEAM_T = 1.2f * PX,
            TOP_Y = 16.02f * PX, FOLD = 78f;
    private static final int RETRACT = 8;   // ticks a cancelled unit takes to fold back
    private static final int HANDS_BACK = 5;   // ticks a cancelled barricade's hands and nail gun take to go (looks only: nothing is locked)
    private static final int LINGER = 6;    // ticks a finished one waits for its blocks

    private static final List<ResourceLocation> GHOSTS = new ArrayList<>();
    private static final ResourceLocation RAM_MID = ghost("ram_mid");
    private static final ResourceLocation RAM_SEAM = ghost("ram_seam");
    private static final ResourceLocation LEVER_MID = ghost("lever_mid");
    private static final ResourceLocation LEVER_SEAM = ghost("lever_seam");
    /** the wall's leaves by "part_side_lo|hi", its anchor heads and their crosses on the far side by "part_side" */
    private static final Map<String, ResourceLocation> LEAVES = new HashMap<>();
    private static final Map<String, ResourceLocation> HEADS = new HashMap<>();
    private static final Map<String, ResourceLocation> CROSSES = new HashMap<>();
    /** the hatch unit's parts by "size_part" (size 1, 2, 3; a 3 x 3's are drawn from its centre cell) */
    private static final Map<String, ResourceLocation> HATCH = new HashMap<>();

    static {
        for (ReinforcedWallBlock.Part part : ReinforcedWallBlock.Part.values()) {
            for (ReinforcedWallBlock.Side side : ReinforcedWallBlock.Side.values()) {
                String key = part.getSerializedName() + "_" + side.getSerializedName();
                LEAVES.put(key + "_lo", ghost("leaf_" + key + "_lo"));
                LEAVES.put(key + "_hi", ghost("leaf_" + key + "_hi"));
                HEADS.put(key, ghost("heads_" + key));
                CROSSES.put(key, ghost("crosses_" + key));
            }
        }
        for (int size = 1; size <= 3; size++) {
            for (String part : new String[]{"beam", "panel_n0", "panel_n1", "panel_n2", "panel_s0", "panel_s1", "panel_s2", "bolts", "lever", "tips"}) {
                HATCH.put(size + "_" + part, ghost("hatch" + size + "_" + part));
            }
        }
    }

    private static ResourceLocation ghost(String name) {
        ResourceLocation id = new ResourceLocation(M6S.MODID, "block/reinforced_ghost_" + name);
        GHOSTS.add(id);
        return id;
    }

    /** the ghost models, baked on their own (ClientSetup) since no block uses them */
    public static List<ResourceLocation> ghosts() {
        return GHOSTS;
    }

    private static final class Deploy {
        final int entity;
        final Deploys.Kind kind;
        final List<BlockPos> cells;
        final Direction dir;
        final long start;
        final int duration;
        boolean fired;      // the lock's dust is out
        int shots;          // the barricade's nails in
        long stoppedAt = -1;
        boolean cancelled;
        float stoppedT;

        Deploy(int entity, Deploys.Kind kind, List<BlockPos> cells, Direction dir, long start, int duration) {
            this.entity = entity;
            this.kind = kind;
            this.cells = cells;
            this.dir = dir;
            this.start = start;
            this.duration = duration;
        }

        float t(long now, float partial) {
            return Math.max(0, Math.min(1, (now - start + partial) / duration));
        }
    }

    private static final Map<Integer, Deploy> ACTIVE = new HashMap<>();
    /** entity id -> how its last deploy stopped (true cancelled), until it starts another: the gauge's ending */
    private static final Map<Integer, Boolean> STOPPED = new HashMap<>();

    /** how this entity's last deploy ended: true cancelled, false done, null not known */
    static Boolean stopped(Entity e) {
        return STOPPED.get(e.getId());
    }

    /** reinforcements that just stopped: dropping back (cancelled) or waiting for their blocks (finished) */
    private static final List<Deploy> LEAVING = new ArrayList<>();
    /** entity id -> the attempt its deploy's sound bundle runs under (SoundCues): for the stop that never came */
    private static final Map<Integer, Integer> SOUNDS = new HashMap<>();
    /** the local player's wall reinforcement stance (R6): gliding from where they stood to the panel's middle, facing it */
    private static Vec3 standFrom, standTo;
    private static float yawFrom, yawTo;
    private static final int GLIDE = 5;
    /**
     * this frame's world view, kept while the local player deploys: the rotation and the projection the world was drawn
     * with and the camera's place, so that the first-person hands can be put where a point of the world is on screen
     */
    private static final Matrix4f VIEW = new Matrix4f(), PROJ = new Matrix4f();
    private static Vec3 viewCam = Vec3.ZERO;
    private static long viewAt = -1;
    /** the hand event now being handled has our own push on its stack (the weapon on its way down) */
    private static boolean lowering;

    private DeployClient() {
    }

    public static void handle(DeployMessage m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        boolean local = mc.player != null && mc.player.getId() == m.entityId();
        long now = mc.level.getGameTime();
        if (m.kind() == null || m.duration() <= 0 || m.cells().isEmpty()) {
            STOPPED.put(m.entityId(), m.duration() < 0);
            Deploy d = ACTIVE.remove(m.entityId());
            // a reinforcement always (rewound, or its last frame until the steel arrives); a barricade when it was
            // cancelled: its boards go back up and the hands and the nail gun come down, instead of vanishing
            if (d != null && (d.kind != Deploys.Kind.BARRICADE || m.duration() < 0)) {
                d.stoppedT = d.t(now, 0);
                d.stoppedAt = now;
                d.cancelled = m.duration() < 0;
                LEAVING.add(d);
            }
            SOUNDS.remove(m.entityId(), (Integer) m.attempt());
            if (m.duration() < 0) {   // cancelled: this deploy's pieces stop (its attempt's bundle), every other goes on
                SoundCues.cancel(m.entityId(), m.attempt());
            } else {                  // done: the lock or the knock rings out
                SoundCues.done(m.entityId(), m.attempt());
            }
            if (local) {
                standTo = null;            // cancelled or done: free at once
            }
            return;
        }
        LEAVING.removeIf(d -> d.entity == m.entityId());
        STOPPED.remove(m.entityId());
        ACTIVE.put(m.entityId(), new Deploy(m.entityId(), m.kind(), m.cells(), m.dir(), now, m.duration()));
        playSound(mc, m);
        if (local) {
            standTo = null;                // a new deploy of our own: its stance starts over (never for someone else's)
        }
        if (local && m.kind() == Deploys.Kind.WALL) {     // R6: done from the panel's middle, facing it
            standTo = Deploys.standSpot(mc.level, mc.player, m.cells(), m.dir());
            standFrom = mc.player.position();
            yawFrom = mc.player.getYRot();
            yawTo = m.dir().getOpposite().toYRot();
        }
        // wall and hatch alike are done in the view the player is in (first person: the hands on the unit); nobody's
        // camera type is ever changed for a deploy, their own or anyone else's
    }

    /**
     * The deploy's sound, from the middle of what goes up: the pieces of the user's clip (siege/Cues), played here as
     * one bundle per deploying player and attempt (SoundCues), so that a cancel can stop exactly that one. (The server
     * used to play one sound and cut it by sound id for everyone in earshot, which cut a second player's too.)
     */
    private static void playSound(Minecraft mc, DeployMessage m) {
        double x = 0, y = 0, z = 0;
        for (BlockPos c : m.cells()) {
            x += c.getX() + 0.5;
            y += c.getY() + 0.5;
            z += c.getZ() + 0.5;
        }
        int n = m.cells().size();
        SOUNDS.put(m.entityId(), m.attempt());
        SoundCues.start(m.entityId(), m.attempt(), com.portvalkyrie.m6s.siege.Cues.of(m.kind()), Math.floor(x / n) + 0.5,
                Math.floor(y / n) + 0.5, Math.floor(z / n) + 0.5);
    }

    /** 0..1 while the entity is deploying, -1 otherwise. */
    public static float progress(Entity e, float partialTick) {
        Deploy d = ACTIVE.get(e.getId());
        if (d == null) {
            return -1;
        }
        float t = (e.level().getGameTime() - d.start + partialTick) / d.duration;
        if (t > 1.6f) {  // the stop never came
            ACTIVE.remove(e.getId());
            Integer attempt = SOUNDS.remove(e.getId());
            if (attempt != null) {
                SoundCues.done(e.getId(), attempt);   // long over: nothing left to cut
            }
            return -1;
        }
        return Math.max(0, Math.min(1, t));
    }

    /**
     * A barricade this entity just cancelled, while its hands are still on their way down: {where it stopped (0..1 of
     * the deploy), how far the hands are gone (0..1)}, or null. Looks only: the deploy itself is over.
     */
    static float[] handsBack(Entity e, float partial) {
        if (ACTIVE.containsKey(e.getId())) {
            return null;
        }
        for (Deploy d : LEAVING) {
            if (d.entity == e.getId() && d.kind == Deploys.Kind.BARRICADE && d.cancelled) {
                float u = (e.level().getGameTime() - d.stoppedAt + partial) / HANDS_BACK;
                return u < 0 || u >= 1 ? null : new float[]{d.stoppedT, u};
            }
        }
        return null;
    }

    /** our own first-person hands are up for this entity: a deploy's, or a cancelled barricade's on their way down */
    static boolean drawsHands(Entity e) {
        return handsFree(e) || handsBack(e, 0) != null;
    }

    /** What the entity is deploying, or null. */
    public static Deploys.Kind kind(Entity e) {
        Deploy d = ACTIVE.get(e.getId());
        return d == null ? null : d.kind;
    }

    /** how far the unit has unfolded (0 folded, 1 open): the wall's leaves up, the hatch's panels flat */
    public static float rise(float t) {
        return Anim.easeInOut(Anim.phase(t, GRIP, TOP));
    }

    /** the lock lever's throw (0 stowed .. 1 thrown), the main hand on its end */
    public static float leverTurn(float t) {
        return Anim.easeInOut(Anim.phase(t, LEVER, LOCK));
    }

    /** the folded unit still in the hands (1) .. set down where it goes (0) */
    public static float carried(float t) {
        return 1 - Anim.easeInOut(Anim.phase(t, LOWER, PLACED));
    }

    /** the anchors' kick: a jolt right at the lock, dying away */
    public static float lockKick(float t) {
        float k = (t - LOCK) / 0.08f;
        return k < 0 || k > 1 ? 0 : (float) Math.sin(k * Math.PI);
    }

    /** how steep the hatch's panels stand (degrees: FOLD folded, 0 flat) */
    private static float fold(float t, float keep) {
        return FOLD * (1 - rise(t) * keep);
    }

    // ---------------------------------------------------------------- the unit in the world, and the hands on it

    /** the carried wall unit: tipped toward the installer (degrees), off the wall and off the floor (blocks) */
    private static final float CARRY_TILT = 25, CARRY_OUT = 0.12f, CARRY_UP = 0.7f;
    /** the carried hatch unit: at most this far (level) from where it goes */
    private static final double CARRY_FAR = 1.1;

    /** a wall deploy's panel: its foot row, its height and width in cells, and its frame in the world */
    private record Panel(int minY, int height, int min, int width, Direction left, Vec3 foot, Vec3 u, Vec3 n) {
        /** uu toward the defender's left from the panel's middle, v up from its foot, nn out of the wall into the room */
        Vec3 at(double uu, double v, double nn) {
            return foot.add(u.scale(uu)).add(0, v, 0).add(n.scale(nn));
        }
    }

    /**
     * The pilot soft wall (walls2, section 6): its steel goes on its thin face, 5/16 inside the cell's (SoftWallCore: steel
     * n 5..6, drywall n 6..10; SoftWallRenderer draws the placed reinforced wall there), so the unit, its hands and its lock
     * go up there too and its last pose meets the placed model; its crosses come out of the attacker face (n 10, 6/16 inside
     * the cell's far face). 0 for any other wall.
     */
    private static final float THIN = 5 * PX, THIN_FAR = 6 * PX;

    private static float thin(Deploy d) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || d.dir.getAxis() == Direction.Axis.Y) {
            return 0;
        }
        for (BlockPos c : d.cells) {
            if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(mc.level.getBlockState(c))) {
                return THIN;
            }
        }
        return 0;
    }

    private static Panel panel(Deploy d) {
        Direction left = d.dir.getAxis().isHorizontal() ? d.dir.getClockWise() : Direction.NORTH;   // UP has no left
        Direction.Axis along = left.getAxis();
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE, min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (BlockPos c : d.cells) {
            minY = Math.min(minY, c.getY());
            maxY = Math.max(maxY, c.getY());
            min = Math.min(min, c.get(along));
            max = Math.max(max, c.get(along));
        }
        double mid = (min + max + 1) / 2.0;
        double face = d.cells.get(0).get(d.dir.getAxis()) + 0.5 + 0.5 * d.dir.getAxisDirection().getStep()
                - thin(d) * d.dir.getAxisDirection().getStep();      // a pilot soft wall: its steel's face, inside the cell
        Vec3 foot = d.dir.getAxis() == Direction.Axis.X ? new Vec3(face, minY, mid) : new Vec3(mid, minY, face);
        return new Panel(minY, maxY - minY + 1, min, max - min + 1, left, foot, Vec3.atLowerCornerOf(left.getNormal()),
                Vec3.atLowerCornerOf(d.dir.getNormal()));
    }

    /** a point of the wall unit (v up from its foot, n out of the wall) while it is carried `c` (1 in the hands .. 0 down) */
    private static double[] carry(double v, double n, float c) {
        double a = Math.toRadians(CARRY_TILT * c), cos = Math.cos(a), sin = Math.sin(a);
        return new double[]{v * cos - n * sin + CARRY_UP * c, n * cos + v * sin + CARRY_OUT * c};
    }

    /** the middle of the top beam's face {v, n}: on the folded stack, then up with the leaves */
    private static double[] beamAt(Panel p, float t, float keep) {
        float r = rise(t) * keep;
        int k = 2 * p.height - 1;                         // the top leaf
        return carry(0.5 * k * r + 6.5 * PX, proud(k, r) + BEAM_OUT, carried(t));
    }

    /** the lock lever's pivot, up from the panel's foot */
    private static double leverHeight(Panel p) {
        return ReinforcedWallBlock.ramRow(p.height) + (p.height % 2 == 1 ? RAM_Y : RAM_Y + 0.5);
    }

    /** a hatch unit: its north-west cell and its size across (1, 2 or 3 blocks) */
    private record Unit(BlockPos nw, int size) {
        /** the cell its ghost models are drawn from (models reach a block each way at most: a 3 x 3's from its centre) */
        BlockPos own() {
            return size == 3 ? nw.offset(1, 0, 1) : nw;
        }
    }

    /** one unit over an exact 3 x 3 or 2 x 2, otherwise one a cell */
    private static List<Unit> units(Deploy d) {
        for (int n = 3; n >= 2; n--) {
            BlockPos nw = square(d.cells, n);
            if (nw != null) {
                return List.of(new Unit(nw, n));
            }
        }
        List<Unit> out = new ArrayList<>();
        for (BlockPos c : d.cells) {
            out.add(new Unit(c, 1));
        }
        return out;
    }

    /** how far from its place a hatch unit still is while it is carried: from in front of the installer's belly */
    private static Vec3 floorCarry(Unit u, Entity e, float t, float partial) {
        float c = carried(t);
        if (c <= 0 || e == null) {
            return Vec3.ZERO;
        }
        float yaw = e.getViewYRot(partial) * Mth.DEG_TO_RAD;
        Vec3 from = e.getPosition(partial).add(-Mth.sin(yaw) * 0.4, 0.8, Mth.cos(yaw) * 0.4);
        Vec3 to = new Vec3(u.nw.getX() + u.size / 2.0, u.nw.getY() + TOP_Y, u.nw.getZ() + u.size / 2.0);
        Vec3 off = from.subtract(to);
        double far = Math.hypot(off.x, off.z);
        if (far > CARRY_FAR) {             // a big hatch's middle is further than an arm: it comes in from a reach away
            off = new Vec3(off.x * CARRY_FAR / far, off.y, off.z * CARRY_FAR / far);
        }
        return off.scale(c);
    }

    /**
     * Where the entity's hand is on the unit it is putting up, in the world (null: none; a barricade's hands are not
     * placed this way). The installer's own first-person hand is drawn at this point of the screen, another viewer's arm
     * is aimed at it (KitClientExtensions): both hands on the folded unit while it is carried, set down and opened (the
     * wall's top beam; the ridges of the hatch's folded panels, pressed flat), then the main hand over to the lock
     * lever's end and round with it as it is thrown, the off hand braced on the unit.
     */
    static Vec3 contact(Entity e, float t, HumanoidArm arm, float partial) {
        Deploy d = ACTIVE.get(e.getId());
        if (d == null || d.kind == Deploys.Kind.BARRICADE) {
            return null;
        }
        boolean main = !(e instanceof net.minecraft.world.entity.LivingEntity l) || l.getMainArm() == arm;
        float su = arm == HumanoidArm.LEFT ? 1 : -1;
        float over = Anim.easeInOut(Anim.phase(t, TOP, LEVER));
        double a = Math.toRadians(90 * leverTurn(t));
        if (d.kind == Deploys.Kind.WALL) {
            Panel p = panel(d);
            double[] beam = beamAt(p, t, 1);
            Vec3 onBeam = p.at(su * 0.36, beam[0], beam[1] + 0.01);
            if (t < TOP) {
                return onBeam;
            }
            if (!main) {                 // braced on a brace by the rail
                return onBeam.lerp(p.at(su * 0.45, Math.min(p.height - 0.45, 1.5) + 0.03, 0.06), over);
            }
            Vec3 tip = p.at(LEVER_OFF + LEVER_LEN * Math.cos(a), leverHeight(p) + LEVER_LEN * Math.sin(a), -LEVER_Z + 0.04 + 0.03 * lockKick(t));
            return onBeam.lerp(tip, over).add(p.n.scale(0.12 * Math.sin(Math.PI * over)));   // off the unit on its way over
        }
        Unit u = units(d).get(0);
        double n = u.size, hb = BEAM_HALF * n, w = (n / 2 - hb) / 3;
        Vec3 o = new Vec3(u.nw.getX(), u.nw.getY() + TOP_Y, u.nw.getZ()).add(floorCarry(u, e, t, partial));
        float yaw = e.getViewYRot(partial) * Mth.DEG_TO_RAD;
        double lx = Mth.cos(yaw), lz = Mth.sin(yaw);                 // the installer's left
        boolean along = Math.abs(lz) >= Math.abs(lx);                // looking along the beam: its two sides are left and right
        double side = along ? Math.signum(lz) * su : (main ? 1 : -1) * Math.signum(Mth.cos(yaw));   // across it: the main hand the far side
        double th = Math.toRadians(fold(t, 1));
        Vec3 ridge = o.add(along ? n / 2 : n / 2 + Math.signum(lx) * su * 0.26, w * Math.sin(th) + PANEL_T + 0.02,
                n / 2 + (side == 0 ? su : side) * (hb + w * Math.cos(th)));
        if (!main || t < TOP) {
            return ridge;
        }
        Vec3 tip = o.add((KNOB_X - LEVER_ARM * Math.cos(a)) * n, BEAM_T + 0.7 * PX + 0.02 - 0.03 * lockKick(t), n / 2 + LEVER_ARM * Math.sin(a) * n);
        return ridge.lerp(tip, over).add(0, 0.12 * Math.sin(Math.PI * over), 0);
    }

    /** what the installer looks at: the beam they raise, then the lock (the wall); the unit's middle (the hatch) */
    private static Vec3 focus(Deploy d, float t) {
        if (d.kind == Deploys.Kind.WALL) {
            Panel p = panel(d);
            double[] beam = beamAt(p, t, 1);
            Vec3 lock = p.at(LEVER_OFF, leverHeight(p), -LEVER_Z);
            return p.at(0, beam[0], beam[1]).lerp(lock, Anim.easeInOut(Anim.phase(t, TOP, LEVER)));
        }
        Unit u = units(d).get(0);
        return new Vec3(u.nw.getX() + u.size / 2.0, u.nw.getY() + TOP_Y, u.nw.getZ() + u.size / 2.0);
    }

    /**
     * First person: the view leans toward what the hands are on (down to the unit at the foot of the wall, up with its
     * top beam, to the lock) and comes back as the hands leave. A share of the way from the player's own pitch, worked
     * out anew each frame from that pitch: nothing is added up and the player's own rotation is never touched.
     */
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        Deploy d = ACTIVE.get(mc.player.getId());
        if (d == null || d.kind == Deploys.Kind.BARRICADE) {
            return;
        }
        float t = progress(mc.player, (float) event.getPartialTick());
        if (t < 0) {
            return;
        }
        Vec3 to = focus(d, t).subtract(event.getCamera().getPosition());
        float want = Mth.clamp((float) -Math.toDegrees(Math.atan2(to.y, Math.max(0.3, Math.hypot(to.x, to.z)))), -32, 68);
        float w = Anim.easeInOut(Anim.phase(t, 0, PLACED)) * (1 - Anim.easeInOut(Anim.phase(t, SETTLED, 1)));
        event.setPitch(event.getPitch() + (want - event.getPitch()) * w * (d.kind == Deploys.Kind.WALL ? 0.8f : 0.45f));
    }

    /** the barricade's nail gun shots (ticks of its 60) and its fist knock */
    public static final int SLAP = 10, DOWN = 30, SHOT1 = 34, SHOT2 = 44, GUN_AWAY = 48, KNOCK = 52;
    public static final ResourceLocation NAILGUN = new ResourceLocation(M6S.MODID, "block/barricade_ghost_nailgun");
    public static final ResourceLocation NAIL = new ResourceLocation(M6S.MODID, "block/barricade_ghost_nail");
    /** the crowbar a defender pries a barricade off with (PryClient) */
    public static final ResourceLocation CROWBAR = new ResourceLocation(M6S.MODID, "block/barricade_ghost_crowbar");

    static {
        GHOSTS.add(NAILGUN);
        GHOSTS.add(NAIL);
        GHOSTS.add(CROWBAR);
    }

    /**
     * the hands are ours now (the held item hidden, DeployClient's own arms drawn): the barricade all along, the
     * reinforcement once the weapon is down (LOWER), which is when the folded unit comes out
     */
    public static boolean handsFree(Entity e) {
        Deploys.Kind k = kind(e);
        if (k == null) {
            return false;
        }
        float t = progress(e, 0);
        return t >= 0 && (k == Deploys.Kind.BARRICADE || t >= LOWER);
    }

    /**
     * Third person: the deploy's arms whatever is in the hand (the kits bring the pose themselves; put up by the
     * interact key the hand holds a gun, whose own pose would stay).
     */
    @SubscribeEvent
    public static void onPlayerPre(net.minecraftforge.client.event.RenderPlayerEvent.Pre event) {
        net.minecraft.world.entity.player.Player p = event.getEntity();
        if (handsBack(p, 0) != null) {       // a cancelled barricade: the arms ease back to their own pose
            event.getRenderer().getModel().rightArmPose = KitClientExtensions.BARRICADE_BACK;
            event.getRenderer().getModel().leftArmPose = KitClientExtensions.BARRICADE_BACK;
            return;
        }
        if (kind(p) == null || progress(p, 0) < 0) {
            return;
        }
        net.minecraft.client.model.HumanoidModel.ArmPose pose = KitClientExtensions.INSTANCE.getArmPose(p, InteractionHand.MAIN_HAND, p.getMainHandItem());
        if (pose != null) {
            event.getRenderer().getModel().rightArmPose = pose;
            event.getRenderer().getModel().leftArmPose = pose;
        }
    }

    /** the nail gun is out: 0 (none) .. 1, drawn in the right hand from DOWN to GUN_AWAY */
    public static float gun(Entity e, float partial) {
        if (kind(e) != Deploys.Kind.BARRICADE) {
            float[] back = handsBack(e, partial);       // cancelled with the gun out: it shrinks away with the hand
            return back == null ? 0 : gunAt(back[0] * Deploys.Kind.BARRICADE.duration) * (1 - back[1]);
        }
        return gunAt(progress(e, partial) * Deploys.Kind.BARRICADE.duration);
    }

    private static float gunAt(float k) {
        return k < DOWN || k > GUN_AWAY ? 0 : Math.min(1, Math.min((k - DOWN) / 2, (GUN_AWAY - k) / 2));
    }

    /** The folded reinforcement is out of the entity's hand, a unit in the world (carried, then set down): the kit's item is hidden. */
    public static boolean placed(Entity e) {
        Deploys.Kind k = kind(e);
        return k != null && k != Deploys.Kind.BARRICADE && progress(e, 0) >= LOWER;
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            ACTIVE.clear();
            LEAVING.clear();
            SOUNDS.clear();
            STOPPED.clear();
            standTo = null;
            viewAt = -1;
        }
    }

    /** the local player gliding to the panel's middle over the first ticks of a wall reinforcement, then held there */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || event.side != net.minecraftforge.fml.LogicalSide.CLIENT || event.player != mc.player
                || standTo == null) {
            return;
        }
        Deploy d = ACTIVE.get(mc.player.getId());
        if (d == null || d.kind != Deploys.Kind.WALL) {
            standTo = null;
            return;
        }
        float u = Math.min(1, (mc.level.getGameTime() - d.start) / (float) GLIDE);
        float e = Anim.easeInOut(u);
        Vec3 at = standFrom.lerp(standTo, e);
        LocalPlayer p = mc.player;
        p.setDeltaMovement(Vec3.ZERO);
        p.move(net.minecraft.world.entity.MoverType.SELF, at.subtract(p.position()));   // never into a block
        if (u < 1) {
            p.yRotO = p.getYRot();
            p.setYRot(Mth.rotLerp(e, yawFrom, yawTo));
        }
    }

    /** held in place while a wall goes up (the crouch that keeps it going stays) */
    @SubscribeEvent
    public static void onMovement(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (standTo != null && event.getEntity() == Minecraft.getInstance().player) {
            event.getInput().forwardImpulse = 0;
            event.getInput().leftImpulse = 0;
            event.getInput().up = event.getInput().down = event.getInput().left = event.getInput().right = false;
            event.getInput().jumping = false;
        }
    }

    /** The lock's dust: off the far side of the wood where the anchor tips come through (under a floor), sparks at the heads. */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null || mc.isPaused()) {
            return;
        }
        long now = mc.level.getGameTime();
        RandomSource rnd = mc.level.random;
        // a deploy whose stop never came (its player out of sight, or gone; the clock set back): nothing of it stays,
        // not its unit in the world and not its sound
        for (Iterator<Deploy> it = ACTIVE.values().iterator(); it.hasNext(); ) {
            Deploy d = it.next();
            boolean gone = mc.level.getEntity(d.entity) == null;
            if (gone || now < d.start || now - d.start > d.duration * 1.6f + 20) {
                it.remove();
                Integer attempt = SOUNDS.remove(d.entity);
                if (attempt != null) {
                    if (gone) {
                        SoundCues.cancel(d.entity, attempt);
                    } else {
                        SoundCues.done(d.entity, attempt);
                    }
                }
                if (mc.player != null && mc.player.getId() == d.entity) {
                    standTo = null;
                }
            }
        }
        LEAVING.removeIf(d -> now < d.stoppedAt || now - d.stoppedAt > 40);
        for (Deploy d : ACTIVE.values()) {
            if (d.kind == Deploys.Kind.BARRICADE) {      // a little sawdust where each nail goes in
                float k = d.t(now, 0) * d.duration;
                if (d.shots < 2 && k >= (d.shots == 0 ? SHOT1 : SHOT2)) {
                    Vec3 at = nailSpot(mc, d, d.shots);
                    BlockState planks = Siege.BARRICADE.get().defaultBlockState();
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
            }
            d.fired = true;
            boolean pilot = thin(d) > 0;      // a pilot soft wall: its attacker face 2/16 from its middle, its heads 3..4/16
            double outFar = pilot ? 0.19 : 0.56, outNear = pilot ? 0.26 : 0.56;
            for (BlockPos c : d.cells) {
                BlockState wood = mc.level.getBlockState(c);
                Vec3 mid = Vec3.atCenterOf(c);
                Vec3 far = mid.add(Vec3.atLowerCornerOf(d.dir.getOpposite().getNormal()).scale(outFar));
                Vec3 near = mid.add(Vec3.atLowerCornerOf(d.dir.getNormal()).scale(outNear));
                for (int i = 0; i < 5; i++) {
                    Vec3 j = jitter(d.dir, rnd);
                    if (!wood.isAir()) {
                        mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, wood), far.x + j.x, far.y + j.y, far.z + j.z,
                                d.dir.getOpposite().getStepX() * 0.08, 0.02, d.dir.getOpposite().getStepZ() * 0.08);
                    }
                }
                Vec3 j = jitter(d.dir, rnd);
                mc.level.addParticle(ParticleTypes.SMOKE, far.x + j.x, far.y + j.y, far.z + j.z, 0, 0.01, 0);
                j = jitter(d.dir, rnd);
                mc.level.addParticle(ParticleTypes.CRIT, near.x + j.x, near.y + j.y, near.z + j.z, d.dir.getStepX() * 0.1, 0.05, d.dir.getStepZ() * 0.1);
            }
        }
    }

    /** a random point over a cell's face, which lies across `dir` */
    private static Vec3 jitter(Direction dir, RandomSource rnd) {
        double a = rnd.nextDouble() - 0.5, b = rnd.nextDouble() - 0.5;
        return switch (dir.getAxis()) {
            case X -> new Vec3(0, a * 0.9, b * 0.9);
            case Z -> new Vec3(a * 0.9, b * 0.9, 0);
            case Y -> new Vec3(a * 0.9, 0, b * 0.9);
        };
    }

    /**
     * First person. A barricade: the bare hands, posed by KitClientExtensions.hands. A reinforcement: the weapon goes
     * down out of view over the first ticks (to LOWER), then our own two arms, each put where the point of the unit it
     * holds is on the screen (ownHands).
     * Before the other mods' hand renderers (TACZ draws a held gun from this event too): cancelled here, they skip it.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            return;
        }
        Deploys.Kind own = kind(p);
        if (own != null && own != Deploys.Kind.BARRICADE) {
            float t = progress(p, event.getPartialTick());
            if (t >= 0 && t < LOWER) {
                // whatever is drawn from this event (a gun mod's gun) is drawn lower and lower; the kit's own item goes
                // down by KitClientExtensions.applyForgeHandTransform. The push is taken off again in onRenderHandEnd
                if (!lowering && !p.getMainHandItem().is(Siege.REINFORCEMENT.get())) {
                    float u = t / LOWER;
                    event.getPoseStack().pushPose();
                    event.getPoseStack().translate(0, -0.9f * u * u, 0);
                    lowering = true;
                }
                return;
            }
            if (t >= LOWER) {
                event.setCanceled(true);
                if (event.getHand() == InteractionHand.MAIN_HAND) {   // both arms are drawn with the main hand
                    ownHands(mc, p, event, t);
                }
                return;
            }
        }
        float[] back = handsFree(p) ? null : handsBack(p, event.getPartialTick());
        if (!handsFree(p) && back == null) {
            return;
        }
        if (back == null && own != Deploys.Kind.BARRICADE) {
            return;
        }
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;   // both arms are drawn with the main hand
        }
        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(p);
        float t = back != null ? back[0] : progress(p, event.getPartialTick());
        Deploys.Kind kind = back != null ? Deploys.Kind.BARRICADE : kind(p);
        for (HumanoidArm arm : HumanoidArm.values()) {
            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            if (back != null) {       // cancelled: from where they were, down out of view
                ps.translate(0, -0.7f * back[1] * back[1], 0);
            }
            KitClientExtensions.hands(ps, kind, t, arm, arm == p.getMainArm());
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
            ps.popPose();
        }
    }

    /** the weapon's way down: our push comes off the hand event's stack, whoever handled (or cancelled) it in between */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST, receiveCanceled = true)
    public static void onRenderHandEnd(RenderHandEvent event) {
        if (lowering) {
            lowering = false;
            event.getPoseStack().popPose();
        }
    }

    /**
     * The installer's own arms, each with its hand's end on the point of the unit it holds ({@link #contact}): that
     * point's place on the screen as the world was just drawn (its own field of view and bobbing), taken into the hand
     * pass's projection at an arm's reach, the arm lying back from it toward a shoulder below the view. Coming in from
     * below as the unit comes out, and back down from SETTLED.
     */
    private static void ownHands(Minecraft mc, LocalPlayer p, RenderHandEvent event, float t) {
        if (viewAt < 0) {
            return;
        }
        float partial = event.getPartialTick();
        Matrix4f hand = RenderSystem.getProjectionMatrix();
        float in = Anim.easeOut(Anim.phase(t, LOWER, LOWER + 0.05f)) * (1 - Anim.easeInOut(Anim.phase(t, SETTLED, 0.97f)));
        PoseStack ps = event.getPoseStack();
        for (HumanoidArm arm : HumanoidArm.values()) {
            float sx = arm == HumanoidArm.RIGHT ? 1 : -1;
            Vector3f at = new Vector3f(sx * 0.4f, -0.8f, -0.42f);      // at rest: below the view
            Vec3 w = contact(p, t, arm, partial);
            if (w != null && in > 0) {
                Vector4f clip = new Vector4f((float) (w.x - viewCam.x), (float) (w.y - viewCam.y), (float) (w.z - viewCam.z), 1).mul(VIEW).mul(PROJ);
                if (clip.w > 0.1f) {
                    float depth = Mth.clamp(clip.w, 0.34f, 0.62f);
                    at.lerp(new Vector3f(clip.x / clip.w * depth / hand.m00(), clip.y / clip.w * depth / hand.m11(), -depth), in);
                }
            }
            Vector3f dir = new Vector3f(at).sub(sx * 0.36f, -0.66f, 0.2f).normalize();
            ps.pushPose();
            ps.last().pose().identity();        // the view's own space: no sway, no second bobbing
            ps.last().normal().identity();
            ps.translate(at.x, at.y, at.z);
            ps.mulPose(new Quaternionf().rotationTo(0, 1, 0, dir.x, dir.y, dir.z));
            arm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), p, arm);
            ps.popPose();
        }
    }

    /**
     * One bare arm of the player's own model, its hand's end at the stack's origin and the arm back along -y. The part
     * is drawn as it is built (its pivot and whatever pose the model was last left in are set aside for the draw), so
     * that no arm pose of ours or of another mod can turn it.
     */
    static void arm(Minecraft mc, PoseStack ps, MultiBufferSource buffers, int light, AbstractClientPlayer p, HumanoidArm arm) {
        PlayerModel<AbstractClientPlayer> model = ((PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(p)).getModel();
        boolean right = arm == HumanoidArm.RIGHT;
        ModelPart skin = right ? model.rightArm : model.leftArm, sleeve = right ? model.rightSleeve : model.leftSleeve;
        // the arm's box is off its pivot. A wide arm narrowed to 3 px (ArmThin) is narrowed about this same middle in a
        // hand pass, so the hand's middle, where the gadgets' grips were fitted, does not move
        float cx = ("slim".equals(p.getModelName()) ? 0.5f : 1f) * (right ? -1 : 1) * PX;
        ps.translate(-cx, -9.5f * PX, 0);
        ResourceLocation tex = p.getSkinTextureLocation();
        ArmThin.ensure(model);
        ArmThin.beginHand();
        try {
            for (ModelPart part : new ModelPart[]{skin, sleeve}) {
                PartPose was = part.storePose();
                boolean shown = part.visible;
                part.loadPose(PartPose.ZERO);
                part.visible = part == skin || p.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
                part.render(ps, buffers.getBuffer(part == skin ? RenderType.entitySolid(tex) : RenderType.entityTranslucent(tex)), light,
                        OverlayTexture.NO_OVERLAY);
                part.loadPose(was);
                part.visible = shown;
            }
        } finally {
            ArmThin.endHand();
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || ACTIVE.isEmpty() && LEAVING.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick();
        long now = mc.level.getGameTime();
        if (mc.player != null && ACTIVE.containsKey(mc.player.getId())) {     // for our own hands, later this frame
            VIEW.set(ps.last().pose());
            PROJ.set(event.getProjectionMatrix());
            viewCam = cam;
            viewAt = now;
        }
        for (Deploy d : ACTIVE.values()) {
            float t = d.t(now, partial);
            if (d.kind != Deploys.Kind.BARRICADE && t < LOWER) {
                continue;                       // the weapon is still on its way down: the unit is not out yet
            }
            switch (d.kind) {
                case BARRICADE -> barricade(mc, ps, buffers, cam, d, t, true);
                case WALL -> wall(mc, ps, buffers, cam, d, t, 1, true);
                case FLOOR -> floor(mc, ps, buffers, cam, d, t, 1, true, partial);
            }
        }
        for (Iterator<Deploy> it = LEAVING.iterator(); it.hasNext(); ) {
            Deploy d = it.next();
            float age = now - d.stoppedAt + partial;
            if (d.cancelled ? age >= RETRACT : age >= LINGER || arrived(mc, d)) {
                it.remove();
                continue;
            }
            if (d.kind != Deploys.Kind.BARRICADE && d.cancelled && d.stoppedT < PLACED) {
                it.remove();                    // let go before it was set down: taken back, nothing is left standing
                continue;
            }
            float t = d.cancelled ? d.stoppedT : 1;
            float keep = d.cancelled ? 1 - Anim.easeInOut(age / RETRACT) : 1;
            if (d.kind == Deploys.Kind.BARRICADE) {
                // back up the way they came down: rewound from where they stopped to the top of the frame, the nails gone
                float from = Math.min(d.stoppedT * d.duration, DOWN);
                if (from > SLAP) {
                    barricade(mc, ps, buffers, cam, d, (SLAP + (from - SLAP) * (1 - Anim.easeInOut(age / RETRACT))) / d.duration, false);
                }
            } else if (d.kind == Deploys.Kind.WALL) {
                wall(mc, ps, buffers, cam, d, t, keep, !d.cancelled);
            } else {
                floor(mc, ps, buffers, cam, d, t, keep, !d.cancelled, partial);
            }
        }
        // the barricade's boards go through renderSingleBlock, which draws cutout blocks into the entity cutout
        // sheet: flushed here, in the world's view, or they wait for the hand pass and come out across the screen
        buffers.endBatch(net.minecraft.client.renderer.Sheets.cutoutBlockSheet());
        buffers.endBatch(RenderType.cutout());
        buffers.endBatch(RenderType.solid());
    }

    /** the steel is in the client's world now */
    private static boolean arrived(Minecraft mc, Deploy d) {
        for (BlockPos c : d.cells) {
            if (!mc.level.getBlockState(c).is(Siege.REINFORCED.get()) && !com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforced(mc.level, c)) {   // (or a pilot soft wall's steel)
                return false;
            }
        }
        return true;
    }

    /** a barricade deploy's panel: its rows, its span across and the boards' middle plane, and the defenders' side of it */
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
        int step = d.dir.getAxisDirection().getStep();   // the panel against the cells' face out through the opening
        double plane = d.cells.get(0).get(normal) + (step > 0 ? 1 - 1.25 / 16 : 1.25 / 16);
        return new Opening(minY, maxY, normal, across, lo, hi + 1, plane, -step);
    }

    /** where nail i goes: through a strap into the frame on the defenders' face, high on one side, then low on the other */
    private static Vec3 nailSpot(Minecraft mc, Deploy d, int i) {
        Opening o = opening(mc, d);
        double u = 1.6 / 16 / (o.hi - o.lo);
        return i == 0 ? o.at(u, o.maxY + 0.7, 0.09) : o.at(1 - u, o.minY + 0.35, 0.09);
    }

    /**
     * R6, without a roll (the user's call): the barricade (as it will stand: BarricadeBlock.layout) comes down over the
     * opening between SLAP and DOWN, unrolling from the top (out of the ceiling when there is one right above it); two
     * nails go in through the straps; the fist's knock shakes it.
     */
    private static void barricade(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, Deploy d, float t, boolean nails) {
        Opening o = opening(mc, d);
        float k = t * d.duration;
        float ease = Anim.easeInOut((k - SLAP) / (DOWN - SLAP));
        int h = o.maxY - o.minY + 1;
        BlockPos top = d.cells.get(0).atY(o.maxY);
        int room = 0;  // solid wall above the opening the boards can come out of
        while (room < h && !mc.level.getBlockState(top.above(room + 1)).isAir()) {
            room++;
        }
        double drop = (1 - ease) * room;
        double shake = k >= KNOCK && k < KNOCK + 3 ? 0.03 * Math.sin(Math.PI * (k - KNOCK) / 3) : 0;   // the fist's knock
        Vec3 jolt = o.at(0, 0, -shake).subtract(o.at(0, 0, 0));
        Map<BlockPos, BlockState> states = BarricadeBlock.layout(mc.level, d.cells, d.dir);
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        for (BlockPos c : d.cells) {
            BlockState state = states.get(c);
            ps.pushPose();
            ps.translate(c.getX() - cam.x + jolt.x, c.getY() + drop - cam.y, c.getZ() - cam.z + jolt.z);
            if (room == 0) {  // nothing to hide them in: they unroll downward from the lintel
                double rel = o.maxY + 1 - c.getY();
                ps.translate(0, rel, 0);
                ps.scale(1, Math.max(0.02f, ease), 1);
                ps.translate(0, -rel, 0);
            }
            blocks.renderSingleBlock(state, ps, buffers, LevelRenderer.getLightColor(mc.level, c), OverlayTexture.NO_OVERLAY,
                    ModelData.EMPTY, RenderType.cutout());
            ps.popPose();
        }
        for (int i = 0; i < 2; i++) {    // the nail heads, in as each shot goes
            if (!nails || k < (i == 0 ? SHOT1 : SHOT2)) {
                continue;
            }
            Vec3 n = nailSpot(mc, d, i).add(jolt);
            ps.pushPose();
            ps.translate(n.x - cam.x, n.y - cam.y, n.z - cam.z);
            ps.mulPose(Axis.YP.rotationDegrees(o.normal == Direction.Axis.X ? (o.side > 0 ? 90 : -90) : (o.side > 0 ? 0 : 180)));
            model(mc, ps, buffers, NAIL, LevelRenderer.getLightColor(mc.level, BlockPos.containing(n)));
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
        if (ArmThin.slimShaped(event.getRenderer().getModel())) {
            ps.translate(0.5f * PX, 0, 0);       // a 3 px arm on the body: its hand's middle is half a pixel in (as translateToHand's)
        }
        gunInHand(mc, ps, event.getMultiBufferSource(), g, event.getPackedLight());
        ps.popPose();
    }

    /** Model space faces north (defenders' side -z); turn it to the reinforcement's side around the cell centre. */
    private static void faceTo(PoseStack ps, Direction dir) {
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(180 - dir.toYRot()));
        ps.translate(-0.5, 0, -0.5);
    }

    private static void model(Minecraft mc, PoseStack ps, MultiBufferSource buffers, ResourceLocation id, int light) {
        BakedModel model = mc.getModelManager().getModel(id);
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffers.getBuffer(RenderType.solid()), null, model,
                1f, 1f, 1f, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.solid());
    }

    /**
     * The wall unit. Its leaves (the finished panel's half cells, top beam on the highest) stand folded one in front of
     * the other at the wall's foot, tipped and off the wall while carried; as it is raised each leaf's foot goes up in
     * step (leaf k to k half blocks), the upper leaves sliding off the lower ones and in against the wall. The lock bar
     * rides on its own leaf, the lever along it turned upright by leverTurn. From LOCK the anchor heads seat and their
     * crosses stand out of the far side.
     * keep (1..0) folds a cancelled one back down; locked: it got as far as the lock.
     */
    private static void wall(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, Deploy d, float t, float keep, boolean locked) {
        Panel p = panel(d);
        float r = rise(t) * keep, c = carried(t);
        float turn = leverTurn(t) * Math.min(1, keep);
        float seat = locked ? Anim.clamp01((t - LOCK) / 0.05f) : 0;
        boolean odd = p.height % 2 == 1;
        int ramRow = ReinforcedWallBlock.ramRow(p.height);
        boolean leftPlus = p.left.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        float thin = thin(d), far = thin > 0 ? THIN_FAR : 0;
        for (BlockPos cell : d.cells) {
            int row = cell.getY() - p.minY;
            int light = LevelRenderer.getLightColor(mc.level, cell.relative(d.dir));
            ReinforcedWallBlock.Part part = ReinforcedWallBlock.partFor(d.dir, d.cells.contains(cell.below()), d.cells.contains(cell.above()));
            ReinforcedWallBlock.Side side = ReinforcedWallBlock.sideIn(cell.get(p.left.getAxis()) - p.min, p.width, leftPlus);   // the plan is one panel
            String key = part.getSerializedName() + "_" + side.getSerializedName();
            for (int s = 0; s < 2; s++) {
                int k = 2 * row + s;
                leaf(ps, cam, cell, p, d.dir, thin, c, 0.5 * k * r - 0.5 * s, proud(k, r));
                model(mc, ps, buffers, LEAVES.get(key + (s == 0 ? "_lo" : "_hi")), light);
                ps.popPose();
            }
            if (ReinforcedWallBlock.carriesRam(side) && row == ramRow) {
                // the lock, on the brace half way up: the foot of the leaf over the row's middle (an odd number of rows)
                // or of the next row's first leaf (an even number)
                boolean seam = side == ReinforcedWallBlock.Side.LEFT_PAIR;
                int k = odd ? 2 * row + 1 : 2 * row + 2;
                float px = (seam ? 0 : 0.5f) + LEVER_OFF;
                leaf(ps, cam, cell, p, d.dir, thin, c, 0.5 * k * r - 0.5, proud(k, r));
                model(mc, ps, buffers, seam ? RAM_SEAM : RAM_MID, light);
                ps.translate(px, RAM_Y, LEVER_Z);
                ps.mulPose(Axis.ZP.rotationDegrees(90 * turn));
                ps.translate(-px, -RAM_Y, -LEVER_Z);
                model(mc, ps, buffers, seam ? LEVER_SEAM : LEVER_MID, light);
                ps.popPose();
            }
            if (seat > 0) {
                ps.pushPose();
                ps.translate(cell.getX() - cam.x, cell.getY() - cam.y, cell.getZ() - cam.z);
                faceTo(ps, d.dir);
                ps.pushPose();
                ps.translate(0, 0, thin - (1 - seat) * 0.2);    // the heads slam home
                model(mc, ps, buffers, HEADS.get(key), light);
                ps.popPose();
                ps.translate(0, 0, -far - (1 - seat) * 0.07);   // their crosses punch out of the far side
                model(mc, ps, buffers, CROSSES.get(key), LevelRenderer.getLightColor(mc.level, cell.relative(d.dir.getOpposite())));
                ps.popPose();
            }
        }
    }

    /**
     * how far leaf k stands out of the wall at rise r: a leaf's thickness in front of the one under it while folded,
     * in against the wall as it comes up (a hair apart until it is, so that overlapping leaves never share a plane)
     */
    private static double proud(int k, float r) {
        return k * (LEAF_GAP * (1 - r) + 0.02 * PX * Math.min(1, (1 - r) * 50));
    }

    /** pushes the frame of a wall cell's column at the panel's foot (the models' own: north), carried `c`, then up y and out of the wall */
    private static void leaf(PoseStack ps, Vec3 cam, BlockPos cell, Panel p, Direction dir, float thin, float c, double y, double out) {
        ps.pushPose();
        ps.translate(cell.getX() - cam.x, p.minY - cam.y, cell.getZ() - cam.z);
        faceTo(ps, dir);
        ps.translate(0, 0, thin);       // (a pilot soft wall's thin face)
        ps.translate(0, CARRY_UP * c, -CARRY_OUT * c);
        ps.mulPose(Axis.XP.rotationDegrees(-CARRY_TILT * c));
        ps.translate(0, y, -out);
    }

    /**
     * The hatch unit: the beam across the middle (east-west), three slat panels to each side on their hinges. Folded,
     * the panels stand in a zigzag against the beam (FOLD degrees); the unit comes from the installer's hands to its
     * place over the hatch, and the panels turn flat outward about their hinges (each hinge moving out as the one before
     * it flattens). The lock lever lies over the beam's slot and is swung out square to it by leverTurn; from LOCK the
     * bolts go in at the beam's ends and their tips show under the floor. One unit over an exact 2 x 2 or 3 x 3,
     * otherwise one a cell. Nothing is scaled.
     */
    private static void floor(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, Deploy d, float t, float keep, boolean locked,
                              float partial) {
        Entity e = mc.level.getEntity(d.entity);
        float th = fold(t, keep);
        float turn = leverTurn(t) * Math.min(1, keep);
        float seat = locked ? Anim.clamp01((t - LOCK) / 0.05f) : 0;
        double cos = Math.cos(Math.toRadians(th)), sin = Math.sin(Math.toRadians(th));
        for (Unit u : units(d)) {
            BlockPos own = u.own();
            int light = LevelRenderer.getLightColor(mc.level, own.above());
            Vec3 off = floorCarry(u, e, t, partial);
            double n = u.size, hb = BEAM_HALF * n, w = (n / 2 - hb) / 3;
            double gx = own.getX() - u.nw.getX(), gz = own.getZ() - u.nw.getZ();     // the models' cell within the unit
            String key = u.size + "_";
            ps.pushPose();
            ps.translate(own.getX() - cam.x + off.x, own.getY() - cam.y + off.y, own.getZ() - cam.z + off.z);
            model(mc, ps, buffers, HATCH.get(key + "beam"), light);
            for (int sgn = -1; sgn <= 1; sgn += 2) {          // north of the beam, south of it
                for (int j = 0; j < 3; j++) {
                    boolean rising = j % 2 == 0;              // outward from its hinge: up, down, up
                    double hinge = n / 2 + sgn * (hb + j * w * cos), flat = n / 2 + sgn * (hb + j * w);
                    ps.pushPose();
                    ps.translate(0, TOP_Y + PANEL_T / 2 + (rising ? 0 : w * sin), hinge - gz);
                    ps.mulPose(Axis.XP.rotationDegrees(-sgn * (rising ? th : -th)));
                    ps.translate(0, -(TOP_Y + PANEL_T / 2), -(flat - gz));
                    model(mc, ps, buffers, HATCH.get(key + "panel_" + (sgn < 0 ? "n" : "s") + j), light);
                    ps.popPose();
                }
            }
            double kx = KNOB_X * n - gx, kz = n / 2 - gz;
            ps.pushPose();
            ps.translate(kx, 0, kz);
            ps.mulPose(Axis.YP.rotationDegrees(90 * turn));
            ps.translate(-kx, 0, -kz);
            model(mc, ps, buffers, HATCH.get(key + "lever"), light);
            ps.popPose();
            if (seat > 0) {
                ps.pushPose();
                ps.translate(0, (1 - seat) * 0.15, 0);    // the bolts go in
                model(mc, ps, buffers, HATCH.get(key + "bolts"), light);
                ps.popPose();
                model(mc, ps, buffers, HATCH.get(key + "tips"), LevelRenderer.getLightColor(mc.level, own.below()));
            }
            ps.popPose();
        }
    }

    /** the north-west cell of cells making an exact n x n, or null */
    private static BlockPos square(List<BlockPos> cells, int n) {
        if (cells.size() != n * n) {
            return null;
        }
        int x = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
        for (BlockPos p : cells) {
            x = Math.min(x, p.getX());
            z = Math.min(z, p.getZ());
        }
        BlockPos nw = new BlockPos(x, cells.get(0).getY(), z);
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                if (!cells.contains(nw.offset(dx, 0, dz))) {
                    return null;
                }
            }
        }
        return nw;
    }
}
