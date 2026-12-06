package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.widgets.BattleMessagePane;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.client.battle.BattleHud;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 배틀 로그 한 줄: 글자 0.8배. */
@Mixin(BattleMessagePane.BattleMessageLine.class)
public abstract class BattleMessageLineMixin {
    /** drawScaledText 의 scaleX/scaleY (4·5번째 매개변수) 기본값 비트. */
    private static final int SCALE_DEFAULT_BITS = (1 << 4) | (1 << 5);

    @WrapOperation(method = "render", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/cobblemon/mod/common/client/render/RenderHelperKt;drawScaledText$default"))
    private void wagyumon$small(GuiGraphics graphics, FormattedCharSequence text, Number x, Number y, float scaleX,
            float scaleY, Number opacity, int colour, boolean centered, boolean shadow, int mask, Object marker,
            Operation<Void> original) {
        float s = BattleHud.LOG_TEXT_SCALE;
        original.call(graphics, text, x, y.floatValue() + 1f, s, s, opacity, colour, centered, shadow,
                mask & ~SCALE_DEFAULT_BITS, marker);
    }
}
