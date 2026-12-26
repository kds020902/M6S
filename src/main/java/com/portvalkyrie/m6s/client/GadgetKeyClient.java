package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.M6SClientConfig;
import com.portvalkyrie.m6s.match.SiegeMode;
import com.portvalkyrie.m6s.net.GadgetKeyMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.SlowWalkMessage;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.siege.GadgetKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Method;

/**
 * The Siege-only gadget, drone and weapon keys on the client (2026-11-18; siege/GadgetKeys decides everything).
 * <ul>
 *   <li>The unique gadget (middle button), the secondary (G): a press tells the server; the server puts the round's
 *   item in the hand (its own swap) and says how it is used ({@link #state}). HOLD: the use key is held for the player
 *   from then on while the gadget key is, so the item's own hold runs exactly as with the right button held (the
 *   deploy's gauge, motion and sounds; let go early and its own cancel); a throwable is cooked while held and thrown
 *   on letting go. CLICK: one use, now (the mine, the C4, a detonator's press). DRAW: the item is simply in the hand
 *   (Ash's launcher fires with the attack key, the hammer swings on release). One use per press: the held use key is let
 *   go the moment the use ends, and nothing starts again until the key is pressed anew (no repeat).</li>
 *   <li>독가스가 나가 있으면 서버가 즉시 기폭</li>
 *   <li>6 throws a drone (never while the view is on a drone or a camera); 1 / 2 the kit's primary / sidearm.</li>
 *   <li>Left Alt: the slow walk (held, or a toggle: M6SClientConfig).</li>
 * </ul>
 * Nothing here with a screen open (the keys' context is off then) or out of the mode (the server says no as well).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GadgetKeyClient {
    private static final KeyMapping[] KEYS = {SiegeBindings.GADGET, SiegeBindings.SECONDARY, SiegeBindings.DRONE_THROW,
            SiegeBindings.PRIMARY, SiegeBindings.SIDEARM};
    private static final int[] IDS = {GadgetKeys.UNIQUE, GadgetKeys.SECONDARY, GadgetKeys.DRONE, GadgetKeys.PRIMARY, GadgetKeys.SIDEARM};
    private static final boolean[] WAS = new boolean[KEYS.length];

    /** the gadget key whose use is being held for the player (-1: none), the item it is for, and that its use has run */
    private static int holding = -1;
    private static Item holdItem;
    private static boolean holdStarted;
    /** the server has been told this gadget key is down, and not yet that it came up */
    private static final boolean[] TOLD = new boolean[2];
    private static boolean slowToggled, slowWas, slowTold;
    /** a CLICK's "done" still to be sent (only when its use had to wait for the next tick), in ticks */
    private static int doneKey = -1, doneIn;
    private static Method startUseItem;
    private static boolean noStartUse;

    private GadgetKeyClient() {
    }

    static boolean holdingUnique() { return TOLD[0]; }

    private static boolean down(KeyMapping k) {
        return !k.isUnbound() && k.isDown();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            reset();
            return;
        }
        if (event.phase == TickEvent.Phase.START) {
            if (holding >= 0) {          // the use key held for the player, before the game reads it this tick
                hold(mc, p);
            }
            return;
        }
        if (doneKey >= 0 && --doneIn <= 0) {
            M6SNet.sendToServer(new GadgetKeyMessages.Key(doneKey + GadgetKeys.DONE, false));
            doneKey = -1;
        }
        boolean live = SiegeMode.on(p) && mc.screen == null;
        for (int i = 0; i < KEYS.length; i++) {
            boolean d = live && down(KEYS[i]);
            if (d && !WAS[i]) {
                press(mc, p, i);
            } else if (!d && WAS[i] && i < 2 && TOLD[i]) {
                TOLD[i] = false;
                M6SNet.sendToServer(new GadgetKeyMessages.Key(i == 0 && !live && com.portvalkyrie.m6s.siege.Sledge.holds(p) ? GadgetKeys.CANCEL_DRAW : IDS[i], false));
                if (holding == IDS[i]) {
                    letGo(mc);           // the use key let go with it: the item's own cancel, or a throwable's throw
                }
            }
            WAS[i] = d;
        }
        boolean slow = live && down(SiegeBindings.SLOW_WALK);
        if (slow && !slowWas) {
            slowToggled = !slowToggled;
        }
        slowWas = slow;
        if (!live) {
            slowToggled = false;
        }
        boolean quiet = slow(p);         // 서버가 내 발소리를 줄이도록 알림 (match/Footsteps)
        if (quiet != slowTold) {
            slowTold = quiet;
            M6SNet.sendToServer(new SlowWalkMessage(quiet));
        }
    }

    private static void press(Minecraft mc, LocalPlayer p, int i) {
        if (!p.isAlive() || p.isSpectator() || DroneClient.away()) {
            return;                      // on a drone or a camera: 5 closes it, 6 is no second drone, the gadgets wait
        }
        if (i < 2) {
            if (holding >= 0 || p.isUsingItem()) {
                return;                  // a use under way: a second press is nothing
            }
            TOLD[i] = true;
        }
        M6SNet.sendToServer(new GadgetKeyMessages.Key(IDS[i], true));
    }

    /** GadgetKeyMessages.State: the server put the round's item in the hand (or took it back) */
    public static void state(int key, int mode, int item) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            return;
        }
        if (key == GadgetKeys.DRONE && mode == GadgetKeys.THROWN) {
            DroneClient.thrown(p, InteractionHand.MAIN_HAND);
            return;
        }
        if (mode == GadgetKeys.NONE) {
            if (holding == key) {
                letGo(mc);
            }
            return;
        }
        int i = key == GadgetKeys.UNIQUE ? 0 : key == GadgetKeys.SECONDARY ? 1 : -1;
        if (i < 0 || mode == GadgetKeys.DRAW) {
            return;                      // drawn: it is simply in the hand now
        }
        boolean still = TOLD[i] && down(KEYS[i]) && mc.screen == null;
        if (mode == GadgetKeys.CLICK) {
            if (useOnce(mc)) {           // its packet goes out first, then the word that it did: the server puts the hand back after the use
                M6SNet.sendToServer(new GadgetKeyMessages.Key(key + GadgetKeys.DONE, false));
            } else {
                doneKey = key;           // the use is the next tick's: the word after it
                doneIn = 3;
            }
            return;
        }
        if (!still) {                    // a tap, let go before the server answered: a held gadget needs the key held
            return;
        }
        holding = key;
        holdItem = BuiltInRegistries.ITEM.byId(item);
        holdStarted = false;
        hold(mc, p);
        useOnce(mc);                     // at once (the game itself would only start it after its right-click delay)
    }

    /** the use key held for the player while it should be: the gadget still in the hand, its use not over */
    private static void hold(Minecraft mc, LocalPlayer p) {
        if (p.getMainHandItem().getItem() != holdItem) {
            letGo(mc);
            return;
        }
        boolean using = p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND;
        if (using) {
            holdStarted = true;
        } else if (holdStarted) {
            letGo(mc);                   // done (or cancelled): no second one while the key stays down
            return;
        }
        mc.options.keyUse.setDown(true);
    }

    /** the use key back to what the button really is */
    private static void letGo(Minecraft mc) {
        holding = -1;
        holdItem = null;
        holdStarted = false;
        KeyMapping use = mc.options.keyUse;
        use.setDown(physical(mc, use));
    }

    private static boolean physical(Minecraft mc, KeyMapping k) {
        if (k.isUnbound()) {
            return false;
        }
        InputConstants.Key key = k.getKey();
        long w = mc.getWindow().getWindow();
        return key.getType() == InputConstants.Type.MOUSE ? GLFW.glfwGetMouseButton(w, key.getValue()) == GLFW.GLFW_PRESS
                : key.getType() == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(w, key.getValue());
    }

    /**
     * One use of what is in the hand, as a press of the use key does it (Minecraft.startUseItem): true when it has
     * happened now; false when it had to be left to the next tick (a click of the use key).
     */
    private static boolean useOnce(Minecraft mc) {
        if (!noStartUse) {
            try {
                if (startUseItem == null) {
                    startUseItem = ObfuscationReflectionHelper.findMethod(Minecraft.class, "m_91277_");
                }
                startUseItem.invoke(mc);
                return true;
            } catch (ReflectiveOperationException | RuntimeException e) {
                noStartUse = true;
                LogUtils.getLogger().warn("M6S: can't start a use directly; the gadget keys press the use key instead", e);
            }
        }
        KeyMapping.click(mc.options.keyUse.getKey());     // the next tick's use (the right-click delay permitting)
        return false;
    }

    private static void reset() {
        holding = -1;
        holdItem = null;
        holdStarted = false;
        java.util.Arrays.fill(WAS, false);
        TOLD[0] = TOLD[1] = false;
        slowToggled = slowWas = slowTold = false;
        doneKey = -1;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    // ---------------------------------------------------------------- the slow walk

    /** walking slowly now: the key held (or toggled on), in the mode, on one's feet */
    public static boolean slow(LocalPlayer p) {
        boolean on = M6SClientConfig.get(M6SClientConfig.SLOW_WALK_TOGGLE) ? slowToggled : slowWas;
        return on && SiegeMode.on(p) && !p.isPassenger() && Rappel.of(p) == null && !DroneClient.away() && !p.getAbilities().flying;
    }

    /** R6's walk: about half speed, and no sprint while it is on */
    public static final float SLOW = 0.5f;

    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || !slow(mc.player)) {
            return;
        }
        Input in = event.getInput();
        in.forwardImpulse *= SLOW;
        in.leftImpulse *= SLOW;
        mc.player.setSprinting(false);   // and the sprint key can't start one: the forward impulse is under vanilla's 0.8
    }
}
