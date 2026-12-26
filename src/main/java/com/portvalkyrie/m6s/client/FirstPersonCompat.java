package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Proxy;

/**
 * First Person Model (dev.tr7zw.firstperson), when installed, draws the player's own body in first person, arms and
 * all, in place of vanilla's hands. While something of ours draws its own bare hands (DeployClient, PryClient,
 * ChargeClient's charge on the wall and its detonator, VaultClient: every RenderHandEvent handler that draws arms is
 * named in ownHands) that would be a second pair (the user: "내 손도 같이 나옴"): for that long the mod is told to stand down, through its
 * ActivationHandler, by reflection so nothing here needs the mod.
 */
public final class FirstPersonCompat {
    private FirstPersonCompat() {
    }

    /** our own first-person hands are up right now */
    private static boolean ownHands() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return false;
        }
        if (DeployClient.drawsHands(p) || PryClient.progress(p, 0) >= 0 || VaultClient.vaulting(p) != null || DroneClient.throwing(0) >= 0
                || SetClient.drawsHands(p) || SledgeClient.drawsHands(p)) {   // a unit set down or taken up; the hammer's two hands
            return true;       // a deploy's hands, the crowbar's, the vault's, the drone's throw
        }
        ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
        if (main.is(Siege.FLARE.get()) || main.is(Siege.TOWER.get())
                || off.is(Siege.FLARE.get()) || off.is(Siege.TOWER.get())) {
            return true;       // 1인칭 방패 시야 렌더러(ShieldFirstPersonClient)가 전담
        }
        return ChargeClient.placing(p, main) || ChargeClient.placing(p, off)   // both hands on a charge
                || ChargeClient.detonator(p, main);                                          // the detonator's fist
    }

    public static void register() {
        try {
            Class<?> handler = Class.forName("dev.tr7zw.firstperson.api.ActivationHandler");
            Object ours = Proxy.newProxyInstance(handler.getClassLoader(), new Class<?>[]{handler}, (self, method, args) -> switch (method.getName()) {
                case "preventFirstperson" -> ownHands();
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == args[0];
                default -> "M6S hands";
            });
            Class.forName("dev.tr7zw.firstperson.api.FirstPersonAPI").getMethod("registerPlayerHandler", Object.class).invoke(null, ours);
        } catch (ReflectiveOperationException | LinkageError e) {
            // the mod is not there: vanilla's hands are ours to replace already
        }
    }
}
