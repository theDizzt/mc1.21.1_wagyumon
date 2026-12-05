package com.wagyumon.client.mixin;

import com.wagyumon.client.music.ClientMusicPlayer;
import net.minecraft.client.sounds.MusicManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MusicManager.class)
public abstract class RegionMusicManagerMixin {
    @Shadow public abstract void stopPlaying();

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void wagyumon$regionMusic(CallbackInfo callback) {
        if (ClientMusicPlayer.suppressVanilla()) {
            stopPlaying();
            callback.cancel();
        }
    }
}
