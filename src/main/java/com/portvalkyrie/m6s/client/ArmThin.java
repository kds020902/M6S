package com.portvalkyrie.m6s.client;

import com.google.common.collect.ImmutableList;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.M6SClientConfig;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Slim-width arms for everyone (the user, 2026-11-17: "slim 수준"). A wide player model's four arm parts (arm and
 * sleeve, both sides) get their one cube swapped for a {@link ThinCube} that draws the very same cube, the same skin
 * texture, squeezed across the arm from 4 px to 3 px (the sleeve with it, from 4.5 to 3.5); depth (4 px), length and
 * the pivots are left alone, so every pose of every mod still turns it the same way, and the hitbox is not touched.
 * <p>
 * Where it narrows:
 * <ul>
 * <li>on the body (third person, First Person's own body, the inventory figure): the side against the body stays, the
 * outer side comes in 1 px, exactly where the slim model's arm is; the model's {@code slim} flag is set with it, so
 * vanilla's translateToHand puts held items (and TaCZ's third-person gun, which goes through it) half a pixel in, as
 * it does for slim skins;</li>
 * <li>in a first-person hand pass (vanilla's and TaCZ's arms through PlayerRenderer.renderHand, mixin/ArmThinHandMixin;
 * M6S's own bare arms, DeployClient.arm): both sides come in half a pixel, around the wide hand's middle, so the
 * hand's middle stays where every grip (TaCZ's righthand_pos/lefthand_pos, M6S's gadgets) was fitted to it.</li>
 * </ul>
 * A slim skin's model already has 3 px cubes and is left as it is (no second narrowing). The swap is made when the
 * renderers are built (AddLayers, every resource reload) and checked again before each player is drawn, so a
 * renderer made some other way gets it too; turning {@code slimArms} off in m6s-client.toml puts the original cubes
 * and flag back on the next draw. Embeddium draws plain cubes its own fast way but hands any subclass back to
 * Cube.compile, which is where this draws. If a resource pack gave the player a CEM model (none is active) whose arm
 * is not a single 4 px cube, that part is left alone.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, value = Dist.CLIENT)
public final class ArmThin {
    /** the wide arm's width and the slim one's, px */
    static final float WIDE = 4f, SLIM = 3f;
    /** vanilla's sleeve layer: CubeDeformation(0.25) around the arm's box */
    static final float SLEEVE_GROW = 0.25f;

    /** ModelPart.cubes, PlayerModel.slim (runtime names); null if this game has no such field: then nothing is narrowed */
    private static final Field CUBES = field(ModelPart.class, "f_104212_");
    private static final Field SLIM_FLAG = field(PlayerModel.class, "f_103380_");

    private static Field field(Class<?> owner, String srg) {
        try {
            return ObfuscationReflectionHelper.findField(owner, srg);
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("M6S: no {}.{}; player arms left at their width", owner.getSimpleName(), srg);
            return null;
        }
    }

