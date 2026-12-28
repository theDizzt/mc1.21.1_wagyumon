package com.wagyumon.mixin;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.entity.pokemon.ai.sensors.AlphaLevelMatchingSensor;
import com.wagyumon.feature.spawn.WildBoss;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AlphaLevelMatchingSensor.Companion.class, remap = false)
public abstract class WildBossLevelMixin {
    @Inject(method = "applyLevelMatching", at = @At("HEAD"), cancellable = true)
    private void wagyumon$keepSpawnLevel(PokemonEntity entity, ServerPlayer player, CallbackInfo ci) {
        var pokemon = entity.getPokemon();
        if (pokemon.isWild() && pokemon.getPersistentData().contains(WildBoss.FIXED_LEVEL)) ci.cancel();
    }
}
