package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection;
import com.wagyumon.client.battle.MoveTooltipBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BattleMoveSelection.class)
abstract class BattleMoveSelectionTooltipMixin {
    @Inject(method = "renderWidget", at = @At("HEAD"))
    private void wagyumon$reset(CallbackInfo ci) { MoveTooltipBlock.active = false; }

    /**
     * Stop blocking as soon as each move tile (and Move Inspector's tooltip at its tail) has rendered,
     * so the back/gimmick/shift buttons keep their tooltips. The handler method is AbstractWidget.renderWidget
     * (prod method_48579), so it stays remapped; the MoveTile.render call is Cobblemon's own: owner;name, remap=false.
     */
    @Inject(method = "renderWidget", at = @At(value = "INVOKE", remap = false, shift = At.Shift.AFTER,
            target = "Lcom/cobblemon/mod/common/client/gui/battle/subscreen/BattleMoveSelection$MoveTile;render"))
    private void wagyumon$afterTile(CallbackInfo ci) { MoveTooltipBlock.active = false; }

    @Inject(method = "renderWidget", at = @At("RETURN"))
    private void wagyumon$end(CallbackInfo ci) { MoveTooltipBlock.active = false; }
}
