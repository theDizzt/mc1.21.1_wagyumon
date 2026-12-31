package com.wagyumon.client.trainer

import com.google.gson.JsonObject
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.TrainerEditorUi
import com.wagyumon.feature.trainer.TrainerPresetPayload
import com.wagyumon.feature.trainer.TrainerPresetRequest
import com.wagyumon.feature.trainer.TrainerPresetSummary
import com.wagyumon.feature.trainer.TrainerPresetView
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Trainer preset list: apply to the editor draft, save the draft as a new preset, overwrite or delete.
 * [draft] returns the editor's current draft; [onApply] receives a preset trainer (without ID) and a status message.
 */
class TrainerPresetScreen(private val parent: Screen, private val draft: () -> JsonObject,
    private val onApply: (JsonObject, String) -> Unit, private val removeOnSelect: Boolean = false) : Screen(Component.literal(if (removeOnSelect) "제거할 프리셋 선택" else "트레이너 프리셋")), com.wagyumon.client.editor.WidgetEditor {
    private var presets: List<TrainerPresetSummary> = emptyList()
    private var focused = ""
    private var query = ""
    private var listPage = 0
    private var newId = ""
    private var newName = ""
    private var sequence = 0
    private var waiting = false
    private var waitTicks = 0
    private var message = "프리셋 목록을 불러오는 중…"
    private val resultButtons = mutableListOf<Button>()
    private val panelW get() = minOf(width - 24, 480)
    private val panelX get() = (width - panelW) / 2
    private val sideW = 150
    private val listW get() = panelW - sideW - 8
    private val sideX get() = panelX + listW + 8

    override fun init() {
        if (sequence == 0) { // first open: request without rebuilding (we are inside init)
            sequence = 1
            waiting = WagyumonClientNetwork.send(TrainerPresetRequest(1, "list"))
            if (!waiting) message = "서버가 트레이너 프리셋을 지원하지 않습니다."
        }
        val search = addRenderableWidget(EditBox(font, panelX, 30, listW, 20, Component.literal("프리셋 검색")))
        search.setMaxLength(64); search.value = query; search.setHint(Component.literal("ID / 이름 검색"))
        search.setResponder { query = it; listPage = 0; results() }
        val selected = presets.firstOrNull { it.id == focused }
        val idBox = addRenderableWidget(EditBox(font, sideX, height - 188, sideW, 18, Component.literal("새 프리셋 ID")))
        idBox.setMaxLength(48); idBox.value = newId; idBox.setHint(Component.literal("새 ID (소문자·숫자·_·-)"))
        idBox.setResponder { newId = it }
        val nameBox = addRenderableWidget(EditBox(font, sideX, height - 166, sideW, 18, Component.literal("새 프리셋 이름")))
        nameBox.setMaxLength(64); nameBox.value = newName; nameBox.setHint(Component.literal("프리셋 이름"))
        nameBox.setResponder { newName = it }
        button("현재 초안을 새로 저장", sideX, height - 22) { saveNew() }.active = !waiting
        button("편집기에 적용", sideX, height - 114) {
            send(TrainerPresetRequest(0, "load", focused))
        }.active = !waiting && selected != null
        button("현재 초안으로 덮어쓰기", sideX, height - 91) {
            val target = selected ?: return@button
            confirm("프리셋 덮어쓰기", "'${target.name}' (${target.id})을(를) 현재 편집 중인 트레이너 내용으로 덮어쓸까요? 이전 내용은 .json.bak에 보존됩니다.") {
                save(target.id, target.name, target.revision)
            }
        }.active = !waiting && selected != null
        button("삭제", sideX, height - 68) {
            val target = selected ?: return@button
            confirmRemoval(target)
        }.active = !waiting && selected != null
        button("목록 새로고침", sideX, height - 45) { send(TrainerPresetRequest(0, "list")) }.active = !waiting
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(panelX + panelW, 6) { onClose() })
        results()
    }

    private fun button(text: String, x: Int, y: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(text)) { action() }.bounds(x, y, sideW, 20).build())

    private fun results() {
        resultButtons.forEach { removeWidget(it) }; resultButtons.clear()
        fun choice(label: String, y: Int, tooltip: String?, action: () -> Unit): Button {
            val b = Button.builder(Component.literal(font.plainSubstrByWidth(label, listW - 12))) { action() }.bounds(panelX, y, listW, 20).build()
            if (tooltip != null) b.tooltip = Tooltip.create(Component.literal(tooltip))
            resultButtons.add(addRenderableWidget(b)); return b
        }
        val matches = presets.filter { it.id.contains(query, true) || it.name.contains(query, true) || it.trainerName.contains(query, true) }
        val rows = ((height - 132) / 23).coerceAtLeast(1)
        val pages = ((matches.size + rows - 1) / rows).coerceAtLeast(1)
        listPage = listPage.coerceIn(0, pages - 1)
        matches.drop(listPage * rows).take(rows).forEachIndexed { i, p ->
            val warn = if (p.missing.isEmpty()) "" else " ⚠"
            choice("${if (p.id == focused) "▶ " else ""}${p.name} · ${p.id}$warn", 55 + i * 23, details(p)) {
                focused = p.id; rebuildWidgets()
                if (removeOnSelect) confirmRemoval(p)
            }.active = !waiting
        }
        choice("이전 페이지 (${listPage + 1}/$pages)", height - 45, null) { listPage--; results() }.active = listPage > 0
        choice("다음 페이지", height - 22, null) { listPage++; results() }.active = listPage + 1 < pages
    }

    private fun confirmRemoval(target: TrainerPresetSummary) {
        confirm("프리셋 삭제", "'${target.name}' (${target.id}) 프리셋을 삭제할까요? 트레이너 정의와 배치된 NPC에는 영향이 없습니다.") {
            send(TrainerPresetRequest(0, "delete", target.id, target.revision))
        }
    }

    private fun details(p: TrainerPresetSummary) = buildString {
        append("트레이너 이름: ${p.trainerName}\n파티: ${p.partySize}마리\n스킨: ${p.skin.ifEmpty { "기본" }}")
        if (p.missing.isNotEmpty()) append("\n이 서버에 없음: ${p.missing.joinToString()}")
    }

    private fun confirm(title: String, body: String, action: () -> Unit) {
        minecraft!!.setScreen(ConfirmScreen({ yes ->
            minecraft!!.setScreen(this)
            if (yes) action()
        }, Component.literal(title), Component.literal(body)))
    }

    private fun saveNew() {
        val id = newId.trim(); val name = newName.trim()
        if (!id.matches(Regex("[a-z0-9][a-z0-9_-]{0,47}"))) { message = "ID는 영문 소문자·숫자로 시작하는 1~48자(소문자·숫자·_·-)입니다."; return }
        if (name.isEmpty()) { message = "프리셋 이름을 입력하세요."; return }
        if (presets.any { it.id == id }) { message = "이미 있는 ID입니다. 목록에서 선택한 뒤 덮어쓰기를 사용하세요."; return }
        save(id, name, "")
    }

    private fun save(id: String, name: String, revision: String) {
        val json = try {
            val trainer = draft().deepCopy().also { it.remove("id") }
            TrainerEditorUi.gson.toJson(trainer).also {
                require(it.toByteArray(Charsets.UTF_8).size <= 28000) { "트레이너 내용이 전송 한도 28 KB를 넘었습니다." }
            }
        } catch (e: Exception) { message = "초안을 읽지 못했습니다: ${e.message}"; return }
        focused = id
        send(TrainerPresetRequest(0, "save", id, revision, name, json))
    }

    private fun send(request: TrainerPresetRequest) {
        val next = request.copy(sequence = ++sequence)
        if (WagyumonClientNetwork.send(next)) {
            waiting = true; waitTicks = 0; message = "서버에서 처리하는 중…"
        } else message = "서버가 트레이너 프리셋을 지원하지 않습니다."
        if (minecraft?.screen === this) rebuildWidgets()
    }

    fun accept(view: TrainerPresetView) {
        if (view.sequence != sequence) return // a newer request is pending; ignore stale replies
        waiting = false
        presets = view.presets
        message = view.message
        when (view.result) {
            "load" -> {
                val trainer = view.trainer ?: return
                onApply(trainer, view.message)
                minecraft!!.setScreen(parent)
                return
            }
            "save" -> { newId = ""; newName = "" }
            "delete" -> focused = ""
        }
        if (presets.none { it.id == focused }) focused = ""
        rebuildWidgets()
    }

    override fun tick() {
        if (waiting && ++waitTicks > 200) { waiting = false; message = "응답 대기 시간 초과. 목록을 새로고침해 결과를 확인하세요."; rebuildWidgets() }
    }
    override fun onClose() { minecraft!!.setScreen(parent) }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        com.wagyumon.client.editor.EditorTheme.frame(g, panelX - 6, 4, panelX + panelW + 6, height - 1)
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF)
        var y = 34
        val bottom = height - 196
        fun line(text: String, color: Int) {
            for (part in font.split(Component.literal(text), sideW)) {
                if (y + 9 > bottom) return
                g.drawString(font, part, sideX, y, color, false); y += 10
            }
        }
        presets.firstOrNull { it.id == focused }?.let { p ->
            line(p.name, 0xE7C48C)
            details(p).lines().forEach { line(it, if (it.startsWith("이 서버에 없음")) 0xFF9A7A else 0xBBD0DE) }
            y += 4
        }
        line(message, 0xBBD0DE)
        if (presets.isEmpty() && !waiting) g.drawString(font, "저장된 프리셋이 없습니다.", panelX + 4, 61, 0x9AA8B4, false)
    }
}

object TrainerPresetClient {
    fun register() {
        WagyumonClientNetwork.receive(TrainerPresetPayload.TYPE) { payload, client ->
            val view = TrainerEditorUi.gson.fromJson(payload.json, TrainerPresetView::class.java)
            (client.screen as? TrainerPresetScreen)?.accept(view)
        }
    }
}
