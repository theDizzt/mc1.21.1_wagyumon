package com.wagyumon.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class SurvivalHudMixin {
    // This vanilla pass contains player hearts, armor, food and air bubbles.
    @Inject(method = "renderPlayerHealth", at = @At("HEAD"), cancellable = true)
    private void wagyumon$hideSurvivalGauges(GuiGraphics graphics, CallbackInfo ci) {
        var gameMode = Minecraft.getInstance().gameMode;
        if (gameMode != null && (gameMode.getPlayerMode() == GameType.SURVIVAL || gameMode.getPlayerMode() == GameType.ADVENTURE)) ci.cancel();
    }
}
