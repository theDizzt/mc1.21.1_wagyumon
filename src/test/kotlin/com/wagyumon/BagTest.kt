package com.wagyumon

import net.minecraft.SharedConstants
import net.minecraft.core.RegistryAccess
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.Bootstrap
import net.minecraft.world.ContainerHelper
import net.minecraft.world.SimpleContainer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BagTest {
    @Test fun sortAllRowsAndRespectComponents() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        val bag = SimpleContainer(54)
        bag.setItem(0, ItemStack(Items.DIAMOND, 42))
        bag.setItem(25, ItemStack(Items.DIAMOND, 4).apply {
            set(DataComponents.CUSTOM_NAME, Component.literal("보관용"))
        })
        bag.setItem(42, ItemStack(Items.APPLE, 3))
        bag.setItem(53, ItemStack(Items.DIAMOND, 29))
        repeat(2) {
            Bag.sort(bag)
            assertEquals(Items.APPLE, bag.getItem(0).item)
            assertEquals(listOf(3, 64, 4, 7), bag.items.take(4).map { it.count })
            assertEquals("보관용", bag.getItem(2).hoverName.string)
            assertTrue(bag.items.drop(4).all { it.isEmpty })
        }
    }

    @Test fun fullBagAndSmallStackLimit() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        val bag = SimpleContainer(54)
        Bag.sort(bag)
        assertTrue(bag.isEmpty)
        repeat(52) { bag.setItem(it, ItemStack(Items.IRON_SWORD)) }
        bag.setItem(52, ItemStack(Items.ENDER_PEARL, 14))
        bag.setItem(53, ItemStack(Items.ENDER_PEARL, 7))
        Bag.sort(bag)
        assertEquals(listOf(16, 5), bag.items.take(2).map { it.count })
        assertTrue(bag.items.drop(2).all { it.item == Items.IRON_SWORD && it.count == 1 })
    }

    @Test fun saveLoadAndRespawn() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        val access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)
        val bag = SimpleContainer(54)
        bag.setItem(0, ItemStack(Items.DIAMOND, 3))
        bag.setItem(53, ItemStack(Items.APPLE, 9))
        val saved = ContainerHelper.saveAllItems(CompoundTag(), bag.items, access)
        val loaded = SimpleContainer(54)
        ContainerHelper.loadAllItems(saved, loaded.items, access)
        val next = SimpleContainer(54)
        Bag.copyItems(loaded, next)
        assertEquals(3, next.getItem(0).count)
        assertTrue(next.getItem(27).isEmpty)
        assertEquals(Items.APPLE, next.getItem(53).item)
        next.getItem(53).shrink(1)
        assertEquals(9, loaded.getItem(53).count)
    }
}