    /** models narrowed now, with what was there before (each part's cube list, the slim flag) */
    private static final Map<PlayerModel<?>, Saved> THINNED = Collections.synchronizedMap(new WeakHashMap<>());
    /** models looked at and found slim (or not a single-cube arm): nothing to do */
    private static final Set<PlayerModel<?>> LEFT = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));
    private static int handPass;

    private record Saved(Map<ModelPart, List<ModelPart.Cube>> cubes, boolean slim) {
    }

    private ArmThin() {
    }

    // ------------------------------------------------------------------ the hand pass

    /** a first-person arm is being drawn: the narrowing is about the hand's middle (see the class comment) */
    public static void beginHand() {
        handPass++;
    }

    public static void endHand() {
        if (handPass > 0) {
            handPass--;
        }
    }

    static boolean handPass() {
        return handPass > 0;
    }

    /** a frame starts with no hand pass open (a draw that threw cannot leave the arms centred for good) */
    @SubscribeEvent
    public static void onFrame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            handPass = 0;
        }
    }

    // ------------------------------------------------------------------ the models

    /** the renderers have just been (re)built: the wide skins' models narrowed */
    public static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (String skin : event.getSkins()) {
            LivingEntityRenderer<?, ?> r = event.getSkin(skin);
            if (r != null && r.getModel() instanceof PlayerModel<?> m) {
                ensure(m);
            }
        }
    }

    /** before every player's draw: a renderer that was not in AddLayers, or the setting changed */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        ensure(event.getRenderer().getModel());
    }

    /** the model narrowed if the setting is on and it is a wide one; put back if the setting is off */
    public static void ensure(PlayerModel<?> m) {
        if (m == null || CUBES == null || SLIM_FLAG == null) {
            return;
        }
        boolean on = M6SClientConfig.slimArms();
        Saved saved = THINNED.get(m);
        if (saved != null) {
            if (!on) {
                restore(m, saved);
            }
            return;
        }
        if (!on || LEFT.contains(m)) {
            return;
        }
        try {
            if (!wide(m.rightArm) || !wide(m.leftArm)) {
                LEFT.add(m);      // a slim skin's model (3 px already), or something else's arm
                return;
            }
            Map<ModelPart, List<ModelPart.Cube>> before = new IdentityHashMap<>();
            thin(m.rightArm, true, 0, before);
            thin(m.leftArm, false, 0, before);
            thin(m.rightSleeve, true, SLEEVE_GROW, before);
            thin(m.leftSleeve, false, SLEEVE_GROW, before);
            boolean slim = SLIM_FLAG.getBoolean(m);
            SLIM_FLAG.setBoolean(m, true);       // translateToHand: held items as for a slim arm
            THINNED.put(m, new Saved(before, slim));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LEFT.add(m);
            com.mojang.logging.LogUtils.getLogger().warn("M6S: player arms left at their width ({})", e.toString());
        }
    }

    /** narrowed now (by this): its arms are slim-shaped */
    public static boolean thinned(PlayerModel<?> m) {
        return m != null && THINNED.containsKey(m);
    }

    /** the arm on the body is 3 px, its hand's middle half a pixel in from the wide one's: a slim skin, or narrowed here */
    public static boolean slimShaped(PlayerModel<?> m) {
        if (m == null) {
            return false;
        }
        if (thinned(m)) {
            return true;
        }
        if (SLIM_FLAG == null) {
            return false;
        }
        try {
            return SLIM_FLAG.getBoolean(m);
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean wide(ModelPart part) throws IllegalAccessException {
        List<ModelPart.Cube> cubes = (List<ModelPart.Cube>) CUBES.get(part);
        return cubes.size() == 1 && !(cubes.get(0) instanceof ThinCube) && Math.abs(cubes.get(0).maxX - cubes.get(0).minX - WIDE) < 1e-3f;
    }

    @SuppressWarnings("unchecked")
    private static void thin(ModelPart part, boolean right, float grow, Map<ModelPart, List<ModelPart.Cube>> before) throws IllegalAccessException {
        List<ModelPart.Cube> was = (List<ModelPart.Cube>) CUBES.get(part);
        List<ModelPart.Cube> now = new ArrayList<>(was.size());
        for (ModelPart.Cube c : was) {
            now.add(Math.abs(c.maxX - c.minX - WIDE) < 1e-3f && !(c instanceof ThinCube) ? new ThinCube(c, right, grow) : c);
        }
        before.put(part, was);
        CUBES.set(part, ImmutableList.copyOf(now));
    }

    private static void restore(PlayerModel<?> m, Saved saved) {
        try {
            for (Map.Entry<ModelPart, List<ModelPart.Cube>> e : saved.cubes().entrySet()) {
                CUBES.set(e.getKey(), e.getValue());
            }
            SLIM_FLAG.setBoolean(m, saved.slim());
        } catch (ReflectiveOperationException e) {
            com.mojang.logging.LogUtils.getLogger().warn("M6S: could not put the player arms back ({})", e.toString());
        }
        THINNED.remove(m);
    }

    // ------------------------------------------------------------------ the cube

    /**
     * The original cube drawn through a squeeze across the arm (model x): x' = fixed + s (x - fixed). s takes the
     * cube's drawn width (the box plus its grow on both sides) 1 px narrower; fixed is the side against the body
     * (outside a hand pass) or the box's middle (in one). The texture goes with the vertices, so the whole 4 px
     * skin strip is on the 3 px face; the side faces keep their size. The normals are left as they are: a squeeze along
     * x does not turn the faces of an axis-aligned box. Its own box (minX..maxX, used by stuck arrows) is the slim one.
     */
    static final class ThinCube extends ModelPart.Cube {
        private static final ThreadLocal<PoseStack> SCRATCH = ThreadLocal.withInitial(PoseStack::new);
        final ModelPart.Cube original;
        /** across the arm, model px */
        final float scale, edge, middle;

        ThinCube(ModelPart.Cube c, boolean right, float grow) {
            super(0, 0, right ? c.minX + (WIDE - SLIM) : c.minX, c.minY, c.minZ, SLIM, c.maxY - c.minY, c.maxZ - c.minZ,
                    0, 0, 0, false, 64, 64, EnumSet.noneOf(Direction.class));
            this.original = c;
            float drawn = c.maxX - c.minX + 2 * grow;
            this.scale = (drawn - (WIDE - SLIM)) / drawn;
            this.edge = right ? c.maxX + grow : c.minX - grow;
            this.middle = (c.minX + c.maxX) / 2;
        }

        float fixed() {
            return handPass() ? middle : edge;
        }

        @Override
        public void compile(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, float r, float g, float b, float a) {
            PoseStack.Pose squeezed = SCRATCH.get().last();
            squeezed.pose().set(pose.pose()).translate(fixed() * (1 - scale) / 16f, 0, 0).scale(scale, 1, 1);
            squeezed.normal().set(pose.normal());
            original.compile(squeezed, consumer, light, overlay, r, g, b, a);
        }
    }
}
