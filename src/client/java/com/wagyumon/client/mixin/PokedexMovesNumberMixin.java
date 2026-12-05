package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.pokemon.Species;
import com.wagyumon.client.pokedex.DexNumbering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 도감 기술 탭 헤더의 번호 → {@link DexNumbering}. */
@Mixin(targets = "com.cobblemon.mod.common.client.gui.pokedex.widgets.MovesLearnsetWidget")
public abstract class PokedexMovesNumberMixin {
    @Redirect(method = "setLearnset", remap = false, at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false))
    private int wagyumon$movesNumber(Species species) {
        return DexNumbering.number(species);
    }
}
