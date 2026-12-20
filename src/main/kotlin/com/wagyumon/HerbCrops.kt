package com.wagyumon

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.CreativeModeTabs
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemNameBlockItem
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.CropBlock
import net.minecraft.world.level.block.state.BlockBehaviour

object HerbCrops {
    private class Herb : CropBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.WHEAT)) {
        lateinit var seeds: Item
        override fun getBaseSeedId() = seeds
    }

    private val crops = listOf("tea", "mint", "chamomile", "lavender").associateWith { Herb() }
    val blocks: Collection<CropBlock> get() = crops.values
    private fun id(name: String) = ResourceLocation.fromNamespaceAndPath("wagyumon", name)

    fun register() {
        val ingredients = mutableListOf<Item>()
        for ((name, crop) in crops) {
            Registry.register(BuiltInRegistries.BLOCK, id(name + "_crop"), crop)
            crop.seeds = Registry.register(BuiltInRegistries.ITEM, id(name + "_seeds"),
                ItemNameBlockItem(crop, Item.Properties()))
            ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.NATURAL_BLOCKS).register { it.accept(crop.seeds) }
            val harvest = if (name == "tea" || name == "mint") name + "_leaves" else name
            ingredients += Registry.register(BuiltInRegistries.ITEM, id(harvest), Item(Item.Properties()))
        }
        ingredients += Registry.register(BuiltInRegistries.ITEM, id("matcha"), Item(Item.Properties()))
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS).register { entries ->
            ingredients.forEach { entries.accept(it) }
        }
    }
}
