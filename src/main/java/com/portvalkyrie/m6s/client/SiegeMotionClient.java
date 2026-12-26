package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.LowCrouch;
import com.portvalkyrie.m6s.siege.AshRounds;
import com.portvalkyrie.m6s.siege.Siege;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * 시즈 스타일 3인칭 전술 모션 (방패 / 주총 / 권총).
 * LeanRenderMixin에서 setupAnim 직후(바닐라·NEA·TACZ 뒤, 로우 크라우치·기울이기 앞)에 적용하고 렌더 후 복원함.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SiegeMotionClient {
    private static final int NONE = 0, SHIELD = 1, RIFLE = 2, PISTOL = 3;

    /** 플레이어별 부드러운 모션 블렌딩 상태 */
    private static final class State {
        float sprint, prevSprint;
        float shield, prevShield;
        float extended, prevExtended;
        float phase, prevPhase;
        int kind;
        final GunGait gait = new GunGait();
        boolean seen;
    }

    private static final Map<Integer, State> STATES = new HashMap<>();
    private static final ModelPart[] PARTS = new ModelPart[12];
    private static final float[] WAS = new float[12 * 6];
    private static int saved;

    private SiegeMotionClient() {
    }

    /** 손에 든 장비 종류 판별 (방패 / 주총 / 권총) */
    private static int classify(ItemStack s) {
        if (s.isEmpty()) {
            return NONE;
        }
        if (s.is(Siege.FLARE.get()) || s.is(Siege.TOWER.get())) {
            return SHIELD;
        }
        IGun g = IGun.getIGunOrNull(s);
        if (g == null || AshRounds.marked(s)) {
            return NONE;
        }
        try {
            boolean pistol = TimelessAPI.getCommonGunIndex(g.getGunId(s))
                    .map(i -> "pistol".equals(i.getType())).orElse(false);
            return pistol ? PISTOL : RIFLE;
        } catch (RuntimeException | LinkageError e) {
            return RIFLE;
        }
    }

    public static boolean isGuard(ItemStack stack) {
        return stack.is(Siege.FLARE.get()) || stack.is(Siege.TOWER.get());
    }

    public static ItemStack guard(Player p) {
        return com.portvalkyrie.m6s.siege.FieldKit.held(p);
    }

    public static boolean aimingGuard(Player p) {
        return isGuard(p.getOffhandItem()) && classify(p.getMainHandItem()) == PISTOL
                && IGunOperator.fromLivingEntity(p).getSynIsAiming();
    }

    private static boolean shieldExtended(ItemStack s) {
        return s.is(Siege.TOWER.get()) && s.hasTag() && s.getTag().getBoolean("Extended");
    }

    /** TACZ 조준·재장전 중이면 총기 포즈를 양보함 */
    private static boolean gunBusy(Player p) {
        try {
            IGunOperator op = IGunOperator.fromLivingEntity(p);
            return op.getSynIsAiming() || op.getSynAimingProgress() > 0.01f
                    || op.getSynReloadState().getStateType().isReloading() || op.getSynIsBolting()
                    || op.getSynDrawCoolDown() > 0 || op.getSynShootCoolDown() > 0 || op.getSynMeleeCoolDown() > 0;
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }

    /** 모션을 적용해도 되는 일반 지상 자세인지 확인 */
    private static boolean eligible(Player p) {
        return p.isAlive() && !p.isSpectator() && !p.isPassenger() && !p.isFallFlying()
                && !p.getAbilities().flying && p.getPose() != Pose.SWIMMING && p.getPose() != Pose.SLEEPING
                && RappelPose.upright(p) == null;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            STATES.clear();
            return;
        }
        if (mc.isPaused()) return;
        for (State s : STATES.values()) {
            s.seen = false;
        }
        for (Player p : mc.level.players()) {
            State s = STATES.computeIfAbsent(p.getId(), k -> new State());
            s.seen = true;
            s.prevSprint = s.sprint;
            s.prevShield = s.shield;
            s.prevExtended = s.extended;
            s.prevPhase = s.phase;

            boolean ok = eligible(p);
            ItemStack main = guard(p);
            int kind = ok ? classify(main) : NONE;
            s.kind = kind;

            double speed = Math.hypot(p.getX() - p.xo, p.getZ() - p.zo);
            boolean moving = speed > 0.03;
            if ((kind == RIFLE || kind == PISTOL) && canPoseGun(p)) {
                double yaw = Math.toRadians(p.yBodyRot);
                float lateral = (float)(((p.getX() - p.xo) * Math.cos(yaw)
                        + (p.getZ() - p.zo) * Math.sin(yaw)) / Math.max(0.01, speed));
                s.gait.tick(kind == PISTOL, p.isSprinting(), (float)speed, lateral);
            } else {
                s.gait.reset();
            }
            boolean sprinting = ok && p.isSprinting() && moving && !LowCrouch.low(p)
                    && kind == SHIELD && !shieldExtended(main);

            float tSprint = sprinting ? 1f : 0f;
            float tShield = kind == SHIELD ? 1f : 0f;
            float tExt = kind == SHIELD && shieldExtended(main) ? 1f : 0f;

            // 부드러운 전환 보간
            s.sprint += (tSprint - s.sprint) * 0.34f;
            s.shield += (tShield - s.shield) * 0.36f;
            s.extended += (tExt - s.extended) * 0.30f;

            float stepRate = 0.44f;
            if (moving && (s.sprint > 0.02f || s.shield > 0.02f)) {
                s.phase += stepRate * (float) Mth.clamp(speed / 0.22, 0.55, 1.35);
            }
        }
        STATES.values().removeIf(s -> !s.seen);
    }

    /** LeanRenderMixin에서 setupAnim 직후 호출: 시즈 3인칭 전술 포즈 적용 */
    public static void pose(LivingEntity e, EntityModel<?> model, float partial) {
        restore();
        if (!(e instanceof Player p) || !(model instanceof HumanoidModel<?> m) || LeanClient.inScreen()) {
            return;
        }
        State s = STATES.get(p.getId());
        if (s == null) {
            return;
        }
        float wSprint = Mth.lerp(partial, s.prevSprint, s.sprint);
        float wShield = Mth.lerp(partial, s.prevShield, s.shield);
        float wExt = Mth.lerp(partial, s.prevExtended, s.extended);
        boolean gun = s.kind == RIFLE || s.kind == PISTOL;
        if (gun) {
            if (!eligible(p) || !canPoseGun(p) || classify(p.getMainHandItem()) != s.kind) return;
            s.gait.sample(partial, p.tickCount + partial, m.head.xRot);
            if (s.gait.blend < 0.01f) return;
        } else if (s.kind != SHIELD || !eligible(p) || !isGuard(guard(p))) {
            return;
        }
        float ph = Mth.lerp(partial, s.prevPhase, s.phase);

        save(m.head);
        save(m.hat);
        save(m.body);
        save(m.rightArm);
        save(m.leftArm);
        save(m.rightLeg);
        save(m.leftLeg);
        if (m instanceof PlayerModel<?> pm) {
            save(pm.jacket);
            save(pm.rightSleeve);
            save(pm.leftSleeve);
            save(pm.rightPants);
            save(pm.leftPants);
        }

        if (gun) {
            applyGun(m, s.gait, p.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT);
        } else if (wShield >= 0.01f) {
            applyShield(p, m, wShield, wExt, wSprint, ph);
        }
        syncLayers(m);
    }

    /** 방패병(블리츠·몽타뉴): 정면 방패 고정 + 확장 시 철벽 자세 + 달리기 시 정면 돌진 */
    private static void applyShield(Player p, HumanoidModel<?> m, float w, float ext, float sp, float ph) {
        float s1 = Mth.sin(ph), c1 = Mth.cos(ph);
        boolean off = isGuard(p.getOffhandItem());
        boolean left = !off || p.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT;
        ModelPart brace = left ? m.leftArm : m.rightArm;
        ModelPart free = left ? m.rightArm : m.leftArm;
        float sign = left ? 1 : -1;
        float aim = aimingGuard(p) ? 1 : 0;
        // 보조 손으로 받치고 총기 조준과 재장전 유지
        brace.xRot = Mth.lerp(w, brace.xRot, -1.41f + 0.38f * aim + 0.03f * sp * s1);
        brace.yRot = Mth.lerp(w, brace.yRot, 0.25f * sign);
        brace.zRot = Mth.lerp(w, brace.zRot, 0.03f * sign);
        if (!off || p.getMainHandItem().isEmpty()) {
            free.xRot = Mth.lerp(w, free.xRot, -0.88f - 0.5f * ext - 0.10f * sp);
            free.yRot = Mth.lerp(w, free.yRot, -0.32f * sign);
            free.zRot = Mth.lerp(w, free.zRot, -0.06f * sign);
        }

        // 상체 전경 & 돌진 보폭
        float lean = w * (0.06f * ext + 0.24f * sp);
        if (lean > 0.005f) {
            tiltTorso(m, lean, 0.04f * sp * c1, 0.35f * sp * Math.abs(s1));
        }
        if (sp > 0.01f) {
            float leg = 0.68f * s1;
            m.rightLeg.xRot = Mth.lerp(sp, m.rightLeg.xRot, leg);
            m.leftLeg.xRot = Mth.lerp(sp, m.leftLeg.xRot, -leg);
        }
    }

    private static boolean canPoseGun(Player p) {
        return p.onGround() && !p.isCrouching() && !p.isUsingItem() && !p.swinging && !p.onClimbable()
                && !p.isInWater() && !LowCrouch.low(p) && !p.getOffhandItem().is(Siege.FLARE.get())
                && !p.getOffhandItem().is(Siege.TOWER.get()) && !gunBusy(p);
    }

    private static void applyGun(HumanoidModel<?> m, GunGait g, boolean left) {
        float w = g.blend;
        float sign = left ? -1 : 1;
        ModelPart grip = left ? m.leftArm : m.rightArm;
        ModelPart support = left ? m.rightArm : m.leftArm;
        grip.xRot = Mth.lerp(w, grip.xRot, g.gripX);
        grip.yRot = Mth.lerp(w, grip.yRot, sign * g.gripY);
        grip.zRot = Mth.lerp(w, grip.zRot, sign * g.gripZ);
        support.xRot = Mth.lerp(w, support.xRot, g.supportX);
        support.yRot = Mth.lerp(w, support.yRot, sign * g.supportY);
        support.zRot = Mth.lerp(w, support.zRot, sign * g.supportZ);

        float lean = g.lean * w, yaw = sign * g.yaw * w;
        float drop = 12 * (1 - Mth.cos(lean)) + g.bob * w;
        float forward = -12 * Mth.sin(lean);
        m.body.xRot += lean;
        m.body.yRot += yaw;
        m.body.zRot += g.roll * w;
        // 허리 기준으로 숙이고 양어깨와 머리도 몸통을 따라 이동
        m.body.z += forward;
        m.body.y += drop;
        m.body.x += 12 * g.roll * w;
        m.head.z += forward;
        m.head.y += drop;
        m.head.x += 12 * g.roll * w;
        m.rightArm.z += forward + 5 * Mth.sin(yaw);
        m.leftArm.z += forward - 5 * Mth.sin(yaw);
        m.rightArm.x += 10 * g.roll * w;
        m.leftArm.x += 10 * g.roll * w;
        m.rightArm.y += drop - 5 * g.roll * w;
        m.leftArm.y += drop + 5 * g.roll * w;
        m.rightLeg.xRot = Mth.lerp(w * g.legWeight, m.rightLeg.xRot, sign * g.leg);
        m.leftLeg.xRot = Mth.lerp(w * g.legWeight, m.leftLeg.xRot, -sign * g.leg);
    }

    /** 상체를 앞으로 숙이면서 머리·어깨 위치를 함께 보정함 */
    private static void tiltTorso(HumanoidModel<?> m, float lean, float yaw, float bob) {
        m.body.xRot += lean;
        m.body.yRot += yaw;
        float dz = -Mth.sin(lean) * 2.2f;
        float dy = (1f - Mth.cos(lean)) * 2.0f + bob;
        m.body.y += dy;
        m.head.z += dz;
        m.head.y += dy;
        m.rightArm.z += dz;
        m.rightArm.y += dy;
        m.leftArm.z += dz;
        m.leftArm.y += dy;
    }

    private static void syncLayers(HumanoidModel<?> m) {
        m.hat.copyFrom(m.head);
        if (m instanceof PlayerModel<?> pm) {
            pm.jacket.copyFrom(m.body);
            pm.rightSleeve.copyFrom(m.rightArm);
            pm.leftSleeve.copyFrom(m.leftArm);
            pm.rightPants.copyFrom(m.rightLeg);
            pm.leftPants.copyFrom(m.leftLeg);
        }
    }

    private static void save(ModelPart part) {
        if (saved >= PARTS.length) {
            return;
        }
        PARTS[saved] = part;
        int o = saved * 6;
        WAS[o] = part.x;
        WAS[o + 1] = part.y;
        WAS[o + 2] = part.z;
        WAS[o + 3] = part.xRot;
        WAS[o + 4] = part.yRot;
        WAS[o + 5] = part.zRot;
        saved++;
    }

    /** 렌더 직후 모델 파트를 원래 값으로 되돌림 */
    public static void restore() {
        for (int i = saved - 1; i >= 0; i--) {
            ModelPart p = PARTS[i];
            int o = i * 6;
            p.x = WAS[o];
            p.y = WAS[o + 1];
            p.z = WAS[o + 2];
            p.xRot = WAS[o + 3];
            p.yRot = WAS[o + 4];
            p.zRot = WAS[o + 5];
            PARTS[i] = null;
        }
        saved = 0;
    }
}
