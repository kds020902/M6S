package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.siege.DeployShieldBlock;
import com.portvalkyrie.m6s.siege.DeployShieldBlockEntity;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * The standing deployable shields (2026-11-16, free placement): from each shield's anchor cell, its mesh at its free
 * place and turn (siege/ShieldGeom.Pose: the same numbers its cells' collision is cut from), lit by the light where it
 * stands, its plates fully out (the finished mesh) unless someone is taking it up (SetClient.platesOf: the top plate
 * goes back down over them first, the base held on the floor: ShieldAnim.planted). A cell that is not an anchor draws nothing; the block's own model is empty (it only names the
 * particle), so this is all there is to see of it. A cell without entries (an old shield the server migrates on its
 * next tick, or a new cell whose entries are a packet behind its block) draws nothing.
 */
public final class ShieldBlockRenderer implements BlockEntityRenderer<DeployShieldBlockEntity> {
    @Override
    public void render(DeployShieldBlockEntity be, float partial, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (be.isRemoved() || !(state.getBlock() instanceof DeployShieldBlock)
                || be.getLevel() == null || be.getLevel().getBlockState(be.getBlockPos()) != state) {
            return;               // taken up or knocked down: its chunk has not been rebuilt yet, and the unit in the hands is drawn already
        }
        BlockPos at = be.getBlockPos();
        for (DeployShieldBlockEntity.Entry e : be.entries()) {
            if (!e.anchor()) {
                continue;
            }
            ps.pushPose();
            ps.translate(e.pose().x() - at.getX(), e.pose().y() - at.getY(), e.pose().z() - at.getZ());
            ps.mulPose(Axis.YP.rotationDegrees(e.pose().turn()));
            int lit = LevelRenderer.getLightColor(be.getLevel(), BlockPos.containing(e.pose().world(0, 0.3, -0.05)));
            ShieldAnim.Plates plates = SetClient.platesOf(e.id(), partial);
            if (plates != null) {                 // the base's foot stays on its contact: origin = contact - R x (foot + its shift)
                ps.translate(0, -plates.baseY, -plates.baseZ);
            }
            ShieldMesh.draw(ps, buffers, lit, 1f, plates, e.cracked());   // a broken glass: opaque and cracked (siege/ShieldGlass)
            ps.popPose();
            SetClient.drawn(e.pose());
        }
    }

    @Override
    public boolean shouldRenderOffScreen(DeployShieldBlockEntity be) {
        return true;              // a shield reaches out of its anchor cell
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
