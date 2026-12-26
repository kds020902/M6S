package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.MirrorPunchMessage;
import com.portvalkyrie.m6s.siege.BlackMirrorBlock;
import com.portvalkyrie.m6s.siege.SledgeItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * A punch on a Black Mirror from a client in adventure mode (2026-11-17). Vanilla's client never sends a left click on a
 * block its held item may not break there (MultiPlayerGameMode.startDestroyBlock returns at
 * Player.blockActionRestricted before Forge's LeftClickBlock event or any packet): every match is adventure mode, the
 * kits' CanDestroy has no m6s:black_mirror, an empty hand has none. So a punch never reached the glass and nothing
 * cracked or sounded. Here: the attack key's click (once per press: holding it is not punching again) on a mirror's cell
 * that this client may not break goes to the server as MirrorPunchMessage (Melee.punch, which casts its own ray).
 * <p>
 * Not here: a TACZ gun (its bash is the V key, SiegeEvents.onGunMelee), the hammer (its own swing), lrtactical's knives
 * (their swing request, LrtMeleeMixin): those mods take the attack key first (this runs last and never for a cancelled
 * click), and they are also left out by name. In survival and creative the left click's own START comes as before
 * (GadgetEvents.onLeftClickBlock): never both. Nothing is cancelled: the arm still swings as vanilla swings it.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class MirrorPunchClient {
    /** the attack key was down at the end of the last tick (a held key's repeats are not new punches) */
    private static boolean wasDown;

    private MirrorPunchClient() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (!event.isAttack() || wasDown || p == null || mc.level == null || mc.gameMode == null || p.isSpectator()
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockPos pos = hit.getBlockPos();
        // a Black Mirror's cell, or (check 10) a standing deployable shield's: a punch on its window breaks its glass (ShieldGlass)
        net.minecraft.world.level.block.Block b = mc.level.getBlockState(pos).getBlock();
        if (!(b instanceof BlackMirrorBlock || b instanceof com.portvalkyrie.m6s.siege.DeployShieldBlock) || !p.blockActionRestricted(mc.level, pos, mc.gameMode.getPlayerMode())
                || ownMelee(p.getMainHandItem())) {
            return;
        }
        M6SNet.CHANNEL.sendToServer(new MirrorPunchMessage(pos.immutable()));
    }

    /** an item with a melee of its own (it never punches) */
    private static boolean ownMelee(ItemStack stack) {
        if (stack.getItem() instanceof SledgeItem || com.tacz.guns.api.item.IGun.getIGunOrNull(stack) != null) {
            return true;
        }
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return id != null && "lrtactical".equals(id.getNamespace());
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            wasDown = Minecraft.getInstance().options.keyAttack.isDown();
        }
    }
}
