package com.wagyumon.client.editor

import com.wagyumon.feature.editor.DashboardPayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

class DashboardScreen(private val data: DashboardPayload) : Screen(Component.literal("관리자 대시보드")), WidgetEditor {
    private data class Row(val label: String, val detail: String, val action: String, val command: String)
    private val rows = listOf(
        Row("야생 스폰", data.spawn, "스폰 편집", "spawn edit"),
        Row("영역", data.region, "영역 편집", "region gui"),
        Row("트레이너 NPC", data.npc, "NPC 편집", "trainer edit"),
        Row("경제", data.economy, "상점 편집", "shop edit")
    )
    private val panelWidth get() = minOf(width - 16, 420)
    private val left get() = (width - panelWidth) / 2
    private val stride get() = minOf(46, (height - 72) / rows.size)
    private val top get() = (height - stride * rows.size - 60) / 2

    override fun isPauseScreen() = false

    override fun init() {
        rows.forEachIndexed { index, row ->
            addRenderableWidget(LightTheme.button(left + panelWidth - 78, top + 32 + index * stride + (stride - 22) / 2,
                72, 20, row.action) { minecraft?.connection?.sendCommand("wagyumon ${row.command}") })
        }
        val bottom = top + 36 + stride * rows.size
        addRenderableWidget(LightTheme.button(left + panelWidth - 78, bottom, 78, 20, "새로고침", true) {
            minecraft?.connection?.sendCommand("wagyumon dashboard")
        })
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(left + panelWidth, top) { onClose() })
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        LightTheme.screen(g, width, height)
        g.drawString(font, title, left, top + 2, LightTheme.TEXT, false)
        g.drawString(font, data.server, left, top + 16, LightTheme.TEXT_DIM, false)
        rows.forEachIndexed { index, row ->
            val y = top + 32 + index * stride
            LightTheme.tile(g, left, y, panelWidth, stride - 3, -1,
                if (index % 2 == 0) LightTheme.ACCENT_PALE else 0xFFFFEEE6.toInt())
            g.drawString(font, row.label, left + 9, y + stride / 2 - 12, LightTheme.ACCENT_TEXT, false)
            val detail = font.plainSubstrByWidth(row.detail, panelWidth - 94)
            g.drawString(font, detail, left + 9, y + stride / 2, LightTheme.TEXT, false)
        }
        super.render(g, mouseX, mouseY, partialTick)
        rows.forEachIndexed { index, row ->
            val y = top + 32 + index * stride
            if (mouseX in left until left + panelWidth - 80 && mouseY in y until y + stride - 3 &&
                font.width(row.detail) > panelWidth - 94)
                g.renderTooltip(font, Component.literal(row.detail), mouseX, mouseY)
        }
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {}
}