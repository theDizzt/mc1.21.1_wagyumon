package com.wagyumon.feature.polesign;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

public final class PoleSigns {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("wagyumon", "pole_sign");
    public static final PoleSignBlock BLOCK = new PoleSignBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLACK).strength(3.5F).sound(SoundType.METAL).noOcclusion()
            .pushReaction(PushReaction.BLOCK).lightLevel(state -> state.getValue(PoleSignBlock.PART) == 0 ? 0 : 12));
    public static BlockEntityType<PoleSignBlockEntity> ENTITY;
    public static void register() {
        Registry.register(BuiltInRegistries.BLOCK, ID, BLOCK);
        BlockItem item = Registry.register(BuiltInRegistries.ITEM, ID, new BlockItem(BLOCK, new Item.Properties()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ID,
                FabricBlockEntityTypeBuilder.create(PoleSignBlockEntity::new, BLOCK).build());
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries -> entries.accept(item));
    }
    private PoleSigns() {}
}
