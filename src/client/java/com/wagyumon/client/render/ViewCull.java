package com.wagyumon.client.render;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Cheap visibility test for block-entity renderers whose model sticks out of the block (so vanilla's block-box
 * frustum test is switched off with shouldRenderOffScreen): a sphere against a slightly widened view cone.
 * Errs on the side of drawing.
 */
public final class ViewCull {
    private ViewCull() {}

    /** Whether a sphere at (x, y, z) with radius r may be on screen. */
    public static boolean visible(double x, double y, double z, double r) {
        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer.getMainCamera();
        Vector3f look = camera.getLookVector();
        Vec3 c = camera.getPosition();
        double dx = x - c.x, dy = y - c.y, dz = z - c.z;
        double along = dx * look.x() + dy * look.y() + dz * look.z();
        if (along < -r) return false;
        double lateral = Math.sqrt(Math.max(0.0, dx * dx + dy * dy + dz * dz - along * along));
        // Widest half-angle of the view (horizontal on wide windows), 30% margin for FOV effects (sprint, zoom out).
        var window = mc.getWindow();
        double aspect = Math.max(1.0, window.getWidth() / (double) Math.max(1, window.getHeight()));
        double tan = Math.tan(Math.toRadians(mc.options.fov().get() / 2.0)) * aspect * 1.3;
        return lateral <= Math.max(0.0, along) * tan + r * Math.sqrt(1 + tan * tan);
    }

    /** Camera position (for back-face tests). */
    public static Vec3 camera() { return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(); }
}
