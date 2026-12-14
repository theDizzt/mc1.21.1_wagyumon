package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.battles.dispatch.DispatchResult;
import com.cobblemon.mod.common.battles.interpreter.instructions.WinInstruction;
import com.wagyumon.feature.region.RegionModule;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(WinInstruction.class)
public abstract class BattleVictoryMusicMixin {
    @Inject(method = "invoke$lambda$11", at = @At("RETURN"), remap = false)
    private static void wagyumon$resultMusic(boolean capture, PokemonBattle battle, List<BattleActor> losers,
            MutableComponent loserNames, MutableComponent winnerNames, List<BattleActor> winners,
            CallbackInfoReturnable<DispatchResult> callback) {
        RegionModule.INSTANCE.sendVictoryMusic(battle.getBattleId(), winners, capture);
    }
}
