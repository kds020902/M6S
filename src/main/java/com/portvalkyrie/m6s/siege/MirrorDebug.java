package com.portvalkyrie.m6s.siege;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * A TEMPORARY table for finding out why a melee hit on a Black Mirror's glass does or does not sound (2026-11-17,
 * "miracorr"). OFF by default: nothing is kept or written until it is switched on, by an operator's
 * {@code /m6s_mirror_debug on} (off, dump, clear) or by starting the game or the server with -Dm6s.mirrorDebug=true.
 * <p>
 * One row per melee event the server takes on a mirror: which input (fist: the left click's START; fist_adv: the
 * adventure-mode punch, MirrorPunchMessage; gun_bash: TACZ's GunMeleeEvent after its prep time; lrt_swing: the knife's
 * swing request; sledge: the hammer's head landing), the server tick it came in, the ray's contact point and face and
 * what of the mirror it is (BlackMirror.Part, or CANISTER), the glass before and after, what shatter did, and the sound
 * event played with where (or why none). Written to the log and to the chat of the operator who switched it on; the
 * last 64 rows are kept for {@code dump}.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MirrorDebug {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int KEEP = 64;
    private static boolean on = Boolean.getBoolean("m6s.mirrorDebug");
    @Nullable
    private static CommandSourceStack listener;
    private static final ArrayDeque<String> ROWS = new ArrayDeque<>();

    private MirrorDebug() {
    }

    public static boolean on() {
        return on;
    }

    /** one row (nothing when the table is off) */
    static void row(ServerLevel level, @Nullable Entity by, String input, @Nullable Vec3 contact, String part, String before, String after,
                    String result, String sound) {
        if (!on) {
            return;
        }
        String line = String.format(Locale.ROOT, "t=%d %s in=%s at=%s part=%s glass %s->%s shatter=%s sound=%s", level.getGameTime(),
                by == null ? "-" : by.getName().getString(), input, contact == null ? "-" : String.format(Locale.ROOT, "(%.3f %.3f %.3f)",
                        contact.x, contact.y, contact.z), part, before, after, result, sound);
        ROWS.addLast(line);
        while (ROWS.size() > KEEP) {
            ROWS.removeFirst();
        }
        LOG.info("[mirror melee] {}", line);
        if (listener != null) {
            listener.sendSystemMessage(Component.literal("[mirror] " + line));
        }
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("m6s_mirror_debug").requires(s -> s.hasPermission(2))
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
                    src.sendSystemMessage(Component.literal("mirror melee table: " + (on ? "on" : "off") + ", " + ROWS.size() + " rows"));
                    return 1;
                })));
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        listener = null;
        ROWS.clear();
    }
}
