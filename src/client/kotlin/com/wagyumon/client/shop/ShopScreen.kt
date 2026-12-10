package com.wagyumon.client.shop

import com.wagyumon.client.editor.EditorScroll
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
class ShopScreen(private var view: ShopView) : Screen(Component.literal(view.name)), com.wagyumon.client.editor.ThemedEditor {
    private var selling = false
    private var selected = -1
    private var quantity = 1
    private var waiting = false
    private var message = view.message
    private var left = 0
    private var top = 0
    private var panelW = 0
    private var panelH = 0
    private val scroll = EditorScroll(22)
    private data class Row(val line: ShopLine, val y: Int)
    private val rows = mutableListOf<Row>()
    private var quantityBox: EditBox? = null

    val shopId get() = view.shopId
    private fun lines() = if (selling) view.sell else view.buy
    private fun current() = lines().firstOrNull { it.index == selected }
    private fun stack(line: ShopLine): ItemStack =
        ResourceLocation.tryParse(line.item)?.let { ItemStack(BuiltInRegistries.ITEM.get(it), line.count) } ?: ItemStack.EMPTY
    private fun held(line: ShopLine): Int {
        val player = minecraft?.player ?: return 0
        val item = stack(line).item
        return (0 until player.inventory.containerSize).sumOf { i -> player.inventory.getItem(i).let { if (it.`is`(item) && !it.isDamaged) it.count else 0 } }
    }
    private fun maxQuantity(line: ShopLine) =
        if (selling) ShopRules.sellable(held(line), line.count) else ShopRules.affordable(view.balance, line.price, line.count)

    fun accept(next: ShopView) {
        view = next
        waiting = false
        message = next.message
        if (current() == null) selected = -1
        rebuildWidgets()
    }

    override fun init() {
        rows.clear()
        panelW = (width - 16).coerceAtMost(340)
        panelH = (height - 16).coerceAtMost(250)
        left = (width - panelW) / 2; top = (height - panelH) / 2
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 8
        val half = (panelW - 16) / 2
        addRenderableWidget(Button.builder(Component.literal("사기")) { switch(false) }.bounds(left + 8, bodyTop, half - 1, 20).build()).active = selling
        addRenderableWidget(Button.builder(Component.literal("팔기")) { switch(true) }.bounds(left + 9 + half, bodyTop, half - 1, 20).build()).active = !selling

        val footer = top + panelH - 50
        scroll.begin(left + 8, bodyTop + 24, panelW - 24, footer - 4)
        lines().forEach { line -> scroll.row(20, 2)?.let { rows += Row(line, it) } }
        if (scroll.finish()) { rebuildWidgets(); return }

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
        val max = addRenderableWidget(Button.builder(Component.literal("최대")) { line?.let { setQuantity(maxQuantity(it)) } }.bounds(left + 98, y, 34, 20).build())
        val confirm = addRenderableWidget(Button.builder(Component.literal(if (selling) "팔기" else "사기")) { trade() }
            .bounds(left + panelW - 120, y, 56, 20).build())
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }.bounds(left + panelW - 62, y, 54, 20).build())
        val enabled = line != null && !waiting
        listOf(minus, plus, max, confirm).forEach { it.active = enabled }
        box.setEditable(enabled)
    }

    private fun switch(sell: Boolean) { selling = sell; selected = -1; quantity = 1; scroll.reset(); rebuildWidgets() }
    private fun setQuantity(value: Int) { quantity = value.coerceIn(1, ShopRules.MAX_QUANTITY); quantityBox?.value = quantity.toString() }

    private fun trade() {
        val line = current() ?: return
        val token = runCatching { UUID.fromString(view.token) }.getOrNull() ?: return
        if (!WagyumonClientNetwork.send(ShopTradePayload(token, selling, line.index, quantity))) { message = "서버에 연결할 수 없습니다."; return }
        waiting = true
        rebuildWidgets()
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val row = rows.firstOrNull { mouseX >= scroll.x && mouseX < scroll.x + scroll.width && mouseY >= it.y && mouseY < it.y + 20 } ?: return false
        if (selected != row.line.index) { selected = row.line.index; quantity = 1; rebuildWidgets() }
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scroll.contains(mouseX, mouseY) && scroll.scroll(scrollY)) { rebuildWidgets(); return true }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun isPauseScreen() = false

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        EditorTheme.frame(g, left, top, left + panelW, top + panelH)
        EditorTheme.inset(g, scroll.x - 2, scroll.top - 2, scroll.x + scroll.width + 10, scroll.bottom + 2)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, font.plainSubstrByWidth(view.name, panelW - 120), left + 10, top + 6, EditorTheme.TEXT, false)
        val balance = "보유 ${MoneyRules.format(view.balance)}"
        g.drawString(font, balance, left + panelW - 8 - font.width(balance), top + 6, 0xFFF4D35E.toInt(), false)

        var hovered: ItemStack? = null
        for (row in rows) {
            val line = row.line
            val x = scroll.x; val w = scroll.width
            val over = mouseX >= x && mouseX < x + w && mouseY >= row.y && mouseY < row.y + 20
            g.fill(x, row.y, x + w, row.y + 20, if (line.index == selected) EditorTheme.ROW_HIGHLIGHT else if (over) EditorTheme.PANEL_LIGHT else EditorTheme.CARD)
            if (line.index == selected) EditorTheme.accentMark(g, x, row.y, 20)
            val stack = stack(line)
            g.renderItem(stack, x + 4, row.y + 2)
            g.renderItemDecorations(font, stack, x + 4, row.y + 2)
            val price = MoneyRules.format(line.price)
            val extra = if (selling) " §7(보유 ${held(line)})" else ""
            val nameW = w - 34 - font.width(price) - 8
            g.drawString(font, font.plainSubstrByWidth(stack.hoverName.string, nameW - font.width(extra.drop(2))) + extra, x + 24, row.y + 6, EditorTheme.TEXT, false)
            g.drawString(font, price, x + w - 6 - font.width(price), row.y + 6, 0xFFF4D35E.toInt(), false)
            if (over && mouseX < x + 22) hovered = stack
        }
        if (lines().isEmpty()) g.drawCenteredString(font, if (selling) "이 상점은 사들이는 물건이 없습니다." else "살 수 있는 물건이 없습니다.",
            left + panelW / 2, scroll.top + 20, EditorTheme.TEXT_DIM)
        scroll.renderBar(g)

        val line = current()
        val y = top + panelH - 50
        val total = line?.let { ShopRules.total(it.price, quantity) }
        val summary = when {
            line == null -> "§7품목을 고르세요."
            total == null -> "§c수량을 확인하세요."
            else -> "${if (selling) "받을 금액" else "합계"} §e${MoneyRules.format(total)}§r · ${line.count * quantity}개"
        }
        g.drawString(font, font.plainSubstrByWidth(summary, panelW - 260), left + 136, y + 6, EditorTheme.TEXT, false)
        val note = if (waiting) "§7처리 중…" else message
        g.drawString(font, font.plainSubstrByWidth(note, panelW - 16), left + 8, top + panelH - 22, 0xE7C48C, false)
        hovered?.let { g.renderTooltip(font, it, mouseX, mouseY) }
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
