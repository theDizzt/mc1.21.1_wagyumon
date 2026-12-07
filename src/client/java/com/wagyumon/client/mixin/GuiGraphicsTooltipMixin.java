package com.wagyumon.client.mixin;

import com.wagyumon.client.battle.MoveTooltipBlock;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphics.class)
abstract class GuiGraphicsTooltipMixin {
    @Inject(method = "renderComponentTooltip(Lnet/minecraft/client/gui/Font;Ljava/util/List;II)V", at = @At("HEAD"), cancellable = true)
    private void wagyumon$noMoveTooltip(Font font, List<Component> lines, int x, int y, CallbackInfo ci) {
        if (MoveTooltipBlock.active) ci.cancel();
    }
}
