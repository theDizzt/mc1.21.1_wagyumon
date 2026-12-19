package com.wagyumon.client.signboard;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.ArrayList;
import java.util.List;

/** Merge adjoining silhouette edges; the front stays one textured quad instead of thousands of cubes. */
public final class SignBoardMesh {
    public record Edge(float x1, float y1, float x2, float y2, float u1, float v1, float u2, float v2, float nx, float ny) {}
    public final List<Edge> edges;
    public SignBoardMesh(NativeImage image) {
        int w = image.getWidth(), h = image.getHeight();
        boolean[][] mask = new boolean[h][w];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) mask[y][x] = (image.getPixelRGBA(x, y) >>> 24) >= 128;
        var result = new ArrayList<Edge>();
        for (int x = 0; x <= w; x++) {
            int y = 0;
            while (y < h) {
                int side = vertical(mask, x, y, w);
                if (side == 0) { y++; continue; }
                int start = y++;
                while (y < h && vertical(mask, x, y, w) == side) y++;
                float u = (x + (side > 0 ? -0.5f : 0.5f)) / w;
                result.add(new Edge((float)x/w, (float)start/h, (float)x/w, (float)y/h,
                        u, (start + 0.01f)/h, u, (y - 0.01f)/h, side, 0));
            }
        }
        for (int y = 0; y <= h; y++) {
            int x = 0;
            while (x < w) {
                int side = horizontal(mask, x, y, h);
                if (side == 0) { x++; continue; }
                int start = x++;
                while (x < w && horizontal(mask, x, y, h) == side) x++;
                float v = (y + (side > 0 ? 0.5f : -0.5f)) / h;
                result.add(new Edge((float)start/w, (float)y/h, (float)x/w, (float)y/h,
                        (start + 0.01f)/w, v, (x - 0.01f)/w, v, 0, side));
            }
        }
        if (result.size() > com.wagyumon.feature.signboard.SignBoardPayloadsKt.MAX_SIGN_EDGES)
            throw new IllegalArgumentException("간판 윤곽이 너무 복잡합니다.");
        edges = List.copyOf(result);
    }
    private static int vertical(boolean[][] mask, int x, int y, int w) {
        boolean left = x > 0 && mask[y][x-1], right = x < w && mask[y][x];
        return left == right ? 0 : left ? 1 : -1;
    }
    private static int horizontal(boolean[][] mask, int x, int y, int h) {
        boolean above = y > 0 && mask[y-1][x], below = y < h && mask[y][x];
        return above == below ? 0 : below ? 1 : -1;
    }
}
