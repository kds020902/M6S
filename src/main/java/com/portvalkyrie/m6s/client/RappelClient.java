package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.RappelMessages;
import com.portvalkyrie.m6s.rappel.Hang;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.rappel.RappelGeo;
import com.portvalkyrie.m6s.rappel.RappelSeat;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

/**
 * The rappel on the client. The rappeller's own client moves itself along the rope from its keys (the server holds
 * it there and decides everything else), with the walking keys taken off the player: along the wall's outline round
 * corners (RappelGeo), the way round kept while the strafe key is held. Everyone draws the rope from its hook on the
 * roof edge to the rappeller's waist, an upside-down rappeller flipped over, and a window entry's lean back (feet
 * first); the rappeller's own view rolls over upside down and swings through the entry, and they land crouched.
 * Upside down in first person (the view rolled over) every control follows the screen: mouse turns are mirrored, W goes
 * toward the top of the screen (the ground) and S toward the bottom (the roof); the keys sent to the server are the
 * rope's (forward = toward the roof), so both sides agree. In third person nothing is turned round.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class RappelClient {
    /**
     * hold to hook on (where a rooftop edge is in reach); a tap on the rope lets go. No key by default (2026-11-18: Tab is
     * the player list's): in the Siege mode Space does all of it (hook on, in through a window, let go); this one is for
     * out of the mode (creative), for whoever binds it.
     */
    public static final KeyMapping KEY_ATTACH = new KeyMapping("key.m6s.rappel", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(), "key.categories.m6s");
    /** on the rope: hang upside down, or back */
    public static final KeyMapping KEY_FLIP = new KeyMapping("key.m6s.rappel_flip", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C, "key.categories.m6s");
    /** the rope reeling back up to its tie after letting go, ticks */
    private static final int REEL = 8;
    private static final int TAP = 6;
    /** hooking on is a hold of the key, as in R6: the prompt filling meanwhile */
    /** Space held this long at a hook spot hooks on (the user, 2026-11-26: one second, so a tap stays the vault's) */
    static final int HOOK_HOLD = 20;
    private static int hooking;
    /** the hold that hooked on is still down: it is not the tap that lets go */
    private static boolean hookHeld;
    private static float forward, strafe;
    private static boolean jump, sneak, sprint;
    private static int tap;
    /** a hook spot is in reach: the prompt shows, and a press of the attach key hooks on */
    private static boolean canHook;
    /** a barricade in front on its room side: the attach key pries it off instead (siege/BarricadePry), held, let go */
    private static boolean canPry, prying, pryHeld;
    /** this press of the attach key was the rappel's: the player list stays shut until it is let go */
    private static boolean listShut;
    /** on the rope, Space has been let go since hooking on (the Space that hooked on is no window entry or let-go) */
    private static boolean jumpArmed;
    private static float promptAlpha, ropeAlpha;
    private static long seatEnd = Long.MIN_VALUE;
    private record Reel(Vec3 tie, Vec3 from, long start) {
    }

    private static final java.util.List<Reel> REELS = new java.util.ArrayList<>();
    /** the rappeller holding the rope: one hand high on it, one low on the brake, climbing hand over hand (RappelPose; not with a gun) */
    private static final net.minecraft.client.model.HumanoidModel.ArmPose ROPE = net.minecraft.client.model.HumanoidModel.ArmPose.create(
            "M6S_ROPE", true, (model, entity, arm) -> RappelPose.arms(entity, model, true, true));
    private static double[] normal;
    /** +1 / -1: which way round the wall the held strafe key goes; 0 when none is held */
    private static int way;
    private static int lastSide;
    private static double riseTo = Double.NaN;

    // 지붕 끝을 따라갈 때만 자동 상승
    private static double uphill(double y, double oldTop, double top, double dy, double nextY) {
        if (dy < 0 || top < oldTop) {
            riseTo = Double.NaN;
            return nextY;
        }
        if (top > oldTop && (y >= oldTop - 0.35 || !Double.isNaN(riseTo))) riseTo = top;
        if (Double.isNaN(riseTo)) return nextY;
        double target = Math.min(top, riseTo);
        double result = Math.max(nextY, Math.min(target, y + Rappel.DROP));
        if (result >= target - 1e-5) riseTo = Double.NaN;
        return result;
    }
    /** the screen was turned over when `way` was worked out */
    private static boolean wayTurned;
    private static int crouch;
    private static boolean onSeat;
    private static int seatKind;
    /** leaning out of a window: the way the player faced as it began (they turn from it to face the wall) */
    private static float leanYaw;
    /** pose stack pushes made in Pre, popped in Post */
    private static final Map<Integer, Integer> PUSHED = new HashMap<>();
    /** mouse turns are being mirrored, from this last view */
    private static boolean mirroring;
    private static float lastYaw, lastPitch;

    private RappelClient() {
    }

    public static void sync(int entity, Hang hang) {
        Minecraft mc = Minecraft.getInstance();
        if (hang == null) {
            Hang was = Rappel.CLIENT.remove(entity);
            Entity e = mc.level == null ? null : mc.level.getEntity(entity);
            boolean entering = e != null && e.getVehicle() instanceof RappelSeat seat && seat.entering();
            if (was != null && e != null && !entering) {          // the rope reels back up to its tie
                RappelGeo.Held held = RappelGeo.hold(mc.level, was, e.position(), was.out0().getStepX(), was.out0().getStepZ());
                if (held != null) {
                    REELS.add(new Reel(held.anchor(was).add(held.normal().scale(0.08)).add(0, was.underEave() && was.lip() > 1 ? -.16 : .04, 0), e.position().add(0, 0.95, 0), mc.level.getGameTime()));
                }
            }
            if (mc.player != null && mc.player.getId() == entity && !(mc.player.getVehicle() instanceof RappelSeat)
                    && mc.level != null && mc.level.getGameTime() - seatEnd > 3) {
                crouch = 6;                         // touched down: a short crouch as the rope comes off
            }
        } else {
            Rappel.CLIENT.put(entity, hang);
        }
        if (mc.level != null) {
            Entity e = mc.level.getEntity(entity);
            if (e != null) {
                e.refreshDimensions();   // the eye height while upside down (Rappel.onSize)
            }
        }
        if (hang == null && mc.player != null && mc.player.getId() == entity) {
            forward = strafe = 0;
            jump = sneak = sprint = false;
            normal = null;
            lastSide = 0;
            riseTo = Double.NaN;
            way = 0;
        }
    }

    private static Hang mine() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? null : Rappel.CLIENT.get(p.getId());
    }

    /**
     * The flip key is the sneak key too (the Siege key profile puts both on C, as R6): then C only flips, and the fast
     * drop is the sprint key held while going down. With the two on different keys the sneak key drops fast as ever.
     */
    private static boolean flipIsSneak() {
        return !KEY_FLIP.isUnbound() && KEY_FLIP.getKey().equals(Minecraft.getInstance().options.keyShift.getKey());
    }

    /** the fast drop's key as the prompt names it: the sneak key, or sprint + the key that goes down (`down`) */
    private static Component dropKey(KeyMapping down) {
        Minecraft mc = Minecraft.getInstance();
        return !flipIsSneak() ? mc.options.keyShift.getTranslatedKeyMessage()
                : Component.empty().append(mc.options.keySprint.getTranslatedKeyMessage()).append("+").append(down.getTranslatedKeyMessage());
    }

    /** hanging upside down with one's own first-person view rolled over (onCamera): the controls follow the screen */
    private static boolean screenTurned() {
        Minecraft mc = Minecraft.getInstance();
        Hang h = mine();
        return h != null && h.inverted() && !(mc.player.getVehicle() instanceof RappelSeat) && mc.getCameraEntity() == mc.player
                && mc.options.getCameraType().isFirstPerson();
    }

    /**
     * With the view rolled over, a mouse turn is mirrored so the picture moves with the hand as it does upright: the
     * turn since the last look (the mouse turns the player as it moves, Forge has no event for it) is put the other
     * way. A jump of 60 degrees or more is someone setting the view (a teleport), not the mouse, and stays. Run before
     * every tick and every frame; off the rope, upright, in third person or on a seat it stops at once.
     */
    private static void mirrorTurns() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        // just off a seat the server sets the player down (a teleport with its rotation): that is no mouse turn
        if (p == null || !screenTurned() || mc.level == null || mc.level.getGameTime() - seatEnd <= 3) {
            mirroring = false;
            return;
        }
        float yaw = p.getYRot(), pitch = p.getXRot();
        if (mirroring) {
            float dy = yaw - lastYaw, dx = pitch - lastPitch;
            if ((dy != 0 || dx != 0) && Math.abs(dy) < 60 && Math.abs(dx) < 60) {
                float ny = lastYaw - dy, nx = Mth.clamp(lastPitch - dx, -90, 90);
                p.setYRot(ny);
                p.yRotO += ny - yaw;
                p.setXRot(nx);
                p.xRotO = Mth.clamp(p.xRotO + nx - pitch, -90, 90);
                yaw = ny;
                pitch = nx;
            }
        }
        mirroring = true;
        lastYaw = yaw;
        lastPitch = pitch;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTickStart(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            mirrorTurns();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFrame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            mirrorTurns();
        }
    }

    /** On the rope the walking keys work the rope: read them, then take them off the player. After an entry: crouch a moment. */
    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (event.getEntity() != Minecraft.getInstance().player) {
            return;
        }
        Input in = event.getInput();
        if (mine() == null) {
            jumpArmed = false;
            if (crouch > 0) {
                in.shiftKeyDown = true;
            }
            return;
        }
        if (!in.jumping) {
            jumpArmed = true;
        }
        if (Drones.clientAway()) {          // driving a drone from the rope: the keys are the drone's, the body hangs still
            forward = strafe = 0;
            jump = sneak = sprint = false;
        } else {
            forward = screenTurned() ? -in.forwardImpulse : in.forwardImpulse;   // toward the roof, as the rope goes
            strafe = in.leftImpulse;
            jump = in.jumping && jumpArmed;
            sprint = Minecraft.getInstance().options.keySprint.isDown();
            sneak = flipIsSneak() ? sprint && forward < -0.1f : in.shiftKeyDown;     // the fast drop
        }
        in.forwardImpulse = 0;
        in.leftImpulse = 0;
        in.up = in.down = in.left = in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    /** Move along the rope (sprint: faster), held off the wall and round its corners, then tell the server the keys. */
    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.CLIENT || event.player != mc.player || mc.level == null) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p.tickCount % 20 == 0) {      // ropes of players gone out of sight
            Rappel.CLIENT.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        }
        if (crouch > 0) {
            crouch--;
        }
        if (p.getVehicle() instanceof RappelSeat seat) {
            if (!onSeat) {
                mc.gui.setOverlayMessage(Component.empty(), false);   // not "press shift to dismount"
                leanYaw = p.getYRot();
            }
            onSeat = true;
            seatKind = seat.kind();
            if (seatKind == RappelSeat.LEAN_OUT) {      // out over the sill, turning round to face the wall
                float u = Mth.clamp((seat.tickCount - RappelSeat.OVER) / (float) (RappelSeat.LEAN_TICKS - RappelSeat.OVER), 0, 1);
                Vec3 n = seat.outNormal();
                float wall = (float) Math.toDegrees(Math.atan2(n.x, -n.z));
                float yaw = Mth.rotLerp(u * u * (3 - 2 * u), leanYaw, wall);
                p.yRotO = p.getYRot();
                p.setYRot(yaw);
                p.setYHeadRot(yaw);
            }
            return;
        }
        if (onSeat) {
            onSeat = false;
            seatEnd = mc.level.getGameTime();
            if (seatKind == RappelSeat.CRASH || seatKind == RappelSeat.BREACH_IN) {
                crouch = 12;                // landed inside
            }
        }
        Hang h = Rappel.CLIENT.get(p.getId());
        if (h == null) {
            return;
        }
        double[] n0 = normal != null ? normal : new double[]{h.out0().getStepX(), h.out0().getStepZ()};
        RappelGeo.Held cur = RappelGeo.hold(mc.level, h, p.position(), n0[0], n0[1]);
        if (cur == null) {
            return;
        }
        boolean turned = screenTurned();
        int side = Math.abs(strafe) < 0.1 ? 0 : (strafe > 0 ? 1 : -1);
        if (side != lastSide) way = 0;
        lastSide = side;
        if (side == 0 || turned != wayTurned) {   // let go, or the screen turned over under the key: start again
            way = 0;
        }
        if (Math.abs(strafe) >= 0.1 && way == 0) {
            // A = the screen's left: the player's left, or with the view rolled over (first person, upside down) their right
            Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
            double d = new Vec3(look.z, 0, -look.x).dot(cur.tangent()) * (turned ? -1 : 1);
            way = (strafe > 0 ? 1 : -1) * (d >= 0 ? 1 : -1);
            wayTurned = turned;
        }
        double du = way * (sprint ? Rappel.SIDE_FAST : Rappel.SIDE);
        double dy = sneak ? -Rappel.DROP
                : forward > 0.1 ? (sprint ? Rappel.UP_FAST : Rappel.UP) : forward < -0.1 ? -(sprint ? Rappel.DOWN_FAST : Rappel.DOWN) : 0;
        RappelGeo.Move move = RappelGeo.glideMove(mc.level, h, cur, du, dy);
        if (!move.hang().equals(h)) {
            Rappel.CLIENT.put(p.getId(), move.hang());
        }
        RappelGeo.Held next = move.held();
        normal = new double[]{next.nx(), next.nz()};
        Vec3 pos = p.position();
        p.setDeltaMovement(Vec3.ZERO);
        double y = uphill(pos.y, h.topFeet(), move.hang().topFeet(), dy, next.pos().y);
        p.move(MoverType.SELF, new Vec3(next.pos().x, y, next.pos().z).subtract(pos));
        if (p.getY() < y - 0.001) riseTo = Double.NaN;
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        p.setSprinting(false);
        M6SNet.sendToServer(new RappelMessages.Input(forward, strafe, jump, sneak, sprint));
    }

    /**
     * The rappel keys. Off the rope (with the rope in the inventory, or in creative): wherever find() has a spot the
     * prompt shows, and one press of the attach key asks the server to hook on (the player list stays shut for that
     * press). On the rope: the flip key turns you over, a tap of the attach key lets go.
     */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            canHook = canPry = prying = false;
            return;
        }
        long now = mc.level.getGameTime();
        REELS.removeIf(r -> now - r.start > REEL);
        if (!mc.isPaused()) {
            RappelPose.tick(mc);
            RappelSound.tick(mc);
        }
        // in the Siege mode Space hooks on too (held at a hook spot, as the attach key; VaultClient leaves it to us there)
        boolean down = KEY_ATTACH.isDown() || spaceHooks(mc, p);
        if (!down) {
            listShut = false;
            hookHeld = false;
            pryHeld = false;
        }
        if (prying && (!down || mc.screen != null)) {     // let go: the server cancels (or it is over already)
            prying = false;
            M6SNet.sendToServer(new RappelMessages.Action(Rappel.PRY_STOP));
        }
        if (mc.screen != null) {
            tap = 0;
            return;
        }
        if (mine() != null) {
            canHook = canPry = false;
            hooking = 0;
            if (flipIsSneak()) {             // C is the flip here: the toggled crouch it also flips stays off (SiegeKeys)
                SiegeKeys.uncrouch();
            }
            if (Drones.clientAway()) {      // the rope's keys wait while a drone is driven; one still down after is no tap
                tap = 0;
                hookHeld = down;
                while (KEY_ATTACH.consumeClick()) {
                    // nothing
                }
                while (KEY_FLIP.consumeClick()) {
                    // nothing
                }
                return;
            }
            if (hookHeld) {
                tap = 0;
            } else if (down) {
                tap++;
            } else {
                if (tap > 0 && tap <= TAP && !(p.getVehicle() instanceof RappelSeat)) {
                    M6SNet.sendToServer(new RappelMessages.Action(Rappel.RELEASE));
                }
                tap = 0;
            }
            while (KEY_ATTACH.consumeClick()) {
                // the tap is timed above
            }
            while (KEY_FLIP.consumeClick()) {
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.FLIP));
            }
            return;
        }
        tap = 0;
        while (KEY_FLIP.consumeClick()) {
            // nothing to flip off the rope
        }
        if (p.tickCount % 4 == 0) {
            // no prompt (and no hook-on) while a barricade or reinforcement goes up or a gadget is held on; out of the
            // hostage mode, at a barricade on its room side the key is the pry's
            boolean free = !p.isPassenger() && !p.isSpectator() && DeployClient.kind(p) == null && !p.isUsingItem();
            canPry = free && !LeanClient.controls()      // in the hostage mode the pry is the interact key's (InteractClient)
                    && com.portvalkyrie.m6s.siege.BarricadePry.target(mc.level, p) != null;
            canHook = !canPry && free && Rappel.allowed(p) && Rappel.find(p) != null;
        }
        while (KEY_ATTACH.consumeClick()) {
            // the hold is timed below
        }
        if (canPry || prying) {                   // pressed at the barricade: the server times it on the shared gauge
            hooking = 0;
            if (down && !prying && !pryHeld) {
                prying = true;
                pryHeld = true;
                listShut = true;
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.PRY));
            }
            return;
        }
        if (down && canHook && !hookHeld) {      // held through the prompt: hook on
            listShut = true;
            if (++hooking >= HOOK_HOLD) {
                hooking = 0;
                hookHeld = true;
                canHook = false;
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.ATTACH));
            }
        } else {
            hooking = 0;                         // let go early, or nowhere to hook: nothing
        }
    }

    /** a hook spot is in reach (the prompt shows): Space is the rope's there, not the vault's (VaultClient) */
    static boolean hookable() {
        return canHook;
    }

    /** the Siege keys: off the rope, Space (the jump key) held works as the attach key */
    private static boolean siegeRope(LocalPlayer p) {
        return p != null && com.portvalkyrie.m6s.match.SiegeMode.on(p);
    }

    private static boolean spaceHooks(Minecraft mc, LocalPlayer p) {
        return siegeRope(p) && mine() == null && mc.screen == null && !p.isPassenger() && mc.options.keyJump.isDown();
    }

    /** the key the prompts name for hooking on and letting go: Space in the mode, the attach key out of it */
    private static Component attachKey(Minecraft mc) {
        return siegeRope(mc.player) ? mc.options.keyJump.getTranslatedKeyMessage() : KEY_ATTACH.getTranslatedKeyMessage();
    }

    /** while the rappel prompt shows (or its press is still held), the attach key is the rappel's: no player list */
    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if ((canHook || listShut) && KEY_ATTACH.isDown() && event.getOverlay().id().equals(VanillaGuiOverlay.PLAYER_LIST.id())) {
            event.setCanceled(true);
        }
    }

    private static final HoldGauge.Fade FADE = new HoldGauge.Fade();

    /** one of the rappel's prompts is on the screen (the interact key's then goes a line higher) */
    static boolean prompting() {
        return promptAlpha > 0.02f || ropeAlpha > 0.02f;
    }

    /** the key prompts, small, bottom centre over the hotbar and clear of the action bar; they fade in and out */
    public static void hud(net.minecraftforge.client.gui.overlay.ForgeGui gui, net.minecraft.client.gui.GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || HoldGauge.visible()) {   // a hold's gauge has the spot
            return;
        }
        boolean hanging = mine() != null && !(mc.player.getVehicle() instanceof RappelSeat) && !Drones.clientAway();
        float fade = FADE.step();          // by the clock, not by the frame
        promptAlpha = Mth.clamp(promptAlpha + ((canHook || canPry) && !hanging ? fade : -fade), 0, 1);
        ropeAlpha = Mth.clamp(ropeAlpha + (hanging ? fade : -fade), 0, 1);
        Component text;
        float a;
        if (ropeAlpha > 0.02f) {
            Hang mine = mine();
            if (siegeRope(mc.player)) {          // Space: in through the window in front, else let go (Rappel)
                boolean turned = mine != null && mine.inverted() && screenTurned();
                text = mine != null && mine.inverted()
                        ? Component.translatable("hud.m6s.rappel.controls_inverted_siege",
                        (turned ? mc.options.keyUp : mc.options.keyDown).getTranslatedKeyMessage(),
                        (turned ? mc.options.keyDown : mc.options.keyUp).getTranslatedKeyMessage(),
                        mc.options.keyJump.getTranslatedKeyMessage(), KEY_FLIP.getTranslatedKeyMessage())
                        : Component.translatable("hud.m6s.rappel.controls_siege", mc.options.keyJump.getTranslatedKeyMessage(),
                        KEY_FLIP.getTranslatedKeyMessage(), dropKey(mc.options.keyDown));
            } else if (mine != null && mine.inverted()) {  // which of W and S goes down, as the screen shows it
                boolean turned = screenTurned();
                text = Component.translatable("hud.m6s.rappel.controls_inverted",
                        (turned ? mc.options.keyUp : mc.options.keyDown).getTranslatedKeyMessage(),
                        (turned ? mc.options.keyDown : mc.options.keyUp).getTranslatedKeyMessage(),
                        KEY_ATTACH.getTranslatedKeyMessage(), KEY_FLIP.getTranslatedKeyMessage(),
                        mc.options.keyJump.getTranslatedKeyMessage(), dropKey(turned ? mc.options.keyUp : mc.options.keyDown));
            } else {
                text = Component.translatable("hud.m6s.rappel.controls", KEY_ATTACH.getTranslatedKeyMessage(), KEY_FLIP.getTranslatedKeyMessage(),
                        mc.options.keyJump.getTranslatedKeyMessage(), dropKey(mc.options.keyDown));
            }
            a = ropeAlpha;
        } else if (promptAlpha > 0.02f) {
            text = Component.translatable(canPry ? "hud.m6s.pry.prompt" : "hud.m6s.rappel.prompt", canPry ? KEY_ATTACH.getTranslatedKeyMessage() : attachKey(mc));
            a = promptAlpha;
        } else {
            return;
        }
        float fill = ropeAlpha > 0.02f ? 0 : Math.min(1, (hooking + (hooking > 0 ? partial : 0)) / HOOK_HOLD);
        HoldGauge.box(g, mc.font, text, w, h, a, fill, 0xE0B040);   // the hold filling the prompt
    }

    /** Upside down the view rolls over; through a window entry it swings (after everyone else's camera changes). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float pt = (float) event.getPartialTick();
        if (mc.player.getVehicle() instanceof RappelSeat seat) {
            event.setPitch(event.getPitch() + seat.camPitch(pt));
            event.setRoll(event.getRoll() + seat.camRoll(pt) + seat.flipRoll(pt));   // over the edge: turning upside down
            return;
        }
        float roll = viewRoll();           // 180 upside down; a flip on the rope turns to it over FLIP_MS
        if (roll != 0) {
            event.setRoll(event.getRoll() + roll);
        }
    }

    /** the manual flip's view turn: about a quarter of a second, eased (the hang's own state switches at once) */
    private static final float FLIP_MS = 250;
    private static float rollFrom, rollTo;
    private static long rollStart;
    private static boolean rollHanging, rollInverted;

    /** the view's roll for hanging upside down, now: on its way from where it was when the flip came to where it goes */
    private static float viewRoll() {
        if (rollFrom == rollTo) {
            return rollTo;
        }
        float k = (net.minecraft.Util.getMillis() - rollStart) / FLIP_MS;
        return k >= 1 ? rollTo : Mth.lerp(com.portvalkyrie.m6s.Anim.easeInOut(Math.max(0, k)), rollFrom, rollTo);
    }

    /**
     * Follows the local hang's flips for the view. Flipped while hanging on the rope: the roll starts from the angle
     * it has right now (a second flip mid-turn goes back from there, no jump). Anything else (hooking on, a seat's own
     * turn over the roof edge, off the rope) sets it at once, as before.
     */
    @SubscribeEvent
    public static void onFlipTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Hang h = mine();
        boolean hanging = h != null && mc.player != null && !(mc.player.getVehicle() instanceof RappelSeat);
        boolean inverted = h != null && h.inverted();
        float to = inverted ? 180 : 0;
        if (!hanging || !rollHanging) {
            rollFrom = rollTo = to;
        } else if (inverted != rollInverted) {
            rollFrom = viewRoll();
            rollTo = to;
            rollStart = net.minecraft.Util.getMillis();
        }
        rollHanging = hanging;
        rollInverted = inverted;
    }

    /**
     * Upside down: drawn flipped about its middle, as vanilla flips Dinnerbone. In a window entry: leaning back about
     * the hips, the seat's riding pose putting the legs forward. Not one's own first-person body.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPre(RenderPlayerEvent.Pre event) {
        Player p = event.getEntity();
        Minecraft mc = Minecraft.getInstance();
        if (p == mc.player && mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float yaw = Mth.rotLerp(event.getPartialTick(), p.yBodyRotO, p.yBodyRot);
        PoseStack ps = event.getPoseStack();
        Hang hang = Rappel.CLIENT.get(p.getId());
        if (hang != null && !hang.inverted() && !(p.getVehicle() instanceof RappelSeat)) {
            // holding the rope (unless a gun is out: its own pose); sitting back in the harness, knees bent, feet on the wall
            if (com.tacz.guns.api.item.IGun.getIGunOrNull(p.getMainHandItem()) == null) {
                event.getRenderer().getModel().rightArmPose = ROPE;
                event.getRenderer().getModel().leftArmPose = ROPE;
            }
            int pushed = RappelPose.pre(event, hang);
            if (pushed > 0) {
                PUSHED.merge(p.getId(), pushed, Integer::sum);
            }
            return;
        }
        if (hang != null && !hang.inverted() && p.getVehicle() instanceof RappelSeat) {
            RappelPose.pre(event, hang);     // the legs blend into the seat's straight ones
        }
        if (p.getVehicle() instanceof RappelSeat seat) {
            if (seat.flipping()) {           // over the edge head first, turning about the way it faces into the hang's flip
                float roll = seat.flipRoll(event.getPartialTick());
                Vec3 f = seat.outNormal().scale(-1);
                float mid = (p.getBbHeight() + 0.1f) / 2;
                ps.pushPose();
                ps.translate(0, mid, 0);
                ps.mulPose(new org.joml.Quaternionf().rotateAxis((float) Math.toRadians(roll), (float) f.x, 0, (float) f.z));
                ps.translate(0, -mid, 0);
                PUSHED.merge(p.getId(), 1, Integer::sum);
                return;
            }
            float lean = seat.lean(event.getPartialTick());
            float r = (float) Math.toRadians(yaw);
            ps.pushPose();
            ps.translate(0, 0.9, 0);
            ps.mulPose(new org.joml.Quaternionf().rotateAxis((float) Math.toRadians(-lean), Mth.cos(r), 0, Mth.sin(r)));
            ps.translate(0, -0.9, 0);
            PUSHED.merge(p.getId(), 1, Integer::sum);
            return;
        }
        Hang h = Rappel.CLIENT.get(p.getId());
        if (h == null || !h.inverted()) {
            return;
        }
        float turn = 180 - yaw;
        ps.pushPose();
        ps.translate(0, p.getBbHeight() + 0.1f, 0);
        ps.mulPose(Axis.YP.rotationDegrees(turn));
        ps.mulPose(Axis.ZP.rotationDegrees(180));
        ps.mulPose(Axis.YP.rotationDegrees(-turn));
        PUSHED.merge(p.getId(), 1, Integer::sum);
    }

    @SubscribeEvent
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        RappelPose.post(event);             // the split legs, in the pushes made in Pre
        Integer n = PUSHED.remove(event.getEntity().getId());
        for (int i = 0; n != null && i < n; i++) {
            event.getPoseStack().popPose();
        }
    }

    /** Every rope: from its hook on the roof edge, straight above its rappeller, to the waist. */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || Rappel.CLIENT.isEmpty() && REELS.isEmpty() || mc.level == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        float pt = event.getPartialTick();
        RappelRig rig = new RappelRig(mc.level, ps, buffers, cam);
        for (Map.Entry<Integer, Hang> en : Rappel.CLIENT.entrySet()) {
            if (!(mc.level.getEntity(en.getKey()) instanceof Player p)) {
                continue;
            }
            if (p.getVehicle() instanceof RappelSeat seat && seat.entering() && seat.progress(pt) > seat.through()) {
                continue;                   // let go as the feet go through the window
            }
            Hang h = en.getValue();
            Vec3 body = new Vec3(Mth.lerp(pt, p.xo, p.getX()), Mth.lerp(pt, p.yo, p.getY()), Mth.lerp(pt, p.zo, p.getZ()));
            double[] n0 = p == mc.player && normal != null ? normal : new double[]{h.out0().getStepX(), h.out0().getStepZ()};
            RappelGeo.Held held = RappelGeo.hold(mc.level, h, body, n0[0], n0[1]);
            if (held == null) {
                continue;
            }
            Vec3 out = held.normal();
            boolean ceiling = h.underEave() && h.lip() > 1;
            Vec3 hook = held.anchor(h).add(out.scale(0.08)).add(0, ceiling ? -.16 : .04, 0);
            if (p.getVehicle() instanceof RappelSeat seat && seat.kind() == RappelSeat.START_BELOW && seat.tickCount + pt < RappelSeat.CAUGHT) {
                float u = (seat.tickCount + pt) / RappelSeat.CAUGHT;   // thrown up in an arc from the hands
                Vec3 hand = body.add(0, 1.45, 0).add(out.scale(-0.2));
                hook = hand.lerp(hook, u).add(out.scale(1.2 * Math.sin(Math.PI * u))).add(0, 0.8 * Math.sin(Math.PI * u), 0);
            }
            Vec3 waist = body.add(0, 0.95, 0).subtract(out.scale(0.12)).add(out.scale(RappelPose.shift(p, pt)));   // the harness, as drawn
            if (p == mc.player && mc.getCameraEntity() == p && mc.options.getCameraType().isFirstPerson()) {
                // one's own rope, first person: thin, from the upper hand on it (front right, over the eye), and never
                // within 0.6 of the camera, so it can't fill the view whichever way one looks
                Vec3 look = Vec3.directionFromRotation(0, p.getViewYRot(pt));
                Vec3 right = new Vec3(-look.z, 0, look.x);
                Vec3 hand = cam.add(look.scale(0.35)).add(right.scale(0.25)).add(0, 0.25, 0);
                Vec3 d = hand.subtract(hook);
                double len = d.length(), cut = len;
                for (double s = len; s > 0; s -= 0.05) {   // back up the rope from the hand until it is clear of the camera
                    if (hook.add(d.scale(s / len)).distanceTo(cam) >= 0.6) {
                        cut = s;
                        break;
                    }
                    cut = 0;
                }
                if (cut > 0.05) {
                    rig.line(hook, hook.add(d.scale(cut / len)), .009);
                }
            } else {
                rig.line(hook, rig.descender(waist, out), .016);
            }
            rig.hook(hook, out, ceiling);
        }
        long now = mc.level.getGameTime();
        for (Reel r : REELS) {
            float u = Mth.clamp((now - r.start + pt) / REEL, 0, 1);
            Vec3 end = r.from.lerp(r.tie, u * u);
            if (end.distanceTo(r.tie) > 0.05) {
                rig.line(r.tie, end, .016);
            }
        }
        rig.finish(buffers);
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            Rappel.CLIENT.clear();
            riseTo = Double.NaN;
        PUSHED.clear();
            mirroring = false;
            RappelPose.clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Rappel.CLIENT.clear();
        riseTo = Double.NaN;
        PUSHED.clear();
        mirroring = false;
    }
}
