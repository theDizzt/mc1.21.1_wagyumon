package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.pokemon.PokemonServerDelegate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PokemonServerDelegate.class, remap = false)
public abstract class TrainerDeathDropsMixin {
    // The death animation may finish after the battle has already been removed.
    // Detached battle copies have no owner entity, so the vanilla owner check
    // alone would drop a second copy of the held item and roll wild loot.
    @Inject(method = "doDeathDrops", at = @At("HEAD"), cancellable = true)
    private void wagyumon$skipTrainerLoot(CallbackInfo ci) {
        var entity = ((PokemonServerDelegate)(Object)this).getEntity();
        var pokemon = entity.getPokemon();
        if (entity.isBattleClone() || pokemon.isBattleClone() || pokemon.isNPCOwned() || pokemon.isPlayerOwned()) {
            ci.cancel();
            return;
        }
        var battle = entity.getBattle();
        if (battle != null && battle.isPvN()) ci.cancel();
    }
}
