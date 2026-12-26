package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.Melee;
import me.xjqsh.lrtactical.network.message.CMeleeAttackRequest;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * lrtactical's melee swing: the client sends this at the hit frame of every swing (with whatever entities it hit),
 * never a block hit. Each one also knocks the barricade or wooden wall in front of the player.
 */
@Mixin(value = CMeleeAttackRequest.class, remap = false)
public abstract class LrtMeleeMixin {
    @Inject(method = "handle", at = @At("HEAD"))
    private static void m6s$swing(CMeleeAttackRequest msg, Supplier<NetworkEvent.Context> ctx, CallbackInfo ci) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            ctx.get().enqueueWork(() -> Melee.swing(player));
        }
    }
}
