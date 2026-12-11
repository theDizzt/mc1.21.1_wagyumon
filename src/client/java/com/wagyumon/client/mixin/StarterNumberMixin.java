package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.startselection.StarterSelectionScreen;
import com.cobblemon.mod.common.pokemon.Species;
import com.wagyumon.client.pokedex.DexNumbering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;

/** 스타팅 선택 화면의 도감 번호 → 회화 도감 순번. */
@Mixin(StarterSelectionScreen.class)
public abstract class StarterNumberMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false))
    private int wagyumon$starterNumber(Species species) {
        wagyumon$species = species;
        return DexNumbering.number(species);
    }

    /** 바로 다음 번호 텍스트에 쓸 종. */
    @Unique private Species wagyumon$species;

    /**
     * 번호 앞에 도감 마크(◭ 본토 / ❖ 비경). 번호 문자열이 처음 text(String) 로 바뀌는 곳.
     * remap = false 라서 디스크립터 없이 이름만 쓴다 (배포 환경 크래시 방지).
     */
    @ModifyArg(method = "render", index = 0, at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/text/TextKt;text", ordinal = 0, remap = false),
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false)))
    private String wagyumon$mark(String number) {
        return wagyumon$species == null ? number : DexNumbering.mark(wagyumon$species) + number;
    }

    /** 번호를 4자리 대신 3자리로 채운다. */
    @ModifyConstant(method = "render", constant = @Constant(intValue = 4, ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false)))
    private int wagyumon$digits(int original) {
        return DexNumbering.DIGITS;
    }
}
