package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.SledgeMessages;
import com.portvalkyrie.m6s.rappel.RappelGeo;
import com.portvalkyrie.m6s.siege.softwall.SoftFloor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sledge's breaching hammer (R6), on the server. The attack key with it in the main hand starts a swing of
 * {@link #TICKS} (one at a time; everyone who sees the player is told, SledgeClient animates it); at {@link #IMPACT}
 * it lands on what the player then looks at within {@link #REACH}:
 * <ul>
 *   <li>a player or mob: one melee hit of {@link #DAMAGE} (armour counts, as any melee);</li>
 *   <li>a soft wall: an opening 3 wide and 2 high reaching down to the floor when the head lands at body height
 *   ({@link #wallCells}: one hit is a crouching way through), 나무 바닥은 타격점 주변의 두 판만 걷어냄, a hatch
 *   or a barricade: all of it, a deployable shield: gone (each through Breakables, as a charge's hole);</li>
 *   <li>steel, concrete, brick, the solid walls: a clang and sparks, nothing breaks.</li>
 * </ul>
 * What a blow on a block sounds like (2026-11-16) is the user's four named hits of the selected set, each for its own
 * surface and never one for another: a wooden floor or wooden hatch broken, a breakable wall broken, metal struck (the
 * steel reinforcement, the deployable shield), an unbreakable wall that is not steel struck. A barricade's boards have
 * no clip in the set and keep the hit they had; so do the swing and a body.
 * A swing that lands on any of the map's blocks costs one of the hammer's 25; one into the air or a body costs none.
 * On the rope it works the same, on the wall or window in front.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Sledge {
    /** the swing, and the tick of it the head lands at */
    public static final int TICKS = 10, IMPACT = 6;
    public static final double REACH = 2.5;
    private static final float DAMAGE = 12f;
    /** game time each player's swing began */
    private static final Map<UUID, Long> SWINGS = new HashMap<>();

    private Sledge() {
    }

    /** mid-swing (the server's word) */
    public static boolean swinging(Player p) {
        Long at = SWINGS.get(p.getUUID());
        long now = p.level().getGameTime();
        return at != null && now >= at && now - at < TICKS;
    }

    public static boolean holds(Player p) {
        return p.getMainHandItem().is(Siege.SLEDGEHAMMER.get());
    }

    /**
     * The attack key with the hammer out (SledgeMessages.Swing, the client's press number `seq`): a swing, unless one
     * is going or the hands are busy. Either way the presser hears which: Swung with the tick it began at (their own
     * swing is already running on their screen and is put on this clock, so its head lands with the real hit), or
     * Rejected (it is taken back).
     */
    public static void swing(ServerPlayer p, int seq) {
        if (GadgetKeys.hammerDrawn(p)) {
            M6SNet.sendTo(p, new SledgeMessages.Rejected(seq));
            return;
        }
        strikeStart(p, seq);
    }

    static void strikeStart(ServerPlayer p, int seq) {
        long now = p.level().getGameTime();
        Long at = SWINGS.get(p.getUUID());
        if (!holds(p) || !p.isAlive() || p.isSpectator() || at != null && now >= at && now - at < TICKS || p.isPassenger()
                || p.isUsingItem() || Drones.isDroning(p) || Deploys.busy(p)) {
            M6SNet.sendTo(p, new SledgeMessages.Rejected(seq));
            return;
        }
        SWINGS.put(p.getUUID(), now);
        M6SNet.sendAround(p, new SledgeMessages.Swung(p.getId(), seq, now));
        p.serverLevel().playSound(null, p.getX(), p.getEyeY(), p.getZ(), M6S.SLEDGE_SWING.get(), SoundSource.PLAYERS, 0.9f, 0.95f + p.getRandom().nextFloat() * 0.1f);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        Long at = SWINGS.get(p.getUUID());
        if (at == null) {
            return;
        }
        long k = p.level().getGameTime() - at;
        if (k == IMPACT && holds(p) && p.isAlive() && !p.isSpectator() && !p.isPassenger()) {
            impact(p);
        }
        if (k < 0 || k >= TICKS) {
            SWINGS.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SWINGS.remove(event.getEntity().getUUID());
    }

    /** The head lands: the nearest of a body and a block on the look, within reach. */
    private static void impact(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = com.portvalkyrie.m6s.match.Lean.eye(p);      // where the view is, leaning
        Vec3 look = p.getLookAngle();
        Vec3 end = eye.add(look.scale(REACH));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        Vec3 to = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;
        EntityHitResult body = ProjectileUtil.getEntityHitResult(level, p, eye, to, new AABB(eye, to).inflate(1),
                e -> !e.isSpectator() && e.isPickable() && e.getRootVehicle() != p.getRootVehicle());
        if (body != null) {
            strike(level, p, body.getEntity(), look);
        } else if (BlackMirror.canisterHit(level, eye, to, p)) {
            wear(p);                                  // a Black Mirror's canister on the look, before the wall: it goes off
        } else {
            BarricadeBlock.Skirt skirt = BarricadeBlock.skirtHit(level, eye, to);
            if (skirt != null) {
                block(level, p, new BlockHitResult(to, level.getBlockState(skirt.pos()).getValue(BarricadeBlock.FACING).getOpposite(), skirt.pos(), false), look);
            } else if (hit.getType() == HitResult.Type.BLOCK) {
                BlockHitResult on = Breakables.underCovering(level, hit);    // a rug: the floor under it
                block(level, p, on == null ? hit : on, look);
            }
        }
    }

    /** one melee hit (a drone, a mine or an enemy's charge goes as from any hit) */
    private static void strike(ServerLevel level, ServerPlayer p, Entity e, Vec3 look) {
        if (e.hurt(level.damageSources().playerAttack(p), DAMAGE) && e instanceof LivingEntity l) {
            l.knockback(0.5, -look.x, -look.z);
        }
        level.playSound(null, e.getX(), e.getY(0.5), e.getZ(), M6S.SLEDGE_BODY.get(), SoundSource.PLAYERS, 1f, 0.95f + level.random.nextFloat() * 0.1f);
    }

    private static void block(ServerLevel level, ServerPlayer p, BlockHitResult hit, Vec3 look) {
        BlockPos pos = hit.getBlockPos();
        BlockState s = level.getBlockState(pos);
        Block b = s.getBlock();
        Vec3 at = hit.getLocation();
        if (RappelGeo.glass(s)) {                    // a pane goes with its own crash; the hammer is none the worse
            level.destroyBlock(pos, false);
            return;
        }
        if (b instanceof BlackMirrorBlock) {         // a Black Mirror: on its pane, a melee hit (it cracks, once); on the wall round it, nothing
            if (BlackMirror.meleeBlock(level, p, com.portvalkyrie.m6s.match.Lean.eye(p), hit, "sledge")) {
                wear(p);
            }
            return;
        }
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s)) {        // the pilot soft wall (siege/softwall): a hole round the head through the wall; its steel rings it off
            if (!com.portvalkyrie.m6s.siege.softwall.SoftWall.sledge(level, pos, at)) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 10, 0.08, 0.08, 0.08, 0.25);
                level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 6, 0.05, 0.05, 0.05, 0.2);
                level.playSound(null, at.x, at.y, at.z, M6S.S17_SLEDGE_METAL.get(), SoundSource.PLAYERS, 1.1f, 1f);
                wear(p);
                return;
            }
            Direction out = com.portvalkyrie.m6s.siege.softwall.SoftWall.toward(s, pos, p.getEyePosition());
            clearFurniture(level, List.of(pos), out);
            level.playSound(null, at.x, at.y, at.z, M6S.S17_SLEDGE_DRYWALL.get(), SoundSource.PLAYERS, 1.2f, 1f);
            wear(p);
            return;
        }
        List<BlockPos> cells;
        Direction normal;
        net.minecraft.sounds.SoundEvent sound = M6S.SLEDGE_HIT.get();   // a barricade: as it was (the set has none for it)
        if (BarricadeBlock.standing(s) || BarricadeBlock.hasSkirt(s)) {            // every board, flung off the way the head goes (the straps stay)
            Direction out = s.getValue(BarricadeBlock.FACING);
            Vec3 n = new Vec3(out.getStepX(), 0, out.getStepZ());
            Breakables.rip(level, pos, p.position().subtract(BarricadeBlock.plane(s, pos)).dot(n) < 0 ? out : out.getOpposite());
            cells = List.of();
            normal = out;
        } else if (b instanceof DeployShieldBlock) {  // knocked flat, both halves
            Breakables.destroy(level, pos);
            cells = List.of();
            normal = Direction.UP;
            sound = M6S.S17_SLEDGE_METAL.get();      // "철 재질 때림": its steel plate (its own break sound is Breakables')
        } else if (b instanceof HatchBlock) {        // the whole hatch (a 2 x 2 or 3 x 3 is one)
            List<BlockPos> unit = Breakables.hatchUnit(level, pos);
            cells = unit.isEmpty() ? List.of(pos) : unit;
            normal = Direction.UP;
            sound = M6S.S17_SLEDGE_WOOD_FLOOR.get();   // "나무 바닥 부숨": the wooden hatch is floor
        } else if (boards(level, pos)) {
            // 바닥 망치 범위 1.2배 적용 (반경 0.75 -> 0.90, 지름 1.8칸)
            if (!SoftFloor.breach(level, pos, at, 0.9)) {
                return;
            }
            cells = List.of();
            if (SoftFloor.support(level, pos, Direction.UP, Vec3.atCenterOf(pos), 0.25) < 0.5) {
                clearFurniture(level, List.of(pos), Direction.UP);
            }
            normal = Direction.UP;
            sound = M6S.S17_SLEDGE_WOOD_FLOOR.get();   // "나무 바닥 부숨"
        } else if (soft(s)) {
            normal = hit.getDirection().getAxis().isHorizontal() ? hit.getDirection() : p.getDirection().getOpposite();
            cells = wallCells(level, pos, at, normal);
            sound = M6S.S17_SLEDGE_DRYWALL.get();      // "부술수 있는 석고벽"
        } else if (hard(s)) {                        // steel and masonry: the head rings off it
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 10, 0.08, 0.08, 0.08, 0.25);
            level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 6, 0.05, 0.05, 0.05, 0.2);
            // "철 재질 때림" on the steel reinforcement, "강철이 아닌 부술수 없는 벽 때림" on concrete, brick, the solid walls and joists
            level.playSound(null, at.x, at.y, at.z, (b == Siege.REINFORCED.get() ? M6S.S17_SLEDGE_METAL : M6S.S17_SLEDGE_HARD_WALL).get(),
                    SoundSource.PLAYERS, 1.1f, 1f);
            wear(p);
            return;
        } else {
            return;                                  // not the map's to break or to ring
        }
        cells.forEach(c -> Breakables.destroy(level, c));
        clearFurniture(level, cells, normal);
        // the set's clips at their own pitch; the old hit (a barricade) varied as it always did
        level.playSound(null, at.x, at.y, at.z, sound, SoundSource.PLAYERS, 1.2f,
                sound == M6S.SLEDGE_HIT.get() ? 0.92f + level.random.nextFloat() * 0.12f : 1f);
        wear(p);
    }

    /** one of the hammer's swings used (none in creative) */
    private static void wear(ServerPlayer p) {
        p.getMainHandItem().hurtAndBreak(1, p, x -> x.broadcastBreakEvent(InteractionHand.MAIN_HAND));
    }

    /** a breakable wooden wall cell (not a floor, a hatch or a barricade's panel; steel is no BreakableBlock) */
    private static boolean soft(BlockState s) {
        return s.getBlock() instanceof BreakableBlock b && b.kind == BreakableBlock.Kind.WOOD && !Siege.isFloor(s)
                && !(b instanceof BarricadeBlock) && !(b instanceof HatchBlock) && !(b instanceof FloorBlock);
    }

    /** how high above the wall's foot a hit still opens down to the floor (blocks): the two rows a body stands in */
    public static final double BODY = 2.0;

    /** what the hammer only rings off: steel, concrete and brick, the solid and outer walls, bare joists */
    private static boolean hard(BlockState s) {
        Block b = s.getBlock();
        return b == Siege.REINFORCED.get() || b instanceof SolidWallBlock || b instanceof FloorJoistsBlock
                || b instanceof BreakableBlock k && k.kind == BreakableBlock.Kind.CONCRETE;
    }

    /**
     * 타격한 열과 좌우 한 열씩 부숨. 몸 높이에서는 바닥부터 최소 두 줄을 열고,
     * 높은 곳에서는 타격한 줄과 가까운 한 줄만 엶. 바닥과 강화벽은 제외.
     */
    public static List<BlockPos> wallCells(BlockGetter level, BlockPos pos, Vec3 at, Direction normal) {
        Direction.Axis across = normal.getClockWise().getAxis();
        Direction side = Direction.fromAxisAndDirection(across, Direction.AxisDirection.POSITIVE);
        int below = 0;
        while (below < 8 && soft(level.getBlockState(pos.below(below + 1)))) {
            below++;
        }
        int foot = pos.getY() - below;
        List<Integer> rows = new ArrayList<>();
        if (at.y - foot < BODY) {
            int top = Math.max(pos.getY(), soft(level.getBlockState(pos.atY(foot + 1))) ? foot + 1 : foot);
            for (int y = foot; y <= top; y++) {
                rows.add(y);
            }
        } else {
            rows.add(pos.getY());
            Direction row = pick(level, pos, at.y - pos.getY() < 0.5 ? Direction.DOWN : Direction.UP);
            if (row != null) {
                rows.add(pos.getY() + row.getStepY());
            }
        }
        List<BlockPos> cells = new ArrayList<>();
        for (int y : rows) {
            BlockPos c = pos.atY(y);
            if (y == pos.getY() || soft(level.getBlockState(c))) {
                cells.add(c);
            }
            if (soft(level.getBlockState(c.relative(side)))) {
                cells.add(c.relative(side));
            }
            if (soft(level.getBlockState(c.relative(side.getOpposite())))) {
                cells.add(c.relative(side.getOpposite()));
            }
        }
        return cells;
    }

    /** `want` if the wall goes on that way from `pos`, else the other way, else null */
    private static Direction pick(BlockGetter level, BlockPos pos, Direction want) {
        return soft(level.getBlockState(pos.relative(want))) ? want
                : soft(level.getBlockState(pos.relative(want.getOpposite()))) ? want.getOpposite() : null;
    }

    private static boolean boards(BlockGetter level, BlockPos pos) {
        return FloorJoistsBlock.woodOf(level.getBlockState(pos)) != null || SoftFloor.partial(level, pos);
    }

    /**
     * The furniture in the opening's way goes with it, as with a charge's hole: a cell either side of each opened
     * cell along `normal`, nothing dropped; paintings and frames on those cells too.
     */
    private static void clearFurniture(ServerLevel level, List<BlockPos> cells, Direction normal) {
        for (BlockPos c : cells) {
            for (BlockPos p : new BlockPos[]{c.relative(normal), c.relative(normal.getOpposite())}) {
                if (Breakables.furniture(level.getBlockState(p))) {
                    Breakables.removeFurniture(level, p, false);
                }
            }
            for (HangingEntity h : level.getEntitiesOfClass(HangingEntity.class, new AABB(c).inflate(0.6))) {
                level.sendParticles(ParticleTypes.POOF, h.getX(), h.getY(), h.getZ(), 6, 0.2, 0.2, 0.2, 0.02);
                h.discard();
            }
        }
    }
}
