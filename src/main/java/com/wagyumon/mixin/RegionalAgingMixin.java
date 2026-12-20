package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.pokemon.CobblemonAgingDespawner;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.wagyumon.feature.spawn.RegionSpawnModule;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CobblemonAgingDespawner.class, remap = false)
public abstract class RegionalAgingMixin {
    @Inject(method = "shouldDespawn", at = @At("RETURN"), cancellable = true)
    private void wagyumon$protectNearby(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && entity instanceof PokemonEntity pokemon
                && RegionSpawnModule.protectFromAging(pokemon)) result.setReturnValue(false);
    }
}
