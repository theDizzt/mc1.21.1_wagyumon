package com.wagyumon.feature.statue;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

public final class Statues {
    public static final StatueBlock STATUE = block(StatueBlock.Preset.STATUE);
    public static final StatueBlock MAGIKARP_FOUNTAIN = block(StatueBlock.Preset.MAGIKARP);
    public static final StatueBlock RAYQUAZA_FOUNTAIN = block(StatueBlock.Preset.RAYQUAZA);
    public static BlockEntityType<StatueBlockEntity> ENTITY;

    private static StatueBlock block(StatueBlock.Preset preset) {
        return new StatueBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.5F)
                .sound(SoundType.STONE).noOcclusion().pushReaction(PushReaction.BLOCK), preset);
    }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("wagyumon", path); }
    public static void register() {
        register("pokemon_statue", STATUE);
        register("fountain_magikarp", MAGIKARP_FOUNTAIN);
        register("fountain_rayquaza", RAYQUAZA_FOUNTAIN);
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("pokemon_statue"),
                FabricBlockEntityTypeBuilder.create(StatueBlockEntity::new, STATUE, MAGIKARP_FOUNTAIN, RAYQUAZA_FOUNTAIN).build());
    }
    private static void register(String name, StatueBlock block) {
        Registry.register(BuiltInRegistries.BLOCK, id(name), block);
        Registry.register(BuiltInRegistries.ITEM, id(name), new BlockItem(block, new Item.Properties()));
    }
    private Statues() {}
}
