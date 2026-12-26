package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.settings.IKeyConflictContext;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The Siege-only key layout (2026-11-18, the user's: R6's keys, zoom on mouse button 4). Two kinds of rows, all in the
 * game's controls screen and saved in options.txt like any key, so whatever the player rebinds stays rebound:
 * <ul>
 *   <li>M6S's own Siege keys (category M6S), live only in the mode (SiegeKeyContext.SIEGE): the gadget keys, the drone,
 *   the view, the two weapons, the slow walk; and the older ones (lean, interact, ping, scan, help, the rope's flip).</li>
 *   <li>The profile (category "M6S: Siege mode keys", SiegeKeyContext.PROFILE: settings, never pressed themselves): the
 *   key vanilla's or another mod's mapping gets while the mode is on (sprint, crouch, prone, jump, reload, melee, zoom,
 *   fire mode, inventory, attachments, the player list, drop, the hand swap). SiegeKeys puts them on and takes them off.</li>
 * </ul>
 * Mouse buttons: GLFW counts from 0, the game's names from 1. Mouse button 4 is GLFW_MOUSE_BUTTON_4 (3), named
 * "key.mouse.4"; TACZ's interact stays on the player's own key.mouse.5 (GLFW 4).
 */
public final class SiegeBindings {
    public static final String CATEGORY = "key.categories.m6s";
    public static final String PROFILE_CATEGORY = "key.categories.m6s.siege";

    private static KeyMapping siege(String name, InputConstants.Type type, int key) {
        return new KeyMapping("key.m6s." + name, SiegeKeyContext.SIEGE, type, key, CATEGORY);
    }

    // ---------------------------------------------------------------- M6S's own Siege keys

    /** the round's unique gadget (the operator's ability): middle mouse */
    public static final KeyMapping GADGET = siege("gadget", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_MIDDLE);
    /** the secondary gadget / grenade: G */
    public static final KeyMapping SECONDARY = siege("secondary_gadget", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G);
    /** throw a drone: 6 */
    public static final KeyMapping DRONE_THROW = siege("drone_throw", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_6);
    /** the drone / camera view on and off: 5 */
    public static final KeyMapping VIEW = siege("view", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_5);
    /** the kit's primary and sidearm: 1, 2 */
    public static final KeyMapping PRIMARY = siege("primary_weapon", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_1);
    public static final KeyMapping SIDEARM = siege("secondary_weapon", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_2);
    /** walking slowly: left Alt (held, or a toggle: M6SClientConfig) */
    public static final KeyMapping SLOW_WALK = siege("slow_walk", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT);

    // ---------------------------------------------------------------- the profile: the keys other mappings get in the mode

    /** a profile row: its own mapping (the player's key for it), and the mappings it is put on (by name; vanilla's by getter) */
    public record Row(KeyMapping key, List<Function<Minecraft, KeyMapping>> targets) {
    }

    private static final List<Row> ROWS = new ArrayList<>();

    private static Function<Minecraft, KeyMapping> named(String name) {
        return mc -> {
            for (KeyMapping k : mc.options.keyMappings) {
                if (k.getName().equals(name)) {
                    return k;
                }
            }
            return null;
        };
    }

    @SafeVarargs
    private static KeyMapping row(String name, InputConstants.Type type, int key, Function<Minecraft, KeyMapping>... targets) {
        KeyMapping k = new KeyMapping("key.m6s.siege." + name, (IKeyConflictContext) SiegeKeyContext.PROFILE, type, key, PROFILE_CATEGORY);
        ROWS.add(new Row(k, List.of(targets)));
        return k;
    }

    private static final InputConstants.Type K = InputConstants.Type.KEYSYM;

    static {
        row("sprint", K, GLFW.GLFW_KEY_LEFT_SHIFT, mc -> mc.options.keySprint, named("key.parcool.fast_move"));
        row("crouch", K, GLFW.GLFW_KEY_C, mc -> mc.options.keyShift);
        row("prone", K, GLFW.GLFW_KEY_LEFT_CONTROL, named("key.parcool.crawl"));
        row("jump", K, GLFW.GLFW_KEY_SPACE, mc -> mc.options.keyJump);
        row("reload", K, GLFW.GLFW_KEY_R, named("key.tacz.reload.desc"));
        row("melee", K, GLFW.GLFW_KEY_V, named("key.tacz.melee.desc"));
        row("zoom", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_4, named("key.tacz.zoom.desc"));
        row("fire_mode", K, GLFW.GLFW_KEY_B, named("key.tacz.fire_select.desc"));
        row("inventory", K, GLFW.GLFW_KEY_I, mc -> mc.options.keyInventory);
        row("attachments", K, GLFW.GLFW_KEY_J, named("key.tacz.refit.desc"));
        row("player_list", K, GLFW.GLFW_KEY_TAB, mc -> mc.options.keyPlayerList);
        row("drop", K, InputConstants.UNKNOWN.getValue(), mc -> mc.options.keyDrop);
        row("swap_hands", K, InputConstants.UNKNOWN.getValue(), mc -> mc.options.keySwapOffhand);
    }

    private SiegeBindings() {
    }

    public static List<Row> rows() {
        return ROWS;
    }

    /** every new mapping, for RegisterKeyMappingsEvent */
    public static List<KeyMapping> all() {
        List<KeyMapping> out = new ArrayList<>(List.of(GADGET, SECONDARY, DRONE_THROW, VIEW, PRIMARY, SIDEARM, SLOW_WALK));
        ROWS.forEach(r -> out.add(r.key()));
        return out;
    }

    /** the profile row whose key `target` gets in the mode (vanilla's sneak -> the crouch row), or null */
    public static KeyMapping rowFor(Minecraft mc, KeyMapping target) {
        for (Row r : ROWS) {
            for (Function<Minecraft, KeyMapping> t : r.targets()) {
                if (t.apply(mc) == target) {
                    return r.key();
                }
            }
        }
        return null;
    }
}
