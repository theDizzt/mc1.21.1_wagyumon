package com.wagyumon.client.quest

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.quest.QuestConfig
import com.wagyumon.feature.quest.QuestDefinition
import com.wagyumon.feature.quest.QuestEditorRequest
import com.wagyumon.feature.quest.QuestEditorView
import com.wagyumon.feature.quest.QuestObjective
import com.wagyumon.feature.quest.QuestRules
import com.wagyumon.feature.trainer.TrainerReward
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** 퀘스트 편집기 (OP): 왼쪽 퀘스트 목록, 오른쪽 기본·목표·보상·지역 개방. 저장하면 서버가 검증해 quests.json 에 쓴다. */
class QuestEditorScreen(private var view: QuestEditorView) : Screen(Component.literal("퀘스트 편집기")), com.wagyumon.client.editor.WidgetEditor {
    private val gson = QuestConfig.gson
    private var draft = gson.toJsonTree(view.draft).asJsonObject
    private var baseline = draft.toString()
    private var message = view.message.ifEmpty { "의뢰·보고 NPC를 정하면 말 걸 때 자동으로 주고 받습니다. NPC 이벤트로도 연결할 수 있습니다." }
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
    private val typeLabels = mapOf("trainer" to "트레이너 승리", "capture" to "포켓몬 포획", "deliver" to "아이템 전달", "talk" to "NPC 대화", "visit" to "장소 방문")
    private val idLabels = mapOf("trainer" to "트레이너 ID", "capture" to "종 (빈칸: 아무 종, 예 pikachu)", "deliver" to "아이템 ID",
        "talk" to "트레이너(NPC) ID", "visit" to "영역 ID (region.json)")

    private fun array(owner: JsonObject, key: String): JsonArray = owner.getAsJsonArray(key) ?: JsonArray().also { owner.add(key, it) }
    private fun flag(key: String) = draft.get(key)?.takeIf { it.isJsonPrimitive }?.asString == "true"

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

    private class Cell(val label: String, val owner: JsonObject, val key: String, val limit: Int)
    private fun cells(vararg cells: Cell, remove: (() -> Unit)? = null) {
        val y = content.row(30) ?: return
        val usable = cw - (if (remove != null) 24 else 0)
        val w = usable / cells.size
        cells.forEachIndexed { i, c ->
            val cellW = (if (i == cells.lastIndex) usable - i * w else w) - 3
            labels += Label(c.label, cx + i * w, y, cellW)
            box(cx + i * w, y + 10, cellW, c.owner, c.key, c.limit)
        }
        if (remove != null) button("×", cx + cw - 20, y + 9, 20, "삭제", action = remove)
    }

    /** Comma-separated text field backed by a JSON string array. */
    private fun idList(label: String, key: String) {
        val y = content.row(30) ?: return
        labels += Label(label, cx, y, cw)
        val values = array(draft, key)
        val box = addRenderableWidget(EditBox(font, cx, y + 10, cw, 18, Component.literal(key)))
        box.setMaxLength(600)
        box.value = values.joinToString(", ") { it.asString }
        box.setEditable(!waiting)
        box.setResponder { text ->
            val next = JsonArray()
            text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { next.add(JsonPrimitive(it)) }
            draft.add(key, next)
        }
    }

