package com.wagyumon.client.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * TTF 글자 폭은 픽셀의 소수 단위라, 같은 글자도 매번 다른 서브픽셀 위치에 놓여 선형 필터링 결과가 조금씩 달라진다.
 * 각 글리프의 시작점만 화면 픽셀 격자에 맞추면 같은 글자는 항상 똑같이 그려진다.
 * 펜 위치(누적 x)는 그대로라 문자열 폭은 변하지 않는다. (GunGang 모드에서 이식)
 */
@Mixin(Font.StringRenderOutput.class)
public abstract class FontPixelSnapMixin {
    @Unique
    private static final String RENDER_CHAR = "Lnet/minecraft/client/gui/Font;renderChar(Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;ZZFFFLorg/joml/Matrix4f;Lcom/mojang/blaze3d/vertex/VertexConsumer;FFFFI)V";

    @Shadow @Final private Matrix4f pose;

    @ModifyArg(method = "accept", at = @At(value = "INVOKE", target = RENDER_CHAR), index = 4)
    private float wagyumon$snapX(float x) { return wagyumon$snap(x, pose.m00(), pose.m30()); }

    @ModifyArg(method = "accept", at = @At(value = "INVOKE", target = RENDER_CHAR), index = 5)
    private float wagyumon$snapY(float y) { return wagyumon$snap(y, pose.m11(), pose.m31()); }

    @Unique
    private float wagyumon$snap(float value, float scale, float offset) {
        // 정사영(GUI/HUD)의 회전 없는 평면 텍스트만. 월드 안의 텍스트(표지판, 이름표)는 건드리지 않는다.
        if (scale <= 0 || pose.m01() != 0 || pose.m10() != 0 || RenderSystem.getProjectionMatrix().m33() != 1) return value;
        float guiScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        float pixel = Math.round((value * scale + offset) * guiScale);
        return (pixel / guiScale - offset) / scale;
    }
}
