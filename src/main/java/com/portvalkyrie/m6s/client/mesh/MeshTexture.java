package com.portvalkyrie.m6s.client.mesh;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

/**
 * A mesh's texture: the PNG at its full size (1024, 2048 px: far more than the screen shows of it at a few blocks),
 * so it is uploaded with a mipmap chain and filtered, unlike vanilla's entity textures (nearest, no mipmaps), which
 * would crawl and sparkle at that size. Registered with the texture manager under the PNG's own location, so the render
 * types (MeshRenderTypes) find it there and a resource reload loads it again (TextureManager reloads what it holds).
 */
public final class MeshTexture extends AbstractTexture {
    private static final Set<ResourceLocation> KNOWN = new HashSet<>();
    private final ResourceLocation location;

    private MeshTexture(ResourceLocation location) {
        this.location = location;
    }

    /** this texture is a MeshTexture from now on (the first call registers and loads it) */
    public static void ensure(ResourceLocation location) {
        if (KNOWN.add(location)) {
            Minecraft.getInstance().getTextureManager().register(location, new MeshTexture(location));
        }
    }

    @Override
    public void load(ResourceManager manager) throws IOException {
        NativeImage image;
        try (InputStream in = manager.open(location)) {
            image = NativeImage.read(in);
        }
        if (RenderSystem.isOnRenderThreadOrInit()) {
            upload(image);
        } else {
            RenderSystem.recordRenderCall(() -> upload(image));
        }
    }

    private void upload(NativeImage image) {
        try (image) {
            int w = image.getWidth(), h = image.getHeight();
            int levels = Math.min(Mth.log2(Math.min(w, h)), 6);       // down to 1/64: a 2048 px sheet ends at 32 px
            TextureUtil.prepareImage(getId(), levels, w, h);
            image.upload(0, 0, 0, 0, 0, w, h, true, false, levels > 0, false);
            if (levels > 0) {
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            }
        }
    }
}
