package com.wagyumon.client

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.keybind.keybinds.SummaryBinding
import com.wagyumon.client.mixin.ContainerScreenAccessor
import com.wagyumon.client.pokedex.DexGridScreen
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import com.wagyumon.client.economy.MoneyClient
import com.wagyumon.client.pokedex.DexDraw
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import com.wagyumon.client.tm.TmClient
import com.wagyumon.feature.tm.TmRequest
import net.minecraft.network.chat.Component

object InventoryQuickMenu {
    private enum class Shortcut(val key: String, val tint: Int) {
        MAP("town_map", 0xFF65DFBB.toInt()),
        DEX("pokedex", 0xFFFF827D.toInt()),
        PARTY("party", 0xFF80C4FF.toInt()),
        TM("tm", 0xFFC4A3FF.toInt()),
        BAG("bag", 0xFFFFBC69.toInt()),
        CARD("card", 0xFFF999C9.toInt());

        fun draw(g: GuiGraphics, x: Int, y: Int, color: Int) {
            val ink = 0xFF192738.toInt()
            fun rect(l: Int, t: Int, r: Int, b: Int, c: Int = color) = g.fill(x + l, y + t, x + r, y + b, c)
            when (this) {
                MAP -> {
                    rect(0, 2, 3, 11); rect(4, 1, 7, 10); rect(8, 2, 11, 11)
                    DexDraw.disc(g, x + 5, y + 4, 3, ink)
                    DexDraw.disc(g, x + 5, y + 4, 2, color)
                    rect(5, 4, 6, 5, ink); rect(5, 6, 6, 8)
                }
                DEX -> {
                    rect(1, 0, 10, 11); rect(3, 2, 8, 6, ink)
                    rect(3, 8, 6, 9, ink); rect(7, 8, 8, 9, ink)
                    rect(0, 2, 2, 4); rect(0, 7, 2, 9)
                }
                PARTY -> {
                    DexDraw.disc(g, x + 5, y + 5, 5, color)
                    rect(0, 5, 11, 6, ink)
                    DexDraw.disc(g, x + 5, y + 5, 2, ink)
                    DexDraw.disc(g, x + 5, y + 5, 1, color)
                }
                TM -> {
                    DexDraw.disc(g, x + 5, y + 5, 5, color)
                    DexDraw.disc(g, x + 5, y + 5, 2, ink)
                    rect(2, 3, 3, 5, ink); rect(3, 2, 5, 3, ink); rect(7, 7, 9, 8, ink)
                }
                BAG -> {
                    rect(3, 0, 8, 3); rect(4, 1, 7, 2, ink)
                    rect(1, 3, 10, 11); rect(2, 2, 9, 4); rect(0, 6, 11, 10)
                    rect(3, 5, 8, 6, ink); rect(2, 7, 9, 10, ink); rect(3, 8, 8, 10)
                }
                CARD -> {
                    rect(0, 1, 12, 10); rect(2, 3, 5, 6, ink); rect(1, 7, 6, 9, ink)
                    rect(7, 4, 11, 5, ink); rect(7, 6, 10, 7, ink)
                }
            }
        }
    }

