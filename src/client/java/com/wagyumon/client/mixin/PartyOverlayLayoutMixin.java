package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.PartyOverlay;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.wagyumon.client.party.PartyHudScale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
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
}
