package com.wagyumon.client.nickname

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.nickname.NicknameRegistry
import com.wagyumon.feature.nickname.NicknameScreenPayload
import com.wagyumon.feature.nickname.NicknameSubmitPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class NicknameScreen(private val data: NicknameScreenPayload, val card: com.wagyumon.client.card.TrainerCardScreen? = null) : Screen(Component.literal("닉네임 설정")) {
    private lateinit var input: EditBox
    private lateinit var save: Button
    private var message = data.message
    private var left = 0
    private var top = 0
    private var panelWidth = 0
    private var bytes = 0
    private var waiting = false
    private var waitTicks = 0

    override fun init() {
        val previous = if (::input.isInitialized) input.value else data.name
        panelWidth = minOf(360, width - 24).coerceAtLeast(180)
        left = (width - panelWidth) / 2; top = (height - 180) / 2
        input = addRenderableWidget(EditBox(font, left + 16, top + 49, panelWidth - 32, 20, Component.literal("닉네임")))
        input.setMaxLength(64)
        save = addRenderableWidget(Button.builder(Component.literal("저장")) {
            waiting = true; waitTicks = 0; save.active = false
            if (!WagyumonClientNetwork.send(NicknameSubmitPayload(input.value))) {
                waiting = false; message = "서버가 닉네임 설정을 지원하지 않습니다."; update()
            }
        }.bounds(left + 16, top + 145, (panelWidth - 40) / 2, 20).build())
        addRenderableWidget(Button.builder(Component.literal(if (card == null) "나중에" else "취소")) { onClose() }
            .bounds(left + panelWidth / 2 + 4, top + 145, (panelWidth - 40) / 2, 20).build())
        input.setResponder { update() }
        input.value = previous
        setInitialFocus(input)
        update()
    }
    private fun update() {
        val value = NicknameRegistry.normalize(input.value)
        bytes = value.toByteArray(Charsets.UTF_8).size
        save.active = !waiting && NicknameRegistry.valid(value)
    }
    override fun tick() {
        if (waiting && ++waitTicks > 100) { waiting = false; message = "응답을 기다리지 못했습니다. 다시 시도해 주세요."; update() }
    }
    override fun isPauseScreen() = false
    override fun onClose() { minecraft?.setScreen(card) }
    // 블러는 renderBackground 에서 걸리므로, 패널은 여기서 그리고 글자는 super.render 뒤에 그린다.
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        g.fill(0, 0, width, height, 0x88000000.toInt())
        g.fill(left, top, left + panelWidth, top + 180, 0xF018202B.toInt())
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, title, left + 16, top + 14, 0xFF53CF97.toInt(), false)
        g.drawString(font, "한글 가능 · 최대 32바이트 · $bytes/32", left + 16, top + 32, if (bytes > 32) 0xFF7777 else 0xE9EEF5, false)
        font.split(Component.literal(message), panelWidth - 32).take(3).forEachIndexed { index, line ->
            g.drawString(font, line, left + 16, top + 78 + index * 12, 0xE9EEF5, false)
        }
        g.drawString(font, "숫자 태그는 서버에서 자동 배정됩니다.", left + 16, top + 122, 0xA9BACD, false)
    }
}

object NicknameClient {
    fun register() {
        WagyumonClientNetwork.receive(NicknameScreenPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) {
                val current = client.screen
                val editor = current as? NicknameScreen
                if (payload.saved) {
                    if (editor != null) {
                        client.setScreen(null)
                        if (editor.card != null) client.connection?.sendCommand("wm card")
                    }
                } else client.setScreen(NicknameScreen(payload, editor?.card ?: (current as? com.wagyumon.client.card.TrainerCardScreen)))
            }
        }
    }
}
