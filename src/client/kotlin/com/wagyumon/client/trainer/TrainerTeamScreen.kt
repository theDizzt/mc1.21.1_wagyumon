package com.wagyumon.client.trainer

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.TalkView
import com.wagyumon.feature.trainer.TrainerChallengePayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.UUID

internal class TrainerTeamScreen(private val view: TalkView, private val token: UUID) :
    Screen(Component.literal("참가 포켓몬 선택")) {
    private val selected = mutableListOf<UUID>()
    private val top get() = (height - (view.candidates.size * 21 + 62)) / 2

    override fun init() {
        val x = width / 2 - 110
        var y = top + 32
        view.candidates.forEach { (id, name) ->
            val order = selected.indexOf(id)
            val prefix = if (order >= 0) "${order + 1}. " else ""
            addRenderableWidget(Button.builder(Component.literal(prefix + name)) {
                if (!selected.remove(id)) selected.add(id)
                rebuildWidgets()
            }.bounds(x, y, 220, 20).build()).active = order >= 0 || selected.size < view.selectionCount
            y += 21
        }
        addRenderableWidget(Button.builder(Component.literal("취소")) { onClose() }
            .bounds(x, y + 4, 107, 20).build())
        addRenderableWidget(Button.builder(Component.literal("배틀 시작")) { finish(true) }
            .bounds(x + 113, y + 4, 107, 20).build()).active = selected.size == view.selectionCount
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawCenteredString(font, "참가 포켓몬 선택 (${selected.size}/${view.selectionCount})", width / 2, top, 0xFFFFFF)
        g.drawCenteredString(font, "누른 순서대로 출전합니다. 다시 누르면 선택을 해제합니다.", width / 2, top + 14, 0xCCCCCC)
    }

    private fun finish(accept: Boolean) {
        WagyumonClientNetwork.send(TrainerChallengePayload(token, accept, if (accept) selected.toList() else emptyList()))
        minecraft?.setScreen(null)
    }

    override fun onClose() = finish(false)
    override fun isPauseScreen() = false
}
