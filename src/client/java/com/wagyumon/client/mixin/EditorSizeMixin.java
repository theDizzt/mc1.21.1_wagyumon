package com.wagyumon.client.mixin;

import com.wagyumon.client.editor.EditorViewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(net.minecraft.client.gui.screens.Screen.class)
public abstract class EditorSizeMixin {
    @org.spongepowered.asm.mixin.injection.ModifyVariable(
            method = {"init(Lnet/minecraft/client/Minecraft;II)V", "resize"},
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int wagyumon$editorWidth(int pixels) {
        return EditorViewport.size(this, pixels);
    }

    @org.spongepowered.asm.mixin.injection.ModifyVariable(
            method = {"init(Lnet/minecraft/client/Minecraft;II)V", "resize"},
            at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int wagyumon$editorHeight(int pixels) {
        return EditorViewport.size(this, pixels);
    }
}