    private class MenuButton(val shortcut: Shortcut, val action: () -> Unit) :
        AbstractButton(0, 0, 90, 18, Component.translatable("gui.wagyumon.quick_menu.${shortcut.key}")) {
        override fun onPress() = action()
        override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
        override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            val hover = active && isHoveredOrFocused
            val tint = if (active) shortcut.tint else 0xFF778498.toInt()
            val base = 0xFF1B293D.toInt()
            val surface = if (hover) DexDraw.mix(base, tint, .22f) else base
            DexDraw.roundRect(g, x, y, width, height, if (hover) tint else 0xFF101A2A.toInt(), 4f)
            DexDraw.roundRect(g, x + 1, y + 1, width - 2, height - 2, DexDraw.lighten(surface, .055f), 3f, surface)
            val wide = width >= 74
            if (width >= 54) shortcut.draw(g, x + 5, y + 3, tint)
            val label = DexDraw.bold(message.string)
            val font = net.minecraft.client.Minecraft.getInstance().font
            val textWidth = font.width(label).coerceAtLeast(1)
            val start = if (width >= 54) 21 else 3
            val scale = minOf(1f, (width - start - if (wide) 13f else 3f) / textWidth)
            val offset = if (width >= 54) start.toFloat() else (width - textWidth * scale) / 2
            DexDraw.scaled(g, font, label, x + offset, y + 9f - 4f * scale, scale,
                if (hover || !active) tint else 0xFFF3F7FF.toInt())
            if (wide) {
                val dx = x + width - if (hover) 8 else 10
                val c = if (hover) tint else 0xFF8294AA.toInt()
                for (i in -2..2) {
                    val px = dx + 2 - kotlin.math.abs(i)
                    g.fill(px, y + 9 + i, px + 2, y + 10 + i, c)
                }
            }
        }
    }

    fun register() {
        ScreenEvents.AFTER_INIT.register { client, screen, _, _ ->
            val creative = screen is CreativeModeInventoryScreen
            if (!creative && screen !is InventoryScreen) return@register
            val menu = (screen as AbstractContainerScreen<*>).menu
            val panel = screen as ContainerScreenAccessor
            val map = MenuButton(Shortcut.MAP) { client.connection?.sendCommand("wagyumon townmap") }
            val dex = MenuButton(Shortcut.DEX) { DexGridScreen.open() }
            val party = MenuButton(Shortcut.PARTY) { SummaryBinding.onPress() }
            val tm = MenuButton(Shortcut.TM) { TmClient.send(TmRequest("case_open")) }
            val bag = MenuButton(Shortcut.BAG) { client.connection?.sendCommand("wagyumon bag") }
            val card = MenuButton(Shortcut.CARD) { client.connection?.sendCommand("wagyumon card") }
            val buttons = listOf(map, dex, party, tm, bag, card)
            Screens.getButtons(screen).addAll(buttons)

            var moneyX = 0
            var moneyY = 0
            var moneyWidth = 0
            fun position() {
                val top = panel.`wagyumon$getTopPos`()
                val right = panel.`wagyumon$getLeftPos`() + panel.`wagyumon$getImageWidth`() + 2
                val room = screen.width - right
                // Vanilla effect cards use 120px or a compact 32px strip and stack at most 132px apart in total.
                val effects = if (room >= 32) client.player?.activeEffects?.size ?: 0 else 0
                val reserved = when {
                    effects == 0 -> 0
                    room >= 120 -> 124
                    else -> 36
                }
                val under = if (effects == 0) top else top + 36 + minOf(33 * (effects - 1), 132)
                val balance = MoneyClient.balance != null
                val header = if (balance) 22 else 0
                val beside = reserved > 0 && room - reserved >= 62
                val menuTop = if (beside) top else under
                val space = room - if (beside) reserved else 0
                val rowsFit = (screen.height - menuTop - header) / 20
                val columns = when {
                    space >= 56 && rowsFit >= 6 -> 1
                    space >= 116 && rowsFit >= 3 -> 2
                    else -> buttons.size
                }
                val bar = columns == buttons.size
                val wallet = if (balance) 68 else 0
                val step = if (bar) minOf(64, (screen.width - wallet - 4) / columns)
                    else minOf(96, (space - 2) / columns)
                val blockWidth = columns * step - 2
                val start = if (bar) (screen.width - blockWidth - wallet) / 2 else right + if (beside) reserved else 1
                moneyX = start
                moneyY = if (bar) (top - if (creative) 50 else 22).coerceAtLeast(0) else menuTop
                moneyWidth = if (bar) wallet - 3 else blockWidth
                buttons.forEachIndexed { i, b ->
                    b.width = step - 2
                    b.x = start + (if (bar) wallet else 0) + i % columns * step
                    b.y = moneyY + (if (bar) 0 else header) + i / columns * 20
                    b.active = menu.carried.isEmpty
                }
                party.active = party.active && CobblemonClient.storage.selectedSlot >= 0
            }
            position()
            ScreenEvents.beforeRender(screen).register { _, _, _, _, _ -> position() }
            ScreenEvents.afterRender(screen).register { _, g, _, _, _ ->
                if (moneyWidth > 0) MoneyClient.draw(g, moneyX, moneyY, moneyWidth)
            }
        }
    }
}
