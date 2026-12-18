package com.wagyumon

import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.flag.FeatureFlags
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.MenuType

object Bag {
    interface Owner { fun wagyumonBag(): SimpleContainer }
    val type: MenuType<ChestMenu> = MenuType(::clientMenu, FeatureFlags.VANILLA_SET)
    private fun clientMenu(id: Int, inv: net.minecraft.world.entity.player.Inventory) =
        ChestMenu(type, id, inv, SimpleContainer(54), 6)

    @JvmStatic fun copyItems(from: SimpleContainer, to: SimpleContainer) {
        for (i in 0 until from.containerSize) to.setItem(i, from.getItem(i).copy())
    }

    fun register() {
        Registry.register(BuiltInRegistries.MENU, ResourceLocation.fromNamespaceAndPath("wagyumon", "bag"), type)
    }

    fun open(player: ServerPlayer): Int {
        if (!player.isAlive || player.isSpectator || !player.containerMenu.carried.isEmpty) return 0
        val storage = (player as Owner).wagyumonBag()
        return if (player.openMenu(SimpleMenuProvider({ id, inv, _ ->
            ChestMenu(type, id, inv, storage, 6)
        }, Component.translatable("gui.wagyumon.quick_menu.bag"))).isPresent) 1 else 0
    }
}
