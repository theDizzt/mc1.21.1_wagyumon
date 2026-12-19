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
                    .size(48, 18).build()

            val map = button("town_map") { client.connection?.sendCommand("wagyumon townmap") }
            val dex = button("pokedex") { DexGridScreen.open() }
            val party = button("party") { SummaryBinding.onPress() }
            val tm = button("tm") { TmClient.send(TmRequest("case_open")) }
            val bag = button("bag") { client.connection?.sendCommand("wagyumon bag") }
            val card = button("card") { client.connection?.sendCommand("wagyumon card") }
            val buttons = listOf(map, dex, party, tm, bag, card)
            Screens.getButtons(screen).addAll(buttons)

            fun position() {
                val left = panel.`wagyumon$getLeftPos`()
                val top = panel.`wagyumon$getTopPos`()
                val right = left + panel.`wagyumon$getImageWidth`() + 2
                val startY = top + if (com.wagyumon.client.economy.MoneyClient.balance != null) 20 else 0
                val available = screen.width - right
                val above = available < 42
                val buttonWidth = if (above) minOf(48, screen.width / buttons.size - 2) else minOf(86, available - 1)
                val rowWidth = buttons.size * (buttonWidth + 2) - 2
                val rowStart = (right - 2 - rowWidth).coerceIn(0, maxOf(0, screen.width - rowWidth))
                buttons.forEachIndexed { i, b ->
                    b.width = buttonWidth
                    b.x = if (above) rowStart + i * (buttonWidth + 2) else right
                    b.y = if (above) maxOf(0, top - (if (creative) 50 else 20)) else startY + i * 20
                    b.active = menu.carried.isEmpty
                }
                party.active = party.active && CobblemonClient.storage.selectedSlot >= 0
            }
            position()
            ScreenEvents.beforeRender(screen).register { _, _, _, _, _ -> position() }
        }
    }
}
