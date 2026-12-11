package com.wagyumon.client.card

import com.cobblemon.mod.common.client.CobblemonClient
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.card.CardCustomizePayload
import com.wagyumon.feature.card.CardStyle
import com.wagyumon.feature.card.TrainerCardPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.network.chat.Component

/**
 * 카드 꾸미기: 배경 디자인(분류별), 프레임, 아래 띠, 포즈, 서명 위치·색, 저지 넘버, 파트너 포켓몬(지금 파티에서 골라 함께 찍기)과
 * 그 위치·크기(버튼 또는 미리보기에서 드래그·휠).
 * 왼쪽에 앞면 미리보기, 저장하면 서버가 새 카드를 보내 카드 화면으로 돌아간다.
 */
class CardCustomizeScreen(private val parent: Screen, private val data: TrainerCardPayload) : Screen(Component.literal("카드 꾸미기")) {
    private var design = data.design
    private var pose = data.pose
    private var frame = data.frame
    private var signPos = data.signPos
    private var signColor = data.signColor
    /** 드래그로 옮긴 자리 (CardStyle.AUTO = 프리셋·기본) */
    private var signX = data.signX
    private var signY = data.signY
    private var partnerX = data.partnerX
    private var partnerY = data.partnerY
    private var partnerScale = data.partnerScale
    private var band = data.band
    /** 지금 끌고 있는 것 */
    private var dragging = Drag.NONE
    private var grabX = 0f
    private var grabY = 0f
    /** 서명 미리보기 (저장된 서명이 있으면 위치·색을 바꿔 보며 확인한다) */
    private var signature: SignatureTexture? = null
    private var jerseyText = if (data.jersey >= 0) data.jersey.toString() else ""
    /** [CardCustomizePayload.PARTNER_KEEP] = 저장된 사진 그대로 */
    private var partnerSlot = CardCustomizePayload.PARTNER_KEEP
    private val savedPartner = CardPartner.of(data.partnerSpecies, data.partnerAspects)
    private val slotPartners = HashMap<Int, CardPartner>()
    private var sent = false
    private var previewScale = 1f
    private var previewX = 0
    private var previewY = 0
    /** 오른쪽 설정 칸 맨 위 (화면이 낮으면 미리보기보다 위로 올린다) */
    private var panelY = 0

    private val skin: PlayerSkin get() = CardArt.skin(data.owner, data.skin)

    private fun party() = runCatching { CobblemonClient.storage.party.slots.take(6) }.getOrDefault(emptyList())

    private fun partner(): CardPartner? = when (partnerSlot) {
        CardCustomizePayload.PARTNER_KEEP -> savedPartner
        CardCustomizePayload.PARTNER_NONE -> null
        else -> slotPartners.getOrPut(partnerSlot) {
            val pokemon = party().getOrNull(partnerSlot) ?: return null
            CardPartner(pokemon.asRenderablePokemon())
        }
    }

    private fun partnerChoices(): List<Pair<Int, String>> {
        val choices = mutableListOf<Pair<Int, String>>()
        if (savedPartner != null) choices += CardCustomizePayload.PARTNER_KEEP to "지금 사진 유지"
        choices += CardCustomizePayload.PARTNER_NONE to "혼자 찍기"
        party().forEachIndexed { i, pokemon -> if (pokemon != null) choices += i to pokemon.getDisplayName().string }
        return choices
    }

    /** 다른 분류의 첫 디자인으로 건너뛴다. */
    private fun shiftGroup(dir: Int) {
        val groups = CardStyle.DESIGN_GROUPS
        val current = groups.indexOf(CardStyle.DESIGN_LIST.getOrElse(design) { CardStyle.DESIGN_LIST[0] }.first)
        val next = groups[Math.floorMod(current + dir, groups.size)]
        design = CardStyle.DESIGN_LIST.indexOfFirst { it.first == next }
    }

