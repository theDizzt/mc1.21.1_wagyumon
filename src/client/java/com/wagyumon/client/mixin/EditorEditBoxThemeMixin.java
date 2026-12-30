package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.client.editor.EditorTheme;
import com.wagyumon.client.editor.LightTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Dark-teal text boxes inside wagyumon editor screens (white boxes with dark text in a LightEditor screen). */
@Mixin(EditBox.class)
abstract class EditorEditBoxThemeMixin {
    @Shadow private int textColor;

    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"))
    private void wagyumon$themedSprite(GuiGraphics g, ResourceLocation sprite, int x, int y, int w, int h, Operation<Void> original) {
        if (!EditorTheme.active()) { original.call(g, sprite, x, y, w, h); return; }
        EditBox box = (EditBox) (Object) this;
        EditorTheme.field(g, x, y, w, h, box.isFocused(), box.getMessage().getString());
    }

    /** The default light-gray text would vanish on a white box. */
    @Inject(method = "renderWidget", at = @At("HEAD"))
    private void wagyumon$darkText(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (LightTheme.active() && textColor == EditBox.DEFAULT_TEXT_COLOR) textColor = LightTheme.TEXT;
    }
}
