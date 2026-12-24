package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.interpreter.BattleMessage;
import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.interpreter.instructions.CritInstruction;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.core.network.WagyumonNetwork;
import com.wagyumon.feature.battle.CriticalHitPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = CritInstruction.class, remap = false)
public abstract class CriticalHitMixin {
    @WrapOperation(method = "invoke$lambda$0", require = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lcom/cobblemon/mod/common/api/battles/interpreter/BattleMessage;battlePokemon(ILcom/cobblemon/mod/common/api/battles/model/PokemonBattle;)Lcom/cobblemon/mod/common/battles/pokemon/BattlePokemon;"))
    private static BattlePokemon wagyumon$crit(BattleMessage message, int slot, PokemonBattle battle, Operation<BattlePokemon> original) {
        BattlePokemon target = original.call(message, slot, battle);
        if (target != null) {
            var packet = new CriticalHitPayload(battle.getBattleId(), target.getUuid());
            for (var player : battle.getPlayers()) WagyumonNetwork.INSTANCE.send(player, packet);
        }
        return target;
    }
}
