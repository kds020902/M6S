package com.portvalkyrie.m6s.client.mesh;

import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The converted meshes, read from assets/m6s/meshes/NAME.m6mesh the first time each is asked for and kept until the
 * resources are reloaded (F3+T, a resource pack): {@code Meshes.get("shield")}. A mesh that is missing or broken is
 * logged once and comes back as an empty one, so nothing that draws it has to check.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class Meshes {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Map<String, Mesh> LOADED = new HashMap<>();

    private Meshes() {
    }

    public static Mesh get(String name) {
        Mesh m = LOADED.get(name);
        if (m == null) {
            m = load(name);
            LOADED.put(name, m);
        }
        return m;
    }

    @SubscribeEvent
    public static void onReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> LOADED.clear());
    }

    private static Mesh load(String name) {
        ResourceLocation id = new ResourceLocation(M6S.MODID, "meshes/" + name + ".m6mesh");
        ResourceManager manager = Minecraft.getInstance().getResourceManager();
        try {
            Optional<Resource> res = manager.getResource(id);
            if (res.isEmpty()) {
                throw new IOException("no such file");
            }
            try (InputStream in = res.get().open()) {
                return read(id, ByteBuffer.wrap(in.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN));
            }
        } catch (IOException | RuntimeException e) {
            LOG.error("m6s: mesh {} could not be read: {}", id, e.toString());
            return new Mesh(id, new Mesh.Material[0], new Mesh.Part[0], Map.of(), new Vector3f(), new Vector3f());
        }
    }

    private static String str(ByteBuffer b) {
        byte[] s = new byte[b.getShort() & 0xFFFF];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }

    private static Vector3f vec(ByteBuffer b) {
        return new Vector3f(b.getFloat(), b.getFloat(), b.getFloat());
    }

    /** tools/make_mesh_assets.py's format, version 1 (its header comment has the layout) */
    private static Mesh read(ResourceLocation id, ByteBuffer b) throws IOException {
        if (b.get() != 'M' || b.get() != '6' || b.get() != 'M' || b.get() != 'S' || b.getShort() != 1) {
            throw new IOException("not an m6mesh of version 1");
        }
        Mesh.Material[] materials = new Mesh.Material[b.getShort() & 0xFFFF];
        for (int i = 0; i < materials.length; i++) {
            String tex = str(b);
            int mode = b.get();                                          // 0 cutout, 1 translucent, 2 not drawn
            boolean translucent = mode == 1, doubleSided = b.get() != 0;
            float r = (b.get() & 0xFF) / 255f, g = (b.get() & 0xFF) / 255f, bl = (b.get() & 0xFF) / 255f, a = (b.get() & 0xFF) / 255f;
            ResourceLocation texture = tex.isEmpty() ? MeshRenderTypes.WHITE : new ResourceLocation(tex);
            MeshTexture.ensure(texture);
            materials[i] = new Mesh.Material(texture, translucent, mode == 2, doubleSided, r, g, bl, a);
        }
        Mesh.Part[] parts = new Mesh.Part[b.getShort() & 0xFFFF];
        for (int i = 0; i < parts.length; i++) {
            String name = str(b);
            int parent = b.getShort();
            Vector3f pivot = vec(b), axis = vec(b);
            Mesh.Batch[] batches = new Mesh.Batch[b.getShort() & 0xFFFF];
            for (int j = 0; j < batches.length; j++) {
                int material = b.getShort() & 0xFFFF, vertices = b.getInt(), indices = b.getInt();
                if (material >= materials.length || vertices < 0 || indices < 0 || indices % 3 != 0) {
                    throw new IOException("a broken batch in part " + name);
                }
                int at = b.position();
                b.position(at + vertices * Mesh.STRIDE * 4);
                float[] corners = new float[indices * Mesh.STRIDE];      // unindexed: the draw is one pass over it
                for (int k = 0; k < indices; k++) {
                    int v = b.getInt();
                    if (v < 0 || v >= vertices) {
                        throw new IOException("an index out of its batch in part " + name);
                    }
                    for (int f = 0; f < Mesh.STRIDE; f++) {
                        corners[k * Mesh.STRIDE + f] = b.getFloat(at + (v * Mesh.STRIDE + f) * 4);
                    }
                }
                batches[j] = new Mesh.Batch(material, corners);
            }
            parts[i] = new Mesh.Part(name, parent, pivot, axis, batches);
        }
        Map<String, Vector3f> points = new HashMap<>();
        for (int i = b.getShort() & 0xFFFF; i > 0; i--) {
            String name = str(b);
            b.getShort();                                                // the part it rides on: the model's for now
            points.put(name, vec(b));
        }
        return new Mesh(id, materials, parts, points, vec(b), vec(b));
    }
}
