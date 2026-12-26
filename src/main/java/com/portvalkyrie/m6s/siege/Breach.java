package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * On foot, a barricade with enough of its boards gone (Breakables.vaultable) gives way to a body: sprint into it, or
 * jump at it, and what is left breaks with its break sound and you carry on through, in doorways and windows alike.
 * A barricade that still holds stops you as before. (On the rope, the window entry does this: Rappel.)
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Breach {
    private static final Map<UUID, Vec3> LAST = new HashMap<>();

    private Breach() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        Vec3 pos = p.position();
        Vec3 last = LAST.put(p.getUUID(), pos);
        if (last == null || !p.isAlive() || p.isSpectator() || p.isPassenger() || Rappel.of(p) != null) {
            return;
        }
        Vec3 v = pos.subtract(last);
        double speed = v.horizontalDistance();
        boolean run = p.isSprinting() && speed > 0.12;
        boolean vault = !p.onGround() && speed > 0.1;
        if (!run && !vault) {
            return;
        }
        Vec3 dir = new Vec3(v.x, 0, v.z).normalize();
        ServerLevel level = p.serverLevel();
        for (double d : new double[]{0.45, 0.85}) {
            for (double up : new double[]{0.3, 1.0, 1.6}) {
                BlockPos c = BlockPos.containing(pos.add(dir.scale(d)).add(0, up, 0));
                BlockState s = level.getBlockState(c);
                if (BarricadeBlock.standing(s) && Breakables.vaultable(level, c)) {
                    Breakables.destroy(level, c);      // what is left of it, with its break sound (the straps stay)
                    p.setDeltaMovement(dir.scale(0.4).add(0, c.getY() > pos.y + 0.4 ? 0.32 : 0.05, 0));
                    p.hurtMarked = true;
                    return;
                }
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST.remove(event.getEntity().getUUID());
    }
}
