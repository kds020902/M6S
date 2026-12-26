package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.DeployMessage;
import com.portvalkyrie.m6s.net.M6SNet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R6-style deploys. In the hostage mode (the Siege controls on, match/Lean) the interact key starts and holds them
 * (siege/Interact): a barricade needs no kit and uses none up, a reinforcement takes one from anywhere in the
 * inventory when it is done. Out of the mode, as before: hold the kit and crouch.
 * <ul>
 *   <li>Barricade kit facing a doorway or window 2 or 4 wide (the user; up to 3 high): R6's barricade on the
 *   player's side, in the room cells in front of the opening, flush against it (BarricadeBlock), 3 s. A window
 *   keeps its glass. Any other width is refused.</li>
 *   <li>Reinforcement facing a wooden wall: steel over two columns floor to ceiling (connected wood only), or
 *   looking down at a wooden floor or hatch: a 2 x 2 patch (a big hatch whole, 3 x 3 too), 2 s. The defenders' side is the player's side. As in
 *   Siege: the folded unit is set down at the foot of the wall, raised by its top frame as the slats unfold from the
 *   floor up, the lock lever is thrown and the anchors go through (on a hatch: the folded unit is set down across it,
 *   its panels turn flat outward, the lever is swung and the bolts go in). Both in the installer's own view, first
 *   person included. Its sound is three pieces of the user's clip (Cues.REINFORCE), the clank on the lock
 *   (DeployClient.LOCK).</li>
 * </ul>
 * Clients draw the motion and a ghost of what is going up (DeployClient). Letting go (of the key; of crouch, or
 * switching item) or walking off cancels; out of the mode one item per deploy, and the player must stand up before the
 * next one.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Deploys {
    public enum Kind {
        BARRICADE(60), WALL(40), FLOOR(40);   // the barricade 3 s (its sound: Cues.BARRICADE)

        public final int duration;

        Kind(int duration) {
            this.duration = duration;
        }
    }

    /**
     * Where a wall reinforcement is done from (R6: the panel's middle): on the floor in front of the panel, centred
     * along it and 0.7 off its face, or the nearest spot with room for the player within 1.5 of that; null if none.
     * World reads only: the client glides its own player there (DeployClient), the server leaves it be.
     */
    public static Vec3 standSpot(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player p, List<BlockPos> cells,
                                 Direction dir) {
        if (!dir.getAxis().isHorizontal() || cells.isEmpty()) {
            return null;
        }
        Direction.Axis along = dir.getClockWise().getAxis();
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, minY = Integer.MAX_VALUE;
        for (BlockPos c : cells) {
            lo = Math.min(lo, c.get(along));
            hi = Math.max(hi, c.get(along));
            minY = Math.min(minY, c.getY());
        }
        double mid = (lo + hi + 1) / 2.0;
        double face = cells.get(0).get(dir.getAxis()) + 0.5 + 0.5 * dir.getAxisDirection().getStep();
        double y = Math.abs(p.getY() - minY) < 0.6 ? p.getY() : minY;
        Vec3 ideal = null, best = null;
        double bestD = Double.MAX_VALUE;
        for (double off : new double[]{0.7, 0.85, 0.55, 1.0, 1.2}) {
            for (double s : new double[]{0, 0.25, -0.25, 0.5, -0.5, 0.75, -0.75, 1.0, -1.0, 1.25, -1.25}) {
                double a = mid + s, n = face + dir.getAxisDirection().getStep() * off;
                Vec3 at = along == Direction.Axis.X ? new Vec3(a, y, n) : new Vec3(n, y, a);
                if (ideal == null) {
                    ideal = at;
                }
                double d = at.distanceTo(ideal);
                if (d > 1.5 || d >= bestD) {
                    continue;
                }
                BlockPos under = BlockPos.containing(at.x, y - 0.5, at.z);
                if (level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(at))
                        && !level.getBlockState(under).getCollisionShape(level, under).isEmpty()) {
                    best = at;
                    bestD = d;
                }
            }
        }
        return best;
    }

    /** What goes up: the cells, and dir = out through the opening (barricade) or the defenders' side (reinforcement). */
    public record Plan(Kind kind, List<BlockPos> cells, Direction dir) {
        Vec3 centre() {
            double x = 0, y = 0, z = 0;
            for (BlockPos p : cells) {
                x += p.getX() + 0.5;
                y += p.getY() + 0.5;
                z += p.getZ() + 0.5;
            }
            return new Vec3(x / cells.size(), y / cells.size(), z / cells.size());
        }

        BlockPos at() {
            return BlockPos.containing(centre());
        }
    }

    /** a deploy going up: its plan, and the hold (crouched, the same item, the same world, near it, the wood still there) */
    private record Job(ServerLevel level, Plan plan, HoldJob<Plan> hold, int batch) {
    }

    private static final double REACH = 3.5;
    private static final Map<UUID, Job> JOBS = new HashMap<>();
    /** each player's running deploy's number (in its start and its stop message: clients tell deploys apart by it) */
    private static final Map<UUID, Integer> ATTEMPT = new HashMap<>();

    /** a barricade or reinforcement going up for this player (or a barricade coming down: BarricadePry) */
    public static boolean busy(net.minecraft.world.entity.player.Player p) {
        return JOBS.containsKey(p.getUUID()) || BarricadePry.busy(p);
    }
    /** players who must let go of crouch before the next deploy */
    private static final Set<UUID> RELEASE = new HashSet<>();
    private static final Map<UUID, Long> HINT = new HashMap<>();

    private Deploys() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        UUID id = player.getUUID();
        Item held = player.getMainHandItem().getItem();
        boolean crouch = player.isShiftKeyDown() && !player.isSpectator() && player.isAlive();
        Job job = JOBS.get(id);
        if (job != null) {
            job.hold.tick();
            return;
        }
        if (!crouch) {
            RELEASE.remove(id);
            return;
        }
        boolean kit = held == Siege.BARRICADE_KIT.get();
        boolean steel = held == Siege.REINFORCEMENT.get();
        if (!(kit || steel) || RELEASE.contains(id) || com.portvalkyrie.m6s.match.Lean.controls(player)    // in the mode: the interact key's
                || !com.portvalkyrie.m6s.match.SiegeMode.gadgets(player)) {                                      // outside it: creative only

            return;
        }
        String[] fail = new String[1];
        Plan plan = kit ? findBarricade(level, player, fail) : findReinforcement(level, player, fail);
        if (plan == null) {
            long now = level.getGameTime();
            Long last = HINT.get(id);
            if (last == null || now - last >= 20 || now < last) {
                HINT.put(id, now);
                String key = fail[0] != null ? fail[0] : kit ? "message.m6s.barricade.no_opening" : "message.m6s.reinforce.no_wood";
                player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GOLD), true);
            }
            return;
        }
        start(level, player, plan, false);
    }

    /**
     * A deploy begins. key: by the interact key (siege/Interact), which keeps it going while it is held, needs nothing
     * in the hand, and for a reinforcement one still in the inventory; else by the crouch with the kit in hand, which
     * both have to stay.
     */
    static void start(ServerLevel level, ServerPlayer player, Plan plan, boolean key) {
        if (plan.kind != Kind.BARRICADE && JOBS.values().stream().anyMatch(job ->
                job.level == level && job.plan.kind != Kind.BARRICADE
                        && !java.util.Collections.disjoint(job.plan.cells, plan.cells))) {
            if (!key) RELEASE.add(player.getUUID());
            player.displayClientMessage(Component.translatable("message.m6s.reinforce.busy").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        int batch = plan.kind == Kind.BARRICADE || player.getAbilities().instabuild ? -1 : batch(player);
        if (batch >= 0 && teamStock(player) <= 0) {
            player.displayClientMessage(Component.translatable("message.m6s.reinforce.none"), true);
            return;
        }
        Item item = player.getMainHandItem().getItem();
        HoldJob<Plan> hold = HoldJob.of(player, plan, plan.kind.duration)
                .check(h -> {
                    boolean still = !player.isSpectator() && player.isAlive() && com.portvalkyrie.m6s.match.SiegeMode.gadgets(player) && (key
                            ? Interact.held(player) && (plan.kind == Kind.BARRICADE || player.getAbilities().instabuild || batch >= 0 || reinforcements(player) > 0)
                            : player.isShiftKeyDown() && player.getMainHandItem().getItem() == item);
                    return !still || player.level() != level
                            || (batch >= 0 && (batch(player) != batch || stockScore(player).getScore() <= 0))
                            || (batch < 0 && plan.kind != Kind.BARRICADE && !player.getAbilities().instabuild && batch(player) >= 0)
                            || !withinReach(player, plan) || !stillValid((ServerLevel) player.level(), plan)
                            ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> finish((ServerLevel) player.level(), player, plan, key, batch))
                .ended(e -> stop(player, plan.kind, true));
        JOBS.put(player.getUUID(), new Job(level, plan, hold, batch));
        // the deploy's sound is each client's to play from this message (DeployClient, SoundCues): a bundle of pieces
        // per deploying player and attempt, so a cancel stops that one alone
        int attempt = Cues.nextAttempt();
        ATTEMPT.put(player.getUUID(), attempt);
        M6SNet.sendAround(player, new DeployMessage(player.getId(), attempt, plan.kind, plan.cells, plan.dir, plan.kind.duration));
    }

    public static int clientStock = -1;

    private static net.minecraft.world.scores.Score stockScore(ServerPlayer p) {
        var sb = p.getScoreboard();
        return sb.getOrCreatePlayerScore("#hs_stock", sb.getObjective("cod_var"));
    }

    // 둘러보기와 기존 데이터팩은 개인 인벤토리 유지
    private static int batch(ServerPlayer p) {
        if (!p.getTags().contains("hs_in") || p.getTags().contains("hs_tour")) return -1;
        var sb = p.getScoreboard();
        var o = sb.getObjective("cod_var");
        if (o == null || !sb.hasPlayerScore("#hs_batch", o)) return -1;
        int phase = sb.getOrCreatePlayerScore("#hs_phase", o).getScore();
        if (!p.getTags().contains("hs_def") || p.getTags().contains("hs_dead")
                || !com.portvalkyrie.m6s.match.SiegeMode.active(p) || (phase != 1 && phase != 2)) return 0;
        return sb.getOrCreatePlayerScore("#hs_batch", o).getScore();
    }

    // 진행 중인 작업만 예약으로 계산해 취소·로그아웃 때 자동 반환
    public static int teamStock(ServerPlayer p) {
        int batch = batch(p);
        if (batch <= 0) return -1;
        int available = stockScore(p).getScore();
        for (Job j : JOBS.values()) {
            if (j.level == p.serverLevel() && j.batch == batch) available--;
        }
        return Math.max(0, available);
    }

    public static int reinforcements(net.minecraft.world.entity.player.Player p) {
        if (p.level().isClientSide && clientStock >= 0) return clientStock;
        if (p instanceof ServerPlayer sp && batch(sp) >= 0) return Math.max(0, teamStock(sp));
        return p.getInventory().countItem(Siege.REINFORCEMENT.get());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        JOBS.remove(id);
        ATTEMPT.remove(id);
        RELEASE.remove(id);
        HINT.remove(id);
    }

    private static String prefix(Kind kind) {
        return kind == Kind.BARRICADE ? "message.m6s.barricade." : "message.m6s.reinforce.";
    }

    private static void stop(ServerPlayer player, Kind kind, boolean cancelled) {
        JOBS.remove(player.getUUID());
        RELEASE.add(player.getUUID());
        Integer attempt = ATTEMPT.remove(player.getUUID());
        M6SNet.sendAround(player, DeployMessage.stop(player.getId(), attempt == null ? 0 : attempt, cancelled));
        if (cancelled) {
            // the panel drops back, the roll goes; its sound is cut by the clients that play it (the stop message)
            player.displayClientMessage(Component.translatable(prefix(kind) + "cancelled").withStyle(ChatFormatting.GRAY), true);
        }
    }

    // the progress is the player's own gauge (client/HoldGauge, from the deploy's message)

    private static void finish(ServerLevel level, ServerPlayer player, Plan plan, boolean key, int batch) {
        if (plan.kind == Kind.BARRICADE) {
            Map<BlockPos, BlockState> states = BarricadeBlock.layout(level, plan.cells, plan.dir);
            for (BlockPos c : plan.cells) {
                level.setBlock(c, states.get(c), 3);
            }
            Breakables.resetBarricade(level, plan.cells);
            pushOut(level, plan.cells);
            // no sound of its own: the clip's nails (ticks 34, 44) and knock (52) have just been heard (Cues.BARRICADE)
        } else {
            BlockState steel = Siege.REINFORCED.get().defaultBlockState().setValue(ReinforcedWallBlock.FACING, plan.dir);
            List<HatchBlock.Quad> quads = new ArrayList<>();   // a big hatch stays one plate: its places carry over
            List<Integer> sizes = new ArrayList<>();
            for (BlockPos c : plan.cells) {
                BlockState was = level.getBlockState(c);
                boolean hatch = was.getBlock() instanceof HatchBlock;
                quads.add(hatch ? was.getValue(HatchBlock.QUAD) : HatchBlock.Quad.SINGLE);
                sizes.add(hatch ? was.getValue(HatchBlock.SIZE) : 2);
            }
            // a floor plate faces up and has no left or right (getClockWise() throws for UP)
            Direction left = plan.dir.getAxis().isHorizontal() ? plan.dir.getClockWise() : Direction.NORTH;
            for (int i = 0; i < plan.cells.size(); i++) {
                BlockPos c = plan.cells.get(i);
                if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(level.getBlockState(c))) {      // the pilot soft wall: its steel layer on the defenders' face, its record kept
                    com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforce(level, c, plan.dir);
                    continue;
                }
                boolean below = plan.cells.contains(c.below());
                boolean above = plan.cells.contains(c.above());
                level.setBlock(c, steel.setValue(ReinforcedWallBlock.PART, ReinforcedWallBlock.partFor(plan.dir, below, above))
                        .setValue(ReinforcedWallBlock.QUAD, quads.get(i)).setValue(ReinforcedWallBlock.SIZE, sizes.get(i))
                        .setValue(ReinforcedWallBlock.SIDE, ReinforcedWallBlock.sideFor(plan.dir, plan.cells.contains(c.relative(left)),
                                plan.cells.contains(c.relative(left.getOpposite())))), 3);
            }
            for (BlockPos c : plan.cells) {
                BlockState st = level.getBlockState(c);
                if (st.getBlock() instanceof ReinforcedWallBlock rw) {
                    WallHoles.filled(level, c);
                    BlockState fixed = rw.shaped(st, level, c);
                    if (fixed != st) {
                        level.setBlock(c, fixed, 3);
                    }
                }
            }
        }
        if (batch > 0) {
            var stock = stockScore(player);
            stock.setScore(stock.getScore() - 1);
        } else if (!player.getAbilities().instabuild) {
            if (!key) {
                player.getMainHandItem().shrink(1);
            } else if (plan.kind != Kind.BARRICADE) {    // by the key: a barricade costs nothing, a reinforcement one from wherever it is
                net.minecraft.world.entity.player.Inventory inv = player.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    if (inv.getItem(i).is(Siege.REINFORCEMENT.get())) {
                        inv.getItem(i).shrink(1);
                        break;
                    }
                }
            }
        }
        player.displayClientMessage(Component.translatable(prefix(plan.kind) + "done").withStyle(ChatFormatting.GREEN), true);
        stop(player, plan.kind, false);
    }

    private static boolean withinReach(ServerPlayer player, Plan plan) {
        if (plan.kind == Kind.BARRICADE) return player.position().distanceTo(plan.centre()) <= REACH + 1;
        Vec3 eye = player.getEyePosition();
        return plan.cells.stream().anyMatch(c -> eye.distanceToSqr(Vec3.atCenterOf(c)) <= (REACH + 1) * (REACH + 1));
    }

    private static boolean stillValid(ServerLevel level, Plan plan) {
        for (BlockPos c : plan.cells) {
            BlockState s = level.getBlockState(c);
            boolean ok = switch (plan.kind) {
                case BARRICADE -> BarricadeBlock.room(s);
                case WALL -> wallCell(level, c, plan.dir) && !((s.isAir() || com.portvalkyrie.m6s.siege.softwall.SoftWall.open(level, c)) && occupied(level, c));
                case FLOOR -> s.getBlock() instanceof HatchBlock && isFloorWood(s);
            };
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- reinforcement

    /**
     * The wooden wall the player looks at (a piece of it still standing; holes broken in it are covered too): its
 * column and the next one on the side of the crosshair, floor to
     * ceiling (connected wall wood only: the storey's floorboards and hatches above and below never
     * join a wall); or the hatch looked down at (R6: hatches only, never plain floorboards): a big hatch (2 x 2 or
     * 3 x 3) whole, a single one on its own. World and player reads only (the client asks too, for its prompt; it uses the synced wood holes). fail[0], when given: why not, when it is not the usual.
     */
    static Plan findReinforcement(Level level, net.minecraft.world.entity.player.Player player, String[] fail) {
        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = Breakables.underCovering(level, level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)));   // a rug on a hatch: the hatch
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = hit.getBlockPos();
        Direction face = hit.getDirection();
        List<BlockPos> cells = new ArrayList<>();
        BlockState aimed = level.getBlockState(pos);
        if (face == Direction.UP) {
            if (!isFloorWood(aimed)) {
                return null;
            }
            if (!(aimed.getBlock() instanceof HatchBlock)) {   // R6: floorboards can't be, only hatches
                why(fail, "message.m6s.reinforce.hatch_only");
                return null;
            }
            List<BlockPos> hatch = Breakables.hatchUnit(level, pos);
            if (hatch.size() >= 4) {   // a big hatch is reinforced whole
                return new Plan(Kind.FLOOR, hatch, Direction.UP);
            }
            cells.add(pos);            // a single hatch on its own, never the boards round it
            return new Plan(Kind.FLOOR, cells, Direction.UP);
        }
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(aimed)) {      // the pilot soft wall: the steel goes on the face the player is on (its holes and ends have other faces)
            face = com.portvalkyrie.m6s.siege.softwall.SoftWall.toward(aimed, pos, eye);
        }
        if (face.getAxis() == Direction.Axis.Y || !isWallWood(aimed) && !com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforceable(level, pos)) {
            return null;
        }
        // the aimed column's wood, floor to ceiling; the straight run of columns along the face with the same span
        // (wood, or steel already up on this face); the panel of it the aimed column is in
        List<Integer> span = new ArrayList<>();
        // 최대 3열, 패킷당 64칸 한도 안에서 전체 높이 확인
        int bottom = pos.getY();
        while (bottom > level.getMinBuildHeight() && wallCell(level, pos.atY(bottom - 1), face)) {
            bottom--;
            if (pos.getY() - bottom >= 21) return null;
        }
        for (int y = bottom; y < level.getMaxBuildHeight() && wallCell(level, pos.atY(y), face); y++) {
            if (span.size() >= 21) return null;
            span.add(y);
        }
        Direction plus = Direction.fromAxisAndDirection(face.getClockWise().getAxis(), Direction.AxisDirection.POSITIVE);
        int lo = 0, hi = 0;
        while (lo < 32 && inRun(level, pos.relative(plus, -(lo + 1)), span, face)) {
            lo++;
        }
        while (hi < 32 && inRun(level, pos.relative(plus, hi + 1), span, face)) {
            hi++;
        }
        if (lo + hi + 1 < 2) {
            why(fail, "message.m6s.reinforce.narrow");
            return null;
        }
        int[] panel = ReinforcedWallBlock.panelOf(lo + hi + 1, lo);
        for (int i = panel[0]; i <= panel[1]; i++) {
            BlockPos col = pos.relative(plus, i - lo);
            for (int y : span) {
                if (!wallCell(level, col.atY(y), face)) {
                    return null;                // part of it is steel already
                }
                if ((level.getBlockState(col.atY(y)).isAir() || com.portvalkyrie.m6s.siege.softwall.SoftWall.open(level, col.atY(y))) && occupied(level, col.atY(y))) {
                    why(fail, "message.m6s.reinforce.blocked");
                    return null;                // someone is in the hole
                }
                cells.add(col.atY(y));
            }
        }
        return new Plan(Kind.WALL, cells, face);
    }

    private static void why(String[] fail, String key) {
        if (fail != null) {
            fail[0] = key;
        }
    }

    /** a column of the same wall run: wood (or this face's steel) over the whole span */
    private static boolean inRun(Level level, BlockPos col, List<Integer> span, Direction face) {
        for (int y : span) {
            BlockState s = level.getBlockState(col.atY(y));
            boolean steel = s.getBlock() instanceof ReinforcedWallBlock && s.getValue(ReinforcedWallBlock.FACING) == face
                    || com.portvalkyrie.m6s.siege.softwall.SoftWall.steelOn(level, col.atY(y), face);    // (a pilot soft wall's steel on this face)
            if (!steel && !wallCell(level, col.atY(y), face)) {
                return false;
            }
        }
        return !span.isEmpty();
    }

    /**
     * part of a wooden wall: its wood, or a hole broken in it (R6: holes don't stop a reinforcement). Wood holes are synced to the client.
     */
    private static boolean wallCell(Level level, BlockPos p) {
        return isWallWood(level.getBlockState(p)) || com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforceable(level, p) || Breakables.wallHole(level, p);
    }

    /** 이 면으로 보강할 수 있는 칸인지 확인. 시범 벽은 벽 면 방향이 맞아야 함 (ㄱ자·T자에서 다른 방향 벽 제외) */
    private static boolean wallCell(Level level, BlockPos p, Direction face) {
        BlockState s = level.getBlockState(p);
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s) && com.portvalkyrie.m6s.siege.softwall.SoftWall.side(s, face) < 0) {
            return false;
        }
        return wallCell(level, p);
    }

    /** someone (a player, the hostage, a drone) is in this cell: steel can't go up through them */
    private static boolean occupied(Level level, BlockPos p) {
        return !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new AABB(p).deflate(0.05), e -> e.isAlive() && !e.isSpectator()).isEmpty();
    }

    /** wooden wall: drywall, wallpaper, siding (not the floorboards and hatches) */
    private static boolean isWallWood(BlockState s) {
        return s.getBlock() instanceof BreakableBlock b && b.kind == BreakableBlock.Kind.WOOD && !Siege.isFloor(s);
    }

    private static boolean isFloorWood(BlockState s) {
        return Siege.isFloor(s);
    }

    // ---------------------------------------------------------------- barricade

    /** 몸이 다른 일에 묶여 드론이나 카메라를 못 여는 상태: 탈것, 설치, 슬렛지, 쓰러짐 */
    public static boolean held(ServerPlayer p) {
        return p.isPassenger() || busy(p) || Sledge.swinging(p) || com.portvalkyrie.m6s.rappel.Rappel.isBleeding(p);
    }

    /** an opening's cell: air, a window's glass, or a rug on its floor (the floor is under the rug) */
    static boolean open(BlockState s) {
        return s.isAir() || com.portvalkyrie.m6s.rappel.RappelGeo.glass(s) || s.getBlock() instanceof CarpetBlock;
    }

    /** Anyone standing in the new panel steps back off it, to the side they are on. */
    private static void pushOut(ServerLevel level, List<BlockPos> cells) {
        for (BlockPos c : cells) {
            BlockState s = level.getBlockState(c);
            if (!(s.getBlock() instanceof BarricadeBlock) || s.getCollisionShape(level, c).isEmpty()) {
                continue;
            }
            AABB panel = s.getCollisionShape(level, c).bounds().move(c);
            Direction f = s.getValue(BarricadeBlock.FACING);
            Direction.Axis ax = f.getAxis();
            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, panel.inflate(0.01))) {
                if (!p.getBoundingBox().intersects(panel) || p.isSpectator()) {
                    continue;
                }
                double mid = (panel.min(ax) + panel.max(ax)) / 2, at = ax == Direction.Axis.X ? p.getX() : p.getZ();
                double to = at < mid ? panel.min(ax) - p.getBbWidth() / 2 - 0.02 : panel.max(ax) + p.getBbWidth() / 2 + 0.02;
                p.teleportTo(ax == Direction.Axis.X ? to : p.getX(), p.getY(), ax == Direction.Axis.Z ? to : p.getZ());
            }
        }
    }

    /**
     * The doorway or window the player faces (one or two blocks ahead): the barricade's cells are the room cells in
     * front of it on the player's side, which must be free (air, a torn-down barricade's straps, a rug). World and
     * player reads only (the client asks too). fail[0], when given: why not, when it is not the usual.
     */
    static Plan findBarricade(Level level, net.minecraft.world.entity.player.Player player, String[] fail) {
        Direction facing = player.getDirection();
        BlockPos feet = player.blockPosition();
        for (int d : new int[]{1, 2}) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos c = feet.relative(facing, d).above(dy);
                if (!open(level.getBlockState(c))) {
                    continue;
                }
                List<BlockPos> hole = opening(level, c, facing.getClockWise().getAxis());
                if (hole == null) {
                    continue;
                }
                if (hole.stream().anyMatch(o -> WallHoles.brokenWall(level, o))) {
                    why(fail, "message.m6s.barricade.broken_wall");   // a hole broken in a wall, not the map's doorway or window
                    continue;
                }
                long wide = hole.stream().mapToInt(o -> o.get(facing.getClockWise().getAxis())).distinct().count();
                if (wide != 2 && wide != 4) {
                    why(fail, "message.m6s.barricade.bad_width");
                    continue;                                  // the real one may stand further on
                }
                List<BlockPos> cells = new ArrayList<>();
                for (BlockPos o : hole) {
                    BlockPos r = o.relative(facing.getOpposite());
                    BlockState s = level.getBlockState(r);
                    if (BarricadeBlock.standing(s)) {
                        why(fail, "message.m6s.barricade.already");
                        return null;
                    }
                    if (!BarricadeBlock.room(s)) {
                        why(fail, "message.m6s.barricade.no_room");
                        return null;
                    }
                    cells.add(r);
                }
                return new Plan(Kind.BARRICADE, cells, facing);
            }
        }
        return null;
    }

    /**
     * The opening (air or glass) containing start, at most 4 wide along `axis` and 3 high: a hole in a wall (inWall),
     * no full block in front or behind (a passage, not a niche).
     */
    static List<BlockPos> opening(net.minecraft.world.level.BlockGetter level, BlockPos start, Direction.Axis axis) {
        BlockPos floor = start;
        for (int i = 0; i < 3 && open(level.getBlockState(floor.below())); i++) {
            floor = floor.below();
        }
        if (open(level.getBlockState(floor.below()))) {
            return null;
        }
        Direction along = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        BlockPos lo = floor;
        BlockPos hi = floor;
        int width = 1;
        while (open(level.getBlockState(lo.relative(along.getOpposite()))) && width <= 4) {
            lo = lo.relative(along.getOpposite());
            width++;
        }
        while (open(level.getBlockState(hi.relative(along))) && width <= 4) {
            hi = hi.relative(along);
            width++;
        }
        if (width > 4 || open(level.getBlockState(lo.relative(along.getOpposite()))) || open(level.getBlockState(hi.relative(along)))) {
            return null;
        }
        int h = 0;
        while (h < 4 && open(level.getBlockState(floor.above(h)))) {
            h++;
        }
        if (h < 1 || h > 3) {
            return null;
        }
        Direction normal = along.getClockWise();
        for (Direction s : new Direction[]{normal, normal.getOpposite()}) {
            BlockPos p = floor.relative(s);
            BlockState side = level.getBlockState(p);
            if (!com.portvalkyrie.m6s.rappel.RappelGeo.glass(side) && side.isCollisionShapeFullBlock(level, p)) {
                return null;
            }
        }
        List<BlockPos> cells = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(lo, hi.above(h - 1))) {
            if (!open(level.getBlockState(p))) {
                return null;
            }
            cells.add(p.immutable());
        }
        return inWall(level, lo, hi, h, along) ? cells : null;
    }

    /**
     * A hole in a wall, not the space over a sofa or along a hallway: solid under and over every column (stairs are no
     * sill) and at both ends of every row, with open space beside the frame or over the lintel, so that the frame
     * really is a wall seen from its face and not a hallway's sides.
     */
    private static boolean inWall(net.minecraft.world.level.BlockGetter level, BlockPos lo, BlockPos hi, int h, Direction along) {
        Direction normal = along.getClockWise();
        boolean face = false;
        for (BlockPos c : BlockPos.betweenClosed(lo, hi)) {
            BlockState under = level.getBlockState(c.below());
            BlockPos top = c.above(h);
            if (open(under) || under.getBlock() instanceof StairBlock || open(level.getBlockState(top))) {
                return false;
            }
            face |= openBeside(level, top, normal);
        }
        for (BlockPos end : new BlockPos[]{lo.relative(along.getOpposite()), hi.relative(along)}) {
            for (int k = 0; k < h; k++) {
                BlockPos p = end.above(k);
                if (open(level.getBlockState(p))) {
                    return false;
                }
                face |= openBeside(level, p, normal);
            }
        }
        return face;
    }

    private static boolean openBeside(net.minecraft.world.level.BlockGetter level, BlockPos p, Direction normal) {
        return open(level.getBlockState(p.relative(normal))) || open(level.getBlockState(p.relative(normal.getOpposite())));
    }
}
