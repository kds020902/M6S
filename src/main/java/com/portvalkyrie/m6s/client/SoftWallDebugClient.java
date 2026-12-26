package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlockEntity;
import com.portvalkyrie.m6s.siege.softwall.SoftWall;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * {@code /m6s_wall_client} (walls2 2026-11-17; wallres 2026-11-25): this client's own view of what is drawn and solid
 * where the player looks, beside the server's ({@code /m6s_wall_debug look} or {@code at <pos>}).
 * <ul>
 *   <li>{@code /m6s_wall_client}: every block cell the look crosses within 6 blocks (a pilot wall with no outline left
 *   included: the crosshair passes through it, this does not), nearest first, until a block that is neither air nor a pilot
 *   wall. For each: the block, how the chunk draws it (render shape: MODEL is its block model, ENTITYBLOCK_ANIMATED or
 *   INVISIBLE none), its block entity and that entity's renderer, and for a pilot wall the same record fields the server
 *   prints (SoftWall.debug: uid, ver, steel and its cells, zones, crack marks, studs, plates, drawn boxes against collision
 *   pieces, anchored frame, loose pieces) and what SoftWallRenderer draws for it (boxes, crack marks, the reinforced
 *   wall's model and how it was laid out). Then the pilot walls beside the cell whose reinforced model reaches into it (a
 *   ram or lever on a seam is drawn by the block beside), and the entities in it. A thing seen there that none of these
 *   owns is no block: particles, Physics Mod's debris.</li>
 *   <li>{@code /m6s_wall_client around}: the block under the crosshair and its six neighbours, as before.</li>
 * </ul>
 * A client line whose uid or ver differs from the server's for the same block is a stale client copy. Reads only;
 * written to this player's chat and the log.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SoftWallDebugClient {
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    private SoftWallDebugClient() {
    }

    @SubscribeEvent
    public static void onCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("m6s_wall_client").executes(c -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) {
                return 0;
            }
            for (String line : look(mc)) {
                say(mc, line);
            }
            return 1;
        }).then(Commands.literal("around").executes(c -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
                c.getSource().sendFailure(Component.literal("look at a block"));
                return 0;
            }
            BlockPos pos = hit.getBlockPos();
            say(mc, "client " + one(mc.level, pos));
            for (Direction d : Direction.values()) {
                say(mc, "  " + d.getName() + " " + one(mc.level, pos.relative(d)));
            }
            return 1;
        })));
    }

    private static void say(Minecraft mc, String line) {
        LOG.info("[wall client] {}", line);
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal(line), false);
        }
    }

    /** the cells on the look, nearest first, each explained */
    static List<String> look(Minecraft mc) {
        Level level = mc.level;
        Vec3 eye = mc.player.getEyePosition(), to = eye.add(mc.player.getLookAngle().scale(6));
        List<String> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        BlockGetter.traverseBlocks(eye, to, out, (o, p) -> {
            if (!seen.add(p.asLong())) {
                return null;
            }
            BlockPos q = p.immutable();
            BlockState s = level.getBlockState(q);
            String reach = reaching(level, q), ents = entities(level, q);
            if (s.isAir() && reach.isEmpty() && ents.isEmpty()) {
                return null;
            }
            o.add("client " + one(level, q) + reach + ents);
            return s.isAir() || SoftWall.is(s) ? null : Boolean.TRUE;
        }, o -> null);
        if (out.isEmpty()) {
            out.add("client: nothing on the look within 6 blocks (no block, block model, renderer or entity): what is seen there is particles or Physics Mod debris");
        }
        // wallres3: this client's own guess of a placement from the crosshair (it must agree with the server's line)
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            out.add("client crosshair on " + hit.getBlockPos().toShortString() + " face " + hit.getDirection().getName() + " -> "
                    + SoftWall.placeVerdict(new net.minecraft.world.item.context.BlockPlaceContext(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                    mc.player.getMainHandItem(), hit)));
        }
        return out;
    }

    private static String one(Level level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        String head = p.toShortString() + " " + BuiltInRegistries.BLOCK.getKey(s.getBlock()) + " render=" + s.getRenderShape();
        BlockEntity be = level.getBlockEntity(p);
        String ber = "";
        if (be != null) {
            BlockEntityRenderer<BlockEntity> r = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(be);
            ber = " be=" + be.getClass().getSimpleName() + " ber=" + (r == null ? "none" : r.getClass().getSimpleName());
        }
        if (!SoftWall.is(s)) {
            return head + " " + s + ber + " collision=" + s.getCollisionShape(level, p).toAabbs().size() + " boxes";
        }
        String line = head + ber + " " + SoftWall.debug(level, p);
        if (be instanceof PilotDrywallBlockEntity b) {
            line += " | " + SoftWallRenderer.describe(b);
        }
        return line;
    }

    /** the pilot walls beside the cell whose reinforced model reaches into it (their render box is a cell round them) */
    private static String reaching(Level level, BlockPos p) {
        StringBuilder b = new StringBuilder();
        for (Direction d : Direction.values()) {
            BlockPos q = p.relative(d);
            if (level.getBlockEntity(q) instanceof PilotDrywallBlockEntity w && w.record().steel != 0) {
                b.append(b.length() == 0 ? " | steel models reaching in from: " : "; ").append(q.toShortString()).append(' ')
                        .append(SoftWallRenderer.describe(w));
            }
        }
        return b.toString();
    }

    private static String entities(Level level, BlockPos p) {
        StringBuilder b = new StringBuilder();
        for (Entity e : level.getEntities((Entity) null, new AABB(p))) {
            if (e == Minecraft.getInstance().player) {
                continue;
            }
            b.append(b.length() == 0 ? " | entities: " : ", ").append(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType())).append('#').append(e.getId());
        }
        return b.toString();
    }
}
