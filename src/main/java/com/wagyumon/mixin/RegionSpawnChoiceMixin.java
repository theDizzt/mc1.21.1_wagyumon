package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.spawning.detail.SpawnAction;
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail;
import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition;
import com.cobblemon.mod.common.api.spawning.selection.SpawnSelectionData;
import com.wagyumon.feature.spawn.RegionSpawnModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpawnDetail.class)
public abstract class RegionSpawnChoiceMixin {
    @Inject(method = "choose", at = @At("HEAD"), cancellable = true, remap = false)
    private void wagyumon$regionalOdds(SpawnablePosition position, String bucket, SpawnSelectionData data,
                                      CallbackInfoReturnable<SpawnAction<?>> cir) {
        if (RegionSpawnModule.usesRegionalOdds((SpawnDetail) (Object) this, position)) {
            cir.setReturnValue(RegionSpawnModule.chooseRegional(position, data));
        }
    }
}
