package com.wagyumon.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The experience bar shows the Wagyumon trainer level (server mirrors it into the vanilla XP fields),
 * so keep it (bar and level number) visible in creative too. Riding a jumpable mount still shows the jump meter.
 */
@Mixin(Gui.class)
public abstract class CreativeExperienceBarMixin {
    @Inject(method = "isExperienceBarVisible", at = @At("RETURN"), cancellable = true)
    private void wagyumon$showInCreative(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.gameMode == null || minecraft.player.jumpableVehicle() != null) return;
        if (minecraft.gameMode.getPlayerMode() == GameType.CREATIVE) cir.setReturnValue(true);
    }
}
