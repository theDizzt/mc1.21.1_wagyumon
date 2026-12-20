package com.wagyumon.mixin;

import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.wagyumon.feature.economy.TrainerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TrainerLevel rescales the sum of experience the player's Pokémon earn in battle (wild and trainer battles).
 * Cobblemon calls awardExperience once per Pokémon when a battle ends, with the amount from its experience calculator.
 * Cobblemon target: method name only, no descriptor (remap = false).
 */
@Mixin(value = PlayerBattleActor.class, remap = false)
public abstract class PokemonBattleExpMixin {
    @Inject(method = "awardExperience", at = @At("HEAD"))
    private void wagyumon$trainerExp(BattlePokemon battlePokemon, int experience, CallbackInfo ci) {
        TrainerLevel.onPokemonExp((PlayerBattleActor) (Object) this, experience);
    }
}
