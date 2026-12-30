package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.wagyumon.client.editor.EditorViewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(net.minecraft.client.MouseHandler.class)
public abstract class EditorMouseMixin {
    @ModifyExpressionValue(method = {"onPress", "onScroll", "handleAccumulatedMovement"},
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;getGuiScaledWidth()I"))
    private int wagyumon$mouseWidth(int pixels) {
        return EditorViewport.size(net.minecraft.client.Minecraft.getInstance().screen, pixels);
    }

    @ModifyExpressionValue(method = {"onPress", "onScroll", "handleAccumulatedMovement"},
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;getGuiScaledHeight()I"))
    private int wagyumon$mouseHeight(int pixels) {
        return EditorViewport.size(net.minecraft.client.Minecraft.getInstance().screen, pixels);
    }
}
