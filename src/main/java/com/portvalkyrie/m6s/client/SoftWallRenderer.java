package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.ReinforcedWallBlock;
import com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlock;
import com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlockEntity;
import com.portvalkyrie.m6s.siege.softwall.SoftWall;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * The pilot soft wall drawn (2026-11-17): the very boxes its collision is made of (SoftWallCore.boxes, close 0, cached by
 * the block entity per record version), every face of each: the drywall's painted faces (and the cased free end) in its
 * texture, the cuts through it a shade darker (the gypsum), the studs and plates in pale lumber. Textures are laid by world
 * position so they run on across boxes and blocks.
 * <b>2026-12-26:</b> 매 프레임 블록 엔티티로 그리지 않고, 벽이 바뀔 때만 청크 메시에 한 번 구움 (client/SoftWallModel).
 * 해상도(8 x 8)와 모양은 그대로임. 블랙 미러가 지나는 칸({@link #drawCut})만 전처럼 그림.
 * <p>
 * <b>The steel (walls2, section 6).</b> A reinforced pilot wall wears the APPROVED Siege-style reinforced wall, not a plain
 * plate: tools/make_pilot_reinforced_assets.py derives pilot_reinforced_[part]_[side] (the slats as a plate 1/16 deep plus
 * every rail, clamp, hinge plate, brass head and base of the defenders' face, unchanged) and pilot_reinforced_tips_* (the
 * anchors' crosses and tips, moved onto the thin wall's attacker face) from reinforced_wall_*; the rams and levers are
 * reinforced_ram_* themselves. Each block's PART / SIDE / RAM is worked out exactly as ReinforcedWallBlock.shaped does for a
 * run of steel (a run here: pilot walls of the same axis with their steel on the same side), turned to the defenders' side
 * as the blockstate turns it, and moved 5/16 into the cell so the models' z = 0 plane is the steel's outer face (n 5, or 11
 * on the other side): the device keeps its size, only its contact plane moves. Where the wall's end is trimmed (a corner)
 * the panel's edge rail moves in to the trim whole and the other quads are clipped there (positions and uvs cut together,
 * nothing squashed), and the plate's cut end is capped.
 * The models' plate has no back face (it lay on a full wall block): wallres2 (2026-11-26) draws the steel box's face
 * toward the drywall in the slats, so the plate is seen through the drywall's holes from the attackers' side (before,
 * nothing was: the room behind showed through and only the rails' thin sides were drawn).
 * The tips are drawn only while the attacker's drywall of that block is whole. Steel a hard breach has holed is drawn box
 * by box in the same slats and edge (never the joists' steel). The quads are kept with the block's
 * SoftWallLook and made again when it or the baked model (a resource reload) changes.
 */
public final class SoftWallRenderer {
    private static final List<ResourceLocation> MODELS = new ArrayList<>();
    /** the band at a cell's end along the wall holding a panel's edge rail (reinforced_wall_*: rails at 0.8..1.6 and 14.4..15.2) */
    private static final float EDGE = 2.5f / 16;
    private static final ResourceLocation RAM_MID_CENTER = add("reinforced_ram_mid_center"), RAM_MID_EDGE = add("reinforced_ram_mid_edge"),
            RAM_SEAM_CENTER = add("reinforced_ram_seam_center"), RAM_SEAM_EDGE = add("reinforced_ram_seam_edge");

    static {
        for (ReinforcedWallBlock.Part part : ReinforcedWallBlock.Part.values()) {
            for (ReinforcedWallBlock.Side side : ReinforcedWallBlock.Side.values()) {
                add(face(part, side, false));
                add(face(part, side, true));
            }
        }
    }

    private static ResourceLocation add(String name) {
        ResourceLocation id = new ResourceLocation(M6S.MODID, "block/" + name);
        MODELS.add(id);
        return id;
    }

    private static String face(ReinforcedWallBlock.Part part, ReinforcedWallBlock.Side side, boolean tips) {
        return "pilot_reinforced_" + (tips ? "tips_" : "") + part.getSerializedName() + "_" + side.getSerializedName();
    }

    /** baked on their own (ClientSetup.registerModels): no block's state uses them */
    public static List<ResourceLocation> models() {
        return MODELS;
    }

    private static TextureAtlasSprite sprite(ResourceLocation id) {
        return Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(id);
    }

    /** one placed (and maybe cut) quad of a baked model: x y z u v per corner (block-local, atlas uv), its turned direction */
    private record Poly(float[] v, Direction dir, boolean shade, TextureAtlasSprite sprite) {
    }

    /** 굽는 데 쓰는 그림 */
    record Skin(TextureAtlasSprite paint, TextureAtlasSprite wood, TextureAtlasSprite slats, TextureAtlasSprite edge, TextureAtlasSprite[] cracks) {
        static Skin of(java.util.function.Function<ResourceLocation, TextureAtlasSprite> at) {
            TextureAtlasSprite[] c = new TextureAtlasSprite[4];
            for (int i = 1; i < 4; i++) {
                c[i] = at.apply(new ResourceLocation("minecraft", "block/destroy_stage_" + (i * 3 - 1)));
            }
            return new Skin(at.apply(new ResourceLocation(M6S.MODID, "block/drywall_white_0")), at.apply(new ResourceLocation("minecraft", "block/stripped_birch_log")),
                    at.apply(new ResourceLocation(M6S.MODID, "block/reinforced_slats_bm_m")), at.apply(new ResourceLocation(M6S.MODID, "block/reinforced_edge")), c);
        }
    }

    /** 벽 한 칸의 면을 구움: 상자마다 여섯 면, 온전한 강철은 보강벽 모델. 방향 음영은 청크가 입히므로 재질 명암만 넣음 */
    static List<BakedQuad> bake(SoftWallLook look, Skin skin) {
        List<BakedQuad> out = new ArrayList<>();
        QuadBakingVertexConsumer vc = new QuadBakingVertexConsumer(out::add);
        vc.setHasAmbientOcclusion(false);
        Matrix4f pose = new Matrix4f();
        Matrix3f normal = new Matrix3f();
        SoftWallCore.Layout L = look.layout;
        boolean model = look.steel != null;
        for (int[] b : look.boxes) {
            int mat = b[SoftWallCore.BMAT];
            int nAxisB = b[SoftWallCore.BAXIS] == 0 ? 2 : 0;
            for (Direction d : Direction.values()) {
                int axis = d.getAxis() == Direction.Axis.X ? 0 : d.getAxis() == Direction.Axis.Y ? 1 : 2;
                boolean positive = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
                if (mat == SoftWallCore.MAT_STEEL && model && !(axis == nAxisB && positive == (look.side == 1))) {
                    continue;    // the reinforced wall's own model draws the steel's outer face and edges (below); its back is drawn here
                }
                TextureAtlasSprite sp;
                float tint;
                if (mat == SoftWallCore.MAT_STEEL) {     // steel a hard breach has holed: its slats out, its edge elsewhere; the back of whole steel: slats
                    sp = axis == nAxisB && (positive == (look.side == 2) || model) ? skin.slats : skin.edge;
                    tint = 1f;
                } else {
                    boolean painted = SoftWallCore.painted(L, b, axis, positive);
                    sp = painted ? skin.paint : mat == SoftWallCore.MAT_SURF ? skin.paint : skin.wood;
                    tint = painted ? 1f : mat == SoftWallCore.MAT_SURF ? 0.80f : mat == SoftWallCore.MAT_PLATE ? 0.82f : 1f;
                }
                vc.setDirection(d);
                vc.setShade(true);
                vc.setSprite(sp);
                face(vc, pose, normal, d, b, sp, tint, 0);
            }
        }
        if (model) {
            for (Poly p : steel(L, look.steel, skin.edge)) {
                vc.setDirection(p.dir());
                vc.setShade(p.shade());
                vc.setSprite(p.sprite());
                emit(vc, pose, normal, p, 1f, 0);
            }
        }
        return List.copyOf(out);
    }

    /** the 8 x 8 zones' crack stages (walls2): the vanilla crack marks on the zone's outer face */
    static List<BakedQuad> bakeCracks(SoftWallLook look, Skin skin) {
        List<BakedQuad> out = new ArrayList<>();
        QuadBakingVertexConsumer vc = new QuadBakingVertexConsumer(out::add);
        vc.setHasAmbientOcclusion(false);
        vc.setShade(true);
        for (int[] c : look.cracks) {
            vc.setDirection(crackDir(c));
            vc.setSprite(skin.cracks[c[6]]);
            crack(vc, new Matrix4f(), new Matrix3f(), c, skin.cracks[c[6]], 1f, 0);
        }
        return List.copyOf(out);
    }

    /**
     * 블랙 미러의 창이 지나는 얇은 벽 칸 (client/MirrorRenderer가 부름): 그 칸에 남은 벽을 위의 render와 같은 재질로
     * 그리되 창 자리는 비운다 (BlackMirrorBlockEntity.pieces: 충돌 모양과 같은 상자). 창을 내며 생긴 자른 면은 그리지
     * 않는다(거울의 금속 안감이 그 자리를 덮음). 강철은 판으로만 그린다: 레일·램 모델은 창에 걸리므로 이 칸에서는 뺀다.
     */
    static void drawCut(Level level, com.portvalkyrie.m6s.siege.BlackMirrorBlockEntity be, PoseStack ps, MultiBufferSource buffers, int light) {
        SoftWallCore.Layout L = PilotDrywallBlock.layout(be.host());
        int steelSide = be.softRecord().steel;
        TextureAtlasSprite paint = sprite(new ResourceLocation(M6S.MODID, "block/drywall_white_0"));
        TextureAtlasSprite wood = sprite(new ResourceLocation("minecraft", "block/stripped_birch_log"));
        TextureAtlasSprite slats = sprite(new ResourceLocation(M6S.MODID, "block/reinforced_slats_bm_m"));
        TextureAtlasSprite edge = sprite(new ResourceLocation(M6S.MODID, "block/reinforced_edge"));
        VertexConsumer vc = buffers.getBuffer(RenderType.solid());
        Matrix4f pose = ps.last().pose();
        Matrix3f normal = ps.last().normal();
        for (SoftWallCore.Piece p : be.pieces()) {
            int[] b = p.src;
            int mat = b[SoftWallCore.BMAT];
            int nAxisB = b[SoftWallCore.BAXIS] == 0 ? 2 : 0;
            for (Direction d : Direction.values()) {
                int axis = d.getAxis() == Direction.Axis.X ? 0 : d.getAxis() == Direction.Axis.Y ? 1 : 2;
                boolean positive = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
                if (p.cutFace(axis, positive)) {
                    continue;
                }
                TextureAtlasSprite sp;
                float tint;
                if (mat == SoftWallCore.MAT_STEEL) {     // 구멍 난 강철과 같은 방식: 바깥 면은 슬랫, 나머지는 테두리
                    sp = axis == nAxisB && positive == (steelSide == 2) ? slats : edge;
                    tint = 1f;
                } else {
                    boolean painted = SoftWallCore.painted(L, b, axis, positive);
                    sp = painted ? paint : mat == SoftWallCore.MAT_SURF ? paint : wood;
                    tint = painted ? 1f : mat == SoftWallCore.MAT_SURF ? 0.80f : mat == SoftWallCore.MAT_PLATE ? 0.82f : 1f;
                }
                face(vc, pose, normal, d, (float) p.x0, (float) p.y0, (float) p.z0, (float) p.x1, (float) p.y1, (float) p.z1, sp,
                        tint * level.getShade(d, true), light);
            }
        }
        List<int[]> cracks = be.cracks();          // 창에 걸치지 않는 금 자국만
        if (!cracks.isEmpty()) {
            VertexConsumer cv = buffers.getBuffer(RenderType.cutout());
            for (int[] c : cracks) {
                crack(cv, pose, normal, c, sprite(new ResourceLocation("minecraft", "block/destroy_stage_" + (c[6] * 3 - 1))),
                        level.getShade(crackDir(c), true), light);
            }
        }
    }

    /** the outward direction of a crack mark's face (SoftWallCore.cracks: the panel's axis, the face's sign along n) */
    private static Direction crackDir(int[] c) {
        boolean along = c[7] == 0;      // a panel along x: its faces look along z
        return along ? (c[8] < 0 ? Direction.NORTH : Direction.SOUTH) : (c[8] < 0 ? Direction.WEST : Direction.EAST);
    }

    /** a crack mark: a quad a hair off the zone's outer face, its texture laid by world position like the drywall's */
    private static void crack(VertexConsumer vc, Matrix4f pose, Matrix3f normal, int[] c, TextureAtlasSprite sp, float shade, int light) {
        Direction d = crackDir(c);
        float off = 0.0015f * c[8];
        float x0 = c[0] / 16f, y0 = c[1] / 16f, z0 = c[2] / 16f, x1 = c[3] / 16f, y1 = c[4] / 16f, z1 = c[5] / 16f;
        float[][] q;
        if (d.getAxis() == Direction.Axis.Z) {
            float z = z0 + off;
            q = d == Direction.NORTH ? new float[][]{{x0, y0, z}, {x0, y1, z}, {x1, y1, z}, {x1, y0, z}}
                    : new float[][]{{x0, y0, z}, {x1, y0, z}, {x1, y1, z}, {x0, y1, z}};
        } else {
            float x = x0 + off;
            q = d == Direction.WEST ? new float[][]{{x, y0, z0}, {x, y0, z1}, {x, y1, z1}, {x, y1, z0}}
                    : new float[][]{{x, y0, z0}, {x, y1, z0}, {x, y1, z1}, {x, y0, z1}};
        }
        for (float[] p : q) {
            float u = d.getAxis() == Direction.Axis.Z ? p[0] : p[2], v = 1 - p[1];
            vc.vertex(pose, p[0], p[1], p[2]).color(shade, shade, shade, 1f).uv(sp.getU(u * 16), sp.getV(v * 16)).uv2(light)
                    .normal(normal, d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
        }
    }

    // ---------------------------------------------------------------- the reinforced wall on the steel

    private static List<Poly> steel(SoftWallCore.Layout L, SoftWallLook.Steel s, TextureAtlasSprite edge) {
        Minecraft mc = Minecraft.getInstance();
        int axis = L.axis, side = s.side(), u0 = L.u0(0), u1 = L.u1(0);
        Direction facing = PilotDrywallBlock.dirs(axis)[side + 1];      // the defenders' side
        List<Poly> out = new ArrayList<>();
        int k = (facing.get2DDataValue() - Direction.NORTH.get2DDataValue()) & 3;     // quarter turns clockwise from north
        float inset = (SoftWallCore.N0 - SoftWallCore.ST) / (float) SoftWallCore.G;      // 5/16: the cell's face to the steel's face
        float lo16 = u0 > 0 ? u0 / (float) SoftWallCore.G : Float.NEGATIVE_INFINITY;
        float hi16 = u1 < SoftWallCore.G ? u1 / (float) SoftWallCore.G : Float.POSITIVE_INFINITY;
        int uIdx = axis == 0 ? 0 : 2;
        place(out, mc.getModelManager().getModel(new ResourceLocation(M6S.MODID, "block/" + face(s.part(), s.panel(), false))), k, facing, inset, uIdx, lo16, hi16);
        if (s.tips()) {
            place(out, mc.getModelManager().getModel(new ResourceLocation(M6S.MODID, "block/" + face(s.part(), s.panel(), true))), k, facing, inset, uIdx, lo16, hi16);
        }
        if (s.ram()) {
            ResourceLocation r = s.height() % 2 == 1 ? (s.seam() ? RAM_SEAM_CENTER : RAM_MID_CENTER) : (s.seam() ? RAM_SEAM_EDGE : RAM_MID_EDGE);
            place(out, mc.getModelManager().getModel(r), k, facing, inset, uIdx, lo16, hi16);
        }
        // a trimmed end (a corner): the plate's cut end capped in its edge
        float n0 = (side == 2 ? SoftWallCore.N1 : SoftWallCore.N0 - SoftWallCore.ST) / (float) SoftWallCore.G;
        float n1 = n0 + SoftWallCore.ST / (float) SoftWallCore.G;
        if (u0 > 0) {
            out.add(cap(axis, lo16, n0, n1, false, edge));
        }
        if (u1 < SoftWallCore.G) {
            out.add(cap(axis, hi16, n0, n1, true, edge));
        }
        return out;
    }

    /**
     * What this renderer draws for a block entity (wallres diagnostics, client/SoftWallDebugClient): nothing (and why), or
     * its boxes and crack marks and how its steel is drawn (the reinforced wall's model, laid out from the run of steel
     * round it, or the holed steel box by box).
     */
    public static String describe(PilotDrywallBlockEntity be) {
        Level level = be.getLevel();
        if (level == null || be.isRemoved()) {
            return "renderer: nothing (removed)";
        }
        BlockPos pos = be.getBlockPos();
        if (level.getBlockEntity(pos) != be) {
            return "renderer: nothing (not the level's block entity here)";
        }
        BlockState s = level.getBlockState(pos);
        if (!SoftWall.is(s)) {
            return "renderer: nothing (not a pilot wall state)";
        }
        SoftWallLook look = be.look();
        if (look.boxes.isEmpty()) {
            return "renderer: nothing (no boxes left)";
        }
        SoftWallLook.Steel st = look.steel;
        String steel = look.side == 0 ? "no steel" : st == null ? "steel holed: drawn box by box"
                : String.format(java.util.Locale.ROOT, "reinforced model %s/%s run %d+1+%d along, %d below %d above%s%s", st.part().getSerializedName(),
                st.panel().getSerializedName(), st.lo(), st.hi(), st.below(), st.above(), st.ram() ? ", ram+lever" + (st.seam() ? " on the seam (reaches the next cell)" : "") : "", st.tips() ? ", tips" : "");
        return "renderer: chunk mesh, " + look.boxes.size() + " boxes, " + look.cracks.size() + " crack marks (vanilla destroy_stage 2/5/8 on 2x2-pixel zones, cutout), " + steel;
    }

    /**
     * A baked model's quads turned k quarter turns clockwise about the cell's vertical middle (as a blockstate's y turns
     * it), moved `inset` toward the cell's middle against `facing`, then cut to lo..hi along world axis uIdx (0 x, 2 z).
     */
    private static void place(List<Poly> out, BakedModel m, int k, Direction facing, float inset, int uIdx, float lo, float hi) {
        RandomSource rand = RandomSource.create(42L);
        List<BakedQuad> quads = new ArrayList<>(m.getQuads(null, null, rand));
        for (Direction d : Direction.values()) {
            quads.addAll(m.getQuads(null, d, rand));
        }
        float tx = -facing.getStepX() * inset, tz = -facing.getStepZ() * inset;
        for (BakedQuad q : quads) {
            int[] data = q.getVertices();
            int stride = data.length / 4;
            float[][] poly = new float[4][];
            for (int i = 0; i < 4; i++) {
                int o = i * stride;
                float x = Float.intBitsToFloat(data[o]), y = Float.intBitsToFloat(data[o + 1]), z = Float.intBitsToFloat(data[o + 2]);
                float u = Float.intBitsToFloat(data[o + 4]), v = Float.intBitsToFloat(data[o + 5]);
                float[] r = turn(x, z, k);
                poly[i] = new float[]{r[0] + tx, y, r[1] + tz, u, v};
            }
            // a trimmed end keeps the panel's edge: what lies in the cell's last EDGE (the rails down the panel's outer
            // edge, their faces) moves in to the trim whole; everything else is cut there
            float umin = Float.POSITIVE_INFINITY, umax = Float.NEGATIVE_INFINITY;
            for (float[] p : poly) {
                umin = Math.min(umin, p[uIdx]);
                umax = Math.max(umax, p[uIdx]);
            }
            float shift = !Float.isInfinite(lo) && umax <= EDGE + 1e-5f ? lo : !Float.isInfinite(hi) && umin >= 1 - EDGE - 1e-5f ? hi - 1 : 0;
            if (shift != 0) {
                for (float[] p : poly) {
                    p[uIdx] += shift;
                }
            }
            float[][] cut = clip(clip(poly, uIdx, lo, true), uIdx, hi, false);
            if (cut.length < 3) {
                continue;
            }
            Direction dir = turn(q.getDirection(), k);
            for (int i = 1; i + 1 < cut.length; i += 2) {      // a fan of quads (a rectangle cut by a plane stays one)
                float[] a = cut[0], b = cut[i], c = cut[i + 1], d = i + 2 < cut.length ? cut[i + 2] : cut[i + 1];
                out.add(new Poly(concat(a, b, c, d), dir, q.isShade(), q.getSprite()));
            }
        }
    }

    /** (x, z) of a point of the cell turned k quarter turns clockwise seen from above (north -> east -> south -> west) */
    private static float[] turn(float x, float z, int k) {
        return switch (k) {
            case 1 -> new float[]{1 - z, x};
            case 2 -> new float[]{1 - x, 1 - z};
            case 3 -> new float[]{z, 1 - x};
            default -> new float[]{x, z};
        };
    }

    private static Direction turn(Direction d, int k) {
        return d.getAxis() == Direction.Axis.Y ? d : Direction.from2DDataValue((d.get2DDataValue() + k) & 3);
    }

    /** the polygon's part on the kept side of the plane coordinate idx = bound (keepAbove: >= bound), its uv cut with it */
    private static float[][] clip(float[][] in, int idx, float bound, boolean keepAbove) {
        if (Float.isInfinite(bound)) {
            return in;
        }
        List<float[]> out = new ArrayList<>();
        float eps = 1e-5f;
        for (int i = 0; i < in.length; i++) {
            float[] a = in[i], b = in[(i + 1) % in.length];
            float da = keepAbove ? a[idx] - bound : bound - a[idx], db = keepAbove ? b[idx] - bound : bound - b[idx];
            boolean ina = da >= -eps, inb = db >= -eps;
            if (ina) {
                out.add(a);
            }
            if (ina != inb) {
                float t = da / (da - db);
                float[] p = new float[a.length];
                for (int j = 0; j < a.length; j++) {
                    p[j] = a[j] + (b[j] - a[j]) * t;
                }
                p[idx] = bound;
                out.add(p);
            }
        }
        return out.toArray(new float[0][]);
    }

    private static float[] concat(float[]... ps) {
        float[] v = new float[20];
        for (int i = 0; i < 4; i++) {
            System.arraycopy(ps[i], 0, v, i * 5, 5);
        }
        return v;
    }

    /** the cut end of the steel plate at u (blocks): a face across the plate looking along +u when positive, else -u */
    private static Poly cap(int axis, float u, float n0, float n1, boolean positive, TextureAtlasSprite sp) {
        float ua = sp.getU(0), ub = sp.getU(16 * (n1 - n0)), va = sp.getV(0), vb = sp.getV(16);
        float[][] q;
        Direction dir;
        if (axis == 0) {      // the plate runs along x: its end is a face across z at x = u
            dir = positive ? Direction.EAST : Direction.WEST;
            q = positive ? new float[][]{{u, 0, n0, ua, vb}, {u, 1, n0, ua, va}, {u, 1, n1, ub, va}, {u, 0, n1, ub, vb}}
                    : new float[][]{{u, 0, n0, ua, vb}, {u, 0, n1, ub, vb}, {u, 1, n1, ub, va}, {u, 1, n0, ua, va}};
        } else {              // along z: its end is a face across x at z = u
            dir = positive ? Direction.SOUTH : Direction.NORTH;
            q = positive ? new float[][]{{n0, 0, u, ua, vb}, {n1, 0, u, ub, vb}, {n1, 1, u, ub, va}, {n0, 1, u, ua, va}}
                    : new float[][]{{n0, 0, u, ua, vb}, {n0, 1, u, ua, va}, {n1, 1, u, ub, va}, {n1, 0, u, ub, vb}};
        }
        return new Poly(concat(q[0], q[1], q[2], q[3]), dir, true, sp);
    }

    private static void emit(VertexConsumer vc, Matrix4f pose, Matrix3f normal, Poly p, float shade, int light) {
        float[] v = p.v();
        Direction d = p.dir();
        for (int i = 0; i < 4; i++) {
            int o = i * 5;
            vc.vertex(pose, v[o], v[o + 1], v[o + 2]).color(shade, shade, shade, 1f).uv(v[o + 3], v[o + 4]).uv2(light)
                    .normal(normal, d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
        }
    }

    // ---------------------------------------------------------------- the boxes

    /** face d of box b (cells), counter-clockwise from outside, its texture by its position in the block */
    private static void face(VertexConsumer vc, Matrix4f pose, Matrix3f normal, Direction d, int[] b, TextureAtlasSprite sp, float shade, int light) {
        face(vc, pose, normal, d, b[0] / 16f, b[1] / 16f, b[2] / 16f, b[3] / 16f, b[4] / 16f, b[5] / 16f, sp, shade, light);
    }

    /** 같은 면을 블록 단위 좌표로 (창에 잘린 조각: drawCut) */
    private static void face(VertexConsumer vc, Matrix4f pose, Matrix3f normal, Direction d, float x0, float y0, float z0, float x1, float y1, float z1,
                             TextureAtlasSprite sp, float shade, int light) {
        float[][] q = switch (d) {
            case DOWN -> new float[][]{{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}};
            case UP -> new float[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
            case NORTH -> new float[][]{{x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}};
            case SOUTH -> new float[][]{{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
            case WEST -> new float[][]{{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}};
            case EAST -> new float[][]{{x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}};
        };
        for (float[] p : q) {
            float u, v;
            switch (d.getAxis()) {
                case X -> {
                    u = p[2];
                    v = 1 - p[1];
                }
                case Z -> {
                    u = p[0];
                    v = 1 - p[1];
                }
                default -> {
                    u = p[0];
                    v = p[2];
                }
            }
            vc.vertex(pose, p[0], p[1], p[2]).color(shade, shade, shade, 1f).uv(sp.getU(u * 16), sp.getV(v * 16)).uv2(light)
                    .normal(normal, d.getStepX(), d.getStepY(), d.getStepZ()).endVertex();
        }
    }
}
