package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.client.mesh.Mesh;
import com.portvalkyrie.m6s.client.mesh.MeshRenderer;
import com.portvalkyrie.m6s.client.mesh.Meshes;
import com.portvalkyrie.m6s.net.KitMessage;
import com.portvalkyrie.m6s.siege.ArmorPackEntity;
import com.portvalkyrie.m6s.siege.ArmorPlates;
import com.portvalkyrie.m6s.siege.GadgetItem;
import com.portvalkyrie.m6s.siege.Kona;
import com.portvalkyrie.m6s.siege.KonaEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rook's armour pack and Thunderbird's Kona station on the client (2026-11-16), for every player in sight: each is
 * its original mesh the whole way (assets/m6s/meshes/rook_armor_pack.m6mesh, kona_station.m6mesh; tools/MESH_PIPELINE.md),
 * in the hands from the moment its item is the one held (the item has no model in a hand), carried to the floor, and
 * from then on drawn by its entity (client/KitRenderer) in the very pose the hands left it in. Nothing is scaled,
 * nothing is drawn twice, and no other model stands in for either. Where each is at each tick: client/KitAnim.
 * <ul>
 *   <li>carried: {@link #CARRIED}; a see-through one shows its carrier where it would go down;</li>
 *   <li>set down: {@link #UNITS}, read from the item's own use (as SetClient reads the jammer's): let go early, it
 *   comes back into the hands; held to the end, it stays where it is until the real entity has arrived;</li>
 *   <li>a plate taken from a pack: {@link #TAKES}, by the server's word (KitMessage). The mesh has TWO plates in the
 *   bag, not five: the bag shows two while two or more are left, one with one left, none when empty, and the one
 *   taken is the top one of those, lifted out as it is. How many are left is the number in the prompt;</li>
 *   <li>a station taken up: {@link #PICKS} (the hands go to it; it does not move), then {@link #LIFTS} once the server
 *   has taken it (up into the hands, and down out of view unless its item is now the one held).</li>
 * </ul>
 * The hands: our own first-person arms are drawn on the points of the mesh they hold ({@link #contact}); other viewers
 * see the arms aimed at the same points (SetClient.hands / contact hand these on to KitClientExtensions.SET).
 * Also here: the station's coming-back-up clip (bound to the station, stopped with it), and the line that says what a
 * pack or a station one looks at has left.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class KitClient {
    static final String PACK_MESH = "rook_armor_pack", KONA_MESH = "kona_station";
    /** ticks a finished set-down's unit waits for the real entity */
    private static final int LINGER = 10;
    /** our own first-person hands: this far to their own side of the point they hold (SetClient.HAND_SPREAD's reason) */
    private static final float HAND_SPREAD = 0.12f;
    /** the last ticks of a station's cooldown its coming-back-up clip covers (the clip is 5 s) */
    private static final int COMING_UP = 100;

    private enum Kind { CARRY, SET, TAKE, PICK, LIFT }

    /** one being set down: by whom, where it goes, how far the hold is */
    private static final class Unit {
        final int player;
        final boolean kona;
        final Vec3 spot;
        float k, yaw;
        long stoppedAt = -1;
        boolean done;

        Unit(int player, boolean kona, Vec3 spot) {
            this.player = player;
            this.kona = kona;
            this.spot = spot;
        }

        int total() {
            return kona ? GadgetItem.KONA_HOLD : GadgetItem.PACK_HOLD;
        }
    }

    /** a hold only the server times: a plate being taken (pack), or a station being taken up (kona) */
    private static final class Hold {
        final long start;
        final ArmorPackEntity pack;
        final KonaEntity kona;
        /** the plate that is lifted: its part of the pack's mesh, and its middle there */
        final int part;
        final Vector3f centre;
        long endedAt = -1;
        float endedK;
        boolean done;

        Hold(long start, ArmorPackEntity pack, KonaEntity kona, int part, Vector3f centre) {
            this.start = start;
            this.pack = pack;
            this.kona = kona;
            this.part = part;
            this.centre = centre;
        }

        int total() {
            return pack != null ? ArmorPlates.TAKE : Kona.PICK;
        }
    }

    /** a station the server has just taken up: from where it stood into its taker's hands */
    private record Lift(Vec3 spot, float yaw, long start, int picker, boolean swap) {
    }

    /** one thing with hands on it, worked out for a frame */
    private static final class Ctx {
        Kind kind;
        boolean kona;
        float k, hands, lid, release;
        /** the mesh's pose; for a plate being taken: the plate's own middle and turn */
        final ShieldAnim.Pose pose = new ShieldAnim.Pose();
        /** a plate being taken: the pack's pose, and how far the two hands are apart on the plate */
        ShieldAnim.Pose pack;
        Hold hold;
        /** a station taken from its front: the hands on the other grips (0..1 back to the carry's own) */
        float swap;

        /** a point of the mesh (blocks, its own space) in the world */
        Vec3 at(ShieldAnim.Pose p, float x, float y, float z) {
            Vector3f v = p.rot.transform(new Vector3f(x, y, z));
            return new Vec3(p.x + v.x, p.y + v.y, p.z + v.z);
        }

        Vec3 at(ShieldAnim.Pose p, Vector3f m) {
            return at(p, m.x, m.y, m.z);
        }
    }

    private static final Map<Integer, Unit> UNITS = new HashMap<>();
    private static final Map<Integer, Hold> TAKES = new HashMap<>(), PICKS = new HashMap<>();
    private static final List<Lift> LIFTS = new ArrayList<>();
    /** who has one of the two in the hands (its item is the one held), and the game time it came up into them */
    private static final Map<Integer, Long> CARRIED = new HashMap<>();
    private static final Set<ArmorPackEntity> PACKS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<KonaEntity> KONAS = Collections.newSetFromMap(new IdentityHashMap<>());
    /** the stations whose coming-back-up clip is playing, by entity id */
    private static final Map<Integer, ComingUp> COMING = new HashMap<>();
    private static final Matrix4f VIEW = new Matrix4f(), PROJ = new Matrix4f();
    private static Vec3 viewCam = Vec3.ZERO;
    private static long viewAt = -1;
    private static boolean lowering;
    /** the look-at line, kept while it fades */
    private static Component status;
    private static float statusAlpha;
    private static final HoldGauge.Fade FADE = new HoldGauge.Fade();

    private KitClient() {
    }

    static Mesh mesh(boolean kona) {
        return Meshes.get(kona ? KONA_MESH : PACK_MESH);
    }

    // ---------------------------------------------------------------- what an entity holds and does

    private static GadgetItem kit(ItemStack stack) {
        return stack.getItem() instanceof GadgetItem g && g.meshKit() ? g : null;
    }

    /** the pack or the station this entity has in the hands (the item in the main hand, or the one being set down from), or null */
    private static GadgetItem held(Entity e) {
        if (!(e instanceof LivingEntity l) || !l.isAlive()) {
            return null;
        }
        GadgetItem g = l.isUsingItem() ? kit(l.getUseItem()) : null;
        return g != null ? g : kit(l.getMainHandItem());
    }

    /** the one this entity is setting down by holding the use key, or null */
    private static GadgetItem setting(LivingEntity e) {
        return e.isUsingItem() ? kit(e.getUseItem()) : null;
    }

    private static boolean own(Entity e) {
        Minecraft mc = Minecraft.getInstance();
        return e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
    }

    /** our own first-person hands are up for this entity (SetClient.drawsHands, FirstPersonCompat) */
    static boolean active(Entity e) {
        int id = e.getId();
        if (UNITS.containsKey(id) || TAKES.containsKey(id) || PICKS.containsKey(id) || CARRIED.containsKey(id)) {
            return true;
        }
        for (Lift l : LIFTS) {
            if (l.picker == id) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- the server's word

    public static void message(KitMessage m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        Entity target = mc.level.getEntity(m.target());
        switch (m.action()) {
            case KitMessage.TAKE -> {
                if (target instanceof ArmorPackEntity pack && mc.level.getEntity(m.player()) instanceof LivingEntity) {
                    Mesh mesh = mesh(false);
                    String name = pack.plates() >= 2 ? "plate_a" : "plate_b";       // the top one of those the bag shows
                    TAKES.put(m.player(), new Hold(now, pack, null, mesh.part(name), new Vector3f(mesh.point(name))));
                } else {
                    TAKES.remove(m.player());
                }
            }
            case KitMessage.PICK -> {
                if (target instanceof KonaEntity kona && mc.level.getEntity(m.player()) instanceof LivingEntity) {
                    PICKS.put(m.player(), new Hold(now, null, kona, -1, new Vector3f()));
                } else {
                    PICKS.remove(m.player());
                }
            }
            case KitMessage.TAKE_CANCEL, KitMessage.TAKE_DONE, KitMessage.PICK_CANCEL -> {
                Hold h = (m.action() == KitMessage.PICK_CANCEL ? PICKS : TAKES).get(m.player());
                if (h != null && h.endedAt < 0) {
                    h.endedK = Math.min(h.total(), now - h.start);
                    h.endedAt = now;
                    h.done = m.action() == KitMessage.TAKE_DONE;
                }
            }
            case KitMessage.PICK_DONE -> {
                PICKS.remove(m.player());
                Entity taker = mc.level.getEntity(m.player());
                Vec3 spot = new Vec3(m.x(), m.y(), m.z());
                boolean swap = taker != null && swapped(taker, KitAnim.stand(new ShieldAnim.Pose(), spot, m.yaw()));
                LIFTS.add(new Lift(spot, m.yaw(), now, taker == null ? -1 : m.player(), swap));
            }
            default -> {
            }
        }
    }

    /** the station stands with its left grip on the taker's right (they are at its front): each hand takes the grip on its own side */
    private static boolean swapped(Entity taker, ShieldAnim.Pose stand) {
        float r = taker.getYRot() * Mth.DEG_TO_RAD;
        Vector3f right = stand.rot.transform(new Vector3f(1, 0, 0));       // the mesh's +x in the world
        return right.x * -Mth.cos(r) + right.z * -Mth.sin(r) < 0;           // against the taker's own right (-cos, -sin)
    }

    // ---------------------------------------------------------------- each tick

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof ArmorPackEntity p) {
            PACKS.add(p);
        } else if (event.getEntity() instanceof KonaEntity k) {
            KONAS.add(k);
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            PACKS.remove(event.getEntity());
            KONAS.remove(event.getEntity());
        }
    }

    private static void clear() {
        UNITS.clear();
        TAKES.clear();
        PICKS.clear();
        LIFTS.clear();
        CARRIED.clear();
        Minecraft mc = Minecraft.getInstance();
        COMING.values().forEach(mc.getSoundManager()::stop);
        COMING.clear();
        viewAt = -1;
        status = null;
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
            PACKS.clear();
            KONAS.clear();
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            UNITS.clear();
            TAKES.clear();
            PICKS.clear();
            LIFTS.clear();
            CARRIED.clear();
            COMING.clear();               // the sound engine has stopped everything with the world
            viewAt = -1;
            return;
        }
        long now = mc.level.getGameTime();
        for (Player p : mc.level.players()) {
            GadgetItem g = setting(p);
            Unit u = UNITS.get(p.getId());
            if (g != null) {
                boolean kona = g.type() == GadgetItem.Type.KONA;
                if (u == null || u.stoppedAt >= 0 || u.kona != kona) {     // a new hold: its spot is pinned now
                    u = unit(mc, p, kona);
                    if (u == null) {
                        UNITS.remove(p.getId());
                        continue;
                    }
                    UNITS.put(p.getId(), u);
                }
                u.k = g.holdTicks() - p.getUseItemRemainingTicks();
                u.yaw = p.getYRot();                                       // as the server will turn it (its placer's yaw at the end)
            } else if (u != null && u.stoppedAt < 0) {
                u.stoppedAt = now;
                u.done = u.k >= u.total() - 2;                             // held to the end, not let go
            }
        }
        UNITS.values().removeIf(u -> !(mc.level.getEntity(u.player) instanceof LivingEntity)
                || u.stoppedAt >= 0 && (now < u.stoppedAt || (u.done ? now - u.stoppedAt > LINGER || arrived(u) : now - u.stoppedAt >= KitAnim.RETURN)));
        for (Map<Integer, Hold> holds : List.of(TAKES, PICKS)) {
            holds.entrySet().removeIf(en -> {
                Hold h = en.getValue();
                if (!(mc.level.getEntity(en.getKey()) instanceof LivingEntity) || now < h.start || now - h.start > h.total() + 40) {
                    return true;
                }
                if (h.endedAt < 0) {
                    return h.pack != null ? h.pack.isRemoved() : h.kona.isRemoved();     // gone under the hands (its stop is on its way)
                }
                return h.done || now - h.endedAt >= KitAnim.RETURN;
            });
        }
        LIFTS.removeIf(l -> now < l.start || now - l.start >= KitAnim.LIFT_TICKS
                || now - l.start >= KitAnim.LIFT && (l.picker < 0 || isKona(held(mc.level.getEntity(l.picker)))));
        // who carries one: it comes up into the hands when its item is taken out, and again after anything else the hands did
        CARRIED.keySet().removeIf(id -> held(mc.level.getEntity(id)) == null);
        for (Player p : mc.level.players()) {
            if (held(p) == null) {
                continue;
            }
            int id = p.getId();
            Unit u = UNITS.get(id);
            boolean busy = TAKES.containsKey(id) || PICKS.containsKey(id) || u != null && u.stoppedAt >= 0 && u.done;
            boolean lifting = false;
            for (Lift l : LIFTS) {
                lifting |= l.picker == id;
            }
            if (lifting) {
                CARRIED.put(id, now - 100);                                // it came straight from the floor: up already
            } else if (busy || !CARRIED.containsKey(id)) {
                CARRIED.put(id, now + (busy ? 1 : 0));
            }
        }
        comingUp(mc, now);
        look(mc);
    }

    private static boolean isKona(GadgetItem g) {
        return g != null && g.type() == GadgetItem.Type.KONA;
    }

    private static Unit unit(Minecraft mc, Player p, boolean kona) {
        HitResult hit = p == mc.player ? mc.hitResult : p.pick(p.getBlockReach(), 1f, false);
        if (!(hit instanceof BlockHitResult b) || b.getType() != HitResult.Type.BLOCK || b.getDirection() != Direction.UP) {
            return null;
        }
        return new Unit(p.getId(), kona, GadgetItem.floorSpot(b));         // where the server will put it (GadgetItem.finishUsingItem)
    }

    /** the real thing is in the client's world now */
    private static boolean arrived(Unit u) {
        for (Entity e : u.kona ? KONAS : PACKS) {
            if (!e.isRemoved() && e.position().distanceToSqr(u.spot) < 0.35 * 0.35) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- where each is this frame

    private static ShieldAnim.Pose inHands(Entity e, boolean kona, float partial, float drop) {
        return KitAnim.carry(new ShieldAnim.Pose(), kona, e.getEyePosition(partial), e.getPosition(partial), e.getViewYRot(partial), e.getViewXRot(partial),
                own(e), e.isCrouching(), drop);
    }

    private static Ctx carried(Entity e, boolean kona, long since, float partial) {
        Ctx c = new Ctx();
        c.kind = Kind.CARRY;
        c.kona = kona;
        float up = Anim.easeOut(Anim.phase(Minecraft.getInstance().level.getGameTime() - since + partial, 0, KitAnim.DRAW));
        c.k = up;
        c.pose.at(Vec3.ZERO);
        ShieldAnim.Pose p = inHands(e, kona, partial, KitAnim.DRAW_FROM * (1 - up));
        KitAnim.mix(c.pose, p, p, 0);
        c.hands = up;
        return c;
    }

    private static Ctx ctx(Unit u, float partial) {
        Minecraft mc = Minecraft.getInstance();
        Entity e = mc.level.getEntity(u.player);
        int total = u.total();
        float k;
        if (u.stoppedAt < 0) {
            k = e instanceof LivingEntity l && setting(l) != null ? total - l.getUseItemRemainingTicks() + partial : u.k;
        } else if (u.done) {
            k = total;
        } else {
            k = u.k * (1 - Anim.easeInOut((mc.level.getGameTime() - u.stoppedAt + partial) / KitAnim.RETURN));
        }
        Ctx c = new Ctx();
        c.kind = Kind.SET;
        c.kona = u.kona;
        c.k = k;
        float down = u.kona ? GadgetItem.KONA_DOWN : GadgetItem.PACK_DOWN;
        float yaw = u.stoppedAt < 0 && e != null ? e.getViewYRot(partial) : u.yaw;
        ShieldAnim.Pose stand = KitAnim.stand(new ShieldAnim.Pose(), u.spot, yaw);
        if (e == null || k >= down) {
            KitAnim.mix(c.pose, stand, stand, 0);                          // exactly as its entity will be drawn
        } else {
            KitAnim.set(c.pose, inHands(e, u.kona, partial, 0), stand, k, down);
        }
        if (u.kona) {
            c.release = Anim.easeInOut(Anim.phase(k, KitAnim.KONA_OFF0, KitAnim.KONA_OFF1));
            c.hands = 1 - c.release;
        } else {
            c.lid = KitAnim.lid(k);
            c.hands = 1 - Anim.easeInOut(Anim.phase(k, KitAnim.PACK_OFF0, KitAnim.PACK_OFF1));
        }
        if (u.stoppedAt >= 0 && u.done) {
            c.hands = 0;
        }
        return c;
    }

    /** ticks into a server-timed hold as it shows: counted, held at the end once done, run back when let go */
    private static float time(Hold h, float partial) {
        long now = Minecraft.getInstance().level.getGameTime();
        if (h.endedAt < 0) {
            return Math.min(h.total(), now - h.start + partial);
        }
        return h.done ? h.total() : h.endedK * (1 - Anim.easeInOut((now - h.endedAt + partial) / KitAnim.RETURN));
    }

    private static ShieldAnim.Pose standing(Entity thing, float partial) {
        return KitAnim.stand(new ShieldAnim.Pose(), thing.getPosition(partial), thing.getYRot());
    }

    private static Ctx take(Entity e, Hold h, float partial) {
        Ctx c = new Ctx();
        c.kind = Kind.TAKE;
        c.hold = h;
        float k = c.k = time(h, partial);
        c.pack = standing(h.pack, partial);
        ShieldAnim.Pose chest = KitAnim.chest(new ShieldAnim.Pose(), e.getEyePosition(partial), e.getPosition(partial), e.getViewYRot(partial), own(e), e.isCrouching(), k);
        KitAnim.plate(c.pose, c.pack, h.centre, chest, k);
        c.hands = Anim.easeOut(Anim.phase(k, KitAnim.TAKE_IN0, KitAnim.TAKE_IN1)) * (1 - Anim.easeInOut(Anim.phase(k, KitAnim.TAKE_OFF0, KitAnim.TAKE_OFF1)));
        return c;
    }

    private static Ctx pick(Entity e, Hold h, float partial) {
        Ctx c = new Ctx();
        c.kind = Kind.PICK;
        c.kona = true;
        c.hold = h;
        float k = c.k = time(h, partial);
        ShieldAnim.Pose stand = standing(h.kona, partial);
        KitAnim.mix(c.pose, stand, stand, 0);
        c.swap = swapped(e, stand) ? 1 : 0;
        c.hands = Anim.easeInOut(Anim.phase(k, KitAnim.PICK_REACH0, KitAnim.PICK_REACH1));     // out to its sides; it does not move
        return c;
    }

    private static Ctx ctx(Lift l, float partial) {
        Minecraft mc = Minecraft.getInstance();
        Ctx c = new Ctx();
        c.kind = Kind.LIFT;
        c.kona = true;
        float k = c.k = mc.level.getGameTime() - l.start + partial;
        Entity e = l.picker < 0 ? null : mc.level.getEntity(l.picker);
        ShieldAnim.Pose stand = KitAnim.stand(new ShieldAnim.Pose(), l.spot, l.yaw);
        float up = Anim.easeInOut(Anim.phase(k, 0, KitAnim.LIFT));
        if (e == null) {
            KitAnim.mix(c.pose, stand, stand, 0);
            c.pose.y += 0.3f * up;                                         // nobody known to take it: it only leaves the floor
            return c;
        }
        boolean stays = isKona(held(e));                                   // its item came into the empty hand: it is carried on
        KitAnim.mix(c.pose, stand, inHands(e, true, partial, KitAnim.stow(k, stays)), up);
        c.swap = l.swap ? 1 - up : 0;
        c.hands = stays ? 1 : 1 - Anim.easeInOut(Anim.phase(k, KitAnim.LIFT_TICKS - 2, KitAnim.LIFT_TICKS));
        return c;
    }

    /** what this entity has its hands on right now, or null */
    private static Ctx of(Entity e, float partial) {
        int id = e.getId();
        Unit u = UNITS.get(id);
        if (u != null && !(u.stoppedAt >= 0 && u.done)) {
            return ctx(u, partial);
        }
        Hold h = TAKES.get(id);
        if (h != null) {
            return take(e, h, partial);
        }
        h = PICKS.get(id);
        if (h != null) {
            return pick(e, h, partial);
        }
        for (Lift l : LIFTS) {
            if (l.picker == id) {
                return ctx(l, partial);
            }
        }
        Long since = CARRIED.get(id);
        GadgetItem g = held(e);
        return since == null || g == null || u != null || since > Minecraft.getInstance().level.getGameTime() ? null : carried(e, isKona(g), since, partial);
    }

    /** the plate a taker has out of this pack right now: its part of the mesh (KitRenderer leaves it out of the bag), or -1 */
    static int plateOut(ArmorPackEntity pack, float partial) {
        for (Hold h : TAKES.values()) {
            if (h.pack == pack && time(h, partial) >= ArmorPlates.INTERACT) {
                return h.part;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------- the hands on it

    /** 0..1: how far this entity's hands are on one of the two (0: neither) */
    static float hands(Entity e, float partial) {
        if (!active(e)) {
            return 0;
        }
        Ctx c = of(e, partial);
        return c == null ? 0 : c.hands;
    }

    /** where this entity's hand is on the pack, the plate or the station, in the world; null when it has none of them */
    static Vec3 contact(Entity e, HumanoidArm arm, float partial) {
        if (!active(e)) {
            return null;
        }
        Ctx c = of(e, partial);
        if (c == null) {
            return null;
        }
        boolean right = arm == HumanoidArm.RIGHT;
        if (c.kind == Kind.TAKE) {
            // the right hand on the plate from the start; the left on the bag's nearer end, then over to the plate's other edge
            float join = Anim.easeInOut(Anim.phase(c.k, KitAnim.TAKE_LEFT0, KitAnim.TAKE_LEFT1));
            Vec3 on = c.at(c.pose, (right ? 1 : -1) * KitAnim.PLATE_HANDS * join, 0.03f, 0);
            if (right) {
                return on;
            }
            Mesh m = mesh(false);
            Vec3 a = c.at(c.pack, m.point("grip_l")), b = c.at(c.pack, m.point("grip_r"));
            float r = e.getYRot() * Mth.DEG_TO_RAD;
            Vec3 left = e.position().add(Mth.cos(r) * 0.4, 0, Mth.sin(r) * 0.4);       // a point off the taker's left side
            Vec3 end = a.distanceToSqr(left) <= b.distanceToSqr(left) ? a : b;
            return end.lerp(on, join);
        }
        Mesh m = mesh(c.kona);
        Vector3f own = m.point(right ? "grip_r" : "grip_l"), other = m.point(right ? "grip_l" : "grip_r");
        if (c.kind == Kind.SET && !c.kona && right) {
            // from its end of the bag over to the cover's free edge, and round with the cover as it opens
            Vector3f edge = new Vector3f(m.point("lid_edge"));
            int lid = m.part("lid");
            if (lid >= 0 && c.lid != 0) {
                Mesh.Part part = m.parts[lid];
                edge.sub(part.pivot).rotate(new Quaternionf().fromAxisAngleDeg(part.axis.x, part.axis.y, part.axis.z, c.lid)).add(part.pivot);
            }
            return c.at(c.pose, own).lerp(c.at(c.pose, edge), Anim.easeInOut(Anim.phase(c.k, KitAnim.PACK_REACH0, KitAnim.PACK_REACH1)));
        }
        float side = (right ? 1 : -1) * KitAnim.RELEASE_SIDE * c.release;
        Vec3 at = c.at(c.pose, own.x + side, own.y, own.z);
        return c.swap > 0 ? at.lerp(c.at(c.pose, other), c.swap) : at;
    }

    // ---------------------------------------------------------------- drawing

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || mc.level == null) {
            return;
        }
        if (mc.player != null && active(mc.player)) {
            VIEW.set(event.getPoseStack().last().pose());     // for our own hands, later this frame
            PROJ.set(event.getProjectionMatrix());
            viewCam = event.getCamera().getPosition();
            viewAt = mc.level.getGameTime();
        }
        if (UNITS.isEmpty() && TAKES.isEmpty() && LIFTS.isEmpty() && CARRIED.isEmpty()) {
            return;
        }
        float partial = event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        long now = mc.level.getGameTime();
        for (Unit u : UNITS.values()) {
            if (u.stoppedAt >= 0 && u.done && arrived(u)) {
                continue;                                     // the real one is here: never both
            }
            Ctx c = ctx(u, partial);
            draw(mc, ps, buffers, cam, c.kona, c.pose, c.lid, 1f);
        }
        for (Map.Entry<Integer, Hold> en : TAKES.entrySet()) {            // the one plate that is out of its bag
            Hold h = en.getValue();
            Entity e = mc.level.getEntity(en.getKey());
            if (e == null || h.part < 0 || time(h, partial) < ArmorPlates.INTERACT || h.done) {
                continue;
            }
            Ctx c = take(e, h, partial);
            ps.pushPose();
            ps.translate(c.pose.x - cam.x, c.pose.y - cam.y, c.pose.z - cam.z);
            ps.mulPose(c.pose.rot);
            ps.translate(-h.centre.x, -h.centre.y, -h.centre.z);
            MeshRenderer.draw(mesh(false), ps, buffers, light(mc, c.pose), OverlayTexture.NO_OVERLAY, null, 1f, ~(1L << h.part));
            ps.popPose();
        }
        for (Lift l : LIFTS) {
            Ctx c = ctx(l, partial);
            draw(mc, ps, buffers, cam, true, c.pose, 0, 1f);
        }
        for (Map.Entry<Integer, Long> en : CARRIED.entrySet()) {          // carried: not while its carrier's hands are on something else
            int id = en.getKey();
            Entity e = mc.level.getEntity(id);
            GadgetItem g = e == null ? null : held(e);
            if (g == null || en.getValue() > now || UNITS.containsKey(id) || TAKES.containsKey(id) || PICKS.containsKey(id)) {
                continue;
            }
            boolean lifting = false;
            for (Lift l : LIFTS) {
                lifting |= l.picker == id;
            }
            if (lifting) {
                continue;
            }
            boolean kona = isKona(g);
            Ctx c = carried(e, kona, en.getValue(), partial);
            draw(mc, ps, buffers, cam, kona, c.pose, 0, 1f);
            if (e == mc.player) {
                ghost(mc, ps, buffers, cam, kona);
            }
        }
        MeshRenderer.finish(mesh(false), buffers);
        MeshRenderer.finish(mesh(true), buffers);
    }

    private static int light(Minecraft mc, ShieldAnim.Pose p) {
        return LevelRenderer.getLightColor(mc.level, BlockPos.containing(p.x, p.y + 0.3, p.z));
    }

    private static void draw(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, boolean kona, ShieldAnim.Pose p, float lid, float alpha) {
        ps.pushPose();
        ps.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
        ps.mulPose(p.rot);
        if (kona) {
            MeshRenderer.draw(mesh(true), ps, buffers, light(mc, p), OverlayTexture.NO_OVERLAY, null, alpha);
        } else {
            pack(ps, buffers, light(mc, p), lid, ArmorPlates.PLATES, -1, alpha);
        }
        ps.popPose();
    }

    /**
     * The pack at the stack's origin: its cover `lid` degrees open, and of its two plates as many as `plates` left
     * calls for (two for two or more, the lower one alone for one, none for none), without part `out` (a plate that is
     * in someone's hands).
     */
    static void pack(PoseStack ps, MultiBufferSource buffers, int light, float lid, int plates, int out, float alpha) {
        Mesh m = mesh(false);
        int lidPart = m.part("lid"), a = m.part("plate_a"), b = m.part("plate_b");
        float[] turns = null;
        if (lid != 0 && lidPart >= 0) {
            turns = new float[m.parts.length];
            turns[lidPart] = lid;
        }
        long hide = 0;
        if (a >= 0 && (plates < 2 || out == a)) {
            hide |= 1L << a;
        }
        if (b >= 0 && (plates < 1 || out == b)) {
            hide |= 1L << b;
        }
        MeshRenderer.draw(m, ps, buffers, light, OverlayTexture.NO_OVERLAY, turns, alpha, hide);
    }

    /** for the one carrying it: a see-through one where it would stand if the hold began now (as unit() pins it, as the server checks it) */
    private static void ghost(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, boolean kona) {
        if (!(mc.hitResult instanceof BlockHitResult b) || b.getType() != HitResult.Type.BLOCK || b.getDirection() != Direction.UP
                || !mc.level.getBlockState(b.getBlockPos().above()).isAir()) {      // GadgetItem's floor check: a floor's top, one cell free above
            return;
        }
        Vec3 spot = GadgetItem.floorSpot(b);
        if (!GadgetItem.roomFor(mc.level, kona ? GadgetItem.Type.KONA : GadgetItem.Type.ARMOR_PACK, spot)) {
            return;
        }
        draw(mc, ps, buffers, cam, kona, KitAnim.stand(new ShieldAnim.Pose(), spot, mc.player.getYRot()), 0, KitAnim.GHOST_ALPHA);
    }

    /**
     * First person: while one of the two is in our hands, being set down, or a plate or a station is being taken, the
     * hand pass is ours: nothing else draws a hand or an item (TACZ skips a cancelled event), and both own arms are
     * drawn with their hands on the mesh. A plate or a station taken with a weapon in hand starts with the weapon going
     * down out of view for two ticks.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || !active(p) || DeployClient.drawsHands(p)) {
            return;
        }
        Hold h = TAKES.containsKey(p.getId()) ? TAKES.get(p.getId()) : PICKS.get(p.getId());
        if (h != null && h.endedAt < 0 && held(p) == null) {
            float k = time(h, event.getPartialTick());
            if (k < 2) {
                if (!lowering) {
                    event.getPoseStack().pushPose();
                    event.getPoseStack().translate(0, -0.9f * k * k / 4, 0);
                    lowering = true;
                }
                return;
            }
        }
        if (of(p, event.getPartialTick()) == null) {
            if (held(p) != null) {
                event.setCanceled(true);          // (its item has no model in a hand anyway: no empty fist either)
            }
            return;
        }
        event.setCanceled(true);
        if (event.getHand() == InteractionHand.MAIN_HAND && viewAt >= 0 && mc.level.getGameTime() - viewAt <= 2) {
            ownHands(mc, p, event);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onRenderHandEnd(RenderHandEvent event) {
        if (lowering) {
            lowering = false;
            event.getPoseStack().popPose();
        }
    }

    /** as SetClient.ownHands: each arm's hand on its point of the mesh as the world was just drawn, coming in from below */
    private static void ownHands(Minecraft mc, LocalPlayer p, RenderHandEvent event) {
        float partial = event.getPartialTick();
        Matrix4f hand = RenderSystem.getProjectionMatrix();
        Ctx ctx = of(p, partial);
        if (ctx == null) {
            return;
        }
        float in = ctx.hands;
        PoseStack ps = event.getPoseStack();
        for (HumanoidArm arm : HumanoidArm.values()) {
            float sx = arm == HumanoidArm.RIGHT ? 1 : -1;
            Vector3f at = new Vector3f(sx * 0.4f, -0.8f, -0.42f);
            Vec3 w = contact(p, arm, partial);
            if (w != null && in > 0) {
                Vector4f clip = new Vector4f((float) (w.x - viewCam.x), (float) (w.y - viewCam.y), (float) (w.z - viewCam.z), 1).mul(VIEW).mul(PROJ);
                if (clip.w > 0.1f) {
                    float depth = Mth.clamp(clip.w, 0.34f, 0.62f);
                    at.lerp(new Vector3f(clip.x / clip.w * depth / hand.m00() + sx * HAND_SPREAD, clip.y / clip.w * depth / hand.m11(), -depth), in);
                }
            }
            Vector3f dir = new Vector3f(at).sub(sx * 0.36f, -0.66f, 0.2f).normalize();
            ps.pushPose();
            ps.last().pose().identity();
            ps.last().normal().identity();
            ps.translate(at.x, at.y, at.z);
            ps.mulPose(new Quaternionf().rotationTo(0, 1, 0, dir.x, dir.y, dir.z));
            DeployClient.arm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), p, arm);
            ps.popPose();
        }
    }

    // ---------------------------------------------------------------- the station coming back up

    /** KonaStation_Activation on its station: moving with it, stopped when it is gone or its cooldown is no longer about to end */
    private static final class ComingUp extends AbstractTickableSoundInstance {
        private final KonaEntity kona;

        ComingUp(KonaEntity kona) {
            super(M6S.S17_KONA_ACTIVATION.get(), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.kona = kona;
            this.looping = false;
            this.delay = 0;
            this.volume = 1f;
            x = kona.getX();
            y = kona.getY() + 0.2;
            z = kona.getZ();
        }

        @Override
        public void tick() {
            if (kona.isRemoved()) {
                stop();
                return;
            }
            x = kona.getX();
            y = kona.getY() + 0.2;
            z = kona.getZ();
        }
    }

    /**
     * The clip is exactly 5 s and its loudest hit is at its end: begun when a station has COMING_UP ticks of cooldown
     * left, it ends as the station is ready. Once per cooldown (begun only in the tick that count is crossed, so a
     * station first seen later in its last 5 s stays silent rather than ending late); stopped with the station.
     */
    private static void comingUp(Minecraft mc, long now) {
        // kept (so it is begun once) until that cooldown is over and the next has begun
        COMING.values().removeIf(s -> s.kona.isRemoved() || s.kona.remaining() > COMING_UP);
        if (mc.isPaused()) {
            return;
        }
        for (KonaEntity k : KONAS) {
            int left = k.remaining();          // (a window of three ticks: the client's clock is set by the server's now and then)
            if (!k.isRemoved() && left <= COMING_UP && left > COMING_UP - 3 && !COMING.containsKey(k.getId())) {
                ComingUp s = new ComingUp(k);
                COMING.put(k.getId(), s);
                mc.getSoundManager().play(s);
            }
        }
    }

    // ---------------------------------------------------------------- the look-at line

    /** what the pack or the station under the crosshair has left, as a line of text (null: looking at neither) */
    private static void look(Minecraft mc) {
        Entity e = mc.crosshairPickEntity;
        Component line = null;
        if (e instanceof KonaEntity k && !k.isRemoved()) {
            int left = k.remaining();
            line = left <= 0 ? Component.translatable("hud.m6s.kona.ready")
                    : Component.translatable("hud.m6s.kona.cooling", Integer.toString((left + 19) / 20));
        } else if (e instanceof ArmorPackEntity p && !p.isRemoved()) {
            line = p.plates() > 0 ? Component.translatable("hud.m6s.pack.left", Integer.toString(p.plates())) : Component.translatable("hud.m6s.pack.empty");
        }
        if (line != null) {
            status = line;
        }
        showing = line != null;
    }

    private static boolean showing;

    /** the line, a row above the interact prompt's spot, out of the way while a hold's gauge is up */
    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || status == null) {
            return;
        }
        statusAlpha = FADE.step(statusAlpha, showing && !HoldGauge.visible());
        if (statusAlpha > 0.02f) {
            HoldGauge.box(g, mc.font, status, w, h - 16 - (RappelClient.prompting() ? 16 : 0), statusAlpha, 0, 0xE0B040);
        }
    }
}
