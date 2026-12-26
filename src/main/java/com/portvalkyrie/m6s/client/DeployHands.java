package com.portvalkyrie.m6s.client;

import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.BarbedWireItem;
import com.portvalkyrie.m6s.siege.GadgetItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = M6S.MODID, value = Dist.CLIENT)
public final class DeployHands {
    static final ResourceLocation LEFT = new ResourceLocation(M6S.MODID, "item/wire_left");
    static final ResourceLocation RIGHT = new ResourceLocation(M6S.MODID, "item/wire_right");

    private static float ease(float t, float a, float b) {
        float x = Mth.clamp((t - a) / (b - a), 0, 1);
        return x * x * (3 - 2 * x);
    }

    @SubscribeEvent
    public static void draw(RenderHandEvent e) {
        var p = Minecraft.getInstance().player;
        if (p == null || p.isSpectator() || p.isInvisible()) return;
        float pt = e.getPartialTick();
        var item = p.getUseItem().getItem();
        boolean mine = item instanceof GadgetItem g && g.type() == GadgetItem.Type.MINE;
        float pickup = HoldGauge.wirePickup(pt);
        if (!mine && !(item instanceof BarbedWireItem) && pickup < 0) return;
        if (mine) {
            if (e.getHand() != p.getUsedItemHand()) {
                e.setCanceled(true);
                return;
            }
            float t = (p.getTicksUsingItem() + pt) / ((GadgetItem)item).holdTicks();
            float press = ease(t, 0, .21f) - ease(t, .89f, 1);
            float fold = ease(t, .67f, .89f);
            HumanoidArm support = p.getUsedItemHand() == InteractionHand.MAIN_HAND ? p.getMainArm().getOpposite() : p.getMainArm();
            arm(e, support, -.23f - .16f * fold, -.42f + .63f * press, -.19f * press, 18 + 38 * fold);
            return;
        }
        e.setCanceled(true);
        if (e.getHand() != InteractionHand.MAIN_HAND) return;
        float t = pickup >= 0 ? 1 - pickup : (p.getTicksUsingItem() + pt) / BarbedWireItem.HOLD;
        float lift = ease(t, 0, .25f) - ease(t, .63f, 1);
        float split = ease(t, .65f, .98f);
        float tug = ease(t, .36f, .56f) - ease(t, .56f, .72f);
        for (HumanoidArm side : HumanoidArm.values()) {
            float pull = side == p.getMainArm() ? tug : 0;
            arm(e, side, -.29f + .19f * split - .09f * pull, -.4f + .51f * lift + .06f * pull,
                    -.16f * split, 25 + 32 * pull - 20 * split);
            reel(e, side == HumanoidArm.RIGHT ? 1 : -1, lift, split, tug);
        }
    }

    private static void arm(RenderHandEvent e, HumanoidArm side, float x, float y, float z, float roll) {
        var mc = Minecraft.getInstance();
        var ps = e.getPoseStack();
        ps.pushPose();
        ChargeClient.armTransform(ps, side, x, y, z);
        ChargeClient.roll(ps, side == HumanoidArm.RIGHT ? 1 : -1, roll);
        ChargeClient.renderArm(mc, ps, e.getMultiBufferSource(), e.getPackedLight(), mc.player, side);
        ps.popPose();
    }

    private static void reel(RenderHandEvent e, int side, float lift, float split, float tug) {
        var mc = Minecraft.getInstance();
        var ps = e.getPoseStack();
        ps.pushPose();
        ps.translate(side * .17f * split, -.77f + .51f * lift, -.71f - .23f * split);
        ps.mulPose(Axis.ZP.rotationDegrees(-7 + 12 * tug + side * 18 * split));
        ps.mulPose(Axis.YP.rotationDegrees(90));
        ps.mulPose(Axis.ZP.rotationDegrees(24 * tug + 78 * split));
        ps.scale(.61f, .61f, .61f);
        ps.translate(-.5, -.5, -.5);
        var type = RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS);
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), e.getMultiBufferSource().getBuffer(type), null,
                mc.getModelManager().getModel(side == 1 ? RIGHT : LEFT), 1, 1, 1, e.getPackedLight(),
                OverlayTexture.NO_OVERLAY, ModelData.EMPTY, type);
        ps.popPose();
    }
}
