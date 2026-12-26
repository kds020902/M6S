package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.siege.softwall.SoftFloor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Melee against the map: a swing knocks the barricade or wooden wall the player is looking at (or an enemy's soft
 * breach charge off it). lrtactical's
 * melee weapons never send block hits (their swing is a server request with the entities hit), so
 * LrtMeleeMixin calls {@link #swing} for every swing; a plain punch on a barricade comes through
 * {@link GadgetEvents#onLeftClickBlock}; a TACZ gun bash through {@link #bash} (SiegeEvents.onGunMelee).
 * <p>
 * A punch on a Black Mirror (2026-11-17): in adventure mode (every match) the client never sends a left click on a
 * block its held item has no CanDestroy for (MultiPlayerGameMode.startDestroyBlock returns at
 * Player.blockActionRestricted before any event or packet), and the kits' CanDestroy has no m6s:black_mirror and an
 * empty hand none at all: no punch ever reached the glass. The client sends that one punch itself
 * (client/MirrorPunchClient -> net/MirrorPunchMessage -> {@link #punch}); in survival and creative the left click's
 * START still comes (never both). Every ray here starts where the player's view is, leaning (match/Lean.eye), as the
 * hammer's and the bullets' do.
 * <p>
 * A blow on a standing deployable shield's window (2026-11-17, check 10): its glass breaks, once (ShieldGlass), by every
 * melee here: the punch (survival/creative START, and the adventure-mode punch, which now also goes for a shield's cell),
 * the gun bash and the knife's swing.
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = com.portvalkyrie.m6s.M6S.MODID, bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.FORGE)
public final class Melee {
    /** 나무는 세 번에 한 칸, 바리케이드는 맞은 판자 한 장씩 */
    private static final float WOOD = 7f;
    private static final double REACH = 3.0;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private Melee() {
    }

    public static void swing(ServerPlayer player) {
        if (player.isSpectator() || com.portvalkyrie.m6s.match.SiegeMode.planning(player) || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 eye = com.portvalkyrie.m6s.match.Lean.eye(player);
        Vec3 end = eye.add(player.getLookAngle().scale(REACH));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        Vec3 stop = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;
        if (charge(level, player, eye, stop)) {
            return;
        }
        if (BlackMirror.melee(level, player, eye, end, hit, "lrt_swing") || ShieldGlass.melee(level, player, eye, end, hit, "lrt_swing")) {
            return;
        }
        // 창문 바리케이드 하단 스커트(아래 칸에 매달린 판자) 근접 타격 처리
        BarricadeBlock.Skirt skirt = BarricadeBlock.skirtHit(level, eye, stop);
        if (skirt != null) {
            hit(level, player, skirt.pos(), skirt.y());
            return;
        }
        if (hit.getType() == HitResult.Type.BLOCK) {   // a Black Mirror: its canister goes off, its pane cracks; a shield's window: its glass breaks
            hit(level, player, hit.getBlockPos(), hit.getLocation().y);
        }
    }

    /**
     * R6: a hit knocks an enemy's soft breach charge or cluster charge off the wall (the nearest one on the look before `to`). A plain
     * punch on one comes as an attack instead (ChargeEntity.hurt).
     */
    static boolean charge(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 to) {
        ChargeEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (ChargeEntity c : level.getEntitiesOfClass(ChargeEntity.class, new net.minecraft.world.phys.AABB(eye, to).inflate(0.5), ChargeEntity::isPickable)) {
            java.util.Optional<Vec3> at = c.getBoundingBox().inflate(0.1).clip(eye, to);
            if (at.isPresent() && eye.distanceTo(at.get()) < bestD) {
                best = c;
                bestD = eye.distanceTo(at.get());
            }
        }
        // a cluster charge drilling through steel: its tip on this side of the wall
        for (ClusterDrillEntity tip : level.getEntitiesOfClass(ClusterDrillEntity.class, new net.minecraft.world.phys.AABB(eye, to).inflate(0.5))) {
            java.util.Optional<Vec3> at = tip.getBoundingBox().inflate(0.1).clip(eye, to);
            if (at.isPresent() && eye.distanceTo(at.get()) < bestD) {
                return tip.hit(player);
            }
        }
        if (best == null || !best.breakable() || !best.enemy(player)) {
            return false;
        }
        best.destroyed(level);
        return true;
    }

    /** bashes waiting for their prep time: player -> {game time it lands, reach} */
    private static final Map<UUID, double[]> BASH = new HashMap<>();

    /**
     * A gun bash: `delay` ticks on (when it lands), one hit on the barricade the player then looks at within `reach`.
     * One bash, one hit (a second bash before the first lands replaces it, as TACZ's cooldown allows only one).
     */
    public static void bash(ServerPlayer player, float reach, int delay) {
        if (player.isSpectator() || com.portvalkyrie.m6s.match.SiegeMode.planning(player) || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (delay <= 0) {
            bashNow(level, player, reach);
        } else {
            BASH.put(player.getUUID(), new double[]{level.getGameTime() + delay, reach});
        }
    }

    private static void bashNow(ServerLevel level, ServerPlayer player, double reach) {
        Vec3 eye = com.portvalkyrie.m6s.match.Lean.eye(player);
        Vec3 end = eye.add(player.getLookAngle().scale(reach));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        Vec3 stop = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;
        if (charge(level, player, eye, stop)) {
            return;
        }
        if (BlackMirror.melee(level, player, eye, end, hit, "gun_bash") || ShieldGlass.melee(level, player, eye, end, hit, "gun_bash")) {
            return;
        }
        // 창문 바리케이드 하단 스커트(아래 칸에 매달린 판자) 총기 근접 타격 처리
        BarricadeBlock.Skirt skirt = BarricadeBlock.skirtHit(level, eye, stop);
        if (skirt != null) {
            LAST.put(player.getUUID(), level.getGameTime());
            Breakables.meleeBarricade(level, skirt.pos(), onPanel(level, player, skirt.pos(), skirt.y()));
            return;
        }
        if (hit.getType() == HitResult.Type.BLOCK) {
            // 총 근접은 TaCZ가 간격을 정하므로 바로 앞 타격과 겹쳐도 막지 않음. 바리케이드·나무벽·소프트월 모두 처리함
            LAST.remove(player.getUUID());
            hit(level, player, hit.getBlockPos(), hit.getLocation().y);
        }
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onTick(net.minecraftforge.event.TickEvent.PlayerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)
                || !(p.level() instanceof ServerLevel level)) {
            return;
        }
        double[] b = BASH.get(p.getUUID());
        if (b != null && level.getGameTime() >= b[0]) {
            BASH.remove(p.getUUID());
            if (p.isAlive()) {
                bashNow(level, p, b[1]);
            }
        }
    }

    /** a punch on this block (from a left click: where on it the player's look meets it) */
    public static void hit(ServerLevel level, ServerPlayer player, BlockPos pos) {
        hit(level, player, pos, "fist");
    }

    private static void hit(ServerLevel level, ServerPlayer player, BlockPos pos, String input) {
        if (com.portvalkyrie.m6s.match.SiegeMode.planning(player)) {
            return;                      // the planning phase: nothing is hit (match/Planning)
        }
        Vec3 eye = com.portvalkyrie.m6s.match.Lean.eye(player);
        Vec3 end = eye.add(player.getLookAngle().scale(6));
        BlockHitResult on = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (on.getType() == HitResult.Type.BLOCK && on.getBlockPos().equals(pos)
                && (BlackMirror.melee(level, player, eye, end, on, input) || ShieldGlass.melee(level, player, eye, end, on, input))) {
            return;
        }
        // 창문 바리케이드 하단 스커트 뒤의 벽을 좌클릭했을 때 위쪽 바리케이드 타격으로 연결
        BarricadeBlock.Skirt skirt = BarricadeBlock.skirtHit(level, eye, on.getType() == HitResult.Type.BLOCK ? on.getLocation() : end);
        if (skirt != null) {
            hit(level, player, skirt.pos(), skirt.y());
            return;
        }
        if (MirrorDebug.on() && level.getBlockState(pos).getBlock() instanceof BlackMirrorBlock) {
            MirrorDebug.row(level, player, input, on.getType() == HitResult.Type.BLOCK ? on.getLocation() : null,
                    "the look meets " + (on.getType() == HitResult.Type.BLOCK ? on.getBlockPos().toShortString() : "nothing") + ", not the clicked cell "
                            + pos.toShortString(), "-", "-", "-", "none");
        }
        hit(level, player, pos, on.getType() == HitResult.Type.BLOCK && on.getBlockPos().equals(pos) ? on.getLocation().y : eye.y);
    }

    /** the server's punch for a client in adventure mode (net/MirrorPunchMessage): the cell it clicked on must be a Black Mirror's or a standing shield's, within reach */
    private static final Map<UUID, Long> PUNCH = new HashMap<>();

    public static void punch(ServerPlayer player, BlockPos pos) {
        if (player.isSpectator() || !player.isAlive() || com.portvalkyrie.m6s.match.SiegeMode.planning(player) || !(player.level() instanceof ServerLevel level) || !level.isLoaded(pos)
                || !(level.getBlockState(pos).getBlock() instanceof BlackMirrorBlock || level.getBlockState(pos).getBlock() instanceof DeployShieldBlock)
                || com.portvalkyrie.m6s.match.Lean.eye(player).distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > 36) {
            return;
        }
        long now = level.getGameTime();
        Long last = PUNCH.get(player.getUUID());
        if (last != null && now >= last && now - last < 4) {            // a punch at most every 4 ticks (the vanilla swing's pace)
            return;
        }
        PUNCH.put(player.getUUID(), now);
        hit(level, player, pos, "fist_adv");
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        PUNCH.remove(event.getEntity().getUUID());
        BASH.remove(event.getEntity().getUUID());
    }

    /** 보는 방향이 바리케이드 면과 만나는 자리 (높이는 이미 구한 y, 좌우는 맞은 칸 안으로 맞춤) */
    private static Vec3 onPanel(ServerLevel level, ServerPlayer player, BlockPos pos, double y) {
        BlockState s = level.getBlockState(pos);
        Vec3 mid = BarricadeBlock.plane(s, pos), eye = com.portvalkyrie.m6s.match.Lean.eye(player), look = player.getLookAngle();
        net.minecraft.core.Direction f = s.getValue(BarricadeBlock.FACING), u = f.getClockWise();
        double toward = look.x * f.getStepX() + look.z * f.getStepZ();
        if (Math.abs(toward) < 1e-4) {
            return new Vec3(mid.x, y, mid.z);
        }
        Vec3 at = eye.add(look.scale(((mid.x - eye.x) * f.getStepX() + (mid.z - eye.z) * f.getStepZ()) / toward)).subtract(mid);
        double side = net.minecraft.util.Mth.clamp(at.x * u.getStepX() + at.z * u.getStepZ(), -0.5, 0.5);
        return new Vec3(mid.x + u.getStepX() * side, y, mid.z + u.getStepZ() * side);
    }

    /** a hit on this block at height y (a barricade: the boards there) */
    public static void hit(ServerLevel level, ServerPlayer player, BlockPos pos, double y) {
        long now = level.getGameTime();
        Long last = LAST.get(player.getUUID());
        if (last != null && now - last < 6 && now >= last) {
            return;
        }
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof BarricadeBlock) {
            LAST.put(player.getUUID(), now);
            Breakables.meleeBarricade(level, pos, onPanel(level, player, pos, y));
        } else if (SoftFloor.is(s)) {                 // 마루: 때린 쪽 판에만 작은 구멍 (위에서는 상판, 아래에서는 하판)
            Vec3 eye = com.portvalkyrie.m6s.match.Lean.eye(player);
            BlockHitResult on = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(6)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (on.getType() == HitResult.Type.BLOCK && on.getBlockPos().equals(pos)) {
                LAST.put(player.getUUID(), now);
                boolean broke = SoftFloor.melee(level, pos, on.getLocation(), eye.y > pos.getY() + 0.5);
                level.playSound(null, on.getLocation().x, on.getLocation().y, on.getLocation().z, broke ? SoundEvents.WOOD_BREAK : SoundEvents.WOOD_HIT,
                        SoundSource.BLOCKS, 0.9f, 0.8f);
            }
        } else if (s.getBlock() instanceof BreakableBlock b && b.kind == BreakableBlock.Kind.WOOD) {
            LAST.put(player.getUUID(), now);
            level.playSound(null, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 0.9f, 0.8f);
            Breakables.damage(level, pos, WOOD);
        } else if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s)) {     // the pilot soft wall (siege/softwall): a small hole where the look meets it
            Vec3 eye = com.portvalkyrie.m6s.match.Lean.eye(player);
            BlockHitResult on = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(6)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (on.getType() == HitResult.Type.BLOCK && on.getBlockPos().equals(pos)) {
                LAST.put(player.getUUID(), now);
                level.playSound(null, on.getLocation().x, on.getLocation().y, on.getLocation().z, SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.9f, 0.9f);
                com.portvalkyrie.m6s.siege.softwall.SoftWall.melee(level, on.getLocation());
            }
        }
    }
}
