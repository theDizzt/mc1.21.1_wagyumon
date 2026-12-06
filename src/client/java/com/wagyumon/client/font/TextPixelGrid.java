package com.wagyumon.client.font;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

/** Screen-space alignment for axis-aligned GUI text; never quantizes layout advances. */
public record TextPixelGrid(float scaleX, float scaleY, float offsetX, float offsetY) {
    public static final float SHADOW_OFFSET = 0.5f;
    public static final float SHADOW_OPACITY = 0.8f;
    /** Smooth glyphs normally skip the shadow pass; set while drawing text that should keep its shadow (battle tiles). */
    public static boolean forceShadow;

    public static TextPixelGrid capture(Matrix4f pose) {
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        if (!axisAligned(pose) || !axisAligned(projection)
                || pose.m00() <= 0 || pose.m11() <= 0
                || projection.m00() <= 0 || projection.m11() >= 0) return null;

        var window = Minecraft.getInstance().getWindow();
        float halfWidth = window.getWidth() * 0.5f;
        float halfHeight = window.getHeight() * 0.5f;
        float sx = projection.m00() * halfWidth;
        float sy = -projection.m11() * halfHeight;
        float scaleX = pose.m00() * sx;
        float scaleY = pose.m11() * sy;
        float offsetX = pose.m30() * sx + (projection.m30() + 1) * halfWidth;
        float offsetY = pose.m31() * sy + (1 - projection.m31()) * halfHeight;
        if (!Float.isFinite(scaleX) || !Float.isFinite(scaleY)
                || !Float.isFinite(offsetX) || !Float.isFinite(offsetY)
                || scaleX <= 0 || scaleY <= 0) return null;
        return new TextPixelGrid(scaleX, scaleY, offsetX, offsetY);
    }

    private static boolean axisAligned(Matrix4f matrix) {
        return matrix.m01() == 0 && matrix.m02() == 0 && matrix.m03() == 0
                && matrix.m10() == 0 && matrix.m12() == 0 && matrix.m13() == 0
                && matrix.m20() == 0 && matrix.m21() == 0 && matrix.m23() == 0
                && matrix.m33() == 1;
    }

    public float snapX(float x) { return (Math.round(x * scaleX + offsetX) - offsetX) / scaleX; }
    public float snapY(float y) { return (Math.round(y * scaleY + offsetY) - offsetY) / scaleY; }

    // Round displacement separately; retain at least one physical pixel at small scales.
    public float shadowX() { return Math.max(1, Math.round(SHADOW_OFFSET * scaleX)) / scaleX; }
    public float shadowY() { return Math.max(1, Math.round(SHADOW_OFFSET * scaleY)) / scaleY; }
}
