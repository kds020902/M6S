package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunShootEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 방패 장착 중에는 지향사격을 막고 조준 사격(ADS)만 허용함.
 * FieldKit.java와 충돌을 피하기 위해 별도 구독자로 분리함.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID)
public final class ShieldAdsOnly {
    private ShieldAdsOnly() {
    }

    private static boolean hasShield(Player p) {
        ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
        return main.is(Siege.FLARE.get()) || main.is(Siege.TOWER.get())
                || off.is(Siege.FLARE.get()) || off.is(Siege.TOWER.get());
    }

    @SubscribeEvent
    public static void onShoot(GunShootEvent event) {
        if (!(event.getShooter() instanceof Player p) || !hasShield(p)) {
            return;
        }
        try {
            IGunOperator op = IGunOperator.fromLivingEntity(p);
            if (!op.getSynIsAiming()) {
                event.setCanceled(true);
            }
        } catch (RuntimeException | LinkageError e) {
            event.setCanceled(true);
        }
    }
}
