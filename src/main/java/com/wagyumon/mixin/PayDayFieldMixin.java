package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.interpreter.instructions.FieldActivateInstruction;
import com.wagyumon.feature.economy.BattleMoney;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pay Day hit ("-fieldactivate|move: Pay Day"): adds user level × 5 to that player's pickup. remap = false, name only. */
@Mixin(value = FieldActivateInstruction.class, remap = false)
public abstract class PayDayFieldMixin {
    @Inject(method = "invoke", at = @At("HEAD"))
    private void wagyumon$collectPayDay(PokemonBattle battle, CallbackInfo ci) {
        BattleMoney.onFieldActivate(battle, ((FieldActivateInstruction) (Object) this).getMessage());
    }
}
