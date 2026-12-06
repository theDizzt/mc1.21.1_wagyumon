package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleActionSelection;
import com.wagyumon.client.battle.BattleHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** ScreenBattleSelectionMixin 으로 옮겨 그린 만큼 클릭 x 좌표를 되돌린다. */
@Mixin(BattleActionSelection.class)
public abstract class BattleActionSelectionMixin {
    @ModifyVariable(method = "mouseClicked", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double wagyumon$mouseX(double mouseX) {
        return mouseX - BattleHud.selectionOffset(this);
    }
}
