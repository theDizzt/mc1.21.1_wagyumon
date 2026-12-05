package com.wagyumon.client.mixin;

import com.wagyumon.client.font.SmoothGlyph;
import com.wagyumon.client.font.TextPixelGrid;
import com.wagyumon.client.font.WagyumonFonts;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Style;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * Align coverage text and its shadow together, leaving layout and bitmap fonts intact.
 */
@Mixin(Font.StringRenderOutput.class)
public abstract class FontPixelSnapMixin {
    @Unique
    private static final String RENDER_CHAR = "Lnet/minecraft/client/gui/Font;renderChar(Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;ZZFFFLorg/joml/Matrix4f;Lcom/mojang/blaze3d/vertex/VertexConsumer;FFFFI)V";

    @Shadow @Final private Matrix4f pose;
    @Shadow @Final private boolean dropShadow;
    @Shadow float x;
    @Shadow float y;
    @Unique private TextPixelGrid wagyumon$grid;
    @Unique private boolean wagyumon$smooth;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wagyumon$captureGrid(CallbackInfo callback) {
        wagyumon$grid = TextPixelGrid.capture(pose);
    }

    @Inject(method = "accept", at = @At("HEAD"))
    private void wagyumon$beginGlyph(int index, Style style, int codePoint, CallbackInfoReturnable<Boolean> callback) {
        // Spaces have no renderChar call, but still carry underline/strikethrough.
        var font = style.getFont();
        wagyumon$smooth = WagyumonFonts.REGULAR.equals(font) || WagyumonFonts.BOLD.equals(font) || WagyumonFonts.TITLE.equals(font)
                || (WagyumonFonts.active && Style.DEFAULT_FONT.equals(font));
    }

    @ModifyArgs(method = "accept", at = @At(value = "INVOKE", target = RENDER_CHAR))
    private void wagyumon$renderGlyph(Args args) {
        Object glyph = args.get(0);
        wagyumon$smooth = glyph instanceof SmoothGlyph smooth && smooth.wagyumon$isSmooth();
        if (!wagyumon$smooth || wagyumon$grid == null) return;

        // Both passes share the unshifted pen position. Rounding x + shadow
        // independently makes the shadow jump between adjacent physical pixels.
        args.set(4, wagyumon$grid.snapX(x) + (dropShadow ? wagyumon$grid.shadowX() : 0));
        args.set(5, wagyumon$grid.snapY(y) + (dropShadow ? wagyumon$grid.shadowY() : 0));
        if (dropShadow) args.set(11, (float) args.get(11) * TextPixelGrid.SHADOW_OPACITY);
    }

    @ModifyArgs(method = "accept", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/font/glyphs/BakedGlyph$Effect;<init>(FFFFFFFFF)V"))
    private void wagyumon$alignDecoration(Args args) {
        if (!wagyumon$smooth || wagyumon$grid == null) return;
        float vanillaOffset = dropShadow ? 1 : 0;
        float shadowX = dropShadow ? wagyumon$grid.shadowX() : 0;
        float shadowY = dropShadow ? wagyumon$grid.shadowY() : 0;
        // Snap shared segment boundaries, not segment widths, to avoid gaps.
        args.set(0, wagyumon$grid.snapX((float) args.get(0) - vanillaOffset) + shadowX);
        args.set(2, wagyumon$grid.snapX((float) args.get(2) - vanillaOffset) + shadowX);
        float top = wagyumon$grid.snapY((float) args.get(3) - vanillaOffset) + shadowY;
        float bottom = wagyumon$grid.snapY((float) args.get(1) - vanillaOffset) + shadowY;
        // A one-unit decoration can otherwise round to zero height in scaled chat.
        args.set(1, Math.max(bottom, top + 1 / wagyumon$grid.scaleY()));
        args.set(3, top);
        if (dropShadow) args.set(8, (float) args.get(8) * TextPixelGrid.SHADOW_OPACITY);
    }
}
