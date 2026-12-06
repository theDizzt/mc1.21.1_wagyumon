package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.widgets.BattleMessagePane;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 배틀 로그에서는 바닐라 목록의 어두운 배경과 위아래 구분선을 그리지 않는다. */
@Mixin(AbstractSelectionList.class)
public abstract class SelectionListBattleLogMixin {
    @Inject(method = "renderListBackground", at = @At("HEAD"), cancellable = true)
    private void wagyumon$noBackground(GuiGraphics graphics, CallbackInfo callback) {
        if ((Object) this instanceof BattleMessagePane) callback.cancel();
    }

    @Inject(method = "renderListSeparators", at = @At("HEAD"), cancellable = true)
    private void wagyumon$noSeparators(GuiGraphics graphics, CallbackInfo callback) {
        if ((Object) this instanceof BattleMessagePane) callback.cancel();
    }
}
