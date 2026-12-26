package com.portvalkyrie.m6s.client;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.portvalkyrie.m6s.siege.DroneHoleBlock;
import com.portvalkyrie.m6s.siege.DroneHoleBlockEntity;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
import net.minecraft.client.renderer.block.model.BlockFaceUV;
import net.minecraft.client.renderer.block.model.FaceBakery;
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
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** 드론 구멍 모델: 금속 틀과 통로는 json(base)대로, 벽 부분은 따라갈 블록의 면 그림으로 그림 */
public record DroneHoleModel(ResourceLocation base) implements IUnbakedGeometry<DroneHoleModel> {
    static final IGeometryLoader<DroneHoleModel> LOADER = new IGeometryLoader<>() {
        @Override
        public DroneHoleModel read(JsonObject json, JsonDeserializationContext ctx) {
            return new DroneHoleModel(new ResourceLocation(json.get("base").getAsString()));
        }
    };

    @Override
    public void resolveParents(Function<ResourceLocation, UnbakedModel> models, IGeometryBakingContext ctx) {
        models.apply(base).resolveParents(models);
    }

    @Override
    public BakedModel bake(IGeometryBakingContext ctx, ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState state,
                           ItemOverrides overrides, ResourceLocation id) {
        return new Baked(baker.bake(base, state, sprites));
    }

    static final class Baked extends BakedModelWrapper<BakedModel> {
        private static final FaceBakery BAKERY = new FaceBakery();
        private static final ResourceLocation ID = new ResourceLocation("m6s", "drone_hole");

        private record Key(BlockState state, BlockState wall) {
        }

        /** 상태·벽 종류별로 구운 면. 0~5는 칸 경계의 면(방향 순서), 6은 안쪽 면 */
        private final Map<Key, List<List<BakedQuad>>> cache = new ConcurrentHashMap<>();

        Baked(BakedModel frame) {
            super(frame);
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
            return getQuads(state, side, rand, ModelData.EMPTY, null);
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
            BlockState wall = data.get(DroneHoleBlockEntity.CAMO);
            Key key = new Key(state == null ? Siege.DRONE_HOLE.get().defaultBlockState() : state, wall == null ? DroneHoleBlockEntity.plain() : wall);
            List<BakedQuad> walls = cache.computeIfAbsent(key, Baked::walls).get(side == null ? 6 : side.ordinal());
            List<BakedQuad> frame = originalModel.getQuads(state, side, rand, ModelData.EMPTY, type);
            if (frame.isEmpty()) {
                return walls;
            }
            List<BakedQuad> out = new ArrayList<>(frame);
            out.addAll(walls);
            return out;
        }

        @Override
        public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
            return ChunkRenderTypeSet.of(RenderType.solid());
        }

        /** 얇은 석고벽은 모서리 음영 없이 그려지므로 구멍도 맞춤 */
        @Override
        public boolean useAmbientOcclusion(BlockState state, RenderType type) {
            return !state.getValue(DroneHoleBlock.THIN) && super.useAmbientOcclusion(state, type);
        }

        @Override
        public TextureAtlasSprite getParticleIcon(ModelData data) {
            BlockState wall = data.get(DroneHoleBlockEntity.CAMO);
            return wall == null ? getParticleIcon() : Minecraft.getInstance().getBlockRenderer().getBlockModel(wall).getParticleIcon(ModelData.EMPTY);
        }

        private static List<List<BakedQuad>> walls(Key k) {
            BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(k.wall);
            boolean x = k.state.getValue(DroneHoleBlock.AXIS) == Direction.Axis.X, thin = k.state.getValue(DroneHoleBlock.THIN);
            float n0 = thin ? DroneHoleBlock.THIN_FROM : 0, n1 = thin ? DroneHoleBlock.THIN_TO : 16;
            float l = DroneHoleBlock.LEFT, r = DroneHoleBlock.RIGHT, t = DroneHoleBlock.TOP;
            float[][] boxes = {{0, t, 16, 16}, {0, 0, l, t}, {r, 0, 16, t}};
            List<List<BakedQuad>> out = new ArrayList<>();
            for (int i = 0; i < 7; i++) {
                out.add(new ArrayList<>());
            }
            RandomSource rand = RandomSource.create(42);
            for (Direction d : Direction.values()) {
                List<BakedQuad> faces = model.getQuads(k.wall, d, rand, ModelData.EMPTY, null);
                TextureAtlasSprite sprite = faces.isEmpty() ? model.getParticleIcon(ModelData.EMPTY) : faces.get(0).getSprite();
                for (float[] b : boxes) {
                    Vector3f from = x ? new Vector3f(b[0], b[1], n0) : new Vector3f(n0, b[1], b[0]);
                    Vector3f to = x ? new Vector3f(b[2], b[3], n1) : new Vector3f(n1, b[3], b[2]);
                    Vector3f at = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? to : from;
                    float edge = (float) d.getAxis().choose(at.x, at.y, at.z);
                    boolean through = d.getAxis() == (x ? Direction.Axis.Z : Direction.Axis.X), border = edge == 0 || edge == 16;
                    if (!through && !border) {
                        continue;       // 구멍 안쪽 면은 통로 그림이 덮음, 칸막이끼리 맞닿은 면도 안 그림
                    }
                    BlockElementFace face = new BlockElementFace(null, -1, "", new BlockFaceUV(uv(d, from, to, thin), 0));
                    out.get(border ? d.ordinal() : 6).add(BAKERY.bakeQuad(from, to, face, sprite, d, BlockModelRotation.X0_Y0, null, true, ID));
                }
            }
            return out;
        }

        /** 칸 안의 위치 그대로 그림을 입혀 옆 벽과 무늬가 이어지게 함. 얇은 석고벽은 북·동쪽도 뒤집지 않음 (SoftWallRenderer와 같게) */
        private static float[] uv(Direction d, Vector3f a, Vector3f b, boolean thin) {
            if (thin && d == Direction.NORTH) {
                return new float[]{b.x, 16 - b.y, a.x, 16 - a.y};
            }
            if (thin && d == Direction.EAST) {
                return new float[]{b.z, 16 - b.y, a.z, 16 - a.y};
            }
            return switch (d) {
                case DOWN -> new float[]{a.x, 16 - b.z, b.x, 16 - a.z};
                case UP -> new float[]{a.x, a.z, b.x, b.z};
                case NORTH -> new float[]{16 - b.x, 16 - b.y, 16 - a.x, 16 - a.y};
                case SOUTH -> new float[]{a.x, 16 - b.y, b.x, 16 - a.y};
                case WEST -> new float[]{a.z, 16 - b.y, b.z, 16 - a.y};
                case EAST -> new float[]{16 - b.z, 16 - b.y, 16 - a.z, 16 - a.y};
            };
        }
    }
}
