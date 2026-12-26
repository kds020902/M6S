package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.siege.FloorBlock;
import com.portvalkyrie.m6s.siege.FloorJoistsBlock;
import com.portvalkyrie.m6s.siege.Siege;
import com.portvalkyrie.m6s.siege.softwall.SoftFloor;
import com.portvalkyrie.m6s.siege.softwall.SoftFloorLook;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 장선 모델에 남은 마루 조각을 더해 청크 메시에 구움. 조각이 없는 칸은 원래 장선 모델 그대로 */
public final class SoftFloorModel extends BakedModelWrapper<BakedModel> {
    /** 장선 윗날개를 상판 밑으로 내리는 높이: 같은 면에서 겹쳐 깜빡이지 않게 함 */
    private static final float UNDER = 15 / 16f;
    /** 금 단계별 마루 그림 */
    private final TextureAtlasSprite[] boards = new TextureAtlasSprite[4];

    private SoftFloorModel(BakedModel joists, FloorJoistsBlock.Wood wood, Map<ResourceLocation, BakedModel> models) {
        super(joists);
        BlockState whole = Siege.BREAKABLE.get("floor_" + wood.getSerializedName()).get().defaultBlockState();
        for (int i = 0; i < 4; i++) {
            boards[i] = models.get(BlockModelShaper.stateToModelLocation(whole.setValue(FloorBlock.CRACK, i))).getParticleIcon(ModelData.EMPTY);
        }
    }

    static void wrap(Map<ResourceLocation, BakedModel> models) {
        for (BlockState s : Siege.FLOOR_JOISTS.get().getStateDefinition().getPossibleStates()) {
            models.computeIfPresent(BlockModelShaper.stateToModelLocation(s), (k, m) -> new SoftFloorModel(m, s.getValue(FloorJoistsBlock.WOOD), models));
        }
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        SoftFloorLook look = data.get(SoftFloorLook.LOOK);
        if (look == null || state == null) {
            return super.getQuads(state, side, rand, data, type);
        }
        // 부러진 끝 모형은 조각이 대신하므로 빼고 그림
        BlockState bare = state.setValue(BlockStateProperties.NORTH, false).setValue(BlockStateProperties.EAST, false)
                .setValue(BlockStateProperties.SOUTH, false).setValue(BlockStateProperties.WEST, false);
        List<BakedQuad> out = new ArrayList<>();
        for (BakedQuad q : super.getQuads(bare, side, rand, data, type)) {
            BakedQuad low = lowered(q);
            if (low != null) {
                out.add(low);
            }
        }
        if (side == null && (type == null || type == RenderType.solid())) {
            out.addAll(pieces(look, state.getValue(FloorJoistsBlock.AXIS) == Direction.Axis.X));
        }
        return out;
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
        ChunkRenderTypeSet set = super.getRenderTypes(state, rand, data);
        return data.has(SoftFloorLook.LOOK) ? ChunkRenderTypeSet.union(set, ChunkRenderTypeSet.of(RenderType.solid())) : set;
    }

    /** 상판 높이의 꼭짓점을 상판 밑으로 내림. 납작해진 옆면은 버림 */
    @Nullable
    private static BakedQuad lowered(BakedQuad q) {
        int[] v = q.getVertices();
        int n = v.length / 4;
        boolean moved = false, flat = q.getDirection().getAxis().isHorizontal();
        for (int i = 0; i < 4; i++) {
            float y = Float.intBitsToFloat(v[i * n + 1]);
            moved |= y > UNDER + 1e-4f;
            flat &= y > UNDER - 1e-4f;
        }
        if (flat) {
            return null;
        }
        if (!moved) {
            return q;
        }
        v = v.clone();
        for (int i = 0; i < 4; i++) {
            v[i * n + 1] = Float.floatToRawIntBits(Math.min(UNDER, Float.intBitsToFloat(v[i * n + 1])));
        }
        return new BakedQuad(v, q.getTintIndex(), q.getDirection(), q.getSprite(), q.isShade(), q.hasAmbientOcclusion());
    }

    private record Mesh(SoftFloorModel by, List<BakedQuad> quads) {
    }

    private List<BakedQuad> pieces(SoftFloorLook look, boolean alongX) {
        if (look.baked instanceof Mesh m && m.by == this) {
            return m.quads;
        }
        List<BakedQuad> out = new ArrayList<>();
        int n = SoftFloor.Z;
        for (int layer = 0; layer < 2; layer++) {
            float y0 = layer == SoftFloor.TOP ? 15 : 0;
            for (int stage = 0; stage < 4; stage++) {
                boolean[] m = new boolean[n * n];
                for (int i = 0; i < m.length; i++) {
                    m[i] = look.stage(layer, i % n, i / n) == stage;
                }
                for (int[] r : SoftWallCore.rects(m, n)) {
                    quad(out, Direction.UP, r[0] * 2, y0, r[1] * 2, r[2] * 2, y0 + 1, r[3] * 2, boards[stage], alongX);
                    quad(out, Direction.DOWN, r[0] * 2, y0, r[1] * 2, r[2] * 2, y0 + 1, r[3] * 2, boards[stage], alongX);
                }
            }
            // 뜯긴 자리의 단면: 옆 조각이 없는 변만. 칸 끝은 옆 칸을 모르니 늘 그림
            for (int i = 0; i < n * n; i++) {
                int x = i % n, z = i / n, s = look.stage(layer, x, z);
                if (s < 0) {
                    continue;
                }
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int a = x + d.getStepX(), b = z + d.getStepZ();
                    if (a < 0 || a >= n || b < 0 || b >= n || look.stage(layer, a, b) < 0) {
                        quad(out, d, x * 2, y0, z * 2, x * 2 + 2, y0 + 1, z * 2 + 2, boards[s], alongX);
                    }
                }
            }
        }
        List<BakedQuad> done = List.copyOf(out);
        look.baked = new Mesh(this, done);
        return done;
    }

    /** 온전한 마루와 무늬가 이어지게 한 면을 만듦. z를 따라 깔린 마루는 모델이 90도 돌아가 있음 */
    private static void quad(List<BakedQuad> out, Direction d, float x0, float y0, float z0, float x1, float y1, float z1, TextureAtlasSprite sp, boolean alongX) {
        float[][] p = switch (d) {
            case UP -> new float[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
            case DOWN -> new float[][]{{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}};
            case NORTH -> new float[][]{{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}};
            case SOUTH -> new float[][]{{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}};
            case WEST -> new float[][]{{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}};
            default -> new float[][]{{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}};
        };
        QuadBakingVertexConsumer vc = new QuadBakingVertexConsumer(out::add);
        vc.setDirection(d);
        vc.setSprite(sp);
        vc.setShade(true);
        vc.setHasAmbientOcclusion(true);
        for (float[] c : p) {
            float mx = alongX ? c[0] : c[2], mz = alongX ? c[2] : 16 - c[0], u, v;
            if (d == Direction.UP) {
                u = mx;
                v = mz;
            } else if (d == Direction.DOWN) {
                u = mx;
                v = 16 - mz;
            } else {
                u = d.getAxis() == Direction.Axis.X ? c[2] : c[0];
                v = 16 - c[1];
            }
            vc.vertex(c[0] / 16, c[1] / 16, c[2] / 16).color(255, 255, 255, 255).uv(sp.getU(u), sp.getV(v)).uv2(0)
                    .normal(d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
        }
    }
}
