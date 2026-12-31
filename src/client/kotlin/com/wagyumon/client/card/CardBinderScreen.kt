package com.wagyumon.client.card

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.card.CardFriend
import com.wagyumon.feature.card.CardFriendActionPayload
import com.wagyumon.feature.card.CardFriendListPayload
import com.wagyumon.feature.card.CardRelation
import net.minecraft.client.gui.GuiGraphics
import com.wagyumon.client.pokedex.DexButton
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.ConfirmScreen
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
    private var requests = false
    private var query = ""
    private var sort = 0
    private var matches = data.friends
    private val perPage get() = cols * rows
    private val pages get() = maxOf(1, ((if (requests) data.incoming.size else matches.size) + perPage - 1) / perPage)

    private fun filterCards() {
        val term = query.trim()
        val found = data.friends.filter {
            it.name.contains(term, ignoreCase = true) || (it.jersey >= 0 && it.jersey.toString().contains(term))
        }
        matches = when (sort) {
            1 -> found.sortedBy { it.name.lowercase() }
            2 -> found.sortedBy { if (it.jersey < 0) Int.MAX_VALUE else it.jersey }
            else -> found.sortedByDescending { it.online }
        }
    }

    private fun turn(dir: Int) {
        page = Math.floorMod(page + dir, pages)
        if (requests) rebuildWidgets()
    }

    override fun init() {
        panelW = minOf(474, width - 12)
        panelH = minOf(388, height - 12)
        left = (width - panelW) / 2
        top = (height - panelH) / 2
        val right = left + panelW
        filterCards()
        cols = if (requests) 1 else maxOf(1, (panelW - 12) / CELL_W)
        val cellH = if (requests) 24 else CELL_H
        rows = maxOf(1, (panelH - 76) / cellH)
        gridTop = top + 52 + (panelH - 76 - rows * cellH) / 2
        page = page.coerceIn(0, pages - 1)
        fun button(x: Int, y: Int, w: Int, title: String, selected: Boolean = false, red: Boolean = false, action: () -> Unit) {
            val color = if (red) 0xFFC34057.toInt() else 0xFF2969BE.toInt()
            addRenderableWidget(DexButton(x, y, w, 18, title, { color }, selected) { action() })
        }
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(right - 6, top + 4) { onClose() })
        button(left + 6, top + 28, 47, "카드", !requests) { requests = false; page = 0; rebuildWidgets() }
        button(left + 56, top + 28, 65, "신청 ${data.incoming.size}", requests) {
            requests = true
            removing = false
            page = 0
            rebuildWidgets()
        }
        if (requests) {
            data.incoming.drop(page * rows).take(rows).forEachIndexed { i, request ->
                val y = gridTop + i * 24
                button(right - 98, y, 42, "수락", true) { send(CardFriendActionPayload.ACCEPT, request.uuid) }
                button(right - 52, y, 42, "거절", red = true) { send(CardFriendActionPayload.DECLINE, request.uuid) }
            }
        } else {
            button(right - 112, top + 4, 64, if (removing) "완료" else "카드 빼기", removing, true) {
                removing = !removing
                rebuildWidgets()
            }
            val box = EditBox(font, left + 126, top + 28, panelW - 198, 18, Component.literal("카드 검색"))
            box.setHint(Component.literal("이름·등번호 검색"))
            box.value = query
            box.setResponder { query = it; page = 0; filterCards() }
            addRenderableWidget(box)
            button(right - 67, top + 28, 61, listOf("접속순", "이름순", "등번호순")[sort]) {
                sort = (sort + 1) % 3
                page = 0
                rebuildWidgets()
            }
        }
        val mid = left + panelW / 2
        button(mid - 55, top + panelH - 21, 21, "◀") { turn(-1) }
        button(mid + 34, top + panelH - 21, 21, "▶") { turn(1) }
    }

    override fun isPauseScreen() = false

    private fun send(action: Int, target: UUID) {
        if (!WagyumonClientNetwork.send(CardFriendActionPayload(action, target))) {
            minecraft?.player?.displayClientMessage(Component.literal("서버가 카드첩을 지원하지 않습니다."), false)
        }
    }

    private fun gridX() = left + (panelW - cols * CELL_W) / 2 + 4

    private fun cellAt(mouseX: Double, mouseY: Double): CardFriend? {
        if (requests) return null
        val gx = gridX()
        if (mouseX < gx || mouseY < gridTop) return null
        val c = ((mouseX - gx) / CELL_W).toInt()
        val r = ((mouseY - gridTop) / CELL_H).toInt()
        if (c >= cols || r >= rows) return null
        val inX = (mouseX - gx) - c * CELL_W
        val inY = (mouseY - gridTop) - r * CELL_H
        if (inX >= MINI_W || inY >= MINI_H) return null
        return matches.getOrNull(page * perPage + r * cols + c)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val friend = cellAt(mouseX, mouseY) ?: return false
        if (button != 0) return false
        if (removing) {
            minecraft?.setScreen(ConfirmScreen({ accepted ->
                minecraft?.setScreen(this)
                if (accepted) send(CardFriendActionPayload.REMOVE, friend.uuid)
            }, Component.literal("${friend.name} 님의 카드를 뺄까요?"), Component.literal("상대방의 카드첩에서도 내 카드가 사라집니다.")))
        } else send(CardFriendActionPayload.VIEW, friend.uuid)
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (pages > 1 && scrollY != 0.0) { turn(if (scrollY < 0) 1 else -1); return true }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        val right = left + panelW
        val bottom = top + panelH
        g.fill(left, top, right, bottom, 0xFFF1F6FF.toInt())
        g.fillGradient(left, top, right, top + 25, 0xFF233B65.toInt(), 0xFF182E51.toInt())
        g.fill(left, top + 49, right, bottom - 24, 0xFFDAE7F8.toInt())
        g.drawString(font, CardArt.bold("카드첩"), left + 9, top + 9, -1, false)
        g.drawString(font, "${data.friends.size} / ${CardRelation.MAX_FRIENDS}", left + 50, top + 9, 0xFFBEDFFF.toInt(), false)
        val ink = 0xFF23436A.toInt()
        val count = "${page + 1} / $pages"
        g.drawString(font, count, left + (panelW - font.width(count)) / 2, bottom - 16, ink, false)
        if (requests) {
            data.incoming.drop(page * rows).take(rows).forEachIndexed { i, request ->
                val y = gridTop + i * 24
                g.fill(left + 6, y - 1, right - 6, y + 19, -1)
                g.drawString(font, font.plainSubstrByWidth(request.name + " 님의 교환 신청", panelW - 120), left + 12, y + 5, ink, false)
            }
        } else {
            val status = if (removing) "삭제할 카드 선택" else "검색 결과 ${matches.size}장"
            g.drawString(font, status, left + 9, bottom - 16, if (removing) 0xFFB52E49.toInt() else ink, false)
        }
        val empty = when {
            requests && data.incoming.isEmpty() -> "받은 교환 신청이 없습니다"
            requests -> null
            data.friends.isEmpty() -> "빈손으로 웅크리고 상대를 우클릭해 카드를 교환하세요"
            matches.isEmpty() -> "이름이나 등번호를 다시 확인하세요"
            else -> null
        }
        if (empty != null) g.drawString(font, empty, left + (panelW - font.width(empty)) / 2, top + panelH / 2, ink, false)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        if (requests) return
        val hovered = cellAt(mouseX.toDouble(), mouseY.toDouble())
        matches.drop(page * perPage).take(perPage).forEachIndexed { i, friend ->
            mini(g, friend, gridX() + i % cols * CELL_W, gridTop + i / cols * CELL_H, friend == hovered)
        }
        if (hovered != null) {
            val state = if (removing) "카드 빼기" else if (hovered.online) "접속 중" else "오프라인"
            g.renderTooltip(font, Component.literal("${hovered.name} · $state"), mouseX, mouseY)
        }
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
        CardArt.drawJersey(g, font, label, theme, scale)
        g.pose().popPose()
        val name = font.plainSubstrByWidth(f.name, MINI_W - 6)
        g.drawString(font, name, x + (MINI_W - font.width(name)) / 2, y + MINI_H - 12, -1, true)
        g.fill(x + MINI_W - 7, y + 3, x + MINI_W - 3, y + 7, if (f.online) 0xFF5BE37D.toInt() else 0xFF6B6B78.toInt())
        if (hover) {
            val color = if (removing) 0xFFFF6060.toInt() else 0xFF276BDC.toInt()
            g.fill(x - 1, y - 1, x + MINI_W + 1, y, color); g.fill(x - 1, y + MINI_H, x + MINI_W + 1, y + MINI_H + 1, color)
            g.fill(x - 1, y, x, y + MINI_H, color); g.fill(x + MINI_W, y, x + MINI_W + 1, y + MINI_H, color)
        }
    }

    companion object {
        private const val MINI_W = 56
        private const val MINI_H = 70
        private const val CELL_W = 64
        private const val CELL_H = 76
    }
}
