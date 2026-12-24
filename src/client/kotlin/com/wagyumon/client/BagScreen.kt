package com.wagyumon.client

import com.wagyumon.Bag
import com.wagyumon.client.pokedex.DexButton
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.Slot

class BagScreen(menu: ChestMenu, inv: Inventory, title: Component) :
    AbstractContainerScreen<ChestMenu>(menu, inv, title) {
    private val texture = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png")
    private var firstRow = 0
    private lateinit var sortButton: DexButton

    private fun canSort() = menu.carried.isEmpty && !isQuickCrafting && !isDragging

    override fun init() {
        super.init()
        sortButton = addRenderableWidget(DexButton(leftPos + 50, topPos + 2, 58, 14,
            Component.translatable("gui.wagyumon.bag.sort").string, { 0xFF247E84.toInt() }) {
            if (canSort()) {
                minecraft?.gameMode?.handleInventoryButtonClick(menu.containerId, Bag.SORT)
                firstRow = 0
                layoutRows()
            }
        })
        sortButton.tooltip = Tooltip.create(Component.translatable("gui.wagyumon.bag.sort_hint"))
    }

    init {
        imageHeight = 168
        inventoryLabelY = 74
        layoutRows()
    }

    // Slot indices stay in sync with the six-row server menu even when off screen.
    private fun layoutRows() {
        menu.slots.forEachIndexed { i, slot ->
            val row = i / 9 - firstRow
            val shown = i >= 54 || row in 0..2
            val y = when {
                !shown -> -10000
                i < 54 -> 18 + row * 18
                i >= 81 -> 144
                else -> 85 + (i / 9 - 6) * 18
            }
            menu.slots[i] = object : Slot(slot.container, slot.containerSlot, slot.x, y) {
                override fun isActive() = shown
            }.apply { index = i }
        }
    }

    override fun mouseScrolled(x: Double, y: Double, dx: Double, dy: Double): Boolean {
        if (dy == 0.0 || isQuickCrafting || !menu.carried.isEmpty || isDragging) return false
        firstRow = (firstRow + if (dy < 0) 1 else -1).coerceIn(0, 3)
        layoutRows()
        return true
    }

    override fun renderBg(g: GuiGraphics, delta: Float, mx: Int, my: Int) {
        g.blit(texture, leftPos, topPos, 0, 0, 176, 71)
        g.blit(texture, leftPos, topPos + 71, 0, 126, 176, 96)
        val x = leftPos + 170
        val y = topPos + 18
        g.fill(x, y, x + 3, y + 52, 0xFF737373.toInt())
        val start = y + firstRow * 26 / 3
        g.fill(x, start, x + 3, start + 26, 0xFF247E84.toInt())
        g.drawString(font, "↕  ${firstRow + 1}–${firstRow + 3} / 6", leftPos + 114, topPos + 6, 0x334649, false)
    }

    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        sortButton.active = canSort()
        super.render(g, mx, my, delta)
        renderTooltip(g, mx, my)
    }
}
