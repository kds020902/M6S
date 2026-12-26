"""One-off: carrying (Shift + right click, 1.5 s) and reviving (right click, 3 s) the hostage are holds."""
S = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/siege/"


def patch(path, pairs):
    s = open(S + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(S + path, "w", encoding="utf-8").write(s)


patch("HostageEntity.java", [
    (""" * The hostage. Kneels tied up (CAPTIVE) until an attacker right-clicks it and carries it on the shoulders
 * (CARRIED: the carrier is slowed and can only fire pistols; sneak 1.5 s to put it down, DROPPED). Shot to 0
 * health it goes DOWNED and bleeds out in 25 s unless an attacker picks it up again; hit while downed it dies.""",
     """ * The hostage. Kneels tied up (CAPTIVE) until an attacker holds Shift + right click on it for 1.5 s and carries it
 * on the shoulders (CARRIED: the carrier is slowed and can only fire pistols; sneak 1.5 s to put it down, DROPPED).
 * Shot to 0 health it goes DOWNED and bleeds out in 25 s unless an attacker holds right click on it for 3 s (the
 * bleeding pauses meanwhile), which gets it back up (CAPTIVE); hit while downed it dies. Holding = the client
 * repeating the interaction every 4 ticks while the button is down and the crosshair on the hostage."""),
    ("""    private int bleed;
    private int sneak;
    private int killerTeam;""", """    private int bleed;
    private int sneak;
    private int killerTeam;
    /** the hold in progress: who, carry (1) or revive (2), how far, and what must not change */
    private static final int CARRY = 1, REVIVE = 2;
    private static final int CARRY_TICKS = 30, REVIVE_TICKS = 60;
    private static final Map<UUID, Long> HURT = new HashMap<>();
    private static final Map<UUID, Long> HINTED = new HashMap<>();
    private UUID actor;
    private int actMode;
    private int actTicks;
    private int actState;
    private int actSlot;
    private long actStart;
    private long lastPoke;
    private Item actItem;"""),
    ("""    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || state() == CARRIED || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        int att = readScore("#hs_att");
        if (att != 0 && teamOf(player) != att) {
            player.displayClientMessage(Component.translatable("message.m6s.hostage.attackers_only"), true);
            return InteractionResult.CONSUME;
        }
        if (!player.getPassengers().isEmpty()) {
            return InteractionResult.CONSUME;
        }
        if (state() == DOWNED) {
            setHealth(10f);
        }
        startRiding(player, true);
        setState(CARRIED);
        sneak = 0;
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1f, 0.8f);
        player.displayClientMessage(Component.translatable("message.m6s.hostage.carried"), true);
        return InteractionResult.CONSUME;
    }""", """    /** a player was hurt (SiegeEvents): their hold on the hostage stops */
    public static void actorHurt(Player p) {
        HURT.put(p.getUUID(), p.level().getGameTime());
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || state() == CARRIED || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.CONSUME;
        }
        int att = readScore("#hs_att");
        if (att != 0 && teamOf(player) != att) {
            player.displayClientMessage(Component.translatable("message.m6s.hostage.attackers_only"), true);
            return InteractionResult.CONSUME;
        }
        if (!player.getPassengers().isEmpty()) {
            return InteractionResult.CONSUME;
        }
        long now = level().getGameTime();
        int mode = state() == DOWNED ? REVIVE : player.isShiftKeyDown() ? CARRY : 0;
        if (mode == 0) {
            Long last = HINTED.get(player.getUUID());
            if (last == null || now - last >= 40 || now < last) {
                HINTED.put(player.getUUID(), now);
                player.displayClientMessage(Component.translatable("message.m6s.hostage.carry_hint"), true);
            }
            return InteractionResult.CONSUME;
        }
        if (actor != null && !actor.equals(player.getUUID()) && now - lastPoke <= 6) {
            player.displayClientMessage(Component.translatable("message.m6s.hostage.busy"), true);
            return InteractionResult.CONSUME;
        }
        if (!player.getUUID().equals(actor) || actMode != mode) {
            actor = player.getUUID();
            actMode = mode;
            actTicks = 0;
            actState = state();
            actSlot = player.getInventory().selected;
            actItem = player.getMainHandItem().getItem();
            actStart = now;
        }
        lastPoke = now;
        return InteractionResult.CONSUME;
    }

    /** The hold, each tick: still pressing, near, same item, same state, not hurt; done when it has run its time. */
    private void tickHold(ServerLevel level) {
        if (actor == null) {
            return;
        }
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(actor);
        long now = level.getGameTime();
        Long hurt = p == null ? null : HURT.get(p.getUUID());
        boolean ok = p != null && p.isAlive() && p.level() == level && now - lastPoke <= 6 && p.distanceTo(this) <= 2.5
                && state() == actState && p.getInventory().selected == actSlot && p.getMainHandItem().getItem() == actItem
                && (actMode != CARRY || p.isShiftKeyDown()) && (hurt == null || hurt < actStart);
        if (!ok) {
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
        actor = null;
        if (mode == CARRY) {
            startRiding(p, true);
            setState(CARRIED);
            sneak = 0;
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1f, 0.8f);
            p.displayClientMessage(Component.translatable("message.m6s.hostage.carried"), true);
        } else {
            setHealth(10f);
            bleed = 0;
            setState(CAPTIVE);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.4f);
            p.displayClientMessage(Component.translatable("message.m6s.hostage.revived").withStyle(ChatFormatting.GREEN), true);
        }
    }"""),
    ("""        if (level().isClientSide) {
            return;
        }
        if (state() == CARRIED) {""", """        if (level().isClientSide) {
            return;
        }
        if (level() instanceof ServerLevel sl) {
            tickHold(sl);
        }
        if (state() == CARRIED) {"""),
    ("""            if (--bleed <= 0) {
                hurt(damageSources().generic(), 1000f);
            }""", """            if (actor == null && --bleed <= 0) {   // someone reviving: the bleeding waits
                hurt(damageSources().generic(), 1000f);
            }"""),
])
s = open(S + "HostageEntity.java", encoding="utf-8").read()
imports = ["import net.minecraft.ChatFormatting;", "import net.minecraft.server.level.ServerPlayer;", "import net.minecraft.world.item.Item;",
           "import java.util.HashMap;", "import java.util.Map;", "import java.util.UUID;"]
add = [i for i in imports if i not in s]
s = s.replace("package com.portvalkyrie.m6s.siege;\n", "package com.portvalkyrie.m6s.siege;\n\n" + "\n".join(add) + "\n", 1)
open(S + "HostageEntity.java", "w", encoding="utf-8").write(s)

patch("SiegeEvents.java", [
    ("""    // concrete under bullets: Breakables.bulletPass (big calibres only, 1 unit a round, the cell they hit only)""",
     """    // concrete under bullets: Breakables.bulletPass (big calibres only, 1 unit a round, the cell they hit only)

    /** Hurt while carrying or reviving: the hold on the hostage stops. */
    @SubscribeEvent
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.getEntity() instanceof Player p && !p.level().isClientSide) {
            HostageEntity.actorHurt(p);
        }
    }"""),
])
print("hostage hold patched")
