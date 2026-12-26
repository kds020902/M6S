package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.DroneMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.Set;

/**
 * Driving a drone from its camera. The server says which drone (View); the camera becomes the drone, the body's
 * movement input is held at zero, WASD / Space / mouse look go to the server every tick (Input), the scan key held
 * scans (ScanClient, match/Scan; its gauge the shared one), the view key (5, SiegeBindings.VIEW) or the sneak goes back
 * to the body; the view key also gets onto one's drone (or, with no drone out, the security cameras: CctvClient), the
 * next key ({@link #KEY}, the left button) cycles. 6 throws a drone only from the body (GadgetKeyClient). Also the HUD.
 * <p>
 * The look is the player's own rotation: the mouse turns the player as always and that IS the drone camera (the
 * body turns with it while driving and faces back where it was on return). Snapping the body back every frame and
 * keeping a separate look made the many camera mods in the pack (TACZ, ParCool, ZeroContact, lrtactical, Superb
 * Warfare, ...) that read the player's rotation fight the drone view. The camera handler runs last and always
 * writes the drone look; first person is held while driving.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class DroneClient {
    /**
     * On a drone or a camera: the next drone / camera (2026-11-18; the left button by default, R6's, the player's to
     * rebind: SiegeKeyContext.VIEW, live only while the view is away). Opening and closing the view is SiegeBindings.VIEW
     * (5); no key is needed to get onto a drone or a camera any more.
     */
    public static final KeyMapping KEY = new KeyMapping("key.m6s.view_next", SiegeKeyContext.VIEW, InputConstants.Type.MOUSE,
            GLFW.GLFW_MOUSE_BUTTON_LEFT, "key.categories.m6s");
    private static boolean viewWas, nextWas;
    private static final Set<ResourceLocation> HIDDEN = Set.of(VanillaGuiOverlay.HOTBAR.id(), VanillaGuiOverlay.PLAYER_HEALTH.id(),
            VanillaGuiOverlay.ARMOR_LEVEL.id(), VanillaGuiOverlay.FOOD_LEVEL.id(), VanillaGuiOverlay.EXPERIENCE_BAR.id(),
            VanillaGuiOverlay.ITEM_NAME.id(), VanillaGuiOverlay.AIR_LEVEL.id(), VanillaGuiOverlay.MOUNT_HEALTH.id(),
            VanillaGuiOverlay.JUMP_BAR.id());

    private static int droneId = -1;
    private static int index;
    private static int total;
    private static int waiting;
    private static float lookYaw;
    private static float lookPitch;
    private static float bodyYaw;
    private static float bodyPitch;
    /** the name the drone view holds the camera under (CameraHold) */
    private static final String CAMERA = "drone";
    private static boolean shiftWas = true;
    /** the body was crouched by the toggle (Siege profile) when driving began: crouched again on the way back */
    private static boolean crouchedWas;

    private DroneClient() {
    }

    public static boolean active() {
        return droneId >= 0;
    }

    /** the view is away from the body: on a drone, or on a security camera */
    public static boolean away() {
        return active() || CctvClient.active();
    }

    // ---------------------------------------------------------------- the throw and the link coming up

    /** the throw's arm: back and up (WIND), forward and down (to RELEASE), out of view (to THROW); ticks */
    private static final int WIND = 2, RELEASE = 5, THROW = 8;
    /** the camera feed coming up after a connect, and the view coming back after it: milliseconds */
    private static final float LINK_MS = 350, BACK_MS = 200;
    private static long thrownAt = -1000;
    private static InteractionHand thrownHand = InteractionHand.MAIN_HAND;
    private static long linkAt, backAt;

    /** the local player just threw a drone (DroneItem.use on this side): the bare arm throws it */
    public static void thrown(net.minecraft.world.entity.player.Player player, InteractionHand hand) {
        Minecraft mc = Minecraft.getInstance();
        if (player != mc.player || mc.level == null || active()) {
            return;
        }
        int out = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof com.portvalkyrie.m6s.drone.DroneEntity d && !d.isRemoved() && player.getUUID().equals(d.owner())) {
                out++;
            }
        }
        if (out >= Drones.MAX) {
            return;        // the server will refuse it
        }
        thrownAt = mc.level.getGameTime();
        thrownHand = hand;
    }

    /** ticks into the local player's throw, -1 when there is none */
    static float throwing(float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return -1;
        }
        float k = mc.level.getGameTime() - thrownAt + partial;
        return k < 0 || k >= THROW ? -1 : k;
    }

    /** 드론 조종 중에는 플레이어 손·아이템을 숨기고, 던지는 순간에만 투척 팔을 그림 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(net.minecraftforge.client.event.RenderHandEvent event) {
        if (active()) {
            event.setCanceled(true);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        float k = mc.player == null ? -1 : throwing(event.getPartialTick());
        if (k < 0 || event.getHand() != thrownHand) {
            return;
        }
        event.setCanceled(true);
        net.minecraft.world.entity.HumanoidArm arm = thrownHand == InteractionHand.MAIN_HAND ? mc.player.getMainArm() : mc.player.getMainArm().getOpposite();
        float f = arm == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1;
        float wind = Anim.easeOut(Anim.phase(k, 0, WIND));
        float go = Anim.easeInOut(Anim.phase(k, WIND, RELEASE));
        float away = Anim.phase(k, RELEASE, THROW);
        com.mojang.blaze3d.vertex.PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ChargeClient.armTransform(ps, arm, -0.04f, 0.04f + 0.2f * wind - 0.28f * go - 0.5f * away * away, 0.1f * wind - 0.38f * go);
        ChargeClient.roll(ps, f, f * (-15 - 25 * go));
        ChargeClient.renderArm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), mc.player, arm);
        ps.popPose();
    }

    // ---------------------------------------------------------------- server packets

    public static void view(DroneMessages.View m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        if (m.id() < 0) {
            stop();
            return;
        }
        if (!active()) {
            bodyYaw = mc.player.getYRot();
            bodyPitch = mc.player.getXRot();
            CameraHold.take(CAMERA, CameraType.FIRST_PERSON);
            // 드론 진입 시점의 앉기 상태 저장 (엎드리기 Pose.SWIMMING은 제외)
            crouchedWas = mc.player.isCrouching() || (mc.options.keyShift.isDown() && !mc.player.isVisuallyCrawling());
        }
        if (droneId != m.id()) {
            linkAt = net.minecraft.Util.getMillis();     // the feed comes up (hud): a cut with a short transition, no flying camera
        }
        Entity e = mc.level == null ? null : mc.level.getEntity(m.id());
        face(mc.player, e != null ? e.getYRot() : mc.player.getYRot(), 0);   // look where the drone faces
        droneId = m.id();
        index = m.index();
        total = m.total();
        waiting = 0;
        shiftWas = mc.options.keyShift.isDown();
        Drones.clientDroning = true;
    }

    /** turn the player (the drone look) to yaw / pitch at once, with no interpolation from the old view */
    private static void face(LocalPlayer p, float yaw, float pitch) {
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
        p.yBodyRot = yaw;
    }

    private static void stop() {
        Minecraft mc = Minecraft.getInstance();
        if (active() && mc.player != null) {
            mc.setCameraEntity(mc.player);
            backAt = net.minecraft.Util.getMillis();
            face(mc.player, bodyYaw, bodyPitch);   // back to where the body was facing
            CameraHold.release(CAMERA);    // the camera the player had before the first hold on it
            // 토글 앉기 상태가 진입 전과 달라졌으면 원래대로 복구함
            if (mc.options.toggleCrouch().get() && mc.options.keyShift.isDown() != crouchedWas) {
                mc.options.keyShift.setDown(true);
            }
        }
        crouchedWas = false;
        droneId = -1;
        CameraHold.release(CAMERA);
        Drones.clientDroning = false;
    }

    // ---------------------------------------------------------------- driving

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            if (active()) {
                stop();
            }
            return;
        }
        while (KEY.consumeClick()) {
            // read as held below (a mouse button: onMouse)
        }
        // the view key (5): on a drone or a camera, back to the body; else onto one's drone, or the cameras (the server
        // says which, and who may: Drones.action). Only in the mode (its context), or while away already.
        boolean view = SiegeBindings.VIEW.isDown();
        if (view && !viewWas) {
            M6SNet.sendToServer(new DroneMessages.Action(away() ? DroneMessages.Action.BACK : DroneMessages.Action.NEXT));
        }
        viewWas = view;
        // the next drone / camera on a key of the keyboard (a mouse button is onMouse's, before the game sees it)
        boolean next = away() && KEY.getKey().getType() != InputConstants.Type.MOUSE && KEY.isDown();
        if (next && !nextWas) {
            M6SNet.sendToServer(new DroneMessages.Action(DroneMessages.Action.NEXT));
        }
        nextWas = next;
        if (!active()) {
            return;
        }
        Entity drone = mc.level.getEntity(droneId);
        if (drone == null || drone.isRemoved()) {
            if (++waiting > 60) {   // never showed up, or gone
                stop();
            }
            return;
        }
        if (mc.getCameraEntity() != drone) {
            mc.setCameraEntity(drone);
        }
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON) {   // F5 does nothing while driving
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        LocalPlayer p = mc.player;
        float pitch = Math.max(-90, Math.min(30, p.getXRot()));
        if (pitch != p.getXRot()) {
            p.setXRot(pitch);
        }
        lookYaw = p.getYRot();
        lookPitch = pitch;
        boolean shift = mc.options.keyShift.isDown();
        boolean toggle = mc.options.toggleCrouch().get();
        if (toggle ? (shift != shiftWas) : (shift && !shiftWas)) {
            M6SNet.sendToServer(new DroneMessages.Action(DroneMessages.Action.BACK));
        }
        shiftWas = shift;
        float forward = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
        float strafe = (mc.options.keyLeft.isDown() ? 1 : 0) - (mc.options.keyRight.isDown() ? 1 : 0);
        M6SNet.sendToServer(new DroneMessages.Input(forward, strafe, mc.options.keyJump.isDown(), lookYaw, lookPitch));
    }

    /** a drone of this player's out where the client can see it (owner synced, DroneEntity) */
    private static boolean ownsDrone(Minecraft mc) {
        java.util.UUID me = mc.player.getUUID();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof com.portvalkyrie.m6s.drone.DroneEntity d && !d.isRemoved() && me.equals(d.owner())) {
                return true;
            }
        }
        return false;
    }

    /** The body stands still: its movement input is zero while the drone has the keys. */
    @SubscribeEvent
    public static void onMovement(MovementInputUpdateEvent event) {
        if (active()) {
            event.getInput().forwardImpulse = 0;
            event.getInput().leftImpulse = 0;
            event.getInput().up = false;
            event.getInput().down = false;
            event.getInput().left = false;
            event.getInput().right = false;
            event.getInput().jumping = false;
            // 드론 조종 중에도 진입 전 앉기 자세를 유지함
            event.getInput().shiftKeyDown = crouchedWas;
        }
    }

    /** The drone camera looks exactly where the mouse points, whatever other camera mods did before us. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (active() && p != null && event.getCamera().getEntity().getId() == droneId) {
            float partial = (float) event.getPartialTick();
            event.setYaw(p.getViewYRot(partial));
            event.setPitch(Math.max(-90, Math.min(30, p.getViewXRot(partial))));
            event.setRoll(0);
        }
    }

    /**
     * On a drone or a camera the next view's mouse button (the left one by default) is that and nothing else: taken
     * before the game and the other mods (TACZ's trigger) see it.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && active() && event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT
                && event.getAction() == GLFW.GLFW_PRESS && !KEY.matchesMouse(event.getButton())) {
            event.setCanceled(true);
            M6SNet.sendToServer(new DroneMessages.Action(DroneMessages.Action.ZAP));
            return;
        }
        if (mc.screen != null || !away() || KEY.isUnbound() || KEY.getKey().getType() != InputConstants.Type.MOUSE
                || KEY.getKey().getValue() != event.getButton()) {
            return;
        }
        event.setCanceled(true);
        if (event.getAction() == GLFW.GLFW_PRESS) {
            M6SNet.sendToServer(new DroneMessages.Action(DroneMessages.Action.NEXT));
        }
    }

    /** No shooting, swinging or using with the body (the scan is on its own key: ScanClient). */
    @SubscribeEvent
    public static void onKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!active()) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            stop();
        }
    }

    // ---------------------------------------------------------------- HUD

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if (active() && HIDDEN.contains(event.getOverlay().id())) {
            event.setCanceled(true);
        }
    }

    /** The drone camera frame: corner brackets, REC, "드론 1/2", the controls. */
    public static void hud(ForgeGui gui, GuiGraphics g, float partialTick, int w, int h) {
        if (!active()) {
            float k = (net.minecraft.Util.getMillis() - backAt) / BACK_MS;
            if (backAt != 0 && k >= 0 && k < 1) {          // back in the body: up out of the dark
                g.fill(0, 0, w, h, (int) (200 * (1 - k) * (1 - k)) << 24);
            }
            return;
        }
        hudFrame(g, w, h);
        float k = (net.minecraft.Util.getMillis() - linkAt) / LINK_MS;
        if (k >= 0 && k < 1) {
            // the feed comes up like a monitor switched on: dark, opening from a line across the middle
            int half = Math.round(h / 2f * Anim.easeOut(k));
            g.fill(0, 0, w, h / 2 - half, 0xFF000000);
            g.fill(0, h / 2 + half, w, h, 0xFF000000);
            g.fill(0, h / 2 - half, w, h / 2 + half, (int) (230 * (1 - k) * (1 - k)) << 24 | 0x0C1014);
            g.fill(0, h / 2 - half - 1, w, h / 2 - half, 0xB0E8F0F0);
            g.fill(0, h / 2 + half, w, h / 2 + half + 1, 0xB0E8F0F0);
        }
    }

    private static void hudFrame(GuiGraphics g, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int m = 12, len = 26, t = 2, c = 0xD0E8F0F0;
        g.fill(0, 0, w, 16, 0x50000000);
        g.fill(0, h - 22, w, h, 0x50000000);
        for (int[] corner : new int[][]{{m, m, 1, 1}, {w - m, m, -1, 1}, {m, h - m, 1, -1}, {w - m, h - m, -1, -1}}) {
            int x = corner[0], y = corner[1], dx = corner[2], dy = corner[3];
            g.fill(Math.min(x, x + dx * len), y, Math.max(x, x + dx * len), y + dy * t, c);
            g.fill(x, Math.min(y, y + dy * len), x + dx * t, Math.max(y, y + dy * len), c);
        }
        boolean rec = mc.level != null && (mc.level.getGameTime() / 10) % 2 == 0;
        if (rec) {
            g.fill(m + 6, m + 6, m + 11, m + 11, 0xFFE03030);
        }
        g.drawString(font, Component.translatable("hud.m6s.drone", index, total), m + 15, m + 5, 0xFFFFFFFF, true);
        String move = mc.options.keyUp.getTranslatedKeyMessage().getString() + mc.options.keyLeft.getTranslatedKeyMessage().getString()
                + mc.options.keyDown.getTranslatedKeyMessage().getString() + mc.options.keyRight.getTranslatedKeyMessage().getString();
        Component hint = Component.translatable("hud.m6s.drone.controls", move, mc.options.keyJump.getTranslatedKeyMessage(),
                ScanClient.KEY.getTranslatedKeyMessage(), SiegeBindings.VIEW.getTranslatedKeyMessage(), KEY.getTranslatedKeyMessage());
        g.drawString(font, hint, (w - font.width(hint)) / 2, h - 15, 0xFFE0E0E0, true);
        g.fill(w / 2 - 5, h / 2, w / 2 - 2, h / 2 + 1, c);   // a thin reticle around the crosshair
        g.fill(w / 2 + 3, h / 2, w / 2 + 6, h / 2 + 1, c);
    }
}
