package com.wagyumon.client.quest

import com.wagyumon.client.editor.EditorScroll
import com.wagyumon.client.editor.EditorTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.quest.QuestConfig
import com.wagyumon.feature.quest.QuestDialogueEntry
import com.wagyumon.feature.quest.QuestEditorView
import com.wagyumon.feature.quest.QuestEditorViewPayload
import com.wagyumon.feature.quest.QuestLogEntry
import com.wagyumon.feature.quest.QuestLogPayload
import com.wagyumon.feature.quest.QuestLogView
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence

/** 퀘스트 로그: 왼쪽 목록(진행 중 / 완료 탭), 오른쪽 선택한 퀘스트의 설명·목표 진행도·보상. 열 때의 기록이며 다시 열면 갱신. */
class QuestLogScreen(private val view: QuestLogView) : Screen(Component.literal("퀘스트 로그")), com.wagyumon.client.editor.LightEditor {
    private var showDone = false
    /** [19] 대화 기록 탭. */
    private var showTalks = false
    private var talkQuery = ""
    private var selectedTalk = 0
    private var selected: String? = null
    private var left = 0
    private var top = 0
    private var panelW = 0
    private var panelH = 0
    private var sidebar = 0
    private val list = EditorScroll(22)
    private val detail = EditorScroll(12)
    private sealed interface Line
    private data class Text(val text: FormattedCharSequence, val color: Int) : Line
    private data class Header(val text: String) : Line
    private data class Bar(val text: String, val now: Int, val need: Int, val locked: Boolean = false) : Line
    private data class Placed(val line: Line, val y: Int)
    private val placed = mutableListOf<Placed>()

    private fun shown(): List<QuestLogEntry> = view.quests.filter { (it.state == "done") == showDone }
    private fun current(): QuestLogEntry? = shown().firstOrNull { it.id == selected } ?: shown().firstOrNull()

