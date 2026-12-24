package com.wagyumon.client.shop

import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.shop.ShopGrid
import kotlin.math.roundToInt
import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.economy.MoneyRules
import com.wagyumon.feature.shop.ShopConfig
import com.wagyumon.feature.shop.ShopEditorView
import com.wagyumon.feature.shop.ShopEditorViewPayload
import com.wagyumon.feature.shop.ShopLine
import com.wagyumon.feature.shop.ShopRules
import com.wagyumon.feature.shop.ShopTradePayload
import com.wagyumon.feature.shop.ShopView
import com.wagyumon.feature.shop.ShopViewPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import java.util.UUID

/** 와규몬 상점 화면: 사기 / 팔기 탭, 품목 선택 후 수량을 정해 거래한다. 거래는 서버가 확인하고 화면을 갱신해 보낸다. */
class ShopScreen(private var view: ShopView) : Screen(Component.literal(view.name)), com.wagyumon.client.editor.LightEditor {
    private var selling = false
    private var selected = -1
    private var quantity = 1
    private var waiting = false
    private var message = view.message
    private var left = 0
    private var top = 0
    private var panelW = 0
    private var panelH = 0
    private lateinit var grid: ShopGrid
    private val stacks = mutableMapOf<ShopLine, ItemStack>()
    private val prices = mutableMapOf<Long, Component>()
    private var quantityBox: EditBox? = null

    val shopId get() = view.shopId
    private fun lines() = if (selling) view.sell else view.buy
    private fun current() = lines().firstOrNull { it.index == selected }
    private fun stack(line: ShopLine): ItemStack = stacks.getOrPut(line) {
        ResourceLocation.tryParse(line.item)?.let { ItemStack(BuiltInRegistries.ITEM.get(it), line.count) } ?: ItemStack.EMPTY
    }
    private fun held(line: ShopLine): Int {
        val player = minecraft?.player ?: return 0
        val item = stack(line).item
        return (0 until player.inventory.containerSize).sumOf { i -> player.inventory.getItem(i).let { if (it.`is`(item) && !it.isDamaged) it.count else 0 } }
    }
    private fun maxQuantity(line: ShopLine) =
        if (selling) ShopRules.sellable(held(line), line.count) else ShopRules.affordable(view.balance, line.price, line.count)

    fun accept(next: ShopView) {
        stacks.clear()
        prices.clear()
        view = next
        waiting = false
        message = next.message
        if (current() == null) selected = -1
        rebuildWidgets()
    }

