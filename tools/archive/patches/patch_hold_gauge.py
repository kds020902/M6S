"""One-off (user): one shared progress gauge (client/HoldGauge, the rappel prompt's box) for every deploy and hold,
replacing the action-bar text bars. The server's own holds tell the player through GaugeMessage (packet 12)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"
T = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "net/M6SNet.java", [
    ("""                ChargeMessages.Detonate::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
""", """                ChargeMessages.Detonate::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(12, GaugeMessage.class, GaugeMessage::encode, GaugeMessage::decode, GaugeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
"""),
    ('VERSION = "7"', 'VERSION = "8"'),
])

patch(J + "client/ClientSetup.java", [
    ("""        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "rappel_prompt", RappelClient::hud);""",
     """        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "rappel_prompt", RappelClient::hud);
        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "hold_gauge", HoldGauge::hud);   // the same spot"""),
])

patch(J + "client/RappelClient.java", [
    ("""        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        boolean hanging = mine() != null && !(mc.player.getVehicle() instanceof RappelSeat);""", """        if (mc.player == null || mc.options.hideGui || HoldGauge.visible()) {   // a hold's gauge has the spot
            return;
        }
        boolean hanging = mine() != null && !(mc.player.getVehicle() instanceof RappelSeat);"""),
    ("""        float fill = ropeAlpha > 0.02f ? 0 : Math.min(1, (hooking + (hooking > 0 ? partial : 0)) / HOOK_HOLD);
        net.minecraft.client.gui.Font font = mc.font;
        int tw = font.width(text);
        int x = (w - tw) / 2, y = h - 84;
        int alpha = Math.max(4, (int) (a * 255));
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.fill(x - 5, y - 3, x + tw + 5, y + 11, ((int) (a * 110)) << 24);
        if (fill > 0) {                          // the hold filling the prompt
            g.fill(x - 5, y - 3, x - 5 + Math.round((tw + 10) * fill), y + 11, ((int) (a * 120)) << 24 | 0xE0B040);
        }
        g.drawString(font, text, x, y, (alpha << 24) | 0xF2E6C8, true);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }""", """        float fill = ropeAlpha > 0.02f ? 0 : Math.min(1, (hooking + (hooking > 0 ? partial : 0)) / HOOK_HOLD);
        HoldGauge.box(g, mc.font, text, w, h, a, fill, 0xE0B040);   // the hold filling the prompt
    }"""),
])

patch(J + "siege/Deploys.java", [
    ("""            progress(level, player, job);
""", ""),
    ("""    /** Progress bar on the action bar and the work sounds. */
    private static void progress(ServerLevel level, ServerPlayer player, Job job) {
        Kind kind = job.plan.kind;
        if (job.ticks % 2 == 0) {
            int n = Math.round(10f * job.ticks / kind.duration);
            String bar = "■".repeat(n) + "□".repeat(10 - n);
            player.displayClientMessage(Component.translatable(prefix(kind) + "deploying")
                    .append(Component.literal(" " + bar).withStyle(ChatFormatting.YELLOW)), true);
        }
    }

""", """    // the progress is the player's own gauge (client/HoldGauge, from the deploy's message)

"""),
])

patch(J + "siege/HostageEntity.java", [
    ("""        if (!player.getUUID().equals(actor) || actMode != mode) {
            actor = player.getUUID();
            actMode = mode;
            actTicks = 0;
            actState = state();
            actSlot = player.getInventory().selected;
            actItem = player.getMainHandItem().getItem();
            actStart = now;
        }""", """        if (!player.getUUID().equals(actor) || actMode != mode) {
            actor = player.getUUID();
            actMode = mode;
            actTicks = 0;
            actState = state();
            actSlot = player.getInventory().selected;
            actItem = player.getMainHandItem().getItem();
            actStart = now;
            if (player instanceof ServerPlayer sp) {   // the shared gauge
                com.portvalkyrie.m6s.net.GaugeMessage.start(sp, mode == CARRY ? "hostage_carry" : "hostage_revive",
                        mode == CARRY ? CARRY_TICKS : REVIVE_TICKS);
            }
        }"""),
    ("""        if (!ok) {
            if (p != null && actTicks > 0) {
                p.displayClientMessage(Component.translatable(actMode == CARRY ? "message.m6s.hostage.carry_cancelled"
                        : "message.m6s.hostage.revive_cancelled").withStyle(ChatFormatting.GRAY), true);
            }
            actor = null;
            return;
        }
        int need = actMode == CARRY ? CARRY_TICKS : REVIVE_TICKS;
        actTicks++;
        if (actTicks % 2 == 0) {
            int n = Math.round(10f * actTicks / need);
            p.displayClientMessage(Component.translatable(actMode == CARRY ? "message.m6s.hostage.carrying" : "message.m6s.hostage.reviving")
                    .append(Component.literal(" " + "■".repeat(n) + "□".repeat(10 - n)).withStyle(ChatFormatting.YELLOW)), true);
        }
        if (actTicks < need) {
            return;
        }
        int mode = actMode;
        actor = null;""", """        if (!ok) {
            if (p != null) {
                com.portvalkyrie.m6s.net.GaugeMessage.stop(p, true);
                if (actTicks > 0) {
                    p.displayClientMessage(Component.translatable(actMode == CARRY ? "message.m6s.hostage.carry_cancelled"
                            : "message.m6s.hostage.revive_cancelled").withStyle(ChatFormatting.GRAY), true);
                }
            }
            actor = null;
            return;
        }
        int need = actMode == CARRY ? CARRY_TICKS : REVIVE_TICKS;
        actTicks++;
        if (actTicks < need) {
            return;
        }
        int mode = actMode;
        actor = null;
        com.portvalkyrie.m6s.net.GaugeMessage.stop(p, false);"""),
])

