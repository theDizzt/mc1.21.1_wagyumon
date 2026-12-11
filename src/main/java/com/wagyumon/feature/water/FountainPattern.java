package com.wagyumon.feature.water;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

/**
 * Client-side emitter for nozzles edited in the block form. Every shape is a set of jets
 * (start offset, yaw, elevation, share of the height), and the motion scales each jet over time from the
 * world clock so nearby nozzles with the same settings move together without any network traffic.
 */
final class FountainPattern {
    /** Droplet gravity per tick (particle gravity 0.8 × vanilla 0.04). */
    private static final double G = 0.032;
    /** Air friction (0.99 per tick) costs a little height; this was measured against the old 0.53 jet (~4 blocks). */
    private static final double DRAG = 1.05;
    private static final double MAX_SPEED = 3.0;
    /**
     * Drops one nozzle may spawn per tick near the camera. Droplets live for the whole flight (several seconds on tall
     * jets) and vanilla keeps only ~16k particles of a kind, so an unbounded 16-jet × power-5 nozzle (40 a tick) alone
     * filled thousands of slots and made other fountains flicker as the oldest drops were evicted.
     */
    static final int MAX_DROPS_PER_TICK = 12;

    /**
     * How a tick's drops are shared: every [stride]-th jet fires this tick (rotating, so each jet stays continuous),
     * [drops] each, and drops are drawn [size] large so a thinned stream still looks as thick.
     */
    private record Budget(int stride, int drops, float size) {
        static Budget of(int jets, int power, float baseSize, double distanceFactor) {
            int budget = Math.max(1, (int) Math.round(MAX_DROPS_PER_TICK * distanceFactor));
            int wanted = jets * power;
            if (wanted <= budget) return new Budget(1, power, baseSize);
            int stride = 1, drops = budget / jets;
            if (drops < 1) { drops = 1; stride = (jets + budget - 1) / budget; }
            float actual = (float) jets / stride * drops;
            float grow = Mth.clamp((float) Math.sqrt(wanted / actual), 1F, 1.6F);
            return new Budget(stride, drops, baseSize * grow);
        }
        boolean fires(int index, long time) { return stride <= 1 || Math.floorMod(index + time, stride) == 0; }
    }

    private FountainPattern() {}

    /** Launch speed that peaks [height] blocks above the nozzle when fired [pitch] degrees above the horizon. */
    static double speedFor(double height, float pitch) {
        double vy = Math.sqrt(2 * G * Math.max(0.05, height)) * DRAG;
        return Math.min(MAX_SPEED, vy / Math.max(0.1, Mth.sin(pitch * Mth.DEG_TO_RAD)));
    }

    static void emit(Level level, RandomSource random, WaterEffectBlockEntity e, double cx, double y, double cz, float facingYaw) {
        long time = level.getGameTime();
        double periodTicks = Math.max(10, e.period() * 20.0);
        double phase = (time / periodTicks) % 1.0;
        float base = facingYaw + e.yaw();
        if (e.motion().equals("rotate")) base += (float) (phase * 360.0);
        float size = 0.13F + 0.02F * e.power();
        int n = e.jets();
        double near = FountainEmitter.distanceFactor(cx, y, cz);
        int jetCount = switch (e.pattern()) { case "single" -> 1; case "multi" -> n + 1; default -> n; };
        Budget b = Budget.of(jetCount, e.power(), size, near);
        switch (e.pattern()) {
            case "mist" -> mist(level, random, e, cx, y, cz);
            case "musical" -> musical(level, random, e, cx, y, cz, time, Budget.of(n + 1, e.power(), 0.18F, near));
            case "dome" -> {
                float amp = amplitude(e.motion(), 0, 1, time, phase, periodTicks);
                if (amp < 0.1F) return;
                double speed = speedFor(e.height() * amp, 90);
                int count = Math.min(e.power() * 3, Math.max(1, (int) Math.round(MAX_DROPS_PER_TICK * near)));
                for (int i = 0; i < count; i++) {
                    float pitch = e.angle() + random.nextFloat() * (90 - e.angle());
                    FountainEmitter.aimed(level, random, cx, y, cz, random.nextFloat() * 360F, pitch, speed, 1, color(e, time, i, count), size);
                }
            }
            case "single" -> jet(level, random, e, cx, y, cz, base, e.angle(), 1F, 0, 1, time, phase, periodTicks, b);
            case "multi" -> {
                jet(level, random, e, cx, y, cz, 0, 90, 1F, 0, n + 1, time, phase, periodTicks, b);
                for (int i = 0; i < n; i++) {
                    jet(level, random, e, cx, y, cz, base + i * 360F / n, e.angle(), 0.55F, i + 1, n + 1, time, phase, periodTicks, b);
                }
            }
            case "fan" -> {
                for (int i = 0; i < n; i++) {
                    float yaw = base - 45F + 90F * i / (n - 1);
                    jet(level, random, e, cx, y, cz, yaw, e.angle(), 1F, i, n, time, phase, periodTicks, b);
                }
            }
            case "column" -> {
                // A thick plume: vertical jets packed into a small circle, each a little shorter than the last.
                float r = Math.max(0.1F, e.radius() * 0.35F);
                for (int i = 0; i < n; i++) {
                    float a = base + i * 360F / n;
                    double x = cx - Mth.sin(a * Mth.DEG_TO_RAD) * r, z = cz + Mth.cos(a * Mth.DEG_TO_RAD) * r;
                    jet(level, random, e, x, y, z, a, 90, 0.8F + 0.2F * ((i * 7) % n) / n, i, n, time, phase, periodTicks, b);
                }
            }
            default -> { // ring_out, ring_in, spiral
                float r = e.pattern().equals("spiral") ? Math.max(0.5F, e.radius()) : e.radius();
                float turn = switch (e.pattern()) { case "ring_in" -> 180F; case "spiral" -> 90F; default -> 0F; };
                for (int i = 0; i < n; i++) {
                    float a = base + i * 360F / n;
                    double x = cx - Mth.sin(a * Mth.DEG_TO_RAD) * r, z = cz + Mth.cos(a * Mth.DEG_TO_RAD) * r;
                    jet(level, random, e, x, y, z, a + turn, e.angle(), 1F, i, n, time, phase, periodTicks, b);
                }
            }
        }
    }

