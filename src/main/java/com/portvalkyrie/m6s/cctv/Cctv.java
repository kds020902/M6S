package com.portvalkyrie.m6s.cctv;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.Throttle;
import com.portvalkyrie.m6s.match.KillCam;
import com.portvalkyrie.m6s.match.Pings;
import com.portvalkyrie.m6s.match.Rounds;
import com.portvalkyrie.m6s.net.CctvMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.siege.Interact;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The server side of R6's security cameras (the block: CctvBlock; the view: client/CctvClient).
 * <ul>
 *   <li>Who: the defenders (tag hs_def, or hs_tour on the map tour: Interact.defends) while the hostage mode runs;
 *   with no round running, or in creative, anyone ({@link #mayUse}).</li>
 *   <li>How: the drone key with no drone out opens the first working camera, again the next one, sneak goes back
 *   (Drones.action sends both here). The body stays where it is and can't act (Drones.isDroning counts a camera);
 *   a hit on it cuts the link, as the drone's.</li>
 *   <li>One camera, one hand on it: of everyone watching a camera the living come before the dead, and among each
 *   whoever opened it first; that one turns it (their look, clamped here: a wall camera {@link #WALL_YAW} either way
 *   from straight out and {@link #WALL_UP}..{@link #WALL_DOWN} up and down, a hanging one all the way round and
 *   {@link #CEILING_UP}..{@link #CEILING_DOWN}), the others are shown where it looks.</li>
 *   <li>Its light is red while anyone watches, off otherwise (white is left alone: a later hack's).</li>
 *   <li>Broken (a bullet: Breakables.bulletPass and any projectile's impact; a blast in sight: {@link #blast}): the
 *   block stays, broken=true. Whoever was on it gets {@link #STATIC} ticks of static, then the next working camera,
 *   or their body. Mended at the next round's start ({@link #roundStart}; one whose chunk was not loaded then, when
 *   it next loads) or by a creative right click.</li>
 *   <li>{@link #disable}: switched off for a while (for a later EMP): light off, static for whoever watches, no
 *   turning, scan or ping; it comes back by itself.</li>
 * </ul>
 * The dead reach the cameras through match/KillCam, which has them among what a dead defender clicks through.
 * Cameras are found by their block entities as their chunks load, so only cameras in loaded chunks can be opened.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Cctv {
    public static final float WALL_YAW = 90, WALL_UP = -30, WALL_DOWN = 70, CEILING_UP = 0, CEILING_DOWN = 90;
    /** the static after the camera one is on breaks, before the next one comes up: ticks */
    public static final int STATIC = 20;
    /** why a screen shows static (CctvMessages) */
    public static final int BROKEN = 1, DISABLED = 2;
    /** set by the client while the local player is on a camera (common code checks it on the client side) */
    public static volatile boolean clientViewing;

    private static final Set<CctvBlockEntity> LIVE = Collections.newSetFromMap(new IdentityHashMap<>());
    /** loaded since the last tick: looked at once, for a break older than the round */
    private static final Set<CctvBlockEntity> FRESH = Collections.newSetFromMap(new IdentityHashMap<>());

    private static final class Session {
        ResourceKey<Level> dim;
        BlockPos pos;
        /** when this camera was opened, as a count: the earlier, the better the claim on it */
        long seq;
        boolean control;
        /** game time the static after its break ends and the next camera comes up, -1 when it is not broken */
        long switchAt = -1;
    }

    private static final Map<UUID, Session> VIEW = new LinkedHashMap<>();
    private static long seq;
    private static final Throttle HINTS = new Throttle(20);

    private Cctv() {
    }

    // ---------------------------------------------------------------- the cameras there are

    static void loaded(CctvBlockEntity be) {
        LIVE.add(be);
        FRESH.add(be);
    }

    static void unloaded(CctvBlockEntity be) {
        LIVE.remove(be);
        FRESH.remove(be);
    }

    public static float clampYaw(boolean wall, float base, float yaw) {
        return wall ? base + Mth.clamp(Mth.wrapDegrees(yaw - base), -WALL_YAW, WALL_YAW) : Mth.wrapDegrees(yaw);
    }

    public static float clampPitch(boolean wall, float pitch) {
        return wall ? Mth.clamp(pitch, WALL_UP, WALL_DOWN) : Mth.clamp(pitch, CEILING_UP, CEILING_DOWN);
    }

    @Nullable
    private static CctvBlockEntity at(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof CctvBlockEntity be && !be.isRemoved()
                && be.getBlockState().getBlock() instanceof CctvBlock ? be : null;
    }

    private static boolean broken(CctvBlockEntity be) {
        return be.getBlockState().getValue(CctvBlock.BROKEN);
    }

    private static boolean off(CctvBlockEntity be) {
        return be.getLevel() != null && be.disabledUntil > be.getLevel().getGameTime();
    }

    private static boolean working(CctvBlockEntity be) {
        return !broken(be) && !off(be);
    }

    /** every camera of the level in a loaded chunk, broken ones too, always in the same order */
    private static List<CctvBlockEntity> all(ServerLevel level) {
        List<CctvBlockEntity> out = new ArrayList<>();
        for (CctvBlockEntity be : LIVE) {
            if (be.getLevel() == level && !be.isRemoved() && be.getBlockState().getBlock() instanceof CctvBlock) {
                out.add(be);
            }
        }
        out.sort(Comparator.comparing(CctvBlockEntity::getBlockPos));
        return out;
    }

    private static List<CctvBlockEntity> working(ServerLevel level) {
        List<CctvBlockEntity> out = all(level);
        out.removeIf(be -> !working(be));
        return out;
    }

    /** the next working camera after the one at `pos` (null: the first), or null if there is no other */
    @Nullable
    private static CctvBlockEntity after(ServerLevel level, @Nullable BlockPos pos) {
        List<CctvBlockEntity> all = all(level);
        int i = -1;
        for (int k = 0; k < all.size() && pos != null; k++) {
            if (all.get(k).getBlockPos().equals(pos)) {
                i = k;
            }
        }
        for (int k = 1; k <= all.size(); k++) {
            CctvBlockEntity be = all.get(Math.floorMod(i + k, all.size()));
            if (working(be) && !be.getBlockPos().equals(pos)) {
                return be;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- who watches what

    public static boolean viewing(Player p) {
        return p.level().isClientSide ? clientViewing : VIEW.containsKey(p.getUUID());
    }

    /** the camera the player is on, or null */
    @Nullable
    public static BlockPos viewed(ServerPlayer p) {
        Session s = VIEW.get(p.getUUID());
        return s == null ? null : s.pos;
    }

    private static boolean dead(ServerPlayer p) {
        return !p.isAlive() || p.isSpectator();
    }

    /** the defenders while a round of the hostage mode runs; anyone in creative, or with no round running */
    public static boolean mayUse(ServerPlayer p) {
        return p.getAbilities().instabuild || !Rounds.live() || Interact.defends(p);
    }

    private static void tell(ServerPlayer p, String key, ChatFormatting color) {
        if (HINTS.ready(p)) {
            p.displayClientMessage(Component.translatable(key).withStyle(color), true);
        }
    }

    /** what the ping and the scan see through for a player on a camera (Pings.view), or null */
    @Nullable
    public static Pings.View view(ServerPlayer p) {
        Session s = VIEW.get(p.getUUID());
        CctvBlockEntity be = s == null || p.level().dimension() != s.dim ? null : at(p.serverLevel(), s.pos);
        if (be == null) {
            return null;
        }
        return new Pings.View(null, CctvBlock.eye(s.pos, be.getBlockState()), Vec3.directionFromRotation(be.pitch(), be.yaw()),
                !working(be) || s.switchAt >= 0, false, GlobalPos.of(s.dim, s.pos));
    }

    /** the working cameras a dead player may click through (match/KillCam), in order */
    public static List<BlockPos> positions(ServerPlayer p) {
        List<BlockPos> out = new ArrayList<>();
        if (mayUse(p)) {
            working(p.serverLevel()).forEach(be -> out.add(be.getBlockPos()));
        }
        return out;
    }

    private static void open(ServerPlayer p, CctvBlockEntity be) {
        ServerLevel level = p.serverLevel();
        Session s = VIEW.computeIfAbsent(p.getUUID(), k -> new Session());
        s.dim = level.dimension();
        s.pos = be.getBlockPos();
        s.seq = ++seq;
        s.control = false;
        s.switchAt = -1;
        List<CctvBlockEntity> list = working(level);
        BlockState st = be.getBlockState();
        Vec3 eye = CctvBlock.eye(s.pos, st);
        int still = (int) Math.max(0, be.disabledUntil - level.getGameTime());
        M6SNet.sendTo(p, new CctvMessages.View(true, s.pos, eye, be.yaw(), be.pitch(), CctvBlock.wall(st),
                st.getValue(CctvBlock.FACING).toYRot(), Math.max(1, list.indexOf(be) + 1), Math.max(1, list.size()), still, still > 0 ? DISABLED : 0));
        if (p.isSpectator() && p.getTags().contains("hs_dead")) {
            park(p);
        }
        settle(p.server);
    }

    /**
     * A dead player's own (unseen, spectating) body goes to the camera they are on, so the chunks and the players
     * around it are the ones their client is sent. The living can't be moved: theirs come from where they stand.
     */
    public static void park(ServerPlayer p) {
        Session s = VIEW.get(p.getUUID());
        CctvBlockEntity be = s == null || p.level().dimension() != s.dim ? null : at(p.serverLevel(), s.pos);
        if (be != null && p.isSpectator()) {
            Vec3 eye = CctvBlock.eye(s.pos, be.getBlockState());
            p.teleportTo(eye.x, eye.y - 1.62, eye.z);
        }
    }

    /** onto the camera at `pos` (the dead's click, match/KillCam); false if it can't be */
    public static boolean openAt(ServerPlayer p, BlockPos pos) {
        CctvBlockEntity be = at(p.serverLevel(), pos);
        if (be == null || !working(be) || !mayUse(p)) {
            return false;
        }
        open(p, be);
        return true;
    }

    /**
     * The drone key with no drone out. True: it was the cameras' to answer (opened, or said why not); false: this
     * player has nothing to do with cameras here, and the drones answer as they always did.
     */
    public static boolean enter(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        if (!mayUse(p) || all(level).isEmpty()) {
            return false;
        }
        if (!p.isAlive() || KillCam.showing(p)) {
            return true;
        }
        // 레펠 중에도 캠 시청 허용 (로프 좌석 이동 중은 isPassenger로 제외)
        if (!p.isSpectator() && com.portvalkyrie.m6s.siege.Deploys.held(p)) {
            tell(p, "message.m6s.cctv.busy", ChatFormatting.GRAY);
            return true;
        }
        CctvBlockEntity first = after(level, null);
        if (first == null) {
            tell(p, "message.m6s.cctv.none", ChatFormatting.GRAY);
        } else {
            open(p, first);
        }
        return true;
    }

    /** the drone key on a camera: the next working one */
    public static void next(ServerPlayer p) {
        Session s = VIEW.get(p.getUUID());
        CctvBlockEntity to = s == null ? null : after(p.serverLevel(), s.pos);
        if (to != null) {
            open(p, to);
        }
    }

    /** sneak on a camera: back to the body. False if the player was on none. */
    public static boolean back(ServerPlayer p) {
        if (!VIEW.containsKey(p.getUUID())) {
            return false;
        }
        close(p, null);
        return true;
    }

    public static void close(ServerPlayer p, @Nullable String key) {
        if (VIEW.remove(p.getUUID()) != null) {
            M6SNet.sendTo(p, CctvMessages.View.OFF);
            if (key != null) {
                tell(p, key, ChatFormatting.GOLD);
            }
            settle(p.server);
        }
    }

    /** the one turning a camera sends where they look */
    public static void look(ServerPlayer p, float yaw, float pitch) {
        Session s = VIEW.get(p.getUUID());
        if (s == null || !s.control || !Float.isFinite(yaw) || !Float.isFinite(pitch) || p.level().dimension() != s.dim) {
            return;
        }
        CctvBlockEntity be = at(p.serverLevel(), s.pos);
        if (be != null && working(be)) {
            be.look(yaw, pitch);
        }
    }

    /** who turns each watched camera: the living before the dead, then whoever opened it first; everyone told a change */
    private static void settle(MinecraftServer server) {
        Map<GlobalPos, Session> best = new HashMap<>();
        Map<Session, ServerPlayer> who = new HashMap<>();
        for (Map.Entry<UUID, Session> e : VIEW.entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                continue;
            }
            Session s = e.getValue();
            who.put(s, p);
            Session b = best.get(GlobalPos.of(s.dim, s.pos));
            boolean better;
            if (b == null) {
                better = true;
            } else if (dead(p) != dead(who.get(b))) {
                better = !dead(p);
            } else {
                better = s.seq < b.seq;
            }
            if (better) {
                best.put(GlobalPos.of(s.dim, s.pos), s);
            }
        }
        for (Map.Entry<Session, ServerPlayer> e : who.entrySet()) {
            Session s = e.getKey();
            ServerPlayer p = e.getValue();
            CctvBlockEntity be = p.level().dimension() != s.dim ? null : at(p.serverLevel(), s.pos);
            boolean control = be != null && working(be) && s.switchAt < 0 && best.get(GlobalPos.of(s.dim, s.pos)) == s;
            if (control != s.control) {
                s.control = control;
                M6SNet.sendTo(p, new CctvMessages.Control(control, be == null ? 0 : be.yaw(), be == null ? 0 : be.pitch()));
            }
        }
    }

    // ---------------------------------------------------------------- broken, mended, switched off

    /** shot or blown up: the block stays, dead. False if there is no working camera there. */
    public static boolean destroy(ServerLevel level, BlockPos pos) {
        CctvBlockEntity be = at(level, pos);
        if (be == null || broken(be)) {
            return false;
        }
        level.setBlock(pos, be.getBlockState().setValue(CctvBlock.BROKEN, true).setValue(CctvBlock.LED, CctvBlock.Led.OFF), Block.UPDATE_CLIENTS);
        be.brokenAt = level.getGameTime();
        be.setChanged();
        Vec3 c = CctvBlock.eye(pos, be.getBlockState());
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y, c.z, 12, 0.12, 0.12, 0.12, 0.2);
        level.sendParticles(ParticleTypes.SMOKE, c.x, c.y, c.z, 6, 0.08, 0.08, 0.08, 0.02);
        return true;                     // no sound of its own yet: the user's clips only
    }

    public static boolean repair(ServerLevel level, BlockPos pos) {
        CctvBlockEntity be = at(level, pos);
        if (be == null || !broken(be)) {
            return false;
        }
        level.setBlock(pos, be.getBlockState().setValue(CctvBlock.BROKEN, false), Block.UPDATE_CLIENTS);
        be.brokenAt = 0;
        be.setChanged();
        return true;
    }

    /**
     * Switch the camera at `pos` off for `ticks` (for the EMP there will be): its light goes out, whoever watches it
     * gets static for that long (they can still leave or switch), it can't be turned and sees nothing for the scan and
     * the ping. It comes back by itself. False if there is no unbroken camera there.
     */
    public static boolean disable(ServerLevel level, BlockPos pos, int ticks) {
        CctvBlockEntity be = at(level, pos);
        if (be == null || broken(be) || ticks <= 0) {
            return false;
        }
        be.disabledUntil = Math.max(be.disabledUntil, level.getGameTime() + ticks);
        int left = (int) (be.disabledUntil - level.getGameTime());
        for (Map.Entry<UUID, Session> e : VIEW.entrySet()) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(e.getKey());
            if (p != null && e.getValue().dim == level.dimension() && e.getValue().pos.equals(pos)) {
                M6SNet.sendTo(p, new CctvMessages.Static(left, DISABLED));
            }
        }
        settle(level.getServer());
        return true;
    }

    /** a bullet's path from..to crosses the block at `pos`: if that is a camera and the path meets it, it breaks. True: the bullet stops there. */
    public static boolean shot(ServerLevel level, BlockPos pos, BlockState s, Vec3 from, Vec3 to) {
        if (!(s.getBlock() instanceof CctvBlock) || s.getShape(level, pos, CollisionContext.empty()).clip(from, to, pos) == null) {
            return false;
        }
        destroy(level, pos);
        return true;
    }

    /** a blast at `c`: every camera within `radius` of it with nothing solid in between breaks */
    public static void blast(ServerLevel level, Vec3 c, double radius) {
        for (CctvBlockEntity be : new ArrayList<>(LIVE)) {
            if (be.getLevel() != level || be.isRemoved() || !(be.getBlockState().getBlock() instanceof CctvBlock) || broken(be)) {
                continue;
            }
            BlockPos pos = be.getBlockPos();
            Vec3 at = CctvBlock.eye(pos, be.getBlockState());
            if (at.distanceTo(c) > radius) {
                continue;
            }
            BlockHitResult hit = level.clip(new ClipContext(c, at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos)) {
                destroy(level, pos);
            }
        }
    }

    /** a round begins: every camera works again (those in chunks not loaded now are mended as they load, onTick) */
    public static void roundStart(MinecraftServer server) {
        Mended data = Mended.of(server);
        data.at = server.overworld().getGameTime();
        data.setDirty();
        for (CctvBlockEntity be : new ArrayList<>(LIVE)) {
            if (be.getLevel() instanceof ServerLevel level && !be.isRemoved()) {
                be.disabledUntil = 0;
                repair(level, be.getBlockPos());
            }
        }
    }

    /** when the last round began (game time), kept with the world: a camera broken before that is mended when it loads */
    private static final class Mended extends SavedData {
        long at;

        static Mended of(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(tag -> {
                Mended m = new Mended();
                m.at = tag.getLong("RoundStart");
                return m;
            }, Mended::new, "m6s_cctv");
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLong("RoundStart", at);
            return tag;
        }
    }

    // ---------------------------------------------------------------- upkeep

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (!FRESH.isEmpty()) {
            long start = Mended.of(server).at;
            for (CctvBlockEntity be : new ArrayList<>(FRESH)) {
                if (be.getLevel() instanceof ServerLevel level && !be.isRemoved() && be.getBlockState().getBlock() instanceof CctvBlock
                        && broken(be) && be.brokenAt != 0 && be.brokenAt < start) {
                    repair(level, be.getBlockPos());
                }
            }
            FRESH.clear();
        }
        // everyone on a camera: still allowed and still there; the one whose camera broke moves on when its static is over
        List<Runnable> then = new ArrayList<>();
        Set<GlobalPos> watched = new HashSet<>();
        for (Map.Entry<UUID, Session> e : VIEW.entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Session s = e.getValue();
            if (p == null) {
                then.add(() -> VIEW.remove(e.getKey()));
                continue;
            }
            ServerLevel level = p.serverLevel();
            CctvBlockEntity be = level.dimension() != s.dim ? null : at(level, s.pos);
            long now = level.getGameTime();
            if (be == null) {
                then.add(() -> close(p, "message.m6s.cctv.lost"));
            } else if (!p.isAlive() || !mayUse(p)) {
                then.add(() -> close(p, null));
            } else if (broken(be) && s.switchAt < 0) {
                s.switchAt = now + STATIC;
                M6SNet.sendTo(p, new CctvMessages.Static(STATIC, BROKEN));
            } else if (s.switchAt >= 0 && now >= s.switchAt) {
                CctvBlockEntity to = after(level, s.pos);
                then.add(to != null ? () -> open(p, to) : () -> close(p, "message.m6s.cctv.lost"));
            } else {
                if (be.moved && !s.control) {
                    M6SNet.sendTo(p, new CctvMessages.Rot(be.yaw(), be.pitch()));
                }
                if (s.switchAt < 0) {
                    watched.add(GlobalPos.of(s.dim, s.pos));
                }
            }
        }
        then.forEach(Runnable::run);
        settle(server);
        // the lights: red where someone watches a working camera, off where nobody does (white is not ours to touch)
        for (CctvBlockEntity be : new ArrayList<>(LIVE)) {
            be.moved = false;
            if (!(be.getLevel() instanceof ServerLevel level) || be.isRemoved() || !(be.getBlockState().getBlock() instanceof CctvBlock)) {
                continue;
            }
            BlockState st = be.getBlockState();
            CctvBlock.Led led = st.getValue(CctvBlock.LED);
            boolean on = working(be) && watched.contains(GlobalPos.of(level.dimension(), be.getBlockPos()));
            CctvBlock.Led want = !working(be) ? CctvBlock.Led.OFF : on ? CctvBlock.Led.RED : led == CctvBlock.Led.RED ? CctvBlock.Led.OFF : led;
            if (want != led) {
                level.setBlock(be.getBlockPos(), st.setValue(CctvBlock.LED, want), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** a hit on the body cuts the link, as the drone's */
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && VIEW.containsKey(p.getUUID()) && !p.isSpectator()) {
            close(p, "message.m6s.cctv.hit");
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        VIEW.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            back(p);
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        LIVE.clear();
        FRESH.clear();
        VIEW.clear();
        seq = 0;
    }

    /** arrows and whatever else flies as a vanilla projectile break a camera as bullets do (TACZ's: Breakables.bulletPass) */
    @SubscribeEvent
    public static void onImpact(ProjectileImpactEvent event) {
        if (event.getRayTraceResult() instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && event.getProjectile().level() instanceof ServerLevel level) {
            destroy(level, hit.getBlockPos());
        }
    }

    /** the three blocks are the operator's: only a creative player puts one down */
    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        Block b = event.getPlacedBlock().getBlock();
        if ((b == Siege.CCTV.get() || b == Siege.CCTV_POLE.get() || b == Siege.CCTV_ARM.get())
                && event.getEntity() instanceof Player p && !p.getAbilities().instabuild) {
            event.setCanceled(true);
            if (p instanceof ServerPlayer sp) {
                tell(sp, "message.m6s.cctv.operator_only", ChatFormatting.RED);
            }
        }
    }
}
