package com.wagyumon.client.furniture;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.wagyumon.feature.furniture.BridgeCable;
import com.wagyumon.feature.furniture.LongCables;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

public final class BridgeCableRenderer extends EntityRenderer<BridgeCable> {
    private static final ResourceLocation WOOD = ResourceLocation.withDefaultNamespace("textures/block/stripped_oak_log.png");
    public BridgeCableRenderer(EntityRendererProvider.Context context) { super(context); }
    @Override public ResourceLocation getTextureLocation(BridgeCable cable) { return WOOD; }
    @Override public boolean shouldRender(BridgeCable cable, Frustum frustum, double x, double y, double z) {
        return cable.distanceToSqr(x, y, z) < 112 * 112 && frustum.isVisible(
                new AABB(Vec3.atCenterOf(cable.anchor("A")), Vec3.atCenterOf(cable.anchor("B"))).inflate(1, 6, 1));
    }

    public static void registerSpans() {
        var spans = new java.util.HashMap<java.util.UUID, net.minecraft.nbt.CompoundTag>();
        ClientPlayNetworking.registerGlobalReceiver(LongCables.Update.TYPE, (packet, ctx) -> {
            var data = packet.data();
            var id = data.getUUID("Id");
            if (data.contains("A")) spans.put(id, data);
            else spans.remove(id);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> spans.clear());
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            if (spans.isEmpty() || ctx.matrixStack() == null || ctx.consumers() == null) return;
            var eye = ctx.camera().getPosition();
            for (var data : spans.values()) {
                if (!ctx.world().dimension().location().toString().equals(data.getString("Dimension"))) continue;
                var a = Vec3.atCenterOf(BlockPos.of(data.getLong("A")));
                var b = Vec3.atCenterOf(BlockPos.of(data.getLong("B")));
                var near = a.lerp(b, LongCables.fraction(a,b,eye));
                if (near.distanceToSqr(eye) > 160*160) continue;
                draw(new BridgeCable.View(data), eye, ctx.matrixStack(), ctx.consumers(),
                        LevelRenderer.getLightColor(ctx.world(), BlockPos.containing(near)));
            }
        });
    }

    @Override public void render(BridgeCable cable, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        draw(cable.view(), cable.position(), pose, buffers, light);
    }

    private static void draw(BridgeCable.View cable, Vec3 origin, PoseStack pose, MultiBufferSource buffers, int light) {
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(WOOD));
        if (cable.rails() == 0) {
            var a = cable.point("From").subtract(origin);
            var b = cable.point("To").subtract(origin);
            line(pose, out, light, a, b, Math.min(2.6, a.subtract(b).horizontalDistance() * .1) * cable.sagFactor(), 0);
            for (var p : new Vec3[]{a, b}) if (p.lengthSqr() < 192*192)
                beam(pose, out, light, p.add(0, -.085, 0), p.add(0, .085, 0), .085f, 0xFFB08153);
            return;
        }
        var a = Vec3.atBottomCenterOf(cable.anchor("A")).subtract(origin);
        var b = Vec3.atBottomCenterOf(cable.anchor("B")).subtract(origin);
        var dir = b.subtract(a).normalize();
        double drop = Math.min(2.9, a.distanceTo(b) * .13);
        double height = 1.32 + drop * 1.35;
        double sag = Math.min(height - 1.05, drop * cable.sagFactor());
        for (int side = 0; side < 2; side++) {
            if ((cable.rails() & (1 << side)) == 0) continue;
            double offset = side == 0 ? -.4375 : .4375;
            var shift = new Vec3(Math.abs(dir.z) * offset, 0, Math.abs(dir.x) * offset);
            var start = a.add(shift).subtract(dir.scale(.4));
            var end = b.add(shift).add(dir.scale(.4));
            for (var p : new Vec3[]{start, end}) {
                if (p.lengthSqr() > 192*192) continue;
                beam(pose, out, light, p, p.add(0, height + .14, 0), .094f, 0xFF795039);
                beam(pose, out, light, p.add(0, height - .09, 0), p.add(0, height + .07, 0), .11f, 0xFFFFDC99);
            }
            line(pose, out, light, start.add(0, height, 0), end.add(0, height, 0), sag, height);
        }
    }

    private static void line(PoseStack pose, VertexConsumer out, int light, Vec3 a, Vec3 b, double sag, double height) {
        double length = a.distanceTo(b);
        if (length < .001) return;
        double center = LongCables.fraction(a,b,Vec3.ZERO) * length;
        double low = Math.max(0, center - 192), high = Math.min(length, center + 192);
        int steps = Math.max(8, (int)Math.ceil(length) * 2);
        int first = (int)Math.floor(low / length * steps);
        int last = Math.min(steps, (int)Math.ceil(high / length * steps));
        double start = (double)first / steps;
        var previous = a.lerp(b,start).add(0,-4*sag*start*(1-start),0);
        for (int i = first + 1; i <= last; i++) {
            double t = (double)i / steps;
            var next = a.lerp(b, t).add(0, -4 * sag * t * (1 - t), 0);
            beam(pose, out, light, previous, next, .045f, i % 2 == 0 ? 0xFFFFE5AF : 0xFFEAC48C);
            previous = next;
        }
        if (height == 0) return;
        for (double d = Math.floor(low) + .4; d < high; d += 1) {
            double t = d / length;
            var p = a.lerp(b, t);
            beam(pose, out, light, p.add(0, .89 - height, 0), p.add(0, -4 * sag * t * (1 - t), 0),
                    .024f, 0xFFDBB277);
        }
    }

    private static void beam(PoseStack pose, VertexConsumer out, int light, Vec3 a, Vec3 b, float r, int color) {
        var delta = b.subtract(a);
        float len = (float)delta.length();
        if (len < .001f) return;
        pose.pushPose();
        pose.translate(a.x, a.y, a.z);
        pose.mulPose(new Quaternionf().rotationTo(0, 1, 0, (float)delta.x / len, (float)delta.y / len, (float)delta.z / len));
        for (int i = 0; i < 4; i++) {
            var p = pose.last();
            vertex(out, p, -r, -.008f, r, 0, 0, color, light);
            vertex(out, p, r, -.008f, r, .25f, 0, color, light);
            vertex(out, p, r, len + .008f, r, .25f, 1, color, light);
            vertex(out, p, -r, len + .008f, r, 0, 1, color, light);
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(90));
        }
        if (r > .07f) {
            for (int sign = -1; sign <= 1; sign += 2) {
                float y = sign > 0 ? len + .008f : -.008f;
                for (int i = 0; i < 4; i++) {
                    float x = i < 2 ? -r : r;
                    float z = (i == 0 || i == 3 ? -r : r) * sign;
                    out.addVertex(pose.last(), x, y, z).setColor(color).setUv(x + .5f, z + .5f)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(), 0, sign, 0);
                }
            }
        }
        pose.popPose();
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, int color, int light) {
        out.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose, 0, 0, 1);
    }
}
