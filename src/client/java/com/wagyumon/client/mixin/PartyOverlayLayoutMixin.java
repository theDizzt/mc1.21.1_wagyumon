package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.PartyOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(PartyOverlay.class)
public abstract class PartyOverlayLayoutMixin {
    private static final String DRAW_TEXT =
            "Lcom/cobblemon/mod/common/client/render/RenderHelperKt;drawScaledText$default";

    // The two labels preceding the nickname are "Lv." and the animated level number.
    @ModifyArgs(method = "render", require = 2, allow = 2,
            slice = @Slice(to = @At(value = "INVOKE", remap = false,
                    target = "Lcom/cobblemon/mod/common/pokemon/Pokemon;getDisplayName$default")),
            at = @At(value = "INVOKE", remap = false, target = DRAW_TEXT))
    private void wagyumon$alignLevel(Args args) {
        Number centerX = args.get(3);
        args.set(3, centerX.floatValue() - 4f); // Same left inset as the name strip (2.5 GUI units).
        args.set(9, false);
    }

    @ModifyArgs(method = "render", at = @At(value = "INVOKE", ordinal = 2, remap = false, target = DRAW_TEXT))
    private void wagyumon$fitPartyName(Args args) {
        MutableComponent name = args.get(2);
        float scale = args.get(5);
        // The name starts at x+2.5 and the gender icon at x+40. Leave a gap before the icon.
        int limit = (int) (36f / scale);
        Font font = Minecraft.getInstance().font;
        if (font.width(name) <= limit) return;

        MutableComponent ellipsis = Component.literal("…").setStyle(name.getStyle());
        FormattedText prefix = font.substrByWidth(name, limit - font.width(ellipsis));
        MutableComponent fitted = Component.empty();
        prefix.visit((style, text) -> {
            fitted.append(Component.literal(text).setStyle(style));
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        args.set(2, fitted.append(ellipsis));
    }
}
