package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.summary.widgets.screens.info.InfoWidget;
import com.cobblemon.mod.common.pokemon.Species;
import com.wagyumon.client.pokedex.DexNumbering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;

/** 포켓몬 요약 화면(정보 탭)의 도감 번호 → 회화 도감 순번. */
@Mixin(InfoWidget.class)
public abstract class SummaryInfoNumberMixin {
    @Redirect(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false))
    private int wagyumon$summaryNumber(Species species) {
        return DexNumbering.number(species);
    }

    /** 번호를 4자리 대신 3자리로 채운다. */
    @ModifyConstant(method = "renderWidget", constant = @Constant(intValue = 4, ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false)))
    private int wagyumon$digits(int original) {
        return DexNumbering.DIGITS;
    }
}
