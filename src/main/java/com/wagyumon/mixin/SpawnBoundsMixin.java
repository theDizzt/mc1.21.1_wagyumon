package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.wagyumon.feature.spawn.SpawnPopulation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class SpawnBoundsMixin {
    // Ordinary movement needs no index update here. Section transitions are handled separately.
    @Inject(method = "setBoundingBox", at = @At("RETURN"))
    private void wagyumon$checkLargePokemon(AABB box, CallbackInfo ci) {
        if (!((Object) this instanceof PokemonEntity pokemon)) return;
        if ((pokemon.getX() - box.minX > 16 || box.maxX - pokemon.getX() > 16 ||
             pokemon.getZ() - box.minZ > 16 || box.maxZ - pokemon.getZ() > 16)
                && pokemon.level() instanceof net.minecraft.server.level.ServerLevel) {
            SpawnPopulation.oversized(pokemon);
        }
    }
}
