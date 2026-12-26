package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.Drones;
import com.tacz.guns.api.event.common.GunShootEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The hostage mode's round flow as far as the mod has a hand in it (2026-11-26): the planning phase's hold and the
 * datapack's requests.
 * <p>
 * <b>The planning phase</b> (the datapack's #hs_phase 5, match/Rounds.planning, match/SiegeMode.planning): the players
 * choose their spawn, the hostage's room, their gadgets, and buy and fit their guns. Nothing else happens: no gun
 * fires, no item is used (a block may still be opened: the shop's ender chest), nobody is hit; the gadgets, their keys,
 * the interact key's jobs, the drones, the cameras and the melee refuse in their own places by the same test. The
 * player's own client stands still (client/PlanClient); the datapack keeps them at their spot and takes the damage away.
 * <p>
 * <b>The datapack's requests</b>, as tags put on a player (the way "m6s_revive" is, siege/DownedTags): read at the end
 * of the server tick the function ran in, done once, the tag taken off, whoever the player is.
 * <ul>
 *   <li>{@link #DRONE_AUTO} "m6s_drone_auto": the preparation phase begins, the attacker's first drone goes out by
 *   itself in front of them and they are put on its camera (Drones.autoDeploy: one drone item used; with none, or two
 *   out already, nothing). Only in the mode (match/SiegeMode.active).</li>
 *   <li>{@link #DRONE_BACK} "m6s_drone_back": the preparation phase is over, a player driving a drone is back in their
 *   body; the drone stays where it is (R6).</li>
 *   <li>{@link #SHOP} "m6s_shop": the weapon shop from where the player stands. The shop is the datapack's, in the
 *   player's ender chest (pv/gen_map.py shop/watch; Valkyrie Armory draws its screen over an ender chest's): this
 *   opens that chest as its block would, with no block.</li>
 *   <li>{@link #SHOP_CLOSE} "m6s_shop_close": a shop opened that way is shut (the planning phase is over).</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Planning {
    public static final String DRONE_AUTO = "m6s_drone_auto", DRONE_BACK = "m6s_drone_back", SHOP = "m6s_shop", SHOP_CLOSE = "m6s_shop_close";
    /** the shops opened by {@link #SHOP} that may still be open: the menu each player was given */
    private static final Map<UUID, AbstractContainerMenu> SHOPS = new HashMap<>();

    private Planning() {
    }

    // ---------------------------------------------------------------- the datapack's requests

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) {
            return;
        }
        for (ServerPlayer p : new ArrayList<>(event.getServer().getPlayerList().getPlayers())) {
            Set<String> tags = p.getTags();
            if (tags.contains(DRONE_BACK)) {
                p.removeTag(DRONE_BACK);
                if (Drones.driven(p) != null) {
                    Drones.stopDriving(p);
                }
            }
            if (tags.contains(DRONE_AUTO)) {
                p.removeTag(DRONE_AUTO);
                if (SiegeMode.active(p)) {
                    Drones.autoDeploy(p);
                }
            }
            if (tags.contains(SHOP_CLOSE)) {
                p.removeTag(SHOP_CLOSE);
                AbstractContainerMenu menu = SHOPS.remove(p.getUUID());
                if (menu != null && p.containerMenu == menu) {
                    p.closeContainer();
                }
            }
            if (tags.contains(SHOP)) {
                p.removeTag(SHOP);
                openShop(p);
            }
        }
        if (!SHOPS.isEmpty()) {      // closed by the player, or the player gone: no longer ours
            SHOPS.entrySet().removeIf(e -> {
                ServerPlayer p = event.getServer().getPlayerList().getPlayer(e.getKey());
                return p == null || p.containerMenu != e.getValue();
            });
        }
    }

    /** the player's ender chest (the datapack's shop) opened where they stand, as EnderChestBlock opens it */
    private static void openShop(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || p.containerMenu != p.inventoryMenu || Drones.isDroning(p)) {
            return;
        }
        PlayerEnderChestContainer chest = p.getEnderChestInventory();
        chest.setActiveChest(null);          // no block behind it: nothing to be near, no lid to lift
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> ChestMenu.threeRows(id, inv, chest), Component.translatable("container.enderchest")));
        if (p.containerMenu != p.inventoryMenu) {
            SHOPS.put(p.getUUID(), p.containerMenu);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SHOPS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        SHOPS.clear();
    }

    // ---------------------------------------------------------------- the planning phase's hold (both sides)

    /** no gun fires (TACZ asks the client first, then the server: both know, match/SiegeMode.planning) */
    @SubscribeEvent
    public static void onShoot(GunShootEvent event) {
        if (event.getShooter() instanceof Player p && SiegeMode.planning(p)) {
            event.setCanceled(true);
        }
    }

    /** no item is used: the throwables, the healing, a gadget's own right click */
    @SubscribeEvent
    public static void onUseItem(PlayerInteractEvent.RightClickItem event) {
        if (SiegeMode.planning(event.getEntity()) && !(event.getItemStack().getItem() instanceof com.portvalkyrie.m6s.siege.TerminalItem)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    /** a block may be opened (the shop's ender chest, a door); the item in the hand is not used on it */
    @SubscribeEvent
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (SiegeMode.planning(event.getEntity())) {
            event.setUseItem(Event.Result.DENY);
        }
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (SiegeMode.planning(event.getEntity())) {
            event.setCanceled(true);
        }
    }
}
