package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Gadgets and barricades for players in adventure mode. RightClickBlock fires on both sides before the
 * adventure-mode checks: the client only swings (its use packet still goes out), the server places.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GadgetEvents {
    private GadgetEvents() {
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        boolean siege = com.portvalkyrie.m6s.match.SiegeMode.gadgets(event.getEntity());   // in the Siege mode, or creative (match/SiegeMode)
        if (siege && event.getEntity().isShiftKeyDown() && !event.getEntity().isSpectator() && event.getHand() == InteractionHand.MAIN_HAND
                && event.getLevel().getBlockState(event.getPos()).getBlock() instanceof DeployShieldBlock) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player) {
                ShieldPickup.click(level, player, event.getPos());   // held for 1 s, the use key repeating
            }
            return;
        }
        // 모험 모드는 CanPlaceOn 없는 아이템의 useOn을 부르지 않아서 철조망은 여기서 설치함
        if (siege && !event.getEntity().isSpectator() && event.getItemStack().getItem() instanceof BarbedWireItem wire) {
            event.setCanceled(true);
            event.setCancellationResult(wire.useOn(new net.minecraft.world.item.context.UseOnContext(event.getEntity(), event.getHand(), event.getHitVec())));
            return;
        }
        if (!(event.getItemStack().getItem() instanceof GadgetItem gadget) || event.getEntity().isSpectator()) {
            return;
        }
        event.setCanceled(true);
        if (!siege) {                    // a Siege gadget outside the mode: nothing is set down, nothing is sent on
            event.setCancellationResult(InteractionResult.FAIL);
            if (event.getLevel() instanceof ServerLevel level) {
                GadgetItem.tell(level, event.getEntity(), "message.m6s.siege_only", true);
            }
            return;
        }
        if (gadget.isHeld()) {     // held on the wall or the floor, on both sides so the motion starts at once
            event.setCancellationResult(event.getEntity().isUsingItem() ? InteractionResult.CONSUME
                    : gadget.startHold(event.getLevel(), event.getEntity(), event.getHand(), gadget.isCharge()
                    ? Breakables.underCovering(event.getLevel(), event.getHitVec()) : event.getHitVec()));   // a charge on a rug: the floor
        } else if (event.getLevel() instanceof ServerLevel level) {
            event.setCancellationResult(gadget.use(level, event.getEntity(), event.getItemStack(), event.getHitVec()));
        } else {
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /** A hard breach going off: nothing sounds but the user's thermite (the hit players' and drones' hurt sounds dropped). */
    @SubscribeEvent
    public static void onSound(net.minecraftforge.event.PlayLevelSoundEvent event) {
        if (ChargeEntity.quiet() && !event.getLevel().isClientSide() && event.getSound() != null && !event.getSound().is(M6S.HARD_BREACH.getId())) {
            event.setSound(null);
        }
    }

    /**
     * Our blocks only come down by M6S's rules (bullets, melee, charges, blasts): no mining with CanDestroy and no
     * other mod's bullet breaking (tacz-tweaks posts this event before it breaks a block). Creative players build.
     */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(event.getState().getBlock());
        if (id != null && M6S.MODID.equals(id.getNamespace())
                && (event.getPlayer() == null || !event.getPlayer().getAbilities().instabuild)) {
            event.setCanceled(true);
        }
    }

    /**
     * A punch on a barricade knocks it (the client only sends it when the held item may break barricades). A punch on a
     * Black Mirror's cell: here in survival and creative; in adventure mode the client never sends it (no CanDestroy for
     * m6s:black_mirror), client/MirrorPunchClient sends it instead (Melee.punch). Never both.
     */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        net.minecraft.world.level.block.Block hit = event.getLevel().getBlockState(event.getPos()).getBlock();
        // a standing shield (check 10): a punch on its window breaks its glass (Melee.hit -> ShieldGlass.melee); the click is
        // not taken away (in creative it still knocks the shield down, as before)
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START && hit instanceof DeployShieldBlock
                && event.getLevel() instanceof ServerLevel sl && event.getEntity() instanceof ServerPlayer sp) {
            Melee.hit(sl, sp, event.getPos());
            return;
        }
        // (a Black Mirror too: a punch on its pane cracks it, Melee.hit -> BlackMirror.melee)
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START || !(hit instanceof BarricadeBlock || hit instanceof BlackMirrorBlock)) {
            return;
        }
        event.setCanceled(true);
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player) {
            Melee.hit(level, player, event.getPos());
        }
    }
}
