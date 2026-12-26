package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.Edd;
import com.portvalkyrie.m6s.siege.GadgetItem;
import com.portvalkyrie.m6s.siege.ProximityMineEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** 캅칸 EDD 그리기: 붙은 본체, 작동 전 1.5초 동안의 감지선, 손에 들었을 때 붙을 자리 미리보기 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class EddClient {
    public static final ResourceLocation MODEL = new ResourceLocation(M6S.MODID, "item/proximity_mine_placed");
    public static final ResourceLocation FOLDED_MODEL = new ResourceLocation(M6S.MODID, "item/edd_folded");
    public static final ResourceLocation FLAP_MODEL = new ResourceLocation(M6S.MODID, "item/edd_flap");

    private EddClient() {
    }

    // 통로가 반대편이면 케이스를 뒤집어 렌즈를 문 쪽에 맞춤
    private static void orient(PoseStack pose, Direction mount, Direction beam) {
        GadgetRenderer.faceTo(pose, mount);
        if (beam == mount.getCounterClockWise()) {
            pose.mulPose(Axis.ZP.rotationDegrees(180));
        }
    }

    private static void body(PoseStack pose, MultiBufferSource buffers, Direction mount, Direction beam, int light, ResourceLocation model) {
        Minecraft mc = Minecraft.getInstance();
        RenderType type = RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS);
        pose.pushPose();
        orient(pose, mount, beam);
        pose.translate(-0.5, -0.5, 0);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(type), null, mc.getModelManager().getModel(model),
                1f, 1f, 1f, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, type);
        pose.popPose();
    }

    /** 본체 측면(mount != face일 때)에서 통로 방향(f)으로 감지선을 그림 */
    private static void line(PoseStack pose, MultiBufferSource buffers, Direction f, Direction mount, float length, float r, float g, float b, float a) {
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        float fx = f.getStepX(), fz = f.getStepZ();
        float sx, sz;
        if (mount == f) {
            sx = fx * (float) Edd.DEPTH;
            sz = fz * (float) Edd.DEPTH;
        } else {
            sx = mount.getStepX() * 0.08f + fx * (float) Edd.HALF_W;
            sz = mount.getStepZ() * 0.08f + fz * (float) Edd.HALF_W;
        }
        float ly = 0; // 서버 감지선과 렌즈 중심 높이
        vc.vertex(m, sx, ly, sz).color(r, g, b, a).normal(n, fx, 0, fz).endVertex();
        vc.vertex(m, sx + fx * length, ly, sz + fz * length).color(r, g, b, a).normal(n, fx, 0, fz).endVertex();
    }

    static void render(ProximityMineEntity e, PoseStack pose, MultiBufferSource buffers, int light) {
        Direction f = e.face(), m = e.mount();
        if (f == null || m == null) {
            return;
        }
        body(pose, buffers, m, f, light, MODEL);
        if (!e.isArmed()) {
            // 영상 4 기준: 아군/설치자에게는 파란 감지선, 적에게는 빨간 감지선 표시
            var p = Minecraft.getInstance().player;
            boolean friendly = p != null && (p.getUUID().equals(e.owner())
                    || !e.team().isEmpty() && p.getTeam() != null && e.team().equals(p.getTeam().getName()));
            if (friendly) {
                line(pose, buffers, f, m, e.length(), 0.22f, 0.78f, 1.0f, 0.72f);
            } else {
                line(pose, buffers, f, m, e.length(), 1f, 0.15f, 0.1f, 0.55f);
            }
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || mc.level == null || mc.player == null || mc.player.isSpectator()
                || !(mc.player.getMainHandItem().getItem() instanceof GadgetItem g) || g.type() != GadgetItem.Type.MINE
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        Edd.Spot s = Edd.forPlayer(mc.level, mc.player, hit, new String[1]);
        if (s == null) {
            return;
        }
        Vec3 at = s.at().subtract(event.getCamera().getPosition());
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        int light = net.minecraft.client.renderer.LevelRenderer.getLightColor(mc.level, BlockPos.containing(s.at()).relative(s.mount()));
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        if (mc.player.isUsingItem() && mc.player.getUseItem().getItem() instanceof GadgetItem ug && ug.type() == GadgetItem.Type.MINE) {
            // 드릴이 빠질 때 옆으로 열려 있는 덮개를 닫음
            float done = ug.holdTicks() - mc.player.getUseItemRemainingTicks() + event.getPartialTick();
            float p = Math.max(0f, Math.min(1f, done / ug.holdTicks()));
            float drill = Math.min(1f, p / 0.70f);
            float out = (1f - drill) * 0.24f;
            float vib = p < 0.70f ? (float) Math.sin(p * 110.0) * 0.004f : 0f;
            float unfold = p <= 0.70f ? 0f : (p - 0.70f) / 0.30f;
            float ease = unfold * unfold * (3f - 2f * unfold);
            float flapAngle = (1f - ease) * 98f;

            pose.translate(s.mount().getStepX() * out, vib, s.mount().getStepZ() * out);
            body(pose, buffers, s.mount(), s.face(), light, FOLDED_MODEL);

            pose.pushPose();
            orient(pose, s.mount(), s.face());
            // 모델 좌표 (6, 8, 1.94)의 세로 경첩을 중심으로 회전
            pose.translate(-2.0 / 16, 0, 1.94 / 16);
            pose.mulPose(Axis.YP.rotationDegrees(-flapAngle));
            pose.translate(-6.0 / 16, -0.5, -1.94 / 16);
            RenderType type = RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS);
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(type), null,
                    mc.getModelManager().getModel(FLAP_MODEL), 1f, 1f, 1f, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, type);
            pose.popPose();
        } else {
            body(pose, buffers, s.mount(), s.face(), light, MODEL);
            line(pose, buffers, s.face(), s.mount(), s.length(), 0.35f, 1f, 0.45f, 0.8f);
        }
        pose.popPose();
        buffers.endBatch();
    }
}
