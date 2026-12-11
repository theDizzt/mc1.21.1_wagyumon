package com.wagyumon.feature.gatedisplay;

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

/** Gate LED display: blocks placed side by side (also around corners and up/down steps) form one display. */
public final class GateDisplays {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("wagyumon", "gate_display");
    public static final GateDisplayBlock BLOCK = new GateDisplayBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLACK).strength(3.5F).sound(SoundType.METAL).lightLevel(state -> 7));
    public static BlockEntityType<GateDisplayEntity> ENTITY;

    public static void register() {
        Registry.register(BuiltInRegistries.BLOCK, ID, BLOCK);
        Registry.register(BuiltInRegistries.ITEM, ID, new BlockItem(BLOCK, new Item.Properties()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ID,
                FabricBlockEntityTypeBuilder.create(GateDisplayEntity::new, BLOCK).build());
    }
    private GateDisplays() {}
}
