package com.wagyumon.feature.water;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

public final class WaterEffects {
    public static final ParticleType<JetParticleOptions> JET = FabricParticleTypes.complex(JetParticleOptions.CODEC, JetParticleOptions.STREAM_CODEC);
    public static final SimpleParticleType MIST = FabricParticleTypes.simple();
    public static final WaterEffectBlock NOZZLE = nozzle(WaterEffectBlock.Kind.VERTICAL);
    public static final WaterEffectBlock ARC = nozzle(WaterEffectBlock.Kind.ARC);
    public static final WaterEffectBlock MULTI = nozzle(WaterEffectBlock.Kind.MULTI);
    public static final WaterEffectBlock MUSICAL = nozzle(WaterEffectBlock.Kind.MUSICAL);
    public static final WaterEffectBlock WATERFALL = new WaterEffectBlock(BlockBehaviour.Properties.of().strength(2F)
            .sound(SoundType.METAL).noOcclusion().noCollission(), WaterEffectBlock.Kind.MIST);
    public static BlockEntityType<WaterEffectBlockEntity> ENTITY;

    private static WaterEffectBlock nozzle(WaterEffectBlock.Kind kind) {
        int light = kind == WaterEffectBlock.Kind.MUSICAL ? 9 : 0;
        return new WaterEffectBlock(BlockBehaviour.Properties.of().strength(2F).sound(SoundType.METAL).noOcclusion()
                .lightLevel(state -> light), kind);
    }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("wagyumon", path); }
    public static void register() {
        Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("water_jet"), JET);
        Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("water_mist"), MIST);
        block("fountain_nozzle", NOZZLE);
        block("fountain_arc", ARC);
        block("fountain_multi", MULTI);
        block("fountain_musical", MUSICAL);
        block("waterfall_mist", WATERFALL);
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("water_effect"),
                FabricBlockEntityTypeBuilder.create(WaterEffectBlockEntity::new, NOZZLE, ARC, MULTI, MUSICAL, WATERFALL).build());
    }
    private static void block(String name, Block block) {
        Registry.register(BuiltInRegistries.BLOCK, id(name), block);
        Registry.register(BuiltInRegistries.ITEM, id(name), new BlockItem(block, new Item.Properties()));
    }
    private WaterEffects() {}
}
