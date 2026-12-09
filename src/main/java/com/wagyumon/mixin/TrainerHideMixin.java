package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.npc.NPCEntity;
import com.wagyumon.feature.trainer.TrainerModule;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * "once" trainers stop being sent to players who beat them. NPCEntity.broadcastToPlayer delegates to
 * shouldHideFrom, so entity tracking (and right-click) disappears only for that player.
 * Cobblemon target: method name only, no descriptor (remap = false).
 */
@Mixin(value = NPCEntity.class, remap = false)
public abstract class TrainerHideMixin {
    @Inject(method = "shouldHideFrom", at = @At("HEAD"), cancellable = true)
    private void wagyumon$hideClearedTrainer(ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (TrainerModule.hiddenFrom((NPCEntity) (Object) this, player)) cir.setReturnValue(true);
    }
}
