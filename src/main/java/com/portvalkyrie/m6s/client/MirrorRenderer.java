package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.BlackMirrorBlock;
import com.portvalkyrie.m6s.siege.BlackMirrorBlockEntity;
import com.portvalkyrie.m6s.siege.BreakableBlock;
import com.portvalkyrie.m6s.siege.MirrorGeom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * A Black Mirror in its wall (2026-11-16, free placement), from each of its cells' block entity:
 * <ul>
 *   <li>every cell: the wall it was, with its share of the window cut out of it ({@link #wall}): that wall's own
 *   texture and crack stage, the chunk's own face shading and the light of the cell each face looks into. It is drawn
 *   here and not by a block model because the window can be anywhere on the wall: no fixed set of models has every cut.
 *   Faces against another cell of a mirror or a solid block are left out, as the chunk leaves them out. A cell in a
 *   thin soft wall (siege/softwall) is that wall itself with the window cut out, at its own thickness: its drywall,
 *   frame and steel as its kept record has them (SoftWallRenderer.drawCut).</li>
 *   <li>the anchor cell (the one the centre is in): the device. The original mesh with its contact plane on the wall's
 *   face on the installer's side at the centre (client/MirrorMesh); the reveal lined in metal; on the far side, the
 *   metal bezel and the far pane, on the wall's far face (the wall's thickness behind the centre).</li>
 * </ul>
 * The one-way view is decided here, every frame, from where THIS client's camera is (whatever it is the camera of: the
 * player, a drone, a security camera, a spectated mate): on the back's side of the panes' plane, no glass is drawn and
 * the room beyond is seen through the opening; on the other side the dark glass is drawn, opaque, flush with the far
 * face. No team is asked. Cracked: the cracked glass from both sides. Thrown out: no glass, frame and bezel stay.
 */
public final class MirrorRenderer implements BlockEntityRenderer<BlackMirrorBlockEntity> {
    @Override
    public void render(BlackMirrorBlockEntity be, float partial, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        Level level = be.getLevel();
        BlockPos pos = be.getBlockPos();
        if (be.isRemoved() || level == null || !(level.getBlockState(pos).getBlock() instanceof BlackMirrorBlock)) {
            return;
        }
        BlockState state = level.getBlockState(pos);                    // (cracked a moment ago: as it is now)
        Vec3 c = be.center();
        if (be.thin()) {
            SoftWallRenderer.drawCut(level, be, ps, buffers, light);      // 얇은 벽: 남은 벽을 그 벽 그대로, 창 자리만 비움
        } else {
            wall(level, pos, state, be, c, ps, buffers);
        }
        if (c != null && be.anchor()) {
            device(level, pos, state, c, (float) be.depth(), ps, buffers);
        }
    }

    // ---------------------------------------------------------------- the wall round the window

    private static TextureAtlasSprite sprite(String path) {
        return Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(new ResourceLocation(M6S.MODID, "block/" + path));
    }

    /** the wall's texture on its two big faces and on the rest (as the block's models had them: steel's slats and edge) */
    static String[] textures(BlackMirrorBlock.Wall w, BlockState host) {
        if (w.steel()) {
            return new String[]{"reinforced_slats_bm_m", "reinforced_edge"};
        }
        int crack = host.hasProperty(BreakableBlock.CRACK) ? host.getValue(BreakableBlock.CRACK) : 0;
        String t = w.getSerializedName() + "_" + crack;
        return new String[]{t, t};
    }

