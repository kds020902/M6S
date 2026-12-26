package com.portvalkyrie.m6s.rappel;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.RappelMessages;
import com.portvalkyrie.m6s.siege.BarricadeBlock;
import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R6 rappel, server side (it decides; the rappeller's client moves itself along the rope and the server holds it
 * there). The rope is only ever tied on a true roof edge: the top of a wall column (a roof, the eaves, a lower
 * storey's flat roof), never a window or a wall going on up. Anyone with the rope in the inventory (or in creative)
 * hooks on by holding the attach key (RappelClient, Tab) 1.5 s: at the edge aimed at (from below, up to 32 over the
 * feet, or on the roof), standing at an edge looking out over a drop of 3+, or facing the wall below one.
 * On the rope: no gravity; forward/back climbs and descends, sneak drops fast, strafe goes along the wall and on round
 * its corners and steps (RappelGeo), sprint makes it all faster; the flip key (C) hangs you upside down; jump swings
 * you out and back in through the window in front feet first (RappelSeat), unless a barricade that still holds
 * bounces you back. Touching down at the bottom, climbing out at the top (forward) or a tap of the attach key lets
 * go; so do death, being downed (PlayerRevive), a vehicle, losing the rope, a dimension change or being teleported
 * away. A drone driven from the rope leaves the body hanging still where it is (the user's call), its keys the drone's.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Rappel {
    /** blocks per tick up, down and along (2.5, 4, 2 a second; sprinting 3.5, 6, 3.5) */
    public static final double UP = 0.125, DOWN = 0.2, SIDE = 0.1, UP_FAST = 0.175, DOWN_FAST = 0.3, SIDE_FAST = 0.175;
    /** sneaking on the rope: the fast way down (7 blocks a second) */
    public static final double DROP = 0.35;
    /** eye height while upside down: the head hangs at the bottom of the hitbox */
    public static final float INVERTED_EYES = 0.25f;

    private static final Map<UUID, RappelSession> SESSIONS = new HashMap<>();
    /** each client's view of who hangs where, by entity id (RappelMessages.Sync) */
    public static final Map<Integer, Hang> CLIENT = new HashMap<>();
    private static final com.portvalkyrie.m6s.Throttle HINTS = new com.portvalkyrie.m6s.Throttle(10);
    /** RappelMessages.Action: the attach key held through, the flip key, a tap of the attach key on the rope */
    /** the rappel keys; PRY / PRY_STOP: the attach key held and let go at a barricade (siege/BarricadePry) */
    public static final int ATTACH = 0, FLIP = 1, RELEASE = 2, PRY = 3, PRY_STOP = 4;
    private static Method bleeding;
    private static boolean bleedingLooked;

    private Rappel() {
    }

    /** the hang this player is on, on whichever side `e` lives */
    public static Hang of(Entity e) {
        if (e.level() == null) {
            return null;
        }
        return e.level().isClientSide ? CLIENT.get(e.getId()) : serverHang(e.getUUID());
    }

    private static Hang serverHang(UUID player) {
        RappelSession session = SESSIONS.get(player);
        return session == null ? null : session.hang;
    }

    private static void updateHang(UUID player, Hang hang) {
        RappelSession session = SESSIONS.get(player);
        if (session != null) {
            session.hang = hang;
        }
    }

    // ---------------------------------------------------------------- getting on the rope

    /** may rappel: has the rope anywhere in the inventory (the token), or is in creative */
    public static boolean allowed(Player p) {
        return p.getAbilities().instabuild || hasRope(p);
    }

    /** The rope item's right click: hook on as the attach key does, or let go. */
    static boolean use(ServerPlayer p) {
        if (SESSIONS.containsKey(p.getUUID())) {
            if (!(p.getVehicle() instanceof RappelSeat)) {
                detach(p, Vec3.ZERO, false);
            }
            return true;
        }
        return hookOn(p);
    }

    /** The attach key held through (or the rope used): hook on where find() says, or say there is nowhere. */
    static boolean hookOn(ServerPlayer p) {
        if (!com.portvalkyrie.m6s.match.SiegeMode.gadgets(p)) {      // Siege's rope: in the mode (creative anywhere), match/SiegeMode
            p.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.m6s.siege_only").withStyle(net.minecraft.ChatFormatting.GRAY), true);
            return false;
        }
        // not in the middle of a barricade, a reinforcement or any gadget's hold
        if (p.isPassenger() || p.isSpectator() || Drones.isDroning(p) || isBleeding(p) || com.portvalkyrie.m6s.siege.Deploys.busy(p) || p.isUsingItem()) {
            tell(p, "busy");
            return false;
        }
        Start s = find(p);
        if (s == null) {
            tell(p, "no_edge");
            return false;
        }
        attach(p, s.hang, s.at, s.fromRoof, s.over);
        return true;
    }

    /** Shared by the server attach action and the client's attachment prompt. */
    public static Start find(Player p) {
        // 1.5칸 이하 장애물이 바로 앞이면 레펠 대신 뛰어넘기
        return com.portvalkyrie.m6s.siege.Vault.lowAhead(p) ? null : RappelAnchors.find(p);
    }

    /** a hook-on: the rope, where the rappeller hangs, and how they get there (over: leaning out over this sill or rim) */
    public record Start(Hang hang, RappelGeo.Held at, boolean fromRoof, Vec3 over) {
        Start(Hang hang, RappelGeo.Held at, boolean fromRoof) {
            this(hang, at, fromRoof, null);
        }
    }

    private static Vec3 outside(Hang h, RappelGeo.Held at) {
        int lip = h.ledge() ? 0 : h.lip();
        return at.pos().add(Vec3.atLowerCornerOf(at.out().getNormal()).scale(lip))
                .with(Direction.Axis.Y, h.edgeTop() + 0.05);
    }

    // 실제 좌석과 같은 경로를 따라 매 틱 사이의 충돌까지 확인
    private static boolean clearPath(Player p, int kind, Direction out, Vec3 entry, Vec3 land, int ticks) {
        Vec3 start = p.position(), prev = start, n = Vec3.atLowerCornerOf(out.getNormal());
        var size = p.getDimensions(net.minecraft.world.entity.Pose.STANDING);
        for (int i = 1; i <= ticks; i++) {
            Vec3 next = RappelSeat.move(kind, i, start, entry, land, n);
            var box = size.makeBoundingBox(prev).expandTowards(next.subtract(prev)).deflate(0.001);
            double step = start.y + p.getStepHeight();
            if (box.minY > start.y - 0.01 && box.minY < step) {      // 걸어서 넘는 높이의 눈·반블록은 막힌 것으로 치지 않음
                box = box.setMinY(step);
            }
            if (!p.level().noCollision(p, box)) return false;
            prev = next;
        }
        return true;
    }

    static boolean canStart(Player p, Start s) {
        var at = s.at();
        if (s.over() != null) {
            return clearPath(p, RappelSeat.LEAN_OUT, at.out(), s.over(), at.pos(), RappelSeat.LEAN_TICKS);
        }
        if (s.fromRoof()) {
            return clearPath(p, RappelSeat.START_ABOVE, at.out(), at.pos(), outside(s.hang(), at), RappelSeat.ABOVE_TICKS);
        }
        // 지상에서 당겨질 때는 몸 높이에서도 바깥으로 트여야 함
        BlockPos eye = BlockPos.containing(p.getEyePosition());
        boolean open = false;
        for (int i = 0; i <= 4; i++) {
            BlockPos q = eye.relative(at.out(), i);
            if (!RappelGeo.free(p.level(), q)) break;
            if (RappelAnchors.sky(p.level(), q)) {
                open = true;
                break;
            }
        }
        return open && clearPath(p, RappelSeat.START_BELOW, at.out(), at.pos(), at.anchor(s.hang()), RappelSeat.BELOW_TICKS);
    }

    private static void attach(ServerPlayer p, Hang h, RappelGeo.Held at, boolean fromRoof, Vec3 over) {
        UUID id = p.getUUID();
        SESSIONS.put(id, new RappelSession(h, at.nx(), at.nz()));
        p.stopRiding();
        p.setNoGravity(true);
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        hover(p);
        sync(p, h);
        Vec3 pos = at.pos();
        ServerLevel level = p.serverLevel();
        Vec3 anchor = at.anchor(h);
        // the start: from the roof, back to the drop and over the edge onto the wall; from below, the grapple goes up
        // to the edge and the rope pulls the player off the ground
        Vec3 n = at.normal();
        Vec3 edge = outside(h, at);
        float yaw = (float) Math.toDegrees(Math.atan2(n.x, -n.z));   // facing the wall
        // leaning out of a window or over a ledge's rim: from where they stand, over the sill or rim, onto the wall
        RappelSeat seat = over != null ? RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, RappelSeat.LEAN_OUT, at.out(), p.position(), over, pos)
                : RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, fromRoof ? RappelSeat.START_ABOVE : RappelSeat.START_BELOW,
                at.out(), p.position(), pos, fromRoof ? edge : anchor);
        seat.onDone = () -> {
            p.stopRiding();
            seat.discard();
            if (SESSIONS.containsKey(p.getUUID())) {
                p.connection.teleport(pos.x, pos.y, pos.z, p.getYRot(), p.getXRot());
            }
        };
        if (over == null && fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
            // R6: from a roof edge over head first, hanging upside down from then on (turned over at the edge)
            seat.setFlip(true);
            seat.onCaught = () -> {
                Hang now = serverHang(p.getUUID());
                if (now != null && !now.inverted()) {
                    updateHang(p.getUUID(), now.flipped());
                    p.refreshDimensions();
                    sync(p, now.flipped());
                }
            };
        }
        level.addFreshEntity(seat);
        p.startRiding(seat, true);
        // the hook-on (the throw and the hook's bite from below, at CAUGHT, 0.3 s in; the clip-on otherwise), for everyone near
        level.playSound(null, p.getX(), p.getY() + 1.2, p.getZ(), M6S.RAPPEL_HOOK.get(), SoundSource.PLAYERS, 1f, 1f);
        // the fast drop: the sneak key, or with the Siege keys on (the flip is on it) sprint + back
        Component drop = com.portvalkyrie.m6s.match.Lean.controls(p)
                ? Component.empty().append(Component.keybind("key.sprint")).append("+").append(Component.keybind("key.back"))
                : Component.keybind("key.sneak");
        p.displayClientMessage(Component.translatable("message.m6s.rappel.hint", drop, Component.keybind("key.m6s.rappel_flip"),
                Component.keybind("key.m6s.rappel"), Component.keybind("key.m6s.help")).withStyle(ChatFormatting.GOLD), true);
    }

    /** On the rope no shield blocks (R6: no shields while rappelling), vanilla's or any other mod's. */
    @SubscribeEvent
    public static void onUseStart(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player p && of(p) != null
                && event.getItem().canPerformAction(net.minecraftforge.common.ToolActions.SHIELD_BLOCK)) {
            event.setCanceled(true);
        }
    }

    /** a hidden Levitation 0 effect while on the rope: the server's flying check leaves the player alone; it pulls nowhere */
    private static void hover(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 20, -1, false, false, false));
    }

    /** Off the rope: gravity back, the push (if any) applied. */
    public static void detach(ServerPlayer p, Vec3 push, boolean sound) {
        UUID id = p.getUUID();
        RappelSession session = SESSIONS.remove(id);
        Hang h = session == null ? null : session.hang;
        if (h == null) {
            return;
        }
        p.setNoGravity(false);
        MobEffectInstance lev = p.getEffect(MobEffects.LEVITATION);
        if (lev != null && lev.getAmplifier() == -1) {
            p.removeEffect(MobEffects.LEVITATION);
        }
        p.resetFallDistance();
        if (h.inverted()) {
            p.refreshDimensions();
        }
        sync(p, null);
        if (push != null && push.lengthSqr() > 0) {
            p.setDeltaMovement(push);
            p.hurtMarked = true;
        }
        if (sound) {            // touched down: a boot on the ground (the rappel's own sounds only)
            p.serverLevel().playSound(null, p.getX(), p.getY() + 0.2, p.getZ(), M6S.RAPPEL_STEP.get(), SoundSource.PLAYERS, 0.9f, 1f);
        }
        p.getCooldowns().addCooldown(Siege.RAPPEL.get(), 10);
    }

    private static void sync(ServerPlayer p, Hang h) {
        M6SNet.sendAround(p, new RappelMessages.Sync(p.getId(), h));
    }

    /** the rappel keys (RappelClient): hook on, flip upside down, let go */
    public static void action(ServerPlayer p, int action) {
        if (action == PRY) {
            if (!com.portvalkyrie.m6s.match.Lean.controls(p)) {      // in the hostage mode the pry is the interact key's
                com.portvalkyrie.m6s.siege.BarricadePry.start(p);
            }
            return;
        }
        if (action == PRY_STOP) {
            com.portvalkyrie.m6s.siege.BarricadePry.release(p);
            return;
        }
        Hang h = serverHang(p.getUUID());
        if (action == ATTACH) {
            if (h == null && allowed(p)) {
                hookOn(p);
            }
            return;
        }
        if (h == null || p.getVehicle() instanceof RappelSeat) {
            return;
        }
        if (action == FLIP) {
            h = h.flipped();
            updateHang(p.getUUID(), h);
            p.refreshDimensions();
            sync(p, h);
        } else if (action == RELEASE) {
            RappelGeo.Held held = RappelGeo.hold(p.level(), h, p.position(), h.out0().getStepX(), h.out0().getStepZ());
            Vec3 out = held == null ? Vec3.ZERO : held.normal();
            detach(p, out.scale(0.25).add(0, 0.15, 0), false);   // let go: no sound
        }
    }

    public static void input(ServerPlayer p, RappelMessages.Input m) {
        RappelSession session = SESSIONS.get(p.getUUID());
        if (session != null) {
            session.input = m;
        }
    }

    // ---------------------------------------------------------------- on the rope

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        UUID id = p.getUUID();
        RappelSession session = SESSIONS.get(id);
        if (session == null) {
            return;
        }
        Hang h = session.hang;
        boolean swinging = p.getVehicle() instanceof RappelSeat;
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() && !swinging || isBleeding(p)
                || p.tickCount % 10 == 0 && !hasRope(p)) {
            if (swinging) {
                p.stopRiding();
            }
            detach(p, Vec3.ZERO, false);
            return;
        }
        p.setNoGravity(true);
        p.resetFallDistance();
        if (p.isBlocking()) {
            p.stopUsingItem();             // a shield raised before hooking on comes down
        }
        if (p.tickCount % 5 == 0) {
            hover(p);
        }
        if (swinging) {
            return;            // the seat has them
        }
        ServerLevel level = p.serverLevel();
        RappelMessages.Input in = Drones.isDroning(p) ? RappelSession.IDLE : session.input;
        RappelMessages.Input was = session.previousInput;
        session.previousInput = in;
        Vec3 pos = p.position();
        Hang adapted = RappelGeo.adaptHang(level, h, pos, session.normalX, session.normalZ);
        if (!adapted.equals(h)) {
            if (adapted.topFeet() < h.topFeet()) {
                // 단차 하강 시 클라의 부드러운 하강(틱당 0.35칸)을 허용하도록 보정 유예
                session.slopeGraceTicks = 10;
            }
            h = adapted;
            session.hang = h;
            sync(p, h);
        }
        if (session.slopeGraceTicks > 0) {
            if (pos.y <= h.topFeet() + 0.3 || (!Double.isNaN(session.lastY) && pos.y > session.lastY + 0.05)) {
                session.slopeGraceTicks = 0;
            } else {
                session.slopeGraceTicks--;
            }
        }
        session.lastY = pos.y;
        RappelGeo.Held held = RappelGeo.hold(level, h, pos, session.normalX, session.normalZ);
        if (held == null) {
            detach(p, Vec3.ZERO, false);
            return;
        }
        session.normalX = held.nx();
        session.normalZ = held.nz();
        if (in.jump() && !was.jump()) {
            if (entry(p, h, held)) {     // jump: swing in through the window in front
                return;
            }
            if (com.portvalkyrie.m6s.match.SiegeMode.on(p)) {
                // the Siege keys (2026-11-18): Space is the rope's one action by where one is: in through the window in
                // front, else let go (as the old attach key's tap: off the wall a little, no sound)
                detach(p, held.normal().scale(0.25).add(0, 0.15, 0), false);
                return;
            }
        }
        // standing on anything (the ground, a ledge, an eave, a flat roof, a sill) lets go: at once when going down
        // onto it, after 5 ticks when just hanging there; never while climbing (only grazing an edge on the way up)
        boolean standing = p.onGround() || !level.noCollision(p, p.getBoundingBox().move(0, -0.05, 0));
        boolean down = in.forward() < -0.1 || in.sneak();
        boolean climbing = in.forward() > 0.1 && !in.sneak();
        if (session.shouldLand(standing, down, climbing)) {
            detach(p, Vec3.ZERO, true);
            return;
        }
        if (in.forward() > 0.5 && Math.abs(in.strafe()) < 0.1 && pos.y >= h.topFeet() - 0.1 && climb(p, h, held)) {   // forward = toward the roof
            return;
        }
        double off = held.pos().subtract(pos).horizontalDistance();
        if (off > 3) {                     // teleported away (a command, the round's reset)
            detach(p, Vec3.ZERO, false);
            return;
        }
        double maxTop = h.topFeet() + (session.slopeGraceTicks > 0 ? 2.35 : 0.3);
        if ((off > 0.35 || pos.y > maxTop) && p.tickCount - session.lastCorrectionTick >= 5) {
            Vec3 back = new Vec3(held.pos().x, Math.min(pos.y, h.topFeet()), held.pos().z);
            if (level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(back))) {   // never into a ledge
                session.lastCorrectionTick = p.tickCount;
                p.connection.teleport(back.x, back.y, back.z, p.getYRot(), p.getXRot());
            }
        }
    }

    /** Toward the roof at the top (upside down too: turned upright first): onto the edge, or 1 block further in if that is roof too. */
    private static boolean climb(ServerPlayer p, Hang h, RappelGeo.Held held) {
        ServerLevel level = p.serverLevel();
        Direction in = held.out().getOpposite();
        Vec3 over = outside(h, held);
        BlockPos col = BlockPos.containing(over);
        Vec3 best = null;
        for (int k = 1; k <= 2; k++) {
            col = col.relative(in);
            Vec3 spot = null;
            // 난간 밑에서는 난간 안쪽 낮은 지붕까지 봄
            for (int y = h.edgeTop() - (h.underEave() ? 3 : 1); y <= h.edgeTop() + 1 && spot == null; y++) {
                BlockPos at = col.atY(y);
                var under = level.getBlockState(at.below()).getCollisionShape(level, at.below());
                if (under.isEmpty() || !RappelGeo.empty(level, at) || !RappelGeo.empty(level, at.above())
                        || h.underEave() && !RappelAnchors.sky(level, at)) {
                    continue;
                }
                double surface = at.getY() - 1 + under.max(Direction.Axis.Y);
                if (surface <= h.edgeTop() + 1.1) {
                    spot = new Vec3(at.getX() + 0.5, surface, at.getZ() + 0.5);
                }
            }
            if (spot == null) {
                break;
            }
            if (clearPath(p, RappelSeat.CLIMB, held.out(), over, spot, RappelSeat.CLIMB_TICKS)) best = spot;
        }
        if (best == null) {
            return false;
        }
        if (h.inverted()) {                // over the edge the right way up
            updateHang(p.getUUID(), h.upright());
            p.refreshDimensions();
            sync(p, h.upright());
        }
        // the climb over: pulled up to the edge, a leg over, standing on the roof
        Vec3 land = best;
        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, RappelSeat.CLIMB, held.out(), p.position(), over, land);
        seat.onDone = () -> {
            p.stopRiding();
            seat.discard();
            detach(p, Vec3.ZERO, false);
            p.connection.teleport(land.x, land.y, land.z, p.getYRot(), p.getXRot());
            level.playSound(null, land.x, land.y, land.z, M6S.RAPPEL_STEP.get(), SoundSource.PLAYERS, 1f, 1f);   // onto the roof
        };
        level.addFreshEntity(seat);
        p.startRiding(seat, true);
        return true;
    }

    /** a hit cuts any rope motion short to its end (the window breaks if it was going to, the start or climb completes) */
    @SubscribeEvent
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.getVehicle() instanceof RappelSeat seat) {
            seat.finish();
        }
    }

    // ---------------------------------------------------------------- window entry

    /**
     * a window in front: its glass, the barricade on its room side, the feet's point in its opening, where the swing
     * lands, whether the barricade still holds and where the feet meet its boards
     */
    private record Window(List<BlockPos> breaks, List<BlockPos> bars, Vec3 entry, Vec3 land, boolean barred, Vec3 contact) {
    }

    /**
     * The window right in front at body height: the two cells into the wall (and anything in front of it) must be
     * open or glass, with free 2-high room behind; a barricade (R6: on the room side, against the opening) in either
     * or the cell after them is the window's.
     */
    private static Window window(ServerLevel level, ServerPlayer p, RappelGeo.Held held) {
        BlockPos hang = BlockPos.containing(p.getX(), p.getY() + 0.3, p.getZ());
        Window w = window(level, held, hang, false);
        return w != null ? w : window(level, held, hang.relative(held.out().getOpposite()), true);      // 창이 한 칸 더 안쪽이면 다시 봄
    }

    /** gap: 몸과 벽 사이가 한 칸 뜬 경우 (그 칸이 비어 있고 유리나 바리케이드가 있는 창만) */
    private static Window window(ServerLevel level, RappelGeo.Held held, BlockPos hang, boolean gap) {
        Direction in = held.out().getOpposite();
        for (int dr : new int[]{0, 1, -1}) {
            BlockPos base = hang.above(dr);
            if (gap && (!RappelGeo.empty(level, base) || !RappelGeo.empty(level, base.above()))) {
                continue;
            }
            List<BlockPos> panes = new ArrayList<>(), bars = new ArrayList<>();
            int deepest = 0, first = 0;
            boolean open = true;
            boolean barred = false;
            boolean blockedBack = false;
            for (int layer = 1; layer <= 3 && open; layer++) {
                for (int k = 0; k < 2; k++) {
                    BlockPos c = base.above(k).relative(in, layer);
                    BlockState s = level.getBlockState(c);
                    if (BarricadeBlock.standing(s) && s.getValue(BarricadeBlock.FACING) == held.out()) {
                        bars.add(c);
                        deepest = Math.max(deepest, layer);
                        barred |= Breakables.holds(level, c);
                    } else if (layer == 3) {
                        blockedBack |= !RappelGeo.empty(level, c);
                    } else if (RappelGeo.glass(s)) {
                        panes.add(c);
                        deepest = Math.max(deepest, layer);
                        first = first == 0 ? layer : first;
                    } else if (!RappelGeo.empty(level, c)) {
                        open = false;
                    }
                }
            }
            if (!open || (deepest == 3 && blockedBack)) {
                continue;
            }
            BlockPos land = null;
            // 창 바로 뒤가 막혔으면 장애물 너머로 건너뛰지 않음
            BlockPos inside = base.relative(in, Math.max(2, deepest + 1));
            if (RappelGeo.empty(level, inside) && RappelGeo.empty(level, inside.above())) {
                land = inside;
            }
            if (land == null || gap && panes.isEmpty() && bars.isEmpty() || panes.isEmpty() && bars.isEmpty()
                    && !(RappelGeo.empty(level, base.relative(in, 2)) && RappelGeo.empty(level, base.relative(in, 2).above()))) {
                continue;
            }
            int plane = first == 0 ? 1 : first;    // the layer the window itself is in
            BlockPos w = base.relative(in, plane);
            Vec3 entry = new Vec3(w.getX() + 0.5, base.getY(), w.getZ() + 0.5)
                    .add(Vec3.atLowerCornerOf(held.out().getNormal()).scale(0.5));
            Vec3 floor = Vec3.atBottomCenterOf(land);
            for (int d = 1; d <= 3 && RappelGeo.empty(level, land.below(d - 1).below()); d++) {
                floor = floor.add(0, -1, 0);
            }
            Vec3 contact = entry;      // the feet against the boards' outer face (the glass gone by then)
            if (!bars.isEmpty()) {
                BlockState b = level.getBlockState(bars.get(0));
                Vec3 n = Vec3.atLowerCornerOf(held.out().getNormal());
                double face = BarricadeBlock.plane(b, bars.get(0)).add(n.scale(0.75 / 16)).subtract(entry).dot(n);
                contact = entry.add(n.scale(face + 0.3));
            }
            return new Window(windowGlass(level, panes), bars, entry, floor, barred, contact);
        }
        return null;
    }

    /** Sprinting at a window: swing in through it, or bounce off a barricade that still holds. */
    private static boolean entry(ServerPlayer p, Hang h, RappelGeo.Held held) {
        ServerLevel level = p.serverLevel();
        Window w = window(level, p, held);
        if (w == null) {
            return false;
        }
        if (h.inverted()) {
            h = h.upright();
            updateHang(p.getUUID(), h);
            p.refreshDimensions();
            sync(p, h);
        }
        Direction out = held.out();
        float yaw = out.getOpposite().toYRot();
        p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 10);
        // a bounce's swing ends with the feet on the boards (RappelSeat: 0.35 out from its entry point)
        Vec3 seatEntry = w.barred ? w.contact.subtract(Vec3.atLowerCornerOf(out.getNormal()).scale(0.35)) : w.entry;
        RappelSeat seat = RappelSeat.of(Siege.RAPPEL_SEAT.get(), level, w.barred ? RappelSeat.BOUNCE : RappelSeat.CRASH, out, p.position(),
                seatEntry, w.land);
        Vec3 from = p.position();
        Runnable shatter = () -> {     // the glass bursts
            boolean glass = false;
            for (BlockPos c : w.breaks) {
                BlockState s = level.getBlockState(c);
                if (RappelGeo.glass(s)) {
                    level.destroyBlock(c, false);
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5,
                            12, 0.3, 0.3, 0.3, 0.15);
                    glass = true;
                }
            }
            if (glass) {
                level.playSound(null, w.entry.x, w.entry.y + 1, w.entry.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.5f, 0.9f);
            }
        };
        Runnable inBreak = () -> {     // in through it: the glass bursts, what is left of the boards goes (the straps stay)
            shatter.run();
            for (BlockPos c : w.bars) {
                if (BarricadeBlock.standing(level.getBlockState(c))) {
                    Breakables.destroy(level, c);
                }
            }
        };
        Runnable inDone = () -> {      // landed inside, off the rope
            p.stopRiding();
            seat.discard();
            detach(p, Vec3.ZERO, false);
            p.connection.teleport(w.land.x, w.land.y, w.land.z, p.getYRot(), p.getXRot());
            p.setDeltaMovement(Vec3.atLowerCornerOf(out.getOpposite().getNormal()).scale(0.15));
            p.hurtMarked = true;
        };
        if (w.barred) {
            seat.onBreak = () -> {     // the glass bursts, the feet meet the boards (no damage to them)
                shatter.run();
                level.playSound(null, w.bars.get(0), M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.3f, 0.8f);
                tell(p, "barricaded");
            };
            seat.onDone = () -> {
                p.stopRiding();
                seat.discard();
                if (SESSIONS.containsKey(p.getUUID())) {
                    p.connection.teleport(from.x, from.y, from.z, p.getYRot(), p.getXRot());
                }
            };
            // R6's rappel breach: the breach charge on the boards set off mid-swing, and the swing carries on in
            seat.barred = () -> w.bars.stream().anyMatch(c -> Breakables.holds(level, c));
            seat.inBreak = inBreak;
            seat.inDone = inDone;
        } else {
            seat.onBreak = inBreak;
            seat.onDone = inDone;
        }
        level.addFreshEntity(seat);
        p.startRiding(seat, true);
        // the swing's sound is each client's (RappelSound: m6s:rappel_entry, timed to the seat)
        return true;
    }

    /** the panes hit and the rest of the same window's glass round them (connected, at most 12) */
    private static List<BlockPos> windowGlass(ServerLevel level, List<BlockPos> start) {
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>(start);
        ArrayDeque<BlockPos> q = new ArrayDeque<>(start);
        while (!q.isEmpty() && out.size() < 12) {
            BlockPos c = q.poll();
            out.add(c);
            for (Direction d : Direction.values()) {
                BlockPos n = c.relative(d);
                if (seen.add(n) && RappelGeo.glass(level.getBlockState(n)) && start.stream().anyMatch(s -> s.distManhattan(n) <= 3)) {
                    q.add(n);
                }
            }
        }
        return out;
    }

    public static boolean hasRope(Player p) {
        return p.getInventory().hasAnyMatching(st -> st.is(Siege.RAPPEL.get()));
    }

    public static boolean isBleeding(Player p) {
        if (!bleedingLooked) {
            bleedingLooked = true;
            try {
                bleeding = Class.forName("team.creative.playerrevive.server.PlayerReviveServer").getMethod("isBleeding", Player.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                bleeding = null;
            }
        }
        try {
            return bleeding != null && (boolean) bleeding.invoke(null, p);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static void tell(ServerPlayer p, String key) {
        if (!HINTS.ready(p)) {
            return;
        }
        p.displayClientMessage(Component.translatable("message.m6s.rappel." + key).withStyle(ChatFormatting.GOLD), true);
    }

    // ---------------------------------------------------------------- the rest of the world

    /** upside down: the eyes are at the bottom of the hitbox, where the flipped head is (both sides) */
    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        if (event.getEntity() instanceof Player p) {
            Hang h = of(p);
            if (h != null && h.inverted()) {
                event.setNewEyeHeight(INVERTED_EYES);
            }
        }
    }

    /** hits don't knock a rappeller off the wall */
    @SubscribeEvent
    public static void onKnockback(LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && SESSIONS.containsKey(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            detach(p, Vec3.ZERO, false);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            detach(p, Vec3.ZERO, false);
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            detach(p, Vec3.ZERO, false);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            if (p.getVehicle() instanceof RappelSeat seat) {
                p.stopRiding();
                seat.discard();
            }
            detach(p, Vec3.ZERO, false);
            HINTS.forget(p);
        }
    }

    /** someone comes into view of a rappeller: tell them where the rope is */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer) {
            Hang h = serverHang(target.getUUID());
            if (h != null) {
                M6SNet.sendTo(viewer, new RappelMessages.Sync(target.getId(), h));
            }
        }
    }
}
