package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.interpreter.instructions.MoveInstruction;
import com.wagyumon.feature.economy.BattleMoney;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pay Day: remembers who used the move, so the following "-fieldactivate|move: Pay Day" (sent only on a hit)
 * can be credited to that player. Cobblemon target: method name only, no descriptor (remap = false).
 */
@Mixin(value = MoveInstruction.class, remap = false)
public abstract class PayDayMoveMixin {
    @Inject(method = "invoke", at = @At("HEAD"))
    private void wagyumon$rememberPayDayUser(PokemonBattle battle, CallbackInfo ci) {
        MoveInstruction self = (MoveInstruction) (Object) this;
        BattleMoney.onMove(battle, self.getMessage(), self.getMove());
    }
}
