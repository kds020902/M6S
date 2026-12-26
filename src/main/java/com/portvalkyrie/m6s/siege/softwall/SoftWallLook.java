package com.portvalkyrie.m6s.siege.softwall;

import com.portvalkyrie.m6s.siege.BlackMirrorBlock;
import com.portvalkyrie.m6s.siege.BlackMirrorBlockEntity;
import com.portvalkyrie.m6s.siege.ReinforcedWallBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelProperty;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 소프트월 한 칸의 겉모습 (청크 메시에 구울 내용). 메인 스레드에서 한 번 만들고 그 뒤로 바꾸지 않으므로
 * 청크를 굽는 스레드가 그대로 읽어도 됨 (client/SoftWallModel)
 */
public final class SoftWallLook {
    public static final ModelProperty<SoftWallLook> LOOK = new ModelProperty<>();

    /** 온전한 강철에 입힐 보강벽 모델의 배치. 옆 칸의 강철 줄에 따라 달라짐 */
    public record Steel(int side, ReinforcedWallBlock.Part part, ReinforcedWallBlock.Side panel, int height, boolean ram, boolean tips,
                        int lo, int hi, int below, int above) {
        public boolean seam() {
            return panel == ReinforcedWallBlock.Side.LEFT_PAIR;
        }
    }

    public final SoftWallCore.Layout layout;
    public final List<int[]> boxes, cracks;
    /** 0 없음, 1 n이 작은 쪽, 2 n이 큰 쪽 */
    public final int side;
    /** null: 강철이 없거나 구멍 나서 상자로 그림 */
    public final Steel steel;
    /** 구운 면과 그것을 구운 모델 (리소스를 다시 불러오면 모델이 바뀌어 새로 구움). client/SoftWallModel만 씀 */
    public volatile Object baked;

    SoftWallLook(SoftWallCore.Layout layout, List<int[]> boxes, List<int[]> cracks, int side, Steel steel) {
        this.layout = layout;
        this.boxes = boxes;
        this.cracks = cracks;
        this.side = side;
        this.steel = steel;
    }

    /** 기록을 모를 때: 상태대로의 온전한 벽 */
    public static SoftWallLook whole(BlockState s) {
        SoftWallCore.Layout L = PilotDrywallBlock.layout(s);
        return new SoftWallLook(L, SoftWallCore.boxes(L, new SoftWallCore.Record(), null, 0, 0, 0, 0), List.of(), 0, null);
    }

    /** 강철 배치를 ReinforcedWallBlock.shaped와 같은 방식으로 셈. 강철에 구멍이 있으면 null */
    static Steel steel(Level level, BlockPos pos, SoftWallCore.Layout L, List<int[]> boxes, int side) {
        int span = (L.u1(0) - L.u0(0)) * SoftWallCore.G;
        if (side == 0 || area(boxes, L, SoftWallCore.MAT_STEEL, -1) < span) {
            return null;
        }
        int axis = L.axis;
        Direction facing = PilotDrywallBlock.dirs(axis)[side + 1];      // 수비 쪽
        Direction plus = Direction.fromAxisAndDirection(facing.getClockWise().getAxis(), Direction.AxisDirection.POSITIVE);
        int lo = run(level, pos, plus.getOpposite(), RUN, axis, side), hi = run(level, pos, plus, RUN, axis, side);
        int below = run(level, pos, Direction.DOWN, COLUMN, axis, side), above = run(level, pos, Direction.UP, COLUMN, axis, side);
        int[] panel = ReinforcedWallBlock.panelOf(lo + hi + 1, lo);
        ReinforcedWallBlock.Side sd = ReinforcedWallBlock.sideIn(lo - panel[0], panel[1] - panel[0] + 1, facing.getClockWise() == plus);
        int h = below + above + 1;
        int attackerN0 = side == 1 ? SoftWallCore.N1 - SoftWallCore.S : SoftWallCore.N0;
        return new Steel(side, ReinforcedWallBlock.partFor(facing, below > 0, above > 0), sd, h,
                ReinforcedWallBlock.carriesRam(sd) && below == ReinforcedWallBlock.ramRow(h),
                area(boxes, L, SoftWallCore.MAT_SURF, attackerN0) >= span, lo, hi, below, above);
    }

