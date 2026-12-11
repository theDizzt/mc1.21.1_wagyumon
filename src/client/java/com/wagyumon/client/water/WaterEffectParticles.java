package com.wagyumon.client.water;

import com.wagyumon.feature.water.FountainEmitter;
import com.wagyumon.feature.water.JetParticleOptions;
import com.wagyumon.feature.water.WaterEffects;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;

public final class WaterEffectParticles {
    public static void register() {
        FountainEmitter.camera = () -> {
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            return camera.isInitialized() ? camera.getPosition() : null;
        };
        ParticleFactoryRegistry.getInstance().register(WaterEffects.JET, sprites ->
                (options, level, x, y, z, dx, dy, dz) -> new WaterParticle(level, x, y, z, dx, dy, dz, sprites, options));
        ParticleFactoryRegistry.getInstance().register(WaterEffects.MIST, sprites ->
                (type, level, x, y, z, dx, dy, dz) -> new WaterParticle(level, x, y, z, dx, dy, dz, sprites, null));
    }

    private static final class WaterParticle extends TextureSheetParticle {
        private final boolean mist;
        private final float baseAlpha;
        private long checkedPos = Long.MIN_VALUE;
        WaterParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, JetParticleOptions jet) {
            super(level, x, y, z);
            this.mist = jet == null;
            xd = dx; yd = dy; zd = dz;
            // A jet droplet lives long enough to rise and fall back (tall configured fountains), it is removed on landing anyway.
            int flight = dy > 0 ? (int) (2 * dy / 0.032) + 20 : 0;
            lifetime = mist ? 35 + random.nextInt(20) : Math.min(240, Math.max(40, flight)) + random.nextInt(8);
            gravity = mist ? -0.015F : 0.8F;
            friction = mist ? 0.97F : 0.99F;
            if (mist) {
                quadSize = 0.25F + random.nextFloat() * 0.3F;
                setColor(0.85F, 0.95F, 1F);
                baseAlpha = 0.25F;
            } else {
                quadSize = jet.size();
                int color = jet.color();
                // Slight random shading so a dense stream reads as moving water rather than a flat tube.
                float shade = 0.9F + random.nextFloat() * 0.1F;
                setColor(((color >> 16) & 0xFF) / 255F * shade, ((color >> 8) & 0xFF) / 255F * shade, (color & 0xFF) / 255F);
                baseAlpha = 0.9F;
            }
            setAlpha(baseAlpha);
            setSize(0.05F, 0.05F);
            // Vanilla particle physics sweeps block collision boxes every tick; hundreds of droplets
            // per fountain made that the main cost. Droplets instead do a single block lookup while falling.
            hasPhysics = false;
            pickSprite(sprites);
        }
        @Override public void tick() {
            super.tick();
            if (mist) {
                setAlpha(baseAlpha * Math.max(0, 1F - (float) age / lifetime));
                quadSize *= 1.012F;
                return;
            }
            // Only fade at the very end, so the jet stays solid along its whole flight.
            float remaining = (float) (lifetime - age) / 8F;
            setAlpha(baseAlpha * Math.min(1F, Math.max(0F, remaining)));
            if (yd >= 0 || age <= 2) return;
            BlockPos pos = BlockPos.containing(x, y, z);
            long packed = pos.asLong();
            if (packed == checkedPos) return; // still inside a block already found empty
            checkedPos = packed;
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) return;
            boolean landed = state.getFluidState().is(FluidTags.WATER) || !state.getCollisionShape(level, pos).isEmpty();
            if (landed) {
                if (random.nextInt(6) == 0) level.addParticle(ParticleTypes.SPLASH, x, Math.floor(y) + 1.0, z, 0, 0.05, 0);
                remove();
            }
        }
        /** Partly self-lit so jets stay visible at night and in shade. */
        @Override protected int getLightColor(float partialTick) {
            int light = super.getLightColor(partialTick);
            return mist ? light : LightTexture.pack(Math.max(LightTexture.block(light), 11), LightTexture.sky(light));
        }
        @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }
    }
    private WaterEffectParticles() {}
}
