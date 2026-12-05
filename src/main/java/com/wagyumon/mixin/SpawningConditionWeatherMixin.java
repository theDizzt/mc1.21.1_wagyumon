package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.spawning.condition.SpawningCondition;
import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.wagyumon.feature.weather.RegionWeatherModule;
import com.wagyumon.feature.weather.WeatherType;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Cobblemon 스폰 조건의 isRaining / isThundering 을 스폰 위치의 영역 날씨로 판정한다.
 * 영역 날씨가 없는 곳은 원래대로 월드 날씨. 자세한 내용은 {@link RegionWeatherModule}.
 *
 * <p>Cobblemon 1.8.4 의 SpawningCondition.fits 는 ServerLevel.isRaining()/isThundering() 을 직접 부른다.
 * Cobblemon 이 바뀌어 대상이 없어져도 게임이 죽지 않도록 require = 0 (영역 날씨가 스폰에만 반영되지 않음).
 */
@Mixin(SpawningCondition.class)
public abstract class SpawningConditionWeatherMixin {
    @WrapOperation(method = "fits", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;isRaining()Z", remap = true))
    private boolean wagyumon$regionRaining(ServerLevel level, Operation<Boolean> original, @Local(argsOnly = true) SpawnablePosition position) {
        WeatherType weather = RegionWeatherModule.weatherAt(position);
        return weather != null ? weather.getRaining() : original.call(level);
    }

    @WrapOperation(method = "fits", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;isThundering()Z", remap = true))
    private boolean wagyumon$regionThundering(ServerLevel level, Operation<Boolean> original, @Local(argsOnly = true) SpawnablePosition position) {
        WeatherType weather = RegionWeatherModule.weatherAt(position);
        return weather != null ? weather.getThundering() : original.call(level);
    }
}
