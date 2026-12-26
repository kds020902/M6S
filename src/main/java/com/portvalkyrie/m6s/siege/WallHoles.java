package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.HoleMessage;
import com.portvalkyrie.m6s.net.M6SNet;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

/**
 * Wall cells of the hostage map broken out (BreakableBlock.onRemove: bullets, a breach charge, the hammer, a blast),
 * kept with each level so a reload mid-round still knows them.
 * <ul>
 *   <li>wood: a wooden wall's holes, which a reinforcement still covers (R6: a soft wall with holes can be reinforced).</li>
 *   <li>all: every broken wall cell, wood or concrete. Such a hole is never a doorway or window: no barricade goes into
 *   it (Deploys.findBarricade). Clients get a copy (HoleMessage) so their prompt agrees.</li>
 * </ul>
 * A cell counts only while it is still open; built up again (a breakable block from the round's rebuild, steel), it is
 * dropped. Anything else in it for a while (a deployable shield) only hides it until it goes.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WallHoles {
    private static final String NAME = M6S.MODID + "_wall_holes";
    /** changed cells, per level, to send at the end of the tick (a charge makes many at once) */
    private static final Map<ResourceKey<Level>, LongOpenHashSet> PENDING = new HashMap<>();
    /** the client's copy: its own level's broken wall cells (client thread only) */
    private static final LongOpenHashSet CLIENT = new LongOpenHashSet();

    private static final LongOpenHashSet CLIENT_WOOD = new LongOpenHashSet();

    private WallHoles() {
    }

    static final class Data extends SavedData {
        final LongOpenHashSet wood = new LongOpenHashSet();
        final LongOpenHashSet all = new LongOpenHashSet();

        static Data load(CompoundTag tag) {
            Data d = new Data();
            for (long l : tag.getLongArray("wood")) {
                d.wood.add(l);
            }
            for (long l : tag.getLongArray("all")) {
                d.all.add(l);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("wood", wood.toLongArray());
            tag.putLongArray("all", all.toLongArray());
            return tag;
        }
    }

    private static Data data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Data::load, Data::new, NAME);
    }

    /** a breakable wall cell (not a floor, not a barricade) went to air */
    static void broken(Level level, BlockPos pos, boolean wood) {
        if (!(level instanceof ServerLevel sl)) {
            return;
        }
        Data d = data(sl);
        long key = pos.asLong();
        boolean added = d.all.add(key);
        added |= wood ? d.wood.add(key) : d.wood.remove(key);
        if (added) {
            d.setDirty();
            PENDING.computeIfAbsent(sl.dimension(), k -> new LongOpenHashSet()).add(key);
        }
    }

    /** a breakable block placed (the round's rebuild): no hole there any more */
    public static void filled(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel sl)) {
            return;
        }
        Data d = data(sl);
        long key = pos.asLong();
        if (d.all.remove(key) | d.wood.remove(key)) {
            d.setDirty();
            PENDING.computeIfAbsent(sl.dimension(), k -> new LongOpenHashSet()).add(key);
        }
    }

    /** a hole broken in a wooden wall, still open */
    static boolean woodHole(Level level, BlockPos pos) {
        if (level.isClientSide) {
            return CLIENT_WOOD.contains(pos.asLong()) && level.getBlockState(pos).isAir();
        }
        if (!(level instanceof ServerLevel sl)) {
            return false;
        }
        Data d = data(sl);
        if (!d.wood.contains(pos.asLong())) {
            return false;
        }
        BlockState s = level.getBlockState(pos);
        if (rebuilt(s)) {     // built up again since (the round's rebuild, steel)
            filled(level, pos);
            return false;
        }
        return s.isAir();     // something else in it for now (a shield): not open, but still a hole once it goes
    }

    /**
     * the wall built up again in this cell: a breakable block (the round's rebuild) or steel. Only that drops a
     * hole; anything else sitting in it for a while (a deployable shield, a drone) leaves it a hole.
     */
    private static boolean rebuilt(BlockState s) {
        return s.getBlock() instanceof BreakableBlock || s.getBlock() instanceof ReinforcedWallBlock
                || com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s);
    }

    /**
     * A broken wall cell, wood or concrete, still open: a hole, not one of the map's doorways or windows. Either side
     * (the client asks its copy, for its prompt).
     */
    public static boolean brokenWall(Level level, BlockPos pos) {
        long key = pos.asLong();
        BlockState s = level.getBlockState(pos);
        if (level.isClientSide) {
            if (!CLIENT.contains(key)) {
                return false;
            }
            if (rebuilt(s)) {
                return false;
            }
            return Deploys.open(s);
        }
        if (!(level instanceof ServerLevel sl)) {
            return false;
        }
        Data d = data(sl);
        if (!d.all.contains(key)) {
            return false;
        }
        if (rebuilt(s)) {
            filled(level, pos);
            return false;
        }
        return Deploys.open(s);    // a shield in it for now: not open, but kept
    }

    /** the client's copy from the server (HoleMessage) */
    public static void clientUpdate(boolean reset, long[] cells, long[] wood, long[] removed) {
        if (reset) {
            CLIENT.clear();
            CLIENT_WOOD.clear();
        }
        for (long key : removed) {
            CLIENT.remove(key);
            CLIENT_WOOD.remove(key);
        }
        for (long key : cells) {
            CLIENT.add(key);
            CLIENT_WOOD.remove(key);
        }
        for (long key : wood) {
            CLIENT_WOOD.add(key);
        }
    }

    static HoleMessage changes(Data d, LongOpenHashSet dirty) {
        LongArrayList cells = new LongArrayList(), wood = new LongArrayList(), removed = new LongArrayList();
        for (long key : dirty) {
            if (!d.all.contains(key)) {
                removed.add(key);
            } else {
                cells.add(key);
                if (d.wood.contains(key)) wood.add(key);
            }
        }
        return new HoleMessage(false, cells.toLongArray(), wood.toLongArray(), removed.toLongArray());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty()) return;
        PENDING.forEach((dim, dirty) -> {
            ServerLevel level = event.getServer().getLevel(dim);
            if (level != null) {
                M6SNet.CHANNEL.send(PacketDistributor.DIMENSION.with(() -> dim), changes(data(level), dirty));
            }
        });
        PENDING.clear();
    }

    private static void sendAll(ServerPlayer p) {
        Data d = data(p.serverLevel());
        M6SNet.sendTo(p, new HoleMessage(true, d.all.toLongArray(), d.wood.toLongArray(), new long[0]));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            sendAll(p);
        }
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            sendAll(p);
        }
    }

    /** respawned (maybe in another dimension, which fires no change-dimension event): its level's copy again */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            sendAll(p);
        }
    }
}
