package com.portvalkyrie.m6s.client.mesh;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws a {@link Mesh} into a MultiBufferSource: every triangle as the source has it (a triangle is sent as a quad
 * whose last two corners are one, since the entity render types are quads), with its own normal, so the game's entity
 * lighting shades it, the lightmap value it is given, and its part's turn about the part's own hinge.
 * <pre>
 *     Mesh mesh = Meshes.get("shield");
 *     ps.pushPose();                       // the stack at the model's origin: the floor under its middle, +z its back
 *     MeshRenderer.draw(mesh, ps, buffers, light, OverlayTexture.NO_OVERLAY, null, 1f);
 *     ps.popPose();
 * </pre>
 * `turns`: degrees about each part's hinge axis, by the part's index (null or 0: as modelled); a part with a parent
 * turns with it. `moves` (2026-11-16, the deployable shield's sliding plates): a shift in model space per part, three
 * floats a part by its index (null or zeros: as modelled), applied before its turn and carried by its children. `hide`: a bit per part index that is left out of this draw (a part drawn somewhere else, or not there
 * any more). A material the converter marked as not drawn is never drawn. Nothing is allocated per call but the
 * stack's own pushes.
 */
public final class MeshRenderer {
    private static final Quaternionf TURN = new Quaternionf();
    private static final Vector3f AXIS = new Vector3f();

    private MeshRenderer() {
    }

    /**
     * @param alpha 1: as its materials say; less: the whole mesh see-through (a placement ghost), every material through
     *              its translucent type
     */
    public static void draw(Mesh mesh, PoseStack ps, MultiBufferSource buffers, int light, int overlay, float[] turns, float alpha) {
        draw(mesh, ps, buffers, light, overlay, turns, alpha, 0L);
    }

    /** as above, without the parts whose bit is set in `hide` (bit i: part i) */
    public static void draw(Mesh mesh, PoseStack ps, MultiBufferSource buffers, int light, int overlay, float[] turns, float alpha, long hide) {
        draw(mesh, ps, buffers, light, overlay, turns, alpha, hide, null);
    }

    /** as above, each part also shifted by its `moves` (three floats a part, model space) */
    public static void draw(Mesh mesh, PoseStack ps, MultiBufferSource buffers, int light, int overlay, float[] turns, float alpha, long hide,
                            float[] moves) {
        draw(mesh, ps, buffers, light, overlay, turns, alpha, hide, moves, null);
    }

    /**
     * as above, with `swap[i]` (when there and not null) drawn instead of the mesh's material i: the same triangles and
     * uvs with another texture and mode (2026-11-17: the deployable shield's broken glass, Mesh.Material.opaque)
     */
    public static void draw(Mesh mesh, PoseStack ps, MultiBufferSource buffers, int light, int overlay, float[] turns, float alpha, long hide,
                            float[] moves, Mesh.Material[] swap) {
        boolean ghost = alpha < 1f;
        for (int pass = 0; pass < 2; pass++) {                       // the solid materials, then the see-through ones
            for (int mi = 0; mi < mesh.materials.length; mi++) {
                Mesh.Material mat = swap != null && mi < swap.length && swap[mi] != null ? swap[mi] : mesh.materials[mi];
                if (mat.hidden || (mat.translucent ? 1 : 0) != pass) {
                    continue;
                }
                VertexConsumer vc = null;
                for (int pi = 0; pi < mesh.parts.length; pi++) {
                    Mesh.Part part = mesh.parts[pi];
                    if (pi < 64 && (hide >> pi & 1L) != 0) {
                        continue;
                    }
                    for (Mesh.Batch batch : part.batches) {
                        if (batch.material != mi) {
                            continue;
                        }
                        if (vc == null) {
                            vc = buffers.getBuffer(ghost ? mat.ghost : mat.type);
                        }
                        int pushed = pose(mesh, pi, ps, turns, moves);
                        emit(vc, ps.last(), batch.corners, mat.r, mat.g, mat.b, mat.a * alpha, light, overlay);
                        for (; pushed > 0; pushed--) {
                            ps.popPose();
                        }
                    }
                }
            }
        }
    }

    /** the stack shifted and turned for part `pi` (its parents first); returns how many poses were pushed */
    private static int pose(Mesh mesh, int pi, PoseStack ps, float[] turns, float[] moves) {
        if (turns == null && moves == null) {
            return 0;
        }
        Mesh.Part part = mesh.parts[pi];
        int pushed = part.parent >= 0 && part.parent < pi ? pose(mesh, part.parent, ps, turns, moves) : 0;
        float deg = turns != null && pi < turns.length ? turns[pi] : 0;
        boolean turn = deg != 0 && part.axis.lengthSquared() > 1e-8f;
        float mx = 0, my = 0, mz = 0;
        if (moves != null && pi * 3 + 2 < moves.length) {
            mx = moves[pi * 3];
            my = moves[pi * 3 + 1];
            mz = moves[pi * 3 + 2];
        }
        boolean move = mx != 0 || my != 0 || mz != 0;
        if (turn || move) {
            ps.pushPose();
            if (move) {
                ps.translate(mx, my, mz);
            }
            if (turn) {
                ps.translate(part.pivot.x, part.pivot.y, part.pivot.z);
                AXIS.set(part.axis).normalize();
                ps.mulPose(TURN.fromAxisAngleDeg(AXIS.x, AXIS.y, AXIS.z, deg));
                ps.translate(-part.pivot.x, -part.pivot.y, -part.pivot.z);
            }
            pushed++;
        }
        return pushed;
    }

    private static void emit(VertexConsumer vc, PoseStack.Pose pose, float[] c, float r, float g, float b, float a, int light, int overlay) {
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(), m20 = m.m20(), m21 = m.m21(), m22 = m.m22(),
                m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        float n00 = n.m00(), n01 = n.m01(), n02 = n.m02(), n10 = n.m10(), n11 = n.m11(), n12 = n.m12(), n20 = n.m20(), n21 = n.m21(), n22 = n.m22();
        for (int i = 0, corner = 0; i < c.length; i += Mesh.STRIDE, corner++) {
            float x = c[i], y = c[i + 1], z = c[i + 2], nx = c[i + 3], ny = c[i + 4], nz = c[i + 5];
            float px = m00 * x + m10 * y + m20 * z + m30, py = m01 * x + m11 * y + m21 * z + m31, pz = m02 * x + m12 * y + m22 * z + m32;
            float qx = n00 * nx + n10 * ny + n20 * nz, qy = n01 * nx + n11 * ny + n21 * nz, qz = n02 * nx + n12 * ny + n22 * nz;
            vc.vertex(px, py, pz, r, g, b, a, c[i + 6], c[i + 7], overlay, light, qx, qy, qz);
            if (corner % 3 == 2) {                                   // the third corner again: the quad's fourth
                vc.vertex(px, py, pz, r, g, b, a, c[i + 6], c[i + 7], overlay, light, qx, qy, qz);
            }
        }
    }

    /** ends the batches of materials drawn in place of a mesh's own (finish's, for a `swap`) */
    public static void finish(Mesh.Material[] swap, MultiBufferSource.BufferSource buffers) {
        for (Mesh.Material mat : swap) {
            if (mat != null) {
                buffers.endBatch(mat.type);
                buffers.endBatch(mat.ghost);
            }
        }
    }

    /** ends the mesh's batches on a buffer source nobody else will end for us (a level stage event's) */
    public static void finish(Mesh mesh, MultiBufferSource.BufferSource buffers) {
        for (Mesh.Material mat : mesh.materials) {
            if (mat.hidden) {
                continue;
            }
            buffers.endBatch(mat.type);
            buffers.endBatch(mat.ghost);
        }
    }
}
