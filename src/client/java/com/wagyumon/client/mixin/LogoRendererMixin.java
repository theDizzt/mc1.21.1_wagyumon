package com.wagyumon.client.mixin;

import com.wagyumon.client.title.WagyumonLogo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LogoRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 시작 화면 등의 Minecraft 로고 대신 와규몬스터 로고 + 업데이트 번호 → {@link WagyumonLogo}. */
@Mixin(LogoRenderer.class)
public abstract class LogoRendererMixin {
    @Shadow @Final private boolean keepLogoThroughFade;

    @Inject(method = "renderLogo(Lnet/minecraft/client/gui/GuiGraphics;IFI)V", at = @At("HEAD"), cancellable = true)
    private void wagyumon$logo(GuiGraphics graphics, int screenWidth, float transparency, int height, CallbackInfo callback) {
        WagyumonLogo.INSTANCE.render(graphics, screenWidth, keepLogoThroughFade ? 1f : transparency, height);
        callback.cancel();
    }
}
