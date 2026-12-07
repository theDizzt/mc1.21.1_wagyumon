package com.wagyumon.feature.water;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** A water droplet with its own RGB tint and size, so musical fountains can colour each jet. */
public record JetParticleOptions(int color, float size) implements ParticleOptions {
    public static final int WATER = 0xA8DCFF;
    public static final MapCodec<JetParticleOptions> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.INT.fieldOf("color").forGetter(JetParticleOptions::color),
            Codec.FLOAT.fieldOf("size").forGetter(JetParticleOptions::size)
    ).apply(instance, JetParticleOptions::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, JetParticleOptions> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, JetParticleOptions::color,
            ByteBufCodecs.FLOAT, JetParticleOptions::size,
            JetParticleOptions::new);

    @Override public ParticleType<?> getType() { return WaterEffects.JET; }
}