    /** One jet; with many jets only those whose turn it is fire this tick (see [Budget]). */
    private static void jet(Level level, RandomSource random, WaterEffectBlockEntity e, double x, double y, double z,
            float yaw, float pitch, float share, int index, int count, long time, double phase, double periodTicks, Budget b) {
        if (!b.fires(index, time)) return;
        float amp = amplitude(e.motion(), index, count, time, phase, periodTicks);
        if (amp < 0.1F) return;
        double speed = speedFor(e.height() * share * amp, pitch);
        FountainEmitter.aimed(level, random, x, y, z, yaw, pitch, speed, b.drops(), color(e, time, index, count), b.size());
    }

    /** 0..1 share of the full height for jet [index] of [count] at this moment. */
    private static float amplitude(String motion, int index, int count, long time, double phase, double periodTicks) {
        double offset = count <= 1 ? 0 : (double) index / count;
        return switch (motion) {
            case "pulse" -> (float) (0.55 + 0.45 * Math.sin(phase * Math.PI * 2));
            case "wave" -> (float) (0.55 + 0.45 * Math.sin((phase - offset) * Math.PI * 2));
            case "alternate" -> ((long) (time / (periodTicks / 2)) % 2 == index % 2) ? 1F : 0.25F;
            case "jump" -> ((phase + offset) % 1.0) < 0.3 ? 1F : 0F;
            case "geyser" -> phase < 0.2 ? 1F : 0.15F;
            default -> 1F; // steady, rotate
        };
    }

    private static int color(WaterEffectBlockEntity e, long time, int index, int count) {
        if (!e.rainbow()) return e.color();
        float hue = (time * 0.004F + (float) index / Math.max(1, count)) % 1F;
        return Mth.hsvToRgb(hue, 0.45F, 1F);
    }

    private static void mist(Level level, RandomSource random, WaterEffectBlockEntity e, double cx, double y, double cz) {
        if (random.nextInt(3) != 0) return;
        double spread = Math.max(0.5, e.radius() * 2);
        for (int i = 0; i < e.power(); i++) {
            level.addParticle(WaterEffects.MIST, cx + (random.nextDouble() - 0.5) * spread, y, cz + (random.nextDouble() - 0.5) * spread,
                    (random.nextDouble() - 0.5) * 0.07, 0.025 + random.nextDouble() * 0.025, (random.nextDouble() - 0.5) * 0.07);
        }
    }

    /** The musical routine (see WaterEffectBlock), sized by the settings: ring jets, radius, height and colour. */
    private static void musical(Level level, RandomSource random, WaterEffectBlockEntity e, double cx, double y, double cz, long time, Budget b) {
        int pattern = (int) ((time / 160) % 4);
        int ring = e.jets();
        double scale = Math.sqrt(e.height() / 4.5);
        for (int jet = 0; jet <= ring; jet++) {
            boolean centre = jet == 0;
            double angle = (jet - 1) * Math.PI * 2 / ring;
            double x = centre ? cx : cx + Math.cos(angle) * e.radius();
            double z = centre ? cz : cz + Math.sin(angle) * e.radius();
            float amplitude = switch (pattern) {
                case 0 -> 0.5F + 0.5F * Mth.sin(time * 0.15F - jet * 0.9F);
                case 1 -> (time % 20) < 8 ? 1F : 0.25F;
                case 2 -> centre ? 0.6F : ((jet % 2 == 0) == ((time / 20) % 2 == 0) ? 1F : 0.2F);
                default -> centre ? 0.5F + 0.5F * Mth.cos(time * 0.12F) : 0.5F + 0.5F * Mth.sin(time * 0.12F);
            };
            if (amplitude < 0.15F || !b.fires(jet, time)) continue;
            double speed = (0.25 + 0.45 * amplitude + (centre ? 0.08 : 0)) * scale;
            float grow = b.size() / 0.18F;
            FountainEmitter.aimed(level, random, x, y, z, 0, 90, speed, b.drops(), color(e, time, jet, ring + 1), (centre ? 0.21F : 0.18F) * grow);
        }
    }
}
