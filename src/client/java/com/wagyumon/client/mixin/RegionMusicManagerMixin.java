package com.wagyumon.client.mixin;

import net.minecraft.client.sounds.MusicManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 마인크래프트 기본 배경음악(타이틀/게임/크리에이티브/엔드 등)을 항상 끈다.
 * 배경음악은 Wagyumon 영역 음악과 Cobblemon 배틀 음악만 사용한다.
 * 주크박스(RECORDS)와 효과음은 MusicManager 를 거치지 않으므로 영향 없음.
 */
@Mixin(MusicManager.class)
public abstract class RegionMusicManagerMixin {
    @Shadow public abstract void stopPlaying();

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void wagyumon$noVanillaMusic(CallbackInfo callback) {
        stopPlaying();
        callback.cancel();
    }

    @Inject(method = "startPlaying", at = @At("HEAD"), cancellable = true)
    private void wagyumon$blockStart(CallbackInfo callback) {
        callback.cancel();
    }
}
