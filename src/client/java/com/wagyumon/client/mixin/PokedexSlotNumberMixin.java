package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.pokemon.Species;
import com.wagyumon.client.pokedex.DexNumbering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 도감 목록 칸의 번호: 지역 도감에서는 그 도감의 순번, 전국 도감에서는 전국 번호. */
@Mixin(targets = "com.cobblemon.mod.common.client.gui.pokedex.widgets.PokemonSlotWidget$Companion")
public abstract class PokedexSlotNumberMixin {
    @Redirect(method = "render", remap = false, at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false))
    private int wagyumon$slotNumber(Species species) {
        return DexNumbering.number(species);
    }
}
