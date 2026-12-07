package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.moves.MoveTemplate;
import com.cobblemon.mod.common.api.moves.Moves;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Loaded party/PC moves may retain templates from before a data reload. */
@Mixin(value = MoveTemplate.class, remap = false)
public abstract class MoveTemplateRefreshMixin {
    @Shadow public abstract String getName();
    @Inject(method = "getPower", at = @At("HEAD"), cancellable = true)
    private void wagyumon$power(CallbackInfoReturnable<Double> cir) {
        MoveTemplate current = Moves.getByName(getName());
        if (current != null && current != (Object)this) cir.setReturnValue(current.getPower());
    }
    @Inject(method = "getAccuracy", at = @At("HEAD"), cancellable = true)
    private void wagyumon$accuracy(CallbackInfoReturnable<Double> cir) {
        MoveTemplate current = Moves.getByName(getName());
        if (current != null && current != (Object)this) cir.setReturnValue(current.getAccuracy());
    }
    @Inject(method = "getPp", at = @At("HEAD"), cancellable = true)
    private void wagyumon$pp(CallbackInfoReturnable<Integer> cir) {
        MoveTemplate current = Moves.getByName(getName());
        if (current != null && current != (Object)this) cir.setReturnValue(current.getPp());
    }
    @Inject(method = "getMaxPp", at = @At("HEAD"), cancellable = true)
    private void wagyumon$maxPp(CallbackInfoReturnable<Integer> cir) {
        MoveTemplate current = Moves.getByName(getName());
        if (current != null && current != (Object)this) cir.setReturnValue(current.getMaxPp());
    }
    @Inject(method = "create()Lcom/cobblemon/mod/common/api/moves/Move;", at = @At("HEAD"), cancellable = true)
    private void wagyumon$create(CallbackInfoReturnable<com.cobblemon.mod.common.api.moves.Move> cir) {
        MoveTemplate current = Moves.getByName(getName());
        if (current != null && current != (Object)this) cir.setReturnValue(current.create());
    }
}
