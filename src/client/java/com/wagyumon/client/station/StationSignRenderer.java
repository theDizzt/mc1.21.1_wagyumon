package com.wagyumon.client.station;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.wagyumon.feature.station.Station;
import com.wagyumon.feature.station.StationSignBlock;
import com.wagyumon.feature.station.StationSignEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

public final class StationSignRenderer implements BlockEntityRenderer<StationSignEntity> {
    private static final int WHITE = 0xFFFFFFFF, MUTED = 0xFFAAAEB6, BLUE = 0xFF203F87;
    private final Font font;
    private static final Style SIGN_STYLE = Style.EMPTY.withFont(ResourceLocation.fromNamespaceAndPath("wagyumon", "station_sign"));

    public StationSignRenderer(BlockEntityRendererProvider.Context context) { font = context.getFont(); }

    @Override public boolean shouldRenderOffScreen(StationSignEntity sign) { return true; }

    @Override public void render(StationSignEntity sign, float tick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        boolean entrance = sign.getEntrance();
        boolean vertical = entrance && sign.getBlockState().getValue(StationSignBlock.VERTICAL);
        int width = vertical ? 80 : 320;
        int height = vertical ? 320 : entrance ? 40 : 100;
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-sign.getBlockState().getValue(StationSignBlock.FACING).toYRot()));
        var layout = sign.getPlacement();
        float boardWidth = vertical ? layout.getHeight() : layout.getWidth();
        float boardHeight = vertical ? layout.getWidth() : layout.getHeight();
        pose.translate(layout.getHorizontal(), layout.getElevation(), -.5 + layout.getGap());
        board(pose, buffers, boardWidth / 2, boardHeight / 2);
        float scale = Math.min(boardWidth / width, boardHeight / height);
        pose.translate(-width * scale / 2, height * scale / 2, .064);
        pose.scale(scale, -scale, 1f / 320);
        Face face = new Face(pose, buffers, entrance ? net.minecraft.client.renderer.LightTexture.FULL_BRIGHT : light);
        if (entrance) entrance(face, sign, vertical);
        else platform(face, sign);
        pose.popPose();
    }

    private static void board(PoseStack pose, MultiBufferSource buffers, float x, float y) {
        VertexConsumer v = buffers.getBuffer(RenderType.debugQuads());
        // Wind each face outward. The back sits on the clicked wall plane.
        float front = 1f / 16;
        for (int side = 0; side < 4; side++) {
            float ax = side == 0 || side == 3 ? -x : x;
            float ay = side < 2 ? -y : y;
            float bx = side < 2 ? x : -x;
            float by = side == 0 || side == 3 ? -y : y;
            v.addVertex(pose.last(), ax, ay, 0).setColor(BLUE);
            v.addVertex(pose.last(), bx, by, 0).setColor(BLUE);
            v.addVertex(pose.last(), bx, by, front).setColor(BLUE);
            v.addVertex(pose.last(), ax, ay, front).setColor(BLUE);
        }
        for (int i = 0; i < 4; i++)
            v.addVertex(pose.last(), i == 0 || i == 3 ? -x : x, i < 2 ? -y : y, front).setColor(BLUE);
        for (int i = 3; i >= 0; i--)
            v.addVertex(pose.last(), i == 0 || i == 3 ? -x : x, i < 2 ? -y : y, .0001f).setColor(BLUE);
    }

    private void platform(Face f, StationSignEntity sign) {
        boolean left = sign.getLeftward();
        int lineColor = 0xFF000000 | sign.getStations().get(1).getColor();
        for (int row = 0; row < 14; row++) {
            int tip = 310 - row;
            int tail = row < 8 ? 0 : tip - 12;
            f.rect(left ? 320 - tip : tail, 69 + row, left ? 320 - tail : tip, 70 + row, .15f, lineColor);
        }
        for (int i = 0; i < 3; i++) {
            Station s = sign.getStations().get(i);
            boolean main = i == 1;
            int center = main ? 160 : (i == 0) == left ? 278 : 42;
            int ink = i == 0 ? MUTED : WHITE;
            int cx = main ? center - 47 : center;
            int cy = main ? 26 : 23;
            int radius = main ? 14 : 9;
            f.badge(cx, cy, radius, s.getColor(), ink);
            f.label(s.getNumber(), cx, cy, radius * 1.65f, main ? 8 : 5, badgeInk(s.getColor()));
            f.label(s.getName(), main ? center + 17 : center, main ? 25 : 44, main ? 86 : 75, main ? 29 : 14, ink);
            int half = main ? 62 : 34;
            int y = main ? 45 : 53;
            f.rect(center - half, y, center + half, y + 1, .2f, ink);
            String sub = String.join(" | ", java.util.stream.Stream.of(s.getEnglish(), s.getHanja())
                    .filter(t -> !t.isBlank()).toList());
            f.label(sub, center, main ? 55 : 60, half * 2, main ? 12 : 7, ink);
        }
        f.label("POKORAIL", 160, 91, 66, 10, WHITE);
    }

    private void entrance(Face f, StationSignEntity sign, boolean vertical) {
        Station s = sign.getStations().get(1);
        var extras = sign.getExtraRoutes();
        int count = extras.size() + 1;
        // Reserve at least 140 units for the station names on the horizontal sign.
        int r = vertical ? Math.min(30, 84 / count) : Math.min(18, 80 / count - 2);
        int step = r * 2 + 4;
        for (int i = 0; i < count; i++) {
            var route = i == 0 ? null : extras.get(i - 1);
            int cx = vertical ? 40 : 11 + r + step * i;
            int cy = vertical ? 10 + r + step * i : 20;
            int color = route == null ? s.getColor() : route.getColor();
            int ink = badgeInk(color);
            f.badge(cx, cy, r, color, WHITE);
            f.label(route == null ? s.getNumber() : route.getNumber(), cx, cy - r * .49f, r * 1.35f, r * .35f, ink);
            f.label(route == null ? sign.getLine() : route.getLine(), cx, cy, r * 1.7f, r * .50f, ink);
            f.label(route == null ? sign.getLineEnglish() : route.getEnglish(), cx, cy + r * .50f, r * 1.35f, r * .28f, ink);
        }
        int start = 14 + step * count;
        float space = 314 - start;
        float name = space * (s.getHanja().isBlank() ? .56f : .46f);
        float english = space * (s.getHanja().isBlank() ? .44f : .35f);
        f.label(s.getName(), vertical ? 40 : start + name / 2, vertical ? start + 30 : 20,
                vertical ? 72 : name - 4, vertical ? 34 : 22, WHITE);
        f.label(s.getEnglish(), vertical ? 40 : start + name + english / 2, vertical ? start + 70 : 20,
                vertical ? 72 : english - 4, 12, WHITE);
        f.label(s.getHanja(), vertical ? 40 : 314 - space * .095f, vertical ? start + 98 : 20,
                vertical ? 72 : space * .19f - 4, 13, WHITE);
    }

    private static int badgeInk(int rgb) {
        int brightness = 299 * ((rgb >> 16) & 255) + 587 * ((rgb >> 8) & 255) + 114 * (rgb & 255);
        return brightness > 155000 ? 0xFF172B48 : WHITE;
    }

    private final class Face {
        final PoseStack pose;
        final MultiBufferSource buffers;
        final int light;

        Face(PoseStack pose, MultiBufferSource buffers, int light) {
            this.pose = pose;
            this.buffers = buffers;
            this.light = light;
        }

        void rect(float x1, float y1, float x2, float y2, float z, int color) {
            VertexConsumer v = buffers.getBuffer(RenderType.debugQuads());
            v.addVertex(pose.last(), x1, y2, z).setColor(color);
            v.addVertex(pose.last(), x2, y2, z).setColor(color);
            v.addVertex(pose.last(), x2, y1, z).setColor(color);
            v.addVertex(pose.last(), x1, y1, z).setColor(color);
        }

        void badge(int x, int y, int r, int color, int rim) {
            disc(x, y, r, .25f, rim);
            disc(x, y, r - 1, .40f, 0xFF000000 | color);
        }

        void disc(int x, int y, int r, float z, int color) {
            for (int dy = -r; dy < r; dy++) {
                float half = (float)Math.sqrt(r * r - (dy + .5) * (dy + .5));
                rect(x - half, y + dy, x + half, y + dy + 1, z, color);
            }
        }

        void label(String value, float x, float y, float maxWidth, float height, int color) {
            Component label = Component.literal(value).setStyle(SIGN_STYLE);
            int width = font.width(label);
            if (width == 0) return;
            float scale = Math.min(height / font.lineHeight, maxWidth / width);
            pose.pushPose();
            pose.translate(x - width * scale / 2, y - font.lineHeight * scale / 2, .75);
            pose.scale(scale, scale, scale);
            font.drawInBatch(label, 0, 0, color, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, light);
            pose.popPose();
        }
    }
}
