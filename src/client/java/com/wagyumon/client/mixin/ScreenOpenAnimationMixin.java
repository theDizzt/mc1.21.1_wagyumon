package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.client.editor.ScreenOpenAnimation;
import com.wagyumon.client.editor.EditorViewport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Opening animation for Wagyumon screens (ScreenOpenAnimation). Vanilla target, remapped through the refmap. */
@Mixin(GameRenderer.class)
public abstract class ScreenOpenAnimationMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;renderWithTooltip(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private void wagyumon$openAnimation(Screen screen, GuiGraphics graphics, int mouseX, int mouseY, float partialTick,
            Operation<Void> original) {
        if (!EditorViewport.enabled(screen)) {
            ScreenOpenAnimation.INSTANCE.render(screen, graphics, () -> original.call(screen, graphics, mouseX, mouseY, partialTick));
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int x = (int) (mc.mouseHandler.xpos() * screen.width / mc.getWindow().getScreenWidth());
        int y = (int) (mc.mouseHandler.ypos() * screen.height / mc.getWindow().getScreenHeight());
        graphics.pose().pushPose();
        EditorViewport.setRendering((EditorViewport) screen);
        try {
            graphics.pose().scale(EditorViewport.SCALE, EditorViewport.SCALE, 1f);
            ScreenOpenAnimation.INSTANCE.render(screen, graphics, () -> original.call(screen, graphics, x, y, partialTick));
        } finally {
            EditorViewport.setRendering(null);
            graphics.pose().popPose();
        }
    }
}
