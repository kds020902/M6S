package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;

/** 드론 구멍의 겉모습(따라갈 벽 블록)을 저장함. NBT: camo:{Name:"minecraft:stone_bricks"} */
public class DroneHoleBlockEntity extends BlockEntity {
    public static final ModelProperty<BlockState> CAMO = new ModelProperty<>();
    private BlockState camo;

    public DroneHoleBlockEntity(BlockPos pos, BlockState state) {
        super(Siege.DRONE_HOLE_BE.get(), pos, state);
    }

    public static BlockState plain() {
        return Siege.SOLID_WALLS.get("drywall_white_solid").get().defaultBlockState();
    }

    public BlockState camo() {
        return camo == null ? plain() : camo;
    }

    public void setCamo(BlockState wall) {
        camo = wall;
        setChanged();
        if (level != null) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        BlockState s = tag.contains("camo") ? NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag.getCompound("camo")) : null;
        camo = s != null && DroneHoleBlock.usable(s) ? s : null;
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (camo != null) {
            tag.put("camo", NbtUtils.writeBlockState(camo));
        }
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public ModelData getModelData() {
        return ModelData.builder().with(CAMO, camo()).build();
    }
}
