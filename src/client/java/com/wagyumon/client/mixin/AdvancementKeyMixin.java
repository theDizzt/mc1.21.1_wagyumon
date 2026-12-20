package com.wagyumon.client.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;

@Mixin(Options.class)
abstract class AdvancementKeyMixin {
    @Shadow @Final private KeyMapping keyAdvancements;
    @Shadow @Final @Mutable private KeyMapping[] keyMappings;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wagyumon$removeAdvancementKey(CallbackInfo ci) {
        keyAdvancements.setKey(InputConstants.UNKNOWN);
        keyMappings = Arrays.stream(keyMappings).filter(key -> key != keyAdvancements).toArray(KeyMapping[]::new);
        KeyMapping.resetMapping();
    }
}
