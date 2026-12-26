package com.portvalkyrie.m6s.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * lrtactical 수류탄(M67·섬광·연막 등)의 과도한 튕김(bounceFactor)을 70% 줄여(기존의 30%) 자연스럽게 착지시킴.
 */
@Pseudo
@Mixin(targets = "me.xjqsh.lrtactical.entity.ThrowableItemEntity", remap = false)
public abstract class ThrowableBounceMixin {
    @ModifyVariable(method = "setBounceFactor", at = @At("HEAD"), argsOnly = true, require = 0)
    private double m6s$reduceBounce(double factor) {
        return factor * 0.30;
    }
}
