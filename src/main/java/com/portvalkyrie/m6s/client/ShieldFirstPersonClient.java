package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.siege.Siege;
import com.tacz.guns.api.item.IGun;
import org.lwjgl.opengl.GL11;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 레식(Y9S1) 1인칭 방패 비율 및 착용 권총 연계 렌더러.
 * - 가짜 권총 모델 없이 착용한 실제 권총을 오른손으로 그대로 사용함
 * - 대기/걷기: 넓은 방탄유리 뷰포트 + 착용 권총 우측 하이레디
 * - 달리기: 발소리 박자 방패 흔들림 + 착용 권총 하단 가로 파지
 * - 조준(ADS): 방패를 충분히 우측 하단으로 내려 시야 확보 + 실제 권총 정중앙 조준
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ShieldFirstPersonClient {
    private static final float[] GRIP = {0.25f, -0.28f, -0.50f};                 // 화면 속 권총 손잡이 위치
    private static final float[] READY = {0.48f, -0.20f, -0.20f, 76f, -18f, 0f};  // 총 세움: x, y, z, 세움각, 좌우각, 기울기
    private static final float[] SPRINT = {0.20f, 0.09f, -0.36f, 4f, 70f, 12f};  // 달리기: 같은 순서
    private static float ads;
    private static float sprint;
    private static float bobPhase;
    private static float moveAmt;
    private static float bashTime;
    private static long lastNs;
    private static KeyMapping zoomKey;
    private static boolean zoomLookedUp;

    private ShieldFirstPersonClient() {
    }

    /** V키 방패 밀치기 연출 시작 */
    public static void triggerBash() {
        bashTime = 1.0f;
    }

    private static boolean isZoomHeld(Minecraft mc) {
        if (!zoomLookedUp) {
            zoomLookedUp = true;
            for (KeyMapping k : mc.options.keyMappings) {
                if ("key.tacz.zoom.desc".equals(k.getName())) {
                    zoomKey = k;
                    break;
                }
            }
        }
        return zoomKey != null && zoomKey.isDown();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            if (SiegeMotionClient.isGuard(event.getItemStack())) event.setCanceled(true);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || !mc.options.getCameraType().isFirstPerson() || Drones.isDroning(p)) {
            return;
        }
        boolean off = SiegeMotionClient.isGuard(p.getOffhandItem()) && SiegeMotionClient.guard(p) == p.getOffhandItem();
        ItemStack stack = off ? p.getOffhandItem() : event.getItemStack();
        boolean isBlitz = stack.is(Siege.FLARE.get());
        boolean isMonty = stack.is(Siege.TOWER.get());
        if (!isBlitz && !isMonty) {
            ads = 0f;
            sprint = 0f;
            bashTime = 0f;
            return;
        }

        boolean extended = isMonty && stack.hasTag() && stack.getTag().getBoolean("Extended");
        ItemStack mainItem = event.getItemStack();
        boolean hasRealGun = off && !extended && !mainItem.isEmpty();

        // 주손에 실제 착용한 권총이 있으면 취소하지 않고 그대로 렌더함
        if (!hasRealGun) {
            event.setCanceled(true);
        }

        boolean wantAds = !extended && mc.screen == null && (off ? (SiegeMotionClient.aimingGuard(p) || isZoomHeld(mc)) : isZoomHeld(mc));
        boolean wantSprint = !extended && !wantAds && p.isSprinting();

        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0.016f : Mth.clamp((now - lastNs) / 1_000_000_000f, 0.001f, 0.05f);
        lastNs = now;

        float kAds = 1f - (float) Math.exp(-dt * 12f);
        float kMove = 1f - (float) Math.exp(-dt * 10f);
        ads = Mth.lerp(kAds, ads, wantAds ? 1f : 0f);
        sprint = Mth.lerp(kMove, sprint, wantSprint ? 1f : 0f);
        if (bashTime > 0f) {
            bashTime = Math.max(0f, bashTime - dt * 3.4f);
        }

        // 발소리·이동 속도 기반 보빙 계산
        double speed = Math.hypot(p.getX() - p.xo, p.getZ() - p.zo);
        float targetMove = p.onGround() ? Mth.clamp((float) (speed * 7.5), 0f, 1.35f) : 0f;
        moveAmt = Mth.lerp(kMove, moveAmt, targetMove);
        float phaseSpeed = wantSprint ? 11.2f : (extended ? 5.2f : 7.4f);
        bobPhase += dt * phaseSpeed * Math.max(0.2f, moveAmt);

        float breath = (float) Math.sin(p.tickCount * 0.09f) * 0.004f;
        float swayX = (float) Math.sin(bobPhase) * (extended ? 0.006f : 0.012f + 0.020f * sprint) * moveAmt;
        float swayY = (float) Math.abs(Math.cos(bobPhase)) * (extended ? 0.004f : 0.009f + 0.018f * sprint) * moveAmt;
        float rollSway = (float) Math.sin(bobPhase) * (extended ? 0.4f : 0.8f + 1.8f * sprint) * moveAmt;

        // 레식 비율: 방패 테두리가 화면 좌우·상단을 감싸고 넓은 방탄유리 뷰포트가 시야를 확보함
        float glassOffset = extended ? 0.258f : (isMonty ? 0.256f : 0.250f);
        float baseScaleX = extended ? 2.55f : 2.38f;
        float baseScaleY = extended ? 2.15f : 2.02f;
        float baseScaleZ = 0.85f;
        float baseZ = extended ? -0.60f : -0.56f;
        float baseY = -glassOffset * baseScaleY + 0.015f;

        // 달리기 자세: 발소리에 맞춰 살짝 가까워지고 좌우 흔들림 증가
        float sx = Mth.lerp(sprint, 0f, -0.01f);
        float sy = Mth.lerp(sprint, 0f, -0.02f);
        float sz = Mth.lerp(sprint, 0f, 0.03f);
        float spPitch = Mth.lerp(sprint, 0f, -2.5f);
        float spRoll = Mth.lerp(sprint, 0f, 1.5f);

        // 조준 자세: 방패를 시야 아래까지 충분히 내려 정면과 권총 조준선을 완전히 개방함
        float adx = Mth.lerp(ads, sx, -0.06f);
        float ady = Mth.lerp(ads, sy, -0.78f);
        float adz = Mth.lerp(ads, sz, -0.02f);
        float adPitch = Mth.lerp(ads, spPitch, -8.0f);
        float adYaw = Mth.lerp(ads, 0f, 4.0f);
        float adRoll = Mth.lerp(ads, spRoll, -15.0f);

        // V키 방패 밀치기 연출
        float bash = (float) Math.sin(bashTime * Math.PI);
        float bashZ = bash * 0.24f;
        float bashY = bash * 0.06f;
        float bashYaw = bash * -10f;
        float bashRoll = bash * -6f;

        PoseStack ps = event.getPoseStack();
        MultiBufferSource buf = event.getMultiBufferSource();
        int light = event.getPackedLight();

        // 1. 레식 비율 1인칭 방패 렌더
        ps.pushPose();
        ps.translate(adx + swayX * (1f - 0.65f * ads), baseY + ady - swayY * (1f - 0.65f * ads) + breath + bashY, baseZ + adz + bashZ);
        ps.mulPose(Axis.YP.rotationDegrees(adYaw + bashYaw));
        ps.mulPose(Axis.XP.rotationDegrees(adPitch));
        ps.mulPose(Axis.ZP.rotationDegrees(adRoll + bashRoll + rollSway * (1f - 0.6f * ads)));
        ps.scale(baseScaleX, baseScaleY, baseScaleZ);
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY, ps, buf, mc.level, p.getId());
        ps.popPose();

        // 2. 착용한 실제 권총: 대기 시 방패 안쪽에 총구를 세움, 달리기 시 하단 가로, 조준 시 정중앙
        if (hasRealGun) {
            // 방패를 먼저 그려 두고 깊이만 지움. 총이 방패를 뚫거나 파묻히지 않음
            if (buf instanceof MultiBufferSource.BufferSource source) {
                source.endBatch();
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            }
            float e = ads * ads * (3f - 2f * ads);
            float run = sprint * (1f - ads) * (1f - e);                  // 달리기 자세 비중
            float ready = IGun.getIGunOrNull(mainItem) != null ? (1f - sprint * (1f - ads)) * (1f - e) : 0f;   // 총 세움 비중

            ps.translate(READY[0] * ready + SPRINT[0] * run + swayX * (1f - 0.85f * e),
                    READY[1] * ready + SPRINT[1] * run - swayY * (1f - 0.85f * e) - bash * 0.14f,
                    READY[2] * ready + SPRINT[2] * run + bash * 0.10f);

            // 총은 손잡이 위치를 축으로 돌려야 제자리에서 돎 (원점은 눈이라 그냥 돌리면 화면을 가로질러 이동함)
            ps.translate(GRIP[0], GRIP[1], GRIP[2]);
            ps.mulPose(Axis.YP.rotationDegrees(READY[4] * ready + SPRINT[4] * run));
            ps.mulPose(Axis.XP.rotationDegrees(READY[3] * ready + SPRINT[3] * run));
            ps.mulPose(Axis.ZP.rotationDegrees(READY[5] * ready + SPRINT[5] * run));
            ps.translate(-GRIP[0], -GRIP[1], -GRIP[2]);
        }
    }
}
