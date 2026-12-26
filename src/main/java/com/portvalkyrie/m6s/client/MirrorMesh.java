package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.client.mesh.Mesh;
import com.portvalkyrie.m6s.client.mesh.MeshRenderTypes;
import com.portvalkyrie.m6s.client.mesh.MeshRenderer;
import com.portvalkyrie.m6s.client.mesh.MeshTexture;
import com.portvalkyrie.m6s.client.mesh.Meshes;
import com.portvalkyrie.m6s.siege.BlackMirror;
import com.portvalkyrie.m6s.siege.BlackMirrorBlock;
import com.portvalkyrie.m6s.siege.MirrorGeom;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Mira's Black Mirror's one mesh (assets/m6s/meshes/mira_mirror.m6mesh: the original 42501503868, 13608 triangles, its
 * own UVs and texture; tools/make_mesh_assets.py stands it up): what is drawn in the hands, on its way to the wall and
 * in the wall. Whoever draws it draws it through here, at the stack's origin: the mirror's centre on the wall's face on
 * the installer's side (siege/MirrorGeom), its back (canister, handles) at +z, +x the right of someone behind it,
 * never scaled.
 * <p>
 * <b>The glass</b> (2026-11-16). The mesh's three window slabs (its part "pane", 36 of the source's triangles) carry the
 * source's brown board diffuse, which is not glass: that part is never drawn as the window (its triangles stay in the file;
 * 2026-11-17: it is drawn, as supplied, as the opaque working surface of a mirror not yet in a wall, Rig.board).
 * Over the same three slabs the glass is drawn with materials of its own, NOT part of the original (drawn by
 * tools/make_mirror_assets.py, seeded):
 * <ul>
 *   <li>whole (NORMAL, EJECTING): textures/mesh/mira_glass.png, dark smoked glass with a faint sheen, on the slabs'
 *   front faces only, and only for a viewer in FRONT of the panes' plane. A viewer behind it gets nothing drawn at all
 *   there (no tint, nothing in the depth buffer): whatever is beyond shows as it is. Which side a viewer is on is the
 *   caller's to say from where its camera is; never a team's.</li>
 *   <li>cracked (CRACKED, EJECTING_CRACKED): textures/mesh/mira_glass_cracked.png, the same dark glass gone milky round
 *   three impacts with the crack network in it, opaque, on both faces, for everyone.</li>
 *   <li>thrown out (OPEN): no glass.</li>
 * </ul>
 * In a wall the far side has its own finish ({@link #farSide}, {@link #lining}): a wall here is a block thick, the
 * original's frame is for one a hand thick, so without it the far side would be a deep dark hole with the pane at its
 * bottom. Nothing of the canister or the handles is copied to the far side. Both take the wall's thickness (`depth`:
 * 1 for a wall one block thick; a thin soft wall's own 4/16 or 5/16), so the bezel and the far pane sit on that wall's
 * real far face and the lining is only as deep as the wall.
 */
final class MirrorMesh {
    static final String NAME = "mira_mirror";
    /** the panes' plane, blocks behind the contact plane (the centre pane is 0.069 .. 0.078, the wings' 0.078 .. 0.087) */
    static final float PANE_Z = 0.078f;
    static final ResourceLocation GLASS = new ResourceLocation(M6S.MODID, "textures/mesh/mira_glass.png");
    static final ResourceLocation CRACKED = new ResourceLocation(M6S.MODID, "textures/mesh/mira_glass_cracked.png");
    /** the frame's own texture: its bare metal (u0, v0, u1, v1) lines the reveal and makes the far bezel */
    static final ResourceLocation METAL = new ResourceLocation(M6S.MODID, "textures/mesh/mira_mirror.png");
    static final float[] METAL_UV = {0.030f, 0.305f, 0.430f, 0.345f};
    /** the glass sheets lie this far off a slab's face (no fighting with the slab's own faces, which are not drawn) */
    private static final float SKIN = 0.0005f;
    private static final String[][] PANES = {{"pane_c_a", "pane_c_b"}, {"pane_l_a", "pane_l_b"}, {"pane_r_a", "pane_r_b"}};

    private MirrorMesh() {
    }

    static Mesh mesh() {
        return Meshes.get(NAME);
    }

    /** the middle of a handle at its back (model space, blocks, as modelled); right: the installer's right hand's */
    static Vector3f grip(boolean right) {
        return mesh().point(right ? "grip_r" : "grip_l");
    }

    // ---------------------------------------------------------------- the parts that move (2026-11-17)

    /**
     * The mesh's moving parts by index (tools/make_mesh_assets.py splits them from the rig's own bones: every vertex,
     * uv and size as before; the audit holds the finished look's hash). Looked up once per loaded mesh.
     */
    static final class Parts {
        final Mesh mesh;
        final int wingL, wingR, handleL, handleR, lever, catchR, canister, needle, pane;
        /** top left, top right, bottom left, bottom right (as the installer sees them) */
        final int[] pistons;
        /** top left, top middle, top right, bottom left, bottom middle, bottom right, left wing, right wing */
        final int[] pins;

        Parts(Mesh m) {
            mesh = m;
            wingL = m.part("wing_l");
            wingR = m.part("wing_r");
            handleL = m.part("handle_l");
            handleR = m.part("handle_r");
            lever = m.part("lever_l");
            catchR = m.part("catch_r");
            canister = m.part("canister");
            needle = m.part("needle");
            pane = m.part("pane");
            pistons = new int[]{m.part("piston_tl"), m.part("piston_tr"), m.part("piston_bl"), m.part("piston_br")};
            pins = new int[]{m.part("pin_tl"), m.part("pin_tc"), m.part("pin_tr"), m.part("pin_bl"), m.part("pin_bc"), m.part("pin_br"),
                    m.part("pin_l"), m.part("pin_r")};
        }
    }

    private static Parts parts;

    static Parts parts() {
        Mesh m = mesh();
        if (parts == null || parts.mesh != m) {
            parts = new Parts(m);
        }
        return parts;
    }

    /**
     * Where the moving parts are this frame (client/MirrorAnim fills it): a turn (degrees about the part's own hinge)
     * and a shift (model space) per part, as MeshRenderer takes them; every one zero is the finished mesh. `board`: the
     * slabs are drawn as the source has them (its opaque brown board: the working surface before the mirror is in a
     * wall) instead of any glass. `paneShift`: the glass pushed toward the far side while it is being thrown out.
     */
    static final class Rig {
        final float[] turns, moves;
        boolean board;
        float paneShift;

        Rig(Parts p) {
            int n = p.mesh.parts.length;
            turns = new float[n];
            moves = new float[3 * n];
        }

        void turn(int part, float deg) {
            if (part >= 0) {
                turns[part] = deg;
            }
        }

        void move(int part, float dx, float dy, float dz) {
            if (part >= 0) {
                moves[3 * part] = dx;
                moves[3 * part + 1] = dy;
                moves[3 * part + 2] = dz;
            }
        }
    }

    /** model point `p` on part `part` where the rig has put it (as MeshRenderer draws it: the part's shift and turn, then its parents') */
    static Vector3f posed(Rig rig, int part, Vector3f p) {
        Vector3f q = new Vector3f(p);
        Mesh m = mesh();
        for (int pi = part; pi >= 0 && pi < m.parts.length; ) {
            Mesh.Part pt = m.parts[pi];
            float deg = rig == null ? 0 : rig.turns[pi];
            if (deg != 0 && pt.axis.lengthSquared() > 1e-8f) {
                Vector3f ax = new Vector3f(pt.axis).normalize();
                q.sub(pt.pivot).rotateAxis((float) Math.toRadians(deg), ax.x, ax.y, ax.z).add(pt.pivot);
            }
            if (rig != null) {
                q.add(rig.moves[3 * pi], rig.moves[3 * pi + 1], rig.moves[3 * pi + 2]);
            }
            pi = pt.parent >= 0 && pt.parent < pi ? pt.parent : -1;
        }
        return q;
    }

    private static RenderType type(ResourceLocation tex, float alpha) {
        MeshTexture.ensure(tex);
        return alpha < 1f ? MeshRenderTypes.translucent(tex) : MeshRenderTypes.cutout(tex, false);
    }

    /**
     * The device: the frame and everything on it, and its glass in the slabs.
     *
     * @param light     the frame's (the light on the installer's side)
     * @param paneLight the panes' (the light on the side they are seen from)
     * @param front     the viewer is in front of the panes' plane
     * @param glass     the window's state (NORMAL in the hands)
     * @param alpha     below 1: a see-through ghost of all of it (the placement ghost; its glass the whole look)
     * @param rig       where the moving parts are (client/MirrorAnim), or null: the finished mesh. With rig.board the
     *                  slabs are the source's opaque board (before it is in a wall: a working surface, never a window)
     */
    static void draw(PoseStack ps, MultiBufferSource buffers, int light, int paneLight, boolean front, BlackMirrorBlock.Glass glass, float alpha,
                     Rig rig) {
        Mesh m = mesh();
        int pane = m.part("pane");
        boolean board = rig != null && rig.board;
        // the source's brown slabs are never a window: drawn only as the working surface of one not yet in a wall
        long hide = pane < 0 || board ? 0 : 1L << pane;
        MeshRenderer.draw(m, ps, buffers, light, OverlayTexture.NO_OVERLAY, rig == null ? null : rig.turns, alpha, hide, rig == null ? null : rig.moves);
        if (board || !glass.present()) {
            return;
        }
        float shift = rig == null ? 0 : rig.paneShift;
        if (shift != 0) {
            ps.pushPose();
            ps.translate(0, 0, shift);
        }
        if (glass.cracked()) {
            panes(m, ps, buffers, CRACKED, true, true, paneLight, alpha);
        } else if (front || alpha < 1f) {
            panes(m, ps, buffers, GLASS, true, false, paneLight, alpha);
        }
        if (shift != 0) {
            ps.popPose();
        }
    }

    /** the glass over each of the three slabs, one picture across the whole window; `near` the slabs' front faces (-z), `back` their back faces */
    private static void panes(Mesh m, PoseStack ps, MultiBufferSource buffers, ResourceLocation tex, boolean near, boolean back, int light, float alpha) {
        VertexConsumer vc = buffers.getBuffer(type(tex, alpha));
        Matrix4f pose = ps.last().pose();
        Matrix3f normal = ps.last().normal();
        float hw = (float) BlackMirror.HALF_W, hh = (float) BlackMirror.HALF_H;
        for (String[] names : PANES) {
            Vector3f a = m.point(names[0]), b = m.point(names[1]);
            float x0 = Math.min(a.x, b.x), x1 = Math.max(a.x, b.x), y0 = Math.min(a.y, b.y), y1 = Math.max(a.y, b.y);
            float z0 = Math.min(a.z, b.z) - SKIN, z1 = Math.max(a.z, b.z) + SKIN;
            if (near) {
                rect(vc, pose, normal, x0, y0, x1, y1, z0, -1, hw, hh, light, alpha);
            }
            if (back) {
                rect(vc, pose, normal, x0, y0, x1, y1, z1, 1, hw, hh, light, alpha);
            }
        }
    }

    /**
     * The far side, in a wall (model space, the far face at z = -depth): the metal bezel round the window standing
     * MirrorGeom.BEZEL_OUT proud of the face, and the far pane MirrorGeom.FAR_GLASS inside it: whole and seen from in
     * front, the dark glass (it hides the depth of the wall: the far side sees a flush window, not a hole); cracked, the
     * cracked glass on both of its faces; thrown out, nothing.
     */
    static void farSide(PoseStack ps, MultiBufferSource buffers, int light, BlackMirrorBlock.Glass glass, boolean front, float alpha, float depth) {
        farSide(ps, buffers, light, glass, front, alpha, 0, depth);
    }

    /** as above, the far pane `shift` out of its place along z (being thrown out: toward the far side, negative) */
    static void farSide(PoseStack ps, MultiBufferSource buffers, int light, BlackMirrorBlock.Glass glass, boolean front, float alpha, float shift, float depth) {
        float hw = (float) BlackMirror.HALF_W, hh = (float) BlackMirror.HALF_H, b = (float) MirrorGeom.BEZEL;
        float face = -depth - (float) MirrorGeom.BEZEL_OUT, wall = -depth;
        Matrix4f pose = ps.last().pose();
        Matrix3f normal = ps.last().normal();
        VertexConsumer metal = buffers.getBuffer(type(METAL, alpha));
        // the bezel's four strips on the far face (facing -z), then its outer and inner edges
        strip(metal, pose, normal, -hw - b, hh, hw + b, hh + b, face, light, alpha);
        strip(metal, pose, normal, -hw - b, -hh - b, hw + b, -hh, face, light, alpha);
        strip(metal, pose, normal, -hw - b, -hh, -hw, hh, face, light, alpha);
        strip(metal, pose, normal, hw, -hh, hw + b, hh, face, light, alpha);
        edges(metal, pose, normal, hw + b, hh + b, face, wall, true, light, alpha);
        edges(metal, pose, normal, hw, hh, face, wall, false, light, alpha);
        if (!glass.present()) {
            return;
        }
        float z = -depth + (float) MirrorGeom.FAR_GLASS + shift;
        if (glass.cracked()) {
            VertexConsumer vc = buffers.getBuffer(type(CRACKED, alpha));
            rect(vc, pose, normal, -hw, -hh, hw, hh, z - SKIN, -1, hw, hh, light, alpha);
            rect(vc, pose, normal, -hw, -hh, hw, hh, z + SKIN, 1, hw, hh, light, alpha);
        } else if (front || alpha < 1f) {
            rect(buffers.getBuffer(type(GLASS, alpha)), pose, normal, -hw, -hh, hw, hh, z, -1, hw, hh, light, alpha);
        }
    }

    /** the reveal: the window's four inner sides through the wall (z -depth .. 0), lined in the frame's metal, facing into the opening */
    static void lining(PoseStack ps, MultiBufferSource buffers, int light, float depth) {
        float hw = (float) BlackMirror.HALF_W, hh = (float) BlackMirror.HALF_H, far = -depth;
        Matrix4f pose = ps.last().pose();
        Matrix3f normal = ps.last().normal();
        VertexConsumer vc = buffers.getBuffer(type(METAL, 1f));
        float u0 = METAL_UV[0], v0 = METAL_UV[1], u1 = METAL_UV[2], v1 = METAL_UV[3];
        // top (facing down), bottom (up), left (+x), right (-x)
        corner(vc, pose, normal, -hw, hh, 0, u0, v0, 0, -1, 0, light, 1f);
        corner(vc, pose, normal, hw, hh, 0, u1, v0, 0, -1, 0, light, 1f);
        corner(vc, pose, normal, hw, hh, far, u1, v1, 0, -1, 0, light, 1f);
        corner(vc, pose, normal, -hw, hh, far, u0, v1, 0, -1, 0, light, 1f);
        corner(vc, pose, normal, -hw, -hh, far, u0, v1, 0, 1, 0, light, 1f);
        corner(vc, pose, normal, hw, -hh, far, u1, v1, 0, 1, 0, light, 1f);
        corner(vc, pose, normal, hw, -hh, 0, u1, v0, 0, 1, 0, light, 1f);
        corner(vc, pose, normal, -hw, -hh, 0, u0, v0, 0, 1, 0, light, 1f);
        corner(vc, pose, normal, -hw, -hh, 0, u0, v0, 1, 0, 0, light, 1f);
        corner(vc, pose, normal, -hw, hh, 0, u0, v1, 1, 0, 0, light, 1f);
        corner(vc, pose, normal, -hw, hh, far, u1, v1, 1, 0, 0, light, 1f);
        corner(vc, pose, normal, -hw, -hh, far, u1, v0, 1, 0, 0, light, 1f);
        corner(vc, pose, normal, hw, -hh, far, u1, v0, -1, 0, 0, light, 1f);
        corner(vc, pose, normal, hw, hh, far, u1, v1, -1, 0, 0, light, 1f);
        corner(vc, pose, normal, hw, hh, 0, u0, v1, -1, 0, 0, light, 1f);
        corner(vc, pose, normal, hw, -hh, 0, u0, v0, -1, 0, 0, light, 1f);
    }

    /** the far bezel and the far pane alone, see-through: where the window's far side will be (the placement ghost) */
    static void farGhost(PoseStack ps, MultiBufferSource buffers, int light, float alpha, float depth) {
        farSide(ps, buffers, light, BlackMirrorBlock.Glass.NORMAL, true, alpha, depth);
    }

    /** a rectangle at depth z facing nz (-1: -z, 1: +z), its texture one picture over the whole window (hw x hh) */
    private static void rect(VertexConsumer vc, Matrix4f pose, Matrix3f normal, float x0, float y0, float x1, float y1, float z, float nz,
                             float hw, float hh, int light, float alpha) {
        float u0 = (x0 + hw) / (2 * hw), u1 = (x1 + hw) / (2 * hw), v0 = (hh - y1) / (2 * hh), v1 = (hh - y0) / (2 * hh);
        if (nz > 0) {
            corner(vc, pose, normal, x0, y0, z, u0, v1, 0, 0, 1, light, alpha);
            corner(vc, pose, normal, x1, y0, z, u1, v1, 0, 0, 1, light, alpha);
            corner(vc, pose, normal, x1, y1, z, u1, v0, 0, 0, 1, light, alpha);
            corner(vc, pose, normal, x0, y1, z, u0, v0, 0, 0, 1, light, alpha);
        } else {
            // seen from -z the picture is the far side's own: left to right as one stands there
            corner(vc, pose, normal, x1, y0, z, 1 - u1, v1, 0, 0, -1, light, alpha);
            corner(vc, pose, normal, x0, y0, z, 1 - u0, v1, 0, 0, -1, light, alpha);
            corner(vc, pose, normal, x0, y1, z, 1 - u0, v0, 0, 0, -1, light, alpha);
            corner(vc, pose, normal, x1, y1, z, 1 - u1, v0, 0, 0, -1, light, alpha);
        }
    }

    /** one strip of the bezel on the far face (facing -z), the metal along its length */
    private static void strip(VertexConsumer vc, Matrix4f pose, Matrix3f normal, float x0, float y0, float x1, float y1, float z, int light, float alpha) {
        float u0 = METAL_UV[0], v0 = METAL_UV[1], u1 = METAL_UV[2], v1 = METAL_UV[3];
        boolean wide = x1 - x0 >= y1 - y0;
        corner(vc, pose, normal, x1, y0, z, wide ? u1 : u0, wide ? v1 : v0, 0, 0, -1, light, alpha);
        corner(vc, pose, normal, x0, y0, z, u0, v1, 0, 0, -1, light, alpha);
        corner(vc, pose, normal, x0, y1, z, wide ? u0 : u1, wide ? v0 : v1, 0, 0, -1, light, alpha);
        corner(vc, pose, normal, x1, y1, z, u1, v0, 0, 0, -1, light, alpha);
    }

    /** the four edges of a rectangle hw x hh between z0 and z1: facing out (the bezel's rim) or in (its inner lip) */
    private static void edges(VertexConsumer vc, Matrix4f pose, Matrix3f normal, float hw, float hh, float z0, float z1, boolean out, int light, float alpha) {
        float u0 = METAL_UV[0], v0 = METAL_UV[1], u1 = METAL_UV[2], v1 = METAL_UV[3], s = out ? 1 : -1;
        float[][] sides = {{-hw, hh, hw, hh, 0, 1}, {hw, -hh, -hw, -hh, 0, -1}, {-hw, -hh, -hw, hh, -1, 0}, {hw, hh, hw, -hh, 1, 0}};
        for (float[] e : sides) {
            corner(vc, pose, normal, e[0], e[1], z0, u0, v0, s * e[4], s * e[5], 0, light, alpha);
            corner(vc, pose, normal, e[2], e[3], z0, u1, v0, s * e[4], s * e[5], 0, light, alpha);
            corner(vc, pose, normal, e[2], e[3], z1, u1, v1, s * e[4], s * e[5], 0, light, alpha);
            corner(vc, pose, normal, e[0], e[1], z1, u0, v1, s * e[4], s * e[5], 0, light, alpha);
        }
    }

    private static void corner(VertexConsumer vc, Matrix4f pose, Matrix3f normal, float x, float y, float z, float u, float v,
                               float nx, float ny, float nz, int light, float alpha) {
        vc.vertex(pose, x, y, z).color(1f, 1f, 1f, alpha).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(normal, nx, ny, nz).endVertex();
    }

    /** ends the mesh's batches on a buffer source nobody else will end for us (a level stage event's) */
    static void finish(MultiBufferSource.BufferSource buffers) {
        MeshRenderer.finish(mesh(), buffers);
        for (ResourceLocation t : new ResourceLocation[]{GLASS, CRACKED, METAL}) {
            buffers.endBatch(MeshRenderTypes.cutout(t, false));
            buffers.endBatch(MeshRenderTypes.translucent(t));
        }
    }
}
