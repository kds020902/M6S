package com.portvalkyrie.m6s.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6SClientConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The Siege-only key profile (2026-11-18 rework; on only while the server says the Siege mode is on for this player,
 * LeanClient.controls, and config/m6s-client.json's "siegeControls" is not false).
 * <p>
 * What the player rebinds is kept. M6S's own Siege keys (SiegeBindings, LeanClient, InteractClient, PingClient, ...) are
 * never changed by the profile: they are always bound to the player's key and only live in the mode
 * (SiegeKeyContext.SIEGE). The keys vanilla's and the other mods' mappings get in the mode are the profile's own rows
 * in the controls screen ("M6S: Siege mode keys", SiegeBindings.rows: sprint Left Shift, crouch C, prone Left Ctrl,
 * jump Space, reload R, melee V, zoom mouse 4, fire mode B, inventory I, attachments J, player list Tab, drop and the
 * hand swap none): the player rebinds those rows, and the next entry uses them. Nothing fixed is written over them.
 * <p>
 * On entry: each row's key goes on its mappings (ParCool's and TACZ's only when they are there), and any other in-game
 * mapping (no modifier) on a key one of the Siege keys or rows uses is unbound meanwhile (the hotbar's 1 / 2 / 5 / 6,
 * pick block on the middle button, the hand swap on F, TACZ's fire mode on G, ParCool's moves on C and R, ...). Crouch
 * and prone become toggles or holds as M6SClientConfig says (toggles by default, the user: "눕기 기울이기 앉기 전부
 * 토글"). What every changed mapping was, and the player's Toggle Crouch and ParCool crawl mode, is written to
 * config/m6s-keys-saved.json before anything is touched.
 * <p>
 * Back on the way out: leaving the mode, the server or the hostage dimension (checked every tick here too), and at the
 * next start if the game ended while it was on (that file is read before anything else). options.txt is saved then.
 * The controls screen closed with a Siege key or row changed while in the mode: the profile is put back and on again.
 */
public final class SiegeKeys {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String OURS = "key.m6s.";
    /** the key layout this code expects in options.txt; older ones are moved over once ({@link #migrate}) */
    private static final int LAYOUT = 2;

    /** a mapping and the key (and modifier) the profile gives it */
    private record Bind(KeyMapping mapping, InputConstants.Key key, KeyModifier modifier) {
    }

    private static boolean started;
    private static boolean active;
    /** the one-time chat lines have been shown this session: the profile's keys, or that the config has it off */
    private static boolean told, toldOff;
    /** mapping name -> what it was before the profile ({@link #binding}) */
    private static final Map<String, String> ORIGINAL = new LinkedHashMap<>();
    /** the player's own Toggle Crouch and ParCool crawl mode before the profile (null: not changed, or no ParCool) */
    private static Boolean crouchWas;
    private static String crawlWas;
    /** the profile has crouch / ParCool's crawl as toggles right now (the help screen says so) */
    private static boolean crouchToggle, crawlToggle;
    /** the Siege keys and rows as they were when the profile went on (a change in the controls screen re-applies it) */
    private static String signature = "";
    private static boolean screenWas;

    private SiegeKeys() {
    }

    private static Path config() {
        return FMLPaths.CONFIGDIR.get().resolve("m6s-client.json");
    }

    private static Path saved() {
        return FMLPaths.CONFIGDIR.get().resolve("m6s-keys-saved.json");
    }

    public static boolean active() {
        return active;
    }

    public static boolean crouchToggle() {
        return active && crouchToggle;
    }

    public static boolean crawlToggle() {
        return active && crawlToggle;
    }

    /**
     * Stand the toggled crouch back up (the key is a toggle while the profile is on): for keys that share C with the
     * crouch but mean something else there, the rope's flip and the drone's way back.
     */
    static void uncrouch() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.toggleCrouch().get() && mc.options.keyShift.isDown()) {
            mc.options.keyShift.setDown(true);    // a ToggleKeyMapping in toggle mode: a press flips it, here back off
        }
    }

    /**
     * Every client tick. Once, when the game is up: bindings left over from a session that ended with the profile on go
     * back, then an older key layout is moved to this one. Then: out of the hostage dimension (or the world) with the
     * profile on, it goes off; the controls screen closed with a Siege key or row changed, it is put on again.
     */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!started) {
            started = true;
            enabled();                   // writes the config with its default the first time
            if (Files.exists(saved())) {
                try {
                    JsonObject o = GSON.fromJson(Files.readString(saved(), StandardCharsets.UTF_8), JsonObject.class);
                    ORIGINAL.clear();
                    o.getAsJsonObject("keys").entrySet().forEach(e -> ORIGINAL.put(e.getKey(), e.getValue().getAsString()));
                    JsonObject opts = o.has("options") ? o.getAsJsonObject("options") : null;
                    crouchWas = opts != null && opts.has("toggleCrouch") ? opts.get("toggleCrouch").getAsBoolean() : null;
                    crawlWas = opts != null && opts.has("parcoolCrawl") ? opts.get("parcoolCrawl").getAsString() : null;
                    LOG.info("M6S: the game ended with the Siege key profile on; putting {} bindings back", ORIGINAL.size());
                    restore();
                } catch (IOException | RuntimeException e) {
                    LOG.error("M6S: could not read {} to put the key bindings back", saved(), e);
                }
            }
            migrate(mc);
            return;
        }
        if (!active) {
            screenWas = mc.screen != null;
            return;
        }
        if (mc.player == null || mc.level == null || !com.portvalkyrie.m6s.match.SiegeMode.arena(mc.level)) {
            LOG.info("M6S Siege keys: out of the hostage dimension, the player's own keys back");
            restore();
            return;
        }
        boolean screen = mc.screen != null;
        if (screenWas && !screen && !signature.equals(signature(mc))) {
            LOG.info("M6S Siege keys: a Siege key or row was rebound in the mode; the profile goes on again with it");
            restore();
            apply(mc);
        }
        screenWas = screen;
    }

    /** the config's switch (read each time it matters, so an edit needs no restart); the file is made if missing */
    private static boolean enabled() {
        try {
            if (Files.exists(config())) {
                JsonObject o = GSON.fromJson(Files.readString(config(), StandardCharsets.UTF_8), JsonObject.class);
                return o == null || !o.has("siegeControls") || o.get("siegeControls").getAsBoolean();
            }
            JsonObject o = new JsonObject();
            o.addProperty("siegeControls", true);
            Files.writeString(config(), GSON.toJson(o), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOG.warn("M6S: could not read {}; the Siege key profile stays on", config(), e);
        }
        return true;
    }

    /**
     * Once per install of this layout: M6S's own keys whose default moved and which still have the old default (never
     * rebound by the player) get the new one. The ping off the middle button (now the gadget's) onto Z, the interact
     * key (had none) onto F, the help off H (TACZ's inspect) onto F9, the rope's hook off Tab (the player list's; in the
     * mode Space hooks on) to none. A key the player chose is left as it is.
     */
    private static void migrate(Minecraft mc) {
        JsonObject o;
        try {
            o = Files.exists(config()) ? GSON.fromJson(Files.readString(config(), StandardCharsets.UTF_8), JsonObject.class) : null;
            if (o == null) {
                o = new JsonObject();
                o.addProperty("siegeControls", true);
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("M6S: could not read {}; the key layout is not moved over", config(), e);
            return;
        }
        if (o.has("keyLayout") && o.get("keyLayout").getAsInt() >= LAYOUT) {
            return;
        }
        boolean moved = move(PingClient.KEY, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_MIDDLE), key(GLFW.GLFW_KEY_Z));
        moved |= move(InteractClient.KEY, InputConstants.UNKNOWN, key(GLFW.GLFW_KEY_F));
        moved |= move(HelpClient.KEY, key(GLFW.GLFW_KEY_H), key(GLFW.GLFW_KEY_F9));
        moved |= move(RappelClient.KEY_ATTACH, key(GLFW.GLFW_KEY_TAB), InputConstants.UNKNOWN);
        if (moved) {
            KeyMapping.resetMapping();
            mc.options.save();
        }
        try {
            o.addProperty("keyLayout", LAYOUT);
            Files.writeString(config(), GSON.toJson(o), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOG.warn("M6S: could not write {}", config(), e);
        }
    }

    private static boolean move(KeyMapping k, InputConstants.Key old, InputConstants.Key now) {
        if (k.getKey().equals(old) && k.getKeyModifier() == KeyModifier.NONE) {
            LOG.info("M6S keys: {} {} -> {} (its default moved; it was never rebound)", k.getName(), old.getName(), now.getName());
            k.setKeyModifierAndCode(KeyModifier.NONE, now);
            return true;
        }
        return false;
    }

    /** The Siege controls went on or off (client thread). */
    static void set(boolean on) {
        Minecraft mc = Minecraft.getInstance();
        if (!on) {
            if (active) {
                restore();
            }
            return;
        }
        tick();                          // a leftover of an earlier session first
        if (active) {
            return;
        }
        if (!enabled()) {
            if (!toldOff && mc.player != null) {
                toldOff = true;
                mc.player.displayClientMessage(Component.translatable("message.m6s.controls.lean_only",
                        LeanClient.KEY_LEFT.getTranslatedKeyMessage(), LeanClient.KEY_RIGHT.getTranslatedKeyMessage()).withStyle(ChatFormatting.GOLD), false);
            }
            return;
        }
        List<KeyMapping> unbound = apply(mc);
        if (active && !told && mc.player != null) {
            told = true;
            // short lines: the full list is the help screen's (HelpClient), named by its key
            mc.player.displayClientMessage(Component.translatable("message.m6s.controls.on",
                    HelpClient.KEY.getTranslatedKeyMessage(), InteractClient.KEY.getTranslatedKeyMessage()).withStyle(ChatFormatting.GOLD), false);
            mc.player.displayClientMessage(Component.translatable("message.m6s.controls.gadgets",
                    SiegeBindings.GADGET.getTranslatedKeyMessage(), SiegeBindings.SECONDARY.getTranslatedKeyMessage(),
                    SiegeBindings.DRONE_THROW.getTranslatedKeyMessage(), SiegeBindings.VIEW.getTranslatedKeyMessage()).withStyle(ChatFormatting.GOLD), false);
            if (!unbound.isEmpty()) {
                MutableComponent names = Component.empty();
                for (int i = 0; i < unbound.size(); i++) {
                    names.append(i == 0 ? "" : ", ").append(Component.translatable(unbound.get(i).getName()));
                }
                mc.player.displayClientMessage(Component.translatable("message.m6s.controls.unbound", names).withStyle(ChatFormatting.GRAY), false);
            }
        }
    }

    private static InputConstants.Key key(int glfw) {
        return InputConstants.Type.KEYSYM.getOrCreate(glfw);
    }

    /** M6S's own keys that live in the mode (their context is SiegeKeyContext.SIEGE): the player's keys, never changed here */
    private static List<KeyMapping> siegeKeys(Minecraft mc) {
        List<KeyMapping> out = new ArrayList<>();
        for (KeyMapping k : mc.options.keyMappings) {
            if (k.getName().startsWith(OURS) && k.getKeyConflictContext() == SiegeKeyContext.SIEGE) {
                out.add(k);
            }
        }
        return out;
    }

    /** The profile: each row's key on the mappings it is for (those that are there). */
    private static List<Bind> profile(Minecraft mc) {
        List<Bind> out = new ArrayList<>();
        for (SiegeBindings.Row r : SiegeBindings.rows()) {
            for (Function<Minecraft, KeyMapping> t : r.targets()) {
                KeyMapping target = t.apply(mc);
                if (target != null) {
                    out.add(new Bind(target, r.key().getKey(), r.key().getKeyModifier()));
                }
            }
        }
        return out;
    }

    /** the Siege keys and rows as bound now: a change after the profile went on re-applies it */
    private static String signature(Minecraft mc) {
        StringBuilder b = new StringBuilder();
        siegeKeys(mc).forEach(k -> b.append(k.getName()).append('=').append(binding(k)).append(';'));
        SiegeBindings.rows().forEach(r -> b.append(r.key().getName()).append('=').append(binding(r.key())).append(';'));
        return b.toString();
    }

    /** another mapping (in game, no modifier of its own) acts on the same key `key`: it would fire with the Siege one */
    private static boolean clashes(InputConstants.Key key, KeyMapping other) {
        return key != InputConstants.UNKNOWN && other.getKey().equals(key) && other.getKeyModifier() == KeyModifier.NONE
                && (other.getKeyConflictContext().conflicts(KeyConflictContext.IN_GAME)
                || KeyConflictContext.IN_GAME.conflicts(other.getKeyConflictContext()));
    }

    /** a mapping's binding as options.txt writes it: "key.keyboard.q", "key.keyboard.o:ALT" */
    private static String binding(KeyMapping k) {
        return k.saveString() + (k.getKeyModifier() != KeyModifier.NONE ? ":" + k.getKeyModifier() : "");
    }

    /**
     * The profile goes on: every change is worked out first and the originals written to disk, then the keys are set.
     * Returns the mappings unbound because a Siege key or row took their key.
     */
    private static List<KeyMapping> apply(Minecraft mc) {
        List<Bind> profile = profile(mc);
        Map<KeyMapping, Bind> changes = new LinkedHashMap<>();
        List<KeyMapping> unbound = new ArrayList<>();
        Set<KeyMapping> members = new HashSet<>();
        Set<InputConstants.Key> taken = new HashSet<>();
        for (Bind b : profile) {
            members.add(b.mapping);
            if (b.key != InputConstants.UNKNOWN && b.modifier == KeyModifier.NONE) {
                taken.add(b.key);
            }
            if (!b.mapping.getKey().equals(b.key) || b.mapping.getKeyModifier() != b.modifier) {
                changes.put(b.mapping, b);
            }
        }
        for (KeyMapping k : siegeKeys(mc)) {
            if (!k.isUnbound() && k.getKeyModifier() == KeyModifier.NONE) {
                taken.add(k.getKey());
            }
        }
        for (KeyMapping other : mc.options.keyMappings) {
            if (other.isUnbound() || other.getName().startsWith(OURS) || members.contains(other)) {
                continue;
            }
            for (InputConstants.Key key : taken) {
                if (clashes(key, other)) {
                    changes.put(other, new Bind(other, InputConstants.UNKNOWN, KeyModifier.NONE));
                    unbound.add(other);
                    break;
                }
            }
        }
        ORIGINAL.clear();
        changes.keySet().forEach(k -> ORIGINAL.put(k.getName(), binding(k)));
        boolean wantCrouch = M6SClientConfig.get(M6SClientConfig.CROUCH_TOGGLE);
        String wantCrawl = M6SClientConfig.get(M6SClientConfig.PRONE_TOGGLE) ? ParCoolCrawl.TOGGLE : ParCoolCrawl.HOLD;
        boolean crouchNow = mc.options.toggleCrouch().get();
        crouchWas = crouchNow != wantCrouch ? crouchNow : null;
        String crawl = ParCoolCrawl.get();
        crawlWas = crawl != null && !crawl.equals(wantCrawl) ? crawl : null;
        try {
            JsonObject keys = new JsonObject();
            ORIGINAL.forEach(keys::addProperty);
            JsonObject opts = new JsonObject();
            if (crouchWas != null) {
                opts.addProperty("toggleCrouch", crouchWas);
            }
            if (crawlWas != null) {
                opts.addProperty("parcoolCrawl", crawlWas);
            }
            JsonObject o = new JsonObject();
            o.addProperty("note", "M6S: the key bindings (and Toggle Crouch, ParCool's crawl mode) as they were before the Siege key profile; put back when it goes off or at the next start");
            o.add("keys", keys);
            o.add("options", opts);
            Path tmp = saved().resolveSibling(saved().getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, saved(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {     // no safety net, no profile: the bindings are left alone
            LOG.error("M6S: could not write {}; the Siege key profile is not applied", saved(), e);
            ORIGINAL.clear();
            crouchWas = null;
            crawlWas = null;
            return List.of();
        }
        // let go of the sneak first, while it is still the player's own mode: once it is a toggle no release
        // (releaseAll included) lets go of it, and sneak moves off its own key, so a key held now would stick
        mc.options.keyShift.setDown(false);
        if (crouchWas != null) {
            mc.options.toggleCrouch().set(wantCrouch);
        }
        crouchToggle = wantCrouch;
        boolean crawlSet = crawlWas == null || ParCoolCrawl.set(wantCrawl, false);
        crawlToggle = crawl != null && ParCoolCrawl.TOGGLE.equals(crawlSet ? wantCrawl : crawl);
        LOG.info("M6S Siege keys: toggle crouch {} -> {}, ParCool crawl {} -> {}", crouchNow, wantCrouch, crawl, crawlSet ? wantCrawl : crawl);
        changes.forEach((k, b) -> {
            LOG.info("M6S Siege keys: {} {} -> {}", k.getName(), binding(k), b.key.getName());
            k.setKeyModifierAndCode(b.modifier, b.key);
        });
        rebuilt();
        active = true;
        signature = signature(mc);
        screenWas = mc.screen != null;
        return unbound;
    }

    /** The player's own bindings back, options.txt made to say so, the saved file gone. */
    private static void restore() {
        Minecraft mc = Minecraft.getInstance();
        ORIGINAL.forEach((name, was) -> {
            KeyMapping k = null;
            for (KeyMapping m : mc.options.keyMappings) {
                if (m.getName().equals(name)) {
                    k = m;
                }
            }
            if (k == null) {
                LOG.warn("M6S Siege keys: {} is gone, its binding {} is not put back", name, was);
                return;
            }
            try {
                String[] parts = was.split(":");
                k.setKeyModifierAndCode(parts.length > 1 ? KeyModifier.valueFromString(parts[1]) : KeyModifier.NONE, InputConstants.getKey(parts[0]));
                LOG.info("M6S Siege keys: {} back to {}", name, was);
            } catch (RuntimeException e) {
                LOG.warn("M6S Siege keys: could not put {} back to {}", name, was, e);
            }
        });
        if (crouchWas != null) {                       // before rebuilt(): with the player's own (hold) mode back, a toggled crouch lets go
            mc.options.toggleCrouch().set(crouchWas);
            LOG.info("M6S Siege keys: toggle crouch back to {}", crouchWas);
        }
        if (crawlWas != null) {
            if (ParCoolCrawl.set(crawlWas, true)) {
                LOG.info("M6S Siege keys: ParCool crawl back to {}", crawlWas);
            } else {                     // parcool-client.toml may still say the profile's (it autosaved the profile's set)
                LOG.warn("M6S Siege keys: could not put ParCool's crawl mode back to {}; set it in ParCool's settings", crawlWas);
            }
        }
        crouchWas = null;
        crawlWas = null;
        crouchToggle = crawlToggle = false;
        rebuilt();
        ORIGINAL.clear();
        active = false;
        signature = "";
        mc.options.save();               // whatever was saved meanwhile said the profile's keys
        try {
            Files.deleteIfExists(saved());
        } catch (IOException e) {
            LOG.warn("M6S: could not delete {}", saved(), e);
        }
    }

    /** the lookup rebuilt, and no key left "held" on a mapping it no longer belongs to */
    private static void rebuilt() {
        KeyMapping.resetMapping();
        KeyMapping.releaseAll();
        KeyMapping.setAll();
    }
}
