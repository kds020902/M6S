package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.client.mesh.Mesh;
import com.portvalkyrie.m6s.client.mesh.MeshRenderer;
import com.portvalkyrie.m6s.client.mesh.Meshes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/**
 * The deployable shield's one mesh (assets/m6s/meshes/shield.m6mesh: the original standing V2 shield, 6105 triangles,
 * its own UVs and textures, the user's approved finished look): what is drawn in the hands, on its way to the floor,
 * standing as a block and coming back up. Whoever draws it draws it through here, at the stack's origin: the floor
 * under its middle, its back (the grips) at +z, never scaled.
 * <p>
 * 2026-11-16: the same triangles are in five parts (tools/make_mesh_assets.py "split": the reference rig's bones):
 * {@code top} (with the {@code grips} riding on it), {@code mid_hi}, {@code mid_lo}, {@code base}. Drawn with
 * ShieldAnim's plate shifts ({@link #draw}'s `plates`, 1 fully out = every shift zero = the finished mesh exactly,
 * 0 stowed up behind the top plate). A mesh without those parts (an older file) is drawn rigid.
 * <p>
 * 2026-11-17 (check 10): a shield whose glass is broken (siege/ShieldGlass) is drawn with its window material
 * (shield_window.png, see-through) swapped for textures/mesh/shield_window_cracked.png, opaque: the same triangles and
 * uvs, nothing else of the mesh changed (its canonical hash, tools/mesh_canon.py, is the file's and stays).
 */
final class ShieldMesh {
    private static Mesh cached;
    private static int top = -1, hi = -1, lo = -1, base = -1;
    private static final float[] MOVES = new float[3 * 8];
    static final net.minecraft.resources.ResourceLocation CRACKED = new net.minecraft.resources.ResourceLocation(com.portvalkyrie.m6s.M6S.MODID,
            "textures/mesh/shield_window_cracked.png");
    /** the mesh's materials with the window's swapped for the cracked glass (null where it is the mesh's own), for swapFor */
    private static Mesh.Material[] crackedSwap;
    private static Mesh swapFor;

    private ShieldMesh() {
    }

    static Mesh mesh() {
        Mesh m = Meshes.get("shield");
        if (m != cached) {                 // (re)loaded: its part indices
            cached = m;
            top = m.part("top");
            hi = m.part("mid_hi");
            lo = m.part("mid_lo");
            base = m.part("base");
        }
        return m;
    }

    /** whether the plates can move (the split mesh is loaded) */
    static boolean split() {
        mesh();
        return hi >= 0 && lo >= 0 && base >= 0 && Math.max(hi, Math.max(lo, base)) < MOVES.length / 3;
    }

    /** alpha below 1: a see-through ghost of it; fully out (the standing, finished shield) */
    static void draw(PoseStack ps, MultiBufferSource buffers, int light, float alpha) {
        ps.pushPose();
        ps.scale(com.portvalkyrie.m6s.siege.DeployShieldBlock.WIDTH_SCALE, 1f, 1f);
        MeshRenderer.draw(mesh(), ps, buffers, light, OverlayTexture.NO_OVERLAY, null, alpha);
        ps.popPose();
    }

    /** with its plates `plates` out (ShieldAnim.plates: 1 the finished shield, 0 stowed behind the top plate) */
    static void draw(PoseStack ps, MultiBufferSource buffers, int light, float alpha, ShieldAnim.Plates plates) {
        draw(ps, buffers, light, alpha, plates, false);
    }

    /** the swap for a broken glass: the window material (shield_window.png) as the opaque cracked glass */
    private static Mesh.Material[] cracked(Mesh m) {
        if (swapFor != m) {
            swapFor = m;
            crackedSwap = new Mesh.Material[m.materials.length];
            for (int i = 0; i < m.materials.length; i++) {
                if (m.materials[i].texture.getPath().endsWith("shield_window.png")) {
                    crackedSwap[i] = Mesh.Material.opaque(CRACKED);
                }
            }
        }
        return crackedSwap;
    }

    /** as above; `broken`: its glass is broken (siege/ShieldGlass), the windows drawn opaque and cracked */
    static void draw(PoseStack ps, MultiBufferSource buffers, int light, float alpha, ShieldAnim.Plates plates, boolean broken) {
        Mesh m = mesh();
        Mesh.Material[] swap = broken ? cracked(m) : null;
        ps.pushPose();
        ps.scale(com.portvalkyrie.m6s.siege.DeployShieldBlock.WIDTH_SCALE, 1f, 1f);
        if (plates == null || plates.out() || !split()) {
            MeshRenderer.draw(m, ps, buffers, light, OverlayTexture.NO_OVERLAY, null, alpha, 0L, null, swap);
            ps.popPose();
            return;
        }
        java.util.Arrays.fill(MOVES, 0);
        put(hi, plates.hiY, plates.hiZ);
        put(lo, plates.loY, plates.loZ);
        put(base, plates.baseY, plates.baseZ);
        MeshRenderer.draw(m, ps, buffers, light, OverlayTexture.NO_OVERLAY, null, alpha, 0L, MOVES, swap);
        ps.popPose();
    }

    private static void put(int part, float y, float z) {
        MOVES[part * 3 + 1] = y;
        MOVES[part * 3 + 2] = z;
    }

    /** the middle of a grip at its back (model space, blocks); right: the carrier's right hand's. On the top plate: it never slides */
    static Vector3f grip(boolean right) {
        return mesh().point(right ? "grip_r" : "grip_l");
    }

    static void finish(MultiBufferSource.BufferSource buffers) {
        MeshRenderer.finish(mesh(), buffers);
        if (crackedSwap != null) {
            MeshRenderer.finish(crackedSwap, buffers);
        }
    }
}
