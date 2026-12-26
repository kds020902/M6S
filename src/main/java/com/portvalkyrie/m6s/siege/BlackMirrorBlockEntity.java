package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlock;
import com.portvalkyrie.m6s.siege.softwall.SoftWall;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * One cell of a Black Mirror (2026-11-16, free placement): what the client and the cell's own shape need of the mirror,
 * sent with the chunk and with every change (siege/BlackMirror writes it, the record there is the authority):
 * <ul>
 *   <li>the mirror's centre on the wall's installer-side face (its back is the block's FACING): every cell cuts its
 *   share of the window from it (siege/MirrorGeom);</li>
 *   <li>whether this is the anchor cell (the one the centre is in: it draws the device, client/MirrorRenderer);</li>
 *   <li>the wall the cell was (its crack stage is drawn on what is left of it round the window);</li>
 *   <li>how thick that wall is where the window passes (1: a wall one block thick), and for a thin soft wall
 *   (siege/softwall) the wall's kept record: what is left of it round the window is that wall itself, thin, with the
 *   holes it had.</li>
 * </ul>
 * A cell saved before 2026-11-16 has none of this until BlackMirror's migration writes it (until then: the whole cell).
 */
public class BlackMirrorBlockEntity extends BlockEntity {
    @Nullable
    private Vec3 center;
    private boolean anchor;
    private BlockState host = Blocks.AIR.defaultBlockState();
    /** 창이 지나는 벽의 두께 (한 칸 두께 벽: 1, 얇은 벽: 그 벽의 실제 두께) */
    private double depth = 1;
    /** 얇은 벽이던 칸: 떠 둔 벽 기록 (SoftWall.snapshot). 없으면 온전한 벽으로 봄 */
    @Nullable
    private byte[] soft;
    @Nullable
    private VoxelShape wall, solid;
    @Nullable
    private SoftWallCore.Record softRecord;
    @Nullable
    private List<SoftWallCore.Piece> pieces;
    @Nullable
    private List<int[]> cracks;

    public BlackMirrorBlockEntity(BlockPos pos, BlockState state) {
        super(Siege.MIRROR_BE.get(), pos, state);
    }

    /** BlackMirror's: what this cell is of which mirror */
    void set(Vec3 center, boolean anchor, BlockState host, double depth, @Nullable byte[] soft) {
        this.center = center;
        this.anchor = anchor;
        this.host = host;
        this.depth = depth;
        this.soft = soft;
        forget();
        setChanged();
    }

    /** 모양·기록·조각을 다음에 쓸 때 다시 만듦 */
    private void forget() {
        wall = null;
        solid = null;
        softRecord = null;
        pieces = null;
        cracks = null;
    }

    void host(BlockState host) {
        this.host = host;
        setChanged();
    }

    @Nullable
    public Vec3 center() {
        return center;
    }

    public boolean anchor() {
        return anchor;
    }

    public BlockState host() {
        return host;
    }

    public Direction back() {
        return getBlockState().getValue(BlackMirrorBlock.FACING);
    }

    /** the thickness of the wall the window passes through (blocks): the far face is this far behind the centre */
    public double depth() {
        return depth;
    }

    /** 얇은 벽(시범 소프트월)에 달린 칸: 남은 벽은 그 벽 그대로 얇게 그리고 막음 */
    public boolean thin() {
        return SoftWall.is(host);
    }

    /** 얇은 벽이던 칸의 벽 기록 (떠 둔 그대로; 없으면 온전한 벽) */
    public SoftWallCore.Record softRecord() {
        if (softRecord == null) {
            softRecord = SoftWallCore.kept(soft);
        }
        return softRecord;
    }

    /** 얇은 벽 칸에 남은 벽의 상자에서 창 자리를 뺀 조각들 (그리는 쪽: client/SoftWallRenderer.drawCut; 모양과 같은 상자) */
    public List<SoftWallCore.Piece> pieces() {
        if (pieces == null) {
            AABB o = center == null ? null : MirrorGeom.openingIn(center, back(), depth, getBlockPos());
            pieces = SoftWallCore.cut(SoftWallCore.boxes(PilotDrywallBlock.layout(host), softRecord(), null, 0, 0, 0, 0),
                    o == null ? null : new double[]{o.minX, o.minY, o.minZ, o.maxX, o.maxY, o.maxZ});
        }
        return pieces;
    }

    /** 얇은 벽 칸의 금 자국(SoftWallCore.cracks) 가운데 창에 걸치지 않는 것 */
    public List<int[]> cracks() {
        if (cracks == null) {
            AABB o = center == null ? null : MirrorGeom.openingIn(center, back(), depth, getBlockPos());
            double[] lo = o == null ? null : new double[]{o.minX, o.minY, o.minZ}, hi = o == null ? null : new double[]{o.maxX, o.maxY, o.maxZ};
            List<int[]> out = new java.util.ArrayList<>();
            for (int[] c : SoftWallCore.cracks(PilotDrywallBlock.layout(host), softRecord())) {
                boolean apart = o == null;
                for (int a = 0; a < 3 && !apart; a++) {       // (자국은 납작함: 두께가 있는 두 축에서만 견줌)
                    apart = c[a] != c[a + 3] && (c[a + 3] / 16.0 <= lo[a] + 1e-6 || c[a] / 16.0 >= hi[a] - 1e-6);
                }
                if (apart) {
                    out.add(c);
                }
            }
            cracks = out;
        }
        return cracks;
    }

    /**
     * The cell's wall with the window cut out (the opening once the glass is out); the whole cell until the centre is
     * known. A thin wall's cell: that wall as its kept record has it (its holes too), the window cut out of it.
     */
    public VoxelShape wallShape() {
        if (center == null) {
            return Shapes.block();
        }
        if (wall == null) {
            wall = MirrorGeom.wallShape(center, back(), depth, getBlockPos(), thin() ? SoftWall.hostShape(host, softRecord()) : Shapes.block());
        }
        return wall;
    }

    /** 유리가 끼워져 있는 동안의 모양: 한 칸 두께 벽은 칸 전체, 얇은 벽은 남은 벽과 창을 채운 유리 */
    public VoxelShape solidShape() {
        if (center == null || !thin()) {
            return Shapes.block();
        }
        if (solid == null) {
            solid = Shapes.or(wallShape(), MirrorGeom.glassShape(center, back(), depth, getBlockPos()));
        }
        return solid;
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        center = tag.contains("cx") ? new Vec3(tag.getDouble("cx"), tag.getDouble("cy"), tag.getDouble("cz")) : null;
        anchor = tag.getBoolean("anchor");
        host = tag.contains("host") ? NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag.getCompound("host")) : Blocks.AIR.defaultBlockState();
        depth = tag.contains("depth") ? tag.getDouble("depth") : 1;      // (없으면 한 칸 두께 벽: 이전에 저장된 칸)
        soft = tag.contains("soft", Tag.TAG_BYTE_ARRAY) ? tag.getByteArray("soft") : null;
        forget();
        steelMoved();
    }

    /** 강철 소프트월에 달린 칸이 오가면 같은 줄의 보강벽 모양을 다시 셈 */
    private void steelMoved() {
        if (level != null && level.isClientSide && thin()) {
            com.portvalkyrie.m6s.siege.softwall.SoftWallLook.steelChanged(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        steelMoved();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (center != null) {
            tag.putDouble("cx", center.x);
            tag.putDouble("cy", center.y);
            tag.putDouble("cz", center.z);
        }
        tag.putBoolean("anchor", anchor);
        tag.put("host", NbtUtils.writeBlockState(host));
        if (depth != 1) {
            tag.putDouble("depth", depth);
        }
        if (soft != null) {
            tag.putByteArray("soft", soft);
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

    /** client only: the game time this cell was first seen going off (EJECTING), Long.MIN_VALUE: not seen so (2026-11-17) */
    private long ejectSeen = Long.MIN_VALUE;

    /**
     * The chunk hands every state change of this cell to its block entity, on both sides: on a client, the tick its
     * canister was seen going off is kept for client/MirrorAnim (the pistons drive until the server throws the glass out).
     */
    @Override
    @SuppressWarnings("deprecation")
    public void setBlockState(BlockState state) {
        boolean was = getBlockState().getBlock() instanceof BlackMirrorBlock && getBlockState().getValue(BlackMirrorBlock.GLASS).ejecting();
        super.setBlockState(state);
        if (level != null && level.isClientSide && state.getBlock() instanceof BlackMirrorBlock) {
            boolean now = state.getValue(BlackMirrorBlock.GLASS).ejecting();
            if (now && !was) {
                ejectSeen = level.getGameTime();
            } else if (!now) {
                ejectSeen = Long.MIN_VALUE;
            }
        }
    }

    /** ticks since this client saw the canister go off (BlackMirror.POP when it came in going off already: a chunk loaded mid-way) */
    public float ejectAge(long now, float partial) {
        return ejectSeen == Long.MIN_VALUE ? BlackMirror.POP : Math.max(0, now - ejectSeen + partial);
    }

    /** the anchor draws the whole device (frame, canister, the far bezel): it reaches out of its own cell */
    @Override
    public AABB getRenderBoundingBox() {
        return anchor && center != null ? new AABB(center, center).inflate(2.2) : new AABB(getBlockPos());
    }
}
