package com.wagyumon.client.moves

import com.cobblemon.mod.common.api.moves.Moves
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.moves.*
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class MoveEditorScreen(initial: JsonObject) : Screen(Component.literal("실제 기술 스펙 편집")), com.wagyumon.client.editor.WidgetEditor {
    private var state = initial
    private var selected = ""
    private var query = ""
    private var changedOnly = false
    private var page = 0
    private var historyPage = 0
    private var historyTab = false
    private var power = ""
    private var accuracy = ""
    private var pp = ""
    private var message = "기술을 선택하세요. 기술머신 참고 수치와 별도입니다."
    private var busy = false
    private var waitTicks = 0
    private var dirty = false
    private val left get() = (width * .36).toInt().coerceIn(110, 190)
    private val right get() = left + 14
    private val rows get() = ((height - 150) / 20).coerceAtLeast(1)
    private fun list(key: String) = state.getAsJsonArray(key).map { it.asString }
    private fun hasDetail() = state["id"].asString == selected && state.has("original")
    private fun spec(key: String) = state.getAsJsonObject(key).let { MoveSpec(it["power"].asDouble, it["accuracy"].asDouble, it["pp"].asInt) }
    private fun name(id: String) = Moves.getByName(id)?.displayName?.string ?: id
    private fun shown() = Moves.all().filter {
        (!changedOnly || it.name in list("changed")) &&
            (query.isBlank() || it.name.contains(query, true) || it.displayName.string.contains(query, true))
    }.sortedBy { it.num }

    fun update(next: JsonObject) {
        if (next["id"].asString != selected) return
        // A rejected stale save must not silently authorize retrying against the newer revision.
        if (!next["ok"].asBoolean) next.addProperty("revision", state["revision"].asLong)
        state = next; busy = next["applying"].asBoolean; waitTicks = 0
        message = next["message"].asString.ifEmpty { "서버에서 불러왔습니다." }
        if (next["error"].asString.isNotEmpty()) message = next["error"].asString
        if (next["ok"].asBoolean && hasDetail()) {
            val d = spec("saved")
            power = number(d.power); accuracy = number(d.accuracy); pp = d.pp.toString(); dirty = false
        }
        rebuildWidgets()
    }

    private fun request(action: String, d: MoveSpec = MoveSpec(0.0, -1.0, 1)) {
        if (!WagyumonClientNetwork.send(MoveEditorRequest(action, selected, state["revision"].asLong, d))) {
            message = "서버가 기술 편집을 지원하지 않습니다."; return
        }
        busy = true; waitTicks = 0; message = "서버 응답을 기다리고 있습니다..."; rebuildWidgets()
    }

    private fun confirm(text: String, action: () -> Unit) {
        minecraft!!.setScreen(ConfirmScreen({ yes ->
            minecraft!!.setScreen(this)
            if (yes) action()
        }, title, Component.literal(text)))
    }

    private fun select(id: String) {
        val action = { selected = id; historyPage = 0; dirty = false; request("get") }
        if (dirty) confirm("저장하지 않은 입력을 버리고 다른 기술을 선택할까요?", action) else action()
    }

    private fun button(text: String, x: Int, y: Int, w: Int, enabled: Boolean = true, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, y, w, 18).build()).also { it.active = enabled }

    override fun init() {
        val search = EditBox(font, 8, 30, left - 8, 18, Component.literal("기술 검색"))
        search.setMaxLength(64); search.value = query; search.setHint(Component.literal("이름 / ID 검색"))
        search.setResponder { query = it; page = 0; rebuildList() }
        addRenderableWidget(search)
        button(if (changedOnly) "변경 기술만" else "모든 기술", 8, 52, left - 8, !busy) {
            changedOnly = !changedOnly; page = 0; rebuildWidgets()
        }
        populateList()
        button("수치 편집", right, 30, 70) { historyTab = false; rebuildWidgets() }
        button("변경 내역", right + 74, 30, 70) { historyTab = true; rebuildWidgets() }
        if (!historyTab && hasDetail()) {
            fun field(y: Int, text: String, label: String, change: (String) -> Unit) {
                val box = EditBox(font, width - 78, y, 68, 18, Component.literal(label))
                box.setMaxLength(12); box.value = text; box.setEditable(!busy)
                val base = spec("original")
                val originalValue = when (label) { "위력" -> base.power; "명중률" -> base.accuracy; else -> base.pp.toDouble() }
                box.setTextColor(if (text.toDoubleOrNull() == originalValue) 0xFFFFFF else 0xFFCA78)
                box.setResponder { change(it); dirty = true; box.setTextColor(if (it.toDoubleOrNull() == originalValue) 0xFFFFFF else 0xFFCA78) }
                box.tooltip = Tooltip.create(Component.literal(when (label) {
                    "위력" -> "기본 위력 0~1000. 변동 위력 계산·고정 피해·변화 기술의 기존 효과는 유지됩니다."
                    "명중률" -> "1~100 또는 -1(명중 판정 생략). 날씨·특성·기술 고유의 조건은 유지됩니다."
                    else -> "기본 PP 1~64. PP 상승 단계는 유지하며 현재 PP를 자동 회복하지 않습니다."
                }))
                addRenderableWidget(box)
            }
            field(76, power, "위력") { power = it }
            field(112, accuracy, "명중률") { accuracy = it }
            field(148, pp, "기본 PP") { pp = it }
        }
        if (historyTab && hasDetail()) {
            val count = list("history").size
            historyPage = historyPage.coerceIn(0, (count - 1).coerceAtLeast(0))
            button("이전", right, height - 72, 50, historyPage > 0) { historyPage--; rebuildWidgets() }
            button("다음", right + 54, height - 72, 50, historyPage + 1 < count) { historyPage++; rebuildWidgets() }
        }
        val canEdit = hasDetail() && !busy && state["supported"].asBoolean && state["error"].asString.isEmpty()
        val bw = ((width - right - 10) / 3).coerceAtLeast(40)
        button("저장", right + bw * 2, height - 48, bw, canEdit) {
            try {
                val d = MoveSpec(power.toDouble(), accuracy.toDouble(), pp.toInt()).also { it.validate() }
                confirm("${name(selected)}의 수치를 저장할까요? 실제 적용은 [반영]에서 합니다.") { request("save", d) }
            } catch (e: Exception) { message = e.message ?: "숫자를 확인하세요." }
        }
        button("기본값 복원", right + bw, height - 48, bw, canEdit) {
            confirm("${name(selected)}을 Cobblemon·데이터팩 기본값으로 복원 저장할까요?") { request("reset") }
        }
        button("반영", right, height - 48, bw, !busy && state["supported"].asBoolean) {
            confirm("저장된 모든 기술 변경을 반영합니다. 진행 중인 배틀이 없어야 합니다. 저장하지 않은 입력은 적용되지 않습니다.") { request("apply") }
        }
        button("새로고침", 8, height - 48, left - 8, !busy) {
            if (dirty) confirm("저장하지 않은 입력을 버리고 다시 불러올까요?") { request("get") } else request("get")
        }.tooltip = Tooltip.create(Component.literal("외부 파일 수정은 [반영] 또는 /reload로 읽습니다."))
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
    }

    private val listWidgets = mutableListOf<Button>()
    private fun rebuildList() {
        listWidgets.forEach { removeWidget(it) }; listWidgets.clear(); populateList()
    }
    private fun populateList() {
        // init() has already cleared old widgets; this list only tracks buttons rebuilt by search.
        listWidgets.clear()
        val moves = shown()
        val pages = ((moves.size + rows - 1) / rows).coerceAtLeast(1)
        page = page.coerceIn(0, pages - 1)
        moves.drop(page * rows).take(rows).forEachIndexed { index, move ->
            val mark = if (move.name in list("pending")) "◐ " else if (move.name in list("changed")) "● " else ""
            val b = button(font.plainSubstrByWidth(mark + move.displayName.string, left - 16), 8, 74 + index * 20, left - 8, !busy) { select(move.name) }
            b.tooltip = Tooltip.create(Component.literal("${move.displayName.string} (${move.name})"))
            listWidgets += b
        }
        listWidgets += button("<", 8, height - 72, 28, page > 0) { page--; rebuildList() }
        listWidgets += button("${page + 1}/$pages", 38, height - 72, (left - 68).coerceAtLeast(28), false) {}
        listWidgets += button(">", left - 28, height - 72, 28, page + 1 < pages) { page++; rebuildList() }
    }

    override fun tick() {
        if (busy && ++waitTicks > 600) {
            busy = false; message = "응답 대기 시간이 지났습니다. 새로고침으로 상태를 확인하세요."; rebuildWidgets()
        }
    }
    override fun isPauseScreen() = false
    override fun onClose() {
        if (dirty) confirm("저장하지 않은 입력을 버리고 닫을까요?") { dirty = false; super.onClose() }
        else super.onClose()
    }
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        com.wagyumon.client.editor.EditorTheme.screen(g, width, height)
        com.wagyumon.client.editor.EditorTheme.inset(g, right - 4, 52, width - 6, height - 53)
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        fun line(text: String, x: Int, y: Int, color: Int = 0xFFFFFF, max: Int = width - x - 10) {
            g.drawString(font, font.plainSubstrByWidth(text, max.coerceAtLeast(1)), x, y, color, false)
        }
        line("실제 기술 스펙 편집 · 관리자", 9, 10, max = width - 70)
        if (hasDetail()) {
            val base = spec("original"); val live = spec("live")
            line(name(selected) + if (selected in list("pending")) " · 반영 대기" else "", right, 57, 0x86E2EF)
            if (!historyTab) {
                val labels = listOf("위력" to (base.power to live.power), "명중률 (-1: 필중)" to (base.accuracy to live.accuracy), "기본 PP" to (base.pp.toDouble() to live.pp.toDouble()))
                labels.forEachIndexed { i, (label, values) ->
                    val y = 78 + i * 36
                    line(label, right, y, max = width - right - 84)
                    line("기본 ${number(values.first)} → 적용 ${number(values.second)}", right, y + 20,
                        if (values.first != values.second) 0xFFCA78 else 0xB0C9D2)
                }
                if (height >= 270) {
                    line("변동 위력·고정 피해·기술 효과는 기존 규칙 유지", right, 187, 0xB0C9D2)
                    line("PP 증가는 자동 회복되지 않습니다.", right, 201, 0xB0C9D2)
                }
            } else {
                val entries = list("history")
                val text = entries.getOrNull(historyPage) ?: "이 기술의 저장/복원 기록이 없습니다."
                val lines = font.split(Component.literal(text), width - right - 14)
                lines.take(((height - 178) / 12).coerceAtLeast(1)).forEachIndexed { i, value -> g.drawString(font, value, right, 79 + i * 12, 0xFFFFFF, false) }
                line("최근 기록 ${if (entries.isEmpty()) 0 else historyPage + 1}/${entries.size}", right, height - 88, 0xB0C9D2)
                if (mouseX >= right && mouseY in 76 until height - 92 && entries.isNotEmpty())
                    g.renderTooltip(font, font.split(Component.literal(text), (width - 30).coerceAtLeast(100)), mouseX, mouseY)
            }
        } else line("왼쪽에서 기술을 선택하세요.", right, 60)
        line(message, 8, height - 21, if (state["ok"].asBoolean) 0xBFEAD8 else 0xFFB0A0)
        if (mouseY >= height - 24 && message.isNotEmpty()) g.renderTooltip(font, font.split(Component.literal(message), (width - 30).coerceAtLeast(100)), mouseX, mouseY)
    }
    companion object {
        private fun number(n: Double) = if (n % 1.0 == 0.0) n.toInt().toString() else n.toString()
        fun register() {
            WagyumonClientNetwork.receive(MoveEditorResponse.TYPE) { p, client ->
                val data = JsonParser.parseString(p.json).asJsonObject
                if (data["open"].asBoolean) client.setScreen(MoveEditorScreen(data))
                else (client.screen as? MoveEditorScreen)?.update(data)
            }
        }
    }
}
