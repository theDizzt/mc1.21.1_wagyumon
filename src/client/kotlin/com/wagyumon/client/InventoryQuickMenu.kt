package com.wagyumon.client

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.keybind.keybinds.SummaryBinding
import com.wagyumon.client.mixin.ContainerScreenAccessor
import com.wagyumon.client.pokedex.DexGridScreen
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import com.wagyumon.client.tm.TmClient
import com.wagyumon.feature.tm.TmRequest
import net.minecraft.network.chat.Component

object InventoryQuickMenu {
    fun register() {
        ScreenEvents.AFTER_INIT.register { client, screen, _, _ ->
            val creative = screen is CreativeModeInventoryScreen
            if (!creative && screen !is InventoryScreen) return@register
            val menu = (screen as AbstractContainerScreen<*>).menu
            val panel = screen as ContainerScreenAccessor
            fun button(key: String, action: () -> Unit): Button =
                Button.builder(Component.translatable("gui.wagyumon.quick_menu.$key")) { action() }
                    .size(if (creative) 48 else 42, 18).build()

            val map = button("town_map") { client.connection?.sendCommand("wagyumon townmap") }
            val dex = button("pokedex") { DexGridScreen.open() }
            val party = button("party") { SummaryBinding.onPress() }
            val tm = button("tm") { TmClient.send(TmRequest("case_open")) }
            val bag = button("bag") { client.connection?.sendCommand("wagyumon bag") }
            val buttons = listOf(map, dex, party, tm, bag)
            Screens.getButtons(screen).addAll(buttons)

            fun position() {
                val left = panel.`wagyumon$getLeftPos`()
                val top = panel.`wagyumon$getTopPos`()
                buttons.forEachIndexed { i, b ->
                    // Creative tabs occupy both horizontal edges. Survival has room above the crafting grid.
                    b.x = if (creative) (left - b.width - 3).coerceAtLeast(0) else (left - 21).coerceIn(0, maxOf(0, screen.width - 218)) + i * (b.width + 2)
                    b.y = if (creative) top + i * 20 else (top - b.height - 2).coerceAtLeast(0)
                    b.active = menu.carried.isEmpty
                }
                party.active = party.active && CobblemonClient.storage.selectedSlot >= 0
            }
            position()
            ScreenEvents.beforeRender(screen).register { _, _, _, _, _ -> position() }
        }
    }
}
