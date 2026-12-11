package com.wagyumon.feature.water;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.function.Supplier;

/** Client-only particle helpers shared by the nozzle blocks and the statue fountains. */
public final class FountainEmitter {
    /** Set by the client initializer; common code cannot reference the client camera directly. */
    public static volatile Supplier<Vec3> camera = () -> null;
    /** Vanilla discards particles spawned more than 32 blocks from the camera, so emitting further away is wasted work. */
    private static final double EMIT_RANGE_SQR = 40 * 40;

    public static boolean nearViewer(BlockPos pos) {
        Vec3 eye = camera.get();
        return eye != null && eye.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < EMIT_RANGE_SQR;
    }

    /**
     * Share of the full drop budget for an emitter at this distance: all of it within 16 blocks, falling linearly
     * to 30% at the 40-block emit range. Far jets are small on screen, so fewer drops look the same.
     */
    public static double distanceFactor(double x, double y, double z) {
        Vec3 eye = camera.get();
        if (eye == null) return 1.0;
        double d = Math.sqrt(eye.distanceToSqr(x, y, z));
        return d <= 16 ? 1.0 : Math.max(0.3, 1.0 - 0.7 * (d - 16) / 24);
    }

    /**
     * Where an effect starts: above the block in air, or at the water surface when submerged
     * (bounded scan of 12 blocks). NaN when the surface is too deep or covered.
     */
    public static double originY(Level level, BlockPos pos, boolean waterlogged, double dryY) {
        if (!waterlogged) {
            return level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty() ? dryY : Double.NaN;
        }
        BlockPos surface = pos.above();
        int depth = 0;
        while (level.getFluidState(surface).is(FluidTags.WATER) && depth++ < 12) surface = surface.above();
        if (level.getFluidState(surface).is(FluidTags.WATER) || !level.getBlockState(surface).getCollisionShape(level, surface).isEmpty()) {
            return Double.NaN;
        }
        return surface.getY() + 0.03;
    }

    public static void drop(Level level, RandomSource random, double x, double y, double z,
            double vx, double vy, double vz, int color, float size) {
        level.addParticle(new JetParticleOptions(color, size * (0.8F + random.nextFloat() * 0.45F)), x, y, z,
                vx + (random.nextDouble() - 0.5) * 0.018,
                vy + (random.nextDouble() - 0.5) * 0.018,
                vz + (random.nextDouble() - 0.5) * 0.018);
    }

    /** A jet aimed by yaw (Minecraft entity convention: 0 = south) and elevation above the horizon. */
    public static void aimed(Level level, RandomSource random, double x, double y, double z,
            float yawDegrees, float pitchDegrees, double speed, int count, int color, float size) {
        float yaw = yawDegrees * Mth.DEG_TO_RAD;
        float pitch = pitchDegrees * Mth.DEG_TO_RAD;
        double horizontal = Math.cos(pitch) * speed;
        double vx = -Mth.sin(yaw) * horizontal;
        double vz = Mth.cos(yaw) * horizontal;
        double vy = Math.sin(pitch) * speed;
        for (int i = 0; i < count; i++) {
            // Stagger along the first tick of travel so a stream looks continuous rather than beaded.
            double lead = random.nextDouble();
            drop(level, random, x + vx * lead, y + vy * lead, z + vz * lead, vx, vy, vz, color, size);
        }
    }

    private FountainEmitter() {}
}
