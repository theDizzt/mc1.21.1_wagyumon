package com.wagyumon.client.mixin;

import com.wagyumon.client.editor.LightTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Light (dex-style) editor screens: text written for the old dark theme (alpha-less 0xFFFFFF, §e, §a …) is
 * recoloured so it stays readable on white, and drop shadows are turned off. Colours given with an explicit
 * 0xFF alpha are left alone. Other screens and tooltips (drawn by the font directly) are unaffected.
 */
@Mixin(GuiGraphics.class)
abstract class LightEditorTextMixin {
    @Unique private boolean wagyumon$inLight;

    @Shadow public abstract int drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow);

    @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I", at = @At("HEAD"), cancellable = true)
    private void wagyumon$lightString(Font font, String text, int x, int y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
        if (text == null || wagyumon$inLight || !LightTheme.active()) return;
        FormattedCharSequence seq = sink -> StringDecomposer.iterateFormatted(text, Style.EMPTY, sink);
        cir.setReturnValue(drawString(font, seq, x, y, color, shadow));
    }

    @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)I", at = @At("HEAD"), cancellable = true)
    private void wagyumon$lightSequence(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
        if (wagyumon$inLight || !LightTheme.active()) return;
        FormattedCharSequence recoloured = sink -> text.accept((index, style, codePoint) -> sink.accept(index, LightTheme.inkStyle(style), codePoint));
        wagyumon$inLight = true;
        try {
            cir.setReturnValue(drawString(font, recoloured, x, y, LightTheme.inkBase(color), false));
        } finally {
            wagyumon$inLight = false;
        }
    }
}
