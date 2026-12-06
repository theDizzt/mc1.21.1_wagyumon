package com.wagyumon.client.stats

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.stats.StatsPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence

class StatsScreen(private val data: StatsPayload) : Screen(Component.literal("${data.name}의 기록")) {
    private var page = 0
    private var pages = listOf<List<FormattedCharSequence>>()
    private var panelWidth = 0
    private var panelHeight = 0
    private var left = 0
    private var top = 0

    override fun init() {
        panelWidth = minOf(380, width - 20).coerceAtLeast(100)
        panelHeight = minOf(310, height - 20).coerceAtLeast(110)
        left = (width - panelWidth) / 2
        top = (height - panelHeight) / 2
        val lines = data.rows.flatMap { font.split(Component.literal(it), panelWidth - 28) }
        pages = lines.chunked(((panelHeight - 85) / (font.lineHeight + 5)).coerceAtLeast(1)).ifEmpty { listOf(emptyList()) }
        page = page.coerceIn(0, pages.lastIndex)
        addRenderableWidget(Button.builder(Component.literal("이전")) { page--; rebuildWidgets() }
            .bounds(left + 12, top + panelHeight - 30, 48, 20).build()).active = page > 0
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }
            .bounds(left + panelWidth / 2 - 24, top + panelHeight - 30, 48, 20).build())
        addRenderableWidget(Button.builder(Component.literal("다음")) { page++; rebuildWidgets() }
            .bounds(left + panelWidth - 60, top + panelHeight - 30, 48, 20).build()).active = page < pages.lastIndex
    }

    override fun isPauseScreen() = false
    // super.render 가 배경 블러를 먼저 그리므로 패널은 배경 단계에서, 글자는 super.render 뒤에 그린다.
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        g.fill(0, 0, width, height, 0x88000000.toInt())
        g.fill(left, top, left + panelWidth, top + panelHeight, 0xF018202B.toInt())
        g.fill(left, top, left + 3, top + panelHeight, 0xFF53CF97.toInt())
    }
    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, font.plainSubstrByWidth(title.string, panelWidth - 28), left + 14, top + 12, 0xFF53CF97.toInt(), false)
        pages.getOrNull(page)?.forEachIndexed { index, line ->
            g.drawString(font, line, left + 14, top + 36 + index * (font.lineHeight + 5), 0xFFE9EEF5.toInt(), false)
        }
        g.drawCenteredString(font, "${page + 1}/${pages.size}", width / 2, top + panelHeight - 45, 0xA9BACD)
    }
}

object StatsClient {
    fun register() {
        WagyumonClientNetwork.receive(StatsPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(StatsScreen(payload))
        }
    }
}
