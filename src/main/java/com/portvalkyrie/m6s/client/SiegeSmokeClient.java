package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.GasCloud;
import me.xjqsh.lrtactical.entity.SmokeGrenadeEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 최신 레인보우 식스 시즈 스타일 볼류메트릭 연막 렌더러.
 * - 일반 연막탄(lrtactical SmokeGrenadeEntity): 벽을 존중해 공간을 꽉 채우는 짙은 불투명 회백색 연막 벽.
 * - 스모크 독가스(m6s GasCloud): 같은 볼류메트릭 연막을 반투명한 짙은 노란색(Compound Z8)으로 그림.
 * - 카메라가 연막 안에 들어가면 부드러운 내부 시야 차폐/황색 틴트 오버레이를 적용함.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SiegeSmokeClient {
    private static final ResourceLocation TEX = new ResourceLocation(M6S.MODID, "textures/effect/siege_smoke.png");
    private static final int SMOKE_START = 40;
    private static final int SMOKE_POP = 5;      // 터질 때 진해지는 시간, 크기는 처음부터 최대
    private static final int SMOKE_LIFE = 340;
    private static final double SMOKE_RX = 4.2, SMOKE_UP = 3.5, SMOKE_DOWN = 1.5;

    private static final Set<GasCloud> GAS_CLOUDS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<SmokeGrenadeEntity, SmokeState> SMOKES = new IdentityHashMap<>();

    /** 카메라 내부 오버레이 강도(0..1) 및 색상 */
    private static float insideGrey, insideYellow;

    private static final class SmokeState {
        final List<BlockPos> cells = new ArrayList<>();
        int lastFlood = -100;
    }

    private record Puff(double x, double y, double z, double distSq, float size, float roll,
                        float r, float g, float b, float a) {
    }

    private SiegeSmokeClient() {
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        Entity e = event.getEntity();
        if (e instanceof GasCloud g) {
            GAS_CLOUDS.add(g);
        } else if (e instanceof SmokeGrenadeEntity s) {
            SMOKES.put(s, new SmokeState());
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        Entity e = event.getEntity();
        if (e instanceof GasCloud g) {
            GAS_CLOUDS.remove(g);
        } else if (e instanceof SmokeGrenadeEntity s) {
            SMOKES.remove(s);
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            GAS_CLOUDS.clear();
            SMOKES.clear();
            insideGrey = 0;
            insideYellow = 0;
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.level == null || mc.isPaused()) {
            return;
        }
        GAS_CLOUDS.removeIf(Entity::isRemoved);
        SMOKES.keySet().removeIf(Entity::isRemoved);
        for (Map.Entry<SmokeGrenadeEntity, SmokeState> e : SMOKES.entrySet()) {
            SmokeGrenadeEntity s = e.getKey();
            SmokeState st = e.getValue();
            if (s.tickCount < SMOKE_START) {
                continue;
            }
            int age = s.tickCount - SMOKE_START;
            if (age - st.lastFlood >= 16 || st.cells.isEmpty()) {      // 벽이 부서지면 다시 채움
                st.lastFlood = age;
                flood(mc.level, BlockPos.containing(s.getX(), s.getY() + 0.15, s.getZ()), st.cells);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderWorld(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || (GAS_CLOUDS.isEmpty() && SMOKES.isEmpty())) {
            insideGrey = 0;
            insideYellow = 0;
            return;
        }
        Camera cam = event.getCamera();
        Vec3 camPos = cam.getPosition();
        float partial = event.getPartialTick();
        float time = (level.getGameTime() + partial) * 0.05f;

        List<Puff> puffs = new ArrayList<>(256);
        float targetGrey = 0f, targetYellow = 0f;

        // 1. 일반 연막탄 (최신 시즈 짙은 불투명 회백색 연막)
        for (Map.Entry<SmokeGrenadeEntity, SmokeState> e : SMOKES.entrySet()) {
            SmokeGrenadeEntity s = e.getKey();
            if (s.tickCount < SMOKE_START) {
                continue;
            }
            List<BlockPos> cells = e.getValue().cells;
            if (cells.isEmpty()) {
                continue;
            }
            float age = s.tickCount - SMOKE_START + partial;
            float fadeIn = Mth.clamp(age / SMOKE_POP, 0f, 1f);
            float fadeOut = Mth.clamp((SMOKE_LIFE - age) / 28f, 0f, 1f);
            float fade = fadeIn * fadeOut;
            if (fade <= 0.01f) {
                continue;
            }
            targetGrey = Math.max(targetGrey, collectPuffs(level, camPos, s.position(), cells, false, fade, time, puffs));
        }

        // 2. 스모크 독가스 (같은 최신 시즈 연막을 반투명한 짙은 노란색으로)
        for (GasCloud c : GAS_CLOUDS) {
            List<BlockPos> cells = c.cells();
            if (cells.isEmpty()) {
                continue;
            }
            float age = c.tickCount + partial;
            float fadeIn = Mth.clamp(age / SMOKE_POP, 0f, 1f);
            float fadeOut = Mth.clamp((GasCloud.LIFE - age) / 24f, 0f, 1f);
            float fade = fadeIn * fadeOut;
            if (fade <= 0.01f) {
                continue;
            }
            targetYellow = Math.max(targetYellow, collectPuffs(level, camPos, c.position(), cells, true, fade, time, puffs));
        }

        insideGrey = Mth.lerp(0.25f, insideGrey, targetGrey);
        insideYellow = Mth.lerp(0.25f, insideYellow, targetYellow);

        if (puffs.isEmpty()) {
            return;
        }
        // 뒤에서 앞으로 깊이 정렬
        puffs.sort(Comparator.comparingDouble(Puff::distSq).reversed());

        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-camPos.x, -camPos.y, -camPos.z);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, TEX);

        Quaternionf camRot = cam.rotation();
        Vector3f right = new Vector3f(1, 0, 0).rotate(camRot);
        Vector3f up = new Vector3f(0, 1, 0).rotate(camRot);
        Matrix4f mat = ps.last().pose();

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

        for (Puff p : puffs) {
            float cos = Mth.cos(p.roll);
            float sin = Mth.sin(p.roll);
            float rx = (right.x * cos - up.x * sin) * p.size;
            float ry = (right.y * cos - up.y * sin) * p.size;
            float rz = (right.z * cos - up.z * sin) * p.size;
            float ux = (right.x * sin + up.x * cos) * p.size;
            float uy = (right.y * sin + up.y * cos) * p.size;
            float uz = (right.z * sin + up.z * cos) * p.size;
            float cx = (float) p.x, cy = (float) p.y, cz = (float) p.z;

            buf.vertex(mat, cx - rx - ux, cy - ry - uy, cz - rz - uz).uv(0f, 1f).color(p.r, p.g, p.b, p.a).endVertex();
            buf.vertex(mat, cx - rx + ux, cy - ry + uy, cz - rz + uz).uv(0f, 0f).color(p.r, p.g, p.b, p.a).endVertex();
            buf.vertex(mat, cx + rx + ux, cy + ry + uy, cz + rz + uz).uv(1f, 0f).color(p.r, p.g, p.b, p.a).endVertex();
            buf.vertex(mat, cx + rx - ux, cy + ry - uy, cz + rz - uz).uv(1f, 1f).color(p.r, p.g, p.b, p.a).endVertex();
        }
        tess.end();

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        ps.popPose();
    }

    /** 각 셀에서 부드럽게 소용돌이치는 볼류메트릭 연막 레이어 퍼프 생성 + 카메라 내부 강도 계산 */
    private static float collectPuffs(Level level, Vec3 camPos, Vec3 origin, List<BlockPos> cells,
                                      boolean yellow, float fade, float time, List<Puff> out) {
        float inside = 0f;
        int stride = cells.size() > 140 ? 2 : 1;
        for (int idx = 0; idx < cells.size(); idx += stride) {
            BlockPos bp = cells.get(idx);
            double bx = bp.getX() + 0.5, by = bp.getY() + 0.5, bz = bp.getZ() + 0.5;
            double camDistSq = camPos.distanceToSqr(bx, by, bz);
            if (camDistSq > 64 * 64) {
                continue;
            }
            if (camDistSq < 2.25) {
                float prox = 1f - (float) (Math.sqrt(camDistSq) / 1.5);
                inside = Math.max(inside, prox * fade);
            }
            int light = Math.max(level.getBrightness(LightLayer.SKY, bp), level.getBrightness(LightLayer.BLOCK, bp));
            float shade = 0.58f + 0.42f * (light / 15f);
            float heightGrad = Mth.clamp((float) ((by - origin.y) / 3.5), 0f, 1f);

            int lobes = stride > 1 ? 2 : (camDistSq < 18 * 18 ? 2 : 1);
            for (int k = 0; k < lobes; k++) {
                long h = bp.asLong() * 0x9E3779B97F4A7C15L ^ (k * 0xBF58476D1CE4E5B9L);
                float h1 = ((h >>> 8) & 0xFF) / 255f - 0.5f;
                float h2 = ((h >>> 16) & 0xFF) / 255f - 0.5f;
                float h3 = ((h >>> 24) & 0xFF) / 255f - 0.5f;
                float phase = ((h >>> 32) & 0xFF) / 255f * Mth.TWO_PI;
                float spin = (((h >>> 40) & 1) == 0 ? 1f : -1f) * (0.12f + 0.08f * (((h >>> 41) & 0xF) / 15f));

                double px = bx + h1 * 0.72 + Mth.sin(time * 0.65f + phase) * 0.14;
                double py = by + h2 * 0.55 + Mth.cos(time * 0.48f + phase) * 0.10;
                double pz = bz + h3 * 0.72 + Mth.cos(time * 0.62f + phase * 1.3f) * 0.14;
                double d2 = camPos.distanceToSqr(px, py, pz);
                if (d2 < 0.20) {
                    continue; // 카메라 바로 앞 클리핑 방지 (내부 오버레이가 대신 가림)
                }
                float size = (yellow ? 1.55f : 1.75f) + 0.45f * (((h >>> 46) & 0xFF) / 255f);
                float roll = phase + time * spin;

                float r, g, b, a;
                if (yellow) {
                    // 반투명한 짙은 노란색 (R6 스모크 독가스 Compound Z8)
                    float lift = 0.78f + 0.22f * heightGrad;
                    r = Mth.clamp(0.76f * shade * lift, 0f, 1f);
                    g = Mth.clamp(0.60f * shade * lift, 0f, 1f);
                    b = Mth.clamp(0.07f * shade * lift, 0f, 1f);
                    a = fade * 0.46f;
                } else {
                    // 최신 시즈 짙은 불투명 회백색 연막
                    float lift = 0.74f + 0.24f * heightGrad;
                    float base = Mth.clamp(0.84f * shade * lift, 0f, 1f);
                    r = base * 0.97f;
                    g = base * 0.99f;
                    b = Math.min(1f, base * 1.02f);
                    a = fade * 0.88f;
                }
                out.add(new Puff(px, py, pz, d2, size, roll, r, g, b, a));
            }
        }
        return inside;
    }

    /** 카메라가 연막/독가스 내부에 있을 때 시야 차폐 오버레이 표시 */
    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay().id().getPath().equals("vignette") || (insideGrey < 0.01f && insideYellow < 0.01f)) {
            return;
        }
        if (!event.getOverlay().id().getPath().equals("crosshair")) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        int w = event.getWindow().getGuiScaledWidth();
        int h = event.getWindow().getGuiScaledHeight();
        if (insideGrey > 0.01f) {
            int alpha = Math.min(238, Math.round(insideGrey * 238f));
            g.fill(0, 0, w, h, (alpha << 24) | 0xB8BDC2);
        }
        if (insideYellow > 0.01f) {
            int alpha = Math.min(140, Math.round(insideYellow * 140f));
            g.fill(0, 0, w, h, (alpha << 24) | 0x9C7D0C);
        }
    }

    /** 일반 연막탄용 벽 존중 BFS 공간 채우기 */
    private static void flood(BlockGetter level, BlockPos start, List<BlockPos> out) {
        out.clear();
        Map<BlockPos, Integer> seen = new HashMap<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        seen.put(start, 0);
        q.add(start);
        while (!q.isEmpty()) {
            BlockPos p = q.poll();
            out.add(p);
            int d = seen.get(p);
            if (d >= 8) {
                continue;
            }
            for (Direction dir : Direction.values()) {
                BlockPos n = p.relative(dir);
                if (seen.containsKey(n)) {
                    continue;
                }
                int dx = n.getX() - start.getX(), dy = n.getY() - start.getY(), dz = n.getZ() - start.getZ();
                if (dx * dx + dz * dz > SMOKE_RX * SMOKE_RX || dy > SMOKE_UP || dy < -SMOKE_DOWN || blocked(level, n)) {
                    continue;
                }
                seen.put(n, d + 1);
                q.add(n);
            }
        }
    }

    private static boolean blocked(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.isAir()) {
            return false;
        }
        VoxelShape sh = s.getCollisionShape(level, pos);
        return !sh.isEmpty() && sh.bounds().getSize() > 0.85;
    }
}
