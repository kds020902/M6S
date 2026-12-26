package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An R6 barricade cell (the R6 wiki and the user's picture): four dark olive boards across it, a yellow strap with
 * rivets and two buckles down each side of the whole barricade, one big yellow X sprayed over the whole of it.
 * It goes on the defenders' side of a door or window: in the room cell in front of the opening, a thin panel flush
 * against the opening's face (FACING points out through it). A window keeps its glass and the panel hangs half a
 * block below the sill (two boards of their own, 4 and 5, kept in PART's `cut`; the user's call); a door's lowest board is
 * left out, a gap that drones drive under.
 * <ul>
 *   <li>PART: the cell's place in the barricade (at most 4 wide and 3 high) for the X and the straps, and whether
 *   it is a window's (its panel runs on down over the skirt). A deploy plans every cell's place once and marks it
 *   LAYOUT_FIXED; without that (a fill of `m6s:barricade[facing=..]` over an opening's room side, an older world's)
 *   it is worked out from its neighbours and what is under the bottom row, so a fill gets it right.</li>
 *   <li>B0..B3: 아래부터 판자 네 장의 잔존 여부. 근접은 맞은 칸의 판자 한 장만 제거.
 *   세 번째 근접과 폭발은 전체 파괴. 고정띠는 유지 (nothing
 *   to collide with) until the round's rebuild. HOLED: shot through, with holes to see through.</li>
 * </ul>
 */
public class BarricadeBlock extends BreakableBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 209);
    /**
     * A deploy gives the whole barricade its size and every cell its place once (planned); what stands or changes
     * next to it afterwards (a neighbour, furniture, another barricade) must not shrink it or work its place out anew.
     * False on a fill's or setblock's cells and on the ones in worlds from before it: those still go by neighbours.
     */
    public static final BooleanProperty LAYOUT_FIXED = BooleanProperty.create("layout_fixed");
    public static final BooleanProperty HOLED = BooleanProperty.create("holed");
    public static final BooleanProperty[] BOARDS = {BooleanProperty.create("b0"), BooleanProperty.create("b1"),
            BooleanProperty.create("b2"), BooleanProperty.create("b3")};

    /**
     * A cell's place: the barricade's size, the cell's column (from the defenders' left as they face out) and row
     * (from the bottom), whether it is a window's, and which skirt boards are gone (1: 위, 2: 아래, 창문 맨 아래 행만).
     */
    public record Part(int w, int h, int ix, int iy, boolean window, int cut) {
        /** a window's bottom row: the skirt hangs under it */
        public boolean low() {
            return window && iy == 0;
        }
    }

    /**
     * every place, indexed by PART (as make_siege_assets): each size's cells row by row, a door's then a window's, for
     * 1 to 3 wide, then the same for 4 wide (added after, so the others kept their numbers). Players put up 2 or 4
     * wide (the user); 1 wide is the zombie windows' displays (37, 38), 3 wide has no models (boards only).
     */
    public static final List<Part> PARTS = new ArrayList<>();
    private static final Map<Part, Integer> INDEX = new HashMap<>();

    static {
        for (int[] widths : new int[][]{{1, 2, 3}, {4}}) {
            for (boolean window : new boolean[]{false, true}) {
                for (int w : widths) {
                    for (int h = 1; h <= 3; h++) {
                        for (int iy = 0; iy < h; iy++) {
                            for (int ix = 0; ix < w; ix++) {
                                PARTS.add(new Part(w, h, ix, iy, window, 0));
                            }
                        }
                    }
                }
            }
        }
        // 스커트가 부서진 자리는 뒤에 덧붙임 (저장된 월드의 번호 유지)
        List<Part> whole = List.copyOf(PARTS);
        for (int cut = 1; cut <= 3; cut++) {
            for (Part p : whole) {
                if (p.low()) {
                    PARTS.add(new Part(p.w, p.h, p.ix, p.iy, true, cut));
                }
            }
        }
        for (int i = 0; i < PARTS.size(); i++) {
            INDEX.put(PARTS.get(i), i);
        }
    }

    public static int index(int w, int h, int ix, int iy, boolean window) {
        return INDEX.get(new Part(w, h, ix, iy, window, 0));
    }

    public static Part part(BlockState s) {
        return PARTS.get(s.getValue(PART));
    }

    /** the boards' boxes [facing][mask]: the panel 0.5 to 2 px off the face it is flush with */
    private static final VoxelShape[][] SHAPES = new VoxelShape[4][16];

    static {
        for (Direction f : Direction.Plane.HORIZONTAL) {
            int fi = f.get2DDataValue();
            VoxelShape[] board = new VoxelShape[4];
            for (int k = 0; k < 4; k++) {
                double y0 = 4 * k, y1 = 4 * k + 4;
                board[k] = switch (f) {
                    case NORTH -> Block.box(0, y0, 0.5, 16, y1, 2);
                    case SOUTH -> Block.box(0, y0, 14, 16, y1, 15.5);
                    case EAST -> Block.box(14, y0, 0, 15.5, y1, 16);
                    default -> Block.box(0.5, y0, 0, 2, y1, 16);
                };
            }
            for (int mask = 0; mask < 16; mask++) {
                VoxelShape v = Shapes.empty();
                for (int k = 0; k < 4; k++) {
                    if ((mask & (1 << k)) != 0) {
                        v = Shapes.or(v, board[k]);
                    }
                }
                SHAPES[fi][mask] = v.optimize();
            }
        }
    }

    public BarricadeBlock(Properties props) {
        super(Kind.BARRICADE, props);
        registerDefaultState(withMask(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, 0).setValue(LAYOUT_FIXED, false).setValue(HOLED, false), 15));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, LAYOUT_FIXED, HOLED, BOARDS[0], BOARDS[1], BOARDS[2], BOARDS[3]);   // no crack: the boards are the damage
    }

    /** the boards still there, bit k for board k */
    public static int mask(BlockState s) {
        int m = 0;
        for (int k = 0; k < 4; k++) {
            if (s.getValue(BOARDS[k])) {
                m |= 1 << k;
            }
        }
        return m;
    }

    /** 스커트까지 포함한 판자: 비트 0~3은 칸의 판자, 4는 스커트 위, 5는 스커트 아래 */
    public static int boards(BlockState s) {
        Part p = part(s);
        return mask(s) | (p.low() ? (3 & ~p.cut) << 4 : 0);
    }

    /** 처음 세웠을 때의 판자 (문 맨 아래 칸은 드론 틈이라 한 장 적음) */
    public static int whole(BlockState s) {
        Part p = part(s);
        return p.low() ? 63 : !p.window && p.iy == 0 ? 14 : 15;
    }

    public static BlockState withBoards(BlockState s, int boards) {
        Part p = part(s);
        if (p.low()) {
            s = s.setValue(PART, INDEX.get(new Part(p.w, p.h, p.ix, p.iy, true, 3 & ~(boards >> 4))));
        }
        return withMask(s, boards & 15);
    }

    /** 판자 k의 아래쪽 높이 (칸 바닥 기준) */
    public static double boardY(int k) {
        return k < 4 ? k * 0.25 : (3 - k) * 0.25;
    }

    /** 높이 y의 판자. 경계를 맞았거나 이미 없으면 가장 가까운 남은 판자, 하나도 없으면 -1 */
    public static int nearestBoard(BlockState s, BlockPos pos, double y) {
        int all = boards(s), best = -1;
        double bestD = Double.MAX_VALUE;
        for (int k = 0; k < 6; k++) {
            double d = Math.abs(y - pos.getY() - boardY(k) - 0.125);
            if ((all & (1 << k)) != 0 && d < bestD) {
                best = k;
                bestD = d;
            }
        }
        return best;
    }

    /** a barricade with a board left (with none, only its straps hang on the frame) */
    public static boolean standing(BlockState s) {
        return s.getBlock() instanceof BarricadeBlock && mask(s) != 0;
    }

    public static BlockState withMask(BlockState s, int mask) {
        for (int k = 0; k < 4; k++) {
            s = s.setValue(BOARDS[k], (mask & (1 << k)) != 0);
        }
        return s;
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientBlockExtensions> consumer) {
        consumer.accept(com.portvalkyrie.m6s.client.HitDust.INSTANCE);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int m = mask(state);
        // 크리에이티브에서는 남은 노란 끈도 직접 클릭해 부술 수 있게 선택 박스 제공
        if (m == 0 && ctx instanceof net.minecraft.world.phys.shapes.EntityCollisionContext ec
                && ec.getEntity() instanceof net.minecraft.world.entity.player.Player p && p.isCreative()) {
            return SHAPES[state.getValue(FACING).get2DDataValue()][15];
        }
        return SHAPES[state.getValue(FACING).get2DDataValue()][m];
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES[state.getValue(FACING).get2DDataValue()][mask(state)];
    }

    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    /** a point on the panel's middle plane (its normal is FACING) */
    public static Vec3 plane(BlockState s, BlockPos pos) {
        Direction f = s.getValue(FACING);
        return Vec3.atCenterOf(pos).add(f.getStepX() * (0.5 - 1.25 / 16), 0, f.getStepZ() * (0.5 - 1.25 / 16));
    }

    /**
     * The board of this cell a bullet's step from `from` along `motion` goes through, or -1: it misses the panel
     * here, or goes through where a board is gone.
     */
    public static int boardAt(BlockState s, BlockPos pos, Vec3 from, Vec3 motion) {
        Direction f = s.getValue(FACING);
        Vec3 n = new Vec3(f.getStepX(), 0, f.getStepZ());
        double dn = motion.dot(n);
        if (Math.abs(dn) < 1e-6) {
            return -1;
        }
        double t = plane(s, pos).subtract(from).dot(n) / dn;
        if (t < 0 || t > 1) {
            return -1;
        }
        Vec3 at = from.add(motion.scale(t));
        if (!BlockPos.containing(at.x - n.x * 0.01, at.y, at.z - n.z * 0.01).equals(pos)) {
            return -1;
        }
        return boardAt(s, pos, at.y);
    }

    /** the board at height y of this cell, if it is there, else -1 */
    public static int boardAt(BlockState s, BlockPos pos, double y) {
        int k = Math.max(0, Math.min(3, (int) Math.floor((y - pos.getY()) * 4)));
        return s.getValue(BOARDS[k]) ? k : -1;
    }

    /** 창문 바리케이드 하단 스커트(아래 칸 위쪽 절반 y=-0.5..0.0)가 남아 있는지 확인 */
    public static boolean hasSkirt(BlockState s) {
        return s.getBlock() instanceof BarricadeBlock && (boards(s) >> 4) != 0;
    }

    /** 선분(from -> from+motion)이 창문 하단 스커트 평면에 닿으면 t(0..1), 아니면 -1 반환 */
    public static double skirtHitT(BlockState above, BlockPos abovePos, Vec3 from, Vec3 motion) {
        if (!hasSkirt(above)) {
            return -1;
        }
        Direction f = above.getValue(FACING);
        Vec3 n = new Vec3(f.getStepX(), 0, f.getStepZ());
        double dn = motion.dot(n);
        if (Math.abs(dn) < 1e-6) {
            return -1;
        }
        double t = plane(above, abovePos).subtract(from).dot(n) / dn;
        if (t < 0 || t > 1) {
            return -1;
        }
        Vec3 at = from.add(motion.scale(t));
        if (at.y < abovePos.getY() - 0.5 - 1e-4 || at.y > abovePos.getY() + 1e-4) {
            return -1;
        }
        if ((boards(above) & (at.y >= abovePos.getY() - 0.25 ? 16 : 32)) == 0) {   // 그 줄은 이미 부서짐
            return -1;
        }
        BlockPos col = BlockPos.containing(at.x - n.x * 0.01, abovePos.getY() + 0.5, at.z - n.z * 0.01);
        return col.equals(abovePos) ? t : -1;
    }

    /** 선분이 닿은 스커트: 위쪽 바리케이드 칸과 맞은 높이 */
    public record Skirt(BlockPos pos, double y) {
    }

    /** 선분(from -> to)이 창문 하단 스커트에 닿는 가장 가까운 곳 반환 (없으면 null) */
    @javax.annotation.Nullable
    public static Skirt skirtHit(BlockGetter level, Vec3 from, Vec3 to) {
        Vec3 motion = to.subtract(from);
        double len = motion.length();
        if (len < 1e-6) {
            return null;
        }
        int steps = Math.max(1, (int) Math.ceil(len * 4));
        Vec3 step = motion.scale(1.0 / steps);
        Vec3 p = from;
        BlockPos best = null;
        double bestT = Double.MAX_VALUE;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= steps; i++, p = p.add(step)) {
            mp.set(Math.floor(p.x), Math.floor(p.y) + 1, Math.floor(p.z));
            double t = skirtHitT(level.getBlockState(mp), mp, from, motion);
            if (t >= 0 && t < bestT) {
                bestT = t;
                best = mp.immutable();
            }
        }
        return best == null ? null : new Skirt(best, from.y + motion.y * bestT);
    }

    // ---------------------------------------------------------------- its place in the barricade, from its neighbours

    private static boolean same(BlockGetter level, BlockPos p, Direction facing) {
        BlockState s = level.getBlockState(p);
        return s.getBlock() instanceof BarricadeBlock && s.getValue(FACING) == facing;
    }

    /**
     * the cell's place from the run of barricade cells across it (at most 4) and up it (at most 3), same facing; a
     * window's when it is open under the run's bottom (a door's stands on the floor). Only for cells without
     * LAYOUT_FIXED (a fill, an older world).
     */
    public static BlockState shaped(BlockGetter level, BlockPos pos, BlockState s) {
        Direction f = s.getValue(FACING), u = f.getClockWise();
        int left = 0, right = 0, down = 0, up = 0;
        while (left < 3 && same(level, pos.relative(u.getOpposite(), left + 1), f)) {
            left++;
        }
        while (right < 3 - left && same(level, pos.relative(u, right + 1), f)) {
            right++;
        }
        while (down < 2 && same(level, pos.below(down + 1), f)) {
            down++;
        }
        while (up < 2 - down && same(level, pos.above(up + 1), f)) {
            up++;
        }
        BlockPos under = pos.below(down + 1);
        boolean window = level.getBlockState(under).getCollisionShape(level, under).isEmpty();
        return s.setValue(PART, INDEX.get(new Part(left + right + 1, down + up + 1, left, down, window, window && down == 0 ? part(s).cut : 0)));
    }

    /**
     * Put up (over air, or a torn-down one's straps) as a fill or setblock leaves it (the default place and all
     * boards): its place from its neighbours and a door's bottom cell without its lowest board (the floor right under
     * it; a window's, open under it, has the skirt). A deploy sets these itself (LAYOUT_FIXED: kept as planned).
     * Nothing the last one here took carries over.
     */
    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        boolean fresh = state.getValue(PART) == 0 && mask(state) == 15 && !state.getValue(HOLED);
        if (level.isClientSide || old.getBlock() instanceof BarricadeBlock && !(fresh && mask(old) == 0)) {
            if (!level.isClientSide && ((mask(state) & ~mask(old)) != 0
                    || whole(state) == whole(old) && (boards(state) & ~boards(old)) != 0)) {   // 없던 판자가 돌아옴 (라운드 복구): 받은 피해를 전부 지움
                Breakables.unit(level, pos).forEach(c -> Breakables.forget(level, c));
            }
            return;
        }
        Breakables.forget(level, pos);
        BlockState s = state.getValue(LAYOUT_FIXED) ? state : shaped(level, pos, state);
        if (fresh && part(s).iy() == 0 && !part(s).window()) {
            s = s.setValue(BOARDS[0], false);
        }
        if (s != state) {
            level.setBlock(pos, s, 2);
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!level.isClientSide && !(now.getBlock() instanceof BarricadeBlock)) {
            Breakables.forget(level, pos);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos from) {
        if (state.getValue(LAYOUT_FIXED)) {   // a deploy's: its X and straps stay as planned
            return state;
        }
        return dir.getAxis() == Direction.Axis.Y || dir.getAxis() == state.getValue(FACING).getClockWise().getAxis()
                ? shaped(level, pos, state) : state;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    /** room for a barricade cell: air, a barricade's straps, or a carpet or the like it takes the place of */
    public static boolean room(BlockState s) {
        return s.isAir() || s.getBlock() instanceof BarricadeBlock && mask(s) == 0 || s.canBeReplaced()
                || s.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock;
    }

    /** a window's barricade: under 3 rows (doors are 3 high, and furniture may stand under a window), or open under its bottom row */
    public static boolean window(BlockGetter level, List<BlockPos> cells) {
        int y0 = cells.stream().mapToInt(BlockPos::getY).min().orElse(0);
        if (cells.stream().mapToInt(BlockPos::getY).max().orElse(0) - y0 < 2) {
            return true;
        }
        for (BlockPos c : cells) {
            if (c.getY() == y0 && !level.getBlockState(c.below()).getCollisionShape(level, c.below()).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** the states a barricade over these cells goes up as (the deploy, and its ghost) */
    public static Map<BlockPos, BlockState> layout(BlockGetter level, List<BlockPos> cells, Direction facing) {
        return planned(Siege.BARRICADE.get().defaultBlockState(), cells, facing, window(level, cells));
    }

    /**
     * The states a barricade over these cells (the room side of an opening, FACING out through it) starts as: each
     * cell's place, a window's (`window`) bottom row with its skirt, a door's without its lowest board, and
     * LAYOUT_FIXED: door or window is settled here once, nothing around it re-shapes or re-classes it later.
     */
    public static Map<BlockPos, BlockState> planned(BlockState base, List<BlockPos> cells, Direction facing, boolean window) {
        Direction u = facing.getClockWise();
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, y0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE;
        for (BlockPos c : cells) {
            int a = c.getX() * u.getStepX() + c.getZ() * u.getStepZ();
            lo = Math.min(lo, a);
            hi = Math.max(hi, a);
            y0 = Math.min(y0, c.getY());
            y1 = Math.max(y1, c.getY());
        }
        Map<BlockPos, BlockState> out = new HashMap<>();
        for (BlockPos c : cells) {
            int ix = c.getX() * u.getStepX() + c.getZ() * u.getStepZ() - lo, iy = c.getY() - y0;
            BlockState s = base.setValue(FACING, facing).setValue(HOLED, false)
                    .setValue(PART, index(hi - lo + 1, y1 - y0 + 1, ix, iy, window)).setValue(LAYOUT_FIXED, true);
            out.put(c, withMask(s, !window && iy == 0 ? 14 : 15));
        }
        return out;
    }
}
