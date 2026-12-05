package com.wagyumon.client.mixin;

import com.wagyumon.client.font.FontScale;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Wagyumon TTF 를 GUI 배율에 맞는 oversample 로 굽는다 → {@link FontScale}. */
@Mixin(TrueTypeGlyphProviderDefinition.class)
public abstract class TrueTypeOversampleMixin {
    @Shadow @Final private ResourceLocation location;

    @Redirect(method = "load", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/gui/font/providers/TrueTypeGlyphProviderDefinition;oversample:F"))
    private float wagyumon$oversample(TrueTypeGlyphProviderDefinition self) {
        return FontScale.oversample(location, self.oversample());
    }
}
