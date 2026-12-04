package com.wagyumon.client.mixin;

import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** IME 로 완성된 글자를 일반 글자 입력과 같은 경로(KeyboardHandler.charTyped)로 넘기기 위한 호출자. */
@Mixin(KeyboardHandler.class)
public interface KeyboardHandlerInvoker {
    @Invoker("charTyped")
    void wagyumon$charTyped(long window, int codePoint, int modifiers);
}
