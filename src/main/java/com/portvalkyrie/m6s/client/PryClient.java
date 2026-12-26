package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.BarricadeBlock;
import com.portvalkyrie.m6s.siege.BarricadePry;
import com.portvalkyrie.m6s.siege.Breakables;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Quaternionf;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A defender tearing a barricade down (siege/BarricadePry), as the server told us, after the user's R6 screenshots:
 * the crowbar comes up and its hook goes over the barricade's real top (a door's or a window's) by HOOK, one hard
 * yank down with both hands, the body leaning back, the whole of it bursts at BREAK and the arms come back down.
 * The crowbar is drawn in the world for everyone (so it sits on the top edge), out only while it lasts; first
 * person adds the bare arms going up out of view and yanked down past the bottom, and the view following them.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class PryClient {
    /** 0..1 of the 1 s: hooked over the top, and the break */
    private static final float HOOKED = BarricadePry.HOOK / (float) BarricadePry.TICKS, BROKE = BarricadePry.BREAK / (float) BarricadePry.TICKS;
    /**
     * the crowbar model (barricade_ghost_crowbar): from the grip (blocks), the gooseneck's underside along -z, which
     * sits on the top edge, and the bar's offset to the room side of it (+y toward the barricade), so the claw comes
     * down just past the boards' far face
     */
    private static final double HOOK_ALONG = 13 / 16.0, HOOK_UP = 0.5 / 16;

    /** a pry going: when it began, the hook's spot on the top edge (room side), the way out through the opening */
    private record Pry(long start, Vec3 hook, Direction facing) {
    }

    private static final Map<Integer, Pry> PRYING = new HashMap<>();
    private static final Set<Integer> LEANED = new HashSet<>();

    private PryClient() {
    }

    public static void pry(int entity, boolean on, BlockPos cell) {
        Minecraft mc = Minecraft.getInstance();
        if (!on || mc.level == null) {
            PRYING.remove(entity);
            return;
        }
        BlockState s = mc.level.getBlockState(cell);
        Entity e = mc.level.getEntity(entity);
        if (!(s.getBlock() instanceof BarricadeBlock) || e == null) {
            return;
        }
        Direction f = s.getValue(BarricadeBlock.FACING);
        Direction.Axis across = f.getClockWise().getAxis();
        List<BlockPos> unit = Breakables.unit(mc.level, cell);
        int top = cell.getY(), lo = cell.get(across), hi = lo;
        for (BlockPos c : unit) {
            top = Math.max(top, c.getY());
            lo = Math.min(lo, c.get(across));
            hi = Math.max(hi, c.get(across));
        }
        // over the top board's edge on the room side, across where the player stands
        Vec3 face = BarricadeBlock.plane(s, cell).subtract(f.getStepX() * (0.75 / 16 + 0.03), 0, f.getStepZ() * (0.75 / 16 + 0.03));
        double side = Mth.clamp(e.position().get(across), lo + 0.25, hi + 0.75);
        Vec3 hook = across == Direction.Axis.X ? new Vec3(side, top + 1 - 0.02, face.z) : new Vec3(face.x, top + 1 - 0.02, side);
        PRYING.put(entity, new Pry(mc.level.getGameTime(), hook, f));
    }

    /** 0..1 of this entity's pry, -1 when it isn't prying (or the stop never came) */
    static float progress(Entity e, float partial) {
        Pry p = PRYING.get(e.getId());
        if (p == null) {
            return -1;
        }
        float t = (e.level().getGameTime() - p.start + partial) / BarricadePry.TICKS;
        if (t > 1.5f) {
            PRYING.remove(e.getId());
            return -1;
        }
        return Anim.clamp01(t);
    }

    /** reach up and hook (0..1 by HOOKED), the yank (0..1 from HOOKED to BROKE, speeding up), the arms back down after */
    private static float[] phases(float t) {
        float up = Anim.easeInOut(Anim.clamp01(t / HOOKED));
        float u = Anim.clamp01((t - HOOKED) / (BROKE - HOOKED));
        float down = Anim.easeOut(Anim.clamp01((t - BROKE) / (1 - BROKE)));
        return new float[]{up, u * u, down};
    }

    /** the body leaning back into the yank and straightening after (degrees) */
    private static float lean(float[] k) {
        return 18 * k[1] * (1 - k[2]);
    }

    /** third person: both arms up overhead to the hook, yanked down to the chest, then down at the sides */
    private static final HumanoidModel.ArmPose BAR = HumanoidModel.ArmPose.create("M6S_PRY", true, (model, entity, arm) -> {
        float t = progress(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        float[] k = phases(t);
        boolean right = arm == HumanoidArm.RIGHT;
        float raised = Mth.lerp(k[0], -0.5f, right ? -2.85f : -2.65f);
        float x = Mth.lerp(k[1], raised, right ? -0.85f : -1.0f);
        (right ? model.rightArm : model.leftArm).xRot = Mth.lerp(k[2], x, 0);
        (right ? model.rightArm : model.leftArm).yRot = (right ? -0.1f : 0.25f) * (1 - k[2]);
        (right ? model.rightArm : model.leftArm).zRot = 0;
    });

    @SubscribeEvent
    public static void onRenderPre(RenderPlayerEvent.Pre event) {
        Player p = event.getEntity();
        float t = progress(p, event.getPartialTick());
        if (t < 0) {
            return;
        }
        event.getRenderer().getModel().rightArmPose = BAR;
        event.getRenderer().getModel().leftArmPose = BAR;
        float lean = lean(phases(t));
        if (lean > 0.01f) {                  // back and down into the yank, about the hips
            float r = (float) Math.toRadians(Mth.rotLerp(event.getPartialTick(), p.yBodyRotO, p.yBodyRot));
            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            ps.translate(0, -0.12 * lean / 18, 0);
            ps.translate(0, 0.9, 0);
            ps.mulPose(new Quaternionf().rotateAxis((float) Math.toRadians(-lean), Mth.cos(r), 0, Mth.sin(r)));
            ps.translate(0, -0.9, 0);
            LEANED.add(p.getId());
        }
    }

    @SubscribeEvent
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        if (LEANED.remove(event.getEntity().getId())) {
            event.getPoseStack().popPose();
        }
    }

    /** first person: the view goes up to the hook, follows the yank down, and comes back level */
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float t = progress(mc.player, (float) event.getPartialTick());
        if (t < 0) {
            return;
        }
        float[] k = phases(t);
        event.setPitch(event.getPitch() + (-12 * k[0] + 30 * k[1]) * (1 - k[2]));
    }

    /**
     * first person: the bare hands up out of the top of the view to the hook, then yanked down past the bottom (before
     * the other mods' hand renderers, so a held gun is not drawn over them)
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        float t = mc.player == null ? -1 : progress(mc.player, event.getPartialTick());
        if (t < 0) {
            return;
        }
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND || t >= BROKE + 0.05f) {
            return;   // both arms are drawn with the main hand; after the yank they are out of sight below
        }
        float[] k = phases(t);
        for (HumanoidArm arm : HumanoidArm.values()) {
            boolean right = arm == HumanoidArm.RIGHT;
            float f = right ? 1 : -1;
            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            float y = Mth.lerp(k[1], -0.3f + 0.85f * k[0], -1.0f);
            ChargeClient.armTransform(ps, arm, right ? -0.1f : -0.22f, y + (right ? 0 : 0.06f), -0.18f * k[0] * (1 - k[1]));
            ChargeClient.roll(ps, f, f * 25);
            ChargeClient.renderArm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), mc.player, arm);
            ps.popPose();
        }
    }

    /** every pry's crowbar, in the world: the hook on the barricade's top edge, the bar down to the hands */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || PRYING.isEmpty() || mc.level == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        float pt = event.getPartialTick();
        for (Map.Entry<Integer, Pry> en : PRYING.entrySet()) {
            Entity e = mc.level.getEntity(en.getKey());
            float t = e == null ? -1 : progress(e, pt);
            if (t < 0) {
                continue;
            }
            Pry pry = en.getValue();
            float[] k = phases(t);
            Vec3 body = new Vec3(Mth.lerp(pt, e.xo, e.getX()), Mth.lerp(pt, e.yo, e.getY()), Mth.lerp(pt, e.zo, e.getZ()));
            Vec3 fwd = new Vec3(pry.facing.getStepX(), 0, pry.facing.getStepZ());
            Vec3 right = new Vec3(-fwd.z, 0, fwd.x);
            Vec3 hookLow = body.add(0, 1.15, 0).add(fwd.scale(0.55)).add(right.scale(0.15));
            Vec3 handLow = body.add(0, 0.95, 0).add(fwd.scale(0.2)).add(right.scale(0.25));
            Vec3 handUp = body.add(0, Math.min(pry.hook.y - body.y - 0.75, 2.15), 0).add(fwd.scale(0.25));
            Vec3 handYank = body.add(0, 0.85, 0).add(fwd.scale(0.05)).add(right.scale(0.1));
            Vec3 pulled = pry.hook.add(0, -0.08, 0).subtract(fwd.scale(0.05));
            Vec3 hook, hand;
            if (t < HOOKED) {                 // up in an arc and over the top edge
                hook = hookLow.lerp(pry.hook, k[0]).add(0, 0.3 * Math.sin(Math.PI * k[0]), 0);
                hand = handLow.lerp(handUp, k[0]);
            } else if (t < BROKE) {           // the yank: the hook holds on the top, the hands come down hard
                hook = pry.hook.lerp(pulled, k[1]);
                hand = handUp.lerp(handYank, k[1]);
            } else {                          // it gave: the bar comes down with the boards and is put away
                hook = pulled.lerp(handYank.add(fwd.scale(0.7)).add(0, 0.25, 0), k[2]);
                hand = handYank.add(0, -0.15 * k[2], 0);
            }
            float size = 1 - Anim.clamp01((t - 0.9f) / 0.1f);
            Vec3 d = hook.subtract(hand);
            if (size <= 0.01f || d.lengthSqr() < 1e-4) {
                continue;
            }
            d = d.normalize();
            Vec3 by = fwd.subtract(d.scale(fwd.dot(d)));      // the hook curls over toward the barricade
            by = by.lengthSqr() < 1e-4 ? new Vec3(0, 1, 0) : by.normalize();
            Vec3 bz = d.scale(-1), bx = by.cross(bz);
            Vec3 grip = hook.subtract(d.scale(HOOK_ALONG)).subtract(by.scale(HOOK_UP));
            ps.pushPose();
            ps.translate(grip.x - cam.x, grip.y - cam.y, grip.z - cam.z);
            ps.mulPose(new Quaternionf().setFromNormalized(new Matrix3f((float) bx.x, (float) bx.y, (float) bx.z,
                    (float) by.x, (float) by.y, (float) by.z, (float) bz.x, (float) bz.y, (float) bz.z)));
            ps.scale(size, size, size);
            BakedModel model = mc.getModelManager().getModel(DeployClient.CROWBAR);
            mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffers.getBuffer(RenderType.solid()), null, model, 1f, 1f, 1f,
                    LevelRenderer.getLightColor(mc.level, BlockPos.containing(hook)), OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.solid());
            ps.popPose();
        }
        buffers.endBatch(RenderType.solid());
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            PRYING.clear();
            LEANED.clear();
        }
    }
}
