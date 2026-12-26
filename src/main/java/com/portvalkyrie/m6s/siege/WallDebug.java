package com.portvalkyrie.m6s.siege;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A table of what bullets do to walls (2026-11-17, walls2): OFF by default, nothing kept or written until an operator's
 * {@code /m6s_wall_debug on} (off, dump, clear) or -Dm6s.wallDebug=true. One row a wall a bullet damages, from the server:
 * the gun id, the ammo id, the projectiles a shot (TACZ's own spread of the gun's damage over them, and the gun's data),
 * TACZ's getDamage of that projectile, the shell's damage put back together, the wall class (SoftWallProfiles), the wall
 * units it applied (an old wall) or the zones and segments it took (the pilot wall), and the block's id and place.
 * {@code /m6s_wall_debug at <pos>}: the server's view of a block and its six neighbours (state, block entity, its record
 * and layout), for telling a wall's leftovers apart (section 3); the client's own view is {@code /m6s_wall_client}
 * (client/SoftWallDebugClient). {@code /m6s_wall_debug look} (wallres, 2026-11-25): every cell the operator's look crosses
 * within 6 blocks, a pilot wall with no outline left included, with its entities. Written to the log and to the chat of the operator who switched it on; the last 128 rows
 * are kept for dump.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WallDebug {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int KEEP = 128;
    private static boolean on = Boolean.getBoolean("m6s.wallDebug");
    @Nullable
    private static CommandSourceStack listener;
    private static final ArrayDeque<String> ROWS = new ArrayDeque<>();

    private WallDebug() {
    }

    public static boolean on() {
        return on;
    }

    /** one row (nothing when the table is off) */
    public static void row(@Nullable Level level, String text) {
        if (!on) {
            return;
        }
        String line = String.format(Locale.ROOT, "t=%d %s", level == null ? -1 : level.getGameTime(), text);
        ROWS.addLast(line);
        while (ROWS.size() > KEEP) {
            ROWS.removeFirst();
        }
        LOG.info("[wall] {}", line);
        if (listener != null) {
            listener.sendSystemMessage(Component.literal("[wall] " + line));
        }
    }

    /** the bullet's part of a row */
    public static String bullet(Breakables.BulletWall w) {
        return String.format(Locale.ROOT, "gun=%s ammo=%s pellets=%d(gun data %d) getDamage=%.2f shell=%.2f class=%s", w.gun(), w.ammo(), w.pellets(),
                w.gunPellets(), w.pelletDamage(), w.shellDamage(), w.kind());
    }

    /** the server's view of a block and its six neighbours */
    public static List<String> inspect(ServerLevel level, BlockPos pos) {
        List<String> out = new ArrayList<>();
        out.add("server " + one(level, pos));
        for (Direction d : Direction.values()) {
            out.add("  " + d.getName() + " " + one(level, pos.relative(d)));
        }
        return out;
    }

    private static String one(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        String head = p.toShortString() + " " + GrenadeDebug.block(s);
        String ents = entities(level, p);
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s)) {
            return head + " " + com.portvalkyrie.m6s.siege.softwall.SoftWall.debug(level, p) + ents;
        }
        return head + " " + s + (level.getBlockEntity(p) != null ? " be=" + level.getBlockEntity(p).getClass().getSimpleName() : "")
                + " render=" + s.getRenderShape() + " collision=" + s.getCollisionShape(level, p).toAabbs().size() + " boxes" + ents;
    }

    /** the entities in the cell (a charge, an item display, a hanging thing): what else could be standing there */
    static String entities(Level level, BlockPos p) {
        StringBuilder b = new StringBuilder();
        for (net.minecraft.world.entity.Entity e : level.getEntities((net.minecraft.world.entity.Entity) null, new net.minecraft.world.phys.AABB(p))) {
            net.minecraft.resources.ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
            b.append(b.length() == 0 ? " | entities: " : ", ").append(id).append('#').append(e.getId());
        }
        return b.toString();
    }

    /**
     * wallres (2026-11-25): every block cell the player's look crosses within 6 blocks, nearest first, whatever its outline
     * (a pilot wall shot to nothing has none, so the crosshair passes through it: this does not), until a block that is
     * neither air nor a pilot wall. Point at the leftover and run it; then /m6s_wall_client for the client's view.
     */
    public static List<String> look(ServerLevel level, net.minecraft.world.entity.player.Player player) {
        List<String> out = new ArrayList<>();
        net.minecraft.world.phys.Vec3 eye = player.getEyePosition(), to = eye.add(player.getLookAngle().scale(6));
        java.util.Set<Long> seen = new java.util.HashSet<>();
        net.minecraft.world.level.BlockGetter.traverseBlocks(eye, to, out, (o, p) -> {
            if (!seen.add(p.asLong())) {
                return null;
            }
            BlockState s = level.getBlockState(p);
            if (s.isAir() && entities(level, p).isEmpty()) {
                return null;
            }
            o.add("server " + one(level, p.immutable()));
            return s.isAir() || com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s) ? null : Boolean.TRUE;
        }, o -> null);
        if (out.isEmpty()) {
            out.add("server: nothing but air on the look within 6 blocks");
        }
        // wallres3: where a block from the main hand would go from the face the crosshair is on, and what vanilla would do there
        net.minecraft.world.phys.BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            net.minecraft.world.item.context.BlockPlaceContext ctx = new net.minecraft.world.item.context.BlockPlaceContext(player,
                    net.minecraft.world.InteractionHand.MAIN_HAND, player.getMainHandItem(), hit);
            BlockPos target = ctx.getClickedPos();
            out.add("server crosshair on " + hit.getBlockPos().toShortString() + " face " + hit.getDirection().getName() + " -> "
                    + com.portvalkyrie.m6s.siege.softwall.SoftWall.placeVerdict(ctx));
            if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(level.getBlockState(target))) {
                out.add("  target " + one(level, target));
            }
        } else {
            out.add("server crosshair: on no block within 6 (an emptied pilot cell has no outline: aim at the floor under it to put a block there)");
        }
        return out;
    }

    /** 구형 소프트월 칸인지 확인 (바닥·해치 제외) */
    private static boolean oldSoft(BlockState s) {
        net.minecraft.resources.ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock());
        return id != null && M6S.MODID.equals(id.getNamespace()) && Siege.OLD_SOFT.contains(id.getPath());
    }

    /** 상자 안 구형 소프트월을 신형 벽으로 바꿈. 벽이 뻗는 방향은 양옆으로 이어진 벽 칸 수로 정함. 바꾼 칸 수를 돌려줌 */
    static int convertOldSoft(ServerLevel level, BlockPos a, BlockPos b) {
        java.util.Map<BlockPos, Direction.Axis> plan = new java.util.LinkedHashMap<>();
        for (BlockPos p : BlockPos.betweenClosed(a, b)) {
            if (!level.isLoaded(p) || !oldSoft(level.getBlockState(p))) {
                continue;
            }
            int rx = 0, rz = 0;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int n = 0;
                for (int k = 1; k <= 16; k++) {
                    BlockState q = level.getBlockState(p.relative(d, k));
                    if (!oldSoft(q) && !com.portvalkyrie.m6s.siege.softwall.SoftWall.is(q)) {
                        if (k == 1 && q.isCollisionShapeFullBlock(level, p.relative(d, k))) {
                            n++;        // 바로 옆이 단단한 벽이면 그쪽으로 이어진 것으로 셈
                        }
                        break;
                    }
                    n += 2;
                }
                if (d.getAxis() == Direction.Axis.X) {
                    rx += n;
                } else {
                    rz += n;
                }
            }
            plan.put(p.immutable(), rx >= rz ? Direction.Axis.X : Direction.Axis.Z);
        }
        for (java.util.Map.Entry<BlockPos, Direction.Axis> e : plan.entrySet()) {
            BlockState s = Siege.PILOT_DRYWALL.get().defaultBlockState().setValue(com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlock.AXIS, e.getValue());
            level.setBlock(e.getKey(), net.minecraft.world.level.block.Block.updateFromNeighbourShapes(s, level, e.getKey()), 3);
        }
        return plan.size();
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        // /m6s_wall reinforce <from> <to> <facing>: 상자 안 시범 벽을 그 면으로 보강함 (AI전 데이터팩이 호출)
        event.getDispatcher().register(Commands.literal("m6s_wall").requires(s -> s.hasPermission(2))
                .then(Commands.literal("reinforce").then(Commands.argument("from", BlockPosArgument.blockPos())
                        .then(Commands.argument("to", BlockPosArgument.blockPos())
                                .then(Commands.argument("facing", StringArgumentType.word()).executes(c -> {
                                    Direction dir = Direction.byName(StringArgumentType.getString(c, "facing"));
                                    BlockPos a = BlockPosArgument.getLoadedBlockPos(c, "from"), b = BlockPosArgument.getLoadedBlockPos(c, "to");
                                    long cells = (long) (Math.abs(a.getX() - b.getX()) + 1) * (Math.abs(a.getY() - b.getY()) + 1) * (Math.abs(a.getZ() - b.getZ()) + 1);
                                    if (dir == null || dir.getAxis() == Direction.Axis.Y || cells > 4096) {
                                        c.getSource().sendFailure(Component.literal("m6s_wall reinforce: facing north/south/east/west, at most 4096 cells"));
                                        return 0;
                                    }
                                    int n = com.portvalkyrie.m6s.siege.softwall.SoftWall.reinforceBox(c.getSource().getLevel(), a, b, dir);
                                    c.getSource().sendSuccess(() -> Component.literal("m6s_wall reinforce: " + n + " cells"), false);
                                    return n;
                                }))))));
        // /m6s_wall convert <from> <to>: 상자 안 구형 소프트월을 신형 벽으로 바꿈 (손으로 놓은 옛 벽 정리용)
        event.getDispatcher().register(Commands.literal("m6s_wall").requires(s -> s.hasPermission(2))
                .then(Commands.literal("convert").then(Commands.argument("from", BlockPosArgument.blockPos())
                        .then(Commands.argument("to", BlockPosArgument.blockPos()).executes(c -> {
                            BlockPos a = BlockPosArgument.getLoadedBlockPos(c, "from"), b = BlockPosArgument.getLoadedBlockPos(c, "to");
                            long cells = (long) (Math.abs(a.getX() - b.getX()) + 1) * (Math.abs(a.getY() - b.getY()) + 1) * (Math.abs(a.getZ() - b.getZ()) + 1);
                            if (cells > 32768) {
                                c.getSource().sendFailure(Component.literal("m6s_wall convert: at most 32768 cells"));
                                return 0;
                            }
                            int n = convertOldSoft(c.getSource().getLevel(), a, b);
                            c.getSource().sendSuccess(() -> Component.literal("m6s_wall convert: " + n + " cells"), false);
                            return n;
                        })))));
        event.getDispatcher().register(Commands.literal("m6s_wall_debug").requires(s -> s.hasPermission(2))
                .then(Commands.literal("look").executes(c -> {
                    net.minecraft.server.level.ServerPlayer pl = c.getSource().getPlayerOrException();
                    for (String line : look(c.getSource().getLevel(), pl)) {
                        c.getSource().sendSystemMessage(Component.literal(line));
                        LOG.info("[wall] {}", line);
                    }
                    return 1;
                }))
                .then(Commands.literal("at").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> {
                    BlockPos pos = BlockPosArgument.getLoadedBlockPos(c, "pos");
                    for (String line : inspect(c.getSource().getLevel(), pos)) {
                        c.getSource().sendSystemMessage(Component.literal(line));
                        LOG.info("[wall] {}", line);
                    }
                    return 1;
                })))
                .then(Commands.argument("what", StringArgumentType.word()).suggests((c, b) -> {
                    for (String s : new String[]{"on", "off", "dump", "clear"}) {
                        b.suggest(s);
                    }
                    return b.buildFuture();
                }).executes(c -> {
                    String what = StringArgumentType.getString(c, "what");
                    CommandSourceStack src = c.getSource();
                    switch (what) {
                        case "on" -> {
                            on = true;
                            listener = src;
                        }
                        case "off" -> {
                            on = false;
                            listener = null;
                        }
                        case "clear" -> ROWS.clear();
                        case "dump" -> {
                            for (String r : ROWS) {
                                src.sendSystemMessage(Component.literal(r));
                            }
                        }
                        default -> {
                            src.sendFailure(Component.literal("on | off | dump | clear | at <pos> | look"));
                            return 0;
                        }
                    }
                    src.sendSystemMessage(Component.literal("wall table: " + (on ? "on" : "off") + ", " + ROWS.size() + " rows"));
                    return 1;
                })));
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        listener = null;
        ROWS.clear();
    }
}
