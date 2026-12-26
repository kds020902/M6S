package com.portvalkyrie.m6s.siege.softwall;

import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.client.model.data.ModelData;

/**
 * 부서지다 만 마루 한 칸(m6s:floor_joists)에 남은 상판과 하판 조각. 자료가 없으면 다 부서진 칸이라
 * 예전 월드의 장선도 그대로 읽힘. 온전한 마루는 여전히 FloorBlock이고 이 자료를 갖지 않음 (SoftFloor)
 */
public class SoftFloorBlockEntity extends BlockEntity {
    /** 판(0 하판, 1 상판) * 64 + z * 8 + x 순서의 남은 체력. 0이면 없는 조각 */
    final byte[] hp = new byte[SoftFloor.PIECES];
    private int left;
    /** 이웃에 마지막으로 알린 매달림 상태 */
    private boolean hung;
    private SoftFloorLook look;
    private VoxelShape shape;
    private BlockState shapeOf;
    private final VoxelShape[] closed = new VoxelShape[SoftFloor.WIDEST + 2];
    private long closedStamp = Long.MIN_VALUE;

    public SoftFloorBlockEntity(BlockPos pos, BlockState state) {
        super(Siege.SOFT_FLOOR_BE.get(), pos, state);
    }

    /** 남은 조각이 하나라도 있음 */
    public boolean any() {
        return left > 0;
    }

    public boolean has(int layer, int x, int z) {
        return hp[SoftFloor.at(layer, x, z)] > 0;
    }

    boolean hangs() {
        return has(SoftFloor.BOTTOM, 3, 3) && has(SoftFloor.BOTTOM, 4, 3) && has(SoftFloor.BOTTOM, 3, 4) && has(SoftFloor.BOTTOM, 4, 4);
    }

    /** 온전한 마루에서 막 바뀐 칸을 가득 채움 */
    void fill() {
        java.util.Arrays.fill(hp, (byte) SoftWallCore.SURF_HP);
        hung = true;
        stale();
    }

    /** 조각을 깎은 뒤: 저장하고 틱 끝에 한 번 보냄 (같은 틱의 변경은 청크가 모아 줌) */
    void changed() {
        stale();
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            if (hung != hangs()) {         // 매달린 등이 떨어질 때
                hung = !hung;
                getBlockState().updateNeighbourShapes(level, worldPosition, 3);
            }
        }
    }

    private void stale() {
        int n = 0;
        for (byte h : hp) {
            n += h > 0 ? 1 : 0;
        }
        left = n;
        look = null;
        shape = null;
        closedStamp = Long.MIN_VALUE;
        SoftFloor.bump();
    }

    VoxelShape shape(BlockState s) {
        if (shape == null || shapeOf != s) {
            shape = SoftFloor.makeShape(this, s);
            shapeOf = s;
        }
        return shape;
    }

    VoxelShape closed(int k, java.util.function.Supplier<VoxelShape> make) {
        if (closedStamp != SoftFloor.stamp()) {
            java.util.Arrays.fill(closed, null);
            closedStamp = SoftFloor.stamp();
        }
        if (closed[k] == null) {
            closed[k] = make.get();
        }
        return closed[k];
    }

    @Override
    @SuppressWarnings("deprecation")
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        look = null;
        shape = null;
        closedStamp = Long.MIN_VALUE;
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
        }
    }

    /** 청크 메시에 구울 겉모습. 다 부서졌으면 장선 모델만 그리면 되므로 비움 */
    @Override
    public ModelData getModelData() {
        if (left == 0) {
            return ModelData.EMPTY;
        }
        if (look == null) {
            look = new SoftFloorLook(hp.clone());
        }
        return ModelData.builder().with(SoftFloorLook.LOOK, look).build();
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        byte[] b = tag.getByteArray("boards");
        if (b.length == hp.length / 2) {
            for (int i = 0; i < hp.length; i++) {
                int v = i % 2 == 0 ? b[i / 2] & 15 : b[i / 2] >> 4 & 15;
                hp[i] = (byte) Math.min(SoftWallCore.SURF_HP, v);
            }
        } else {
            java.util.Arrays.fill(hp, (byte) 0);
        }
        hung = hangs();
        stale();
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        byte[] b = new byte[left == 0 ? 0 : hp.length / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) (hp[i * 2] | hp[i * 2 + 1] << 4);
        }
        tag.putByteArray("boards", b);
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

}
