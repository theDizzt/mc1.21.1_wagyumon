package com.wagyumon.mixin;

import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.cobblemon.mod.common.pokemon.Pokemon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BattlePokemon.Companion.class, remap = false)
public abstract class BattleCopyMarkMixin {
    // Decoding a clone calls setAlpha after loading its active mark. That setter
    // equips mark_alpha even when the owner chose a different mark or none.
    @Inject(method = "safeCopyOf", at = @At("RETURN"))
    private void wagyumon$restoreSelectedMark(Pokemon original, CallbackInfoReturnable<BattlePokemon> cir) {
        var copy = cir.getReturnValue().getEffectedPokemon();
        if (copy != original && copy.isAlpha() && copy.getActiveMark() != original.getActiveMark()) {
            copy.setActiveMark(original.getActiveMark());
        }
    }
}
