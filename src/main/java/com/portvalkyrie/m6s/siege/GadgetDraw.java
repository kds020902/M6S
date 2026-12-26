package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneItem;
import com.portvalkyrie.m6s.drone.Drones;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A gadget taken out: the user's clip (m6s:gadget_draw), once, from the player, for everyone near, when they change
 * the slot in hand to one holding an M6S gadget (every GadgetItem: the charges, the reinforcement, the barricade and
 * shield kits, the mine, the trap, the jammer; and the drone). Not the rappel kit, which is a tool rather than
 * something taken from a pouch.
 * <p>
 * 2026-11-16, the selected set: where it has the gadget's own Equip or Draw event that one sounds instead (one of its
 * variations): the breach charge (m6s:gadget_draw is one of its three), the drone, the shield kit, and the hammer,
 * which had no sound here before. Every other gadget keeps m6s:gadget_draw.
 * <p>
 * Only a change of the selected slot counts, and only once the slot has stayed put for {@link #SETTLE} ticks, so:
 * <ul>
 *   <li>holding it: nothing more; its count or NBT changing (one used, the detonator in hand): nothing;</li>
 *   <li>scrolling across several gadgets: one sound, for the one stopped on;</li>
 *   <li>a kit handed into the slot already in hand (round start, respawn, a pick-up): nothing, the slot did not change;</li>
 *   <li>logging in, respawning: the first slot seen is only remembered; dead, spectating or driving a drone: nothing.</li>
 * </ul>
 * Sound only: no key, input or timing of any gadget is read or changed here.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GadgetDraw {
    private static final int SETTLE = 2;

    private static final class Hand {
        int slot, still;
        boolean changed;
        /** what the main hand held at the end of the last tick */
        Item item;
    }

    private static final Map<UUID, Hand> HANDS = new HashMap<>();

    private GadgetDraw() {
    }

    /** what taking `item` out sounds like, or null: it is none of ours */
    private static net.minecraft.sounds.SoundEvent sound(Item item) {
        if (item instanceof SledgeItem) {
            return M6S.S17_SLEDGE_DRAW.get();
        }
        if (item instanceof DroneItem) {
            return M6S.S17_DRONE_EQUIP.get();
        }
        if (item instanceof GadgetItem g) {
            return g.type() == GadgetItem.Type.BREACH ? M6S.S17_BREACH_EQUIP.get()
                    : g.type() == GadgetItem.Type.SHIELD ? M6S.S17_SHIELD_EQUIP.get()
                    : g.type() == GadgetItem.Type.ARMOR_PACK ? M6S.S17_PACK_EQUIP.get()          // ArmorCrate_Equip (one of its two)
                    : g.type() == GadgetItem.Type.KONA ? M6S.S17_KONA_EQUIP.get()
                    : g.type() == GadgetItem.Type.MIRROR ? M6S.S17_MIRROR_EQUIP.get() : M6S.GADGET_DRAW.get();   // OneWayMirror_Equip (its one clip)
        }
        return null;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        int slot = p.getInventory().selected;
        Hand h = HANDS.get(p.getUUID());
        if (h == null || !p.isAlive() || p.isSpectator()) {
            if (h == null) {
                HANDS.put(p.getUUID(), h = new Hand());
            }
            h.slot = slot;
            h.changed = false;
            return;
        }
        if (slot != h.slot) {
            // the shield carried in the hands (its kit held) put away: the selected set's DeployableShield_Unequip, at once
            if (h.item instanceof GadgetItem g && g.type() == GadgetItem.Type.SHIELD && p.getMainHandItem().getItem() != h.item
                    && !p.isUsingItem() && !Drones.isDroning(p)) {
                p.serverLevel().playSound(null, p.getX(), p.getY() + 1, p.getZ(), M6S.S17_SHIELD_UNEQUIP.get(), SoundSource.PLAYERS, 0.8f, 1f);
            }
            h.slot = slot;
            h.still = 0;
            h.changed = true;
            h.item = p.getMainHandItem().getItem();
            return;
        }
        h.item = p.getMainHandItem().getItem();
        if (h.changed && ++h.still >= SETTLE) {
            h.changed = false;
            net.minecraft.sounds.SoundEvent s = sound(p.getMainHandItem().getItem());
            if (s != null && !Drones.isDroning(p)) {
                // the user's clip at the level it always had; the set's clips are not normalised, so a little higher
                p.serverLevel().playSound(null, p.getX(), p.getY() + 1, p.getZ(), s, SoundSource.PLAYERS, s == M6S.GADGET_DRAW.get() ? 0.6f : 0.8f, 1f);
            }
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        HANDS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        HANDS.remove(event.getEntity().getUUID());
    }
}
