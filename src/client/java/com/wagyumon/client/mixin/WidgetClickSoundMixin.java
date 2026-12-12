package com.wagyumon.client.mixin;

import com.wagyumon.client.editor.UiSounds;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Buttons and other widgets on Wagyumon screens play the Wagyumon click (or "back" for close/cancel) instead of the vanilla click. */
@Mixin(AbstractWidget.class)
public abstract class WidgetClickSoundMixin {
    @Inject(method = "playDownSound(Lnet/minecraft/client/sounds/SoundManager;)V", at = @At("HEAD"), cancellable = true)
    private void wagyumon$click(SoundManager manager, CallbackInfo callback) {
        if (UiSounds.INSTANCE.widgetClick((AbstractWidget) (Object) this)) callback.cancel();
    }
}
