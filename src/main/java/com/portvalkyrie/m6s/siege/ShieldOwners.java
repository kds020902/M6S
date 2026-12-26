package com.portvalkyrie.m6s.siege;

import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The standing deployable shields of a level, saved with it (2026-11-16, free placement; the name "m6s_shields" is the
 * old owners' file, read on): one record per shield, by its id: who set it down, where it stands (ShieldGeom.Pose:
 * x, y, z, yaw) and every cell it reaches into. The cells' block entities carry what each cell needs (its share's
 * shape, the anchor that draws it); this is the authority for owning, taking up and removing whole shields.
 * <ul>
 *   <li>{@link #place}: every cell made (or joined, when another shield's cell is shared) and the record written.</li>
 *   <li>{@link #remove}: every cell given up (a cell that held only this shield becomes air), the record gone. One
 *   server call, so two players taking the same shield up at once: the first takes it, the second finds nothing.</li>
 *   <li>A cell overwritten by anything else (the round's rebuild filling the house, a creative hand, an explosion of
 *   another mod): DeployShieldBlock.onRemove calls {@link #cellGone} and the whole shield goes, nothing left floating.</li>
 *   <li>{@link #roundStart}: records whose cells are all gone (rebuilt over) are dropped.</li>
 *   <li>Migration of the old two-cell shields (LOWER/UPPER, cell centre, eight ways, owner by the lower cell): the
 *   old owners list is read into {@link #legacy}; an old lower cell found loaded (its block entity's onLoad, a chunk
 *   loaded with one in it) is queued and, on the next server tick, made the same shield as a free one: its old cell's
 *   floor middle, its old turn (FACING, DIAGONAL), its old owner. Where the free cells cannot all be had (a wall within
 *   the old 1.75 px overhang) the shield still stands, with that sliver of its shape left out.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class ShieldOwners extends SavedData {
    private static final String NAME = "m6s_shields";

    /** one standing shield (owner null: nobody is known to have set it down, a map's own or an old one without a record) */
    public record Placed(long id, @Nullable UUID owner, ShieldGeom.Pose pose, List<BlockPos> cells) {
    }

    private final Map<Long, Placed> placed = new LinkedHashMap<>();
    /** the shields whose viewing glass is broken (2026-11-17, check 10: ShieldGlass), by id; saved as "Cracked" */
    private final java.util.Set<Long> cracked = new java.util.HashSet<>();
    /** the old shields' owners by their lower cell, until each is migrated */
    private final Map<Long, UUID> legacy = new HashMap<>();
    private long next = 1;
    /** our own block changes: DeployShieldBlock.onRemove must not take them for a cell gone */
    private static int busy;
    /** old lower cells found loaded, to migrate on the next tick */
    private static final Map<ResourceKey<Level>, ArrayDeque<BlockPos>> QUEUE = new HashMap<>();

    public static ShieldOwners of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(ShieldOwners::load, ShieldOwners::new, NAME);
    }

    private static ShieldOwners load(CompoundTag tag) {
        ShieldOwners s = new ShieldOwners();
        for (Tag t : tag.getList("Shields", Tag.TAG_COMPOUND)) {       // the old file: owners by lower cell
            CompoundTag c = (CompoundTag) t;
            s.legacy.put(c.getLong("Pos"), c.getUUID("Owner"));
        }
        for (Tag t : tag.getList("Placed", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            List<BlockPos> cells = new ArrayList<>();
            for (long l : c.getLongArray("Cells")) {
                cells.add(BlockPos.of(l));
            }
            Placed p = new Placed(c.getLong("Id"), c.hasUUID("Owner") ? c.getUUID("Owner") : null,
                    new ShieldGeom.Pose(c.getDouble("X"), c.getDouble("Y"), c.getDouble("Z"), c.getFloat("Yaw")), cells);
            s.placed.put(p.id, p);
        }
        for (long id : tag.getLongArray("Cracked")) {
            if (s.placed.containsKey(id)) {
                s.cracked.add(id);
            }
        }
        s.next = Math.max(tag.getLong("Next"), s.placed.keySet().stream().mapToLong(Long::longValue).max().orElse(0) + 1);
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("Version", 2);
        tag.putLong("Next", next);
        ListTag old = new ListTag();
        legacy.forEach((pos, owner) -> {
            CompoundTag c = new CompoundTag();
            c.putLong("Pos", pos);
            c.putUUID("Owner", owner);
            old.add(c);
        });
        tag.put("Shields", old);
        ListTag list = new ListTag();
        for (Placed p : placed.values()) {
            CompoundTag c = new CompoundTag();
            c.putLong("Id", p.id);
            if (p.owner != null) {
                c.putUUID("Owner", p.owner);
            }
            c.putDouble("X", p.pose.x());
            c.putDouble("Y", p.pose.y());
            c.putDouble("Z", p.pose.z());
            c.putFloat("Yaw", p.pose.yaw());
            c.put("Cells", new LongArrayTag(p.cells.stream().mapToLong(BlockPos::asLong).toArray()));
            list.add(c);
        }
        tag.put("Placed", list);
        tag.put("Cracked", new LongArrayTag(cracked.stream().mapToLong(Long::longValue).toArray()));
        return tag;
    }

    @Nullable
    public Placed get(long id) {
        return placed.get(id);
    }

    @Nullable
    public UUID owner(long id) {
        Placed p = placed.get(id);
        return p == null ? null : p.owner;
    }

    public boolean cracked(long id) {
        return cracked.contains(id);
    }

    /**
     * The shield's viewing glass breaks (ShieldGlass): once, saved, and every cell of it told (each cell's block entity,
     * sent to the clients: ShieldBlockRenderer draws the cracked glass from then on). The shape is not touched: the glass
     * stops bullets as before, the frame stays. False: no such shield, or its glass is broken already.
     */
    public static boolean crack(ServerLevel level, long id) {
        ShieldOwners data = of(level);
        Placed p = data.placed.get(id);
        if (p == null || !data.cracked.add(id)) {
            return false;
        }
        data.setDirty();
        for (BlockPos c : p.cells) {
            if (level.getBlockEntity(c) instanceof DeployShieldBlockEntity be) {
                be.setCracked(id, true);
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- lookups by cell (both sides read the cells)

    /** the shields reaching into this cell (their entries), empty: none or an old one not migrated yet */
    public static List<DeployShieldBlockEntity.Entry> at(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof DeployShieldBlockEntity be ? be.entries() : List.of();
    }

    /**
     * The shield of this cell that a look from `from` to `to` meets first (the cell's shares clipped one by one), else
     * the cell's first; null: no free shield there.
     */
    @Nullable
    public static DeployShieldBlockEntity.Entry hit(net.minecraft.world.level.BlockGetter level, BlockPos pos, Vec3 from, Vec3 to) {
        List<DeployShieldBlockEntity.Entry> all = at(level, pos);
        DeployShieldBlockEntity.Entry best = null;
        double near = Double.MAX_VALUE;
        for (DeployShieldBlockEntity.Entry e : all) {
            var h = ShieldGeom.cellShape(e.pose(), pos, e.down()).clip(from, to, pos);
            if (h != null && h.getLocation().distanceToSqr(from) < near) {
                near = h.getLocation().distanceToSqr(from);
                best = e;
            }
        }
        return best != null ? best : all.isEmpty() ? null : all.get(0);
    }

    // ---------------------------------------------------------------- placing and removing

    /**
     * A shield stands at `pose` from now (the caller has checked it: ShieldGeom.check). force: a migration, which
     * leaves out a share it cannot hold instead of refusing. Returns its id, or 0 when nothing could be made.
     */
    public static long place(ServerLevel level, ShieldGeom.Pose pose, @Nullable UUID owner, boolean force) {
        Map<BlockPos, net.minecraft.world.phys.shapes.VoxelShape> pieces = ShieldGeom.pieces(pose);
        Map<BlockPos, Boolean> holders = ShieldGeom.holders(level, pose, pieces, force);
        if (holders == null || holders.isEmpty()) {
            return 0;
        }
        ShieldOwners data = of(level);
        long id = data.next++;
        BlockPos anchor = BlockPos.containing(pose.x(), pose.y() + 0.3, pose.z());
        if (!holders.containsKey(anchor)) {
            anchor = holders.keySet().iterator().next();
        }
        List<BlockPos> cells = new ArrayList<>();
        busy++;
        try {
            for (Map.Entry<BlockPos, Boolean> h : holders.entrySet()) {
                BlockPos c = h.getKey();
                BlockState s = level.getBlockState(c);
                if (!(s.getBlock() instanceof DeployShieldBlock)) {
                    level.setBlock(c, Siege.SHIELD.get().defaultBlockState(), 3);
                }
                if (level.getBlockEntity(c) instanceof DeployShieldBlockEntity be) {
                    be.add(new DeployShieldBlockEntity.Entry(id, pose, c.equals(anchor), h.getValue()));
                    cells.add(c.immutable());
                }
            }
        } finally {
            busy--;
        }
        data.placed.put(id, new Placed(id, owner, pose, cells));
        data.setDirty();
        return id;
    }

    /** the shield gives up every cell (a cell that held only it becomes air) and its record goes; false: there was none */
    public static boolean remove(ServerLevel level, long id) {
        ShieldOwners data = of(level);
        Placed p = data.placed.remove(id);
        data.cracked.remove(id);
        if (p == null) {
            return false;
        }
        data.setDirty();
        busy++;
        try {
            for (BlockPos c : p.cells) {
                if (level.getBlockEntity(c) instanceof DeployShieldBlockEntity be && be.remove(id)) {
                    level.setBlock(c, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        } finally {
            busy--;
        }
        return true;
    }

    /** DeployShieldBlock.onRemove: a cell of these shields was overwritten by something else; each of them goes whole */
    static void cellGone(ServerLevel level, BlockPos pos, List<DeployShieldBlockEntity.Entry> entries) {
        if (busy > 0) {
            return;
        }
        for (DeployShieldBlockEntity.Entry e : List.copyOf(entries)) {
            remove(level, e.id());
        }
    }

    static boolean busy() {
        return busy > 0;
    }

    /** a round begins: records whose cells were all rebuilt over are dropped (a standing one stays as it is) */
    public static void roundStart(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            ShieldOwners data = level.getDataStorage().get(ShieldOwners::load, NAME);
            if (data == null) {
                continue;
            }
            if (data.placed.values().removeIf(p -> p.cells.stream().allMatch(c -> level.isLoaded(c)
                    && !(level.getBlockEntity(c) instanceof DeployShieldBlockEntity be && be.entry(p.id) != null)))) {
                data.setDirty();
            }
        }
    }

    // ---------------------------------------------------------------- the old shields

    /** an old lower cell is loaded: migrate it on the next tick */
    static void queueMigration(ServerLevel level, BlockPos pos) {
        QUEUE.computeIfAbsent(level.dimension(), k -> new ArrayDeque<>()).add(pos.immutable());
    }

    /** a chunk comes in: old shields in it without a block entity yet (saved before it had one) are found too */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection sec = sections[i];
            if (sec == null || sec.hasOnlyAir() || !sec.maybeHas(s -> s.getBlock() instanceof DeployShieldBlock)) {
                continue;
            }
            int baseY = chunk.getMinBuildHeight() + i * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState s = sec.getBlockState(x, y, z);
                        if (s.getBlock() instanceof DeployShieldBlock && s.getValue(DeployShieldBlock.HALF) == DoubleBlockHalf.LOWER) {
                            queueMigration(level, new BlockPos(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z));
                        }
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || QUEUE.isEmpty()) {
            return;
        }
        for (ServerLevel level : event.getServer().getAllLevels()) {
            ArrayDeque<BlockPos> q = QUEUE.get(level.dimension());
            for (int n = 0; q != null && !q.isEmpty() && n < 32; n++) {
                BlockPos pos = q.poll();
                if (level.isLoaded(pos)) {
                    migrate(level, pos);
                }
            }
        }
        QUEUE.values().removeIf(ArrayDeque::isEmpty);
    }

    /** an old two-cell shield (lower cell `pos`) becomes the same shield, free: its cell's floor middle, its old turn and owner */
    static void migrate(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof DeployShieldBlock) || s.getValue(DeployShieldBlock.HALF) != DoubleBlockHalf.LOWER) {
            return;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof DeployShieldBlockEntity d && !d.legacy()) {
            return;                                                   // a free shield's cell already
        }
        ShieldOwners data = of(level);
        UUID owner = data.legacy.remove(pos.asLong());
        data.setDirty();
        Direction facing = s.getValue(DeployShieldBlock.FACING);
        float yaw = facing.toYRot() + (s.getValue(DeployShieldBlock.DIAGONAL) ? 45 : 0);   // the old turnDegrees is 180 - this
        ShieldGeom.Pose pose = new ShieldGeom.Pose(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, net.minecraft.util.Mth.wrapDegrees(yaw));
        busy++;
        try {
            BlockPos up = pos.above();
            if (level.getBlockState(up).getBlock() instanceof DeployShieldBlock
                    && !(level.getBlockEntity(up) instanceof DeployShieldBlockEntity ub && !ub.legacy())) {
                level.setBlock(up, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        } finally {
            busy--;
        }
        long id = place(level, pose, owner, true);
        LogUtils.getLogger().info("M6S: deployable shield at {} migrated to the free placement (id {}, yaw {})", pos, id, pose.yaw());
    }
}
