package com.wagyumon.client.card

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.card.CardFriend
import com.wagyumon.feature.card.CardFriendActionPayload
import com.wagyumon.feature.card.CardFriendListPayload
import com.wagyumon.feature.card.CardRelation
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.UUID

/**
 * 카드첩: 카드를 교환한 친구 목록. 카드를 누르면 그 친구의 지금 카드를 본다 (오프라인이어도).
 * 위쪽에는 받은 교환 신청과 [수락]/[거절].
 */
class CardBinderScreen(private val data: CardFriendListPayload) : Screen(Component.literal("카드첩")) {
    private var page = 0
    private var removing = false
    private var left = 0
    private var top = 0
    private var panelW = 0
    private var panelH = 0
    private var gridTop = 0
    private var cols = 1
    private var rows = 1
    private val perPage get() = cols * rows
    private val pages get() = maxOf(1, (data.friends.size + perPage - 1) / perPage)

    override fun init() {
        panelW = minOf(420, width - 16)
        panelH = minOf(300, height - 16)
        left = (width - panelW) / 2
        top = (height - panelH) / 2
        addRenderableWidget(Button.builder(Component.literal("닫기")) { onClose() }.bounds(left + panelW - 44, top + 5, 38, 16).build())
        addRenderableWidget(Button.builder(Component.literal(if (removing) "삭제 끝내기" else "카드 빼기")) { removing = !removing; rebuildWidgets() }
            .bounds(left + panelW - 120, top + 5, 72, 16).build())

        var y = top + 28
        data.incoming.take(3).forEach { request ->
            addRenderableWidget(Button.builder(Component.literal("수락")) { send(CardFriendActionPayload.ACCEPT, request.uuid) }
                .bounds(left + panelW - 96, y, 42, 16).build())
            addRenderableWidget(Button.builder(Component.literal("거절")) { send(CardFriendActionPayload.DECLINE, request.uuid) }
                .bounds(left + panelW - 50, y, 42, 16).build())
            y += 19
        }
        if (data.incoming.isNotEmpty()) y += 4
        gridTop = y + 4
        cols = maxOf(1, (panelW - 16) / CELL_W)
        rows = maxOf(1, (top + panelH - 26 - gridTop) / CELL_H)
        page = page.coerceIn(0, pages - 1)
        if (pages > 1) {
            addRenderableWidget(Button.builder(Component.literal("◀")) { page = (page - 1 + pages) % pages }.bounds(left + panelW / 2 - 50, top + panelH - 22, 20, 16).build())
            addRenderableWidget(Button.builder(Component.literal("▶")) { page = (page + 1) % pages }.bounds(left + panelW / 2 + 30, top + panelH - 22, 20, 16).build())
        }
    }

    override fun isPauseScreen() = false

    private fun send(action: Int, target: UUID) {
        if (!WagyumonClientNetwork.send(CardFriendActionPayload(action, target))) {
            minecraft?.player?.displayClientMessage(Component.literal("서버가 카드첩을 지원하지 않습니다."), false)
        }
    }

    private fun gridX() = left + (panelW - cols * CELL_W) / 2

