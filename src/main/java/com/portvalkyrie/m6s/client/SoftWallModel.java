package com.portvalkyrie.m6s.client;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlock;
import com.portvalkyrie.m6s.siege.softwall.SoftWallLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ChunkRenderTypeSet;
import net.minecraftforge.client.model.IDynamicBakedModel;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.geometry.IGeometryBakingContext;
import net.minecraftforge.client.model.geometry.IGeometryLoader;
import net.minecraftforge.client.model.geometry.IUnbakedGeometry;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** 소프트월을 청크 메시에 굽는 모델. 벽이 바뀐 칸만 면을 새로 만들고, 그 뒤로는 일반 블록처럼 그려짐 */
@Mod.EventBusSubscriber(modid = "m6s", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SoftWallModel implements IUnbakedGeometry<SoftWallModel> {
    static final IGeometryLoader<SoftWallModel> LOADER = new IGeometryLoader<>() {
        @Override
        public SoftWallModel read(JsonObject json, JsonDeserializationContext ctx) {
            return new SoftWallModel();
        }
    };

    @Override
    public BakedModel bake(IGeometryBakingContext ctx, ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState state,
                           ItemOverrides overrides, ResourceLocation id) {
        return new Baked(SoftWallRenderer.Skin.of(r -> sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS, r))));
    }

    /** 옆 칸 강철이 바뀐 벽을 틱 끝에 다시 굽게 함 */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Minecraft.getInstance().level != null) {
            SoftWallLook.settle(Minecraft.getInstance().level);
        }
    }

    private record Mesh(Baked by, List<BakedQuad> wall, List<BakedQuad> cracks) {
    }

    static final class Baked implements IDynamicBakedModel {
        private final SoftWallRenderer.Skin skin;
        /** 블록 엔티티 자료가 없을 때 쓸 온전한 벽 */
        private final Map<BlockState, SoftWallLook> whole = new ConcurrentHashMap<>();

        Baked(SoftWallRenderer.Skin skin) {
            this.skin = skin;
        }

        private Mesh mesh(BlockState state, ModelData data) {
            SoftWallLook look = data.get(SoftWallLook.LOOK);
            if (look == null) {
                look = whole.computeIfAbsent(state, SoftWallLook::whole);
            }
            if (look.baked instanceof Mesh m && m.by == this) {
                return m;
            }
            Mesh m = new Mesh(this, SoftWallRenderer.bake(look, skin), SoftWallRenderer.bakeCracks(look, skin));
            look.baked = m;
            return m;
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
            if (side != null || state == null || !(state.getBlock() instanceof PilotDrywallBlock)) {
                return List.of();
            }
            Mesh m = mesh(state, data);
            if (type == null) {
                List<BakedQuad> all = new java.util.ArrayList<>(m.wall);
                all.addAll(m.cracks);
                return all;
            }
            return type == RenderType.solid() ? m.wall : type == RenderType.cutout() ? m.cracks : List.of();
        }

        @Override
        public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
            SoftWallLook look = data.get(SoftWallLook.LOOK);
            return look == null || look.cracks.isEmpty() ? ChunkRenderTypeSet.of(RenderType.solid()) : ChunkRenderTypeSet.of(RenderType.solid(), RenderType.cutout());
        }

        @Override
        public boolean useAmbientOcclusion() {
            return false;       // 전과 같이 모서리 음영 없이 그림
        }

        @Override
        public boolean isGui3d() {
            return true;
        }

        @Override
        public boolean usesBlockLight() {
            return true;
        }

        @Override
        public boolean isCustomRenderer() {
            return false;
        }

        @Override
        public TextureAtlasSprite getParticleIcon() {
            return skin.paint();
        }

        @Override
        public ItemOverrides getOverrides() {
            return ItemOverrides.EMPTY;
        }
    }
}
