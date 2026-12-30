package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wagyumon.client.editor.EditorViewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(net.minecraft.client.gui.GuiGraphics.class)
public abstract class EditorGraphicsMixin {
    @ModifyExpressionValue(method = "applyScissor", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/Window;getGuiScale()D"))
    private double wagyumon$clipScale(double scale) {
        return EditorViewport.getRendering() == null ? scale : scale * EditorViewport.SCALE;
    }

    @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = {"guiWidth", "guiHeight"}, at = @At("RETURN"))
    private int wagyumon$tooltipBounds(int pixels) {
        return EditorViewport.size(EditorViewport.getRendering(), pixels);
    }
}
