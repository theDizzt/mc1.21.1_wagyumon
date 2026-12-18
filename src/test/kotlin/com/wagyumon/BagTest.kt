package com.wagyumon

import net.minecraft.SharedConstants
import net.minecraft.core.RegistryAccess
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
