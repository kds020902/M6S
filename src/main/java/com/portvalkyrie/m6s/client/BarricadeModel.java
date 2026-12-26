package com.portvalkyrie.m6s.client;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.portvalkyrie.m6s.siege.BarricadeBlock;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.geometry.IGeometryBakingContext;
import net.minecraftforge.client.model.geometry.IGeometryLoader;
import net.minecraftforge.client.model.geometry.IUnbakedGeometry;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * 바리케이드 모델: 판자·X 표시·고정띠 조각을 상태에 맞게 골라 그림.
 * 조건은 멀티파트 블록스테이트와 같은 형식이지만, 상태가 수만 개라 미리 만들지 않고 처음 그릴 때 고름 (로딩 시간 절약).
 */
public record BarricadeModel(List<Piece> pieces) implements IUnbakedGeometry<BarricadeModel> {
    /** 조각 하나와 그릴 조건. holed는 상관없으면 null, board는 -1 */
    record Piece(ResourceLocation model, int y, Direction facing, int board, @Nullable Boolean holed, @Nullable BitSet parts) {
        boolean fits(BlockState s) {
            return s.getValue(BarricadeBlock.FACING) == facing && (board < 0 || s.getValue(BarricadeBlock.BOARDS[board]))
                    && (holed == null || s.getValue(BarricadeBlock.HOLED).equals(holed)) && (parts == null || parts.get(s.getValue(BarricadeBlock.PART)));
        }
    }

    static final IGeometryLoader<BarricadeModel> LOADER = new IGeometryLoader<>() {
        @Override
        public BarricadeModel read(JsonObject json, JsonDeserializationContext ctx) {
            List<Piece> out = new ArrayList<>();
            for (JsonElement e : json.getAsJsonArray("pieces")) {
                JsonObject when = e.getAsJsonObject().getAsJsonObject("when"), apply = e.getAsJsonObject().getAsJsonObject("apply");
                int board = -1;
                for (int k = 0; k < 4; k++) {
                    board = when.has("b" + k) ? k : board;
                }
                BitSet parts = null;
                if (when.has("part")) {
                    parts = new BitSet();
                    for (String p : when.get("part").getAsString().split("\\|")) {
                        parts.set(Integer.parseInt(p));
                    }
                }
                out.add(new Piece(new ResourceLocation(apply.get("model").getAsString()), apply.has("y") ? apply.get("y").getAsInt() : 0,
                        Direction.byName(when.get("facing").getAsString()), board, when.has("holed") ? when.get("holed").getAsString().equals("true") : null, parts));
            }
            return new BarricadeModel(out);
        }
    };

    @Override
    public void resolveParents(Function<ResourceLocation, UnbakedModel> models, IGeometryBakingContext ctx) {
        pieces.stream().map(Piece::model).distinct().forEach(m -> models.apply(m).resolveParents(models));
    }

    @Override
    public BakedModel bake(IGeometryBakingContext ctx, ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState state,
                           ItemOverrides overrides, ResourceLocation id) {
        BakedModel[] baked = new BakedModel[pieces.size()];
        for (int i = 0; i < baked.length; i++) {
            baked[i] = baker.bake(pieces.get(i).model, BlockModelRotation.by(0, pieces.get(i).y), sprites);
        }
        return new Baked(pieces, baked);
    }

    static final class Baked extends BakedModelWrapper<BakedModel> {
        private final List<Piece> pieces;
        private final BakedModel[] baked;
        /** 상태별로 고른 조각 */
        private final Map<BlockState, List<BakedModel>> cache = new ConcurrentHashMap<>();

        Baked(List<Piece> pieces, BakedModel[] baked) {
            super(baked[0]);
            this.pieces = pieces;
            this.baked = baked;
        }

        private List<BakedModel> pick(BlockState s) {
            List<BakedModel> out = new ArrayList<>();
            for (int i = 0; i < baked.length; i++) {
                if (pieces.get(i).fits(s)) {
                    out.add(baked[i]);
                }
            }
            return List.copyOf(out);
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
            return getQuads(state, side, rand, ModelData.EMPTY, null);
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
            if (state == null || !(state.getBlock() instanceof BarricadeBlock) || type != null && type != RenderType.cutout()) {
                return List.of();
            }
            List<BakedQuad> out = new ArrayList<>();
            for (BakedModel m : cache.computeIfAbsent(state, this::pick)) {
                out.addAll(m.getQuads(state, side, rand, ModelData.EMPTY, type));
            }
            return out;
        }

        @Override
        public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
            return ChunkRenderTypeSet.of(RenderType.cutout());
        }
    }
}
