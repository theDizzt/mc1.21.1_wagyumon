package com.wagyumon.client.furniture;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.wagyumon.feature.furniture.GardenLights.Spot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

public final class SpotRenderer implements BlockEntityRenderer<Spot> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
    @Override public boolean shouldRenderOffScreen(Spot spot) { return true; }

    @Override public void render(Spot spot, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var level = spot.getLevel();
        if (level == null) return;
        var s = spot.settings();
        double phase = ((double)level.getGameTime() + partial) / (20 * s.period()) % 1;
        float yaw = s.yaw() + switch (s.motion()) {
            case "rotate" -> (float)(360 * phase);
            case "swing" -> (float)Math.sin(phase * Math.PI * 2) * s.sweep();
            default -> 0f;
        };
        var center = Vec3.atCenterOf(spot.getBlockPos());
        var dir = Vec3.directionFromRotation(-s.pitch(), yaw);
        var hit = level.clip(new ClipContext(center, center.add(dir.scale(s.range())),
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty()));
        float length = (float)hit.getLocation().distanceTo(center);
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(Axis.XP.rotationDegrees(-s.pitch()));
        pose.pushPose();
        pose.scale(.42f,.42f,.52f);
        pose.translate(-.5,-.5,-.5);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(Blocks.POLISHED_BLACKSTONE.defaultBlockState(),
                pose, buffers, light, overlay);
        pose.popPose();
        var out = buffers.getBuffer(RenderType.entityTranslucent(WHITE));
        float radius = .16f + Math.max(0,length-.27f) * (float)Math.tan(Math.toRadians(s.width()));
        var p = pose.last();
        for (int i = 0; i < 24; i++) {
            double a = i * Math.PI / 12, b = (i+1) * Math.PI / 12;
            float x = (float)Math.cos(a), y = (float)Math.sin(a), u = (float)Math.cos(b), v = (float)Math.sin(b);
            int lens = 0xff000000 | s.color();
            vertex(out,p,0,0,.265f,lens);
            vertex(out,p,x*.16f,y*.16f,.265f,lens);
            vertex(out,p,u*.16f,v*.16f,.265f,lens);
            vertex(out,p,0,0,.265f,lens);
            if (length <= .27f) continue;
            int near = 0x50000000 | s.color(), far = (length < s.range()-.01f ? 0x24000000 : 0) | s.color();
            vertex(out,p,x*.16f,y*.16f,.265f,near);
            vertex(out,p,u*.16f,v*.16f,.265f,near);
            vertex(out,p,u*radius,v*radius,length,far);
            vertex(out,p,x*radius,y*radius,length,far);
        }
        pose.popPose();
    }
    private static void vertex(VertexConsumer out, PoseStack.Pose p, float x, float y, float z, int color) {
        out.addVertex(p,x,y,z).setColor(color).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(p,0,0,1);
    }
}
