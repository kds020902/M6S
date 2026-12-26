package com.portvalkyrie.m6s.siege;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * A TEMPORARY table for finding out why a launcher's grenade goes through a wall or a floor (2026-11-17, check 10). OFF by
 * default: nothing is kept or written until it is switched on, by an operator's {@code /m6s_grenade_debug on} (off, dump,
 * clear) or by starting the game or the server with -Dm6s.grenadeDebug=true.
 * <p>
 * Rows, all from the server:
 * <ul>
 *   <li>{@code spawn}: a TACZ round's first tick: gun id, ammo id, its class, TACZ's explosion flag (the server's), its
 *   explosion delay left. Explosive rounds, and any round whose ammo id looks like a launcher's (40mm, rocket, gl,
 *   grenade: a round that should burst but is not flagged shows up here with explode=false).</li>
 *   <li>{@code ignore}: TACZ's tacz:bullet_ignore test on one of our blocks for an explosive round, and whether M6S lifted
 *   it (our wood, floors, hatches and barricades are in that tag: TACZ's trace never meets them unless lifted).</li>
 *   <li>{@code trace}: TACZ's block trace met one of our blocks (or a joist): the block, where, the entity the trace's
 *   context carried (none: the trace did not know its bullet), and what M6S answered.</li>
 *   <li>{@code tweaks}: tacz-tweaks asked handleBlockInteraction: the block and M6S's answer (pierce true/false).</li>
 *   <li>{@code net}: M6S's own judgement of the round's whole step this tick (previous to next position): the first
 *   thing it meets and whether M6S burst it there itself (BulletPierceMixin.m6s$net).</li>
 *   <li>{@code hit}: TACZ's onHitBlock: the block, where, and the explosion flag.</li>
 *   <li>{@code explode}: an explosion starts: what made it (class, gun of a TACZ round), where, the block there.</li>
 *   <li>{@code impact}: a projectile of another mod (Superb Warfare, lrtactical) posts its block impact: class, block.</li>
 * </ul>
 * Written to the log and to the chat of the operator who switched it on; the last 128 rows are kept for {@code dump}.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GrenadeDebug {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int KEEP = 128;
    private static boolean on = Boolean.getBoolean("m6s.grenadeDebug");
    @Nullable
    private static CommandSourceStack listener;
    private static final ArrayDeque<String> ROWS = new ArrayDeque<>();

    private GrenadeDebug() {
    }

    public static boolean on() {
        return on;
    }

    /** a round worth a row: an explosive one, or one whose ammo id looks like a launcher's */
    public static boolean watched(@Nullable Entity bullet, boolean explosive) {
        if (explosive) {
            return true;
        }
        if (bullet instanceof com.tacz.guns.entity.EntityKineticBullet b && b.getAmmoId() != null) {
            String a = b.getAmmoId().getPath().toLowerCase(Locale.ROOT);
            return a.contains("40mm") || a.contains("rocket") || a.contains("gl") || a.contains("grenade");
        }
        return false;
    }

    public static String block(@Nullable BlockState s) {
        if (s == null) {
            return "-";
        }
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(s.getBlock());
        return id == null ? s.toString() : id.toString();
    }

    public static String at(@Nullable Vec3 v) {
        return v == null ? "-" : String.format(Locale.ROOT, "(%.3f %.3f %.3f)", v.x, v.y, v.z);
    }

    public static String who(@Nullable Entity e) {
        return e == null ? "none" : e.getClass().getSimpleName() + "#" + e.getId();
    }

    /** one row (nothing when the table is off) */
    public static void row(@Nullable Level level, String what, String text) {
        if (!on) {
            return;
        }
        String line = String.format(Locale.ROOT, "t=%d %s %s", level == null ? -1 : level.getGameTime(), what, text);
        ROWS.addLast(line);
        while (ROWS.size() > KEEP) {
            ROWS.removeFirst();
        }
        LOG.info("[grenade] {}", line);
        if (listener != null) {
            listener.sendSystemMessage(Component.literal("[grenade] " + line));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosion(ExplosionEvent.Start event) {
        if (!on || event.getLevel().isClientSide) {
            return;
        }
        Entity src = event.getExplosion().getDirectSourceEntity();
        Vec3 p = event.getExplosion().getPosition();
        String gun = src instanceof com.tacz.guns.entity.EntityKineticBullet b && b.getGunId() != null ? " gun=" + b.getGunId() : "";
        row(event.getLevel(), "explode", "by=" + who(src) + gun + " at=" + at(p) + " block=" + block(event.getLevel().getBlockState(BlockPos.containing(p)))
                + " canceled=" + event.isCanceled());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onImpact(ProjectileImpactEvent event) {
        Entity e = event.getEntity();
        if (!on || e.level().isClientSide || e instanceof com.tacz.guns.entity.EntityKineticBullet) {
            return;
        }
        HitResult h = event.getRayTraceResult();
        String what = h instanceof BlockHitResult b && h.getType() == HitResult.Type.BLOCK
                ? "block=" + block(e.level().getBlockState(b.getBlockPos())) + " pos=" + b.getBlockPos().toShortString()
                : "type=" + h.getType();
        ResourceLocation type = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        row(e.level(), "impact", "by=" + who(e) + " type=" + type + " " + what + " at=" + at(h.getLocation()) + " impact=" + event.getImpactResult());
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("m6s_grenade_debug").requires(s -> s.hasPermission(2))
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
                            src.sendFailure(Component.literal("on | off | dump | clear"));
                            return 0;
                        }
                    }
                    src.sendSystemMessage(Component.literal("grenade table: " + (on ? "on" : "off") + ", " + ROWS.size() + " rows"));
                    return 1;
                })));
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        listener = null;
        ROWS.clear();
    }
}
