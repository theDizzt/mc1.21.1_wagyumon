package com.wagyumon.client.shop

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.shop.ShopConfig
import com.wagyumon.feature.shop.ShopDefinition
import com.wagyumon.feature.shop.ShopEditorRequest
import com.wagyumon.feature.shop.ShopEditorView
import com.wagyumon.feature.shop.ShopEntry
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/** 상점 편집기 (OP): 왼쪽 상점 목록, 오른쪽 기본 정보와 판매(구매 목록)·매입 목록. 저장하면 서버가 검증해 shops.json 에 쓴다. */
class ShopEditorScreen(private var view: ShopEditorView) : Screen(Component.literal("상점 편집기")), com.wagyumon.client.editor.WidgetEditor {
    private val gson = ShopConfig.gson
    private var draft = gson.toJsonTree(view.draft).asJsonObject
    private var baseline = draft.toString()
    private var message = view.message.ifEmpty { "품목은 아이템 ID·묶음 수량·가격(P)·필요 배지 수로 정합니다." }
    private var waiting = false
    private var waitTicks = 0
    private var left = 0
    private var top = 0
    private var panelW = 0
    private var panelH = 0
    private var sidebar = 0
    private var cx = 0
    private var cw = 0
    private val content = EditorScroll()
    private val list = EditorScroll(22)
    private data class Label(val text: String, val x: Int, val y: Int, val width: Int, val header: Boolean = false)
    private val labels = mutableListOf<Label>()
    private data class Icon(val item: String, val x: Int, val y: Int)
    private val icons = mutableListOf<Icon>()

    private fun array(key: String): JsonArray = draft.getAsJsonArray(key) ?: JsonArray().also { draft.add(key, it) }

