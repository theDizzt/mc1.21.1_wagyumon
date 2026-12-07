package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection;
import com.wagyumon.client.battle.MoveTooltipBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BattleMoveSelection.MoveTile.class)
abstract class BattleMoveTileTooltipMixin {
    @Inject(method = "render", remap = false, at = @At("HEAD"))
    private void wagyumon$blockTooltip(CallbackInfo ci) { MoveTooltipBlock.active = true; }
}
