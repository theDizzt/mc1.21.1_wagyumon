package com.wagyumon.client.mixin;

import com.wagyumon.feature.water.WaterEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shows the invisible waterfall mist emitter with a block marker, exactly like a held barrier. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMarkerMixin {
    @Inject(method = "getMarkerParticleTarget", at = @At("RETURN"), cancellable = true)
    private void wagyumon$markWaterEffects(CallbackInfoReturnable<Block> cir) {
        if (cir.getReturnValue() != null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.gameMode == null || minecraft.gameMode.getPlayerMode() != GameType.CREATIVE) return;
        if (minecraft.player.getMainHandItem().is(WaterEffects.WATERFALL.asItem())) cir.setReturnValue(WaterEffects.WATERFALL);
    }
}
