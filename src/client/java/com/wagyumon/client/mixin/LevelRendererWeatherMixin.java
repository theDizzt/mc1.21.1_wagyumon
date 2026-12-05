package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.wagyumon.client.weather.ClientWeather;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 비/눈 그리기(renderSnowAndRain)와 빗방울·빗소리(tickRain)에서 바이옴 강수 종류 대신 영역 날씨를 쓴다.
 * 그래서 사막에서도 영역 비가, 따뜻한 바이옴에서도 영역 눈이 보인다.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererWeatherMixin {
    @WrapOperation(method = {"renderSnowAndRain", "tickRain"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation wagyumon$regionPrecipitation(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        return ClientWeather.precipitation(original.call(biome, pos));
    }
}
