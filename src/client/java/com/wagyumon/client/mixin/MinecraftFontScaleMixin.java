package com.wagyumon.client.mixin;

import com.wagyumon.client.font.FontScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** GUI 배율이 바뀌면 Wagyumon 글꼴을 새 배율로 다시 굽는다 → {@link FontScale}. */
@Mixin(Minecraft.class)
public abstract class MinecraftFontScaleMixin {
    @Shadow @Final private FontManager fontManager;

    @Inject(method = "resizeDisplay", at = @At("TAIL"))
    private void wagyumon$rebakeFonts(CallbackInfo callback) {
        FontScale.onResize((Minecraft) (Object) this, fontManager);
    }
}
