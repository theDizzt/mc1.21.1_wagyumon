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
 * 굵은 글씨(§l, ChatFormatting.BOLD)를 진짜 굵은 폰트로 그린다.
 *
 * 바닐라 굵게는 같은 글리프를 1픽셀 옆에 한 번 더 찍는 가짜 볼드라, 매끈한 TTF 에서는 번져 보인다.
 * Wagyumon 글꼴 팩이 기본 글꼴을 맡고 있을 때만, 기본 글꼴의 굵은 텍스트를 wagyumon:bold(wght 800)로 바꾸고
 * 가짜 볼드(렌더링과 폭 계산 모두)를 끈다. 다른 폰트를 지정한 텍스트는 그대로 둔다.
 */
@Mixin(Style.class)
public abstract class StyleBoldFontMixin {
    @Shadow @Final @Nullable Boolean bold;
    @Shadow @Final @Nullable ResourceLocation font;

    /** Cobblemon 도감 등의 큰 제목 글꼴. Wagyumon 글꼴 팩이 이것도 Wagyumon Sans 로 바꾼다. */
    @Unique
    private static final ResourceLocation WAGYUMON$UNIFORM = ResourceLocation.withDefaultNamespace("uniform");

    @Unique
    private boolean wagyumon$realBold() {
        return WagyumonFonts.active
                && Boolean.TRUE.equals(bold)
                && (font == null || Style.DEFAULT_FONT.equals(font) || WAGYUMON$UNIFORM.equals(font));
    }

    @Inject(method = "getFont", at = @At("HEAD"), cancellable = true)
    private void wagyumon$boldFont(CallbackInfoReturnable<ResourceLocation> callback) {
        if (wagyumon$realBold()) callback.setReturnValue(WagyumonFonts.BOLD);
    }

    @Inject(method = "isBold", at = @At("HEAD"), cancellable = true)
    private void wagyumon$noFakeBold(CallbackInfoReturnable<Boolean> callback) {
        if (wagyumon$realBold()) callback.setReturnValue(false);
    }
}
