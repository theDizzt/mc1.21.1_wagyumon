package com.wagyumon.mixin;

import net.minecraft.advancements.DisplayInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Suppress advancement notifications without changing criteria or rewards. */
@Mixin(DisplayInfo.class)
abstract class AdvancementDisplayMixin {
    @Inject(method = {"shouldAnnounceChat", "shouldShowToast"}, at = @At("HEAD"), cancellable = true)
    private void wagyumon$hideNotification(CallbackInfoReturnable<Boolean> result) {
        result.setReturnValue(false);
    }
}
