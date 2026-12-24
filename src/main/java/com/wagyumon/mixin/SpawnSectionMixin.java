package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.wagyumon.feature.spawn.SpawnPopulation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
abstract class SpawnSectionMixin {
    @Inject(method = "onSectionChange(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void wagyumon$movePokemon(Entity entity, CallbackInfo ci) {
        if (entity instanceof PokemonEntity pokemon) SpawnPopulation.sectionChanged(pokemon);
    }
}
