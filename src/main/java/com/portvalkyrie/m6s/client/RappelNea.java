package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.rappel.RappelSeat;
import dev.tr7zw.notenoughanimations.access.PlayerData;
import dev.tr7zw.notenoughanimations.api.BasicAnimation;
import dev.tr7zw.notenoughanimations.api.NotEnoughAnimationsApi;
import dev.tr7zw.notenoughanimations.versionless.animations.BodyPart;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;

/**
 * Not Enough Animations (loaded only when it is there): an upright rappeller's arms and legs are ours, above every NEA
 * animation (it would put falling arms up on the way down, and so on). The arms get the rappel pose (none while a gun
 * is out: the gun keeps its own); the legs are hidden and drawn by RappelPose, so NEA only has to leave them alone.
 */
final class RappelNea extends BasicAnimation {
    private static final BodyPart[] ALL = {BodyPart.LEFT_ARM, BodyPart.RIGHT_ARM, BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG};
    private static final BodyPart[] LEGS = {BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG};

    static void register() {
        NotEnoughAnimationsApi.registerAnimation(new RappelNea());
        NotEnoughAnimationsApi.refreshEnabledAnimations();
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public boolean isValid(AbstractClientPlayer p, PlayerData data) {
        return RappelPose.upright(p) != null && !(p.getVehicle() instanceof RappelSeat);
    }

    @Override
    public BodyPart[] getBodyParts(AbstractClientPlayer p, PlayerData data) {
        return com.tacz.guns.api.item.IGun.getIGunOrNull(p.getMainHandItem()) == null ? ALL : LEGS;
    }

    @Override
    public int getPriority(AbstractClientPlayer p, PlayerData data) {
        return 50000;
    }

    @Override
    public void apply(AbstractClientPlayer p, PlayerData data, PlayerModel model, BodyPart part, float delta, float swing) {
        if (part == BodyPart.RIGHT_ARM || part == BodyPart.LEFT_ARM) {
            RappelPose.arms(p, model, part == BodyPart.RIGHT_ARM, part == BodyPart.LEFT_ARM);
        }
    }
}
