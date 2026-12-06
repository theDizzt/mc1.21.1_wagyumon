package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.npc.NPCEntity;
import com.wagyumon.feature.trainer.TrainerModule;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Route-owned trainers use navigation controls without competing NPC brain/goal movement. */
@Mixin(Mob.class)
public abstract class TrainerPatrolMixin {
    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void wagyumon$trainerRoute(CallbackInfo ci) {
        if ((Object) this instanceof NPCEntity npc && TrainerModule.tickPatrol(npc)) ci.cancel();
    }
}
