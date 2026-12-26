package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * What Mute's signal disruptors do (R6), on both sides. Within {@link #RADIUS} of one, through walls and floors, the
 * other side's ELECTRONICS lose their signal (2026-11-26, the user's decision: remote detonation and every electronic
 * gadget and ability, by one shared tag). The placer's own side is never jammed; a jammer of any side works the same
 * way on whoever is not on it (JammerEntity.enemy), so an attackers' jammer, if there ever is one, needs nothing new.
 * <p>
 * <b>What is electronic</b> is data: the item tag and the entity type tag {@code m6s:electronic}
 * (data/m6s/tags/items/electronic.json, data/m6s/tags/entity_types/electronic.json), plus {@link #mark} for a stack
 * that cannot carry an item tag (another mod's item told apart by its NBT: the gas grenade is lrtactical's throwable).
 * <b>Whether something is jammed</b> is one question, {@link #blocks}: it is electronic and it is in an enemy field.
 * Nothing else may ask the field directly (the field test is private; tools/m6s_audit.py checks).
 * <p>
 * The rule by kind:
 * <ul>
 *   <li>an electronic ITEM ({@link Rule#USE}, the default): its use is refused while its USER stands in a field
 *   ({@link #blocksUse}; the right click is cancelled here on both sides, so nothing is predicted and nothing used up;
 *   an ability with its own entry point asks {@link #refuseUse} itself: Finka's surge, AdrenalSurge.press);</li>
 *   <li>an electronic item that only puts a device down ({@link Rule#DEPLOYED}: the item tag
 *   {@code m6s:electronic_deployed}, or {@link #mark}): the hand is free anywhere; the DEVICE, an entity of a tagged
 *   type, is what is jammed, where it is. Each such entity asks {@link #blocks} at its trigger: a charge or a gas
 *   canister in a field cannot be set off (ChargeEntity.detonateNext, GasCanisterEntity.detonate: refused, it stays;
 *   one already set off goes on), a drone in one stops, sees nothing and shows static (DroneEntity).</li>
 * </ul>
 * Nothing is kept on the jammed thing but a flag for the clients, worked out again every tick from where the jammers
 * are: it clears the tick the jammer is broken or taken up, or the thing leaves the field.
 * Also the pick-up: its placer, a defender (tag hs_def, or hs_tour on the map tour: Interact.defends) or a creative player, sneaking, holds right click 1 s.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Jammer {
    public static final double RADIUS = 2.25;
    /** the one tag: what a jammer jams (items; entity types) */
    public static final TagKey<Item> ELECTRONIC = ItemTags.create(new ResourceLocation(M6S.MODID, "electronic"));
    public static final TagKey<EntityType<?>> ELECTRONIC_ENTITY = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(M6S.MODID, "electronic"));
    /** of the electronic items, those that only put a tagged device down (the device is jammed, never the hand) */
    public static final TagKey<Item> ELECTRONIC_DEPLOYED = ItemTags.create(new ResourceLocation(M6S.MODID, "electronic_deployed"));

    /** how an electronic item is jammed: in the hand where its user stands, or as the device it puts down */
    public enum Rule { USE, DEPLOYED }

    private record Marked(Predicate<ItemStack> is, Rule rule) {
    }

    /** electronic stacks no item tag can name (an item shared with things that are not: told apart by NBT) */
    private static final List<Marked> MARKED = new CopyOnWriteArrayList<>();

    /** a stack that is electronic though its item is not tagged */
    public static void mark(Predicate<ItemStack> is, Rule rule) {
        MARKED.add(new Marked(is, rule));
    }

    static {
        mark(GasCanisterEntity::grenade, Rule.DEPLOYED);    // Smoke's remote gas grenade: lrtactical:throwable with our id
    }

    private static final int PICK = 20;
    /** every jammer in a server level (joined, not yet left): what the field test goes through */
    private static final Set<JammerEntity> LIVE = Collections.newSetFromMap(new IdentityHashMap<>());
    /** the same on a client, of the jammers it has been sent (its own thread's): what it predicts a refusal from */
    private static final Set<JammerEntity> SEEN = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<UUID, HoldJob<JammerEntity>> PICKING = new HashMap<>();

    private Jammer() {
    }

    // ---------------------------------------------------------------- the one decision

    /** how this stack is jammed, or null: not electronic */
    @Nullable
    public static Rule rule(ItemStack what) {
        if (what.isEmpty()) {
            return null;
        }
        for (Marked m : MARKED) {
            if (m.is.test(what)) {
                return m.rule;
            }
        }
        return what.is(ELECTRONIC) ? what.is(ELECTRONIC_DEPLOYED) ? Rule.DEPLOYED : Rule.USE : null;
    }

    public static boolean electronic(ItemStack what) {
        return rule(what) != null;
    }

    public static boolean electronic(Entity what) {
        return what.getType().is(ELECTRONIC_ENTITY);
    }

    /**
     * THE test: `what`, of `owner`'s, at `where`, is jammed: it is electronic (the tag) and `where` is in the field of
     * a jammer that is not on its owner's side. Either side may ask (a client answers from the jammers it sees).
     */
    public static boolean blocks(Level level, Vec3 where, @Nullable Entity owner, ItemStack what) {
        return electronic(what) && inField(level, where, owner);
    }

    /** the same for a device in the world (a charge, a drone, a canister: an entity of a tagged type) */
    public static boolean blocks(Level level, Vec3 where, @Nullable Entity owner, Entity what) {
        return electronic(what) && inField(level, where, owner);
    }

    /** a device where it is */
    public static boolean blocks(Entity device, @Nullable Entity owner) {
        return blocks(device.level(), device.position(), owner, device);
    }

    /** the default rule of an electronic item: no use of it while its user stands in an enemy field */
    public static boolean blocksUse(Player user, ItemStack what) {
        return rule(what) == Rule.USE && blocks(user.level(), user.position(), user, what);
    }

    /** {@link #blocksUse}, and the user told so (the red line and the refusal's double knock): true, nothing may happen */
    public static boolean refuseUse(ServerPlayer user, ItemStack what) {
        if (!blocksUse(user, what)) {
            return false;
        }
        GadgetItem.tell(user.serverLevel(), user, "message.m6s.jam.use", true);
        return true;
    }

    /**
     * Whether something of `owner`'s at `at` has lost its signal: a jammer of the other side (JammerEntity.enemy:
     * not the owner's own, not their team's) within RADIUS. Only {@link #blocks} asks.
     */
    private static boolean inField(Level level, Vec3 at, @Nullable Entity owner) {
        for (JammerEntity j : level.isClientSide() ? SEEN : LIVE) {
            if (!j.isRemoved() && j.level() == level && j.position().distanceToSqr(at) <= RADIUS * RADIUS && j.enemy(owner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Any electronic item used by hand in a field (the default rule; a future gadget needs only the tag): the right
     * click is refused on both sides, before the item or anyone else hears of it. On a block: only the item's part
     * (a door still opens), the click then comes here again as a plain use.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUse(PlayerInteractEvent.RightClickItem event) {
        if (!blocksUse(event.getEntity(), event.getItemStack())) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        if (event.getEntity() instanceof ServerPlayer p) {
            GadgetItem.tell(p.serverLevel(), p, "message.m6s.jam.use", true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseOn(PlayerInteractEvent.RightClickBlock event) {
        if (!blocksUse(event.getEntity(), event.getItemStack())) {
            return;
        }
        if (event.getItemStack().getItem() instanceof GadgetItem) {
            // one of ours: its click on a block IS its use (GadgetEvents takes it whole), so the click is refused whole
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            if (event.getEntity() instanceof ServerPlayer p) {
                GadgetItem.tell(p.serverLevel(), p, "message.m6s.jam.use", true);
            }
        } else {
            event.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof JammerEntity j) {
            (event.getLevel().isClientSide() ? SEEN : LIVE).add(j);
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof JammerEntity j) {
            (event.getLevel().isClientSide() ? SEEN : LIVE).remove(j);
        }
    }

    /** a client's world gone (logged out, another dimension): what it saw of the jammers goes with it */
    @SubscribeEvent
    public static void onUnload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            SEEN.clear();
        }
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        LIVE.clear();
        PICKING.clear();
    }

    // ---------------------------------------------------------------- picking it back up

    public static boolean busy(Player p) {
        return PICKING.containsKey(p.getUUID());
    }

    /** right clicked while sneaking (the use key repeats while held): the hold starts, or goes on */
    static void interact(JammerEntity jammer, Player player) {
        if (player instanceof ServerPlayer p) {
            pick(jammer, p, false);
        }
    }

    /** key: by the interact key (siege/Interact), kept going by it and the look instead of the sneak and the use key's repeat */
    static void pick(JammerEntity jammer, ServerPlayer p, boolean key) {
        HoldJob<JammerEntity> j = PICKING.get(p.getUUID());
        if (j != null && j.target == jammer) {
            j.poke();
            return;
        }
        if (!p.getAbilities().instabuild && !Interact.defends(p) && !p.getUUID().equals(jammer.owner())) {
            p.displayClientMessage(Component.translatable("message.m6s.jammer.not_yours").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        PICKING.put(p.getUUID(), HoldJob.gauged(p, jammer, PICK, "jammer_pick")
                .check(h -> {   // gone: stopped quietly; let go, stood up, walked off: cancelled
                    if (jammer.isRemoved()) {
                        return HoldJob.End.DROPPED;
                    }
                    boolean on = key ? Interact.held(p) && Interact.looksAt(p, jammer.position()) : h.sincePoke() <= 6 && p.isShiftKeyDown();
                    return !on || !p.isAlive() || p.position().distanceTo(jammer.position()) > 4 ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> {
                    stop(p, false);
                    // the selected set's one jammer clip, Disarm: here only, as it goes off in its taker's hands
                    p.serverLevel().playSound(null, jammer.getX(), jammer.getY(), jammer.getZ(), M6S.S17_JAMMER_DISARM.get(), SoundSource.PLAYERS, 0.8f, 1f);
                    jammer.discard();
                    ItemStack kit = new ItemStack(Siege.JAMMER_ITEM.get());
                    Placed.giveBack(p, kit);
                })
                .ended(e -> stop(p, e == HoldJob.End.CANCELLED)));
        pose(p, true);
    }

    /**
     * Looks only: everyone who sees the player is told they are (or stopped) bent over it, by the shield pick-up's own
     * message (ShieldMessages.Pick, unchanged), so their clients show the hands on it and the jammer folding.
     */
    private static void pose(ServerPlayer p, boolean on) {
        com.portvalkyrie.m6s.net.M6SNet.sendAround(p,
                new com.portvalkyrie.m6s.net.ShieldMessages.Pick(p.getId(), on));
    }

    private static void stop(ServerPlayer p, boolean cancelled) {
        HoldJob<JammerEntity> j = PICKING.remove(p.getUUID());
        if (j != null) {
            j.closeGauge(cancelled);
            pose(p, false);
        }
        if (cancelled) {
            p.displayClientMessage(Component.translatable("message.m6s.jammer.pick_cancelled").withStyle(ChatFormatting.GRAY), true);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer p) {
            HoldJob<JammerEntity> j = PICKING.get(p.getUUID());
            if (j != null) {
                j.tick();
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PICKING.remove(event.getEntity().getUUID());
    }
}
