package com.wagyumon.client.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wagyumon.client.weather.ClientWeather;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 영역 날씨 안개/모래바람: 시야 거리를 줄이고 안개 색을 섞는다 ({@link ClientWeather}).
 * 물·용암 속이나 가루눈 속에서는 바닐라 안개를 그대로 둔다.
 */
@Mixin(FogRenderer.class)
public abstract class FogRendererWeatherMixin {
    @Shadow private static float fogRed;
    @Shadow private static float fogGreen;
    @Shadow private static float fogBlue;

    @Inject(method = "setupColor", at = @At("TAIL"))
    private static void wagyumon$regionFogColor(Camera camera, float partialTick, ClientLevel level, int renderDistance, float darkenWorld, CallbackInfo ci) {
        float strength = ClientWeather.fogStrength(partialTick);
        if (strength <= 0f || camera.getFluidInCamera() != FogType.NONE) return;
        float[] color = ClientWeather.fogColor();
        float light = Mth.clamp(level.getSkyDarken(partialTick), 0.15f, 1f); // darker at night
        fogRed = Mth.lerp(strength, fogRed, color[0] * light);
        fogGreen = Mth.lerp(strength, fogGreen, color[1] * light);
        fogBlue = Mth.lerp(strength, fogBlue, color[2] * light);
        RenderSystem.clearColor(fogRed, fogGreen, fogBlue, 0f);
    }

    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void wagyumon$regionFogDistance(Camera camera, FogRenderer.FogMode mode, float renderDistance, boolean thickFog, float partialTick, CallbackInfo ci) {
        float strength = ClientWeather.fogStrength(partialTick);
        if (strength <= 0f || camera.getFluidInCamera() != FogType.NONE) return;
        float end = Math.min(RenderSystem.getShaderFogEnd(), ClientWeather.fogEnd());
        RenderSystem.setShaderFogStart(Mth.lerp(strength, RenderSystem.getShaderFogStart(), 0f));
        RenderSystem.setShaderFogEnd(Mth.lerp(strength, RenderSystem.getShaderFogEnd(), end));
    }
}
