package com.portvalkyrie.m6s.client.mesh;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * What a mesh is drawn with: vanilla's entity render types (the entity cutout and translucent shaders, the lightmap,
 * the overlay, quads) with one difference, the texture is filtered and mipmapped (MeshTexture). They are the same
 * shader shards vanilla's own entityCutout and entityTranslucent use, so whatever replaces those programs (Oculus with a
 * shader pack) replaces these too, and the vertex format is the plain entity one every buffer backend knows.
 */
public final class MeshRenderTypes extends RenderType {
    /** the texture of an untextured material: its tint is its colour */
    public static final ResourceLocation WHITE = new ResourceLocation(M6S.MODID, "textures/mesh/white.png");
    private static final Map<ResourceLocation, RenderType> CUTOUT = new HashMap<>(), CUTOUT_CULL = new HashMap<>(), TRANSLUCENT = new HashMap<>();

    private MeshRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    /** opaque where the texture's alpha is 0.1 or more; cull: one sided (its back faces are not drawn) */
    public static RenderType cutout(ResourceLocation texture, boolean cull) {
        return (cull ? CUTOUT_CULL : CUTOUT).computeIfAbsent(texture, t -> create(cull ? "m6s_mesh_cutout_cull" : "m6s_mesh_cutout",
                DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, true, false, CompositeState.builder()
                        .setShaderState(cull ? RENDERTYPE_ENTITY_CUTOUT_SHADER : RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER)
                        .setTextureState(new TextureStateShard(t, true, true))
                        .setTransparencyState(NO_TRANSPARENCY)
                        .setCullState(cull ? CULL : NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .createCompositeState(true)));
    }

    /** blended by the texture's alpha times the tint's: glass, and a ghost of a whole mesh */
    public static RenderType translucent(ResourceLocation texture) {
        return TRANSLUCENT.computeIfAbsent(texture, t -> create("m6s_mesh_translucent", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                256, true, true, CompositeState.builder()
                        .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(new TextureStateShard(t, true, true))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .createCompositeState(true)));
    }
}
