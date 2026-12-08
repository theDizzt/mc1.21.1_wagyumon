package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.client.editor.EditorTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Slate buttons inside wagyumon editor screens; everywhere else the vanilla sprite is kept. */
@Mixin(AbstractButton.class)
abstract class EditorButtonThemeMixin {
    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"))
    private void wagyumon$themedSprite(GuiGraphics g, ResourceLocation sprite, int x, int y, int w, int h, Operation<Void> original) {
        if (!EditorTheme.active()) { original.call(g, sprite, x, y, w, h); return; }
        AbstractButton self = (AbstractButton) (Object) this;
        EditorTheme.button(g, x, y, w, h, self.active, self.isHovered(), self.isFocused(), self.getMessage().getString());
    }
}