    private static final int RUN = 32, COLUMN = 8;

    private static int run(Level level, BlockPos pos, Direction d, int max, int axis, int side) {
        int n = 0;
        while (n < max && sameSteel(level, pos.relative(d, n + 1), axis, side)) {
            n++;
        }
        return n;
    }

    private static boolean sameSteel(Level level, BlockPos p, int axis, int side) {
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof BlackMirrorBlock) {
            // 강철 벽에 달린 블랙 미러 칸도 같은 강철 줄로 셈
            BlockState h = SoftWall.housed(level, p);
            return h != null && PilotDrywallBlock.axis(h) == axis && level.getBlockEntity(p) instanceof BlackMirrorBlockEntity m
                    && m.softRecord().steel == side;
        }
        return SoftWall.is(s) && PilotDrywallBlock.axis(s) == axis && level.getBlockEntity(p) instanceof PilotDrywallBlockEntity b
                && b.record().steel == side;
    }

    /** 판 0의 상자 중 재질이 mat인 것의 넓이 (n0가 0 이상이면 n이 거기서 시작하는 것만) */
    private static int area(List<int[]> boxes, SoftWallCore.Layout L, int mat, int n0) {
        int sum = 0;
        for (int[] b : boxes) {
            if (b[SoftWallCore.BMAT] != mat || b[SoftWallCore.BAXIS] != L.axis) {
                continue;
            }
            boolean ax = b[SoftWallCore.BAXIS] == 0;
            int bu0 = ax ? b[SoftWallCore.BX0] : b[SoftWallCore.BZ0], bu1 = ax ? b[SoftWallCore.BX1] : b[SoftWallCore.BZ1];
            int bn0 = ax ? b[SoftWallCore.BZ0] : b[SoftWallCore.BX0];
            if (n0 < 0 || bn0 == n0) {
                sum += (bu1 - bu0) * (b[SoftWallCore.BY1] - b[SoftWallCore.BY0]);
            }
        }
        return sum;
    }

    // ---- 옆 칸 강철이 바뀌면 같은 줄의 보강벽 모양도 바뀜: 클라이언트 틱 끝에 모아서 다시 셈

    private record Spot(Level level, BlockPos pos) {
    }

    private static final Set<Spot> CHANGED = new LinkedHashSet<>();

    /** 이 칸의 강철이 생기거나 없어짐 (클라이언트 메인 스레드만) */
    public static void steelChanged(Level level, BlockPos pos) {
        CHANGED.add(new Spot(level, pos.immutable()));
    }

    /** 바뀐 칸의 가로 줄과 세로 줄에서 모양이 달라진 벽만 다시 굽게 함 */
    public static void settle(Level now) {
        if (CHANGED.isEmpty()) {
            return;
        }
        Set<BlockPos> around = new LinkedHashSet<>();
        for (Spot s : CHANGED) {
            if (s.level != now) {
                continue;
            }
            for (int i = -RUN - 1; i <= RUN + 1; i++) {
                around.add(s.pos.offset(i, 0, 0));
                around.add(s.pos.offset(0, 0, i));
            }
            for (int i = -COLUMN - 1; i <= COLUMN + 1; i++) {
                around.add(s.pos.above(i));
            }
        }
        CHANGED.clear();
        for (BlockPos p : around) {
            if (SoftWall.is(now.getBlockState(p)) && now.getBlockEntity(p) instanceof PilotDrywallBlockEntity b && b.record().steel != 0 && b.stale()) {
                b.redraw();
            }
        }
    }
}
