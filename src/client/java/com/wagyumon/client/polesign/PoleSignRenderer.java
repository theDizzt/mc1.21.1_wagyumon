package com.wagyumon.client.polesign;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.wagyumon.feature.polesign.PoleSignBlockEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** All four faces use the same image and world clock, with no per-tick network traffic. */
public final class PoleSignRenderer implements BlockEntityRenderer<PoleSignBlockEntity> {
    private static final ResourceLocation NUMBER_FONT = ResourceLocation.fromNamespaceAndPath("wagyumon", "pole_number");
    /** "WILD ZONE" header: K League Basic (wagyumon:number). */
    private static final ResourceLocation TITLE_FONT = ResourceLocation.fromNamespaceAndPath("wagyumon", "number");
    private final Font font;
    public PoleSignRenderer(BlockEntityRendererProvider.Context context) { font = context.getFont(); }

    @Override public void render(PoleSignBlockEntity sign, float partialTick, PoseStack pose,
            MultiBufferSource buffers, int light, int overlay) {
        if (sign.getLevel() == null) return;
        // The board reaches five blocks up, so vanilla's one-block frustum test is off (shouldRenderOffScreen);
        // test the whole sign instead and draw only the faces turned towards the camera.
        var at = sign.getBlockPos();
        if (!com.wagyumon.client.render.ViewCull.visible(at.getX() + 0.5, at.getY() + 2.5, at.getZ() + 0.5, 2.7)) return;
        var camera = com.wagyumon.client.render.ViewCull.camera();
        double cx = camera.x - (at.getX() + 0.5), cz = camera.z - (at.getZ() + 0.5);
        long period = sign.intervalSeconds() * 20L;
        double now = smoothTime(sign.getLevel(), partialTick);
        long time = (long) Math.floor(now);
        long slot = Math.floorDiv(time, period);
        ResourceLocation current = ClientPoleImages.textureAt(sign, slot);
        // The transition runs at the start of each slot: 0.6 s, or half the interval when that is shorter.
        float duration = Math.min(TRANSITION_TICKS, period / 2F);
        float phase = (float) (Math.floorMod(time, period) + (now - time));
        ResourceLocation previous = phase < duration ? ClientPoleImages.textureAt(sign, slot - 1) : current;
        String effect = previous.equals(current) ? "none" : sign.transition();
        float progress = effect.equals("none") ? 1F : ease(phase / duration);
        Component title = title();
        float titleScale = titleScale();
        Component number = number(sign.number());
        float scale = Math.min(0.052F, 0.66F / Math.max(1, font.width(number)));
        for (int side = 0; side < 4; side++) {
            // Face normal is (sin, cos) of side*90°; the face sits 0.5 out from the centre.
            double nx = side == 1 ? 1 : side == 3 ? -1 : 0, nz = side == 0 ? 1 : side == 2 ? -1 : 0;
            if (cx * nx + cz * nz <= 0.45) continue;
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(side * 90));
            pose.translate(0, 0, 0.501);
            // A single uninterrupted 1:3 image across the middle three blocks.
            switch (effect) {
                case "fade" -> {
                    poster(buffers, pose, previous, -0.49F, 0.49F, 0F, 1F, 1F, 0F);
                    // Far enough in front that the two layers never z-fight, even from across the town.
                    poster(buffers, pose, current, -0.49F, 0.49F, 0F, 1F, progress, FADE_Z);
                }
                case "slide" -> {
                    // The old ad is pushed up and out while the new one rises from below.
                    poster(buffers, pose, previous, -0.49F, 0.49F, progress, 1F, 1F, 0F);
                    poster(buffers, pose, current, -0.49F, 0.49F, 0F, progress, 1F, 0F);
                }
                case "flip" -> {
                    // Turns edge-on halfway, then shows the new ad.
                    float width = 0.49F * Math.abs(Mth.cos(progress * Mth.PI));
                    if (width > 0.004F) poster(buffers, pose, progress < 0.5F ? previous : current, -width, width, 0F, 1F, 1F, 0F);
                }
                default -> poster(buffers, pose, current, -0.49F, 0.49F, 0F, 1F, 1F, 0F);
            }
            // Flat black header, single-line title and a clipped-corner number badge.
            VertexConsumer panel = buffers.getBuffer(RenderType.debugQuads());
            solid(panel, pose, -0.49F, 4.01F, 0.49F, 4.99F, 0.0005F, 0);
            numberFrame(panel, pose);
            text(pose, buffers, title, 4.91F, titleScale);
            // Frame center is 4.375; the glyphs sit high in their line box, so nudge the number down a little.
            text(pose, buffers, number, 4.375F - NUMBER_DROP + font.lineHeight * scale / 2F, scale);
            pose.popPose();
        }
    }
    private Component title;
    private float titleScale;
    /** Last number component (signs along a route mostly differ, but each is drawn on up to two faces). */
    private String numberText;
    private Component numberComponent;
    private Component title() {
        if (title == null) title = Component.literal("WILD ZONE").withStyle(style -> style.withFont(TITLE_FONT));
        return title;
    }
    private float titleScale() {
        if (titleScale == 0F) titleScale = Math.min(0.019F, 0.90F / Math.max(1, font.width(title())));
        return titleScale;
    }
    private Component number(String text) {
        if (!text.equals(numberText)) { numberText = text; numberComponent = Component.literal(text).withStyle(style -> style.withFont(NUMBER_FONT)); }
        return numberComponent;
    }

    /** How far (blocks) the zone number sits below the badge center. */
    private static final float NUMBER_DROP = 0.03F;
    private static final float TRANSITION_TICKS = 12F;
    private static final float FADE_Z = 0.01F;

    /**
     * Client clock for the ads that never runs backwards. The server corrects the client's game time about once a
     * second, and a client that ran a tick ahead jumps back. Near a slot boundary that flipped the board back to the
     * previous ad for a frame or two (the flicker at the start of a transition). Small backward steps are held;
     * a big jump (world change, /time set) resets the clock.
     */
    private static double shownTime = Double.NaN;
    private static int shownLevel;

    private static double smoothTime(net.minecraft.world.level.Level level, float partialTick) {
        double t = level.getGameTime() + (double) partialTick;
        int id = System.identityHashCode(level);
        if (shownLevel != id || Double.isNaN(shownTime) || Math.abs(t - shownTime) > 40.0) shownTime = t;
        else if (t > shownTime) shownTime = t;
        shownLevel = id;
        return shownTime;
    }
    private static final float BOTTOM = 1.01F, TOP = 3.99F;

    /** Smoothstep, so effects start and end gently. */
    private static float ease(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /**
     * One poster quad between x [left, right]. [from, to] is the vertical band of the poster area to fill,
     * 0 = bottom and 1 = top; for the slide, the old ad keeps its lower part and the new ad its upper part.
     * alpha < 1 draws it see-through over what is behind (used by the fade), offset in front by [z].
     */
    private static void poster(MultiBufferSource buffers, PoseStack pose, ResourceLocation texture,
            float left, float right, float from, float to, float alpha, float z) {
        if (to - from <= 0.0001F || alpha <= 0.002F) return;
        // Original reference is 174x692; exclude its header and outer black margin via UVs.
        boolean reference = texture.equals(PoleSignBlockEntity.REFERENCE_POSTER);
        float topV = reference ? 175.0F / 692.0F : 0.0F;
        float bottomV = reference ? 689.0F / 692.0F : 1.0F;
        float leftU = reference ? 3.0F / 174.0F : 0.0F;
        float rightU = reference ? 171.0F / 174.0F : 1.0F;
        float height = TOP - BOTTOM;
        float y0 = BOTTOM + from * height, y1 = BOTTOM + to * height;
        // A slid poster shows the part of the image that is still on the board: the old ad its bottom,
        // the new ad its top. Map the band back onto the image so it moves rather than squashes.
        float shownFrom, shownTo;
        if (from > 0F) { shownFrom = 0F; shownTo = 1F - from; }       // old ad, pushed up: its lower part
        else if (to < 1F) { shownFrom = 1F - to; shownTo = 1F; }      // new ad, rising: its upper part
        else { shownFrom = 0F; shownTo = 1F; }
        float vBottom = bottomV - shownFrom * (bottomV - topV);
        float vTop = bottomV - shownTo * (bottomV - topV);
        int a = Math.round(Mth.clamp(alpha, 0F, 1F) * 255F);
        VertexConsumer vertices = buffers.getBuffer(a >= 255 ? RenderType.entityCutoutNoCull(texture) : RenderType.entityTranslucent(texture));
        vertex(vertices, pose, left, y0, z, leftU, vBottom, a);
        vertex(vertices, pose, right, y0, z, rightU, vBottom, a);
        vertex(vertices, pose, right, y1, z, rightU, vTop, a);
        vertex(vertices, pose, left, y1, z, leftU, vTop, a);
    }

    private static void numberFrame(VertexConsumer vertices, PoseStack pose) {
        // Counterclockwise polygons: upper-left and lower-right corners are clipped.
        float[][] outer = {{-0.40F, 4.10F}, {0.30F, 4.10F}, {0.40F, 4.20F},
                {0.40F, 4.65F}, {-0.30F, 4.65F}, {-0.40F, 4.55F}};
        float[][] inner = {{-0.365F, 4.135F}, {0.2855F, 4.135F}, {0.365F, 4.2145F},
                {0.365F, 4.615F}, {-0.2855F, 4.615F}, {-0.365F, 4.5355F}};
        for (int i = 0; i < outer.length; i++) {
            int next = (i + 1) % outer.length;
            colorVertex(vertices, pose, outer[i][0], outer[i][1], 0.002F, 0xFFFFFF);
            colorVertex(vertices, pose, outer[next][0], outer[next][1], 0.002F, 0xFFFFFF);
            colorVertex(vertices, pose, inner[next][0], inner[next][1], 0.002F, 0xFFFFFF);
            colorVertex(vertices, pose, inner[i][0], inner[i][1], 0.002F, 0xFFFFFF);
        }
    }
    private static void solid(VertexConsumer vertices, PoseStack pose, float left, float bottom,
            float right, float top, float z, int rgb) {
        colorVertex(vertices, pose, left, bottom, z, rgb);
        colorVertex(vertices, pose, right, bottom, z, rgb);
        colorVertex(vertices, pose, right, top, z, rgb);
        colorVertex(vertices, pose, left, top, z, rgb);
    }
    private static void colorVertex(VertexConsumer vertices, PoseStack pose, float x, float y, float z, int rgb) {
        vertices.addVertex(pose.last(), x, y, z).setColor(0xFF000000 | rgb);
    }
    private static void vertex(VertexConsumer vertices, PoseStack pose, float x, float y, float z, float u, float v, int alpha) {
        vertices.addVertex(pose.last(), x, y, z).setColor(255, 255, 255, alpha).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose.last(), 0, 0, 1);
    }
    private void text(PoseStack pose, MultiBufferSource buffers, Component value, float y, float scale) {
        pose.pushPose();
        pose.translate(-font.width(value) * scale / 2F, y, 0.003);
        pose.scale(scale, -scale, scale);
        font.drawInBatch(value, 0, 0, 0xFFFFFFFF, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
    @Override public boolean shouldRenderOffScreen(PoleSignBlockEntity sign) { return true; }
    @Override public int getViewDistance() { return 96; }
}
