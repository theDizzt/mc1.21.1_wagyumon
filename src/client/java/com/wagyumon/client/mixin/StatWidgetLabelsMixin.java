package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.summary.widgets.screens.stats.StatWidget;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wagyumon.client.summary.StatLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** 요약 화면 능력치 그래프 라벨을 키우고 그림자를 넣는다. 배치는 {@link StatLabels}. */
@Mixin(StatWidget.class)
public abstract class StatWidgetLabelsMixin {
    /** drawScaledText 의 shadow (10번째 매개변수) 기본값 비트. */
    @Unique private static final int SHADOW_DEFAULT_BIT = 1 << 10;
    /** 변화 아이콘은 라벨 꼭짓점보다 4.5 위에 그려진다. */
    @Unique private static final double ICON_ABOVE = 4.5;
    @Unique private static final float ICON_SCALE = 0.5f;

    @Shadow(remap = false) @Final private List<String> statOptions;
    @Shadow(remap = false) public abstract int getStatTabIndex();

    @Unique
    private boolean wagyumon$evTab() {
        int index = getStatTabIndex();
        return index >= 0 && index < statOptions.size() && "evs".equals(statOptions.get(index));
    }

    @WrapOperation(method = "renderPolygonLabels", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lcom/cobblemon/mod/common/client/render/RenderHelperKt;drawScaledText$default"))
    private void wagyumon$label(GuiGraphics graphics, ResourceLocation font, MutableComponent text, Number x, Number y,
            float scale, Number opacity, int maxWidth, int colour, boolean centered, boolean shadow, Integer mouseX,
            Integer mouseY, int mask, Object marker, Operation<Void> original, @Local(argsOnly = true) double offset) {
        AbstractWidget widget = (AbstractWidget) (Object) this;
        double vy = y.doubleValue() - widget.getY() - offset;
        int row = (int) Math.round(offset / StatLabels.COBBLEMON_ROW);
        double newY = widget.getY() + StatLabels.INSTANCE.rowY(vy, wagyumon$evTab(), row);
        double width = Minecraft.getInstance().font.width(text) * StatLabels.SCALE;
        double newX = widget.getX() + StatLabels.INSTANCE.clampCenter(x.doubleValue() - widget.getX(), width);
        original.call(graphics, font, text, newX, newY, StatLabels.SCALE, opacity, maxWidth, colour, centered, true,
                mouseX, mouseY, mask & ~SHADOW_DEFAULT_BIT, marker);
    }

    /** 성격 보정 화살표를 옮겨진 라벨 위로 따라 올린다 (좌표는 0.5배로 나눠진 값). */
    @WrapOperation(method = "renderModifiedStatIcon", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lcom/cobblemon/mod/common/api/gui/GuiUtilsKt;blitk$default"))
    private void wagyumon$icon(PoseStack pose, ResourceLocation texture, Number x, Number y, Number height, Number width,
            Number u, Number v, Number textureWidth, Number textureHeight, Number blitOffset, Number red, Number green,
            Number blue, Number alpha, boolean blend, float scale, int mask, Object marker, Operation<Void> original) {
        AbstractWidget widget = (AbstractWidget) (Object) this;
        double vy = y.doubleValue() * ICON_SCALE - widget.getY() + ICON_ABOVE;
        double newY = y.doubleValue() + StatLabels.INSTANCE.shift(vy, wagyumon$evTab()) / ICON_SCALE;
        original.call(pose, texture, x, newY, height, width, u, v, textureWidth, textureHeight, blitOffset, red, green,
                blue, alpha, blend, scale, mask, marker);
    }
}
