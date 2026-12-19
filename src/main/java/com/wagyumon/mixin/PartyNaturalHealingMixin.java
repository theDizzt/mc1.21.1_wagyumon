package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Disable only the party timer's recovery branches, preserving other per-second updates. */
@Mixin(value = PlayerPartyStore.class, remap = false)
abstract class PartyNaturalHealingMixin {
    @ModifyExpressionValue(method = "onSecondPassed", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/config/CobblemonConfig;getHealPercent()D", ordinal = 0))
    private double wagyumon$disablePassiveHealing(double percent) {
        return 0.0;
    }

    @ModifyExpressionValue(method = "onSecondPassed", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/config/CobblemonConfig;getFaintAwakenHealthPercent()F", ordinal = 0))
    private float wagyumon$disablePassiveRevival(float percent) {
        return 0.0F;
    }
}
