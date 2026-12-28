package com.wagyumon.client.mixin;

import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The minimap renders both XP and level. The mount jump meter has its own visibility check. */
@Mixin(Gui.class)
public abstract class TrainerExperienceHudMixin {
    @Inject(method = "isExperienceBarVisible", at = @At("HEAD"), cancellable = true)
    private void wagyumon$hideVanillaExperience(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
