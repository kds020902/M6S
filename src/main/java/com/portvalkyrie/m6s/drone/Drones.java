package com.portvalkyrie.m6s.drone;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Pings;
import com.portvalkyrie.m6s.net.DroneMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.siege.HostageEntity;
import com.portvalkyrie.m6s.siege.Siege;
import com.tacz.guns.api.event.common.GunShootEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The server side of R6 drones: who drives which drone, deploying and reconnecting, the driver's input,
 * the body left behind (it can't act, and a hit sends the driver back to it), and the hostage intel
 * for the datapack: #hs_spot (cod_var) goes to 1 once an attackers' drone has seen the hostage. The scan is match/Scan's (the security cameras share it), on the scan key. The drone key
 * and the way back also work the security cameras (cctv/Cctv): a player with no drone out goes onto those.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Drones {
    public static final int MAX = 2;
    /** set by the client while the local player drives a drone (common code checks it on the client side) */
    public static volatile boolean clientDroning;

    private static final Map<UUID, Integer> CONTROL = new HashMap<>();
    private static final com.portvalkyrie.m6s.Throttle HINTS = new com.portvalkyrie.m6s.Throttle(20);

    private Drones() {
    }

    // ---------------------------------------------------------------- who drives what

    /** the player's view is away from their body: on a drone, or on a security camera (the body can't act either way) */
    public static boolean isDroning(Player p) {
        return p.level().isClientSide ? clientDroning || com.portvalkyrie.m6s.cctv.Cctv.clientViewing
                : CONTROL.containsKey(p.getUUID()) || com.portvalkyrie.m6s.cctv.Cctv.viewing(p);
    }

    /** this client's view is away from the body (a drone or a security camera) */
    public static boolean clientAway() {
        return clientDroning || com.portvalkyrie.m6s.cctv.Cctv.clientViewing;
    }

    static ServerPlayer controlledBy(DroneEntity d) {
        if (!(d.level() instanceof ServerLevel sl)) {
            return null;
        }
        for (Map.Entry<UUID, Integer> e : CONTROL.entrySet()) {
            if (e.getValue() == d.getId()) {
                return sl.getServer().getPlayerList().getPlayer(e.getKey());
            }
        }
        return null;
    }

    public static DroneEntity driven(ServerPlayer p) {
        Integer id = CONTROL.get(p.getUUID());
        return id != null && p.serverLevel().getEntity(id) instanceof DroneEntity d && d.isAlive() ? d : null;
    }

    static List<DroneEntity> dronesOf(ServerPlayer p) {
        List<DroneEntity> out = new ArrayList<>(p.serverLevel().getEntities(EntityTypeTest.forClass(DroneEntity.class),
                d -> d.isAlive() && d.ownedBy(p)));
        out.sort(Comparator.comparingInt(Entity::getId));
        return out;
    }

    private static void tell(ServerPlayer p, String key, ChatFormatting color) {
        if (HINTS.ready(p)) {
            p.displayClientMessage(Component.translatable(key).withStyle(color), true);
        }
    }

    /** the drones of this player and their team, for the dead to watch */
    public static List<DroneEntity> teamDrones(ServerPlayer p) {
        List<DroneEntity> out = new ArrayList<>();
        for (DroneEntity d : LIVE) {
            ServerPlayer owner = d.owner() == null ? null : p.server.getPlayerList().getPlayer(d.owner());
            if (d.isAlive() && d.level() == p.level() && owner != null && (owner == p || p.isAlliedTo(owner))) {
                out.add(d);
            }
        }
        out.sort(Comparator.comparingInt(Entity::getId));
        return out;
    }

    /**
     * Throw a drone (R6): it leaves the hand along the look in an arc (DroneEntity.THROW_SPEED and _GRAVITY, between
     * the C4's and the grenade's), bounces, settles and switches itself on (landed). False if it can't go out.
     */
    static boolean deploy(ServerPlayer p) {
        return deploy(p, null);
    }

    public static boolean deploy(ServerPlayer p, net.minecraft.world.item.ItemStack kit) {
        boolean shock = kit != null;
        if (com.portvalkyrie.m6s.match.SiegeMode.planning(p)) {      // the planning phase: nothing goes out (match/Planning)
            tell(p, "message.m6s.planning", ChatFormatting.GRAY);
            return false;
        }
        if (dronesOf(p).stream().filter(x -> x.getPersistentData().getBoolean("m6sShock") == shock).count() >= MAX) {
            tell(p, "message.m6s.drone.max", ChatFormatting.RED);
            return false;
        }
        ServerLevel level = p.serverLevel();
        DroneEntity d = Siege.DRONE.get().create(level);
        if (d == null) {
            return false;
        }
        Vec3 look = p.getLookAngle();
        Vec3 eye = p.getEyePosition();
        Vec3 at = eye.add(look.scale(0.4)).subtract(0, 0.3, 0);
        if (level.clip(new ClipContext(eye, at.add(0, 0.09, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS
                || !level.noCollision(d, d.getDimensions(d.getPose()).makeBoundingBox(at))) {
            at = eye.subtract(0, 0.3, 0);   // up against a wall: from the hand itself, never through it
            if (!level.noCollision(d, d.getDimensions(d.getPose()).makeBoundingBox(at))) {
                at = p.position();
            }
        }
        d.moveTo(at.x, at.y, at.z, p.getYRot(), 0);
        d.setOwner(p.getUUID());
        if (shock) {
            d.setShock(true);
            var data = d.getPersistentData();
            data.putBoolean("m6sShock", true);
            if (kit.hasTag()) {
                for (String key : new String[]{"Refill", "FireAt", "sg"}) {
                    if (kit.getTag().contains(key)) data.put(key, kit.getTag().get(key).copy());
                }
            }
        }
        d.launch(look.scale(DroneEntity.THROW_SPEED));
        if (level.addFreshEntity(d)) {
            // the throw: the selected set's GDrone_Throw (one of its two); its landing is the user's own clip (landed)
            level.playSound(null, at.x, at.y, at.z, (shock ? M6S.SHOCK_DRAW : M6S.S17_DRONE_THROW).get(), SoundSource.PLAYERS, 0.8f, 1f);
        }
        return true;
    }

    /**
     * The Siege drone key (siege/GadgetKeys, 6 by default): a drone from `stack` (one of the player's own, anywhere in
     * their inventory) thrown as DroneItem's right click throws it, one used up; false if it can't go out (driving
     * already, two out: nothing used). The thrower's own arm is the client's (DroneClient.thrown on the State message).
     */
    public static boolean throwFrom(ServerPlayer sp, net.minecraft.world.item.ItemStack stack) {
        if (isDroning(sp) || !stack.is(com.portvalkyrie.m6s.siege.Siege.DRONE_ITEM.get()) || !deploy(sp)) {
            return false;
        }
        if (!sp.getAbilities().instabuild) {
            stack.shrink(1);
        }
        sp.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        return true;
    }

    /**
     * The hostage mode's first drone (2026-11-26, R6: it is out by itself when the preparation phase begins; the
     * datapack asks with the tag "m6s_drone_auto", match/Planning). One of the player's drone items is used and the
     * drone stands on the ground a step and a half in front of them, facing the way they face (the datapack has just
     * put them on their spawn point, turned to the house); they are on its camera at once, as after a throw's landing.
     * The same rules as a throw: at most {@link #MAX} out, the owner, the jammers (DroneEntity.tick), the keys after
     * (5 out of and back into the view, 6 throws the next). With no drone item, or two out already: nothing.
     */
    public static boolean autoDeploy(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || isDroning(p)) {
            return false;
        }
        net.minecraft.world.entity.player.Inventory inv = p.getInventory();
        int slot = -1;
        for (int i = 0; i < inv.getContainerSize() && slot < 0; i++) {
            if (inv.getItem(i).is(Siege.DRONE_ITEM.get())) {
                slot = i;
            }
        }
        if (slot < 0) {
            return false;
        }
        ServerLevel level = p.serverLevel();
        DroneEntity d = Siege.DRONE.get().create(level);
        if (d == null) {
            return false;
        }
        float yaw = p.getYRot();
        Vec3 ahead = Vec3.directionFromRotation(0, yaw);
        Vec3 from = p.position().add(0, 0.3, 0);
        Vec3 at = p.position();                     // failing every spot ahead: at their feet
        for (double step : new double[]{1.5, 1.0, 0.6}) {
            Vec3 spot = p.position().add(ahead.scale(step)).add(0, 0.05, 0);
            if (level.clip(new ClipContext(from, spot.add(0, 0.25, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS
                    && level.noCollision(d, d.getDimensions(d.getPose()).makeBoundingBox(spot))) {
                at = spot;
                break;
            }
        }
        d.moveTo(at.x, at.y, at.z, yaw, 0);
        d.setYHeadRot(yaw);
        d.yBodyRot = yaw;
        d.setOwner(p.getUUID());
        if (!level.addFreshEntity(d)) {
            return false;
        }
        if (!p.getAbilities().instabuild) {
            inv.getItem(slot).shrink(1);
        }
        p.inventoryMenu.broadcastChanges();
        // 레펠 중에도 드론 화면 진입 허용 (로프 좌석 이동 중은 isPassenger로 제외)
        if (!com.portvalkyrie.m6s.siege.Deploys.held(p)) {
            control(p, d);
        }
        return true;
    }

    /**
     * A thrown drone has settled: it switches on and its thrower drives it at once, as the drone key would (unless
     * they are driving another one by now, or busy with something that holds them: then the key takes them there).
     */
    static void landed(DroneEntity d) {
        if (!(d.level() instanceof ServerLevel level) || !d.isAlive()) {
            return;
        }
        // the user's own clip of the drone dropping (2026-11-15), once, where and when it really comes to rest
        level.playSound(null, d.getX(), d.getY(), d.getZ(), M6S.DRONE_LAND.get(), SoundSource.PLAYERS, 0.7f, 1f);
        UUID o = d.owner();
        ServerPlayer p = o == null ? null : level.getServer().getPlayerList().getPlayer(o);
        if (p == null || p.level() != level || !p.isAlive() || p.isSpectator() || CONTROL.containsKey(p.getUUID())
                || com.portvalkyrie.m6s.cctv.Cctv.viewing(p) || com.portvalkyrie.m6s.siege.Deploys.held(p)) {
            return;
        }
        control(p, d);
    }

    private static void control(ServerPlayer p, DroneEntity d) {
        CONTROL.put(p.getUUID(), d.getId());
        d.input(0, 0, false, d.getYRot(), 0);
        List<DroneEntity> mine = dronesOf(p);
        M6SNet.sendTo(p, new DroneMessages.View(d.getId(), Math.max(1, mine.indexOf(d) + 1), Math.max(1, mine.size())));
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4f, 1.8f);
    }

    /** Back to the body (message key to show, or null). */
    /** out of the Siege mode while driving (match/SiegeMode.left): back into the body */
    public static void stopDriving(ServerPlayer p) {
        stop(p, null);
    }

    static void stop(ServerPlayer p, String key) {
        if (CONTROL.remove(p.getUUID()) != null) {
            M6SNet.sendTo(p, new DroneMessages.View(-1, 0, 0));
            if (key != null) {
                tell(p, key, ChatFormatting.GOLD);
            }
        }
    }

    /** The drone is going away (picked up, destroyed, removed): its driver goes back to their body. */
    static void release(DroneEntity d) {
        ServerPlayer p = controlledBy(d);
        if (p != null) {
            stop(p, null);
        }
    }

    static void destroyed(DroneEntity d) {
        ServerPlayer p = controlledBy(d);
        if (p != null) {
            stop(p, "message.m6s.drone.lost");
        }
    }

    // ---------------------------------------------------------------- the driver's packets

    public static void input(ServerPlayer p, float forward, float strafe, boolean jump, float yaw, float pitch) {
        DroneEntity d = driven(p);
        if (d != null) {
            d.input(forward, strafe, jump, yaw, pitch);
        }
    }

    public static void action(ServerPlayer p, int action) {
        switch (action) {
            case DroneMessages.Action.ZAP -> com.portvalkyrie.m6s.siege.FieldKit.zap(p, driven(p));
            case DroneMessages.Action.BACK -> {
                if (!com.portvalkyrie.m6s.cctv.Cctv.back(p)) {
                    stop(p, null);
                }
            }
            case DroneMessages.Action.NEXT -> {
                if (!com.portvalkyrie.m6s.match.SiegeMode.on(p) && driven(p) == null && !com.portvalkyrie.m6s.cctv.Cctv.viewing(p)) {
                    return;                  // outside the Siege mode the key starts nothing (match/SiegeMode)
                }
                if (com.portvalkyrie.m6s.match.SiegeMode.planning(p)) {      // the planning phase: no drone, no camera
                    tell(p, "message.m6s.planning", ChatFormatting.GRAY);
                    return;
                }
                // on a camera: the next camera. Driving, or with a drone out: the drones. With none: the cameras, for
                // whoever may use them (the defenders); anyone else is told they have no drone, as before
                if (com.portvalkyrie.m6s.cctv.Cctv.viewing(p)) {
                    com.portvalkyrie.m6s.cctv.Cctv.next(p);
                } else if (driven(p) != null || !dronesOf(p).isEmpty() || !com.portvalkyrie.m6s.cctv.Cctv.enter(p)) {
                    next(p);
                }
            }
            case DroneMessages.Action.SCAN -> {
                if (com.portvalkyrie.m6s.match.SiegeMode.on(p) && !com.portvalkyrie.m6s.match.SiegeMode.planning(p)) {
                    com.portvalkyrie.m6s.match.Scan.start(p);
                }
            }
            case DroneMessages.Action.SCAN_OFF -> com.portvalkyrie.m6s.match.Scan.release(p);
            default -> {
            }
        }
    }

    /** V: drive the nearest drone, or the next one while driving. */
    private static void next(ServerPlayer p) {
        List<DroneEntity> mine = dronesOf(p);
        if (mine.isEmpty()) {
            tell(p, "message.m6s.drone.none", ChatFormatting.GRAY);
            return;
        }
        DroneEntity now = driven(p);
        DroneEntity pick;
        if (now != null) {
            pick = mine.get((mine.indexOf(now) + 1) % mine.size());
            if (pick == now) {
                return;
            }
        } else {
            // 레펠 중에도 드론 보기 허용 (로프 좌석 이동 중은 isPassenger로 제외)
            if (!p.isAlive() || p.isSpectator() || com.portvalkyrie.m6s.siege.Deploys.held(p)) {
                tell(p, "message.m6s.drone.busy", ChatFormatting.GRAY);
                return;
            }
            pick = mine.stream().min(Comparator.comparingDouble(d -> d.distanceToSqr(p))).orElseThrow();
        }
        control(p, pick);
    }

    // ---------------------------------------------------------------- the body left behind

    @SubscribeEvent
    public static void onShoot(GunShootEvent event) {
        if (event.getShooter() instanceof Player p && isDroning(p)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide && isDroning(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onUseItem(PlayerInteractEvent.RightClickItem event) {
        if (!event.getLevel().isClientSide && isDroning(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (!event.getEntity().level().isClientSide && isDroning(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** A hit on the body cuts the link. */
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && CONTROL.containsKey(p.getUUID())) {
            stop(p, "message.m6s.drone.hit");
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            CONTROL.remove(p.getUUID());
            removeAll(p);
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            stop(p, null);
            removeAll(p);
        }
    }

    private static void removeAll(ServerPlayer p) {
        for (ServerLevel level : p.server.getAllLevels()) {
            for (DroneEntity d : level.getEntities(EntityTypeTest.forClass(DroneEntity.class), d -> d.ownedBy(p))) {
                d.discard();
            }
        }
    }

    // ---------------------------------------------------------------- upkeep and intel

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        CONTROL.entrySet().removeIf(e -> {   // drivers whose drone or body is gone
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                return true;
            }
            if (!p.isAlive() || !(p.serverLevel().getEntity(e.getValue()) instanceof DroneEntity d) || !d.isAlive()) {
                M6SNet.sendTo(p, new DroneMessages.View(-1, 0, 0));
                return true;
            }
            return false;
        });
        if (server.getTickCount() % 10 == 0) {
            intel(server);
        }
    }

    /** every drone in a server level (joined, not yet left): the upkeep's list, instead of scanning every entity */
    private static final java.util.Set<DroneEntity> LIVE = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** 월드를 닫음: 다음 월드로 넘어가지 않게 비움 */
    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        LIVE.clear();
        CONTROL.clear();
    }

    @SubscribeEvent
    public static void onJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof DroneEntity d) {
            LIVE.add(d);
        }
    }

    @SubscribeEvent
    public static void onLeave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof DroneEntity d) {
            LIVE.remove(d);
        }
    }

    /** #hs_spot = 1 once a drone of the attacking side has the hostage in its camera. */
    private static void intel(MinecraftServer server) {
        Scoreboard sb = server.getScoreboard();
        Objective obj = sb.getObjective("cod_var");
        if (obj == null) {
            return;
        }
        int att = sb.hasPlayerScore("#hs_att", obj) ? sb.getOrCreatePlayerScore("#hs_att", obj).getScore() : 0;
        boolean spotted = sb.hasPlayerScore("#hs_spot", obj) && sb.getOrCreatePlayerScore("#hs_spot", obj).getScore() >= 1;
        for (DroneEntity d : new ArrayList<>(LIVE)) {
            if (!d.isAlive() || !(d.level() instanceof ServerLevel level)) {
                continue;
            }
            if (spotted || d.jammed() || !attacker(server, d, att)) {    // a jammed camera sees nothing
                continue;
            }
            Vec3 eye = d.getEyePosition();
            Vec3 look = d.lookVector();
            for (HostageEntity h : level.getEntitiesOfClass(HostageEntity.class, d.getBoundingBox().inflate(24))) {
                Vec3 to = h.getEyePosition().subtract(eye);
                if (to.length() <= 24 && to.normalize().dot(look) >= 0.64
                        && level.clip(new ClipContext(eye, h.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, d))
                        .getType() == HitResult.Type.MISS) {
                    spotted = true;
                    sb.getOrCreatePlayerScore("#hs_spot", obj).setScore(1);
                    break;
                }
            }
        }
    }

    /** the drone is the attacking side's, by the datapack's #hs_att as it is now */
    public static boolean attackers(MinecraftServer server, DroneEntity d) {
        Scoreboard sb = server.getScoreboard();
        Objective obj = sb.getObjective("cod_var");
        return attacker(server, d, obj != null && sb.hasPlayerScore("#hs_att", obj) ? sb.getOrCreatePlayerScore("#hs_att", obj).getScore() : 0);
    }

    /** the drone's owner is on the attacking side (#hs_att 1 red, 2 blue, 0 anyone) */
    private static boolean attacker(MinecraftServer server, DroneEntity d, int att) {
        if (att == 0) {
            return true;
        }
        UUID o = d.owner();
        ServerPlayer p = o == null ? null : server.getPlayerList().getPlayer(o);
        Team t = p == null ? null : p.getTeam();
        return t != null && t.getName().equals(att == 1 ? "red" : att == 2 ? "blue" : "");
    }
}
