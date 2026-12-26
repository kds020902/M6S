package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * The deployable shield's viewing glass (2026-11-17, check 10). Ubisoft's Y8S3 Designer's Notes: the deployable shield's
 * bulletproof glass breaks under a melee hit. Here a melee blow (a punch, also the adventure-mode one; a TACZ gun's bash;
 * an lrtactical knife's swing: everything that comes through Melee) that lands on one of the glazed windows of a standing
 * shield breaks that shield's glass, once (ShieldOwners.crack: saved, sent with the cells). Broken, the glass is drawn
 * opaque and cracked (ShieldBlockRenderer -> ShieldMesh: only the window material's texture is swapped, the approved mesh
 * is drawn as it is); it still stops bullets (the shield's shape is not touched) and the frame stays. The sledgehammer
 * knocks the whole shield down as before (Sledge), and a Fuze cannot be put on a shield (the charges go on walls), so
 * neither has a glass rule of its own.
 * <p>
 * The windows are read from the mesh (assets/m6s/meshes/shield.m6mesh, material shield_window.png, 48 triangles: tools/
 * check10_previews.py outlines them): in the mesh's own frame (blocks; x across, mirrored at 0, y up) a glazed strip about
 * 0.4 px wide in each of the eight diagonal braces of the plates (four a side, 0.23 long) and a horizontal slit on each
 * wing at two heights: {@link #WINDOWS}, each as its centre line and half width. A blow counts on the glass when its
 * contact on the shield's shape, taken back into the mesh's frame (ShieldGeom.Pose), is within {@link #PAD} of a strip
 * (the strip's own metal surround: a 0.4 px strip alone could hardly be hit, and the shape is cut in 1 px columns).
 * No sound: the set has no clip for it (gadget sounds are the user's clips only); the glass's own shards fly.
 */
public final class ShieldGlass {
    /** {x0, y0, x1, y1, half width} in the mesh's frame, blocks, for x > 0 (mirrored): the four braces' strips, the two slits */
    static final double[][] WINDOWS = {
            {0.1455, 0.2298, 0.3079, 0.3979, 0.014}, {0.3043, 0.4931, 0.1468, 0.6562, 0.0105},
            {0.1444, 0.7333, 0.3067, 0.9014, 0.014}, {0.3043, 0.9935, 0.1468, 1.1566, 0.0105},
            {0.3591, 0.4169, 0.4919, 0.4169, 0.0105}, {0.3582, 0.9183, 0.4922, 0.9183, 0.0105},
    };
    /** how far from a strip's edge a contact still counts (its metal surround; the shape is cut in 1 px columns), blocks */
    static final double PAD = 1 / 32.0;

    private ShieldGlass() {
    }

    /** the point `p` (world) in the mesh's own frame of a shield standing at `pose`: {x, y, z} */
    public static double[] local(ShieldGeom.Pose pose, Vec3 p) {
        double t = Math.toRadians(pose.turn()), c = Math.cos(t), s = Math.sin(t);
        double dx = p.x - pose.x(), dz = p.z - pose.z();
        return new double[]{dx * c - dz * s, p.y - pose.y(), dx * s + dz * c};
    }

    /** whether `p` (a contact on the shield's shape) is over one of its windows */
    public static boolean onWindow(ShieldGeom.Pose pose, Vec3 p) {
        double[] l = local(pose, p);
        double ax = Math.abs(l[0]) / DeployShieldBlock.WIDTH_SCALE, y = l[1];
        for (double[] w : WINDOWS) {
            double dx = w[2] - w[0], dy = w[3] - w[1];
            double t = Math.max(0, Math.min(1, ((ax - w[0]) * dx + (y - w[1]) * dy) / (dx * dx + dy * dy)));
            double ex = ax - (w[0] + t * dx), ey = y - (w[1] + t * dy);
            if (ex * ex + ey * ey <= (w[4] + PAD) * (w[4] + PAD)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A melee blow along eye -> its block hit: on a standing shield's window, that shield's glass breaks (once). True when
     * the blow met a shield at all (glass or frame: the caller has nothing more to do with it). `input`: which melee it
     * was, for MirrorDebug's melee table.
     */
    public static boolean melee(ServerLevel level, @Nullable Entity by, Vec3 eye, Vec3 end, BlockHitResult hit, String input) {
        if (hit.getType() != HitResult.Type.BLOCK || !(level.getBlockState(hit.getBlockPos()).getBlock() instanceof DeployShieldBlock)) {
            return false;
        }
        BlockPos pos = hit.getBlockPos();
        Vec3 at = hit.getLocation();
        DeployShieldBlockEntity.Entry e = ShieldOwners.hit(level, pos, eye, at.add(at.subtract(eye).normalize().scale(0.05)));
        if (e == null) {
            MirrorDebug.row(level, by, input, at, "SHIELD (an old one, not migrated)", "-", "-", "false", "none");
            return true;
        }
        boolean window = onWindow(e.pose(), at);
        boolean before = ShieldOwners.of(level).cracked(e.id());
        boolean cracked = window && ShieldOwners.crack(level, e.id());
        if (cracked) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GLASS.defaultBlockState()), at.x, at.y, at.z, 14, 0.08, 0.08, 0.08, 0.06);
        }
        if (MirrorDebug.on()) {
            double[] l = local(e.pose(), at);
            MirrorDebug.row(level, by, input, at, String.format(Locale.ROOT, "SHIELD #%d %s (mesh x=%.3f y=%.3f)", e.id(), window ? "glass" : "frame",
                    l[0], l[1]), before ? "BROKEN" : "WHOLE", before || cracked ? "BROKEN" : "WHOLE", String.valueOf(cracked), "none (no clip in the set)");
        }
        return true;
    }
}
