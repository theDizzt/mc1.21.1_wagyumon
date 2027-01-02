package com.wagyumon.client.trainer

import com.wagyumon.client.samples.PokemonSampleScreen
import com.wagyumon.feature.samples.SampleCategory

import com.cobblemon.mod.common.api.types.ElementalTypes
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.TrainerDrawnSample
import com.wagyumon.feature.trainer.TrainerEditorUi
import com.wagyumon.feature.trainer.TrainerPartyDrawPayload
import com.wagyumon.feature.trainer.TrainerPartyDrawRequest
import com.wagyumon.feature.trainer.TrainerPartyDrawView
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Random party from saved samples: choose count, type filter and duplicate policy, draw (server), preview, apply.
 * [onApply] receives the drawn sample IDs in party order; nothing is saved until the editor's 저장.
 */
class TrainerPartyDrawScreen(private val parent: Screen, private val onApply: (List<String>) -> Unit) :
    Screen(Component.literal("무작위 파티 구성")), com.wagyumon.client.editor.WidgetEditor {
    private companion object {
        var count = 3
        var typeIndex = 0 // 0 = any; persists between openings like the other options
        var duplicates = false
    }
    /** "" (any) followed by every Cobblemon type name. */
    private val types: List<String> = listOf("") + ElementalTypes.all().map { it.name.lowercase() }
    private var picks: List<TrainerDrawnSample> = emptyList()
    private var category = ""
    private var sequence = 0
    private var waiting = false
    private var waitTicks = 0
    private var message = "마릿수와 타입을 정한 뒤 추첨하세요. 결과를 확인하고 적용하면 현재 파티 초안을 바꿉니다."
    private val panelW get() = minOf(width - 24, 420)
    private val panelX get() = (width - panelW) / 2

    private fun typeLabel(name: String): String =
        if (name.isEmpty()) "전체" else ElementalTypes.get(name)?.displayName?.string ?: name

    override fun init() {
        typeIndex = typeIndex.coerceIn(0, types.size - 1)
        val slot = panelW / 4
        button("마릿수: $count", panelX, 30, slot - 3) { count = count % 6 + 1; rebuildWidgets() }
        button("타입: ${typeLabel(types[typeIndex])}", panelX + slot, 30, slot - 3) {
            typeIndex = (typeIndex + 1) % types.size; rebuildWidgets()
        }.also { it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal("샘플 포켓몬의 종·폼 타입 중 하나라도 맞으면 후보입니다.")) }
        button(if (duplicates) "중복: 허용" else "중복: 금지", panelX + slot * 2, 30, slot - 3) {
            duplicates = !duplicates; rebuildWidgets()
        }.also { it.tooltip = net.minecraft.client.gui.components.Tooltip.create(Component.literal("금지: 같은 샘플을 두 번 뽑지 않습니다. 후보가 부족하면 있는 만큼만 뽑습니다.\n허용: 같은 샘플이 여러 번 나올 수 있습니다.")) }
        button("분류: ${SampleCategory.label(category)}", panelX + slot * 3, 30, panelW - slot * 3) {
            PokemonSampleScreen.pickCategory(this, category) { selected ->
                if (selected != category) {
                    category = selected
                    picks = emptyList()
                    message = "분류를 변경했습니다. 다시 추첨하세요."
                }
            }
        }.active = !waiting
        val half = panelW / 2
        button(if (picks.isEmpty()) "추첨" else "다시 추첨", panelX, height - 45, half - 3) { draw() }.active = !waiting
        button("적용 (파티 초안 교체)", panelX + half, height - 45, panelW - half) {
            onApply(picks.map { it.id }); minecraft!!.setScreen(parent)
        }.active = !waiting && picks.isNotEmpty()
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(panelX + panelW, 6) { onClose() })
    }

    private fun button(text: String, x: Int, y: Int, w: Int, action: () -> Unit): Button =
        addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text, w - 8))) { action() }.bounds(x, y, w, 20).build())

    private fun draw() {
        val request = TrainerPartyDrawRequest(++sequence, count, types[typeIndex], duplicates, category)
        if (WagyumonClientNetwork.send(request)) { waiting = true; waitTicks = 0; message = "서버에서 추첨하는 중…" }
        else message = "서버가 무작위 구성을 지원하지 않습니다."
        rebuildWidgets()
    }

    fun accept(view: TrainerPartyDrawView) {
        if (view.sequence != sequence) return
        waiting = false
        message = view.message
        if (view.ok) picks = view.picks
        rebuildWidgets()
    }

    override fun tick() {
        if (waiting && ++waitTicks > 200) { waiting = false; message = "응답 대기 시간 초과. 다시 추첨하세요."; rebuildWidgets() }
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
        var y = 60
        picks.forEachIndexed { i, p ->
            val types = p.types.joinToString("/") { typeLabel(it) }.ifEmpty { "?" }
            val line = "${i + 1}. ${p.name} · ${p.species} Lv.${p.level} · $types · @sample:${p.id}"
            g.drawString(font, font.plainSubstrByWidth(line, panelW), panelX, y, 0xE7EEF4, false)
            y += 13
        }
        y += 6
        for (part in font.split(Component.literal(message), panelW)) {
            if (y + 9 > height - 50) break
            g.drawString(font, part, panelX, y, 0xE7C48C, false); y += 10
        }
    }
}

object TrainerPartyDrawClient {
    fun register() {
        WagyumonClientNetwork.receive(TrainerPartyDrawPayload.TYPE) { payload, client ->
            val view = TrainerEditorUi.gson.fromJson(payload.json, TrainerPartyDrawView::class.java)
            (client.screen as? TrainerPartyDrawScreen)?.accept(view)
        }
    }
}
