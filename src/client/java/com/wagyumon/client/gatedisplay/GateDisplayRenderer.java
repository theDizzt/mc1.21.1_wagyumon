package com.wagyumon.client.gatedisplay;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.wagyumon.feature.gatedisplay.GateDisplayEntity;
import com.wagyumon.feature.gatedisplay.GateDisplayLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * LED dot-matrix display: every panel is 16×16 dots, and the text is laid out on the unrolled strip of the whole display
 * (see GateDisplayLayout), so it runs on across neighbouring panels, around corners and up and down steps. Text is drawn
 * with NeoDunggeunmo Pro, a 16 px pixel font: one font pixel is one LED dot, one line is one block tall.
 * Taller displays draw the text at 2×, 3×… (still sharp), or one line per row band when the text has line breaks.
 */
public final class GateDisplayRenderer implements BlockEntityRenderer<GateDisplayEntity> {
    private static final int DOTS = 16;
    /** Lit LEDs are slightly larger than the dark dots printed on the panel texture. */
    private static final float LED = 0.36F / DOTS;
    /** Blank dots between the end of a scrolling text and its next start, capped by the display width. */
    private static final int GAP = 48;
    private static final ResourceLocation PANEL = ResourceLocation.fromNamespaceAndPath("wagyumon", "gate_display_dots");
    private static final String FONT = "/data/wagyumon/sign_fonts/neodunggeunmo.ttf";

    public GateDisplayRenderer(BlockEntityRendererProvider.Context context) {}

