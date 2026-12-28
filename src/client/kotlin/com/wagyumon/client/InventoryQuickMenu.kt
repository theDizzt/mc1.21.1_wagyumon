package com.wagyumon.client

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.keybind.keybinds.SummaryBinding
import com.wagyumon.client.mixin.ContainerScreenAccessor
import com.wagyumon.client.pokedex.DexGridScreen
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import com.wagyumon.client.economy.MoneyClient
import com.wagyumon.client.editor.LightTheme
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
        CARD("card", 0xFFF999C9.toInt()),
        HUD("hud", 0xFF79B5D9.toInt());

        fun draw(g: GuiGraphics, x: Int, y: Int, color: Int, surface: Int) {
            val pose = g.pose()
            pose.pushPose()
            pose.translate(x.toFloat(), y.toFloat(), 0f)
            pose.scale(.46f, .46f, 1f)
            fun dot(cx: Int, cy: Int, r: Int, c: Int = color) = DexDraw.disc(g, cx, cy, r, c)
            fun line(x1: Int, y1: Int, x2: Int, y2: Int, c: Int = color) {
                val angle = kotlin.math.atan2((y2 - y1).toFloat(), (x2 - x1).toFloat())
                val length = kotlin.math.hypot((x2 - x1).toFloat(), (y2 - y1).toFloat())
                pose.pushPose()
                pose.translate(x1.toFloat(), y1.toFloat(), 0f)
                pose.mulPose(com.mojang.math.Axis.ZP.rotation(angle))
                pose.scale(length, 1f, 1f)
                g.fill(0, -1, 1, 1, c)
                pose.popPose()
                dot(x1, y1, 1, c)
                dot(x2, y2, 1, c)
            }
            when (this) {
                MAP -> {
                    dot(12, 9, 8)
                    line(5, 13, 12, 22)
                    line(19, 13, 12, 22)
                    dot(12, 9, 3, surface)
                }
                DEX -> {
                    for (side in listOf(-1, 1)) {
                        val edge = 12 + side * 10
                        line(12, 6, edge, 3)
                        line(edge, 3, edge, 18)
                        line(edge, 18, 12, 21)
                        line(12 + side * 3, 10, edge - side * 3, 9)
                    }
                    line(12, 6, 12, 21)
                }
                PARTY -> {
                    dot(12, 12, 11)
                    dot(12, 12, 8, surface)
                    line(3, 12, 21, 12)
                    dot(12, 12, 5)
                    dot(12, 12, 2, surface)
                }
                TM -> {
                    dot(12, 12, 11)
                    dot(12, 12, 4, surface)
                    line(5, 10, 9, 5, surface)
                    line(15, 19, 19, 14, surface)
                }
                BAG -> {
                    DexDraw.roundRect(g, 8, 1, 8, 8, color, 3f)
                    DexDraw.roundRect(g, 10, 3, 4, 5, surface, 2f)
                    DexDraw.roundRect(g, 3, 5, 18, 18, color, 6f)
                    DexDraw.roundRect(g, 6, 13, 12, 7, surface, 2f)
                    line(8, 16, 16, 16)
                }
                CARD -> {
                    DexDraw.roundRect(g, 0, 4, 24, 16, color, 3f)
                    dot(7, 10, 3, surface)
                    DexDraw.roundRect(g, 3, 14, 8, 3, surface, 1.5f)
                    line(14, 10, 20, 10, surface)
                    line(14, 14, 18, 14, surface)
                }
                HUD -> {
                    for (i in 0..2) {
                        val cy = 5 + 7 * i
                        val cx = if (i == 1) 16 else 8
                        line(2, cy, 22, cy)
                        dot(cx, cy, 3)
                        dot(cx, cy, 1, surface)
                    }
                }
            }
            pose.popPose()
        }
    }

    private class MenuButton(val shortcut: Shortcut, val action: () -> Unit) :
        AbstractButton(0, 0, 76, 15, Component.translatable("gui.wagyumon.quick_menu.${shortcut.key}")) {
        override fun onPress() = action()
        override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
        override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            val hover = active && isHoveredOrFocused
            val tint = if (active) DexDraw.darken(shortcut.tint, .23f) else 0xFF778498.toInt()
            val base = -1
            val surface = if (hover) LightTheme.ACCENT_PALE else base
            DexDraw.roundRect(g, x, y, width, height, if (hover) LightTheme.ACCENT else LightTheme.ACCENT_BORDER, 4f)
            DexDraw.roundRect(g, x + 1, y + 1, width - 2, height - 2, surface, 3f)
            val wide = width >= 74
            if (width >= 54) shortcut.draw(g, x + 4, y + 2, tint, surface)
            val label = DexDraw.bold(message.string)
            val font = net.minecraft.client.Minecraft.getInstance().font
            val textWidth = font.width(label).coerceAtLeast(1)
            val start = if (width >= 54) 18 else 3
            val scale = minOf(.88f, (width - start - if (wide) 13f else 3f) / textWidth)
            val offset = if (width >= 54) start.toFloat() else (width - textWidth * scale) / 2
            DexDraw.scaled(g, font, label, x + offset, y + 7.5f - 4f * scale, scale,
                if (active) 0xFF223B55.toInt() else tint)
            if (wide) {
                val dx = x + width - if (hover) 8 else 10
                val c = if (hover) tint else 0xFF8294AA.toInt()
                val pose = g.pose()
                for (angle in intArrayOf(-135, 135)) {
                    pose.pushPose()
                    pose.translate(dx + 2f, y + 7.5f, 0f)
                    pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(angle.toFloat()))
                    pose.scale(1f, .6f, 1f)
                    g.fill(0, -1, 4, 1, c)
                    pose.popPose()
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
            val hud = MenuButton(Shortcut.HUD) { client.setScreen(com.wagyumon.client.townmap.HudSettingsScreen(screen)) }
            val buttons = listOf(map, dex, party, tm, bag, card, hud)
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
                val header = if (balance) 18 else 0
                val beside = reserved > 0 && room - reserved >= 62
                val menuTop = if (beside) top else under
                val space = room - if (beside) reserved else 0
                val rowsFit = (screen.height - menuTop - header) / 17
                val columns = when {
                    space >= 56 && rowsFit >= buttons.size -> 1
                    space >= 116 && rowsFit * 2 >= buttons.size -> 2
                    else -> buttons.size
                }
                val bar = columns == buttons.size
                val wallet = if (balance) 80 else 0
                val step = if (bar) minOf(64, (screen.width - wallet - 4) / columns)
                    else minOf(78, (space - 2) / columns)
                val blockWidth = columns * step - 2
                val start = if (bar) (screen.width - blockWidth - wallet) / 2 else right + if (beside) reserved else 1
                moneyX = start
                moneyY = if (bar) (top - if (creative) 50 else 22).coerceAtLeast(0) else menuTop
                moneyWidth = if (bar) wallet - 3 else blockWidth
                buttons.forEachIndexed { i, b ->
                    b.width = step - 2
                    b.x = start + (if (bar) wallet else 0) + i % columns * step
                    b.y = moneyY + (if (bar) 0 else header) + i / columns * 17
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
