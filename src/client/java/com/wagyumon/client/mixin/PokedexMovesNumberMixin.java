package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.pokemon.Species;
import com.wagyumon.client.pokedex.DexNumbering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.Unique;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.network.chat.MutableComponent;

/** 도감 기술 탭 헤더의 번호 → {@link DexNumbering}. */
@Mixin(targets = "com.cobblemon.mod.common.client.gui.pokedex.widgets.MovesLearnsetWidget")
public abstract class PokedexMovesNumberMixin {
    @Unique private static final String PAD = "Lkotlin/text/StringsKt;padStart(Ljava/lang/String;IC)Ljava/lang/String;";
    @Unique private static final String TEXT = "Lcom/cobblemon/mod/common/api/text/TextKt;text(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;";

    /** 바로 다음 번호 텍스트에 쓸 종 (getNationalPokedexNumber 가로채기에서 받아 둔다). */
    @Unique private Species wagyumon$species;

    @Redirect(method = "setLearnset", remap = false, at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false))
    private int wagyumon$number(Species species) {
        wagyumon$species = species;
        return DexNumbering.number(species);
    }

    /** 4자리 → 3자리, 부록 도감(B) 순번은 노란색. */
    @ModifyExpressionValue(method = "setLearnset", remap = false,
            at = @At(value = "INVOKE", target = TEXT, ordinal = 0, remap = false),
            slice = @Slice(from = @At(value = "INVOKE", target = PAD, remap = false)))
    private MutableComponent wagyumon$label(MutableComponent original) {
        return wagyumon$species == null ? original : DexNumbering.label(wagyumon$species);
    }
}
