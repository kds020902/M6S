package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.VaultMessage;
import com.portvalkyrie.m6s.rappel.RappelSeat;
import com.portvalkyrie.m6s.siege.Vault;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * R6's vault on this side (siege/Vault), in the Siege mode only (where Space never jumps: plainJumpOff): Space up close at a window, a broken-through
 * barricade, the deployable shield or another obstacle up to a block and a half asks the server instead of jumping; while it runs, the hands go onto the frame and stay there as the body goes over them, in
 * first person (the bare arms, the held item put away) and third (both arms forward and down, then back past the
 * hips). The lean back and the legs out in front are the seat's (RappelClient, the riding pose).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class VaultClient {
    private static boolean lastJump;
    /** ticks the jump stays off after asking, while the server starts it */
    private static int pending;
    /** Space went down where the rope can hook on too: let go before RappelClient.HOOK_HOLD it is a vault, held on it is the rope's */
    private static boolean tap;
    private static int tapHeld;

    private VaultClient() {
    }

    /** the vault this entity is in, or null */
    static RappelSeat vaulting(Entity e) {
        return e != null && e.getVehicle() instanceof RappelSeat s && s.kind() == RappelSeat.VAULT ? s : null;
    }

    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || mc.level == null) {
            return;
        }
        LocalPlayer p = mc.player;
        Input in = event.getInput();
        boolean press = in.jumping && !lastJump, release = !in.jumping && lastJump;
        lastJump = in.jumping;
        if (vaulting(p) != null) {          // on the way over: no jump, and sneaking doesn't get off
            in.jumping = false;
            in.shiftKeyDown = false;
            pending = 0;
            return;
        }
        if (pending > 0) {
            pending--;
            in.jumping = false;
            return;
        }
        // only in the Siege mode (match/SiegeMode; Vault.find asks it too): outside it Space is the jump, untouched
        boolean siege = com.portvalkyrie.m6s.match.SiegeMode.on(p);
        boolean free = siege && DeployClient.kind(p) == null && !p.isUsingItem() && !DroneClient.away() && !CctvClient.active();
        if (press && free && RappelClient.hookable()) {      // both are here: the length of the press decides
            tap = true;
            tapHeld = 0;
        }
        if (tap && in.jumping && ++tapHeld >= RappelClient.HOOK_HOLD) {
            tap = false;                                     // held on: the rope's (RappelClient hooks on)
        }
        if (release && tap) {                                // a tap: over the sill, if there is one to go over
            tap = false;
            if (free && Vault.find(mc.level, p) != null) {
                M6SNet.sendToServer(new VaultMessage());
                in.shiftKeyDown = false;
                pending = 6;
                if (p.isCrouching()) {
                    SiegeKeys.uncrouch();
                }
                return;
            }
        }
        if (press && siege && DeployClient.kind(p) == null && !p.isUsingItem() && !DroneClient.away()
                && !CctvClient.active() && !RappelClient.hookable() && Vault.find(mc.level, p) != null) {
            M6SNet.sendToServer(new VaultMessage());
            in.jumping = false;
            in.shiftKeyDown = false;
            pending = 6;
            if (p.isCrouching()) {
                SiegeKeys.uncrouch();          // R6: up out of the crouch and over; the toggled crouch is off after the landing
            }
            return;
        }
        // the Siege keys (2026-11-18): Space is the vault and the rope (RappelClient: held at a hook spot it hooks on; on
        // the rope it goes in through a window or lets go), never a plain jump. Kept: swimming up, a ladder, flying, the
        // rope's own reading of it (on the rope RappelClient takes the key first), and a drone's jump (its own input).
        if (siege && in.jumping && plainJumpOff(p)) {
            in.jumping = false;
        }
    }

    /** an operator in the mode on their feet: Space jumps nothing */
    private static boolean plainJumpOff(LocalPlayer p) {
        return !p.getAbilities().instabuild && !p.getAbilities().flying && !p.isSpectator() && !p.isInWater() && !p.isInLava()
                && !p.onClimbable() && com.portvalkyrie.m6s.rappel.Rappel.of(p) == null && !DroneClient.away();
    }

    /** the Siege mode went on or off: nothing of an asked vault is waited for */
    static void reset() {
        pending = 0;
        lastJump = false;
        tap = false;
        tapHeld = 0;
    }

    /** how far along: onto the frame by VAULT_HANDS, the body past the hands by VAULT_OVER + 1, the arms down after */
    private static float[] phases(RappelSeat s, float partial) {
        float k = s.tickCount + partial;
        float reach = Anim.easeOut(Anim.clamp01(k / RappelSeat.VAULT_HANDS));
        float past = Anim.easeInOut(Anim.clamp01((k - RappelSeat.VAULT_HANDS) / (RappelSeat.VAULT_OVER + 1 - RappelSeat.VAULT_HANDS)));
        float down = Anim.clamp01((k - RappelSeat.VAULT_OVER - 1) / 3f);
        return new float[]{reach, past, down};
    }

    /** third person: both arms forward and down onto the frame, swung back past the hips as the body goes over */
    private static final HumanoidModel.ArmPose HANDS = HumanoidModel.ArmPose.create("M6S_VAULT", true, (model, entity, arm) -> {
        RappelSeat s = vaulting(entity);
        if (s == null) {
            return;
        }
        float[] k = phases(s, Minecraft.getInstance().getFrameTime());
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        ModelPart a = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        a.xRot = Mth.lerp(k[2], -1.1f * k[0] + 1.5f * k[1], 0);
        a.yRot = 0;
        a.zRot = f * 0.28f * (1 - k[2]);
    });

    @SubscribeEvent
    public static void onRenderPre(RenderPlayerEvent.Pre event) {
        if (vaulting(event.getEntity()) != null) {
            event.getRenderer().getModel().rightArmPose = HANDS;
            event.getRenderer().getModel().leftArmPose = HANDS;
        }
    }

    /** first person: the bare hands up onto the frame, pressed down and back out of sight as the body goes over */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        RappelSeat s = vaulting(mc.player);
        if (s == null) {
            return;
        }
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;   // both arms are drawn with the main hand
        }
        float[] k = phases(s, event.getPartialTick());
        for (HumanoidArm arm : HumanoidArm.values()) {
            float f = arm == HumanoidArm.RIGHT ? 1 : -1;
            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            ChargeClient.armTransform(ps, arm, -0.12f, -0.38f + 0.2f * k[0] - 0.42f * k[1] - 0.4f * k[2], -0.14f * k[0] + 0.3f * k[1]);
            ChargeClient.roll(ps, f, f * -75);    // palms down on the frame
            ChargeClient.renderArm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), mc.player, arm);
            ps.popPose();
        }
    }
}
