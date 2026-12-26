package com.portvalkyrie.m6s.siege.softwall;

import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * The pilot soft wall's one damage record per block (SoftWallCore.Record): intact, it holds nothing but null arrays.
 * Saved with the chunk and sent whole with it (the chunk-entry snapshot) and after every change that is seen (SoftWall
 * batches the changes of a tick into one update per block: vanilla's block entity packet, no packet of M6S's own, so the
 * channel version stays 28; hit points that move no crack stage are saved, not sent). The tag carries a schema number,
 * the round epoch it belongs to, the record's version and this block entity's own id (uid, made when the wall is put
 * down): a client keeps the newer of what it has and what comes in for the SAME wall, and takes whatever comes for
 * another one (a wall put down again where one stood: its old damage can never be kept over the new wall's). A server
 * drops a record of an older round when the chunk loads (SoftWall.loaded); a record of the 16 x 16 schema (1) is
 * migrated to zones without mending anything (SoftWallCore.migrateCells); one it cannot read is logged and the wall
 * comes back whole.
 * <p>
 * Caches: the exact shape and the closed shapes by the record's shapeVersion (something went) and the layout (and, for
 * the shapes small things meet, by SoftWall.stamp, since those read the neighbours); the client's drawn boxes and crack
 * marks by its lookVersion (something went or a crack stage moved).
 */
public class PilotDrywallBlockEntity extends BlockEntity {
    private SoftWallCore.Record record = new SoftWallCore.Record();
    /** the round epoch this record is of (SoftWall.epoch) */
    int epoch;
    /** this wall's own id (made by the server when it is put down; 0 until then): the client never keeps another wall's damage */
    long uid;
    /** its record was read from the 16 x 16 schema (saved again in zones when it loads: SoftWall.loaded) */
    boolean migrated;
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    private VoxelShape shape;
    private int shapeVer = Integer.MIN_VALUE, shapeKey = -1;
    private final VoxelShape[] closed = new VoxelShape[5];
    private long closedStamp = Long.MIN_VALUE;
    private int closedKey = -1;
    private List<int[]> drawn, cracks;
    private int drawnVer = Integer.MIN_VALUE, drawnKey = -1;

    public PilotDrywallBlockEntity(BlockPos pos, BlockState state) {
        super(Siege.PILOT_DRYWALL_BE.get(), pos, state);
    }

    public SoftWallCore.Record record() {
        return record;
    }

    VoxelShape exactShape(SoftWallCore.Layout L, java.util.function.Supplier<VoxelShape> make) {
        if (shape == null || shapeVer != record.shapeVersion || shapeKey != L.key()) {
            shape = make.get();
            shapeVer = record.shapeVersion;
            shapeKey = L.key();
        }
        return shape;
    }

    VoxelShape closedShape(SoftWallCore.Layout L, int h, long stamp, java.util.function.Supplier<VoxelShape> make) {
        if (closedStamp != stamp || closedKey != (L.key() | record.shapeVersion << 8)) {
            java.util.Arrays.fill(closed, null);
            closedStamp = stamp;
            closedKey = L.key() | record.shapeVersion << 8;
        }
        int i = Math.min(closed.length - 1, h);
        if (closed[i] == null) {
            closed[i] = make.get();
        }
        return closed[i];
    }

    /** the client's boxes to draw (SoftWallCore.boxes, close 0: the same boxes the collision is made of) */
    public List<int[]> drawn(SoftWallCore.Layout L) {
        if (drawn == null || drawnVer != record.lookVersion || drawnKey != L.key()) {
            drawn = SoftWallCore.boxes(L, record, null, 0, 0, 0, 0);
            cracks = SoftWallCore.cracks(L, record);
            drawnVer = record.lookVersion;
            drawnKey = L.key();
        }
        return drawn;
    }

    /** the client's crack marks (SoftWallCore.cracks), made with the drawn boxes */
    public List<int[]> cracks(SoftWallCore.Layout L) {
        drawn(L);
        return cracks;
    }

    private SoftWallLook look;
    private int lookVer;

    /** 지금 겉모습. 구멍·금·배치·강철 줄이 그대로면 구워 둔 것을 다시 씀 (클라이언트 메인 스레드) */
    public SoftWallLook look() {
        SoftWallCore.Layout L = PilotDrywallBlock.layout(getBlockState());
        List<int[]> boxes = drawn(L);
        SoftWallLook.Steel steel = level == null ? null : SoftWallLook.steel(level, worldPosition, L, boxes, record.steel);
        if (look == null || lookVer != record.lookVersion || look.layout.key() != L.key() || look.side != record.steel || !java.util.Objects.equals(look.steel, steel)) {
            look = new SoftWallLook(L, boxes, cracks, record.steel, steel);
            lookVer = record.lookVersion;
        }
        return look;
    }

    /** 마지막으로 구운 모습이 지금과 다른지 확인 */
    boolean stale() {
        SoftWallLook was = look;
        return look() != was;
    }