    @Override public void render(GateDisplayEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Level level = entity.getLevel();
        if (level == null) return;
        BlockPos pos = entity.getBlockPos();
        GateDisplayLayout layout = layout(level, pos);
        List<GateDisplayLayout.Face> faces = layout.facesOf(pos);
        if (faces.isEmpty()) return;
        GateDisplayEntity settings = level.getBlockEntity(layout.leader) instanceof GateDisplayEntity leader ? leader : entity;
        Frame frame = cachedFrame(settings, layout, smoothTime(level, partialTick));
        int lit = 0xFF000000 | settings.color();
        VertexConsumer panel = buffers.getBuffer(RenderType.entitySolid(panelTexture()));
        VertexConsumer dots = buffers.getBuffer(RenderType.debugQuads());
        for (GateDisplayLayout.Face face : faces) {
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-face.direction().toYRot()));
            pose.translate(0, 0, 0.5);
            background(panel, pose);
            int row = layout.row(face);
            if (row < layout.rows) {
                int top = (layout.rows - 1 - row) * DOTS; // lane dot row of this panel's top edge
                for (int dy = 0; dy < DOTS; dy++) {
                    for (int dx = 0; dx < DOTS; dx++) {
                        if (!frame.lit(face.u() * DOTS + dx, top + dy)) continue;
                        float x = -0.5F + (dx + 0.5F) / DOTS, y = 1F - (dy + 0.5F) / DOTS;
                        quad(dots, pose, x - LED, y - LED, x + LED, y + LED, 0.0025F, lit);
                    }
                }
            }
            pose.popPose();
        }
    }

    // ------------------------------------------------------------------ text layout

    private record Bitmap(int width, int height, boolean[] bits) {
        boolean at(int x, int y) { return x >= 0 && y >= 0 && x < width && y < height && bits[x + y * width]; }
    }
    /** One text line on the lane: its bitmap, top dot row, left dot column, and repeat period (0 = no repeat). */
    private record Line(Bitmap bitmap, int top, int left, int period) {}
    private record Frame(List<Line> lines) {
        boolean lit(int x, int y) {
            for (Line line : lines) {
                if (y < line.top() || y >= line.top() + line.bitmap().height()) continue;
                int rel = x - line.left();
                if (line.period() > 0) rel = Math.floorMod(rel, line.period());
                if (line.bitmap().at(rel, y - line.top())) return true;
            }
            return false;
        }
    }

    /** Last frame per display leader: every panel of a display (and every render frame until the text moves a dot) shares it. */
    private record CachedFrame(GateDisplayLayout layout, String key, int slide, long moved, Frame frame) {}
    private static final Map<GateDisplayEntity, CachedFrame> FRAMES = new java.util.WeakHashMap<>();

    /** Slides of a display with information on: its own text (if any), then the server's information slides. */
    private record Schedule(GateDisplayLayout layout, String key, List<String> slides, long[] ends) {
        long total() { return ends.length == 0 ? 0 : ends[ends.length - 1]; }
    }
    private static final Map<GateDisplayEntity, Schedule> SCHEDULES = new java.util.WeakHashMap<>();

    private static String key(GateDisplayEntity s) {
        return s.text() + '\u0000' + s.scroll() + '\u0000' + s.speed() + '\u0000' + s.info() + '\u0000' + s.interval() + '\u0000' + s.live();
    }

    private static Frame cachedFrame(GateDisplayEntity settings, GateDisplayLayout layout, double ticks) {
        String key = key(settings);
        String text = settings.text();
        int slide = 0;
        long moved = (long) Math.floor(ticks / 20.0 * settings.speed());
        boolean once = false;
        if (!settings.info().isEmpty()) {
            Schedule schedule = schedule(settings, layout, key);
            if (schedule.slides().isEmpty()) return new Frame(List.of());
            // Same world-time clock on every client: which slide is up, and how long it has been shown.
            long t = Math.floorMod((long) Math.floor(ticks), schedule.total());
            while (slide < schedule.ends().length - 1 && t >= schedule.ends()[slide]) slide++;
            long start = slide == 0 ? 0 : schedule.ends()[slide - 1];
            double elapsed = Math.floorMod((long) Math.floor(ticks), schedule.total()) - start + (ticks - Math.floor(ticks));
            moved = (long) Math.floor(elapsed / 20.0 * settings.speed());
            text = schedule.slides().get(slide);
            once = true;
        }
        CachedFrame last = FRAMES.get(settings);
        if (last != null && last.layout() == layout && last.moved() == moved && last.slide() == slide && last.key().equals(key)) return last.frame();
        Frame frame = frame(text, settings.scroll(), layout, moved, once);
        FRAMES.put(settings, new CachedFrame(layout, key, slide, moved, frame));
        return frame;
    }

    private static Schedule schedule(GateDisplayEntity settings, GateDisplayLayout layout, String key) {
        Schedule last = SCHEDULES.get(settings);
        if (last != null && last.layout() == layout && last.key().equals(key)) return last;
        List<String> slides = new ArrayList<>();
        if (!settings.text().isBlank()) slides.add(settings.text());
        for (String part : settings.live().split(GateDisplayEntity.SLIDE_SEPARATOR, -1)) if (!part.isBlank()) slides.add(part);
        long[] ends = new long[slides.size()];
        long sum = 0;
        for (int i = 0; i < slides.size(); i++) {
            int widest = scrollWidth(slides.get(i), settings.scroll(), layout);
            // A scrolling slide runs once right to left (plus a short pause); a still one stays [interval] seconds.
            long ticks = widest < 0 ? settings.interval() * 20L
                    : (long) Math.ceil((widest + layout.width * DOTS) * 20.0 / settings.speed()) + 10;
            sum += Math.max(20, ticks);
            ends[i] = sum;
        }
        Schedule schedule = new Schedule(layout, key, slides, ends);
        SCHEDULES.put(settings, schedule);
        return schedule;
    }

    /** Width of the widest scrolling line of [text], or -1 when no line scrolls. */
    private static int scrollWidth(String text, String mode, GateDisplayLayout layout) {
        if (layout.width <= 0) return -1;
        String[] parts = text.split("\n", -1);
        int count = Math.min(parts.length, layout.rows);
        int scale = Math.max(1, layout.rows / Math.max(1, count));
        int laneWidth = layout.width * DOTS;
        int widest = -1;
        for (int i = 0; i < count; i++) {
            Bitmap bitmap = raster(parts[i], scale);
            if (scrolls(mode, bitmap, laneWidth)) widest = Math.max(widest, bitmap.width());
        }
        return widest;
    }

    private static boolean scrolls(String mode, Bitmap bitmap, int laneWidth) {
        return switch (mode) {
            case "always" -> true;
            case "off" -> false;
            default -> bitmap.width() > laneWidth;
        };
    }

    /** [once]: a slide that enters from the right at its start and is not repeated. */
    private static Frame frame(String text, String mode, GateDisplayLayout layout, long moved, boolean once) {
        if (text.isBlank() || layout.width <= 0) return new Frame(List.of());
        String[] parts = text.split("\n", -1);
        int count = Math.min(parts.length, layout.rows);
        int scale = Math.max(1, layout.rows / count);         // rows per line: text grows with the display height
        int band = scale * DOTS;
        int laneWidth = layout.width * DOTS;
        int firstTop = (layout.rows * DOTS - count * band) / 2;
        List<Line> lines = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Bitmap bitmap = raster(parts[i], scale);
            int top = firstTop + i * band;
            if (!scrolls(mode, bitmap, laneWidth)) {
                lines.add(new Line(bitmap, top, (laneWidth - bitmap.width()) / 2, 0));
            } else if (once) {
                lines.add(new Line(bitmap, top, laneWidth - (int) Math.min(moved, Integer.MAX_VALUE / 2), 0));
            } else {
                // Enters from the right edge, leaves on the left, and comes round again after a short gap.
                int period = bitmap.width() + Math.min(GAP * scale, laneWidth);
                lines.add(new Line(bitmap, top, laneWidth - (int) Math.floorMod(moved, (long) period), period));
            }
        }
        return new Frame(lines);
    }

    private static Font baseFont;
    private static final Map<String, Bitmap> BITMAPS = new LinkedHashMap<>(64, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) { return size() > 128; }
    };

    private static Font font() {
        if (baseFont == null) {
            try (InputStream in = GateDisplayRenderer.class.getResourceAsStream(FONT)) {
                baseFont = in != null ? Font.createFont(Font.TRUETYPE_FONT, in) : new Font(Font.MONOSPACED, Font.PLAIN, 16);
            } catch (Exception e) {
                baseFont = new Font(Font.MONOSPACED, Font.PLAIN, 16);
            }
        }
        return baseFont;
    }

    /** The text in NeoDunggeunmo at 16×[scale] px, one pixel per dot, without smoothing. Unknown characters become "?". */
    private static Bitmap raster(String text, int scale) {
        return BITMAPS.computeIfAbsent(scale + "\u0000" + text, key -> {
            Font font = font().deriveFont(16F * scale);
            StringBuilder shown = new StringBuilder();
            text.codePoints().forEach(cp -> shown.appendCodePoint(font.canDisplay(cp) ? cp : '?'));
            String value = shown.toString();
            BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_BYTE_BINARY);
            Graphics2D measure = probe.createGraphics();
            hints(measure);
            measure.setFont(font);
            int width = Math.max(1, Math.min(8192, measure.getFontMetrics().stringWidth(value)));
            measure.dispose();
            int height = DOTS * scale;
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY);
            Graphics2D g = image.createGraphics();
            hints(g);
            g.setFont(font);
            g.setColor(java.awt.Color.WHITE);
            g.drawString(value, 0, 12 * scale); // ascent 12 of 16 units
            g.dispose();
            boolean[] bits = new boolean[width * height];
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++) bits[x + y * width] = (image.getRGB(x, y) & 0xFFFFFF) != 0;
            return new Bitmap(width, height, bits);
        });
    }
    private static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
    }

    // ------------------------------------------------------------------ layout cache

    private static final Map<BlockPos, GateDisplayLayout> LAYOUTS = new HashMap<>();
    private static long layoutTime;
    private static int layoutVersion = -1, layoutLevel;

    /** Layouts are shared by all panels of a display and rebuilt when panels change, and at least once a second. */
    private static GateDisplayLayout layout(Level level, BlockPos pos) {
        long now = level.getGameTime();
        int id = System.identityHashCode(level);
        if (id != layoutLevel || layoutVersion != GateDisplayLayout.version() || now - layoutTime >= 20 || now < layoutTime) {
            LAYOUTS.clear();
            layoutLevel = id;
            layoutVersion = GateDisplayLayout.version();
            layoutTime = now;
        }
        GateDisplayLayout layout = LAYOUTS.get(pos);
        if (layout == null) {
            layout = GateDisplayLayout.of(level, pos);
            for (BlockPos owner : layout.owners()) LAYOUTS.put(owner, layout);
            LAYOUTS.put(pos.immutable(), layout);
        }
        return layout;
    }

    /** Same never-backwards clock as the pole signs, so the scrolling never jitters back a dot. */
    private static double shownTime = Double.NaN;
    private static int shownLevel;
    private static double smoothTime(Level level, float partialTick) {
        double t = level.getGameTime() + (double) partialTick;
        int id = System.identityHashCode(level);
        if (shownLevel != id || Double.isNaN(shownTime) || Math.abs(t - shownTime) > 40.0) shownTime = t;
        else if (t > shownTime) shownTime = t;
        shownLevel = id;
        return shownTime;
    }

    // ------------------------------------------------------------------ drawing

    private static boolean panelReady;
    /** Black panel with dark round LEDs, 8 px per dot. */
    private static ResourceLocation panelTexture() {
        if (!panelReady) {
            panelReady = true;
            int size = DOTS * 8;
            NativeImage image = new NativeImage(size, size, false);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    double dx = (x % 8) - 3.5, dy = (y % 8) - 3.5;
                    image.setPixelRGBA(x, y, dx * dx + dy * dy <= 6.5 ? 0xFF262626 : 0xFF0A0A0A);
                }
            }
            Minecraft.getInstance().getTextureManager().register(PANEL, new DynamicTexture(image));
        }
        return PANEL;
    }

    private static void background(VertexConsumer vertices, PoseStack pose) {
        float z = 0.001F;
        vertex(vertices, pose, -0.5F, 0F, z, 0F, 1F);
        vertex(vertices, pose, 0.5F, 0F, z, 1F, 1F);
        vertex(vertices, pose, 0.5F, 1F, z, 1F, 0F);
        vertex(vertices, pose, -0.5F, 1F, z, 0F, 0F);
    }
    private static void vertex(VertexConsumer vertices, PoseStack pose, float x, float y, float z, float u, float v) {
        vertices.addVertex(pose.last(), x, y, z).setColor(255, 255, 255, 255).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose.last(), 0, 0, 1);
    }
    private static void quad(VertexConsumer vertices, PoseStack pose, float left, float bottom, float right, float top, float z, int argb) {
        vertices.addVertex(pose.last(), left, bottom, z).setColor(argb);
        vertices.addVertex(pose.last(), right, bottom, z).setColor(argb);
        vertices.addVertex(pose.last(), right, top, z).setColor(argb);
        vertices.addVertex(pose.last(), left, top, z).setColor(argb);
    }

    @Override public int getViewDistance() { return 96; }
}
