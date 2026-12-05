package com.wagyumon.client.mixin;

import com.mojang.blaze3d.font.SheetGlyphInfo;
import com.mojang.blaze3d.platform.NativeImage;
import com.wagyumon.client.font.PaddedGlyph;
import com.wagyumon.client.font.SmoothGlyph;
import net.minecraft.client.gui.font.FontTexture;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 오버샘플된 흑백(TTF) 글리프 아틀라스를 선형 필터링해서, 축소될 때 안티에일리어싱된 가장자리를 보존한다.
 * 바닐라는 nearest 필터라 oversample 된 TTF 가 계단처럼 깨져 보인다. (GunGang 모드에서 이식)
 * 비트맵 폰트(컬러 아틀라스)와 oversample 1 인 폰트(unifont)는 건드리지 않는다.
 */
@Mixin(FontTexture.class)
public abstract class FontTextureMixin extends AbstractTexture {
    @Shadow @Final private boolean colored;

    @Unique
    private boolean wagyumon$smooth;

    @Unique
    private boolean wagyumon$hasGlyphs;

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void wagyumon$separateFiltering(SheetGlyphInfo glyph, CallbackInfoReturnable<BakedGlyph> callback) {
        boolean smooth = !glyph.isColored() && glyph.getOversample() > 1.0f;
        // Filtering belongs to the whole texture. Keep bitmap fallbacks separate,
        // regardless of which glyph was requested first.
        if (wagyumon$hasGlyphs && smooth != wagyumon$smooth) callback.setReturnValue(null);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wagyumon$clear(CallbackInfo callback) {
        // 새 GL 텍스처에는 이전 아틀라스 같은 쓰레기 값이 남아 있을 수 있다.
        // 선형 필터링은 글리프 사이 틈도 읽으므로, 그대로 두면 글자 주변에 가는 선이 보인다.
        NativeImage empty = new NativeImage(colored ? NativeImage.Format.RGBA : NativeImage.Format.LUMINANCE, 256, 256, true);
        bind();
        empty.upload(0, 0, 0, 0, 0, 256, 256, false, true);
    }

    @ModifyVariable(method = "add", at = @At("HEAD"), argsOnly = true)
    private SheetGlyphInfo wagyumon$pad(SheetGlyphInfo glyph) {
        return PaddedGlyph.wanted(glyph) ? new PaddedGlyph(glyph) : glyph;
    }

    @Inject(method = "add", at = @At("RETURN"))
    private void wagyumon$filterGlyph(SheetGlyphInfo glyph, CallbackInfoReturnable<BakedGlyph> callback) {
        if (callback.getReturnValue() == null) return;
        wagyumon$hasGlyphs = true;
        wagyumon$smooth = !glyph.isColored() && glyph.getOversample() > 1.0f;
        ((SmoothGlyph) callback.getReturnValue()).wagyumon$setSmooth(wagyumon$smooth);
        // NativeImage.upload 가 글리프를 올릴 때마다 필터를 초기화한다.
        if (wagyumon$smooth) setFilter(true, false);
    }

    @Override
    public void setFilter(boolean blur, boolean mipmap) {
        // 텍스트 렌더 상태는 아틀라스를 바인딩할 때마다 nearest 를 다시 요청한다.
        // 폰트 아틀라스에는 밉맵이 없으므로 고해상도 커버리지를 선형으로 유지한다.
        super.setFilter(wagyumon$smooth || blur, !wagyumon$smooth && mipmap);
    }
}
