package com.wagyumon.client.mixin;

import com.wagyumon.client.ime.ImeController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 화면이 바뀌는 즉시 IME 를 켜고 끈다 (틱을 기다리면 채팅을 열자마자 친 글자가 영문으로 들어갈 수 있음). */
@Mixin(Minecraft.class)
public abstract class MinecraftImeMixin {
    @Inject(method = "setScreen", at = @At("TAIL"))
    private void wagyumon$updateIme(Screen screen, CallbackInfo ci) {
        ImeController.update((Minecraft) (Object) this);
    }
}
