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
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** All four faces use the same image and world clock, with no per-tick network traffic. */
public final class PoleSignRenderer implements BlockEntityRenderer<PoleSignBlockEntity> {
    private static final ResourceLocation NUMBER_FONT = ResourceLocation.fromNamespaceAndPath("wagyumon", "pole_number");
    private final Font font;
    public PoleSignRenderer(BlockEntityRendererProvider.Context context) { font = context.getFont(); }

    @Override public void render(PoleSignBlockEntity sign, float partialTick, PoseStack pose,
            MultiBufferSource buffers, int light, int overlay) {
        if (sign.getLevel() == null) return;
        ResourceLocation texture = ClientPoleImages.texture(sign, sign.getLevel().getGameTime());
        // Original reference is 174x692; exclude its header and outer black margin via UVs.
        boolean reference = texture.equals(PoleSignBlockEntity.REFERENCE_POSTER);
        float topV = reference ? 175.0F / 692.0F : 0.0F;
        float bottomV = reference ? 689.0F / 692.0F : 1.0F;
        float leftU = reference ? 3.0F / 174.0F : 0.0F;
        float rightU = reference ? 171.0F / 174.0F : 1.0F;
        for (int side = 0; side < 4; side++) {
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(side * 90));
            pose.translate(0, 0, 0.501);
            // A single uninterrupted 1:3 image across the middle three blocks.
            VertexConsumer vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
            vertex(vertices, pose, -0.49F, 1.01F, leftU, bottomV);
            vertex(vertices, pose, 0.49F, 1.01F, rightU, bottomV);
            vertex(vertices, pose, 0.49F, 3.99F, rightU, topV);
            vertex(vertices, pose, -0.49F, 3.99F, leftU, topV);
            // Flat black header, single-line title and a clipped-corner number badge.
            VertexConsumer panel = buffers.getBuffer(RenderType.debugQuads());
            solid(panel, pose, -0.49F, 4.01F, 0.49F, 4.99F, 0.0005F, 0);
            numberFrame(panel, pose);
            Component title = Component.literal("WILD ZONE").withStyle(ChatFormatting.BOLD);
            float titleScale = Math.min(0.019F, 0.90F / Math.max(1, font.width(title)));
            text(pose, buffers, title, 4.91F, titleScale);
            Component number = Component.literal(sign.number()).withStyle(style -> style.withFont(NUMBER_FONT));
            float scale = Math.min(0.052F, 0.66F / Math.max(1, font.width(number)));
            text(pose, buffers, number, 4.375F + font.lineHeight * scale / 2F, scale);
            pose.popPose();
        }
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
    private static void vertex(VertexConsumer vertices, PoseStack pose, float x, float y, float u, float v) {
        vertices.addVertex(pose.last(), x, y, 0).setColor(255, 255, 255, 255).setUv(u, v)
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
