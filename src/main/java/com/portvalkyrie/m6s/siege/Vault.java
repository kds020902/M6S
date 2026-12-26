package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.match.SiegeMode;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.rappel.RappelSeat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * R6's vault, both teams, in the Siege mode only (match/SiegeMode, 2026-11-16; both sides ask it, so outside the mode
 * Space is the jump and nothing else). Space (a new press) up close goes over, in RappelSeat.VAULT's 12 ticks (0.6 s:
 * the hands on at 3, the body over by 7, down at 12):
 * <ul>
 *   <li>through a window or a doorway ({@link #find}'s first path, as before): an open window (its glass gone, no
 *   barricade that holds) or a barricade with enough of it gone (Breakables.vaultable), which breaks as the hands land
 *   on it (the straps stay);</li>
 *   <li>over or onto a low obstacle (2026-11-16, {@link #low}): the deployable shield (1.25 high, wherever and however
 *   it stands: its cells' real shape) or anything else whose top is more than a step ({@link #LOW_MIN} 0.6) and at
 *   most a block and a half ({@link #LOW_MAX} 1.5, the user's "block + half block") above the feet, its near face
 *   within {@link #LOW_NEAR} of the body. Heights are the collision shapes' real tops (a slab, a stair, a shield on a
 *   slab), never a count of blocks. Thin (its far face within {@link #LOW_DEPTH}): over it, down on the floor beyond
 *   (at most 3 below its top); deeper: onto it. Refused: no floor or a drop beyond, no room to stand where it lands,
 *   anything in the way of the body crossing over the top ({@link #CLEAR} above it) or of it rising where it stands.</li>
 * </ul>
 * Crouched (the low crouch) is no bar: Space behind one's own shield vaults it (VaultClient stands the toggled crouch up).
 * Not while on the rope, a seat, using an item (a gadget's hold forces the sneak), driving a drone, bleeding out.
 * The client asks (VaultClient, taking the jump off the player); the server looks again with the same code and
 * builds the move from its own answer: a client's target is never taken.
 */
public final class Vault {
    /**
     * the vault's line: the way (the seat's), the exact yaw, the barricade cells to break, the feet over the top, the
     * landing; low: over a low obstacle (not a window)
     */
    public record Plan(Direction dir, float yaw, List<BlockPos> bars, Vec3 over, Vec3 land, boolean low) {
        Vec3 forward() {
            float r = yaw * Mth.DEG_TO_RAD;
            return new Vec3(-Mth.sin(r), 0, Mth.cos(r));
        }
    }

    /** how close the opening's near face must be (blocks from the feet) and the highest sill (above the feet) */
    private static final double NEAR = 1.3, SILL = 1.55;
    /** a low obstacle: more than a step, at most a block and a half; its near face this close to the body's front; this deep at most to go over it */
    public static final double LOW_MIN = 0.6, LOW_MAX = 1.55, LOW_NEAR = 1.0, LOW_DEPTH = 1.3;
    /** the room the body needs above the top while it crosses (tucked) */
    public static final double CLEAR = 1.0;
    /** the probe's step along the look and its three points across the body */
    private static final double STEP = 0.05;
    private static final double[] ACROSS = {-0.25, 0, 0.25};

    private Vault() {
    }

    /** The vault the player could make now, or null. World and player reads only (the client asks it too). */
    public static Plan find(BlockGetter level, Player p) {
        if (!SiegeMode.on(p) || !p.onGround() || p.isPassenger() || p.isSpectator() || Rappel.of(p) != null
                || p.getPose() != net.minecraft.world.entity.Pose.STANDING && p.getPose() != net.minecraft.world.entity.Pose.CROUCHING) {
            return null;                                       // (ParCool's crawl, swimming, a downed player: their own poses)
        }
        Plan window = window(level, p);
        return window != null ? window : low(level, p);
    }

    /** 바로 앞에 뛰어넘거나 올라설 낮은 장애물이 있는지 확인 (레펠이 씀) */
    public static boolean lowAhead(Player p) {
        Plan plan = find(p.level(), p);
        return plan != null && plan.low;
    }

    private static Plan window(BlockGetter level, Player p) {
        Direction d = p.getDirection();
        Direction.Axis across = d.getClockWise().getAxis();
        BlockPos feet = p.blockPosition();
        for (int k = 0; k <= 2; k++) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos c = feet.relative(d, k).above(dy);
                if (!level.getBlockState(c).isAir()) {
                    continue;
                }
                List<BlockPos> hole = Deploys.opening(level, c, across);
                if (hole == null || hole.stream().anyMatch(h -> com.portvalkyrie.m6s.rappel.RappelGeo.glass(level.getBlockState(h)))) {
                    continue;                                  // glass still in it
                }
                Plan plan = plan(level, p, d, hole);
                if (plan != null) {
                    return plan;
                }
            }
        }
        return null;
    }

    private static Plan plan(BlockGetter level, Player p, Direction d, List<BlockPos> hole) {
        Direction.Axis along = d.getAxis(), across = d.getClockWise().getAxis();
        int step = d.getAxisDirection().getStep();
        int y0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE, lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (BlockPos h : hole) {
            y0 = Math.min(y0, h.getY());
            y1 = Math.max(y1, h.getY());
            lo = Math.min(lo, h.get(across));
            hi = Math.max(hi, h.get(across));
        }
        if (y1 - y0 < 1) {
            return null;                                       // no room for a body
        }
        BlockPos any = hole.get(0);
        int o = any.get(along);
        double near = step > 0 ? o : o + 1, far = step > 0 ? o + 1 : o;
        double ahead = (near - p.position().get(along)) * step;
        double side = p.position().get(across);
        double sill = y0 - p.getY();
        if (ahead < -0.3 || ahead > NEAR || side < lo - 0.2 || side > hi + 1.2 || sill > SILL || sill < -0.5) {
            return null;
        }
        // the barricade on either side of the opening: it must be broken through enough (or only its straps left)
        List<BlockPos> bars = new ArrayList<>();
        for (BlockPos h : hole) {
            for (BlockPos r : new BlockPos[]{h.relative(d), h.relative(d.getOpposite())}) {
                if (level.getBlockState(r).getBlock() instanceof BarricadeBlock && level.getBlockState(r).getValue(BarricadeBlock.FACING).getAxis() == along
                        && BarricadeBlock.standing(level.getBlockState(r))) {
                    if (!Breakables.vaultable(level, r)) {
                        return null;
                    }
                    bars.add(r);
                }
            }
        }
        boolean window = sill > 0.4;
        if (!window && bars.isEmpty()) {
            return null;                                       // an open doorway: walk through it
        }
        // the far side: on the floor there (down to 3 below the sill), free for a body
        double s = Math.max(lo + 0.35, Math.min(hi + 1 - 0.35, side));
        double a = far + step * 0.55;
        BlockPos col = along == Direction.Axis.X ? BlockPos.containing(a, y0, s) : BlockPos.containing(s, y0, a);
        int fy = y0;
        while (fy > y0 - 3 && free(level, col.atY(fy - 1), bars)) {
            fy--;
        }
        if (free(level, col.atY(fy - 1), bars)) {
            return null;                                       // a drop
        }
        Vec3 land = along == Direction.Axis.X ? new Vec3(a, fy, s) : new Vec3(s, fy, a);
        AABB body = p.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(land).deflate(0.01);
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ), BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
            if (!free(level, q, bars) && level.getBlockState(q).getCollisionShape(level, q).move(q.getX(), q.getY(), q.getZ()).bounds().intersects(body)) {
                return null;
            }
        }
        double mid = o + 0.5;
        // the hips (0.75 over the feet, the legs out in front) just over the sill or the doorway's floor
        Vec3 over = along == Direction.Axis.X ? new Vec3(mid, y0 - (window ? 0.45 : 0.6), s) : new Vec3(s, y0 - (window ? 0.45 : 0.6), mid);
        over = over.with(Direction.Axis.Y, Math.max(over.y, p.getY()));
        return new Plan(d, d.toYRot(), bars, over, land, false);
    }

    /** nothing to stand on or bump into, or one of the barricade cells about to break */
    private static boolean free(BlockGetter level, BlockPos q, List<BlockPos> bars) {
        return level.getBlockState(q).getCollisionShape(level, q).isEmpty() || bars.contains(q);
    }

    // ---------------------------------------------------------------- over a low obstacle (2026-11-16)

    /**
     * Over or onto a low obstacle straight ahead (the look's yaw, not a quarter turn: a shield set down at 17 degrees
     * is met as it stands). Probed every STEP along the look at three points across the body: the top of the solid
     * stack standing on the floor there ({@link #stack}).
     */
    static Plan low(BlockGetter level, Player p) {
        float yaw = p.getYRot();
        float r = yaw * Mth.DEG_TO_RAD;
        Vec3 f = new Vec3(-Mth.sin(r), 0, Mth.cos(r)), side = new Vec3(-f.z, 0, f.x);
        Vec3 at = p.position();
        double feet = p.getY(), half = p.getBbWidth() / 2;
        double near = -1, far = -1, top = feet;
        for (double d = half; d <= half + LOW_NEAR + LOW_DEPTH + 0.05; d += STEP) {
            double hi = feet, ceil = Double.MAX_VALUE;
            for (double c : ACROSS) {
                double[] st = stack(level, at.x + f.x * d + side.x * c, at.z + f.z * d + side.z * c, feet);
                hi = Math.max(hi, st[0]);
                ceil = Math.min(ceil, st[1]);
            }
            boolean riser = hi > feet + LOW_MIN;
            if (near < 0) {
                if (d > half + LOW_NEAR) {
                    return null;                               // nothing within reach
                }
                if (!riser) {
                    continue;
                }
                near = d;
            }
            if (!riser) {
                far = d;                                       // past its far face
                break;
            }
            if (hi > feet + LOW_MAX + 0.02) {
                return null;                                   // higher than a block and a half: a wall
            }
            top = Math.max(top, hi);
            if (ceil < top + CLEAR) {
                return null;                                   // no room over it
            }
        }
        if (near < 0) {
            return null;
        }
        boolean onto = far < 0;                                // deeper than LOW_DEPTH: up onto it
        double landAt = onto ? near + half + 0.15 : far + half + 0.05;
        Vec3 col = at.add(f.scale(landAt));
        double landY;
        if (onto) {
            landY = top;
        } else {
            landY = floorBelow(level, col.x, col.z, top, 3.0);
            if (Double.isNaN(landY) || landY > feet + LOW_MIN + 0.01) {
                return null;                                   // a drop, or no floor beyond (only more of the obstacle)
            }
        }
        Vec3 land = new Vec3(col.x, landY, col.z);
        AABB stand = p.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(land).deflate(0.01).move(0, 0.01, 0);
        if (blocked(level, stand)) {
            return null;                                       // no room to stand where it lands
        }
        // rising where one stands, then the body crossing over the top to the landing: nothing in the way
        if (blocked(level, new AABB(at.x - half, feet + 0.05, at.z - half, at.x + half, top + CLEAR, at.z + half).deflate(0.01, 0, 0.01))) {
            return null;
        }
        double end = onto ? landAt : far + half;
        for (double d = 0; d <= end + 1e-6; d += 0.1) {
            Vec3 c = at.add(f.scale(Math.min(d, end)));
            if (blocked(level, new AABB(c.x - half, top + 0.01, c.z - half, c.x + half, top + CLEAR, c.z + half).deflate(0.01, 0, 0.01))) {
                return null;
            }
        }
        Vec3 mid = at.add(f.scale(onto ? near + 0.1 : (near + far) / 2));
        Vec3 over = new Vec3(mid.x, top + 0.02, mid.z);        // the feet just over the top (the legs out in front over it)
        return new Plan(Direction.fromYRot(yaw), yaw, List.of(), over, land, true);
    }

    /**
     * At (x, z): the top of the solid stack standing on the floor at `feet` (every collision box there, the cells'
     * real shapes, stacked without a gap from `feet` up), and the bottom of the next solid above it (the ceiling).
     */
    static double[] stack(BlockGetter level, double x, double z, double feet) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        List<double[]> iv = new ArrayList<>();
        for (int y = Mth.floor(feet) - 1; y <= Mth.floor(feet + LOW_MAX + CLEAR + 1); y++) {
            BlockPos q = new BlockPos(bx, y, bz);
            VoxelShape s = level.getBlockState(q).getCollisionShape(level, q);
            if (s.isEmpty()) {
                continue;
            }
            for (AABB b : s.toAabbs()) {
                if (x >= b.minX + bx - 1e-4 && x <= b.maxX + bx + 1e-4 && z >= b.minZ + bz - 1e-4 && z <= b.maxZ + bz + 1e-4) {
                    iv.add(new double[]{b.minY + y, b.maxY + y});
                }
            }
        }
        iv.sort((a, b) -> Double.compare(a[0], b[0]));
        double top = feet, ceil = Double.MAX_VALUE;
        for (double[] i : iv) {
            if (i[1] <= top + 1e-4) {
                continue;
            }
            if (i[0] <= top + 1e-3) {
                top = i[1];
            } else {
                ceil = i[0];
                break;
            }
        }
        return new double[]{top, ceil};
    }

    /** at (x, z): the highest solid top at or under `from`, at most `depth` under it; NaN: none (a drop) */
    static double floorBelow(BlockGetter level, double x, double z, double from, double depth) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        double best = Double.NaN;
        for (int y = Mth.floor(from - depth) - 1; y <= Mth.floor(from); y++) {
            BlockPos q = new BlockPos(bx, y, bz);
            VoxelShape s = level.getBlockState(q).getCollisionShape(level, q);
            for (AABB b : s.isEmpty() ? List.<AABB>of() : s.toAabbs()) {
                double t = b.maxY + y;
                if (x >= b.minX + bx - 1e-4 && x <= b.maxX + bx + 1e-4 && z >= b.minZ + bz - 1e-4 && z <= b.maxZ + bz + 1e-4
                        && t <= from + 1e-3 && t >= from - depth && !(t <= best)) {
                    best = t;
                }
            }
        }
        return best;
    }

    /** anything solid in the box (the cells' collision shapes, a cell below too: a shield's foot reaches down into a slab's cell) */
    static boolean blocked(BlockGetter level, AABB box) {
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY - 1, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            VoxelShape s = level.getBlockState(q).getCollisionShape(level, q);
            if (s.isEmpty()) {
                continue;
            }
            for (AABB b : s.toAabbs()) {
                if (b.move(q).intersects(box)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The client asked: look again, and go (the seat breaks what is left of the barricade as the hands land). */
    public static void start(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level) || !p.isAlive() || !SiegeMode.on(p) || Deploys.busy(p) || p.isUsingItem()
                || com.portvalkyrie.m6s.drone.Drones.isDroning(p) || com.portvalkyrie.m6s.cctv.Cctv.viewing(p) || Rappel.isBleeding(p)) {
            return;
        }
        Plan plan = find(level, p);
        if (plan == null) {
            return;
        }
        p.connection.teleport(p.getX(), p.getY(), p.getZ(), plan.yaw, p.getXRot());
        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, RappelSeat.VAULT, plan.dir, p.position(), plan.over, plan.land);
        seat.onBreak(() -> {
            for (BlockPos b : plan.bars) {
                if (BarricadeBlock.standing(level.getBlockState(b))) {
                    Breakables.destroy(level, b);      // what is left of it, with its break sound (the straps stay)
                }
            }
        });
        seat.onDone(() -> {
            p.stopRiding();
            seat.discard();
            p.connection.teleport(plan.land.x, plan.land.y, plan.land.z, p.getYRot(), p.getXRot());
            p.setDeltaMovement(plan.forward().scale(0.12));
            p.hurtMarked = true;
        });
        level.addFreshEntity(seat);
        p.startRiding(seat, true);
    }
}
