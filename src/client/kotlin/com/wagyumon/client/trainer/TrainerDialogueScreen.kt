package com.wagyumon.client.trainer

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.TrainerChallengePayload
import com.wagyumon.feature.trainer.TrainerChoiceAnswerPayload
import com.wagyumon.feature.trainer.TrainerChoicePayload
import com.wagyumon.feature.trainer.TrainerDialoguePayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence
import kotlin.math.min

class TrainerDialogueScreen(private val dialogue: TrainerDialoguePayload) : Screen(Component.literal(dialogue.name)) {
    private var pages = listOf<List<FormattedCharSequence>>()
    private var page = 0
    private var sent = false
    private var panelWidth = 0
    private var panelHeight = 0
    private var left = 0
    private var top = 0
    private lateinit var previous: Button
    private lateinit var next: Button

    override fun init() {
        panelWidth = min(width - 24, 480).coerceAtLeast(120)
        panelHeight = min(height - 20, 250).coerceAtLeast(120)
        left = (width - panelWidth) / 2; top = (height - panelHeight) / 2
        val lines = dialogue.lines.flatMap { font.split(Component.literal(it), panelWidth - 32) }
        val perPage = ((panelHeight - 136) / (font.lineHeight + 3)).coerceAtLeast(1)
        pages = lines.chunked(perPage).ifEmpty { listOf(emptyList()) }
        page = page.coerceIn(0, pages.lastIndex)
        previous = addRenderableWidget(Button.builder(Component.literal("이전")) { page--; refreshPages() }
            .bounds(left + 16, top + panelHeight - 91, 54, 18).build())
        next = addRenderableWidget(Button.builder(Component.literal("다음")) { page++; refreshPages() }
            .bounds(left + panelWidth - 70, top + panelHeight - 91, 54, 18).build())
        val buttonWidth = (panelWidth - 40) / 2
        val challenge = addRenderableWidget(Button.builder(Component.literal("배틀 도전")) { answer(true) }
            .bounds(left + 16, top + panelHeight - 32, buttonWidth, 20).build())
        challenge.active = dialogue.canChallenge
        addRenderableWidget(Button.builder(Component.literal("다음에 할게요")) { onClose() }
            .bounds(left + 24 + buttonWidth, top + panelHeight - 32, buttonWidth, 20).build())
        refreshPages()
    }
    private fun refreshPages() {
        previous.active = page > 0; next.active = page < pages.lastIndex
        previous.visible = pages.size > 1; next.visible = pages.size > 1
    }
    private fun answer(accept: Boolean) {
        if (sent) return
        sent = true
        WagyumonClientNetwork.send(TrainerChallengePayload(dialogue.token, accept))
        minecraft?.setScreen(null)
    }
    override fun onClose() { answer(false) }
    override fun isPauseScreen() = false
    // super.render 가 배경 블러를 먼저 그리므로 패널은 배경 단계에서, 글자는 super.render 뒤에 그린다.
    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick)
        graphics.fill(0, 0, width, height, 0x88000000.toInt())
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF018202B.toInt())
        graphics.fill(left, top, left + 3, top + panelHeight, 0xFFEDC36A.toInt())
    }
    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawString(font, font.plainSubstrByWidth(dialogue.name, panelWidth - 32), left + 16, top + 15, 0xFFEDC36A.toInt(), false)
        var y = top + 39
        pages.getOrNull(page)?.forEach { line ->
            graphics.drawString(font, line, left + 16, y, 0xFFE9EEF5.toInt(), false)
            y += font.lineHeight + 3
        }
        if (pages.size > 1) graphics.drawCenteredString(font, "${page + 1} / ${pages.size}", width / 2, top + panelHeight - 86, 0xA9BACD)
        font.split(Component.literal(dialogue.status), panelWidth - 32).take(3).forEachIndexed { index, line ->
            graphics.drawString(font, line, left + 16, top + panelHeight - 66 + index * font.lineHeight,
                if (dialogue.canChallenge) 0xFFAFC7BD.toInt() else 0xFFFFBD91.toInt(), false)
        }
    }
}

/** [17] NPC 대화 선택지: 질문과 보기 버튼 2~4개. 닫으면(ESC) 취소로 알린다. */
class TrainerChoiceScreen(private val choice: TrainerChoicePayload) : Screen(Component.literal(choice.name)) {
    private var lines = listOf<FormattedCharSequence>()
    private var sent = false
    private var panelWidth = 0
    private var panelHeight = 0
    private var left = 0
    private var top = 0

    override fun init() {
        panelWidth = min(width - 24, 480).coerceAtLeast(120)
        lines = font.split(Component.literal(choice.question), panelWidth - 32)
        val questionHeight = lines.size.coerceAtMost(8) * (font.lineHeight + 3)
        panelHeight = min(height - 20, 54 + questionHeight + choice.options.size * 24).coerceAtLeast(100)
        left = (width - panelWidth) / 2; top = (height - panelHeight) / 2
        val first = top + panelHeight - 10 - choice.options.size * 24
        choice.options.forEachIndexed { i, option ->
            addRenderableWidget(Button.builder(Component.literal("${i + 1}. $option")) { answer(i) }
                .bounds(left + 16, first + i * 24, panelWidth - 32, 20).build())
        }
    }
    private fun answer(index: Int) {
        if (sent) return
        sent = true
        WagyumonClientNetwork.send(TrainerChoiceAnswerPayload(choice.token, index))
        minecraft?.setScreen(null)
    }
    override fun onClose() { answer(-1) }
    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        // 숫자 키 1~4 로 바로 고르기.
        val index = keyCode - org.lwjgl.glfw.GLFW.GLFW_KEY_1
        if (index in choice.options.indices) { answer(index); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }
    override fun isPauseScreen() = false
    override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick)
        graphics.fill(0, 0, width, height, 0x88000000.toInt())
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF018202B.toInt())
        graphics.fill(left, top, left + 3, top + panelHeight, 0xFFEDC36A.toInt())
    }
    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawString(font, font.plainSubstrByWidth(choice.name, panelWidth - 32), left + 16, top + 15, 0xFFEDC36A.toInt(), false)
        var y = top + 33
        lines.take(8).forEach { line ->
            graphics.drawString(font, line, left + 16, y, 0xFFE9EEF5.toInt(), false)
            y += font.lineHeight + 3
        }
    }
}

object TrainerClient {
    fun register() {
        WagyumonClientNetwork.receive(TrainerDialoguePayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(TrainerDialogueScreen(payload))
        }
        WagyumonClientNetwork.receive(TrainerChoicePayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(TrainerChoiceScreen(payload))
        }
    }
}