    override fun init() {
        grab = -1
        panelW = (width - 16).coerceAtMost(420)
        panelH = (height - 16).coerceAtMost(310)
        left = (width - panelW) / 2; top = (height - panelH) / 2
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 8
        val half = (panelW - 16) / 2
        addRenderableWidget(Button.builder(Component.literal("사기")) { switch(false) }.bounds(left + 8, bodyTop, half - 1, 20).build()).active = selling
        addRenderableWidget(Button.builder(Component.literal("팔기")) { switch(true) }.bounds(left + 9 + half, bodyTop, half - 1, 20).build()).active = !selling

        val footer = top + panelH - 50
        val start = if (::grid.isInitialized) grid.firstRow else 0
        grid = ShopGrid(panelW, panelH, lines().size, start)
        if (current() == null) {
            selected = lines().firstOrNull()?.index ?: -1
            quantity = 1
            grid.firstRow = 0
        }

        // Quantity: − [box] + 최대, then confirm / close.
        val line = current()
        val y = footer
        val minus = addRenderableWidget(Button.builder(Component.literal("−")) { setQuantity(quantity - 1) }.bounds(left + 8, y, 20, 20).build())
        val box = addRenderableWidget(EditBox(font, left + 30, y + 1, 44, 18, Component.literal("수량")))
        box.setMaxLength(3)
        box.setFilter { it.all(Char::isDigit) }
        box.value = quantity.toString()
        box.setResponder { quantity = it.toIntOrNull()?.coerceIn(1, ShopRules.MAX_QUANTITY) ?: 1 }
        quantityBox = box
        val plus = addRenderableWidget(Button.builder(Component.literal("+")) { setQuantity(quantity + 1) }.bounds(left + 76, y, 20, 20).build())
        val max = addRenderableWidget(Button.builder(Component.literal("최대")) { current()?.let { setQuantity(maxQuantity(it)) } }.bounds(left + 98, y, 34, 20).build())
        val confirm = addRenderableWidget(Button.builder(Component.literal(if (selling) "팔기" else "사기")) { trade() }
            .bounds(left + panelW - 120, y, 56, 20).build())
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }.bounds(left + panelW - 62, y, 54, 20).build())
        val enabled = line != null && !waiting
        listOf(minus, plus, max, confirm).forEach { it.active = enabled }
        box.setEditable(enabled)
    }

    private fun switch(sell: Boolean) { selling = sell; selected = -1; quantity = 1; grid.firstRow = 0; rebuildWidgets() }
    private fun setQuantity(value: Int) { quantity = value.coerceIn(1, ShopRules.MAX_QUANTITY); quantityBox?.value = quantity.toString() }

    private fun trade() {
        if (waiting) return
        val line = current() ?: return
        val token = runCatching { UUID.fromString(view.token) }.getOrNull() ?: return
        if (!WagyumonClientNetwork.send(ShopTradePayload(token, selling, line.index, quantity))) { message = "서버에 연결할 수 없습니다."; return }
        waiting = true
        rebuildWidgets()
    }

    private fun hit(mx: Double, my: Double) =
        grid.hit(kotlin.math.floor(mx - left).toInt(), kotlin.math.floor(my - top).toInt())

    private var grab = -1
    private fun scrollTo(y: Int) {
        grid.firstRow = ((y - grid.y - grab) * grid.limit.toDouble() / grid.travel.coerceAtLeast(1)).roundToInt()
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (button != 0) return false
        val y = mouseY.toInt() - top
        if (grid.limit > 0 && mouseX.toInt() - left in grid.right..grid.right + 7 && y in grid.y until grid.bottom) {
            grab = if (y in grid.thumbY until grid.thumbY + grid.thumbHeight) y - grid.thumbY else grid.thumbHeight / 2
            scrollTo(y)
            return true
        }
        val line = lines()[hit(mouseX, mouseY) ?: return false]
        if (selected != line.index) {
            selected = line.index
            setQuantity(1)
        }
        setFocused(null)
        return true
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dx: Double, dy: Double): Boolean {
        if (grab < 0) return super.mouseDragged(mouseX, mouseY, button, dx, dy)
        scrollTo(mouseY.toInt() - top)
        return true
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        grab = -1
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (mouseX.toInt() - left in grid.x..grid.right + 7 && mouseY.toInt() - top in grid.y until grid.bottom && scrollY != 0.0) {
            grid.firstRow -= kotlin.math.sign(scrollY).toInt()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }


    override fun isPauseScreen() = false

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        EditorTheme.frame(g, left, top, left + panelW, top + panelH)
        g.fill(left + 8, top + panelH - 54, left + panelW - 8, top + panelH - 53, LightTheme.DIVIDER)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, font.plainSubstrByWidth(view.name, panelW - 120), left + 10, top + 6, EditorTheme.TEXT, false)
        val balance = "보유 ${MoneyRules.format(view.balance)}"
        g.drawString(font, balance, left + panelW - 8 - font.width(balance), top + 6, 0xFFB7831A.toInt(), false)

        val hover = hit(mouseX.toDouble(), mouseY.toDouble())
        val side = grid.cell - 2
        for (i in grid.first until grid.end) {
            val line = lines()[i]
            val x = left + grid.x + (i - grid.first) % grid.columns * grid.cell
            val y = top + grid.y + (i - grid.first) / grid.columns * grid.cell
            val chosen = line.index == selected
            val bg = when {
                chosen -> LightTheme.ACCENT_SOFT
                i == hover -> LightTheme.ACCENT_PALE
                else -> LightTheme.PANEL
            }
            g.fill(x, y, x + side, y + side, bg)
            g.fill(x + 1, y + side - 12, x + side - 1, y + side - 1, if (chosen) LightTheme.ACCENT_TEXT else -1)
            val stack = stack(line)
            val iconX = x + side / 2 - 8
            val iconY = y + (side - 12 - 16) / 2
            g.renderItem(stack, iconX, iconY)
            g.renderItemDecorations(font, stack, iconX, iconY)
            val price = prices.getOrPut(line.price) { Component.literal(MoneyRules.format(line.price)) }
            centered(g, price, x + side / 2, y + side - 10, side - 4, if (chosen) -1 else LightTheme.ACCENT_TEXT)
            g.renderOutline(x, y, side, side, if (chosen || i == hover) LightTheme.ACCENT else LightTheme.DIVIDER)
        }
        if (grid.limit > 0) {
            val x = left + grid.right + 2
            g.fill(x, top + grid.y, x + 4, top + grid.bottom, LightTheme.TRACK)
            g.fill(x, top + grid.thumbY, x + 4, top + grid.thumbY + grid.thumbHeight, LightTheme.ACCENT)
        }
        val line = current()
        if (line == null) {
            val empty = if (selling) "이 상점은 사들이는 물건이 없습니다." else "살 수 있는 물건이 없습니다."
            centered(g, Component.literal(empty), left + panelW / 2, top + panelH / 2, panelW - 24, LightTheme.TEXT_DIM)
        } else {
            drawDetail(g, line)
        }
        val note = if (waiting) "처리 중…" else message
        g.drawString(font, font.plainSubstrByWidth(note, panelW - 16), left + 8, top + panelH - 22, LightTheme.TEXT_DIM, false)
        val tooltip = hover?.let { lines()[it] } ?: line?.takeIf {
            mouseX in left + grid.right + 10 until left + panelW - 8 && mouseY in top + grid.y until top + panelH - 54
        }
        tooltip?.let { g.renderTooltip(font, stack(it), mouseX, mouseY) }
    }

    private fun centered(g: GuiGraphics, text: Component, cx: Int, y: Int, width: Int, color: Int) {
        val w = font.width(text).coerceAtLeast(1)
        val scale = minOf(1f, width.toFloat() / w)
        DexDraw.scaled(g, font, text, cx - w * scale / 2, y + (1f - scale) * 4, scale, color)
    }

    private fun drawDetail(g: GuiGraphics, line: ShopLine) {
        val x = left + grid.right + 10
        val y = top + grid.y
        val right = left + panelW - 8
        val bottom = top + panelH - 56
        val cx = (x + right) / 2
        val w = right - x - 10
        val item = stack(line)
        val size = (bottom - y - 84).coerceIn(16, 64)
        g.fill(x, y, right, bottom, LightTheme.ACCENT_PALE)
        g.fill(x, bottom - 32, right, bottom, LightTheme.ACCENT_SOFT)
        g.pose().pushPose()
        g.pose().translate((cx - size / 2).toFloat(), (y + (bottom - y - 74 - size) / 2).toFloat(), 0f)
        g.pose().scale(size / 16f, size / 16f, 1f)
        g.renderItem(item, 0, 0)
        g.pose().popPose()
        centered(g, DexDraw.bold(item.hoverName.string), cx, bottom - 73, w, LightTheme.TEXT)
        centered(g, Component.literal("보유 ${held(line)}개 · 묶음 ${line.count}개"), cx, bottom - 59, w, LightTheme.TEXT_DIM)
        centered(g, Component.literal("묶음당 ${MoneyRules.format(line.price)}"), cx, bottom - 46, w, LightTheme.ACCENT_TEXT)
        val total = ShopRules.total(line.price, quantity)
        val label = if (selling) "받을 금액" else "합계"
        centered(g, Component.literal("$label · ${line.count * quantity}개"), cx, bottom - 28, w, LightTheme.TEXT)
        centered(g, DexDraw.bold(total?.let { MoneyRules.format(it) } ?: "수량 확인"), cx, bottom - 15, w,
            if (total == null || quantity > maxQuantity(line)) LightTheme.BAD else LightTheme.ACCENT_TEXT)
    }
}


object ShopClient {
    fun register() {
        WagyumonClientNetwork.receive(ShopViewPayload.TYPE) { payload, client ->
            if (client.player == null) return@receive
            val view = ShopConfig.gson.fromJson(payload.json, ShopView::class.java)
            val current = client.screen
            if (current is ShopScreen && current.shopId == view.shopId) current.accept(view) else client.setScreen(ShopScreen(view))
        }
        WagyumonClientNetwork.receive(ShopEditorViewPayload.TYPE) { payload, client ->
            if (client.player == null) return@receive
            val view = ShopConfig.gson.fromJson(payload.json, ShopEditorView::class.java)
            val current = client.screen
            if (current is ShopEditorScreen && view.result != "open") current.accept(view)
            else if (view.result != "error") client.setScreen(ShopEditorScreen(view))
            else client.player?.displayClientMessage(Component.literal(view.message), false)
        }
    }
}
