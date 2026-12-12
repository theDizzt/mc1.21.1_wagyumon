package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.npc.NPCEntity;
import com.wagyumon.feature.trainer.TrainerModule;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * [01] 밀림 방지: 플레이어·몹과 부딪혀 밀리는 힘(Entity.push)을 트레이너 NPC가 받지 않는다 (appearance.pushable = false).
 * 바닐라 대상이라 remap 기본값(true) 그대로 쓴다. 상대는 그대로 밀려나므로 벽처럼 동작한다.
 * 경로 이동·다가오기는 내비게이션으로 움직이므로 영향을 받지 않는다.
 */
@Mixin(Entity.class)
public abstract class TrainerPushMixin {
    @Inject(method = "push(DDD)V", at = @At("HEAD"), cancellable = true)
    private void wagyumon$immovableTrainer(double x, double y, double z, CallbackInfo ci) {
        if ((Object) this instanceof NPCEntity npc && !npc.level().isClientSide && TrainerModule.immovable(npc)) ci.cancel();
    }
}
