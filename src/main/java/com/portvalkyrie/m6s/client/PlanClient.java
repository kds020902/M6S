package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.SiegeMode;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The planning phase on the client (2026-11-26; match/SiegeMode.planning, by the round HUD's word): the player stands
 * where the round put them. Their movement input is held at zero, as a drone's driver's is (DroneClient); the look,
 * the chat menus, the shop and the gun's refit screen are theirs as ever. The datapack brings back anyone who gets
 * away all the same (hs/plan_tick).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class PlanClient {
    private PlanClient() {
    }

    @SubscribeEvent
    public static void onMovement(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && event.getEntity() == mc.player && SiegeMode.planning(mc.player)) {
            event.getInput().forwardImpulse = 0;
            event.getInput().leftImpulse = 0;
            event.getInput().up = false;
            event.getInput().down = false;
            event.getInput().left = false;
            event.getInput().right = false;
            event.getInput().jumping = false;
            event.getInput().shiftKeyDown = false;
        }
    }
}