    override fun init() {
        if (signature == null && data.signature.isNotEmpty()) signature = SignatureTexture.create().also { it.update(data.signature) }
        previewScale = ((height - 40) / CardArt.H.toFloat()).coerceIn(0.5f, 1.1f)
        val previewW = (CardArt.W * previewScale).toInt()
        val total = previewW + 16 + PANEL_W
        previewX = (width - total) / 2
        previewY = (height - (CardArt.H * previewScale).toInt()) / 2
        panelY = previewY.coerceAtMost((height - 2 - PANEL_H).coerceAtLeast(2))
        val x = previewX + previewW + 16 + LABEL_W
        val controlW = PANEL_W - LABEL_W
        var y = panelY + SECTION_TOP

        fun arrows(label: String, change: (Int) -> Unit) {
            addRenderableWidget(Button.builder(Component.literal("◀")) { change(-1); rebuildWidgets() }.bounds(x, y, 18, 18).build())
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, controlW - 44))) { change(1); rebuildWidgets() }
                .bounds(x + 20, y, controlW - 40, 18).build())
            addRenderableWidget(Button.builder(Component.literal("▶")) { change(1); rebuildWidgets() }.bounds(x + controlW - 18, y, 18, 18).build())
            y += ROW
        }
        val (group, name) = CardStyle.DESIGN_LIST.getOrElse(design) { CardStyle.DESIGN_LIST[0] }
        arrows(group) { shiftGroup(it) }
        arrows(name) { design = Math.floorMod(design + it, CardStyle.DESIGN_LIST.size) }
        arrows(CardStyle.FRAMES[frame]) { frame = Math.floorMod(frame + it, CardStyle.FRAMES.size) }
        arrows(if (band) "보이기" else "숨기기") { band = !band }
        arrows(CardArt.poseName(pose)) { pose = Math.floorMod(pose + it, CardStyle.POSES.size) }
        val signLabel = if (signX != CardStyle.AUTO) "직접 지정" else CardStyle.SIGN_POSITIONS[signPos]
        arrows(signLabel) {
            // 직접 옮긴 상태에서 화살표를 누르면 지금 프리셋부터 다시 고른다.
            if (signX != CardStyle.AUTO) { signX = CardStyle.AUTO; signY = CardStyle.AUTO }
            else signPos = Math.floorMod(signPos + it, CardStyle.SIGN_POSITIONS.size)
        }
        arrows(CardStyle.SIGN_COLORS[signColor].first) { signColor = Math.floorMod(signColor + it, CardStyle.SIGN_COLORS.size) }
        val choices = partnerChoices()
        val chosen = choices.indexOfFirst { it.first == partnerSlot }.coerceAtLeast(0)
        arrows(choices.getOrNull(chosen)?.second ?: "-") { partnerSlot = choices[Math.floorMod(chosen + it, choices.size)].first }

        // 포켓몬 조정: 크기 -/+, 위치 ←→↑↓, 기본으로. (미리보기에서 드래그·휠로도 할 수 있다)
        val hasPartner = partner() != null
        var bx = x
        fun adjust(label: String, tip: String, action: () -> Unit) {
            val b = Button.builder(Component.literal(label)) { action() }.bounds(bx, y, 20, 18)
                .tooltip(Tooltip.create(Component.literal(tip))).build()
            b.active = hasPartner
            addRenderableWidget(b)
            bx += 22
        }
        adjust("-", "포켓몬 작게") { resize(-10) }
        adjust("+", "포켓몬 크게") { resize(10) }
        adjust("◀", "포켓몬 왼쪽으로") { move(-MOVE_STEP, 0) }
        adjust("▶", "포켓몬 오른쪽으로") { move(MOVE_STEP, 0) }
        adjust("▲", "포켓몬 위로") { move(0, -MOVE_STEP) }
        adjust("▼", "포켓몬 아래로") { move(0, MOVE_STEP) }
        adjust("↺", "포켓몬 위치·크기 기본으로") { partnerX = CardStyle.AUTO; partnerY = CardStyle.AUTO; partnerScale = 100 }
        y += ROW

        val box = EditBox(font, x, y, 50, 18, Component.literal("저지 넘버"))
        box.setMaxLength(3)
        box.setFilter { it.all(Char::isDigit) }
        box.value = jerseyText
        box.setResponder { jerseyText = it }
        addRenderableWidget(box)
        y += ROW + 4

        val half = (PANEL_W - 4) / 2
        val left = previewX + previewW + 16
        addRenderableWidget(Button.builder(Component.literal("저장")) { save() }.bounds(left, y, half, 18).build())
        addRenderableWidget(Button.builder(Component.literal("취소")) { onClose() }.bounds(left + half + 4, y, half, 18).build())
    }

    private fun resize(delta: Int) {
        partnerScale = (partnerScale + delta).coerceIn(CardStyle.PARTNER_SCALE_RANGE)
    }

    private fun move(dx: Int, dy: Int) {
        if (partnerX == CardStyle.AUTO) { partnerX = CardArt.DEFAULT_PARTNER_X.toInt(); partnerY = CardArt.DEFAULT_PARTNER_Y.toInt() }
        partnerX = (partnerX + dx).coerceIn(CardStyle.PARTNER_X_RANGE)
        partnerY = (partnerY + dy).coerceIn(CardStyle.PARTNER_Y_RANGE)
    }

    override fun onClose() { minecraft?.setScreen(parent) }

    override fun removed() {
        signature?.release()
        signature = null
    }

    override fun isPauseScreen() = false

    private fun jersey() = jerseyText.toIntOrNull()?.coerceIn(0, CardStyle.MAX_JERSEY) ?: CardStyle.NO_JERSEY

    private fun save() {
        if (sent) return
        if (WagyumonClientNetwork.send(CardCustomizePayload(jersey(), design, pose, partnerSlot, frame, signPos, signColor,
                signX, signY, partnerX, partnerY, partnerScale, band))) sent = true
        else minecraft?.player?.displayClientMessage(Component.literal("서버가 트레이너 카드 꾸미기를 지원하지 않습니다."), false)
    }

    private fun front() = CardFront(data.name, jersey(), design, pose, skin, partner(), signature, signature == null, data.role,
        frame, signPos, signColor, signX, signY, partnerX, partnerY, partnerScale, band)

    /** 화면 좌표 → 카드 좌표 */
    private fun cardX(mouseX: Double) = ((mouseX - previewX) / previewScale).toFloat()
    private fun cardY(mouseY: Double) = ((mouseY - previewY) / previewScale).toFloat()
    private fun inPreview(mouseX: Double, mouseY: Double) =
        cardX(mouseX) in 0f..CardArt.W.toFloat() && cardY(mouseY) in 0f..CardArt.H.toFloat()

    private fun overSign(cx: Float, cy: Float, f: CardFront): Boolean {
        val (sx, sy) = CardArt.signSpot(f)
        return cx >= sx && cx < sx + CardArt.SIGN_W && cy >= sy && cy < sy + CardArt.SIGN_H
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (!inPreview(mouseX, mouseY)) return false
        val f = front()
        val cx = cardX(mouseX); val cy = cardY(mouseY)
        val onSign = overSign(cx, cy, f) && (signature != null)
        if (button == 1) {
            // 우클릭: 기본 자리로 되돌리기
            if (onSign) { signX = CardStyle.AUTO; signY = CardStyle.AUTO }
            else { partnerX = CardStyle.AUTO; partnerY = CardStyle.AUTO; partnerScale = 100 }
            rebuildWidgets()
            return true
        }
        if (button != 0) return false
        if (onSign) {
            val (sx, sy) = CardArt.signSpot(f)
            dragging = Drag.SIGN; grabX = cx - sx; grabY = cy - sy
            return true
        }
        if (f.partner != null) {
            val (px, py) = CardArt.partnerFeet(f)
            dragging = Drag.PARTNER; grabX = cx - px; grabY = cy - py
            return true
        }
        return false
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        val cx = cardX(mouseX); val cy = cardY(mouseY)
        when (dragging) {
            Drag.SIGN -> {
                val wasAuto = signX == CardStyle.AUTO
                signX = (cx - grabX).toInt().coerceIn(CardStyle.SIGN_X_RANGE)
                signY = (cy - grabY).toInt().coerceIn(CardStyle.SIGN_Y_RANGE)
                if (wasAuto) rebuildWidgets() // "직접 지정" 표시
                return true
            }
            Drag.PARTNER -> {
                partnerX = (cx - grabX).toInt().coerceIn(CardStyle.PARTNER_X_RANGE)
                partnerY = (cy - grabY).toInt().coerceIn(CardStyle.PARTNER_Y_RANGE)
                return true
            }
            Drag.NONE -> return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
        }
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (dragging != Drag.NONE && button == 0) { dragging = Drag.NONE; return true }
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        // 카드 위에서 휠: 파트너 크기 조절
        if (inPreview(mouseX, mouseY) && partner() != null && scrollY != 0.0) {
            partnerScale = (partnerScale + if (scrollY > 0) 5 else -5).coerceIn(CardStyle.PARTNER_SCALE_RANGE)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    private enum class Drag { NONE, SIGN, PARTNER }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val w = (CardArt.W * previewScale).toInt()
        val h = (CardArt.H * previewScale).toInt()
        g.fill(previewX + 3, previewY + 4, previewX + w + 3, previewY + h + 4, 0x55000000)
        g.enableScissor(previewX, previewY, previewX + w, previewY + h)
        g.pose().pushPose()
        g.pose().translate(previewX.toFloat(), previewY.toFloat(), 0f)
        g.pose().scale(previewScale, previewScale, 1f)
        val f = front()
        CardArt.front(g, font, f, (minecraft?.player?.tickCount ?: 0) + partialTick)
        // 서명 위에 마우스를 올리거나 끌고 있으면 테두리로 잡을 수 있는 영역을 보여준다.
        val hoverSign = signature != null && (dragging == Drag.SIGN ||
            (dragging == Drag.NONE && overSign(cardX(mouseX.toDouble()), cardY(mouseY.toDouble()), f)))
        if (hoverSign) {
            val (sx, sy) = CardArt.signSpot(f)
            g.pose().pushPose()
            g.pose().translate(0f, 0f, 400f)
            g.renderOutline(sx - 1, sy - 1, CardArt.SIGN_W + 2, CardArt.SIGN_H + 2, 0xCCFFFFFF.toInt())
            g.pose().popPose()
        }
        g.pose().popPose()
        g.disableScissor()
        run {
            val hint = if (f.partner != null) "드래그: 서명·포켓몬 이동 · 휠: 포켓몬 크기 ${partnerScale}% · 우클릭: 되돌리기"
                else "서명을 드래그해 옮기기 · 우클릭: 되돌리기"
            g.drawCenteredString(font, font.plainSubstrByWidth(hint, width - 8), previewX + w / 2, previewY + h + 6, 0xFFDDDDDD.toInt())
        }

        val x = previewX + w + 16
        g.drawString(font, "트레이너 카드 꾸미기", x, panelY + 4, -1, true)
        LABELS.forEachIndexed { i, label ->
            g.drawString(font, label, x, panelY + SECTION_TOP + i * ROW + 5, 0xFFB8B8C4.toInt(), false)
        }
        // 서명 색 견본
        val ink = CardStyle.SIGN_COLORS[signColor].second
        val sy = panelY + SECTION_TOP + LABELS.indexOf("서명 색") * ROW + 5
        g.fill(x + LABEL_W - 12, sy - 1, x + LABEL_W - 4, sy + 7, -1)
        g.fill(x + LABEL_W - 11, sy, x + LABEL_W - 5, sy + 6, ink or 0xFF000000.toInt())
        g.drawString(font, "0~999, 빈칸: 없음", x + LABEL_W + 56, panelY + SECTION_TOP + LABELS.indexOf("저지 넘버") * ROW + 5, 0xFF8A8A96.toInt(), false)
    }

    companion object {
        private const val SECTION_TOP = 18
        private const val ROW = 20
        private val LABELS = listOf("분류", "배경", "프레임", "아래 띠", "포즈", "서명 위치", "서명 색", "파트너", "포켓몬 조정", "저지 넘버")
        /** 라벨 줄 + 저장/취소 버튼 */
        private val PANEL_H = SECTION_TOP + LABELS.size * ROW + 4 + 18
        private const val MOVE_STEP = 5
        private const val PANEL_W = 210
        private const val LABEL_W = 56
    }
}
