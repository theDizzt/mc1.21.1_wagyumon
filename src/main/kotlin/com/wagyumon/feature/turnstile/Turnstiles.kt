package com.wagyumon.feature.turnstile

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.CreativeModeTabs
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.properties.WoodType

object Turnstiles {
    fun register() {
        val id = ResourceLocation.fromNamespaceAndPath("wagyumon", "turnstile")
        val block = FenceGateBlock(WoodType.OAK, BlockBehaviour.Properties.of().strength(3.5f).sound(SoundType.METAL).noOcclusion())
        Registry.register(BuiltInRegistries.BLOCK, id, block)
        val item = Registry.register(BuiltInRegistries.ITEM, id, BlockItem(block, Item.Properties()))
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.REDSTONE_BLOCKS).register { it.accept(item) }
    }
}
