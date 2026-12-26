package com.portvalkyrie.m6s.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * ParCool's crawl (the Siege profile's prone) and how its key works. ParCool's client config has an input mode per
 * action (parcool-client.toml, [action.parcool.crawl] input = DOWN_KEY / TOGGLE / ALWAYS); its own settings screen
 * sets ParCoolConfig.client().get(CRAWL).continuousInputType() and then calls updateInput() on the player's Crawl
 * action, which is what this does, by reflection so nothing here needs ParCool. Forge's config files autosave, so the
 * profile's TOGGLE does reach parcool-client.toml while it is on; SiegeKeys keeps the player's own mode
 * (config/m6s-keys-saved.json) and puts it back when the profile goes off, or at the next start if the game ended with
 * it on.
 */
final class ParCoolCrawl {
    static final String TOGGLE = "TOGGLE";
    /** held: ParCool's own default (the Siege profile's prone when M6SClientConfig.PRONE_TOGGLE is off) */
    static final String HOLD = "DOWN_KEY";

    private ParCoolCrawl() {
    }

    @SuppressWarnings("unchecked")
    private static ForgeConfigSpec.EnumValue<?> value() throws ReflectiveOperationException {
        Object config = Class.forName("com.alrex.parcool.ParCool").getMethod("getConfig").invoke(null);
        Object client = config.getClass().getMethod("client").invoke(config);
        Object crawl = Class.forName("com.alrex.parcool.common.action.ParCoolActions").getField("CRAWL").get(null);
        Class<?> entry = Class.forName("com.alrex.parcool.api.action.ActionEntry");
        Object action = client.getClass().getMethod("get", entry).invoke(client, crawl);
        return (ForgeConfigSpec.EnumValue<?>) action.getClass().getMethod("continuousInputType").invoke(action);
    }

    /** the crawl's input mode now ("DOWN_KEY", "TOGGLE", "ALWAYS"), or null without ParCool (or when it can't be read) */
    static String get() {
        try {
            Object v = value().get();
            return v instanceof Enum<?> e ? e.name() : null;
        } catch (ClassNotFoundException e) {
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LogUtils.getLogger().warn("M6S: could not read ParCool's crawl mode; prone stays as ParCool has it", e);
            return null;
        }
    }

    /**
     * the crawl's input mode set (and the player's Crawl action told, as ParCool's screen does); save: written out at
     * once as well (the file autosaves after a set anyway). False without ParCool or when it fails.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static boolean set(String mode, boolean save) {
        try {
            ForgeConfigSpec.EnumValue value = value();
            Class<? extends Enum> type = (Class<? extends Enum>) Class.forName("com.alrex.parcool.api.action.GeneralInputType$Continuation");
            value.set(Enum.valueOf(type, mode));
            if (save) {
                value.save();
            }
            Player p = Minecraft.getInstance().player;
            if (p != null) {
                Class<?> pk = Class.forName("com.alrex.parcool.common.Parkourability");
                Object parkour = pk.getMethod("get", Player.class).invoke(null, p);
                if (parkour != null) {
                    Object crawl = Class.forName("com.alrex.parcool.common.action.ParCoolActions").getField("CRAWL").get(null);
                    Object action = pk.getMethod("get", Class.forName("com.alrex.parcool.api.action.ActionEntry")).invoke(parkour, crawl);
                    if (action != null) {
                        action.getClass().getMethod("updateInput").invoke(action);
                    }
                }
            }
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LogUtils.getLogger().warn("M6S: could not set ParCool's crawl mode to {}", mode, e);
            return false;
        }
    }
}
