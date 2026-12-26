package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.BarbedWireEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 시즈 철조망 3D 콘서티나(Concertina) 렌더러 (영상 1·3 기준):
 * - 중앙 어두운 금속 허브 + 2중 은색 면도날 나선 코일 + 풀려나온 청록색 결속 테이프 2가닥.
 * - 계단·반블록 등 경사 지형에서는 각 정점 아래 바닥 높이를 샘플링해 지형에 자연스럽게 밀착됨.
 * - 근접 1타 피격(hits>0) 시 눌린 형태로 파손 상태 표시.
 */
public class BarbedWireRenderer extends EntityRenderer<BarbedWireEntity> {
    private static final ResourceLocation TEX = new ResourceLocation(M6S.MODID, "textures/entity/barbed_wire.png");

    public BarbedWireRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
    }

    @Override
    public ResourceLocation getTextureLocation(BarbedWireEntity entity) {
        return TEX;
    }

    @Override
    public void render(BarbedWireEntity entity, float yaw, float pt, PoseStack ps, MultiBufferSource buffers, int light) {
        ps.pushPose();
        Direction rise = entity.rise();
        if (rise != null) {
            // 계단을 오르는 방향으로 기울이고 수평 폭은 유지
            ps.mulPose(Axis.YP.rotationDegrees(-rise.toYRot()));
            ps.mulPose(Axis.XP.rotationDegrees(-45f));
            ps.scale(1, 1, (float) Math.sqrt(2));
        }
        float t = 1 - entity.opening(pt);
        float width = 1 - 0.86f * t * t * t;
        ps.scale(width, 1 - 0.45f * t, width);
        float yRot = entity.getYRot() + 55 * t * t;
        float rad = (float) Math.toRadians(-yRot);
        float cosY = rise == null ? (float) Math.cos(rad) : Float.NaN;
        float sinY = (float) Math.sin(rad);
        ps.mulPose(Axis.YP.rotationDegrees(-yRot));
        float squash = entity.hits() > 0 ? 0.68f : 1.0f;

        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(TEX));
        PoseStack.Pose pose = ps.last();
        Matrix4f mat = pose.pose();
        Matrix3f norm = pose.normal();

        // 0. 중앙 금속 허브 (영상 1·3 바닥 정중앙 코어)
        drawCenterHub(entity, cosY, sinY, vc, mat, norm, light, squash);
        // 1. 바깥쪽 큰 콘서티나 나선 (2칸 문 커버 지름 ~2.12칸, 18개 기울어진 강철 고리)
        drawRingCoils(entity, cosY, sinY, vc, mat, norm, light, 18, 0.76f, 0.30f, 0.28f * squash, 0.017f, 0.0f);
        // 2. 안쪽 보강 나선 (11개 고리, 위상 오프셋)
        drawRingCoils(entity, cosY, sinY, vc, mat, norm, light, 11, 0.38f, 0.22f, 0.23f * squash, 0.015f, 0.35f);
        // 3. 상단·외곽 연결 강철 와이어
        drawBinderLoop(entity, cosY, sinY, vc, mat, norm, light, 32, 0.94f, 0.14f * squash, 0.014f, 0.0f, false);
        // 4. 풀려나온 청록색 결속 테이프 2가닥 (영상 1·3 시그니처)
        drawBinderLoop(entity, cosY, sinY, vc, mat, norm, light, 26, 0.58f, 0.17f * squash, 0.023f, 0.55f, true);
        drawRibbonTail(entity, cosY, sinY, vc, mat, norm, light, 0.15f, 1.06f, 0.3f, squash);
        drawRibbonTail(entity, cosY, sinY, vc, mat, norm, light, 3.35f, 1.02f, -0.35f, squash);

        ps.popPose();
        super.render(entity, yaw, pt, ps, buffers, light);
    }

    /** 로컬 (lx, lz) 지점 바로 아래의 실제 바닥/계단/반블록 높이 오프셋 계산 */
    private static float groundOffset(BarbedWireEntity entity, float cosY, float sinY, float lx, float lz) {
        if (Float.isNaN(cosY)) return 0f;
        Level level = entity.level();
        // PoseStack Axis.YP.rotationDegrees(-yRot): wx = lx*cos + lz*sin, wz = -lx*sin + lz*cos
        double wx = entity.getX() + lx * cosY + lz * sinY;
        double wz = entity.getZ() - lx * sinY + lz * cosY;
        double baseY = entity.getY();
        int bx = (int) Math.floor(wx);
        int bz = (int) Math.floor(wz);
        int by = (int) Math.floor(baseY);
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        double best = Double.NaN;
        double bestDiff = 1.25;
        for (int dy = 1; dy >= -1; dy--) {
            mp.set(bx, by + dy, bz);
            VoxelShape shape = level.getBlockState(mp).getCollisionShape(level, mp);
            if (!shape.isEmpty()) {
                double top = mp.getY() + shape.max(Direction.Axis.Y);
                double diff = Math.abs(top - baseY);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = top;
                }
            }
        }
        if (Double.isNaN(best)) {
            return 0f;
        }
        return (float) Math.max(-0.85, Math.min(0.85, best - baseY));
    }

    /** 중앙 바닥에 놓인 어두운 금속 코어 허브 */
    private static void drawCenterHub(BarbedWireEntity entity, float cosY, float sinY,
                                      VertexConsumer vc, Matrix4f mat, Matrix3f norm, int light, float squash) {
        float gy = groundOffset(entity, cosY, sinY, 0f, 0f);
        float r = 0.13f;
        float h = 0.08f * squash;
        int segs = 8;
        Vec3 prev = null;
        for (int s = 0; s <= segs; s++) {
            float a = (float) (s * Math.PI * 2.0 / segs);
            Vec3 cur = new Vec3(Math.cos(a) * r, gy + h, Math.sin(a) * r);
            if (prev != null) {
                wireSegment(vc, mat, norm, light, prev, cur, 0.028f, 0.52f, 0.98f, 0.52f, 0.98f);
            }
            prev = cur;
        }
        wireSegment(vc, mat, norm, light, new Vec3(-r, gy + h, 0), new Vec3(r, gy + h, 0), 0.024f, 0.52f, 0.98f, 0.52f, 0.98f);
        wireSegment(vc, mat, norm, light, new Vec3(0, gy + h, -r), new Vec3(0, gy + h, r), 0.024f, 0.52f, 0.98f, 0.52f, 0.98f);
    }

    /** 원형으로 배치된 콘서티나 강철 코일 고리들과 면도날 가시 생성 (지형 경사 추종) */
    private static void drawRingCoils(BarbedWireEntity entity, float cosY, float sinY,
                                      VertexConsumer vc, Matrix4f mat, Matrix3f norm, int light,
                                      int loops, float ringR, float loopR, float height, float thick, float phase) {
        int segs = 10;
        for (int i = 0; i < loops; i++) {
            float a0 = (float) (i * Math.PI * 2.0 / loops) + phase;
            float cx = (float) Math.cos(a0) * ringR;
            float cz = (float) Math.sin(a0) * ringR;
            float tx = (float) -Math.sin(a0), tz = (float) Math.cos(a0);
            float rx = (float) Math.cos(a0), rz = (float) Math.sin(a0);
            float tilt = 0.45f + 0.15f * ((i % 3) - 1);

            Vec3 prev = null;
            for (int s = 0; s <= segs; s++) {
                float th = (float) (s * Math.PI * 2.0 / segs);
                float ct = (float) Math.cos(th);
                float st = (float) Math.sin(th);
                float x = cx + tx * (ct * loopR) + rx * (st * loopR * tilt);
                float z = cz + tz * (ct * loopR) + rz * (st * loopR * tilt);
                float gy = groundOffset(entity, cosY, sinY, x, z);
                float y = gy + 0.025f + (st * 0.5f + 0.5f) * height;
                Vec3 cur = new Vec3(x, y, z);
                if (prev != null) {
                    wireSegment(vc, mat, norm, light, prev, cur, thick, 0.02f, 0.48f, 0.02f, 0.48f);
                    if ((s + i) % 2 == 0) {
                        Vec3 mid = prev.add(cur).scale(0.5);
                        Vec3 out = new Vec3(rx * 0.045, 0.032, rz * 0.045);
                        wireSegment(vc, mat, norm, light, mid.subtract(out.scale(0.5)), mid.add(out), thick * 1.15f, 0.52f, 0.98f, 0.02f, 0.48f);
                    }
                }
                prev = cur;
            }
        }
    }

    /** 코일들을 묶어주는 가로 연결 와이어 또는 청록색 결속 테이프 */
    private static void drawBinderLoop(BarbedWireEntity entity, float cosY, float sinY,
                                       VertexConsumer vc, Matrix4f mat, Matrix3f norm, int light,
                                       int segs, float rad, float baseY, float thick, float phase, boolean teal) {
        Vec3 prev = null;
        for (int s = 0; s <= segs; s++) {
            float a = (float) (s * Math.PI * 2.0 / segs) + phase;
            float r = rad + 0.06f * (float) Math.sin(a * 5.0);
            float x = (float) Math.cos(a) * r;
            float z = (float) Math.sin(a) * r;
            float gy = groundOffset(entity, cosY, sinY, x, z);
            float y = gy + Math.max(0.02f, baseY + 0.04f * (float) Math.cos(a * 7.0));
            Vec3 cur = new Vec3(x, y, z);
            if (prev != null) {
                if (teal) {
                    wireSegment(vc, mat, norm, light, prev, cur, thick, 0.02f, 0.48f, 0.52f, 0.98f);
                } else {
                    float u0 = (s % 3 == 0) ? 0.52f : 0.02f;
                    float u1 = (s % 3 == 0) ? 0.98f : 0.48f;
                    wireSegment(vc, mat, norm, light, prev, cur, thick, u0, u1, 0.02f, 0.48f);
                }
            }
            prev = cur;
        }
    }

    /** 바깥으로 자연스럽게 풀려 나온 청록색 결속 테이프 꼬리 */
    private static void drawRibbonTail(BarbedWireEntity entity, float cosY, float sinY,
                                       VertexConsumer vc, Matrix4f mat, Matrix3f norm, int light,
                                       float startAng, float maxR, float curve, float squash) {
        int segs = 10;
        Vec3 prev = null;
        for (int s = 0; s <= segs; s++) {
            float t = s / (float) segs;
            float r = 0.12f + t * maxR;
            float a = startAng + curve * (float) Math.sin(t * Math.PI * 1.5f);
            float x = (float) Math.cos(a) * r;
            float z = (float) Math.sin(a) * r;
            float gy = groundOffset(entity, cosY, sinY, x, z);
            float y = gy + 0.03f + 0.06f * squash * (float) Math.sin(t * Math.PI);
            Vec3 cur = new Vec3(x, y, z);
            if (prev != null) {
                wireSegment(vc, mat, norm, light, prev, cur, 0.024f, 0.02f, 0.48f, 0.52f, 0.98f);
            }
            prev = cur;
        }
    }

    /** 교차 2면 리본으로 입체적인 와이어·테이프 한 마디를 그림 */
    private static void wireSegment(VertexConsumer vc, Matrix4f mat, Matrix3f norm, int light,
                                    Vec3 a, Vec3 b, float w, float u0, float u1, float v0, float v1) {
        Vec3 d = b.subtract(a);
        if (d.lengthSqr() < 1e-7) {
            return;
        }
        Vec3 s1 = d.cross(new Vec3(0, 1, 0));
        if (s1.lengthSqr() < 1e-6) {
            s1 = d.cross(new Vec3(1, 0, 0));
        }
        s1 = s1.normalize().scale(w);
        Vec3 s2 = d.cross(s1).normalize().scale(w);
        quad(vc, mat, norm, light, a.add(s1), a.subtract(s1), b.subtract(s1), b.add(s1), u0, u1, v0, v1);
        quad(vc, mat, norm, light, a.add(s2), a.subtract(s2), b.subtract(s2), b.add(s2), u0, u1, v0, v1);
    }

    private static void quad(VertexConsumer vc, Matrix4f mat, Matrix3f norm, int light,
                             Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float u0, float u1, float v0, float v1) {
        vc.vertex(mat, (float) p0.x, (float) p0.y, (float) p0.z).color(255, 255, 255, 255)
                .uv(u0, v0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(norm, 0, 1, 0).endVertex();
        vc.vertex(mat, (float) p1.x, (float) p1.y, (float) p1.z).color(255, 255, 255, 255)
                .uv(u1, v0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(norm, 0, 1, 0).endVertex();
        vc.vertex(mat, (float) p2.x, (float) p2.y, (float) p2.z).color(255, 255, 255, 255)
                .uv(u1, v1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(norm, 0, 1, 0).endVertex();
        vc.vertex(mat, (float) p3.x, (float) p3.y, (float) p3.z).color(255, 255, 255, 255)
                .uv(u0, v1).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(norm, 0, 1, 0).endVertex();
    }
}
