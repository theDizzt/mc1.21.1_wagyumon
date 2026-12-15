package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.battles.FleeAttemptActionResponse;
import com.cobblemon.mod.common.battles.ForfeitActionResponse;
import com.cobblemon.mod.common.battles.ShowdownActionResponse;
import com.cobblemon.mod.common.exception.IllegalActionChoiceException;
import com.cobblemon.mod.common.net.serverhandling.battle.BattleSelectActionsHandler;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.feature.trainer.TrainerModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = BattleSelectActionsHandler.class, remap = false)
public abstract class TrainerExitChoiceMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/battles/model/actor/BattleActor;setActionResponses(Ljava/util/List;)V"))
    private void wagyumon$checkVoluntaryExit(BattleActor actor, List<ShowdownActionResponse> choices, Operation<Void> original) {
        if (TrainerModule.blocksVoluntaryExit(actor.getBattle().getBattleId(), actor.getUuid())
                && choices.stream().anyMatch(choice -> choice instanceof ForfeitActionResponse || choice instanceof FleeAttemptActionResponse)) {
            // The packet handler catches this and reopens the current choice without resetting its timer.
            throw new IllegalActionChoiceException(actor, "이 트레이너와의 배틀에서는 도중 이탈할 수 없습니다. 다른 행동을 선택하세요.");
        }
        original.call(actor, choices);
    }
}
