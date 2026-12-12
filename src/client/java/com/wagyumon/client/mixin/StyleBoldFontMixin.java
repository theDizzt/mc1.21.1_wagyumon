package com.wagyumon.client.mixin;

import com.wagyumon.client.font.WagyumonFonts;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 굵은 글씨(§l, ChatFormatting.BOLD) 처리.
 *
 * 바닐라 굵게는 같은 글리프를 1픽셀 옆에 한 번 더 찍는 가짜 볼드라, 매끈한 TTF 에서는 글자가 두 개 겹쳐 보인다.
 * - 굵은 글꼴이 있는 글꼴: 기본 글꼴·uniform(Wagyumon 글꼴 팩이 맡고 있을 때)과 wagyumon:regular 는
 *   wagyumon:bold(진짜 굵은 글꼴)로 바꿔 그린다.
 * - 굵은 글꼴이 없는 글꼴(wagyumon:number·tag·title 등 다른 글꼴): 굵게를 무시하고 보통 굵기로 그린다.
 * - 글꼴 팩이 꺼져 있을 때의 기본 글꼴(바닐라 픽셀 글꼴)만 바닐라 굵게를 그대로 쓴다.
 * 렌더링과 폭 계산이 모두 isBold 를 보므로 둘이 어긋나지 않는다.
 */
@Mixin(Style.class)
public abstract class StyleBoldFontMixin {
    @Shadow @Final @Nullable Boolean bold;
    @Shadow @Final @Nullable ResourceLocation font;

    /** Cobblemon 도감 등의 큰 제목 글꼴. Wagyumon 글꼴 팩이 이것도 Wagyumon Sans 로 바꾼다. */
    @Unique
    private static final ResourceLocation WAGYUMON$UNIFORM = ResourceLocation.withDefaultNamespace("uniform");

    /** 기본 글꼴(또는 uniform)인가. */
    @Unique
    private boolean wagyumon$defaultFont() {
        return font == null || Style.DEFAULT_FONT.equals(font) || WAGYUMON$UNIFORM.equals(font);
    }

    /** 굵게일 때 진짜 굵은 글꼴로 바꿀 수 있는 글꼴인가. */
    @Unique
    private boolean wagyumon$realBold() {
        return Boolean.TRUE.equals(bold)
                && ((WagyumonFonts.active && wagyumon$defaultFont()) || WagyumonFonts.REGULAR.equals(font));
    }

    @Inject(method = "getFont", at = @At("HEAD"), cancellable = true)
    private void wagyumon$boldFont(CallbackInfoReturnable<ResourceLocation> callback) {
        if (wagyumon$realBold()) callback.setReturnValue(WagyumonFonts.BOLD);
    }

    /** 가짜 볼드는 글꼴 팩이 꺼졌을 때의 바닐라 기본 글꼴에만 남긴다. */
    @Inject(method = "isBold", at = @At("HEAD"), cancellable = true)
    private void wagyumon$noFakeBold(CallbackInfoReturnable<Boolean> callback) {
        if (Boolean.TRUE.equals(bold) && (WagyumonFonts.active || !wagyumon$defaultFont())) callback.setReturnValue(false);
    }
}