    override fun init() {
        labels.clear()
        panelW = (width - 8).coerceAtMost(680)
        panelH = height - 8
        left = (width - panelW) / 2; top = (height - panelH) / 2
        sidebar = (panelW * 0.24).toInt().coerceIn(80, 140)
        val footer = top + panelH - 24
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 8
        cx = left + sidebar + 14
        cw = left + panelW - 14 - cx

        val sx = left + 6
        button("새 퀘스트", sx, bodyTop, sidebar) { request("") }
        list.begin(sx, bodyTop + 24, sidebar - 8, footer - 4)
        // Quest lines: grouped by line name, each chain in order of its prerequisites (indented per step).
        for ((line, entries) in lines()) {
            list.row(11, 2)?.let { y -> labels += Label(line.ifEmpty { "라인 없음" }, sx, y + 1, sidebar - 8, header = true) }
            entries.forEach { (q, depth) ->
                val y = list.row(20, 2) ?: return@forEach
                val current = q.id == view.originalId
                val indent = (depth * 6).coerceAtMost(30)
                val prefix = (if (depth > 0) "└" else "") + (if (q.main) "★" else "") + (if (current) "▶ " else "")
                val needs = if (q.requires.isEmpty()) "" else "\n선행: " + q.requires.joinToString { id -> view.quests.firstOrNull { it.id == id }?.name ?: id }
                val giver = if (q.giver.isEmpty()) "" else "\n의뢰: " + (view.trainers[q.giver] ?: q.giver)
                button(prefix + q.name, sx + indent, y, sidebar - 8 - indent, "${q.name} · ${q.id}$needs$giver", !current) { request(q.id) }
            }
        }
        if (list.finish()) { rebuildWidgets(); return }

        content.begin(cx, bodyTop, cw, footer - 6)
        section("기본")
        field("퀘스트 ID (소문자·숫자·_·-, 저장 후 변경 불가)", "id", 48, editable = view.originalId.isEmpty())
        field("이름 (1~48자)", "name", 48)
        field("설명 (로그에 표시, 최대 512자)", "description", 512)
        val main = flag("main"); val repeatable = flag("repeatable")
        content.row(20)?.let { y ->
            val half = cw / 2
            button(if (main) "메인 퀘스트: 예" else "메인 퀘스트: 아니오", cx, y, half - 2, "메인 퀘스트는 로그 위쪽에 ★로 표시") { draft.addProperty("main", !main); rebuildWidgets() }
            button(if (repeatable) "반복: 완료 후 다시 받기 가능" else "반복: 한 번만", cx + half, y, cw - half, "반복 가능하면 완료 후 다시 받을 수 있습니다") { draft.addProperty("repeatable", !repeatable); rebuildWidgets() }
        }
        idList("선행 퀘스트 ID (쉼표로 구분, 모두 완료해야 받을 수 있음)", "requires")

        section("퀘스트 라인 · 의뢰/보고 NPC")
        field("퀘스트 라인 이름 (같은 이름끼리 목록에서 묶임, 빈칸: 라인 없음)", "line", 48)
        npcPicker("의뢰 NPC (말 걸면 받을 수 있을 때 이 퀘스트를 줌)", "giver", "없음 (NPC 이벤트로만 시작)")
        field("의뢰 대사 (빈칸: 기본 문구, {player})", "offerText", 256)
        npcPicker("보고 NPC (목표를 채우고 말 걸면 완료)", "reporter", "의뢰 NPC와 같음")
        field("진행 중 대사 (보고 NPC, 빈칸: 기본 문구 + 남은 목표)", "progressText", 256)
        field("보고(완료) 대사 (빈칸: 기본 문구)", "completeText", 256)
        content.row(20)?.let { y ->
            val dirty = draft.toString() != baseline
            button("+ 이 퀘스트 다음 단계 만들기", cx, y, cw,
                if (dirty) "먼저 저장하세요." else "같은 라인, 이 퀘스트가 선행, 보고 NPC가 의뢰하는 새 퀘스트 초안",
                active = view.originalId.isNotEmpty() && !dirty) {
                send(QuestEditorRequest("next", view.originalId), "다음 단계 초안을 만들고 있습니다.")
            }
        }
        note("§7대화 전용 NPC는 의뢰·보고를 처리하면 다른 대사·이벤트를 생략합니다. 트레이너 NPC는 이어서 도전 대화창이 열립니다.")

        val objectives = array(draft, "objectives")
        section("목표 · ${objectives.size()}/${QuestRules.MAX_OBJECTIVES} (모두 채우면 NPC에게 보고)")
        val ordered = flag("ordered")
        content.row(20)?.let { y ->
            button(if (ordered) "목표 순서: 위에서부터 차례로" else "목표 순서: 자유 (아무 순서)", cx, y, cw,
                "차례로: 앞 목표를 모두 채워야 다음 목표가 진행됩니다. 로그에는 잠긴 목표로 표시됩니다.") {
                draft.addProperty("ordered", !ordered); rebuildWidgets()
            }
        }
        for (i in 0 until objectives.size()) {
            val o = objectives[i].asJsonObject
            val type = o.get("type")?.asString?.takeIf { it in QuestRules.OBJECTIVE_TYPES } ?: "trainer"
            content.row(20)?.let { y ->
                button("목표 ${i + 1}: ${typeLabels.getValue(type)}", cx, y, cw - 24, "누를 때마다 종류가 바뀝니다") {
                    val all = QuestRules.OBJECTIVE_TYPES
                    o.addProperty("type", all[(all.indexOf(type) + 1) % all.size]); rebuildWidgets()
                }
                button("×", cx + cw - 20, y, 20, "목표 삭제", active = objectives.size() > 1) { objectives.remove(i); rebuildWidgets() }
            }
            if (type == "talk" || type == "visit") cells(Cell(idLabels.getValue(type), o, "id", 128), Cell("설명 (빈칸: 자동)", o, "text", 128))
            else cells(Cell(idLabels.getValue(type), o, "id", 128), Cell("수량", o, "count", 4), Cell("설명 (빈칸: 자동)", o, "text", 128))
        }
        content.row(20)?.let { y ->
            button("+ 목표 추가", cx, y, cw, active = objectives.size() < QuestRules.MAX_OBJECTIVES) { objectives.add(gson.toJsonTree(QuestObjective())); rebuildWidgets() }
        }
        note("§7트레이너 승리·포획은 퀘스트를 받은 뒤부터 셉니다. 아이템 전달은 보고할 때 가져갑니다. NPC 대화는 그 트레이너 NPC에게 말 걸면 채워집니다.")

        section("보상")
        cells(Cell("포켓달러 P", draft, "rewardMoney", 9), Cell("트레이너 경험치", draft, "rewardExp", 7))
        val items = array(draft, "rewardItems")
        for (i in 0 until items.size()) {
            val r = items[i].asJsonObject
            cells(Cell("아이템 ${i + 1} · ID", r, "item", 128), Cell("수량 (1~64)", r, "count", 2)) { items.remove(i); rebuildWidgets() }
        }
        val commands = array(draft, "rewardCommands")
        for (i in 0 until commands.size()) {
            val y = content.row(30) ?: continue
            labels += Label("명령어 ${i + 1} ({player}, {uuid}, 서버 권한)", cx, y, cw)
            val index = i
            val b = addRenderableWidget(EditBox(font, cx, y + 10, cw - 24, 18, Component.literal("command")))
            b.setMaxLength(256); b.value = commands[i].asString; b.setEditable(!waiting)
            b.setResponder { if (index < commands.size()) commands.set(index, JsonPrimitive(it)) }
            button("×", cx + cw - 20, y + 9, 20, "삭제") { commands.remove(index); rebuildWidgets() }
        }
        content.row(20)?.let { y ->
            val half = cw / 2
            button("+ 아이템 (${items.size()}/16)", cx, y, half - 2, active = items.size() < 16) { items.add(gson.toJsonTree(TrainerReward())); rebuildWidgets() }
            button("+ 명령어 (${commands.size()}/8)", cx + half, y, cw - half, active = commands.size() < 8) { commands.add(JsonPrimitive("give {player} minecraft:emerald 1")); rebuildWidgets() }
        }

        section("지역 개방")
        idList("완료하면 열리는 영역 ID (쉼표로 구분, region.json)", "unlockRegions")
        note("§7여기 적은 영역은 이 퀘스트(또는 같은 영역을 여는 다른 퀘스트)를 완료하기 전에는 들어갈 수 없고 공중날기도 안 됩니다.")
        note("§7크리에이티브·관전 모드는 막지 않습니다.")
        if (content.finish()) { rebuildWidgets(); return }

        val bw = 64
        button("저장", left + panelW - (bw + 4) - 4, footer, bw) { save() }
        button("삭제", left + panelW - 2 * (bw + 4) - 4, footer, bw, active = view.originalId.isNotEmpty()) { delete() }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + panelW - 5, top + 2) { onClose() })
    }

    /** NPC choice from the server's trainer list (keeps an unknown saved ID visible). */
    private fun npcPicker(label: String, key: String, none: String) {
        val y = content.row(30) ?: return
        labels += Label(label, cx, y, cw)
        val current = draft.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val shown = if (current.isEmpty()) none else (view.trainers[current]?.let { "$it · $current" } ?: "$current (없는 NPC)")
        button("$shown ▾", cx, y + 9, cw) {
            val options = listOf(com.wagyumon.client.editor.Option("", none)) +
                view.trainers.entries.sortedBy { it.value }.map { com.wagyumon.client.editor.Option(it.key, it.value) }
            minecraft?.setScreen(com.wagyumon.client.editor.OptionPickerScreen(this, Component.literal(label), options, current) { picked ->
                draft.addProperty(key, picked)
            })
        }
    }

    /** Sidebar groups: (line name, quests with chain depth), named lines first in file order, then quests without a line. */
    private fun lines(): List<Pair<String, List<Pair<com.wagyumon.feature.quest.QuestSummary, Int>>>> {
        val groups = view.quests.groupBy { it.line }.entries.sortedBy { it.key.isEmpty() }
        return groups.map { (line, quests) ->
            val ids = quests.map { it.id }.toSet()
            val out = mutableListOf<Pair<com.wagyumon.feature.quest.QuestSummary, Int>>()
            val seen = HashSet<String>()
            fun walk(q: com.wagyumon.feature.quest.QuestSummary, depth: Int) {
                if (!seen.add(q.id)) return
                out += q to depth
                quests.filter { q.id in it.requires }.forEach { walk(it, depth + 1) }
            }
            // Roots: no prerequisite inside this line.
            quests.filter { q -> q.requires.none { it in ids } }.forEach { walk(it, 0) }
            quests.forEach { walk(it, 0) } // anything left (should not happen: cycles are rejected)
            line to out
        }
    }

    private fun discard(action: () -> Unit) {
        if (draft.toString() == baseline) action() else minecraft?.setScreen(ConfirmScreen({ yes ->
            if (yes) action() else minecraft?.setScreen(this)
        }, Component.literal("변경사항 버리기"), Component.literal("저장하지 않은 변경사항을 버릴까요?")))
    }

    private fun send(request: QuestEditorRequest, waitingMessage: String) {
        if (WagyumonClientNetwork.send(request)) { waiting = true; waitTicks = 0; message = waitingMessage; rebuildWidgets() }
        else message = "서버가 퀘스트 편집기를 지원하지 않습니다."
    }

    private fun request(id: String) = discard {
        minecraft?.setScreen(this)
        send(QuestEditorRequest("open", id), "퀘스트를 불러오고 있습니다.")
    }

    private fun save() {
        try {
            val json = gson.toJson(gson.fromJson(draft, QuestDefinition::class.java))
            require(json.toByteArray(Charsets.UTF_8).size <= QuestEditorRequest.MAX_JSON) { "입력 내용이 전송 한도 28 KB를 넘었습니다." }
            send(QuestEditorRequest("save", view.originalId, json), "서버에서 퀘스트를 검증하고 있습니다.")
        } catch (e: Exception) { message = "숫자와 입력값을 확인하세요: ${e.message}"; rebuildWidgets() }
    }

    private fun delete() {
        val id = view.originalId
        minecraft?.setScreen(ConfirmScreen({ yes ->
            minecraft?.setScreen(this)
            if (yes) send(QuestEditorRequest("delete", id), "삭제하고 있습니다.")
        }, Component.literal("퀘스트 삭제"), Component.literal("퀘스트 $id 을(를) 삭제할까요?")))
    }

    fun accept(next: QuestEditorView) {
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
        g.drawString(font, font.plainSubstrByWidth("퀘스트 편집 · ${view.originalId.ifEmpty { "새 퀘스트" }}", panelW - 120) + changed, left + 10, top + 6, 0xFFFFFF, false)
        labels.forEach { l ->
            if (l.header) {
                EditorTheme.accentMark(g, l.x, l.y - 1, 9)
                g.drawString(font, font.plainSubstrByWidth(l.text, l.width - 6), l.x + 5, l.y, EditorTheme.TEXT, false)
            } else g.drawString(font, font.plainSubstrByWidth(l.text, l.width), l.x, l.y, 0xBBD0DE, false)
        }
        content.renderBar(g)
        list.renderBar(g)
        val messageW = panelW - 3 * 68 - 16
        g.drawString(font, font.plainSubstrByWidth(message, messageW), left + 8, top + panelH - 18, 0xE7C48C, false)
        if (mouseY in top + panelH - 24..top + panelH - 4 && mouseX in left..left + messageW && font.width(message) > messageW)
            g.renderTooltip(font, font.split(Component.literal(message), minOf(360, width - 20)), mouseX, mouseY)
    }
}