    override fun init() {
        placed.clear()
        panelW = (width - 16).coerceAtMost(520)
        panelH = (height - 16).coerceAtMost(300)
        left = (width - panelW) / 2; top = (height - panelH) / 2
        sidebar = (panelW * 0.36).toInt()
        val bodyTop = top + EditorTheme.HEADER_HEIGHT + 8
        val active = view.quests.count { it.state != "done" }
        val done = view.quests.size - active
        val third = (sidebar - 6) / 3
        addRenderableWidget(Button.builder(Component.literal("진행 $active")) { tab(false) }.bounds(left + 6, bodyTop, third - 1, 20).build()).active = showDone || showTalks
        addRenderableWidget(Button.builder(Component.literal("완료 $done")) { tab(true) }.bounds(left + 7 + third, bodyTop, third - 1, 20).build()).active = !showDone || showTalks
        addRenderableWidget(Button.builder(Component.literal("대화 ${view.dialogues.size}")) { talks() }.bounds(left + 8 + third * 2, bodyTop, sidebar - 14 - third * 2, 20)
            .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("끝까지 본 NPC 대화를 다시 봅니다"))).build()).active = !showTalks
        if (showTalks) { talkInit(bodyTop); return }
        list.begin(left + 6, bodyTop + 24, sidebar - 12, top + panelH - 30)
        val chosen = current()
        shown().forEach { q ->
            val y = list.row(20, 2) ?: return@forEach
            val mark = when (q.state) { "ready" -> "§a✔ "; "done" -> "§7"; else -> if (q.main) "§e★ " else "" }
            val b = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(mark + q.name, sidebar - 20))) { selected = q.id; detail.reset(); rebuildWidgets() }
                .bounds(left + 6, y, sidebar - 12, 20).build())
            b.active = q.id != chosen?.id
        }
        if (list.finish()) { rebuildWidgets(); return }

        val dx = left + sidebar + 6
        val dw = left + panelW - 14 - dx
        detail.begin(dx, bodyTop, dw, top + panelH - 30)
        if (chosen != null) {
            fun add(line: Line, h: Int) { detail.row(h, 2)?.let { placed += Placed(line, it) } }
            add(Header(chosen.name + when (chosen.state) { "ready" -> "  §a보고 가능"; "done" -> "  §7완료" + if (chosen.completions > 1) " ×${chosen.completions}" else ""; else -> "  §e진행 중" }), 12)
            chosen.description.split('\n').forEach { para -> font.split(Component.literal(para), dw).forEach { add(Text(it, EditorTheme.TEXT_DIM), 10) } }
            detail.space(4)
            add(Header("목표"), 12)
            chosen.objectives.forEach { add(Bar(it.text, it.now, it.need, it.locked), 20) }
            if (chosen.rewards.isNotEmpty()) {
                detail.space(4)
                add(Header("보상"), 12)
                chosen.rewards.forEach { r -> font.split(Component.literal("· $r"), dw).forEach { add(Text(it, 0xFFB7831A.toInt()), 10) } }
            }
            if (chosen.state == "ready") { detail.space(4); add(Text(Component.literal("§a목표를 모두 채웠습니다. 의뢰한 NPC에게 보고하세요.").visualOrderText, EditorTheme.TEXT), 10) }
            // [19] Conversations read while this quest was in progress with its giver / reporter.
            val related = view.dialogues.filter { chosen.id in it.quests }
            if (related.isNotEmpty()) {
                detail.space(4)
                add(Header("관련 대화"), 12)
                related.forEach { d ->
                    val y = detail.row(20, 2) ?: return@forEach
                    addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth("▶ ${d.name} · ${preview(d)}", dw - 8))) {
                        com.wagyumon.client.trainer.TrainerClient.replay(d.name, d.lines, this)
                    }.bounds(dx, y, dw, 20).build())
                }
            }
        }
        if (detail.finish()) { rebuildWidgets(); return }
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }.bounds(left + panelW - 62, top + panelH - 25, 54, 20).build())
    }

    private fun tab(done: Boolean) { com.wagyumon.client.editor.UiSounds.tab(); showDone = done; showTalks = false; selected = null; list.reset(); detail.reset(); rebuildWidgets() }
    private fun talks() { com.wagyumon.client.editor.UiSounds.tab(); showTalks = true; selectedTalk = 0; list.reset(); detail.reset(); rebuildWidgets() }

    private fun preview(d: QuestDialogueEntry): String =
        d.lines.firstOrNull()?.let { com.wagyumon.feature.trainer.DialogueLines.parse(it).text }.orEmpty()
    private fun shownTalks(): List<QuestDialogueEntry> {
        val words = talkQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return view.dialogues.filter { d -> words.all { w -> d.name.lowercase().contains(w) || d.lines.any { it.lowercase().contains(w) } } }
    }
    private fun date(millis: Long) = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .format(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()))

    /** [19] 대화 기록: search + newest-first list on the left, the conversation text and 다시 보기 on the right. */
    private fun talkInit(bodyTop: Int) {
        val search = net.minecraft.client.gui.components.EditBox(font, left + 6, bodyTop + 24, sidebar - 12, 16, Component.literal("검색"))
        search.setHint(Component.literal("NPC·대사 검색"))
        search.value = talkQuery
        search.setResponder { if (it != talkQuery) { talkQuery = it; selectedTalk = 0; list.reset(); detail.reset(); rebuildWidgets() } }
        addRenderableWidget(search)
        if (talkQuery.isNotEmpty()) { setFocused(search); search.moveCursorToEnd(false) }
        val talks = shownTalks()
        list.begin(left + 6, bodyTop + 44, sidebar - 12, top + panelH - 30)
        talks.forEachIndexed { i, d ->
            val y = list.row(20, 2) ?: return@forEachIndexed
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth("${d.name} · ${date(d.last)}", sidebar - 20))) {
                selectedTalk = i; detail.reset(); rebuildWidgets()
            }.bounds(left + 6, y, sidebar - 12, 20).build()).active = i != selectedTalk
        }
        if (list.finish()) { rebuildWidgets(); return }
        val dx = left + sidebar + 6
        val dw = left + panelW - 14 - dx
        detail.begin(dx, bodyTop, dw, top + panelH - 54)
        val chosen = talks.getOrNull(selectedTalk)
        if (chosen != null) {
            fun add(line: Line, h: Int) { detail.row(h, 2)?.let { placed += Placed(line, it) } }
            add(Header(chosen.name + "  §7" + date(chosen.last) + if (chosen.count > 1) " · ${chosen.count}번 봄" else ""), 12)
            chosen.lines.forEach { raw ->
                val line = com.wagyumon.feature.trainer.DialogueLines.parse(raw)
                val who = when (line.speaker) { "player" -> "§b" + line.name.ifEmpty { "나" } + "§r: "; "narrator" -> "§7"; else -> line.name.ifEmpty { chosen.name } + ": " }
                font.split(Component.literal(who + line.text), dw).forEach { add(Text(it, EditorTheme.TEXT_DIM), 10) }
                detail.space(3)
            }
            if (chosen.quests.isNotEmpty()) {
                detail.space(4)
                add(Text(Component.literal("§7관련 퀘스트: " + chosen.quests.joinToString { id -> view.quests.firstOrNull { it.id == id }?.name ?: id }).visualOrderText, EditorTheme.TEXT_DIM), 10)
            }
            addRenderableWidget(Button.builder(Component.literal("▶ 다시 보기")) { com.wagyumon.client.trainer.TrainerClient.replay(chosen.name, chosen.lines, this) }
                .bounds(dx, top + panelH - 50, 90, 20).build())
        }
        if (detail.finish()) { rebuildWidgets(); return }
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }.bounds(left + panelW - 62, top + panelH - 25, 54, 20).build())
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val target = when {
            list.contains(mouseX, mouseY) -> list
            detail.contains(mouseX, mouseY) -> detail
            else -> return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        }
        if (target.scroll(scrollY)) rebuildWidgets()
        return true
    }

    override fun isPauseScreen() = false

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        EditorTheme.frame(g, left, top, left + panelW, top + panelH)
        EditorTheme.inset(g, left + 3, top + EditorTheme.HEADER_HEIGHT + 5, left + sidebar, top + panelH - 28)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, "퀘스트 로그", left + 10, top + 6, EditorTheme.TEXT, false)
        val x = detail.x; val w = detail.width
        for (p in placed) when (val line = p.line) {
            is Header -> {
                EditorTheme.accentMark(g, x, p.y, 10)
                g.drawString(font, font.plainSubstrByWidth(line.text, w - 6), x + 5, p.y + 1, EditorTheme.TEXT, false)
            }
            is Text -> g.drawString(font, line.text, x, p.y, line.color, false)
            is Bar -> {
                val done = line.now >= line.need
                val count = if (line.locked) "앞 목표 먼저" else "${line.now}/${line.need}"
                g.drawString(font, font.plainSubstrByWidth((if (done) "§a✔ " else "") + line.text, w - font.width(count) - 6), x, p.y,
                    if (line.locked) EditorTheme.TEXT_DIM else EditorTheme.TEXT, false)
                g.drawString(font, count, x + w - font.width(count), p.y, if (done) EditorTheme.ACCENT else EditorTheme.TEXT_DIM, false)
                g.fill(x, p.y + 12, x + w, p.y + 16, EditorTheme.PANEL)
                val filled = if (line.locked) 0 else if (line.need <= 0) w else (w.toLong() * line.now.coerceIn(0, line.need) / line.need).toInt()
                g.fill(x, p.y + 12, x + filled, p.y + 16, if (done) EditorTheme.ACCENT else 0xFF5B8DEF.toInt())
            }
        }
        if (showTalks) {
            if (shownTalks().isEmpty()) g.drawCenteredString(font, if (view.dialogues.isEmpty()) "아직 끝까지 본 대화가 없습니다." else "검색 결과가 없습니다.",
                x + w / 2, detail.top + 20, EditorTheme.TEXT_DIM)
        } else if (shown().isEmpty()) g.drawCenteredString(font, if (showDone) "완료한 퀘스트가 없습니다." else "진행 중인 퀘스트가 없습니다.",
            x + w / 2, detail.top + 20, EditorTheme.TEXT_DIM)
        list.renderBar(g)
        detail.renderBar(g)
    }
}

object QuestClient {
    fun register() {
        WagyumonClientNetwork.receive(QuestLogPayload.TYPE) { payload, client ->
            if (client.player == null) return@receive
            client.setScreen(QuestLogScreen(QuestConfig.gson.fromJson(payload.json, QuestLogView::class.java)))
        }
        WagyumonClientNetwork.receive(QuestEditorViewPayload.TYPE) { payload, client ->
            if (client.player == null) return@receive
            val view = QuestConfig.gson.fromJson(payload.json, QuestEditorView::class.java)
            val current = client.screen
            if (current is QuestEditorScreen && view.result != "open") current.accept(view)
            else if (view.result != "error") client.setScreen(QuestEditorScreen(view))
            else client.player?.displayClientMessage(Component.literal(view.message), false)
        }
    }
}
