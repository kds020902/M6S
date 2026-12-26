package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.GadgetItem;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.Set;

/**
 * The deployable shield's motions. Putting it down (held 0.9 s, GadgetItem): bent over, carried folded forward and down onto
 * its spot, then pulled up there, its base staying on the floor; picking it up (held 1 s, ShieldPickup): bent over it,
 * hands on its grips, and when it is taken it comes up into the hands. The shield itself in all of that is SetClient's
 * (the original mesh, never scaled, its plates sliding: ShieldMesh, ShieldAnim); here are the bend, the server's two messages and the pick-up's arm pose.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ShieldClient {
    /** players bent over a shield or a jammer to take it up (ShieldMessages.Pick; Jammer sends it too) */
    private static final Set<Integer> PICKING = new HashSet<>();

    /** bent over, both arms down to it: when what is being taken up is not known here (out of sight) */
    private static final HumanoidModel.ArmPose PICK = HumanoidModel.ArmPose.create("M6S_SHIELD_PICK", true, (model, entity, arm) -> {
        float c = entity.isCrouching() ? 0.4f : 0f;
        model.rightArm.xRot = -0.75f - c;
        model.leftArm.xRot = -0.75f - c;
        model.rightArm.yRot = -0.25f;
        model.leftArm.yRot = 0.25f;
    });

    private ShieldClient() {
    }

    /** ShieldMessages.Pick: shield 0 is a jammer's (or not known); else the shield's id and free place */
    public static void pick(int entity, boolean on, long shield, com.portvalkyrie.m6s.siege.ShieldGeom.Pose pose) {
        if (on) {
            PICKING.add(entity);
        } else {
            PICKING.remove(entity);
        }
        SetClient.pick(entity, on, shield, pose);
    }

    public static void fold(long id, com.portvalkyrie.m6s.siege.ShieldGeom.Pose pose) {
        SetClient.fold(id, pose);
    }

    /** ShieldMessages.Plan: where the server pinned this player's shield */
    public static void plan(int entity, com.portvalkyrie.m6s.siege.ShieldGeom.Pose pose) {
        SetClient.plan(entity, pose);
    }

    /** 0..1 of a shield being put down by `e`, or -1 */
    public static float deploying(LivingEntity e, float partial) {
        if (!e.isUsingItem() || !(e.getUseItem().getItem() instanceof GadgetItem g) || g.type() != GadgetItem.Type.SHIELD) {
            return -1;
        }
        return Mth.clamp((GadgetItem.SHIELD_HOLD - e.getUseItemRemainingTicks() + partial) / GadgetItem.SHIELD_HOLD, 0, 1);
    }

    /** bend over while putting the shield down */
    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (deploying(event.getEntity(), 0) >= 0) {
            event.getInput().shiftKeyDown = true;
        }
    }

    /** a pick-up's arms: on the thing itself where it is known (SetClient.contact), otherwise just down to it */
    @SubscribeEvent
    public static void onRenderPre(RenderPlayerEvent.Pre event) {
        Player p = event.getEntity();
        if (com.tacz.guns.api.item.IGun.getIGunOrNull(p.getMainHandItem()) != null) {
            return;
        }
        boolean known = SetClient.hands(p, 0) > 0;     // also a unit folding back into the hands, whatever they hold
        if (known || PICKING.contains(p.getId())) {
            HumanoidModel.ArmPose pose = known ? KitClientExtensions.SET : PICK;
            event.getRenderer().getModel().rightArmPose = pose;
            event.getRenderer().getModel().leftArmPose = pose;
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            PICKING.clear();
        }
    }
}
