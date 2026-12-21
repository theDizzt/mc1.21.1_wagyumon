package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wagyumon.client.battle.BattleTheme;
import com.wagyumon.client.battle.BattleEffectiveness;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 기술 버튼: 타입색 판 텍스처 대신 와규몬 판 (왼쪽 띠·호버 테두리에 타입색). 타입·분류 아이콘과 글자는 원래대로. */
@Mixin(BattleMoveSelection.MoveTile.class)
public abstract class BattleMoveTileMixin {
    private static final String BLITK = "Lcom/cobblemon/mod/common/api/gui/GuiUtilsKt;blitk$default";

    @WrapOperation(method = "render", remap = false, at = @At(value = "INVOKE", ordinal = 0, remap = false, target = BLITK))
    private void wagyumon$tile(PoseStack pose, ResourceLocation texture, Number x, Number y, Number height, Number width,
            Number u, Number v, Number textureWidth, Number textureHeight, Number blitOffset, Number red, Number green,
            Number blue, Number alpha, boolean blend, float scale, int mask, Object marker, Operation<Void> original,
            @Local(argsOnly = true) GuiGraphics graphics) {
        float a = (mask & (1 << 14)) != 0 || alpha == null ? 1f : alpha.floatValue();
        boolean hover = v != null && (mask & (1 << 7)) == 0 && v.floatValue() > 0f;
        int accent = channel(red, mask, 11) << 16 | channel(green, mask, 12) << 8 | channel(blue, mask, 13);
        BattleTheme.INSTANCE.panel(graphics, x.intValue(), y.intValue(), width.intValue(), height.intValue(), accent, a, hover, true);
        BattleEffectiveness.draw(graphics, (BattleMoveSelection.MoveTile) (Object) this, x.floatValue(), y.floatValue(), a);
    }

    @WrapOperation(method = "render", remap = false, at = @At(value = "INVOKE", ordinal = 1, remap = false, target = BLITK))
    private void wagyumon$overlay(PoseStack pose, ResourceLocation texture, Number x, Number y, Number height, Number width,
            Number u, Number v, Number textureWidth, Number textureHeight, Number blitOffset, Number red, Number green,
            Number blue, Number alpha, boolean blend, float scale, int mask, Object marker, Operation<Void> original) {
        // 원래 판 위 무늬: 그리지 않는다.
    }

    private static int channel(Number value, int mask, int index) {
        if ((mask & (1 << index)) != 0 || value == null) return 255;
        return Math.max(0, Math.min(255, Math.round(value.floatValue() * 255f)));
    }
}
