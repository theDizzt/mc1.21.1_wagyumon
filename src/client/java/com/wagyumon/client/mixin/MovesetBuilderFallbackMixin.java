package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.CobblemonMovesetBuilders;
import com.cobblemon.mod.common.api.moves.MovesetBuilder;
import com.wagyumon.client.compat.MovesetBuilderFallback;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Moveset builders are server data and never synced, so on a dedicated-server client the map is empty and any
 * client-side {@code PokemonProperties.create()} (Move Inspector's effectiveness line does one per frame) throws
 * "Unknown MovesetBuilder id: cobblemon:wild". Fill a missing id from the copy bundled in the Cobblemon jar.
 * Cobblemon's own method: owner;name only, remap=false.
 */
@Mixin(value = CobblemonMovesetBuilders.class, remap = false)
abstract class MovesetBuilderFallbackMixin {
    @Inject(method = "getOrThrow", at = @At("HEAD"))
    private void wagyumon$fillMissing(ResourceLocation id, CallbackInfoReturnable<MovesetBuilder> cir) {
        MovesetBuilderFallback.fill(id);
    }
}
