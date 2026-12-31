package com.wagyumon.client.tower

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.tower.TowerRequest
import com.wagyumon.feature.tower.TowerView
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.UUID

class TowerScreen(private var data: JsonObject) : Screen(Component.literal("랜덤 엔트리 배틀 타워")) {
    private var waiting = false
    private var ticks = 0
    private var localMessage = ""
    private val panelWidth get() = (width - 16).coerceAtMost(430)
    private val left get() = (width - panelWidth) / 2
    fun update(next: JsonObject) { data = next; waiting = false; localMessage = ""; rebuildWidgets() }
    private fun send(action: String) {
        if (WagyumonClientNetwork.send(TowerRequest(UUID.fromString(data["token"].asString), action))) {
            waiting = true; ticks = 0; localMessage = "서버 응답을 기다리고 있습니다..."; rebuildWidgets()
        } else localMessage = "서버가 타워 메뉴를 지원하지 않습니다."
    }
    private fun confirm(message: String, action: String) {
        minecraft!!.setScreen(ConfirmScreen({ yes -> minecraft!!.setScreen(this); if (yes) send(action) }, title, Component.literal(message)))
    }
    private fun button(label: String, x: Int, y: Int, w: Int, enabled: Boolean = true, action: () -> Unit) {
        addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(x, y, w, 20).build()).active = enabled && !waiting
    }
    override fun init() {
        val active = data["active"].asBoolean
        val fighting = data["battle"].asBoolean
        val blocked = data["blocked"].asBoolean
        val w = (panelWidth - 26) / 3
        button(if (active) "다음 라운드" else "새 도전", left + 8, height - 62, w, data["enabled"].asBoolean && !fighting && !blocked) {
            if (active) send("next") else confirm("무작위 임시 파티로 도전합니다. 종료·접속 종료 시 도전은 끝나며 기존 파티는 그대로 보존됩니다. 시작할까요?", "start")
        }
        button("보상 수령", left + 13 + w, height - 62, w, data["mail"].asLong > 0 && !fighting) { send("claim") }
        button("도전 종료", left + 18 + w * 2, height - 62, w, active) {
            confirm("현재 도전을 종료할까요? 현재 배틀은 승리로 처리되지 않으며 이미 얻은 기록과 보상은 유지됩니다.", "quit")
        }
        button("새로고침", left + panelWidth - w - 8, height - 36, w) { send("refresh") }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + panelWidth - 6, 12) { onClose() })
    }
    override fun tick() {
        if (waiting && ++ticks > 200) { waiting = false; localMessage = "응답 지연. 메뉴를 다시 열어 상태를 확인하세요."; rebuildWidgets() }
    }
    override fun isPauseScreen() = false
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.renderBackground(g, mx, my, delta)
        g.fill(left, 6, left + panelWidth, height - 6, 0xF01C2938.toInt())
        g.fill(left, 6, left + panelWidth, 9, 0xFFE3C879.toInt())
        g.fill(left + 6, 64, left + panelWidth - 6, height - 82, 0xFF294555.toInt())
    }
    override fun render(g: GuiGraphics, mx: Int, my: Int, delta: Float) {
        super.render(g, mx, my, delta)
        fun text(value: String, y: Int, color: Int = 0xEDF7FF) {
            g.drawString(font, font.plainSubstrByWidth(value, panelWidth - 20), left + 10, y, color, false)
        }
        text(title.string, 16, 0xFFE3A0)
        text("현재 ${data["wins"].asInt}연승 · 최고 ${data["best"].asInt}연승 · 누적 ${data["total"].asLong}승", 33)
        text("타워 포인트 ${data["points"].asLong} · 미수령 기술머신 ${data["mail"].asLong}개", 47, 0xA7DFCA)
        text(data["rules"].asString, 70, 0xB5D4E4)
        val party = data.getAsJsonArray("party").map { it.asString }
        text(if (party.isEmpty()) "도전 시작 시 엔트리를 무작위로 배정합니다." else "엔트리: " + party.joinToString(" / "), 85)
        data.getAsJsonArray("rewards").map { it.asString }.take(((height - 200) / 14).coerceIn(1, 3)).forEachIndexed { i, value -> text(value, 105 + i * 14, 0xEADDB4) }
        val message = localMessage.ifEmpty { data["message"].asString }.ifEmpty { "보상 수령: 개인 기술머신 케이스에 자동 보관" }
        text(message, height - 77, 0xF0CB8A)
        if (my in height - 81 until height - 64) g.renderTooltip(font, font.split(Component.literal(message), panelWidth - 20), mx, my)
        if (my in 82..99 && party.isNotEmpty()) g.renderTooltip(font, font.split(Component.literal(party.joinToString(" / ")), panelWidth - 20), mx, my)
    }
    companion object {
        fun register() {
            WagyumonClientNetwork.receive(TowerView.TYPE) { packet, client ->
                val view = JsonParser.parseString(packet.json).asJsonObject
                val screen = client.screen as? TowerScreen
                // Never close a Cobblemon battle screen which may already have opened.
                if (view["battle"].asBoolean) {
                    if (screen != null) client.setScreen(null)
                    if (view["message"].asString.isNotEmpty()) client.player?.sendSystemMessage(Component.literal(view["message"].asString))
                } else if (screen != null) screen.update(view) else client.setScreen(TowerScreen(view))
            }
        }
    }
}