    private fun cellAt(mouseX: Double, mouseY: Double): CardFriend? {
        val gx = gridX()
        if (mouseX < gx || mouseY < gridTop) return null
        val c = ((mouseX - gx) / CELL_W).toInt()
        val r = ((mouseY - gridTop) / CELL_H).toInt()
        if (c >= cols || r >= rows) return null
        val inX = (mouseX - gx) - c * CELL_W
        val inY = (mouseY - gridTop) - r * CELL_H
        if (inX >= MINI_W || inY >= MINI_H) return null
        return data.friends.getOrNull(page * perPage + r * cols + c)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val friend = cellAt(mouseX, mouseY) ?: return false
        if (button == 0) send(if (removing) CardFriendActionPayload.REMOVE else CardFriendActionPayload.VIEW, friend.uuid)
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (pages > 1 && scrollY != 0.0) { page = Math.floorMod(page + if (scrollY < 0) 1 else -1, pages); return true }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        g.fill(left, top, left + panelW, top + panelH, 0xEE1E2130.toInt())
        g.fill(left, top, left + panelW, top + 26, 0xFF2F86CF.toInt())
        g.fill(left, top + 26, left + panelW, top + 28, 0xFFE9628E.toInt())
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawString(font, CardArt.bold("카드첩"), left + 10, top + 9, -1, true)
        g.drawString(font, "${data.friends.size} / ${CardRelation.MAX_FRIENDS}", left + 50, top + 9, 0xFFDDEBFF.toInt(), false)

        var y = top + 32
        data.incoming.take(3).forEach { request ->
            g.drawString(font, font.plainSubstrByWidth("${request.name} 님의 카드 교환 신청", panelW - 120), left + 10, y + 4, 0xFFFFE27A.toInt(), false)
            y += 19
        }
        if (data.incoming.size > 3) g.drawString(font, "외 ${data.incoming.size - 3}건", left + 10, y, 0xFFB8B8C4.toInt(), false)

        if (data.friends.isEmpty()) {
            g.drawCenteredString(font, "아직 교환한 카드가 없습니다.", left + panelW / 2, gridTop + 30, 0xFFB8B8C4.toInt())
            g.drawCenteredString(font, "다른 플레이어를 웅크린 채 빈손으로 우클릭하거나", left + panelW / 2, gridTop + 46, 0xFF8E8E9A.toInt())
            g.drawCenteredString(font, "/wm card exchange <플레이어> 로 카드 교환을 신청하세요.", left + panelW / 2, gridTop + 58, 0xFF8E8E9A.toInt())
            return
        }
        val gx = gridX()
        val hovered = cellAt(mouseX.toDouble(), mouseY.toDouble())
        data.friends.drop(page * perPage).take(perPage).forEachIndexed { i, friend ->
            val x = gx + (i % cols) * CELL_W
            val cy = gridTop + (i / cols) * CELL_H
            mini(g, friend, x, cy, friend == hovered)
        }
        if (pages > 1) g.drawCenteredString(font, "${page + 1} / $pages", left + panelW / 2, top + panelH - 18, -1)
        if (removing) g.drawString(font, "빼낼 카드를 누르세요 (상대 카드첩에서도 빠집니다)", left + 10, top + panelH - 16, 0xFFFF8080.toInt(), false)
    }

    /** 작은 카드: 디자인 배경 + 플레이어 스킨 + 저지 넘버 + 이름. */
    private fun mini(g: GuiGraphics, f: CardFriend, x: Int, y: Int, hover: Boolean) {
        val theme = CardArt.theme(f.design)
        g.fill(x + 2, y + 3, x + MINI_W + 2, y + MINI_H + 3, 0x55000000)
        g.enableScissor(x, y, x + MINI_W, y + MINI_H)
        g.pose().pushPose()
        g.pose().translate(x.toFloat(), y.toFloat(), 0f)
        g.pose().scale(MINI_W / CardArt.W.toFloat(), MINI_H / CardArt.H.toFloat(), 1f)
        CardArt.background(g, f.design)
        g.pose().popPose()
        CardArt.player(g, CardArt.skin(f.uuid, f.skin), 0, x + 37f, y + 51f, 22f)
        g.fillGradient(x, y + MINI_H - 16, x + MINI_W, y + MINI_H, theme.bandTop, theme.bandBottom)
        g.fill(x, y + MINI_H - 17, x + MINI_W, y + MINI_H - 16, theme.line)
        g.disableScissor()

        val label = CardArt.jerseyLabel(f.jersey)
        val scale = minOf(1.8f, 21f / font.width(label).coerceAtLeast(1))
        g.pose().pushPose()
        g.pose().translate(x + 3f, y + 49f - 8f * scale, 180f)
        g.pose().scale(scale, scale, 1f)
        g.drawString(font, label, 0, 0, -1, true)
        g.pose().popPose()
        val name = font.plainSubstrByWidth(f.name, MINI_W - 6)
        g.drawString(font, name, x + (MINI_W - font.width(name)) / 2, y + MINI_H - 12, -1, true)
        g.fill(x + MINI_W - 7, y + 3, x + MINI_W - 3, y + 7, if (f.online) 0xFF5BE37D.toInt() else 0xFF6B6B78.toInt())
        if (hover) {
            val color = if (removing) 0xFFFF6060.toInt() else -1
            g.fill(x - 1, y - 1, x + MINI_W + 1, y, color); g.fill(x - 1, y + MINI_H, x + MINI_W + 1, y + MINI_H + 1, color)
            g.fill(x - 1, y, x, y + MINI_H, color); g.fill(x + MINI_W, y, x + MINI_W + 1, y + MINI_H, color)
            if (!removing) g.renderTooltip(font, Component.literal(if (f.online) "접속 중 · 눌러서 카드 보기" else "오프라인 · 눌러서 카드 보기"),
                x + MINI_W / 2, y + MINI_H + 14)
        }
    }

    companion object {
        private const val MINI_W = 56
        private const val MINI_H = 70
        private const val CELL_W = 64
        private const val CELL_H = 80
    }
}
