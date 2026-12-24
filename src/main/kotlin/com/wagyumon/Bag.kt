package com.wagyumon

import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.flag.FeatureFlags
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.MenuType

object Bag {
    const val SORT = 0
    interface Owner { fun wagyumonBag(): SimpleContainer }
    val type: MenuType<ChestMenu> = MenuType(::clientMenu, FeatureFlags.VANILLA_SET)
    private fun clientMenu(id: Int, inv: net.minecraft.world.entity.player.Inventory) =
        ChestMenu(type, id, inv, SimpleContainer(54), 6)

    @JvmStatic fun copyItems(from: SimpleContainer, to: SimpleContainer) {
        for (i in 0 until from.containerSize) to.setItem(i, from.getItem(i).copy())
    }

    /** Build the complete result before replacing any slot. Equal IDs retain their original order. */
    internal fun sort(storage: SimpleContainer) {
        val groups = storage.items.filterNot { it.isEmpty }
            .groupBy { BuiltInRegistries.ITEM.getKey(it.item) }
        val result = ArrayList<ItemStack>(storage.containerSize)
        for (id in groups.keys.sortedWith(compareBy({ it.namespace }, { it.path }))) {
            val start = result.size
            for (source in groups.getValue(id)) {
                val stack = source.copy()
                if (stack.isStackable) {
                    for (i in start until result.size) {
                        val target = result[i]
                        val room = storage.getMaxStackSize(target) - target.count
                        if (room <= 0 || !ItemStack.isSameItemSameComponents(target, stack)) continue
                        val count = minOf(room, stack.count)
                        target.grow(count)
                        stack.shrink(count)
                        if (stack.isEmpty) break
                    }
                }
                if (!stack.isEmpty) result.add(stack)
            }
        }
        for (i in storage.items.indices) storage.items[i] = result.getOrNull(i) ?: ItemStack.EMPTY
        storage.setChanged()
    }

    fun register() {
        Registry.register(BuiltInRegistries.MENU, ResourceLocation.fromNamespaceAndPath("wagyumon", "bag"), type)
    }

    fun open(player: ServerPlayer): Int {
        if (!player.isAlive || player.isSpectator || !player.containerMenu.carried.isEmpty) return 0
        val storage = (player as Owner).wagyumonBag()
        return if (player.openMenu(SimpleMenuProvider({ id, inv, _ ->
            object : ChestMenu(type, id, inv, storage, 6) {
                override fun clickMenuButton(sender: Player, button: Int): Boolean {
                    if (button != SORT || sender !== player || sender.containerMenu !== this ||
                        !sender.isAlive || sender.isSpectator || !carried.isEmpty || !stillValid(sender)) return false
                    sort(storage)
                    broadcastChanges()
                    return true
                }
            }
        }, Component.translatable("gui.wagyumon.quick_menu.bag"))).isPresent) 1 else 0
    }
}
