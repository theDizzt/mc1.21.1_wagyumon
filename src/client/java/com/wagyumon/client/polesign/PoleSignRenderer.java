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
            text(pose, buffers, Component.literal("WILD").withStyle(ChatFormatting.BOLD), 4.94F, 0.020F);
            text(pose, buffers, Component.literal("ZONE").withStyle(ChatFormatting.BOLD), 4.76F, 0.020F);
            Component number = Component.literal(sign.number()).withStyle(style -> style.withFont(NUMBER_FONT));
            float scale = Math.min(0.060F, 0.88F / Math.max(1, font.width(number)));
            text(pose, buffers, number, 4.55F, scale);
            pose.popPose();
        }
    }
    private static void vertex(VertexConsumer vertices, PoseStack pose, float x, float y, float u, float v) {
        vertices.addVertex(pose.last(), x, y, 0).setColor(255, 255, 255, 255).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose.last(), 0, 0, 1);
    }
    private void text(PoseStack pose, MultiBufferSource buffers, Component value, float y, float scale) {
        pose.pushPose();
        pose.translate(-0.44, y, 0.001);
        pose.scale(scale, -scale, scale);
        font.drawInBatch(value, 0, 0, 0xFFFFFFFF, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
    @Override public boolean shouldRenderOffScreen(PoleSignBlockEntity sign) { return true; }
    @Override public int getViewDistance() { return 96; }
}
