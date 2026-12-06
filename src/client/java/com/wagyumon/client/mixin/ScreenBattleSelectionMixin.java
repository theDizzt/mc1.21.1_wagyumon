package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.BattleGUI;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.client.battle.BattleHud;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 배틀 화면의 행동·기술 선택을 오른쪽 아래로 옮겨 그린다 (클릭 좌표는 BattleActionSelectionMixin). */
@Mixin(Screen.class)
public abstract class ScreenBattleSelectionMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/Renderable;render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private void wagyumon$shiftSelection(Renderable renderable, GuiGraphics graphics, int mouseX, int mouseY, float delta,
            Operation<Void> original) {
        int dx = (Object) this instanceof BattleGUI ? BattleHud.selectionOffset(renderable) : 0;
        if (dx == 0) {
            original.call(renderable, graphics, mouseX, mouseY, delta);
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(dx, 0, 0);
        original.call(renderable, graphics, mouseX - dx, mouseY, delta);
        graphics.pose().popPose();
    }
}
