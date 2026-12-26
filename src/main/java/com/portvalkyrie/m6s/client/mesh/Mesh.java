package com.portvalkyrie.m6s.client.mesh;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

import java.util.Map;

/**
 * An original triangle mesh as tools/make_mesh_assets.py wrote it (assets/m6s/meshes/NAME.m6mesh): its parts (the
 * pieces that can move, each with its pivot and hinge axis), their triangles with the source's own normals and UVs,
 * its materials (each a texture at the source's size) and its named points (grips and the like). Blocks, the model's
 * +z its back, the origin on the floor under its middle (tools/MESH_PIPELINE.md). Read once (Meshes) and never changed.
 */
public final class Mesh {
    /** how many floats a corner takes in {@link Batch#corners}: x y z, nx ny nz, u v */
    public static final int STRIDE = 8;

    public static final class Material {
        public final ResourceLocation texture;
        public final boolean translucent, doubleSided;
        /** in the file and not drawn (the converter's mode HIDDEN: a helper shape of the source that is no part of the thing) */
        public final boolean hidden;
        /** the tint (white for a textured material), 0..1 */
        public final float r, g, b, a;
        /** what it is drawn with, and its see-through twin for a ghost of the mesh */
        public final RenderType type, ghost;

        Material(ResourceLocation texture, boolean translucent, boolean hidden, boolean doubleSided, float r, float g, float b, float a) {
            this.texture = texture;
            this.hidden = hidden;
            this.translucent = translucent;
            this.doubleSided = doubleSided;
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
            this.type = translucent ? MeshRenderTypes.translucent(texture) : MeshRenderTypes.cutout(texture, !doubleSided);
            this.ghost = MeshRenderTypes.translucent(texture);
        }

        /**
         * An opaque, two-sided material of `texture` (a mesh texture, MeshTexture), white: one drawn in place of one of a
         * mesh's own at draw time (MeshRenderer's `swap`; the deployable shield's broken glass), the file untouched.
         */
        public static Material opaque(ResourceLocation texture) {
            MeshTexture.ensure(texture);
            return new Material(texture, false, false, true, 1f, 1f, 1f, 1f);
        }
    }

    /** one material's triangles of one part: three corners each, STRIDE floats a corner */
    public static final class Batch {
        public final int material;
        public final float[] corners;

        Batch(int material, float[] corners) {
            this.material = material;
            this.corners = corners;
        }

        public int triangles() {
            return corners.length / (3 * STRIDE);
        }
    }

    public static final class Part {
        public final String name;
        /** the part this one rides on, or -1 */
        public final int parent;
        public final Vector3f pivot, axis;
        public final Batch[] batches;

        Part(String name, int parent, Vector3f pivot, Vector3f axis, Batch[] batches) {
            this.name = name;
            this.parent = parent;
            this.pivot = pivot;
            this.axis = axis;
            this.batches = batches;
        }
    }

    public final ResourceLocation id;
    public final Material[] materials;
    public final Part[] parts;
    private final Map<String, Vector3f> points;
    public final Vector3f min, max;

    Mesh(ResourceLocation id, Material[] materials, Part[] parts, Map<String, Vector3f> points, Vector3f min, Vector3f max) {
        this.id = id;
        this.materials = materials;
        this.parts = parts;
        this.points = points;
        this.min = min;
        this.max = max;
    }

    /** a named point of the model (blocks, model space); the origin when the mesh has none of that name */
    public Vector3f point(String name) {
        Vector3f p = points.get(name);
        return p == null ? new Vector3f() : p;
    }

    /** the index of the part called `name`, or -1 */
    public int part(String name) {
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].name.equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public int triangles() {
        int n = 0;
        for (Part p : parts) {
            for (Batch b : p.batches) {
                n += b.triangles();
            }
        }
        return n;
    }
}