    /** 이 칸이 든 청크 메시를 다시 굽게 함 (클라이언트만) */
    void redraw() {
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        }
    }

    @Override
    public net.minecraftforge.client.model.data.ModelData getModelData() {
        return net.minecraftforge.client.model.data.ModelData.builder().with(SoftWallLook.LOOK, look()).build();
    }

    /** 옆 벽이 바뀌어 배치가 달라짐: 메시는 청크가 다시 굽지만 모델 자료는 따로 갱신해야 함 */
    @Override
    @SuppressWarnings("deprecation")
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
            steelMoved(record.steel);
        }
    }

    private void steelMoved(int before) {
        if (level != null && level.isClientSide && (before != 0 || record.steel != 0)) {
            SoftWallLook.steelChanged(level, worldPosition);
        }
    }

    /** this wall's own id (0 on a client until the server's first copy came) */
    public long uid() {
        return uid;
    }

    /** the record changed here in a way that is seen (its versions already moved on): saved, and sent at the end of the tick */
    void touched() {
        setChanged();
        if (level != null && !level.isClientSide) {
            if (uid == 0) {
                uid = newUid();
            }
            SoftWall.dirty(level, worldPosition, uid);
        }
    }

    private static long newUid() {
        long u;
        do {
            u = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        } while (u == 0);
        return u;
    }

    void replace(SoftWallCore.Record r) {
        int v = record.version, sv = record.shapeVersion, lv = record.lookVersion;
        record = r;
        record.version = Math.max(record.version, v);
        record.shapeVersion = Math.max(record.shapeVersion, sv);
        record.lookVersion = Math.max(record.lookVersion, lv);
        record.bumpAll();
        invalidate();
        touched();
    }

    /**
     * wallres3 (2026-11-26): a pilot wall put down again into this vacant cell (PilotWallItem.placeBlock): the same block
     * stays, so vanilla keeps this block entity; its record becomes a whole wall's (no damage, no steel: the item's steel
     * is put on after), of this round, with a new id on the server so every client takes the new wall over the old one.
     */
    void fresh(int roundEpoch) {
        int steelBefore = record.steel;
        SoftWallCore.Record r = new SoftWallCore.Record();
        r.version = record.version;
        r.shapeVersion = record.shapeVersion;
        r.lookVersion = record.lookVersion;
        r.bumpAll();
        record = r;
        invalidate();
        if (level != null && !level.isClientSide) {
            epoch = roundEpoch;
            uid = newUid();
            touched();
        } else {
            SoftWall.bump();
            redraw();
            steelMoved(steelBefore);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (!tag.contains("sw")) {
            return;
        }
        CompoundTag sw = tag.getCompound("sw");
        int ep = sw.getInt("ep"), ver = sw.getInt("ver"), sv = sw.getInt("sv");
        long id = sw.getLong("uid");
        boolean client = level != null && level.isClientSide;
        if (client && id == uid && ep == epoch && ver < record.version) {
            return;          // an older copy of this same wall than the one this client has: kept
        }
        byte[] rec = sw.getByteArray("rec");
        SoftWallCore.Record r = sv == SoftWallCore.SCHEMA || sv == SoftWallCore.SCHEMA_CELLS ? SoftWallCore.unpack(rec) : null;
        if (r == null || sw.getInt("ax") != PilotDrywallBlock.axis(getBlockState())) {
            if (rec.length > 4 && !client) {
                LOG.warn("m6s pilot soft wall at {}: its saved record (schema {}, {} bytes) could not be read; the wall is whole again",
                        worldPosition.toShortString(), sv, rec.length);
            }
            r = new SoftWallCore.Record();     // another schema, a bad length, another wall: whole
            r.baseSteel = r.steel = Math.max(0, Math.min(2, sw.getInt("base")));
        } else if (sv == SoftWallCore.SCHEMA_CELLS && !client) {
            migrated = true;
        }
        int lv = record.lookVersion, shv = record.shapeVersion, steelBefore = record.steel;
        r.version = ver;     // the server's number: the next copy is judged against it
        r.lookVersion = lv + 1;
        r.shapeVersion = shv + 1;
        record = r;
        epoch = ep;
        if (level != null && !client) {      // 서버에서 덮어씀(/clone 등): 새 벽으로 알려 접속자가 옛 기록을 버리게 함
            uid = newUid();
        } else if (id != 0) {
            uid = id;
        }
        invalidate();
        if (client) {
            SoftWall.bump();     // the shapes small things meet read the neighbours too
            redraw();
            if (steelBefore != record.steel) {
                steelMoved(steelBefore);
            }
        }
    }

    /** every cache made again on its next use (a record came in whole) */
    private void invalidate() {
        shape = null;
        shapeVer = Integer.MIN_VALUE;
        java.util.Arrays.fill(closed, null);
        closedStamp = Long.MIN_VALUE;
        drawn = null;
        drawnVer = Integer.MIN_VALUE;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        CompoundTag sw = new CompoundTag();
        sw.putInt("sv", SoftWallCore.SCHEMA);
        sw.putInt("ep", epoch);
        if (uid == 0 && level != null && !level.isClientSide) {
            uid = newUid();
        }
        sw.putLong("uid", uid);
        sw.putInt("ver", record.version);
        sw.putInt("ax", PilotDrywallBlock.axis(getBlockState()));
        sw.putInt("base", record.baseSteel);
        sw.putByteArray("rec", SoftWallCore.pack(record));
        tag.put("sw", sw);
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
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            SoftWall.loaded(this);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        steelMoved(record.steel);
        if (level != null && !level.isClientSide) {
            SoftWall.unloaded(this);
        }
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level != null && !level.isClientSide) {
            SoftWall.unloaded(this);
        }
    }
}
