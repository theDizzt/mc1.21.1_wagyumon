package com.wagyumon.feature.signboard;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

public final class SignBoards {
    public static final SignBoardBlock BLOCK = new SignBoardBlock(BlockBehaviour.Properties.of()
            .strength(2.5F).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
    public static BlockEntityType<SignBoardEntity> ENTITY;
    public static void register() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("wagyumon", "sign_board");
        Registry.register(BuiltInRegistries.BLOCK, id, BLOCK);
        BlockItem item = Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(BLOCK, new Item.Properties()));
        ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id,
                FabricBlockEntityTypeBuilder.create(SignBoardEntity::new, BLOCK).build());
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries -> entries.accept(item));
    }
    private SignBoards() {}
}
