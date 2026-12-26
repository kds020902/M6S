package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Operators;
import com.portvalkyrie.m6s.match.SiegeMode;
import com.portvalkyrie.m6s.net.GadgetKeyMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * The Siege-only gadget, drone and weapon keys on the server (2026-11-18; the client's side is client/GadgetKeyClient).
 * The server decides everything; every request is checked again here: the Siege mode (match/SiegeMode), the player
 * free (alive, not downed, not on a drone or a camera, no screen of a container open, no other hold of theirs going),
 * the real stack in the real slot.
 * <ul>
 *   <li>Which item is this player's unique gadget and which their secondary for the round: the datapack's own choice,
 *   the scores hs_ab / hs_sg (and the side tag), mirrored from pv/gen_map.py's HS_ABILITY / HS_SUB ({@link #unique},
 *   {@link #secondary}). Never "the first gadget found".</li>
 *   <li>Searched in the player's own inventory only: the selected slot, the hotbar, the main inventory, the offhand.</li>
 *   <li>Put in the hand by {@link HandSwap} (one swap of two slots, back after), then used through the item's own
 *   path, which the client starts as the use key would (State): a held gadget (charges, shield, trap, jammer, pack,
 *   station, mirror) the hold with its gauge, animation and cancel on letting go (HOLD); a throwable cooked while the
 *   key is held and thrown on letting go, used up by lrtactical at the throw (HOLD); the mine, superbwarfare's C4 and
 *   its detonator, a charge's detonator press one use (CLICK); Ash's launcher and the hammer drawn (DRAW), fired or
 *   swung with the attack key as ever. Finka's surge is AdrenalSurge.press, nothing swapped.</li>
 *   <li>설치된 폭약과 독가스는 키를 누르는 즉시 작동</li>
 *   <li>No item, none left: a refusal, nothing used, nothing made. The gadget's own checks refuse a bad surface.</li>
 *   <li>The swap is restored when the use ends, the key comes up before it starts, the player switches slot, drops or
 *   moves the gadget, dies, leaves, changes dimension, leaves the mode, or the round starts / ends; a weapon key puts a
 *   drawn gadget away first.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GadgetKeys {
    /** the keys (GadgetKeyMessages.Key) */
    public static final int UNIQUE = 0, SECONDARY = 1, DRONE = 2, PRIMARY = 3, SIDEARM = 4;
    /** added to a gadget key's number in an "up": the client has sent a CLICK's one use (the hand may go back after it) */
    public static final int DONE = 16;
    public static final int CANCEL_DRAW = 32;

    static boolean hammerDrawn(ServerPlayer p) {
        HandSwap<ItemStack> a = ACTIVE.get(p.getUUID());
        return a != null && a.key == UNIQUE && a.gadget.getItem() instanceof SledgeItem;
    }
    /** what the client does with the item put in the hand (GadgetKeyMessages.State); THROWN: the drone left the hand */
    public static final int NONE = -1, HOLD = 0, CLICK = 1, DRAW = 2, THROWN = 3;

    private static final int[] SLOTS = new int[37];
    private static final ResourceLocation THROWABLE = new ResourceLocation("lrtactical", "throwable");
    private static final ResourceLocation C4_BOMB = new ResourceLocation("superbwarfare", "c4_bomb");
    private static final ResourceLocation DETONATOR = new ResourceLocation("superbwarfare", "detonator");

    static {
        for (int i = 0; i < 36; i++) {
            SLOTS[i] = i;
        }
        SLOTS[36] = Inventory.SLOT_OFFHAND;
    }

    /** each player's swap on record */
    private static final Map<UUID, HandSwap<ItemStack>> ACTIVE = new HashMap<>();
    private static final Map<UUID, ResourceKey<Level>> DIM = new HashMap<>();

    private static final BiPredicate<ItemStack, ItemStack> SAME = ItemStack::isSameItemSameTags;

    private static final int GAS_ABILITY = 8;

    private GadgetKeys() {
    }

    // ---------------------------------------------------------------- the datapack's choice (pv/gen_map.py HS_ABILITY, HS_SUB)

    static int score(ServerPlayer p, String objective) {
        Scoreboard sb = p.getScoreboard();
        Objective o = sb.getObjective(objective);
        String name = p.getScoreboardName();
        return o != null && sb.hasPlayerScore(name, o) ? sb.getOrCreatePlayerScore(name, o).getScore() : 0;
    }

    /** `id` is an attackers' choice (true), a defenders' (false); the player's side tag must agree when they have one */
    private static boolean side(ServerPlayer p, boolean attackers) {
        boolean att = p.getTags().contains("hs_att"), def = p.getTags().contains("hs_def");
        return !att && !def || (attackers ? att : def);
    }

    private static Predicate<ItemStack> item(net.minecraft.world.item.Item i) {
        return s -> s.is(i);
    }

    private static boolean is(ItemStack s, ResourceLocation id) {
        return !s.isEmpty() && id.equals(BuiltInRegistries.ITEM.getKey(s.getItem()));
    }

    /** an lrtactical throwable of `id` (the kit's ones are marked hs_sub when `sub`) */
    private static Predicate<ItemStack> throwable(String id, boolean sub) {
        return s -> {
            CompoundTag t = s.getTag();
            return is(s, THROWABLE) && t != null && id.equals(t.getString("ThrowableId")) && (!sub || t.getBoolean("hs_sub"));
        };
    }

    private static Predicate<ItemStack> kitMarked(ResourceLocation id) {
        return s -> is(s, id) && s.getTag() != null && s.getTag().getBoolean("hs_sub");
    }

    /** HS_ABILITY: hs_ab -> the item it gives (1..5/14 공격, 6..13/15 수비), or null */
    static Predicate<ItemStack> unique(ServerPlayer p) {
        int ab = score(p, "hs_ab");
        if (ab == Operators.STRIKER || ab == Operators.SENTRY) {
            return side(p, ab == Operators.STRIKER) ? secondaryFor(p, score(p, "hs_sg2")) : null;
        }
        if (ab == 21 || ab == 24) {        // 감전 드론(공격), 배터리(수비)
            return side(p, ab == 21) ? s -> s.getItem() instanceof FieldKit k && k.id == ab : null;
        }
        if (ab < 1 || ab > 13 || !side(p, ab <= 5)) {
            return null;
        }
        return switch (ab) {
            case 1 -> item(Siege.HARD_BREACH.get());
            case 2 -> item(Siege.CLUSTER_CHARGE.get());
            case 3 -> item(Siege.SLEDGEHAMMER.get());
            case 4 -> item(Siege.ADRENAL_SURGE.get());
            case 5 -> AshRounds::marked;
            case 6 -> item(Siege.PROXIMITY_MINE.get());
            case 7 -> item(Siege.SHIELD_KIT.get());
            case 8 -> item(Siege.GAS_GRENADE_ITEM.get());
            case 9 -> item(Siege.TRAP.get());
            case 10 -> item(Siege.JAMMER_ITEM.get());
            case 11 -> item(Siege.ARMOR_PACK_ITEM.get());
            case 12 -> item(Siege.KONA_ITEM.get());
            default -> item(Siege.BLACK_MIRROR_ITEM.get());
        };
    }

    /** hs_sg가 주는 보조 장비 (공격 1~3, 6, 8 / 수비 4, 5, 7, 9. match/Operators.SUBS), 없으면 null */
    static Predicate<ItemStack> secondary(ServerPlayer p) {
        return secondaryFor(p, score(p, "hs_sg"));
    }

    private static Predicate<ItemStack> secondaryFor(ServerPlayer p, int sg) {
        if (sg < 1 || sg > 9 || !side(p, sg <= 3 || sg == 6 || sg == 8)) {
            return null;
        }
        return switch (sg) {
            case 1 -> throwable("lrtactical:m67", true);
            case 2 -> throwable("lrtactical:flash_grenade", true);
            case 3 -> throwable("lrtactical:smoke_grenade", true);
            case 4 -> throwable("lrtactical:rgn", true);
            case 6 -> item(Siege.BREACH_CHARGE.get());
            case 7 -> item(Siege.SHIELD_KIT.get());
            case 8 -> item(Siege.TRAP.get());
            case 9 -> item(Siege.BARBED_WIRE_ITEM.get());
            default -> kitMarked(C4_BOMB);
        };
    }

    // ---------------------------------------------------------------- the inventory

    private static HandSwap.Slots<ItemStack> slots(ServerPlayer p) {
        Inventory inv = p.getInventory();
        return new HandSwap.Slots<>() {
            @Override
            public ItemStack get(int slot) {
                return inv.getItem(slot);
            }

            @Override
            public void set(int slot, ItemStack stack) {
                inv.setItem(slot, stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack);
            }

            @Override
            public boolean empty(ItemStack stack) {
                return stack == null || stack.isEmpty();
            }

            @Override
            public int[] slots() {
                return SLOTS;
            }
        };
    }

    /** the slot of the first stack matching `want`: the selected slot, the hotbar, the main inventory, the offhand; -1 none */
    private static int find(ServerPlayer p, Predicate<ItemStack> want) {
        Inventory inv = p.getInventory();
        if (!inv.getItem(inv.selected).isEmpty() && want.test(inv.getItem(inv.selected))) {
            return inv.selected;
        }
        for (int s : SLOTS) {
            ItemStack st = inv.getItem(s);
            if (!st.isEmpty() && want.test(st)) {
                return s;
            }
        }
        return -1;
    }

    private static void sync(ServerPlayer p) {
        p.inventoryMenu.broadcastChanges();
    }

    private static int itemId(ItemStack s) {
        return BuiltInRegistries.ITEM.getId(s.getItem());
    }

    private static void tell(ServerPlayer p, String key) {
        GadgetItem.tell(p.serverLevel(), p, "message.m6s.keys." + key, true);
    }

    // ---------------------------------------------------------------- the keys

    /** GadgetKeyMessages.Key */
    public static void key(ServerPlayer p, int key, boolean down) {
        if (!down) {
            // a hold: the key up (the tick restores it unless the use is under way, which ends by its own rules); a click:
            // only the client's word that its use went out (DONE: sent after the use, so it reaches us after it)
            HandSwap<ItemStack> a = ACTIVE.get(p.getUUID());
            if ((key == UNIQUE || key == CANCEL_DRAW) && a != null && hammerDrawn(p) && !a.released()) {
                a.release();
                if (key == UNIQUE && SiegeMode.on(p) && free(p) && !busy(p) && p.level().dimension() == DIM.get(p.getUUID())
                        && p.getInventory().selected == a.home && p.getMainHandItem() == a.gadget) {
                    Sledge.strikeStart(p, -1);
                }
                if (!Sledge.swinging(p)) abort(p);
                return;
            }
            boolean done = key >= DONE;
            if (a != null && a.key == key % DONE && (a.mode == HandSwap.Mode.HOLD && !done || a.mode == HandSwap.Mode.CLICK && done)) {
                a.release();
            }
            return;
        }
        if (!SiegeMode.on(p)) {          // every request: the server's own answer (match/SiegeMode)
            GadgetItem.tell(p.serverLevel(), p, "message.m6s.siege_only", true);
            return;
        }
        if (!free(p)) {
            return;                      // downed, dead, a screen open, the view on a drone or a camera: nothing
        }
        if (key != PRIMARY && key != SIDEARM && SiegeMode.planning(p)) {    // the planning phase: the weapon keys only (match/Planning)
            GadgetItem.tell(p.serverLevel(), p, "message.m6s.planning", true);
            return;
        }
        int ab = score(p, "hs_ab");
        if (key == UNIQUE && FieldKit.shieldOp(ab)) {      // 방패 오퍼. 드론·배터리(21, 24)는 아래 gadget()에서 들었다가 씀
            HandSwap<ItemStack> drawn = ACTIVE.get(p.getUUID());
            if (drawn != null && drawn.mode == HandSwap.Mode.DRAW && !busy(p)) {
                end(p, drawn, drawn.abort(false));         // 꺼내 둔 보조 가젯은 넣음
                if (p.getOffhandItem().getItem() instanceof FieldKit k && k.id == ab) {
                    return;                                // 방패 자세로 돌아오기만, 다시 누르면 발동
                }
            }
            if (side(p, true) && !busy(p) && !reloading(p) && !ACTIVE.containsKey(p.getUUID())) {
                FieldKit.select(p, ab);
            }
            return;
        }
        switch (key) {
            case UNIQUE, SECONDARY -> gadget(p, key);
            case DRONE -> drone(p);
            case PRIMARY, SIDEARM -> weapon(p, key == PRIMARY);
            default -> {
            }
        }
    }

    /** up and able to work a key: not dead, downed or spectating, no screen open, the view not on a drone or a camera */
    private static boolean free(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && !Rappel.isBleeding(p) && p.containerMenu == p.inventoryMenu
                && !com.portvalkyrie.m6s.drone.Drones.isDroning(p);
    }

    /** something else of the player's is going: a hold, a swing, an interact-key job, a seat */
    private static boolean busy(ServerPlayer p) {
        return p.isPassenger() || p.isUsingItem() || Sledge.swinging(p) || Deploys.busy(p) || ShieldPickup.busy(p) || Trap.busy(p)
                || Jammer.busy(p) || ArmorPlates.busy(p) || Kona.busy(p) || BlackMirror.busy(p) || Interact.held(p);
    }

    private static boolean reloading(ServerPlayer p) {
        try {
            return IGun.getIGunOrNull(p.getMainHandItem()) != null
                    && IGunOperator.fromLivingEntity(p).getSynReloadState().getStateType().isReloading();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static void gadget(ServerPlayer p, int key) {
        HandSwap<ItemStack> a = ACTIVE.get(p.getUUID());
        if (a != null && hammerDrawn(p) && (a.released() || key == UNIQUE)) return;
        // 1회차에 든(DRAW) 가젯을 같은 키로 다시 누르면 즉시 작동(HOLD/CLICK)
        if (a != null && a.mode == HandSwap.Mode.DRAW && a.key == key
                && !hammerDrawn(p) && !AshRounds.marked(a.gadget) && !busy(p) && !reloading(p)
                && p.getInventory().selected == a.home && p.getMainHandItem() == a.gadget) {
            HandSwap.Mode act = mode(p, a.gadget);
            HandSwap<ItemStack> next = a.activate(act);
            ACTIVE.put(p.getUUID(), next);
            DIM.put(p.getUUID(), p.level().dimension());
            M6SNet.sendTo(p, new GadgetKeyMessages.State(key, act == HandSwap.Mode.HOLD ? HOLD : CLICK, itemId(a.gadget)));
            return;
        }
        switch (HandSwap.press(a, key)) {
            case IGNORE -> {
                return;                  // a hold or a click of theirs is under way: a second press is nothing (no repeat)
            }
            case PUT_AWAY -> {
                end(p, a, a.abort(p.isUsingItem()));
                return;
            }
            case SWITCH -> end(p, a, a.abort(p.isUsingItem()));
            default -> {
            }
        }
        if (Interact.carried(p) != null) {
            GadgetItem.tell(p.serverLevel(), p, "message.m6s.hostage.pistol_only", true);
            return;
        }
        if (busy(p)) {
            tell(p, "busy");
            return;
        }
        if (reloading(p)) {              // the gun's reload is never cut off by a gadget (its rounds stay as TACZ has them)
            tell(p, "reloading");
            return;
        }
        Predicate<ItemStack> want = key == UNIQUE ? unique(p) : secondary(p);
        if (want == null) {
            tell(p, key == UNIQUE ? "no_unique" : "no_secondary");
            return;
        }
        int from = find(p, want);
        if (from < 0 && (key == SECONDARY && score(p, "hs_sg") == 5
                || key == UNIQUE && score(p, "hs_ab") == Operators.SENTRY && score(p, "hs_sg2") == 5)) {
            from = find(p, kitMarked(DETONATOR));   // 던진 C4 기폭기
        }
        if (key == UNIQUE && score(p, "hs_ab") == GAS_ABILITY && !GasCanisterEntity.waiting(p.serverLevel(), p.getUUID()).isEmpty()) {
            GasCanisterEntity.detonate(p);
            return;
        }
        if (from < 0) {
            tell(p, key == UNIQUE ? "empty_unique" : "empty_secondary");
            return;
        }
        ItemStack stack = p.getInventory().getItem(from);
        if (stack.is(Siege.ADRENAL_SURGE.get())) {
            AdrenalSurge.press(p);       // Finka: the ability's own entry point (its uses and its wait), nothing in the hand
            M6SNet.sendTo(p, new GadgetKeyMessages.State(key, NONE, 0));
            return;
        }
        HandSwap.Mode actual = mode(p, stack);
        // 이미 부착/투척된 기폭기와 애쉬·슬레지는 기존대로, 나머지는 1회차에 손에 듦(DRAW)
        HandSwap.Mode mode = detonating(p, stack) || actual == HandSwap.Mode.DRAW ? actual : HandSwap.Mode.DRAW;
        Inventory inv = p.getInventory();
        HandSwap<ItemStack> h = HandSwap.begin(slots(p), inv.selected, from, mode, key, inv.getItem(inv.selected).copy());
        sync(p);                         // the slots first, then the word to use them: the client sees the gadget in its hand
        ACTIVE.put(p.getUUID(), h);
        DIM.put(p.getUUID(), p.level().dimension());
        M6SNet.sendTo(p, new GadgetKeyMessages.State(key, mode == HandSwap.Mode.HOLD ? HOLD : mode == HandSwap.Mode.CLICK ? CLICK : DRAW,
                itemId(stack)));
    }

    /** 이미 설치·투척돼 즉시 기폭해야 하는 상태인지 확인 */
    private static boolean detonating(ServerPlayer p, ItemStack stack) {
        if (is(stack, DETONATOR)) {
            return true;
        }
        if (stack.getItem() instanceof GadgetItem g && g.detonated()) {
            return !ChargeEntity.waiting(p.serverLevel(), p.getUUID(), g.chargeKind()).isEmpty();
        }
        return false;
    }

    /** how the item now going into the hand is used by the key */
    private static HandSwap.Mode mode(ServerPlayer p, ItemStack stack) {
        if (stack.getItem() instanceof GadgetItem g) {
            if (g.detonated()) {
                int waiting = ChargeEntity.waiting(p.serverLevel(), p.getUUID(), g.chargeKind()).size();
                if (waiting > 0) {
                    return HandSwap.Mode.CLICK;        // the detonator's press (ChargeClient), one charge
                }
            }
            return g.isHeld() ? HandSwap.Mode.HOLD : HandSwap.Mode.CLICK;   // the mine goes down on one press
        }
        if (stack.getItem() instanceof SledgeItem || AshRounds.marked(stack)) {
            return HandSwap.Mode.DRAW;
        }
        if (stack.getItem() instanceof FieldKit) {
            return HandSwap.Mode.CLICK;    // 감전 드론·배터리는 한 번 눌러 설치
        }
        if (is(stack, C4_BOMB) || is(stack, DETONATOR) || stack.is(Siege.GAS_GRENADE_ITEM.get())) {
            return HandSwap.Mode.CLICK;
        }
        return HandSwap.Mode.HOLD;       // lrtactical's throwables: cooked while held, thrown on letting go
    }

    private static void drone(ServerPlayer p) {
        HandSwap<ItemStack> a = ACTIVE.get(p.getUUID());
        if (a != null && a.mode != HandSwap.Mode.DRAW) {
            return;
        }
        if (a != null) {
            end(p, a, a.abort(false));
        }
        if (Interact.carried(p) != null) {
            GadgetItem.tell(p.serverLevel(), p, "message.m6s.hostage.pistol_only", true);
            return;
        }
        if (busy(p)) {
            tell(p, "busy");
            return;
        }
        int from = find(p, item(Siege.DRONE_ITEM.get()));
        if (from < 0) {
            tell(p, "no_drone");
            return;
        }
        if (com.portvalkyrie.m6s.drone.Drones.throwFrom(p, p.getInventory().getItem(from))) {
            sync(p);
            M6SNet.sendTo(p, new GadgetKeyMessages.State(DRONE, THROWN, 0));
        }
    }

    // ---------------------------------------------------------------- 1 / 2: the weapons the kit gave

    private static boolean gun(ItemStack s) {
        return !s.isEmpty() && IGun.getIGunOrNull(s) != null && !AshRounds.marked(s);
    }

    /** a pistol (TACZ's own type of the gun); unknown counts as not */
    static boolean swappingPistol(ServerPlayer p) {
        var swap = ACTIVE.get(p.getUUID());
        return swap != null && swap.home == p.getInventory().selected && pistol(swap.weapon);
    }

    static boolean pistol(ItemStack s) {
        IGun g = IGun.getIGunOrNull(s);
        return g != null && TimelessAPI.getCommonGunIndex(g.getGunId(s)).map(i -> "pistol".equals(i.getType())).orElse(false);
    }

    /**
     * The primary (kit: hotbar slot 0, a gun that is not a pistol) or the sidearm (slot 1, a pistol): the one in its kit
     * slot if it is that, else the first such gun anywhere in the inventory, else whatever gun sits in the kit slot.
     */
    static int weaponSlot(ServerPlayer p, boolean primary) {
        Inventory inv = p.getInventory();
        int kit = primary ? 0 : 1;
        Predicate<ItemStack> kind = s -> gun(s) && pistol(s) != primary;
        if (kind.test(inv.getItem(kit))) {
            return kit;
        }
        for (int s : SLOTS) {
            if (kind.test(inv.getItem(s))) {
                return s;
            }
        }
        return gun(inv.getItem(kit)) ? kit : -1;
    }

    private static void weapon(ServerPlayer p, boolean primary) {
        HandSwap<ItemStack> a = ACTIVE.get(p.getUUID());
        if (a != null) {                 // a drawn gadget put away (a hold under way: cancelled by its own rules), first
            end(p, a, a.abort(p.isUsingItem()));
        }
        int s = weaponSlot(p, primary);
        if (s < 0) {
            tell(p, primary ? "no_primary" : "no_sidearm");
            return;
        }
        Inventory inv = p.getInventory();
        if (!Inventory.isHotbarSlot(s)) {   // carried outside the hotbar: into its kit slot (one swap of two slots)
            int kit = primary ? 0 : 1;
            ItemStack there = inv.getItem(kit);
            inv.setItem(kit, inv.getItem(s));
            inv.setItem(s, there);
            s = kit;
            sync(p);
        }
        if (inv.selected != s) {
            if (p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND) {
                p.releaseUsingItem();
            }
            inv.selected = s;
            p.connection.send(new ClientboundSetCarriedItemPacket(s));
        }
    }

    // ---------------------------------------------------------------- keeping it straight

    /** a step of a swap: the use cancelled by the item's own rules if asked, the slots back, the client told */
    private static void end(ServerPlayer p, HandSwap<ItemStack> a, HandSwap.Step step) {
        if (step == HandSwap.Step.NONE && a.phase() != HandSwap.Phase.DONE) {
            return;
        }
        if (step == HandSwap.Step.CANCEL_AND_RESTORE && p.isUsingItem()) {
            p.releaseUsingItem();        // the gadget's releaseUsing: its cancel, its message, nothing placed
        }
        if (ACTIVE.get(p.getUUID()) == a) {
            ACTIVE.remove(p.getUUID());
            DIM.remove(p.getUUID());
        }
        if (a.restore(slots(p), SAME)) {
            sync(p);
        }
        M6SNet.sendTo(p, new GadgetKeyMessages.State(a.key, NONE, 0));
    }

    /** from outside: whatever this player has swapped goes back now (the mode left, a round, the server stopping) */
    public static void abort(ServerPlayer p) {

        HandSwap<ItemStack> a = ACTIVE.get(p.getUUID());
        if (a != null) {
            end(p, a, a.abort(p.isUsingItem()));
        }
    }

    public static void roundReset(MinecraftServer server) {

        for (UUID id : new ArrayList<>(ACTIVE.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) {
                abort(p);
            } else {
                ACTIVE.remove(id);
                DIM.remove(id);
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, HandSwap<ItemStack>> e : new ArrayList<>(ACTIVE.entrySet())) {
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(e.getKey());
            HandSwap<ItemStack> a = e.getValue();
            if (p == null) {
                ACTIVE.remove(e.getKey());
                DIM.remove(e.getKey());
                continue;
            }
            Inventory inv = p.getInventory();
            boolean ok = SiegeMode.on(p) && p.isAlive() && !p.isSpectator() && !Rappel.isBleeding(p)
                    && p.level().dimension() == DIM.get(e.getKey()) && !com.portvalkyrie.m6s.drone.Drones.isDroning(p);
            boolean using = p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND;
            if (hammerDrawn(p) && a.released() && !Sledge.swinging(p)
                    || a.mode == HandSwap.Mode.DRAW && a.gadget.isEmpty() && !p.isUsingItem()) {   // 든 채 마우스로 다 쓴 가젯
                end(p, a, a.abort(false));
                continue;
            }
            end(p, a, a.tick(using, inv.getItem(a.home) == a.gadget, inv.selected == a.home, ok));
        }
    }

    /** dying (or going down): the weapon back in its slot before anything drops or is kept */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            abort(p);
        }
    }

    /** leaving: back before the player is saved (Forge fires this first) */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            abort(p);
        }
        ACTIVE.remove(event.getEntity().getUUID());
        DIM.remove(event.getEntity().getUUID());

    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            abort(p);
        }
    }

    /** the server going down with someone mid-swap: back before the players are saved */
    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        roundReset(event.getServer());
        ACTIVE.clear();
        DIM.clear();
    }
}
