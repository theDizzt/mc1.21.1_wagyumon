package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.wagyumon.client.PokemonLights;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.BlockLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockLightEngine.class)
public abstract class PokemonLightMixin {
    @ModifyReturnValue(method = "getEmission", at = @At("RETURN"))
    private int wagyumon$companionLight(int original, long pos, BlockState state) {
        return Math.max(original, PokemonLights.emission(this, pos));
    }
}
