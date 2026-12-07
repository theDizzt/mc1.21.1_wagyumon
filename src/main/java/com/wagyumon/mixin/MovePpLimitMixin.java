package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.moves.Move;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Move.class, remap = false)
public abstract class MovePpLimitMixin {
    @Shadow public abstract int getMaxPp();
    @Inject(method = "getCurrentPp", at = @At("RETURN"), cancellable = true)
    private void wagyumon$limit(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(Math.min(cir.getReturnValue(), getMaxPp()));
    }
}
