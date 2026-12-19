package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.summary.widgets.screens.info.InfoWidget;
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

/** 포켓몬 요약 화면(정보 탭)의 도감 번호 → 회화 도감 순번. */
@Mixin(InfoWidget.class)
public abstract class SummaryInfoNumberMixin {
    @org.spongepowered.asm.mixin.Shadow(remap = false) @org.spongepowered.asm.mixin.Final
    private com.cobblemon.mod.common.pokemon.Pokemon pokemon;

    @org.spongepowered.asm.mixin.injection.ModifyArgs(method = "renderWidget", at = @At(
            value = "INVOKE", ordinal = 2, remap = false,
            target = "Lcom/cobblemon/mod/common/client/gui/summary/widgets/screens/info/InfoOneLineWidget;<init>"))
    private void wagyumon$capture(org.spongepowered.asm.mixin.injection.invoke.arg.Args args) {
        var record = com.wagyumon.client.party.CaptureDisplay.get(pokemon.getUuid());
        var font = net.minecraft.client.Minecraft.getInstance().font;
        String date = record.getDate().isEmpty() ? "포획" : record.getDate();
        if (!record.getTime().isEmpty()) date += " " + record.getTime();
        String place = record.getPlace().isEmpty() ? "기록 없음" : record.getPlace();
        int limit = Math.max(24, args.<Integer>get(2) - font.width(date) - 10);
        if (font.width(place) > limit) place = font.plainSubstrByWidth(place, limit - font.width("…")) + "…";
        args.set(4, net.minecraft.network.chat.Component.literal(date));
        args.set(5, net.minecraft.network.chat.Component.literal(place));
    }

    @Redirect(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false))
    private int wagyumon$summaryNumber(Species species) {
        wagyumon$species = species;
        return DexNumbering.number(species);
    }

    /** 바로 다음 번호 텍스트에 쓸 종. */
    @Unique private Species wagyumon$species;

    /**
     * 번호 앞에 도감 마크(◭ 본토 / ❖ 비경). 번호 문자열이 처음 text(String) 로 바뀌는 곳.
     * remap = false 라서 디스크립터 없이 이름만 쓴다 (배포 환경 크래시 방지).
     */
    @ModifyArg(method = "renderWidget", index = 0, at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/text/TextKt;text", ordinal = 0, remap = false),
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false)))
    private String wagyumon$mark(String number) {
        return wagyumon$species == null ? number : DexNumbering.mark(wagyumon$species) + number;
    }

    /** 번호를 4자리 대신 3자리로 채운다. */
    @ModifyConstant(method = "renderWidget", constant = @Constant(intValue = 4, ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lcom/cobblemon/mod/common/pokemon/Species;getNationalPokedexNumber()I", remap = false)))
    private int wagyumon$digits(int original) {
        return DexNumbering.DIGITS;
    }
}
