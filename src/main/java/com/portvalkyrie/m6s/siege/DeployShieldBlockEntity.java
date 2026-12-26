package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * One cell of standing deployable shields (2026-11-16, free placement): which shields reach into it and where each
 * stands (siege/ShieldGeom.Pose), sent with the chunk and with every change. The cell's collision is the union of
 * their shares of it (ShieldGeom.cellShape, cached), so two shields set down close together can share a cell without
 * touching. The anchor cell of a shield (the one its middle stands in) draws its mesh (client/ShieldBlockRenderer).
 * ShieldOwners keeps the record (owner, every cell); this is what the cell needs of it.
 * <p>
 * A cell with no entries is a shield of before the free placement (the old two-cell block, LOWER and UPPER): its shape is
 * the block's old table until ShieldOwners' migration turns it into the same shield at its old cell centre and its old
 * eight-way turn.
 */
public class DeployShieldBlockEntity extends BlockEntity {
    /**
     * one shield's share of this cell: its id, its place, whether this cell draws it, whether it also holds the cell below's
     * share, and whether its viewing glass is broken (2026-11-17, check 10: ShieldGlass; every cell of the shield says the
     * same, ShieldOwners.crack writes them all; the anchor's is what is drawn)
     */
    public record Entry(long id, ShieldGeom.Pose pose, boolean anchor, boolean down, boolean cracked) {
        public Entry(long id, ShieldGeom.Pose pose, boolean anchor, boolean down) {
            this(id, pose, anchor, down, false);
        }

        public Entry withCracked(boolean c) {
            return new Entry(id, pose, anchor, down, c);
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    @Nullable
    private VoxelShape shape;

    public DeployShieldBlockEntity(BlockPos pos, BlockState state) {
        super(Siege.SHIELD_BE.get(), pos, state);
    }

    public List<Entry> entries() {
        return entries;
    }

    public boolean legacy() {
        return entries.isEmpty();
    }

    @Nullable
    public Entry entry(long id) {
        for (Entry e : entries) {
            if (e.id == id) {
                return e;
            }
        }
        return null;
    }

    /** ShieldOwners: a shield now reaches into this cell */
    void add(Entry e) {
        entries.removeIf(x -> x.id == e.id);
        entries.add(e);
        changed();
    }

    /** ShieldOwners.crack: that shield's glass is broken (or not) in this cell too; sent to the clients */
    void setCracked(long id, boolean cracked) {
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.id == id && e.cracked != cracked) {
                entries.set(i, e.withCracked(cracked));
                changed();
            }
        }
    }

    /** ShieldOwners: that shield is gone from this cell; true when none is left */
    boolean remove(long id) {
        if (entries.removeIf(x -> x.id == id)) {
            changed();
        }
        return entries.isEmpty();
    }

    private void changed() {
        shape = null;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /** the cell's collision (and outline): every shield's share of it */
    public VoxelShape shape() {
        VoxelShape s = shape;
        if (s == null) {
            s = Shapes.empty();
            for (Entry e : entries) {
                s = Shapes.or(s, ShieldGeom.cellShape(e.pose, worldPosition, e.down));
            }
            shape = s = s.optimize();
        }
        return s;
    }

    /** a shield of before the free placement, its lower half, is in a loaded chunk: it is turned into a free one (next tick) */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel sl && entries.isEmpty()) {
            ShieldOwners.queueMigration(sl, worldPosition);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        entries.clear();
        for (Tag t : tag.getList("Shields", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            entries.add(new Entry(c.getLong("Id"), new ShieldGeom.Pose(c.getDouble("X"), c.getDouble("Y"), c.getDouble("Z"), c.getFloat("Yaw")),
                    c.getBoolean("Anchor"), c.getBoolean("Down"), c.getBoolean("Cracked")));
        }
        shape = null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ListTag list = new ListTag();
        for (Entry e : entries) {
            CompoundTag c = new CompoundTag();
            c.putLong("Id", e.id);
            c.putDouble("X", e.pose.x());
            c.putDouble("Y", e.pose.y());
            c.putDouble("Z", e.pose.z());
            c.putFloat("Yaw", e.pose.yaw());
            c.putBoolean("Anchor", e.anchor);
            c.putBoolean("Down", e.down);
            if (e.cracked) {
                c.putBoolean("Cracked", true);
            }
            list.add(c);
        }
        tag.put("Shields", list);
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** the anchor draws whole shields: they reach out of the cell (the old one reached into the cell above) */
    @Override
    public AABB getRenderBoundingBox() {
        BlockPos p = getBlockPos();
        return new AABB(p).inflate(1.6, 1.0, 1.6).expandTowards(0, 1.5, 0);
    }
}
