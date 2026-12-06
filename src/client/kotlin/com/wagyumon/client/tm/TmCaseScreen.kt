package com.wagyumon.client.tm

import com.wagyumon.client.editor.Option
import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.feature.tm.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class TmCaseScreen(private var view: TmView) : Screen(Component.literal("기술머신 케이스")) {
    private var query = ""
    private var type = ""
    private var ownedOnly = true
    private var page = 0
    private var selected = view.selected
    private var waiting = false
    private var ticks = 0
    private var message = view.message
    private var left = 0; private var top = 0; private var w = 0; private var h = 0
    private var pageLabel = ""
    private val partyMode get() = view.mode == "case_party"
    private val labels = mutableListOf<Triple<String, Int, Int>>()

    private fun definitions(): List<TmDefinition> {
        val byNumber = view.machines.associateBy { it.number }
        return (byNumber.keys + view.caseCounts.keys + view.inventoryCounts.keys).sorted().map {
            byNumber[it] ?: TmDefinition(number = it, name = "미등록 기술머신", move = "", type = "normal")
        }
    }
    private fun filtered() = definitions().filter { d ->
        (!ownedOnly || (view.caseCounts[d.number] ?: 0) > 0 || (view.inventoryCounts[d.number] ?: 0) > 0) &&
            (type.isEmpty() || d.type == type) &&
            (query.isBlank() || d.label().contains(query.trim(), true) || d.move.contains(query.trim(), true))
    }
    private fun button(text: String, x: Int, y: Int, width: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, y, width, 20).build()).also { it.active = !waiting }

    override fun init() {
        w = minOf(600, width - 12); h = minOf(390, height - 12)
        left = (width - w) / 2; top = (height - h) / 2
        labels.clear()
        if (partyMode) { initParty(); return }
        val search = addRenderableWidget(EditBox(font, left + 10, top + 29, w - 166, 18, Component.literal("번호·이름 검색")))
        search.setMaxLength(64); search.value = query; search.setEditable(!waiting)
        search.setHint(Component.literal("번호·이름·기술 ID")); search.setResponder { query = it }
        button("검색", left + w - 152, top + 28, 44) { page = 0; rebuildWidgets() }
        button(if (type.isEmpty()) "모든 타입" else Component.translatable("cobblemon.type.$type").string, left + w - 104, top + 28, 94) {
            minecraft?.setScreen(OptionPickerScreen(this, Component.literal("타입 필터"),
                listOf(Option("", "모든 타입")) + TmCatalog.types.keys.map { Option(it, Component.translatable("cobblemon.type.$it").string) }, type) {
                type = it; page = 0
            })
        }
        val list = filtered()
        val rows = ((h - 180) / 22).coerceAtLeast(1)
        val pages = ((list.size + rows - 1) / rows).coerceAtLeast(1)
        page = page.coerceIn(0, pages - 1); pageLabel = "${page + 1}/$pages"
        button("<", left + 10, top + 52, 28) { page--; rebuildWidgets() }.active = page > 0 && !waiting
        button(">", left + 42, top + 52, 28) { page++; rebuildWidgets() }.active = page < pages - 1 && !waiting
        labels += Triple(pageLabel, left + 76, top + 58)
        button(if (ownedOnly) "보유한 CD만" else "전체 목록", left + w - 130, top + 52, 120) {
            ownedOnly = !ownedOnly; page = 0; rebuildWidgets()
        }
        if (selected == 0 && list.isNotEmpty()) selected = list.first().number
        list.drop(page * rows).take(rows).forEachIndexed { i, d ->
            val count = view.caseCounts[d.number] ?: 0
            val inventory = view.inventoryCounts[d.number] ?: 0
            val suffix = "  $count / $inventory"
            val text = (if (selected == d.number) "§e" else "") + font.plainSubstrByWidth(d.label(), w - 38 - font.width(suffix)) + suffix
            button(text, left + 10, top + 78 + i * 22, w - 20) { selected = d.number; rebuildWidgets() }
                .setTooltip(Tooltip.create(Component.literal("${d.label()}\n케이스: $count / 인벤토리: $inventory\n${d.description}")))
        }
        if (list.isEmpty()) labels += Triple("보유한 CD가 없습니다. 전체 목록을 확인하세요.", left + 14, top + 82)
        val saved = view.caseCounts[selected] ?: 0
        val carried = view.inventoryCounts[selected] ?: 0
        val known = view.machines.any { it.number == selected }
        val summary = definitions().firstOrNull { it.number == selected }?.label() ?: "기술머신을 선택하세요."
        labels += Triple("$summary · 케이스 $saved / 인벤토리 $carried", left + 10, top + h - 96)
        val bw = (w - 32) / 4
        fun actionButton(label: String, column: Int, row: Int, action: String, amount: Int = 1): Button =
            button(label, left + 10 + column * (bw + 4), top + h - 82 + row * 26, bw) {
                request(TmRequest(action, number = selected, token = view.token, amount = amount))
            }
        actionButton("넣기 1", 0, 0, "case_deposit").active = !waiting && known && carried > 0 && saved < 9999
        actionButton("넣기 64", 1, 0, "case_deposit", 64).active = !waiting && known && carried >= 64 && saved <= 9935
        actionButton("꺼내기 1", 2, 0, "case_withdraw").active = !waiting && saved > 0
        actionButton("꺼내기 64", 3, 0, "case_withdraw", 64).active = !waiting && saved >= 64
        actionButton("배우기", 0, 1, "case_use").active = !waiting && known && saved > 0
        actionButton("모두 보관", 1, 1, "case_deposit_all").active = !waiting && view.inventoryCounts.values.any { it > 0 }
        actionButton("새로고침", 2, 1, "case_refresh")
        button("닫기", left + 10 + 3 * (bw + 4), top + h - 56, bw) { onClose() }
    }
    private fun initParty() {
        val d = view.machines.firstOrNull { it.number == view.selected }
        labels += Triple(d?.label() ?: "미등록 기술머신", left + 12, top + 31)
        val rows = ((h - 110) / 24).coerceAtLeast(1)
        val pages = ((view.party.size + rows - 1) / rows).coerceAtLeast(1)
        page = page.coerceIn(0, pages - 1)
        view.party.drop(page * rows).take(rows).forEachIndexed { i, p ->
            val text = p.name + if (p.reason.isEmpty()) " · 배우기" else " · ${p.reason}"
            button(font.plainSubstrByWidth(text, w - 32), left + 12, top + 49 + i * 24, w - 24) {
                request(TmRequest("case_learn", number = view.selected, token = view.token, pokemon = p.uuid))
            }.also { it.active = !waiting && p.reason.isEmpty(); it.setTooltip(Tooltip.create(Component.literal(text))) }
        }
        if (view.party.isEmpty()) labels += Triple("파티에 포켓몬이 없습니다.", left + 12, top + 55)
        button("<", left + 12, top + h - 55, 28) { page--; rebuildWidgets() }.active = page > 0 && !waiting
        button(">", left + 44, top + h - 55, 28) { page++; rebuildWidgets() }.active = page < pages - 1 && !waiting
        button("케이스로", left + w - 144, top + h - 55, 76) { request(TmRequest("case_refresh", selected, token = view.token)) }
        button("닫기", left + w - 64, top + h - 55, 52) { onClose() }
    }
    private fun request(r: TmRequest) {
        if (TmClient.send(r)) { waiting = true; ticks = 0; message = "처리 중…"; rebuildWidgets() }
        else message = "서버에 요청을 보낼 수 없습니다."
    }
    fun accept(next: TmView) {
        val wasParty = partyMode
        view = next; waiting = false; message = next.message
        if (next.selected != 0) selected = next.selected
        if (wasParty != partyMode) page = 0
        rebuildWidgets()
    }
    override fun tick() {
        if (waiting && ++ticks >= 200) { waiting = false; message = "응답 시간 초과. 새로고침으로 수량을 확인하세요."; rebuildWidgets() }
    }
    override fun onClose() { if (!waiting) super.onClose() }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        g.fill(left, top, left + w, top + h, 0xF018202B.toInt())
        g.fill(left, top, left + 3, top + h, 0xFF53CF97.toInt())
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        g.drawString(font, "기술머신 케이스 · ${view.caseCounts.values.sum()}개 보관", left + 12, top + 11, 0xE4F3EC, false)
        labels.forEach { (s, x, y) -> g.drawString(font, font.plainSubstrByWidth(s, w - 24), x, y, 0xC2D1DF, false) }
        g.drawString(font, font.plainSubstrByWidth(message, w - 24), left + 12, top + h - 21, 0xE7C48C, false)
        if (my in top + h - 25..top + h - 6 && mx in left..left + w)
            g.renderTooltip(font, font.split(Component.literal(message), minOf(360, width - 20)), mx, my)
    }
}