    private static void wall(Level level, BlockPos pos, BlockState state, BlackMirrorBlockEntity be, Vec3 c, PoseStack ps, MultiBufferSource buffers) {
        Direction back = state.getValue(BlackMirrorBlock.FACING);
        String[] tex = textures(state.getValue(BlackMirrorBlock.WALL), be.host());
        TextureAtlasSprite face = sprite(tex[0]), rest = sprite(tex[1]);
        AABB hole = c == null ? null : MirrorGeom.openingIn(c, back, be.depth(), pos);
        VertexConsumer vc = buffers.getBuffer(RenderType.cutout());
        Matrix4f pose = ps.last().pose();
        Matrix3f normal = ps.last().normal();
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            BlockState ns = level.getBlockState(n);
            // (얇은 벽에 달린 거울 칸은 칸을 다 채우지 않으므로 그쪽 면은 그림)
            if (ns.getBlock() instanceof BlackMirrorBlock && !(level.getBlockEntity(n) instanceof BlackMirrorBlockEntity nb && nb.thin())
                    || ns.isSolidRender(level, n)) {
                continue;
            }
            float shade = level.getShade(d, true);
            int lt = LevelRenderer.getLightColor(level, n);
            TextureAtlasSprite sp = d.getAxis() == back.getAxis() ? face : rest;
            for (float[] r : faceRects(d, d.getAxis() == back.getAxis() ? hole : null)) {
                quad(vc, pose, normal, d, r, sp, shade, lt);
            }
        }
    }

    /** the parts of face `d` of the unit cube left round `hole` (cell coordinates), as (a0, b0, a1, b1) on the face's two axes */
    static java.util.List<float[]> faceRects(Direction d, AABB hole) {
        java.util.List<float[]> out = new java.util.ArrayList<>();
        if (hole == null) {
            out.add(new float[]{0, 0, 1, 1});
            return out;
        }
        Direction.Axis[] ab = axes(d);
        float a0 = (float) hole.min(ab[0]), a1 = (float) hole.max(ab[0]), b0 = (float) hole.min(ab[1]), b1 = (float) hole.max(ab[1]);
        if (b0 > 0) {
            out.add(new float[]{0, 0, 1, b0});
        }
        if (b1 < 1) {
            out.add(new float[]{0, b1, 1, 1});
        }
        if (a0 > 0) {
            out.add(new float[]{0, b0, a0, b1});
        }
        if (a1 < 1) {
            out.add(new float[]{a1, b0, 1, b1});
        }
        return out;
    }

    /** the face's two axes: the first horizontal (x or z), the second y; on top and bottom x then z */
    static Direction.Axis[] axes(Direction d) {
        return switch (d.getAxis()) {
            case X -> new Direction.Axis[]{Direction.Axis.Z, Direction.Axis.Y};
            case Z -> new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Y};
            case Y -> new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z};
        };
    }

    /** the cell-space point on face d at face coordinates (a, b) */
    private static float[] at(Direction d, float a, float b) {
        float f = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        return switch (d.getAxis()) {
            case X -> new float[]{f, b, a};
            case Z -> new float[]{a, b, f};
            case Y -> new float[]{a, f, b};
        };
    }

    /** a block's texture coordinates (0..1) at face coordinates (a, b): vanilla's, so the wall reads as its neighbours do */
    private static float[] uv(Direction d, float a, float b) {
        return switch (d) {
            case NORTH, EAST -> new float[]{1 - a, 1 - b};
            case SOUTH, WEST -> new float[]{a, 1 - b};
            case UP -> new float[]{a, b};
            case DOWN -> new float[]{a, 1 - b};
        };
    }

    private static void quad(VertexConsumer vc, Matrix4f pose, Matrix3f normal, Direction d, float[] r, TextureAtlasSprite sp, float shade, int light) {
        float[][] k = {{r[0], r[1]}, {r[2], r[1]}, {r[2], r[3]}, {r[0], r[3]}};
        float[] p0 = at(d, k[0][0], k[0][1]), p1 = at(d, k[1][0], k[1][1]), p3 = at(d, k[3][0], k[3][1]);
        // counter-clockwise seen from outside (the chunk layer culls back faces)
        float cx = (p1[1] - p0[1]) * (p3[2] - p0[2]) - (p1[2] - p0[2]) * (p3[1] - p0[1]);
        float cy = (p1[2] - p0[2]) * (p3[0] - p0[0]) - (p1[0] - p0[0]) * (p3[2] - p0[2]);
        float cz = (p1[0] - p0[0]) * (p3[1] - p0[1]) - (p1[1] - p0[1]) * (p3[0] - p0[0]);
        boolean ccw = cx * d.getStepX() + cy * d.getStepY() + cz * d.getStepZ() > 0;
        int[] order = ccw ? new int[]{0, 1, 2, 3} : new int[]{0, 3, 2, 1};
        for (int i : order) {
            float[] p = at(d, k[i][0], k[i][1]), t = uv(d, k[i][0], k[i][1]);
            vc.vertex(pose, p[0], p[1], p[2]).color(shade, shade, shade, 1f).uv(sp.getU(t[0] * 16), sp.getV(t[1] * 16)).uv2(light)
                    .normal(normal, d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
        }
    }

    // ---------------------------------------------------------------- the device

    private static void device(Level level, BlockPos pos, BlockState state, Vec3 c, float depth, PoseStack ps, MultiBufferSource buffers) {
        Direction back = state.getValue(BlackMirrorBlock.FACING);
        BlackMirrorBlock.Glass glass = state.getValue(BlackMirrorBlock.GLASS);
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        boolean front = MirrorGeom.local(c, back, cam)[2] < MirrorMesh.PANE_Z;
        int behind = LevelRenderer.getLightColor(level, BlockPos.containing(MirrorGeom.world(c, back, 0, 0, 0.5)));
        double beyond = MirrorGeom.inset(c, back) - 1.5;      // 벽이 선 칸 바로 너머 칸의 가운데 (얇은 벽은 중심이 칸 안쪽에 있음)
        int far = brighter(LevelRenderer.getLightColor(level, BlockPos.containing(MirrorGeom.world(c, back, -0.4, 0, beyond))),
                LevelRenderer.getLightColor(level, BlockPos.containing(MirrorGeom.world(c, back, 0.4, 0, beyond))));
        ps.pushPose();
        ps.translate(c.x - pos.getX(), c.y - pos.getY(), c.z - pos.getZ());
        ps.mulPose(Axis.YP.rotationDegrees(-back.toYRot()));
        // the canister's parts (2026-11-17): a hand twisting the valve (the gauge's needle starts to fall); the pressure
        // going (the needle to empty, the canister's jolt, the pistons driving, the glass pushed out with them) until the
        // server throws the glass out (OPEN)
        BlackMirrorBlockEntity anchor = level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity a ? a : null;
        float partial = Minecraft.getInstance().getFrameTime();
        float age = anchor == null ? com.portvalkyrie.m6s.siege.BlackMirror.POP : anchor.ejectAge(level.getGameTime(), partial);
        MirrorMesh.Rig rig = MirrorAnim.eject(MirrorMesh.parts(), glass, age, MirrorClient.valveTurn(c, partial));
        MirrorMesh.draw(ps, buffers, behind, front ? far : behind, front, glass, 1f, rig);
        MirrorMesh.lining(ps, buffers, brighter(behind, far), depth);
        MirrorMesh.farSide(ps, buffers, far, glass, front, 1f, rig == null ? 0 : rig.paneShift * 0.7f, depth);
        ps.popPose();
    }

    /** the brighter of two packed lights, block and sky each */
    static int brighter(int a, int b) {
        return LightTexture.pack(Math.max(LightTexture.block(a), LightTexture.block(b)), Math.max(LightTexture.sky(a), LightTexture.sky(b)));
    }

    /** the frame reaches over its neighbour cells: never culled by this cell's own box (BlackMirrorBlockEntity.getRenderBoundingBox) */
    @Override
    public boolean shouldRenderOffScreen(BlackMirrorBlockEntity be) {
        return be.anchor();
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
