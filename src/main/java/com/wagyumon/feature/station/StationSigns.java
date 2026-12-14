package com.wagyumon.feature.station;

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

public final class StationSigns {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("wagyumon", "station_sign");
    public static final StationSignBlock BLOCK = new StationSignBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLACK).strength(3.5F).sound(SoundType.METAL).noOcclusion());
    public static BlockEntityType<StationSignEntity> ENTITY;
    public static final StationSignBlock ENTRANCE = new StationSignBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLUE).strength(3.5F).sound(SoundType.METAL).noOcclusion());

    public static void register() {
        Registry.register(BuiltInRegistries.BLOCK, ID, BLOCK);
        Registry.register(BuiltInRegistries.ITEM, ID, new BlockItem(BLOCK, new Item.Properties()));
        var entranceId = ResourceLocation.fromNamespaceAndPath("wagyumon", "station_entrance_sign");
        Registry.register(BuiltInRegistries.BLOCK, entranceId, ENTRANCE);
        Registry.register(BuiltInRegistries.ITEM, entranceId, new BlockItem(ENTRANCE, new Item.Properties()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ID,
                FabricBlockEntityTypeBuilder.create(StationSignEntity::new, BLOCK, ENTRANCE).build());
    }
    private StationSigns() {}
}
