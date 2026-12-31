package com.wagyumon.client.tm

import com.cobblemon.mod.common.api.moves.Moves
import com.wagyumon.client.editor.EditorOptions
import com.wagyumon.client.editor.Option
import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.feature.tm.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class TmEditorScreen(private var view: TmView) : Screen(Component.literal("기술머신 편집")), com.wagyumon.client.editor.WidgetEditor {
    private var original = 0
    private var values = linkedMapOf<String, String>()
    private var baseline = emptyMap<String, String>()
    private var listPage = 0
    private var fieldPage = 0
    private var search = ""
    private var message = "기술머신을 선택하거나 새로 추가하세요."
    private var waiting = false
    private var ticks = 0
    private var left = 0; private var top = 0; private var w = 0; private var h = 0
    private var sidebar = 0
    private val labels = mutableListOf<Triple<String, Int, Int>>()
    private val fieldNames = linkedMapOf("number" to "TM 번호 (기존 번호 변경 불가)", "name" to "표시 이름",
        "move" to "연결할 기술 ID", "type" to "CD 타입", "category" to "참고 속성 (물리/특수/변화)",
        "power" to "참고 위력 (- 또는 ? 가능)", "accuracy" to "참고 명중률 (- 가능)",
        "pp" to "참고 PP", "description" to "참고 설명")

    init { reset(view.machines.firstOrNull { it.number == view.selected } ?: view.machines.firstOrNull()) }
    private fun reset(d: TmDefinition?) {
        original = d?.number ?: 0
        val entry = d ?: TmDefinition(number = ((view.machines.maxOfOrNull { it.number } ?: 0) + 1).coerceAtMost(9999))
        values = linkedMapOf("number" to entry.number.toString(), "name" to entry.name, "move" to entry.move,
            "type" to entry.type, "category" to entry.category, "power" to entry.power,
            "accuracy" to entry.accuracy, "pp" to entry.pp.toString(), "description" to entry.description)
        baseline = values.toMap(); fieldPage = 0
    }
    private fun button(label: String, x: Int, y: Int, width: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(x, y, width, 20).build()).also { it.active = !waiting }
    private fun discard(action: () -> Unit) {
        if (values == baseline) action() else minecraft?.setScreen(ConfirmScreen({ yes ->
            minecraft?.setScreen(this)
            if (yes) action()
        }, Component.literal("변경사항 버리기"), Component.literal("저장하지 않은 내용을 버릴까요?")))
    }
    override fun init() {
        w = minOf(width - 12, 680); h = minOf(height - 12, 390)
        left = (width - w) / 2; top = (height - h) / 2
        sidebar = if (w < 440) 100 else 164
        val x = left + sidebar + 14; val contentW = w - sidebar - 24
        labels.clear()
        val query = addRenderableWidget(EditBox(font, left + 8, top + 28, sidebar - 8, 18, Component.literal("검색")))
        query.setMaxLength(64); query.value = search; query.setEditable(!waiting)
        query.setHint(Component.literal("번호·이름 검색"))
        query.setResponder { search = it }
        button("검색", left + 8, top + 50, (sidebar - 12) / 2) { listPage = 0; rebuildWidgets() }
        button("새로 추가", left + 12 + (sidebar - 12) / 2, top + 50, (sidebar - 12) / 2) {
            discard { reset(null); rebuildWidgets() }
        }
        val filtered = view.machines.filter { search.isBlank() || it.label().contains(search.trim(), true) || it.move.contains(search.trim(), true) || matchesTmTags(view.traits[it.move], search.trim()) }
        val rows = ((h - 122) / 22).coerceAtLeast(1)
        val pages = ((filtered.size + rows - 1) / rows).coerceAtLeast(1)
        listPage = listPage.coerceIn(0, pages - 1)
        filtered.drop(listPage * rows).take(rows).forEachIndexed { i, d ->
            button(font.plainSubstrByWidth(d.label(), sidebar - 16), left + 8, top + 75 + i * 22, sidebar - 8) {
                discard { reset(d); rebuildWidgets() }
            }.also { it.setTooltip(Tooltip.create(Component.literal(d.label() + view.traits[d.move]?.let { tags -> "\n$tags" }.orEmpty()))) }
        }
        button("<", left + 8, top + h - 44, 24) { listPage--; rebuildWidgets() }.active = listPage > 0 && !waiting
        button(">", left + sidebar - 24, top + h - 44, 24) { listPage++; rebuildWidgets() }.active = listPage < pages - 1 && !waiting
        labels += Triple("${listPage + 1}/$pages", left + 36, top + h - 38)
        button("기술 선택", x, top + 28, (contentW - 4) / 2) {
            minecraft?.setScreen(OptionPickerScreen(this, Component.literal("배울 기술 선택"), EditorOptions.moves(), values.getValue("move")) { id ->
                values["move"] = id
                Moves.getByName(id)?.let { m ->
                    values["name"] = m.displayName.string; values["type"] = m.elementalType.name
                    values["power"] = if (m.power > 0) m.power.toInt().toString() else "-"
                    values["accuracy"] = if (m.accuracy > 0) m.accuracy.toInt().toString() else "-"
                    values["pp"] = m.pp.toString()
                    values["category"] = when (m.damageCategory.name.lowercase()) { "physical" -> "물리"; "special" -> "특수"; else -> "변화" }
                    values["description"] = m.description.string.take(512)
                }
            })
        }
        button("CD 타입 선택", x + (contentW + 4) / 2, top + 28, (contentW - 4) / 2) {
            minecraft?.setScreen(OptionPickerScreen(this, Component.literal("CD 타입"), TmCatalog.types.keys.map {
                Option(it, Component.translatable("cobblemon.type.$it").string)
            }, values.getValue("type")) { values["type"] = it })
        }
        val perPage = ((h - 138) / 35).coerceAtLeast(1)
        val fieldPages = (fieldNames.size + perPage - 1) / perPage
        fieldPage = fieldPage.coerceIn(0, fieldPages - 1)
        fieldNames.entries.drop(fieldPage * perPage).take(perPage).forEachIndexed { i, (key, label) ->
            val y = top + 56 + i * 35
            labels += Triple(label, x, y)
            val box = addRenderableWidget(EditBox(font, x, y + 11, contentW, 18, Component.literal(label)))
            box.setMaxLength(if (key == "description") 512 else 64)
            box.value = values.getValue(key)
            box.setEditable(!waiting && !(key == "number" && original != 0))
            box.setResponder { values[key] = it }
        }
        button("<", x, top + h - 71, 24) { fieldPage--; rebuildWidgets() }.active = fieldPage > 0 && !waiting
        button(">", x + 28, top + h - 71, 24) { fieldPage++; rebuildWidgets() }.active = fieldPage < fieldPages - 1 && !waiting
        labels += Triple("${fieldPage + 1}/$fieldPages", x + 58, top + h - 65)
        button("불러오기", x + contentW - 70, top + h - 71, 70) {
            discard { request(TmRequest("reload", original)) }
        }
        val bw = (contentW - 8) / 3
        button(if (waiting) "대기 중" else "저장", x + (bw + 4) * 2, top + h - 44, bw) { save() }
        button("1개 받기", x + bw + 4, top + h - 44, bw) {
            TmClient.send(TmRequest("give", original))
        }.active = original != 0 && !waiting && values == baseline
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + w - 5, top + 1) { onClose() }).active = !waiting
    }
    private fun request(r: TmRequest) {
        if (TmClient.send(r)) { waiting = true; ticks = 0; message = "서버 응답 대기 중"; rebuildWidgets() }
        else message = "서버가 기술머신 편집을 지원하지 않습니다."
    }
    private fun save() {
        try {
            val d = TmDefinition(values.getValue("number").toInt(), values.getValue("name"), values.getValue("move"),
                values.getValue("type"), values.getValue("category"), values.getValue("power"), values.getValue("accuracy"),
                values.getValue("pp").toInt(), values.getValue("description"))
            TmCatalog.validate(listOf(d))
            request(TmRequest("save", original, view.revision, d))
        } catch (e: Exception) { message = e.message ?: "입력값을 확인하세요." }
    }
    fun accept(next: TmView) {
        waiting = false; message = next.message
        if (next.success) { view = next; reset(next.machines.firstOrNull { it.number == next.selected }) }
        rebuildWidgets()
    }
    override fun tick() {
        if (waiting && ++ticks >= 200) { waiting = false; message = "응답 시간 초과. 불러오기로 저장 여부를 확인하세요."; rebuildWidgets() }
    }
    override fun onClose() { if (!waiting) discard { minecraft?.setScreen(null) } }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        com.wagyumon.client.editor.EditorTheme.frame(g, left - 4, top - 4, left + w + 4, top + h + 4)
        // The CD type colour stays as a stripe under the title bar.
        val color = TmCatalog.types[values["type"]] ?: 0x53CF97
        g.fill(left, top + 18, left + w, top + 20, color or 0xFF000000.toInt())
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        g.drawString(font, "기술머신 편집 · 수치/설명은 참고용", left + 8, top + 5, 0xFFFFFF, false)
        labels.forEach { (s, x, y) -> g.drawString(font, font.plainSubstrByWidth(s, w - sidebar - 24), x, y, 0xC2D1DF, false) }
        g.drawString(font, font.plainSubstrByWidth(message, w - 20), left + 10, top + h - 13, 0xE7C48C, false)
        if (my in top + h - 17..top + h && mx in left..left + w)
            g.renderTooltip(font, font.split(Component.literal(message), minOf(360, width - 20)), mx, my)
    }
}
