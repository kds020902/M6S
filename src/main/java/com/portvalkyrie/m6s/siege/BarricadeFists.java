package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.WeakBarricadeMessage;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 바리케이드가 근접에 맞은 횟수. 두 번이면 넘기 가능, 세 번이면 전체 파괴 (Breakables.meleeBarricade).
 * 칸마다 같은 값을 저장하고, 두 번 맞은 칸은 클라이언트에도 보냄 (넘기 안내와 입력용)
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BarricadeFists {
    public static final int WEAK = 2, BREAK = 3;
    private static final Map<ResourceKey<Level>, Long2IntOpenHashMap> HITS = new HashMap<>();
    private static final Set<ResourceKey<Level>> DIRTY = new HashSet<>();
    private static final LongOpenHashSet CLIENT = new LongOpenHashSet();

    private BarricadeFists() {
    }

    /** 한 번 더 맞음. 지금까지 맞은 횟수 반환 */
    static int hit(ServerLevel level, List<BlockPos> unit) {
        Long2IntOpenHashMap hits = HITS.computeIfAbsent(level.dimension(), k -> new Long2IntOpenHashMap());
        int n = 1 + unit.stream().mapToInt(c -> hits.get(c.asLong())).max().orElse(0);
        unit.forEach(c -> hits.put(c.asLong(), n));
        if (n >= WEAK) {
            DIRTY.add(level.dimension());
        }
        return n;
    }

    /** 근접 두 번을 맞았는지 확인 (서버·클라이언트 공용) */
    static boolean weak(BlockGetter level, List<BlockPos> unit) {
        if (!(level instanceof Level l)) {
            return false;
        }
        if (l.isClientSide) {
            return unit.stream().anyMatch(c -> CLIENT.contains(c.asLong()));
        }
        Long2IntOpenHashMap hits = HITS.get(l.dimension());
        return hits != null && unit.stream().anyMatch(c -> hits.get(c.asLong()) >= WEAK);
    }

    /** 새로 세우거나 없어진 칸의 횟수를 지움 */
    static void forget(Level level, BlockPos pos) {
        Long2IntOpenHashMap hits = level.isClientSide ? null : HITS.get(level.dimension());
        if (hits != null && hits.remove(pos.asLong()) >= WEAK) {
            DIRTY.add(level.dimension());
        }
    }

    static void clearAll() {
        HITS.clear();
        DIRTY.clear();
    }

    public static void client(long[] cells) {
        CLIENT.clear();
        for (long c : cells) {
            CLIENT.add(c);
        }
    }

    private static WeakBarricadeMessage message(ResourceKey<Level> dim) {
        Long2IntOpenHashMap hits = HITS.get(dim);
        return new WeakBarricadeMessage(hits == null ? new long[0]
                : hits.long2IntEntrySet().stream().filter(e -> e.getIntValue() >= WEAK).mapToLong(e -> e.getLongKey()).toArray());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || DIRTY.isEmpty()) {
            return;
        }
        DIRTY.forEach(dim -> M6SNet.CHANNEL.send(PacketDistributor.DIMENSION.with(() -> dim), message(dim)));
        DIRTY.clear();
    }

    private static void send(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            M6SNet.sendTo(p, message(p.level().dimension()));
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        send(event);
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        send(event);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        send(event);
    }
}
