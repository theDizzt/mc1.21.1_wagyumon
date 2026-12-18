package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.PartyOverlay;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wagyumon.client.party.PartyHudScale;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.activestate.SentOutState;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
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
    @WrapMethod(method = "render")
    private void wagyumon$scaleHud(GuiGraphics graphics, DeltaTracker ticks, Operation<Void> original) {
        float scale = PartyHudScale.factor();
        if (scale == 1f) {
            original.call(graphics, ticks);
            return;
        }
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(0f, wagyumon$verticalOffset(scale), 0f);
            pose.scale(scale, scale, 1f);
            original.call(graphics, ticks);
        } finally {
            pose.popPose();
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private static float wagyumon$verticalOffset(float scale) {
        return (Minecraft.getInstance().getWindow().getGuiScaledHeight() / 2) * (1f - scale);
    }

    // 1.21.1 scissor rectangles are in absolute GUI coordinates and ignore the pose stack.
    @ModifyArgs(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;enableScissor(IIII)V"))
    private void wagyumon$scalePortraitClip(Args args) {
        float scale = PartyHudScale.factor();
        if (scale == 1f) return;
        float offset = wagyumon$verticalOffset(scale);
        args.set(0, (int) Math.floor(args.<Integer>get(0) * scale));
        args.set(1, (int) Math.floor(args.<Integer>get(1) * scale + offset));
        args.set(2, (int) Math.ceil(args.<Integer>get(2) * scale));
        args.set(3, (int) Math.ceil(args.<Integer>get(3) * scale + offset));
    }

    // Cobblemon 1.8.4 draws the portrait before the slot, then the labels and vertical HP gauge.
    @Inject(method = "render", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/cobblemon/mod/common/pokemon/Pokemon;getCurrentHealth()I"))
    private void wagyumon$decorate(GuiGraphics g, DeltaTracker ticks, CallbackInfo ci,
            @Local(index = 21) Pokemon pokemon, @Local(index = 5) int panelX,
            @Local(index = 24) int offset, @Local(index = 26) int y) {
        int x = panelX + offset;
        boolean selected = offset != 0;
        boolean faint = pokemon.isFainted();
        int accent = selected ? 0xFF64FFE0 : 0xFF476680;
        int hp = pokemon.getCurrentHealth();
        int max = Math.max(1, pokemon.getMaxHealth());
        int color = hp * 5 <= max ? 0xFFFF626C : hp * 2 <= max ? 0xFFFFC451 : 0xFF54E4AE;
        g.fill(x, y + 1, x + 2, y + 29, accent);
        if (selected) {
            g.fill(x + 2, y, x + 44, y + 1, accent);
            g.fill(x - 4, y + 12, x, y + 18, accent);
        }
        if (faint) g.fill(x + 22, y + 2, x + 43, y + 23, 0xB2222935);
        if (pokemon.getShiny()) {
            int gold = 0xFFFFDA61;
            g.fill(x + 24, y + 4, x + 25, y + 11, gold);
            g.fill(x + 21, y + 7, x + 28, y + 8, gold);
            g.fill(x + 23, y + 6, x + 26, y + 9, 0xFFFFF1AD);
        }
        if (pokemon.getState() instanceof SentOutState)
            g.fill(x + 32, y + 21, x + 42, y + 23, 0xFF57CAFF);
        g.fill(x + 1, y + 29, x + 44, y + 32, 0xFF111D2B);
        if (hp > 0) g.fill(x + 2, y + 30, x + 2 + Math.max(1, Math.round(41f * hp / max)), y + 31, color);
    }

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
