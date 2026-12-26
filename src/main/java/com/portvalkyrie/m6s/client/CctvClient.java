package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.cctv.Cctv;
import com.portvalkyrie.m6s.cctv.CctvBlockEntity;
import com.portvalkyrie.m6s.net.CctvMessages;
import com.portvalkyrie.m6s.net.DroneMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;

/**
 * Watching a security camera (cctv/Cctv on the server). The server says which (View) and whether this player turns it
 * (Control); the camera becomes a stand-in entity of this client's own at the lens (never in the world, nothing of
 * the server's), the body's movement input is held at zero, sneak goes back to the body, the drone key to the next
 * camera, the scan key scans (ScanClient), the ping key pings: all as on the drone, whose conventions this follows.
 * <p>
 * The one who turns it: the mouse turns the player as always and that IS the camera's look, kept inside what the
 * mount allows (Cctv.clampYaw / clampPitch, the same on the server) and sent as it changes; the server's word of it
 * goes to the others, who are shown that and whose own mouse does nothing. The body faces back where it was on return.
 * <p>
 * The view is drawn from the lens with what this client has of the world there: chunks and entities are sent for
 * where the BODY stands (the server's view distance, each entity type's tracking range from the body), so a camera
 * further off than that shows an empty world. The dead are moved to the camera by the server and have no such limit.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class CctvClient {
    private static final Set<ResourceLocation> HIDDEN = Set.of(VanillaGuiOverlay.HOTBAR.id(), VanillaGuiOverlay.PLAYER_HEALTH.id(),
            VanillaGuiOverlay.ARMOR_LEVEL.id(), VanillaGuiOverlay.FOOD_LEVEL.id(), VanillaGuiOverlay.EXPERIENCE_BAR.id(),
            VanillaGuiOverlay.ITEM_NAME.id(), VanillaGuiOverlay.AIR_LEVEL.id(), VanillaGuiOverlay.MOUNT_HEALTH.id(),
            VanillaGuiOverlay.JUMP_BAR.id());
    /** the name the camera view holds the game's camera type under (CameraHold) */
    private static final String CAMERA = "cctv";
    /** the feed coming up after a switch, and the view coming back to the body: milliseconds (as the drone's) */
    private static final float LINK_MS = 350, BACK_MS = 200;

    private static BlockPos pos;
    private static Vec3 eye = Vec3.ZERO;
    private static Entity lens;
    private static boolean wall;
    private static float base;
    private static int index, total;
    private static boolean control;
    /** where the camera looks, this tick and the last (the others' view goes between them), and the server's latest word */
    private static float yaw, pitch, yawO, pitchO, toYaw, toPitch;
    private static float sentYaw = Float.NaN, sentPitch = Float.NaN;
    /** game time the static is over, and why it is on (Cctv.BROKEN, DISABLED) */
    private static long stillUntil;
    private static int stillWhy;
    private static float bodyYaw, bodyPitch;
    private static boolean shiftWas = true;
    private static boolean crouchedWas;
    private static long linkAt, backAt;

    private CctvClient() {
    }

    public static boolean active() {
        return pos != null;
    }

    /** this client has a camera loaded somewhere: the drone key is worth sending without a drone (DroneClient) */
    public static boolean known() {
        return CctvBlockEntity.clientKnown();
    }

    /** the camera's picture is static right now, and why (0: it is not) */
    public static int still() {
        Minecraft mc = Minecraft.getInstance();
        return active() && mc.level != null && mc.level.getGameTime() < stillUntil ? stillWhy : 0;
    }

    // ---------------------------------------------------------------- server packets

    public static void view(CctvMessages.View m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!m.on()) {
            stop();
            return;
        }
        if (!active()) {
            bodyYaw = mc.player.getYRot();
            bodyPitch = mc.player.getXRot();
            CameraHold.take(CAMERA, CameraType.FIRST_PERSON);
            // 캠 진입 시점의 앉기 상태 저장 (엎드리기 Pose.SWIMMING은 제외)
            crouchedWas = mc.player.isCrouching() || (mc.options.keyShift.isDown() && !mc.player.isVisuallyCrawling());
        }
        if (!m.pos().equals(pos)) {
            linkAt = net.minecraft.Util.getMillis();     // the feed comes up: a cut with a short transition
        }
        pos = m.pos();
        eye = m.eye();
        wall = m.wall();
        base = m.base();
        index = m.index();
        total = m.total();
        control = false;                 // the server says so next if it is ours
        yaw = yawO = toYaw = m.yaw();
        pitch = pitchO = toPitch = m.pitch();
        sentYaw = sentPitch = Float.NaN;
        stillUntil = m.still() > 0 ? mc.level.getGameTime() + m.still() : 0;
        stillWhy = m.reason();
        lens = new Marker(EntityType.MARKER, mc.level);
        place();
        face(mc.player, yaw, pitch);
        shiftWas = mc.options.keyShift.isDown();
        Cctv.clientViewing = true;
        mc.setCameraEntity(lens);
    }

    public static void control(CctvMessages.Control m) {
        Minecraft mc = Minecraft.getInstance();
        if (!active() || mc.player == null) {
            return;
        }
        control = m.control();
        toYaw = m.yaw();
        toPitch = m.pitch();
        if (control) {                   // ours now: the mouse goes on from where the camera looks
            yaw = yawO = m.yaw();
            pitch = pitchO = m.pitch();
            face(mc.player, yaw, pitch);
            sentYaw = sentPitch = Float.NaN;
        }
    }

    public static void rot(CctvMessages.Rot m) {
        toYaw = m.yaw();
        toPitch = m.pitch();
    }

    public static void still(CctvMessages.Static m) {
        Minecraft mc = Minecraft.getInstance();
        if (active() && mc.level != null) {
            stillUntil = mc.level.getGameTime() + m.ticks();
            stillWhy = m.reason();
        }
    }

    /** turn the player (the camera's look) to yaw / pitch at once, with no interpolation from the old view */
    private static void face(LocalPlayer p, float yaw, float pitch) {
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
        p.yBodyRot = yaw;
    }

    /** the stand-in at the lens, looking where the camera looks */
    private static void place() {
        if (lens == null) {
            return;
        }
        double y = eye.y - lens.getEyeHeight();
        lens.setPos(eye.x, y, eye.z);
        lens.xo = lens.xOld = eye.x;
        lens.yo = lens.yOld = y;
        lens.zo = lens.zOld = eye.z;
        lens.setYRot(yaw);
        lens.setXRot(pitch);
        lens.yRotO = yawO;
        lens.xRotO = pitchO;
        lens.setYHeadRot(yaw);
    }

    private static void stop() {
        Minecraft mc = Minecraft.getInstance();
        if (active() && mc.player != null) {
            if (mc.getCameraEntity() == lens) {
                mc.setCameraEntity(mc.player);
            }
            backAt = net.minecraft.Util.getMillis();
            face(mc.player, bodyYaw, bodyPitch);   // back to where the body was facing
            CameraHold.release(CAMERA);
            // 토글 앉기 상태가 진입 전과 달라졌으면 원래대로 복구함
            if (mc.options.toggleCrouch().get() && mc.options.keyShift.isDown() != crouchedWas) {
                mc.options.keyShift.setDown(true);
            }
        }
        crouchedWas = false;
        pos = null;
        lens = null;
        control = false;
        stillUntil = 0;
        CameraHold.release(CAMERA);
        Cctv.clientViewing = false;
    }

    // ---------------------------------------------------------------- watching and turning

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
        if (!active()) {
            return;
        }
        if (lens == null || lens.level() != mc.level) {
            lens = new Marker(EntityType.MARKER, mc.level);
        }
        if (mc.getCameraEntity() != lens) {
            mc.setCameraEntity(lens);
        }
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON) {   // F5 does nothing on a camera
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        LocalPlayer p = mc.player;
        yawO = yaw;
        pitchO = pitch;
        if (control && still() == 0) {
            float py = p.getYRot(), cy = clampYaw(py);
            if (cy != py) {              // against the stop: the player's own look stays on it, so turning back answers at once
                p.setYRot(cy);
                p.yRotO += cy - py;
            }
            float pp = Cctv.clampPitch(wall, p.getXRot());
            if (pp != p.getXRot()) {
                p.setXRot(pp);
            }
            yaw = cy;
            pitch = pp;
            if (yaw != sentYaw || pitch != sentPitch) {
                sentYaw = yaw;
                sentPitch = pitch;
                M6SNet.sendToServer(new CctvMessages.Look(yaw, pitch));
            }
        } else {                         // someone else's hand (or static): where the server says it looks
            yaw = yawO + Mth.wrapDegrees(toYaw - yawO);
            pitch = toPitch;
        }
        place();
        boolean shift = mc.options.keyShift.isDown();
        boolean toggle = mc.options.toggleCrouch().get();
        if (toggle ? (shift != shiftWas) : (shift && !shiftWas)) {
            M6SNet.sendToServer(new DroneMessages.Action(DroneMessages.Action.BACK));
        }
        shiftWas = shift;
    }

    /** the player's yaw kept inside the camera's reach, without unwinding the turns it has made */
    private static float clampYaw(float playerYaw) {
        if (!wall) {
            return playerYaw;
        }
        float off = Mth.wrapDegrees(Cctv.clampYaw(true, base, playerYaw) - playerYaw);
        return Math.abs(off) < 1e-3f ? playerYaw : playerYaw + off;
    }

    /** a packet (the spectator camera's) may have taken the camera since the last tick: ours again before the frame */
    @SubscribeEvent
    public static void onFrame(TickEvent.RenderTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.START && active() && lens != null && mc.player != null && mc.getCameraEntity() != lens) {
            mc.setCameraEntity(lens);
        }
    }

    /** The body stands still while the view is the camera's. */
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
            // 캠 시청 중에도 진입 전 앉기 자세를 유지함
            event.getInput().shiftKeyDown = crouchedWas;
        }
    }

    /** The picture looks exactly where the camera does, whatever other camera mods did before us. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!active() || p == null || event.getCamera().getEntity() != lens) {
            return;
        }
        float partial = (float) event.getPartialTick();
        if (control && still() == 0) {
            event.setYaw(clampYaw(p.getViewYRot(partial)));
            event.setPitch(Cctv.clampPitch(wall, p.getViewXRot(partial)));
        } else {
            event.setYaw(Mth.lerp(partial, yawO, yaw));
            event.setPitch(Mth.lerp(partial, pitchO, pitch));
        }
        event.setRoll(0);
    }

    /** No shooting, swinging or using with the body. */
    @SubscribeEvent
    public static void onKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (active()) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** nor its hands (and what they hold) across the camera's picture */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (active()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            stop();
            CctvBlockEntity.clientClear();
        }
    }

    // ---------------------------------------------------------------- HUD

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if (active() && HIDDEN.contains(event.getOverlay().id())) {
            event.setCanceled(true);
        }
    }

    /** The camera's frame: corner brackets, REC, "CCTV 1/3", who has the hand on it, the controls. */
    public static void hud(ForgeGui gui, GuiGraphics g, float partialTick, int w, int h) {
        if (!active()) {
            float k = (net.minecraft.Util.getMillis() - backAt) / BACK_MS;
            if (backAt != 0 && k >= 0 && k < 1) {          // back in the body: up out of the dark
                g.fill(0, 0, w, h, (int) (200 * (1 - k) * (1 - k)) << 24);
            }
            return;
        }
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
        if (mc.level != null && (mc.level.getGameTime() / 10) % 2 == 0) {
            g.fill(m + 6, m + 6, m + 11, m + 11, 0xFFE03030);
        }
        Component name = Component.translatable("hud.m6s.cctv", index, total);
        g.drawString(font, name, m + 15, m + 5, 0xFFFFFFFF, true);
        Component hand = Component.translatable(control ? "hud.m6s.cctv.control" : "hud.m6s.cctv.watch");
        g.drawString(font, hand, m + 15 + font.width(name) + 8, m + 5, control ? 0xFF70E070 : 0xFFFFD040, true);
        Component hint = Component.translatable("hud.m6s.cctv.controls", ScanClient.KEY.getTranslatedKeyMessage(),
                PingClient.KEY.getTranslatedKeyMessage(), SiegeBindings.VIEW.getTranslatedKeyMessage(), DroneClient.KEY.getTranslatedKeyMessage());
        g.drawString(font, hint, (w - font.width(hint)) / 2, h - 15, 0xFFE0E0E0, true);
        g.fill(w / 2 - 5, h / 2, w / 2 - 2, h / 2 + 1, c);   // a thin reticle around the crosshair
        g.fill(w / 2 + 3, h / 2, w / 2 + 6, h / 2 + 1, c);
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
}
