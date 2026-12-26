package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The deployable shield's free placement (2026-11-16): where it stands and how it is turned, and the one transform
 * every side uses with it: the mesh drawn standing (client/ShieldBlockRenderer), the set-down's end pose
 * (client/ShieldAnim), the collision (each cell's share of the shape: {@link #cellShape}, what players, TACZ's bullets
 * and Superb Warfare's projectiles all meet: they clip against the block collider), the pick-up's look, the vault's
 * top (siege/Vault reads the same collision) and the saved record (ShieldOwners).
 * <ul>
 *   <li>{@link Pose}: the mesh's origin (the floor under its middle) at x, y, z and the placer's yaw. x and z are the
 *   point aimed at on the floor, snapped to {@link #GRID} (1/64 block); y is the real top of what it stands on there
 *   (a slab: its half; a carpet: 1/16), snapped the same; the yaw to 1 degree. No block centre, no eight ways.</li>
 *   <li>The shape: DeployShieldBlock.BOXES (the mesh's footprint in 2 px columns, unchanged) turned by the yaw and
 *   cut into the cells it crosses, each cell's share as 1 px columns (a pixel of the cell is in when its middle is
 *   inside a turned box: a 3 px plate gives an edge-connected staircase, nothing gets between). The boxes are
 *   1.25 high from the pose's y. A share in a cell that holds something else (the slab it stands on) is held by the
 *   cell above, reaching down into it ({@link #cellShape}'s `down`).</li>
 *   <li>{@link #check}: free cells (or another shield's, without touching it), the part in an occupied cell clear of
 *   what is there and the cell above free, the floor under its middle and under both ends (within 1/16), nobody and no
 *   gadget in it. Refusals: shield_blocked (a wall, a narrow passage), shield_unsupported, shield_occupied.</li>
 * </ul>
 */
public final class ShieldGeom {
    /** position snap: 1/64 block */
    public static final double GRID = 64;
    public static final double HEIGHT = DeployShieldBlock.HEIGHT / 16.0;
    /** where the floor must be under it (local px: x across, z back): the hinge's middle, each end's last column */
    private static final double[][] FEET = {
            {0, -2},
            {-9 * DeployShieldBlock.WIDTH_SCALE, -0.25},
            {9 * DeployShieldBlock.WIDTH_SCALE, -0.25},
    };
    /** how far below the base the floor may be at one of those (blocks) */
    private static final double FOOT_GAP = 1 / 16.0;

    private ShieldGeom() {
    }

    /** the shield's place: its mesh's origin and the placer's yaw (degrees, as an entity's) */
    public record Pose(double x, double y, double z, float yaw) {
        /** the turn about y (degrees, as Axis.YP) that takes the mesh's own frame to the world's */
        public float turn() {
            return 180 - yaw;
        }

        public Vec3 origin() {
            return new Vec3(x, y, z);
        }

        /** a point of the mesh's own frame (blocks) in the world */
        public Vec3 world(double lx, double ly, double lz) {
            double t = Math.toRadians(turn()), c = Math.cos(t), s = Math.sin(t);
            return new Vec3(x + lx * c + lz * s, y + ly, z - lx * s + lz * c);
        }

        /** the middle of it, a little up: what a pick-up looks at */
        public Vec3 middle() {
            return world(0, 0.6, -0.05);
        }

        public Pose snapped() {
            return new Pose(snap(x), snap(y), snap(z), snapYaw(yaw));
        }

        /** the same place (a client's prediction and the server's word): within half a grid step and a degree */
        public boolean same(Pose o) {
            return o != null && Math.abs(x - o.x) < 0.5 / GRID && Math.abs(y - o.y) < 0.5 / GRID && Math.abs(z - o.z) < 0.5 / GRID
                    && Math.abs(Mth.wrapDegrees(yaw - o.yaw)) < 0.5f;
        }
    }

    public static double snap(double v) {
        return Math.round(v * GRID) / GRID;
    }

    public static float snapYaw(float yaw) {
        return Mth.wrapDegrees((float) Math.round(yaw));
    }

    /** where a shield set down on `hit` (a floor's top face) by someone looking along `yaw` stands; null: not a floor */
    @Nullable
    public static Pose plan(BlockHitResult hit, float yaw) {
        if (hit == null || hit.getDirection() != Direction.UP) {
            return null;
        }
        Vec3 at = hit.getLocation();
        return new Pose(at.x, at.y, at.z, yaw).snapped();
    }

    // ---------------------------------------------------------------- the shape

    /** the world box round the whole shield (corners of every turned column) */
    public static AABB bounds(Pose p) {
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (double[] b : DeployShieldBlock.BOXES) {
            for (int side = -1; side <= 1; side += 2) {
                for (double lx : new double[]{side * b[0], side * b[1]}) {
                    for (double lz : new double[]{b[2], b[3]}) {
                        Vec3 w = p.world(lx / 16, 0, lz / 16);
                        minX = Math.min(minX, w.x);
                        maxX = Math.max(maxX, w.x);
                        minZ = Math.min(minZ, w.z);
                        maxZ = Math.max(maxZ, w.z);
                    }
                }
            }
        }
        return new AABB(minX, p.y, minZ, maxX, p.y + HEIGHT, maxZ);
    }

    /**
     * The shield's share of cell `c` in the cell's own frame, between yLo and yHi of it (0..1 its own height; -1..0
     * the cell below, for a cell that holds the foot standing in a slab's cell): 1 px columns whose middles are inside
     * a turned box. Empty when it does not reach there.
     */
    public static VoxelShape raster(Pose p, int cx, int cy, int cz, double yLo, double yHi) {
        double t = Math.toRadians(p.turn()), c = Math.cos(t), s = Math.sin(t);
        VoxelShape shape = Shapes.empty();
        for (double[] b : DeployShieldBlock.BOXES) {
            double y0 = Math.max(p.y + b[4] / 16 - cy, yLo), y1 = Math.min(p.y + b[5] / 16 - cy, yHi);
            if (y1 - y0 < 1e-6) {
                continue;
            }
            for (int iz = 0; iz < 16; iz++) {
                int run = -1;
                for (int ix = 0; ix <= 16; ix++) {
                    boolean in = false;
                    if (ix < 16) {
                        double wx = cx + (ix + 0.5) / 16 - p.x, wz = cz + (iz + 0.5) / 16 - p.z;
                        double lx = (wx * c - wz * s) * 16, lz = (wx * s + wz * c) * 16;      // back into the mesh's frame, px
                        in = Math.abs(lx) >= b[0] && Math.abs(lx) < b[1] && lz >= b[2] && lz < b[3];
                    }
                    if (in && run < 0) {
                        run = ix;
                    } else if (!in && run >= 0) {
                        shape = Shapes.or(shape, Shapes.box(run / 16.0, y0, iz / 16.0, ix / 16.0, y1, (iz + 1) / 16.0));
                        run = -1;
                    }
                }
            }
        }
        return shape.optimize();
    }

    /** the cell's whole share: its own height, and (down) the cell below's too, held by this one */
    public static VoxelShape cellShape(Pose p, BlockPos cell, boolean down) {
        VoxelShape own = raster(p, cell.getX(), cell.getY(), cell.getZ(), 0, 1);
        return down ? Shapes.or(own, raster(p, cell.getX(), cell.getY(), cell.getZ(), -1, 0)).optimize() : own;
    }

    /** every cell the shield reaches into, with its share there (its own height only), bottom up */
    public static Map<BlockPos, VoxelShape> pieces(Pose p) {
        AABB b = bounds(p);
        Map<BlockPos, VoxelShape> out = new LinkedHashMap<>();
        for (int y = Mth.floor(b.minY); y <= Mth.floor(b.maxY - 1e-6); y++) {
            for (int x = Mth.floor(b.minX); x <= Mth.floor(b.maxX); x++) {
                for (int z = Mth.floor(b.minZ); z <= Mth.floor(b.maxZ); z++) {
                    VoxelShape s = raster(p, x, y, z, 0, 1);
                    if (!s.isEmpty()) {
                        out.put(new BlockPos(x, y, z), s);
                    }
                }
            }
        }
        return out;
    }

    /** a shield cell may go here: air, or something that is replaced by placing and has no body (grass) */
    static boolean free(BlockState s) {
        return s.isAir() || s.canBeReplaced() && s.getFluidState().isEmpty();
    }

    /**
     * Where each share is held: the cell itself when it is free (or a shield's), else the cell above it (a foot in the
     * slab's cell). Value: true when that holder reaches down into the cell below. Null: some share can't be held.
     */
    @Nullable
    static Map<BlockPos, Boolean> holders(BlockGetter level, Pose p, Map<BlockPos, VoxelShape> pieces, boolean force) {
        Map<BlockPos, Boolean> out = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, VoxelShape> e : pieces.entrySet()) {
            BlockPos c = e.getKey();
            BlockState s = level.getBlockState(c);
            if (free(s) || s.getBlock() instanceof DeployShieldBlock) {
                out.merge(c, false, Boolean::logicalOr);
                continue;
            }
            BlockPos up = c.above();
            BlockState u = level.getBlockState(up);
            boolean clear = !Shapes.joinIsNotEmpty(s.getCollisionShape(level, c), e.getValue(), BooleanOp.AND);
            if (clear && (free(u) || u.getBlock() instanceof DeployShieldBlock)) {
                out.put(up, true);
            } else if (!force) {
                return null;
            }
        }
        return out;
    }

    /**
     * Why a shield can't stand at `p`, or null (world reads only: the client asks too, for the ghost and before the
     * hold). `placer`: may be null (a migration).
     */
    @Nullable
    public static String check(Level level, Pose p, @Nullable Entity placer) {
        Map<BlockPos, VoxelShape> pieces = pieces(p);
        if (pieces.isEmpty() || holders(level, p, pieces, false) == null) {
            return "shield_blocked";
        }
        for (Map.Entry<BlockPos, VoxelShape> e : pieces.entrySet()) {   // another shield's cell: not into its shape
            BlockPos c = e.getKey();
            if (level.getBlockState(c).getBlock() instanceof DeployShieldBlock
                    && Shapes.joinIsNotEmpty(level.getBlockState(c).getCollisionShape(level, c), e.getValue(), BooleanOp.AND)) {
                return "shield_occupied";
            }
            BlockPos below = c.below();                                       // nor into one whose foot reaches up from below
            if (level.getBlockState(below).getBlock() instanceof DeployShieldBlock
                    && Shapes.joinIsNotEmpty(level.getBlockState(below).getCollisionShape(level, below).move(0, -1, 0), e.getValue(), BooleanOp.AND)) {
                return "shield_occupied";
            }
        }
        for (double[] f : FEET) {
            Vec3 w = p.world(f[0] / 16, 0, f[1] / 16);
            if (!solid(level, new AABB(w.x - 0.02, p.y - FOOT_GAP, w.z - 0.02, w.x + 0.02, p.y - 0.001, w.z + 0.02))) {
                return "shield_unsupported";
            }
        }
        for (Entity e : level.getEntities((Entity) null, bounds(p).inflate(0.05), x -> !x.isSpectator() && x.isAlive()
                && (x instanceof LivingEntity || com.portvalkyrie.m6s.match.Gadgets.is(x)))) {
            AABB box = e.getBoundingBox();
            for (Map.Entry<BlockPos, VoxelShape> piece : pieces.entrySet()) {
                BlockPos c = piece.getKey();
                for (AABB a : piece.getValue().toAabbs()) {
                    if (a.move(c).intersects(box)) {
                        return "shield_occupied";
                    }
                }
            }
        }
        return null;
    }

    /**
     * A bullet's trace through cell `pos` (TACZ, mixin/BlockRayTraceMixin): the foot of a shield standing on a partial
     * block there (a slab) is held by the shield cell above and reaches down into this cell; a trace only asks the
     * cells it passes, so this cell answers for it. Null: no such foot, or the trace misses it.
     */
    @Nullable
    public static net.minecraft.world.phys.BlockHitResult footHit(BlockGetter level, Vec3 from, Vec3 to, BlockPos pos) {
        BlockPos up = pos.above();
        if (!(level.getBlockState(up).getBlock() instanceof DeployShieldBlock)
                || !(level.getBlockEntity(up) instanceof DeployShieldBlockEntity be)) {
            return null;
        }
        net.minecraft.world.phys.BlockHitResult best = null;
        for (DeployShieldBlockEntity.Entry e : be.entries()) {
            if (!e.down()) {
                continue;
            }
            net.minecraft.world.phys.BlockHitResult h = raster(e.pose(), up.getX(), up.getY(), up.getZ(), -1, 0).clip(from, to, up);
            if (h != null && (best == null || h.getLocation().distanceToSqr(from) < best.getLocation().distanceToSqr(from))) {
                best = h;
            }
        }
        return best == null ? null : new net.minecraft.world.phys.BlockHitResult(best.getLocation(), best.getDirection(), up, false);
    }

    /** anything with a body in the box (the cells' collision shapes) */
    static boolean solid(BlockGetter level, AABB box) {
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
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
}
