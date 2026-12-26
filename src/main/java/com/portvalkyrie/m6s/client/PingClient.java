package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Pings;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.PingMessages;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The ping key (Z by default since 2026-11-18, the middle button being the unique gadget's; read as held) and
 * the markers the team gets: a diamond and its distance over the entity or on the spot, seen through walls, red on
 * an enemy, yellow otherwise, fading out over the last second. A short sound with each one. An enemy's gadget is red
 * with its item's picture over the diamond: the picture is drawn on the HUD at the spot the marker is on the screen
 * (worked out from the frame's own matrices as the markers are drawn), since an item's icon is a HUD thing.
 * A marker with no time on it (an objective an attackers' drone scanned) stays until the server says the round is
 * over ({@link #clearKept}). Also the warning to someone a drone or a camera has just scanned ({@link #spotted}).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class PingClient {
    public static final KeyMapping KEY = new KeyMapping("key.m6s.ping", SiegeKeyContext.SIEGE, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_Z, "key.categories.m6s");     // Z (2026-11-18: the middle button is the unique gadget's, SiegeBindings.GADGET)
    private static final int RED = 0xFF4040, YELLOW = 0xFFD040, BLUE = 0x40B0FF;
    private static boolean was;
    /** game time the "you have been scanned" warning is up until */
    private static long spottedUntil;

    private static final class Mark {
        final int entity, kind;
        final long until;
        /** kept until the round ends, whatever the clock says */
        final boolean kept;
        final ItemStack icon;
        Vec3 at;
        /** where it is on the screen this frame (0..1 across and down), for its picture; shown: in front of the camera */
        float sx, sy;
        boolean shown;

        Mark(int entity, Vec3 at, long until, boolean kept, int kind, ItemStack icon) {
            this.entity = entity;
            this.at = at;
            this.until = until;
            this.kept = kept;
            this.kind = kind;
            this.icon = icon;
        }
    }

    private static final List<Mark> MARKS = new ArrayList<>();

    private PingClient() {
    }

    public static void mark(PingMessages.Mark m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        boolean kept = m.ticks() <= 0;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), m.kind() == Pings.SPOT ? 1.3f : 1.7f, 0.7f));
        if (!kept && m.id() >= 0 && MARKS.stream().anyMatch(k -> k.kept && k.entity == m.id())) {
            return;                      // already marked for the whole round: a 3 s mark doesn't take that away
        }
        MARKS.removeIf(k -> m.id() >= 0 ? k.entity == m.id() : kept && k.kept && k.entity < 0 && k.at.distanceToSqr(m.at()) < 1);
        MARKS.add(new Mark(m.id(), m.at(), kept ? Long.MAX_VALUE : mc.level.getGameTime() + m.ticks(), kept, m.kind(), m.icon()));
    }

    /** the round is over: the markers kept for it go */
    public static void clearKept() {
        MARKS.removeIf(k -> k.kept);
    }

    /** a drone or a camera of the other side has just scanned this player */
    public static void spotted(int ticks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            spottedUntil = mc.level.getGameTime() + ticks;
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null) {
            return;
        }
        boolean down = KEY.isDown() && mc.screen == null && com.portvalkyrie.m6s.match.SiegeMode.on(mc.player);   // Siege's ping: in the mode only
        if (down && !was) {
            M6SNet.sendToServer(new PingMessages.Ask());
        }
        was = down;
    }

    /** the ping sharing pick block's button: outside creative the press is the ping's alone */
    @SubscribeEvent
    public static void onKey(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.isPickBlock() && mc.player != null && !mc.player.getAbilities().instabuild && KEY.same(mc.options.keyPickItem)
                && com.portvalkyrie.m6s.match.SiegeMode.on(mc.player)) {     // outside the mode pick block is vanilla's again
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            MARKS.clear();
            spottedUntil = 0;
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || MARKS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        Vec3 cam = event.getCamera().getPosition();
        PoseStack ps = event.getPoseStack();
        Matrix4f toScreen = new Matrix4f(event.getProjectionMatrix()).mul(ps.last().pose());
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (Iterator<Mark> it = MARKS.iterator(); it.hasNext(); ) {
            Mark m = it.next();
            if (m.until < now) {
                it.remove();
                continue;
            }
            Entity e = m.entity < 0 ? null : mc.level.getEntity(m.entity);
            if (e != null) {                  // follows them while this client knows where they are
                m.at = e.getPosition(event.getPartialTick()).add(0, e.getBbHeight(), 0);
            }
            Vec3 at = m.at.add(0, m.entity < 0 ? 0.3 : 0.5, 0);
            double dist = at.distanceTo(cam);
            float s = (float) Math.max(0.02, 0.0032 * dist);
            float left = m.kept ? 1 : (m.until - now + event.getPartialTick()) / 20f;
            int alpha = (int) (255 * Math.min(1, left)) << 24 | 0xFFFFFF;
            int color = (m.kind == Pings.SPOT ? YELLOW : m.kind == Pings.ALLY_GADGET ? BLUE : RED) | 0xFF000000;
            Vector4f clip = toScreen.transform(new Vector4f((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z), 1));
            m.shown = clip.w() > 0.05f;
            if (m.shown) {
                m.sx = clip.x() / clip.w() * 0.5f + 0.5f;
                m.sy = 0.5f - clip.y() / clip.w() * 0.5f;
            }
            ps.pushPose();
            ps.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
            ps.mulPose(event.getCamera().rotation());
            ps.scale(-s, -s, s);
            text(mc, ps, buffers, "◆", -10, color & alpha);
            text(mc, ps, buffers, Math.round(dist) + "m", 2, 0xFFFFFFFF & alpha);
            ps.popPose();
        }
        buffers.endBatch();
    }

    private static void text(Minecraft mc, PoseStack ps, MultiBufferSource buffers, String s, float y, int color) {
        mc.font.drawInBatch(s, -mc.font.width(s) / 2f, y, color, true, ps.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH,
                0, LightTexture.FULL_BRIGHT);
    }

    /** The gadgets' pictures over their markers, and the scanned warning under the round's panel. */
    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.options.hideGui) {
            return;
        }
        long now = mc.level.getGameTime();
        for (Mark m : MARKS) {
            boolean isGadget = m.kind == Pings.GADGET || m.kind == Pings.ALLY_GADGET;
            if (!isGadget || m.icon.isEmpty() || !m.shown || m.until < now) {
                continue;
            }
            boolean ally = m.kind == Pings.ALLY_GADGET;
            int accent = ally ? 0xFF40B0FF : 0xFFFF4040;
            int labelColor = ally ? 0xFF70D0FF : 0xFFFF7070;
            int cx = Math.round(m.sx * w);
            int x = cx - 8, y = Math.round(m.sy * h) - 30;
            if (x > -16 && y > -16 && x < w && y < h) {
                g.fill(x - 1, y - 1, x + 17, y + 17, 0x70000000);
                g.fill(x - 1, y + 17, x + 17, y + 18, accent);
                g.renderItem(m.icon, x, y);
                // 시즈 Ping 2.0: 가젯 아이콘 위에 가젯 이름 표시
                Component name = m.icon.getHoverName();
                int nw = mc.font.width(name);
                int nx = cx - nw / 2;
                int ny = y - 13;
                g.fill(nx - 3, ny - 2, nx + nw + 3, ny + 10, 0x88000000);
                g.drawString(mc.font, name, nx, ny, labelColor, true);
            }
        }
        if (now < spottedUntil) {
            Component text = Component.translatable("hud.m6s.spotted");
            int tw = mc.font.width(text), y = 46;
            boolean bright = (now / 5) % 2 == 0;
            g.fill(w / 2 - tw / 2 - 6, y - 3, w / 2 + tw / 2 + 6, y + 11, 0xA0000000);
            g.drawString(mc.font, text, (w - tw) / 2, y, bright ? 0xFFFF4040 : 0xFFD03030, true);
        }
    }
}