    private fun button(text: String, x: Int, y: Int, w: Int, tip: String? = null, active: Boolean = true, action: () -> Unit): Button {
        val b = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text, w - 8))) { action() }.bounds(x, y, w, 20).build())
        if (tip != null) b.tooltip = Tooltip.create(Component.literal(tip))
        b.active = active && !waiting
        return b
    }

    private fun box(x: Int, y: Int, w: Int, owner: JsonObject, key: String, limit: Int, editable: Boolean = true): EditBox {
        val box = addRenderableWidget(EditBox(font, x, y, w, 18, Component.literal(key)))
        box.setMaxLength(limit)
        box.value = owner.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        box.setEditable(editable && !waiting)
        box.setResponder { owner.addProperty(key, it) }
        return box
    }

    private fun section(title: String) {
        content.space(4)
        val y = content.row(12, 3) ?: return
        labels += Label(title, cx, y + 2, cw, header = true)
    }

    private fun note(text: String) {
        val y = content.row(10, 4) ?: return
        labels += Label(text, cx, y, cw)
    }

    private fun field(label: String, key: String, limit: Int, editable: Boolean = true) {
        val y = content.row(30) ?: return
        labels += Label(label, cx, y, cw)
        box(cx, y + 10, cw, draft, key, limit, editable)
    }

    /** One entry: icon, item ID, count, price, badges, delete. */
    private fun entryRow(entries: JsonArray, i: Int, priceLabel: String) {
        val y = content.row(30) ?: return
        val e = entries[i].asJsonObject
        icons += Icon(e.get("item")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(), cx, y + 11)
        val usable = cw - 18 - 24
        val widths = listOf(usable * 46 / 100, usable * 14 / 100, usable * 22 / 100)
        val keys = listOf("item" to 128, "count" to 2, "price" to 9, "badges" to 2)
        val names = listOf("${i + 1}. 아이템 ID", "묶음 수량", priceLabel, "필요 배지")
        var x = cx + 18
        keys.forEachIndexed { k, (key, limit) ->
            val w = if (k < widths.size) widths[k] else cx + cw - 24 - x
            labels += Label(names[k], x, y, w - 3)
            box(x, y + 10, w - 3, e, key, limit)
            x += w
        }
        button("×", cx + cw - 20, y + 9, 20, "이 품목 삭제") { entries.remove(i); rebuildWidgets() }
    }

    override fun init() {
        labels.clear(); icons.clear()
        panelW = (width - 8).coerceAtMost(640)
        panelH = height - 8
        left = (width - panelW) / 2; top = (height - panelH) / 2
        sidebar = (panelW * 0.24).toInt().coerceIn(80, 130)
        val footer = top + panelH - 24
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 8
        cx = left + sidebar + 14
        cw = left + panelW - 14 - cx

        val sx = left + 6
        button("새 상점", sx, bodyTop, sidebar) { request("") }
        list.begin(sx, bodyTop + 24, sidebar - 8, footer - 4)
        view.shops.forEach { shop ->
            val y = list.row(20, 2) ?: return@forEach
            val current = shop.id == view.originalId
            button((if (current) "▶ " else "") + shop.name, sx, y, sidebar - 8, "${shop.name} · ${shop.id}", !current) { request(shop.id) }
        }
        if (list.finish()) { rebuildWidgets(); return }

        content.begin(cx, bodyTop, cw, footer - 6)
        section("기본")
        field("상점 ID (소문자·숫자·_·-, 저장 후 변경 불가)", "id", 48, editable = view.originalId.isEmpty())
        field("이름 (화면 제목·NPC 이름, 1~32자)", "name", 32)
        field("NPC 클래스 (/wm shop spawn 으로 배치할 때)", "npcClass", 128)
        for ((key, title, priceLabel) in listOf(Triple("buy", "판매 목록 (플레이어가 산다)", "가격 P"), Triple("sell", "매입 목록 (플레이어가 판다)", "매입가 P"))) {
            val entries = array(key)
            section("$title · ${entries.size()}/${ShopConfig.MAX_ENTRIES}")
            for (i in 0 until entries.size()) entryRow(entries, i, priceLabel)
            val y = content.row(20)
            if (y != null) button("+ 품목 추가", cx, y, cw, active = entries.size() < ShopConfig.MAX_ENTRIES) {
                entries.add(gson.toJsonTree(ShopEntry("cobblemon:poke_ball", 1, if (key == "buy") 200L else 100L)))
                rebuildWidgets()
            }
        }
        note("§7묶음 수량: 한 번에 거래하는 개수, 가격은 묶음 하나 값. 필요 배지: 그만큼 배지를 가져야 목록에 보입니다 (0: 항상).")
        note("§7손상된 도구는 매입하지 않습니다. 상점 NPC: /wm shop spawn <ID>, 트레이너 이벤트 결과 \"상점 열기\".")
        if (content.finish()) { rebuildWidgets(); return }

        val bw = 64
        button("저장", left + panelW - (bw + 4) - 4, footer, bw) { save() }
        button("삭제", left + panelW - 2 * (bw + 4) - 4, footer, bw, active = view.originalId.isNotEmpty()) { delete() }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + panelW - 5, top + 2) { onClose() })
    }

    private fun discard(action: () -> Unit) {
        if (draft.toString() == baseline) action() else minecraft?.setScreen(ConfirmScreen({ yes ->
            if (yes) action() else minecraft?.setScreen(this)
        }, Component.literal("변경사항 버리기"), Component.literal("저장하지 않은 변경사항을 버릴까요?")))
    }

    private fun send(request: ShopEditorRequest, waitingMessage: String) {
        if (WagyumonClientNetwork.send(request)) { waiting = true; waitTicks = 0; message = waitingMessage; rebuildWidgets() }
        else message = "서버가 상점 편집기를 지원하지 않습니다."
    }

    private fun request(id: String) = discard {
        minecraft?.setScreen(this)
        send(ShopEditorRequest("open", id), "상점을 불러오고 있습니다.")
    }

    private fun save() {
        try {
            val json = gson.toJson(gson.fromJson(draft, ShopDefinition::class.java))
            require(json.toByteArray(Charsets.UTF_8).size <= ShopEditorRequest.MAX_JSON) { "입력 내용이 전송 한도 28 KB를 넘었습니다." }
            send(ShopEditorRequest("save", view.originalId, json), "서버에서 상점을 검증하고 있습니다.")
        } catch (e: Exception) { message = "숫자와 입력값을 확인하세요: ${e.message}"; rebuildWidgets() }
    }

    private fun delete() {
        val id = view.originalId
        minecraft?.setScreen(ConfirmScreen({ yes ->
            minecraft?.setScreen(this)
            if (yes) send(ShopEditorRequest("delete", id), "삭제하고 있습니다.")
        }, Component.literal("상점 삭제"), Component.literal("상점 $id 을(를) 삭제할까요? 배치된 상점 NPC는 이용할 수 없게 됩니다.")))
    }

    fun accept(next: ShopEditorView) {
        waiting = false
        if (next.result != "error") {
            if (next.originalId != view.originalId) content.reset()
            view = next; draft = gson.toJsonTree(next.draft).asJsonObject; baseline = draft.toString()
        }
        message = next.message
        rebuildWidgets()
    }

    override fun tick() { if (waiting && ++waitTicks > 200) { waiting = false; message = "응답 대기 시간 초과. 다시 불러와 확인하세요."; rebuildWidgets() } }
    override fun onClose() { if (!waiting) discard { minecraft?.setScreen(null) } }
    override fun isPauseScreen() = false

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val target = when {
            content.contains(mouseX, mouseY) -> content
            list.contains(mouseX, mouseY) -> list
            else -> return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        if (target.scroll(scrollY)) rebuildWidgets()
        return true
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        EditorTheme.frame(g, left, top, left + panelW, top + panelH)
        EditorTheme.inset(g, left + 3, top + EditorTheme.HEADER_HEIGHT + 5, left + sidebar + 9, top + panelH - 30)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val changed = if (draft.toString() != baseline) " §6● 저장 안 됨" else ""
        g.drawString(font, font.plainSubstrByWidth("상점 편집 · ${view.originalId.ifEmpty { "새 상점" }}", panelW - 120) + changed, left + 10, top + 6, 0xFFFFFF, false)
        labels.forEach { l ->
            if (l.header) {
                EditorTheme.accentMark(g, l.x, l.y - 1, 9)
                g.drawString(font, font.plainSubstrByWidth(l.text, l.width - 6), l.x + 5, l.y, EditorTheme.TEXT, false)
            } else g.drawString(font, font.plainSubstrByWidth(l.text, l.width), l.x, l.y, 0xBBD0DE, false)
        }
        icons.forEach { icon ->
            val item = ResourceLocation.tryParse(icon.item)?.takeIf { BuiltInRegistries.ITEM.containsKey(it) }
            if (item != null) g.renderItem(ItemStack(BuiltInRegistries.ITEM.get(item)), icon.x, icon.y)
            else g.drawString(font, "?", icon.x + 5, icon.y + 4, 0xFFE06060.toInt(), false)
        }
        content.renderBar(g)
        list.renderBar(g)
        val messageW = panelW - 3 * 68 - 16
        g.drawString(font, font.plainSubstrByWidth(message, messageW), left + 8, top + panelH - 18, 0xE7C48C, false)
        if (mouseY in top + panelH - 24..top + panelH - 4 && mouseX in left..left + messageW && font.width(message) > messageW)
            g.renderTooltip(font, font.split(Component.literal(message), minOf(360, width - 20)), mouseX, mouseY)
    }
}
