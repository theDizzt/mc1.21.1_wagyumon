package com.wagyumon.client.water;

import com.wagyumon.feature.water.JetParticleOptions;
import com.wagyumon.feature.water.WaterEffects;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;

public final class WaterEffectParticles {
    public static void register() {
        ParticleFactoryRegistry.getInstance().register(WaterEffects.JET, sprites ->
                (options, level, x, y, z, dx, dy, dz) -> new WaterParticle(level, x, y, z, dx, dy, dz, sprites, options));
        ParticleFactoryRegistry.getInstance().register(WaterEffects.MIST, sprites ->
                (type, level, x, y, z, dx, dy, dz) -> new WaterParticle(level, x, y, z, dx, dy, dz, sprites, null));
    }

    private static final class WaterParticle extends TextureSheetParticle {
        private final boolean mist;
        private final float baseAlpha;
        WaterParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, JetParticleOptions jet) {
            super(level, x, y, z);
            this.mist = jet == null;
            xd = dx; yd = dy; zd = dz;
            lifetime = mist ? 35 + random.nextInt(20) : 45 + random.nextInt(10);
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
            hasPhysics = true;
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
            boolean landed = onGround || (age > 2 && level.getFluidState(BlockPos.containing(x, y, z)).is(FluidTags.WATER));
            if (landed) {
                if (random.nextInt(4) == 0) level.addParticle(ParticleTypes.SPLASH, x, y + 0.05, z, 0, 0.05, 0);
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
