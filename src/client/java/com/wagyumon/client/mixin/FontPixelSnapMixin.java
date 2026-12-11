package com.wagyumon.client.mixin;

import com.wagyumon.client.font.SmoothGlyph;
import com.wagyumon.client.font.TextPixelGrid;
import com.wagyumon.client.font.WagyumonFonts;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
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
 * Align coverage text to the pixel grid and drop its shadow, leaving layout and bitmap fonts intact.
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
        wagyumon$smooth = WagyumonFonts.REGULAR.equals(font) || WagyumonFonts.BOLD.equals(font) || WagyumonFonts.BOLD_LARGE.equals(font) || WagyumonFonts.TITLE.equals(font)
                || WagyumonFonts.NUMBER.equals(font)
                || (WagyumonFonts.active && Style.DEFAULT_FONT.equals(font));
    }

    /** Smooth glyphs: snap to the pixel grid and skip the shadow pass unless {@link TextPixelGrid#forceShadow}. */
    @WrapOperation(method = "accept", at = @At(value = "INVOKE", target = RENDER_CHAR))
    private void wagyumon$renderGlyph(Font font, BakedGlyph glyph, boolean bold, boolean italic, float boldOffset,
            float x, float y, Matrix4f matrix, VertexConsumer buffer, float r, float g, float b, float a, int light,
            Operation<Void> original) {
        wagyumon$smooth = glyph instanceof SmoothGlyph smooth && smooth.wagyumon$isSmooth();
        if (!wagyumon$smooth || wagyumon$grid == null) {
            original.call(font, glyph, bold, italic, boldOffset, x, y, matrix, buffer, r, g, b, a, light);
            return;
        }
        if (dropShadow) {
            if (!TextPixelGrid.forceShadow) return;
            original.call(font, glyph, bold, italic, boldOffset, wagyumon$grid.snapX(this.x) + wagyumon$grid.shadowX(),
                    wagyumon$grid.snapY(this.y) + wagyumon$grid.shadowY(), matrix, buffer, r, g, b,
                    a * TextPixelGrid.SHADOW_OPACITY, light);
            return;
        }
        original.call(font, glyph, bold, italic, boldOffset, wagyumon$grid.snapX(this.x), wagyumon$grid.snapY(this.y),
                matrix, buffer, r, g, b, a, light);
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
        if (dropShadow) args.set(8, TextPixelGrid.forceShadow ? (float) args.get(8) * TextPixelGrid.SHADOW_OPACITY : 0f);
    }
}
