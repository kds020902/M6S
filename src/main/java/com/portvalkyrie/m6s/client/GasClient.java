package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.GasCloud;
import me.xjqsh.lrtactical.init.ModParticleTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** The gas clouds on this side: the pack's smoke particle tinted yellow, in the cells the gas is in, and its hiss. */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GasClient {
    private static final Set<GasCloud> CLOUDS = Collections.newSetFromMap(new IdentityHashMap<>());

    private GasClient() {
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof GasCloud c) {
            CLOUDS.add(c);
            // the selected set's ToxicSmoke_Lp is one layer of two in the original (the other is not in the set) and
            // very quiet on its own: it plays with the loop that was here, both begun once and stopped with the cloud
            Minecraft.getInstance().getSoundManager().play(new Hiss(c, SoundEvent.createVariableRangeEvent(new ResourceLocation("lrtactical", "entity.grenade.smoke.loop"))));
            Minecraft.getInstance().getSoundManager().play(new Hiss(c, M6S.S17_GAS_LOOP.get()));
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof GasCloud) {
            CLOUDS.remove(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            CLOUDS.clear();
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        // 독가스 연막 렌더링은 SiegeSmokeClient(최신 시즈 볼류메트릭 연막)가 담당함
    }

    /** a loop at the cloud for as long as it lasts: the pack's smoke loop (a placeholder still) and the set's own layer */
    private static final class Hiss extends AbstractTickableSoundInstance {
        private final GasCloud cloud;

        Hiss(GasCloud cloud, SoundEvent sound) {
            super(sound, SoundSource.PLAYERS, RandomSource.create());
            this.cloud = cloud;
            looping = true;
            delay = 0;
            volume = 1f;
            x = cloud.getX();
            y = cloud.getY();
            z = cloud.getZ();
        }

        @Override
        public void tick() {
            if (cloud.isRemoved()) {
                stop();
            }
        }
    }
}