patch(J + "siege/ShieldPickup.java", [
    ("""        JOBS.put(player.getUUID(), new Job(lower, now, now));
        level.playSound(null, lower, SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 0.8f, 0.8f);""",
     """        JOBS.put(player.getUUID(), new Job(lower, now, now));
        com.portvalkyrie.m6s.net.GaugeMessage.start(player, "shield_pick", TICKS);   // the shared gauge
        level.playSound(null, lower, SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 0.8f, 0.8f);"""),
    ("""    private static void stop(ServerPlayer player, boolean cancelled) {
        JOBS.remove(player.getUUID());
        pose(player, false);""", """    private static void stop(ServerPlayer player, boolean cancelled) {
        JOBS.remove(player.getUUID());
        pose(player, false);
        com.portvalkyrie.m6s.net.GaugeMessage.stop(player, cancelled);"""),
    ("""        long done = now - j.start;
        if (done % 2 == 0) {
            int n = (int) Math.min(10, Math.round(10.0 * done / TICKS));
            player.displayClientMessage(Component.translatable("message.m6s.shield.picking")
                    .append(Component.literal(" " + "■".repeat(n) + "□".repeat(10 - n)).withStyle(ChatFormatting.YELLOW)), true);
        }
""", """        long done = now - j.start;
"""),
])

patch(J + "siege/ProximityMineEntity.java", [
    ("""        level.addFreshEntity(e);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.PLAYERS, 1f, 1.6f);
    }""", """        level.addFreshEntity(e);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.PLAYERS, 1f, 1.6f);
        if (owner instanceof net.minecraft.server.level.ServerPlayer sp) {   // its arming on the shared gauge
            com.portvalkyrie.m6s.net.GaugeMessage.start(sp, "proximity_mine", e.armed);
        }
    }"""),
])

patch(T, [
    ("""    "message.m6s.reinforce.hatch_only": ("Only hatches can be reinforced", "일반 바닥은 강화할 수 없어요 · 해치만 돼요"),""",
     """    "message.m6s.reinforce.hatch_only": ("Only hatches can be reinforced", "일반 바닥은 강화할 수 없어요 · 해치만 돼요"),
    # the shared progress gauge (client/HoldGauge): every deploy and hold
    "hud.m6s.gauge.barricade": ("Barricade going up", "바리케이드 설치"),
    "hud.m6s.gauge.reinforce": ("Reinforcing", "보강 중"),
    "hud.m6s.gauge.reinforce_hatch": ("Reinforcing the hatch", "해치 보강 중"),
    "hud.m6s.gauge.breach_charge": ("Placing the breach charge", "돌파 폭약 설치"),
    "hud.m6s.gauge.hard_breach": ("Placing the hard breach", "하드 브리처 설치"),
    "hud.m6s.gauge.cluster_charge": ("Placing the remote charge", "원격 폭약 설치"),
    "hud.m6s.gauge.shield_kit": ("Setting up the shield", "방패 설치"),
    "hud.m6s.gauge.shield_pick": ("Picking up the shield", "방패 회수"),
    "hud.m6s.gauge.proximity_mine": ("Proximity mine arming", "근접 지뢰 작동 준비"),
    "hud.m6s.gauge.hostage_carry": ("Picking up the hostage", "인질 업는 중"),
    "hud.m6s.gauge.hostage_revive": ("Reviving the hostage", "인질 치료 중"),"""),
])
print("hold gauge patched")
