package com.portvalkyrie.m6s.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashMap;
import java.util.Map;

/**
 * WorldEdit은 월드를 열 때 블록 상태마다 "속성 하나를 바꾼 상태" 표를 전부 미리 만듦.
 * 바리케이드는 상태가 5만 개라 2분 넘게 멈추고 메모리도 1GB 넘게 씀. 표를 만들지 않고 with에서 그때그때 찾음 (결과는 같음)
 */
@Pseudo
@Mixin(targets = "com.sk89q.worldedit.world.block.BlockState", remap = false)
public abstract class WorldEditStateMixin {
    @Shadow
    @Final
    private Map<Object, Object> values;
    /** 같은 블록의 모든 상태 (블록마다 하나를 같이 씀) */
    @Unique
    private Map<?, ?> m6s$all;

    @Inject(method = "populate", at = @At("HEAD"), cancellable = true)
    private void m6s$later(Map<?, ?> all, CallbackInfo ci) {
        m6s$all = all;
        ci.cancel();
    }

    @Inject(method = "with(Lcom/sk89q/worldedit/registry/state/Property;Ljava/lang/Object;)Lcom/sk89q/worldedit/world/block/BlockState;",
            at = @At("HEAD"), cancellable = true)
    private void m6s$with(@Coerce Object property, Object value, CallbackInfoReturnable<Object> cir) {
        Object found = null;
        if (m6s$all != null && value != null && values.containsKey(property)) {
            Map<Object, Object> want = new HashMap<>(values);
            want.put(property, value);
            found = m6s$all.get(want);
        }
        cir.setReturnValue(found == null ? this : found);     // 없는 속성이나 값이면 원래처럼 그대로
    }
}
