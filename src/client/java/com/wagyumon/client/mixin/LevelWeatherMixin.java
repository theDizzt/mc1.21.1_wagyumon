package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.wagyumon.client.weather.ClientWeather;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 클라이언트 월드의 비/천둥 세기를 영역 날씨로 바꾼다 ({@link ClientWeather}).
 * Level 은 서버와 같이 쓰는 클래스라 ClientLevel 일 때만 바꾼다 (싱글플레이 내장 서버는 그대로).
 * 하늘 어두워짐, 빗소리, isRaining() 판정도 이 값을 따른다.
 */
@Mixin(Level.class)
public abstract class LevelWeatherMixin {
    @ModifyReturnValue(method = "getRainLevel", at = @At("RETURN"))
    private float wagyumon$regionRain(float original, float partialTick) {
        return (Object) this instanceof ClientLevel ? ClientWeather.rainLevel(original, partialTick) : original;
    }

    @ModifyReturnValue(method = "getThunderLevel", at = @At("RETURN"))
    private float wagyumon$regionThunder(float original, float partialTick) {
        return (Object) this instanceof ClientLevel ? ClientWeather.thunderLevel(original, partialTick) : original;
    }
}
