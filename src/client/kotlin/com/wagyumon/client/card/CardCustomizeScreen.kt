package com.wagyumon.client.card

import com.cobblemon.mod.common.client.CobblemonClient
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.card.CardCustomizePayload
import com.wagyumon.feature.card.CardStyle
import com.wagyumon.feature.card.TrainerCardPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import com.wagyumon.client.pokedex.DexButton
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
    private var design = data.design.coerceIn(CardStyle.DESIGN_LIST.indices)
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

    private var swatches = emptyList<Int>()
    private var tab = 0
    private var x0 = 0
    private var controlW = 0
    private var step = 0
    private val labels = mutableListOf<Pair<Int, String>>()

    override fun init() {
        if (signature == null && data.signature.isNotEmpty()) signature = SignatureTexture.create().also { it.update(data.signature) }
        labels.clear()
        val w = minOf(width - 12, 480)
        val h = minOf(height - 12, 302)
        panelY = (height - h) / 2
        controlW = w * 55 / 100
        x0 = (width + w) / 2 - controlW - 9
        previewScale = minOf((w - controlW - 28) / 160f, (h - 58) / 200f)
        previewX = (width - w) / 2 + (w - controlW - 10 - (160 * previewScale).toInt()) / 2
        previewY = panelY + (h - (200 * previewScale).toInt()) / 2
        step = (h - 78) / 6
        var y = panelY + 52
        fun button(x: Int, by: Int, bw: Int, text: String, selected: Boolean = false, action: () -> Unit) =
            addRenderableWidget(DexButton(x, by, bw, 18, text, { 0xFF2969BE.toInt() }, selected) { action() })
        val third = (controlW + 3) / 3
        listOf("배경", "인물", "서명").forEachIndexed { i, title ->
            button(x0 + third * i, panelY + 25, third - 3, title, i == tab) { tab = i; rebuildWidgets() }
        }
        fun arrows(title: String, value: String, change: (Int) -> Unit) {
            labels += y to title
            fun cycle(dir: Int) { change(dir); rebuildWidgets() }
            button(x0 + 40, y, 18, "◀") { cycle(-1) }
            button(x0 + 60, y, controlW - 80, value) { cycle(1) }
            button(x0 + controlW - 18, y, 18, "▶") { cycle(1) }
            y += step
        }
        when (tab) {
            0 -> {
                val (group, name) = CardStyle.DESIGN_LIST[design]
                arrows("분류", group) { shiftGroup(it) }
                arrows("배경", name) { design = Math.floorMod(design + it, CardStyle.DESIGN_LIST.size) }
                val ids = CardStyle.DESIGN_LIST.indices.filter { CardStyle.DESIGN_LIST[it].first == group }
                swatches = ids.chunked(6)[ids.indexOf(design) / 6]
                val cell = controlW / swatches.size
                swatches.forEachIndexed { i, id ->
                    val label = CardStyle.DESIGN_LIST[id].second
                    val b = button(x0 + cell * i, y, cell - 2, "", design == id) { design = id; rebuildWidgets() }
                    b.tooltip = Tooltip.create(Component.literal(label))
                }
                y += step
                arrows("프레임", CardStyle.FRAMES[frame]) { frame = Math.floorMod(frame + it, CardStyle.FRAMES.size) }
                button(x0, y, controlW, if (band) "이름 띠 표시 중" else "이름 띠 숨김", band) { band = !band; rebuildWidgets() }
            }
            1 -> {
                arrows("포즈", CardArt.poseName(pose)) { pose = Math.floorMod(pose + it, CardStyle.POSES.size) }
                val choices = partnerChoices()
                val chosen = choices.indexOfFirst { it.first == partnerSlot }.coerceAtLeast(0)
                arrows("파트너", choices[chosen].second) { partnerSlot = choices[Math.floorMod(chosen + it, choices.size)].first }
                val cell = controlW / 7
                var bx = x0
                val hasPartner = partner() != null
                fun adjust(label: String, tip: String, action: () -> Unit) {
                    val b = button(bx, y, cell - 1, label, action = action)
                    b.tooltip = Tooltip.create(Component.literal(tip))
                    b.active = hasPartner
                    bx += cell
                }
                adjust("-", "포켓몬 작게") { resize(-10) }
                adjust("+", "포켓몬 크게") { resize(10) }
                adjust("◀", "포켓몬 왼쪽으로") { move(-MOVE_STEP, 0) }
                adjust("▶", "포켓몬 오른쪽으로") { move(MOVE_STEP, 0) }
                adjust("▲", "포켓몬 위로") { move(0, -MOVE_STEP) }
                adjust("▼", "포켓몬 아래로") { move(0, MOVE_STEP) }
                adjust("↺", "포켓몬 위치·크기 기본으로") { partnerX = CardStyle.AUTO; partnerY = CardStyle.AUTO; partnerScale = 100 }
                y += step * 2
                labels += y to "등번호"
                val box = EditBox(font, x0 + 42, y, controlW - 42, 18, Component.literal("등번호"))
                box.setMaxLength(3)
                box.setFilter { it.all(Char::isDigit) }
                box.value = jerseyText
                box.setHint(Component.literal("0~999"))
                box.setResponder { jerseyText = it }
                addRenderableWidget(box)
            }
            2 -> {
                arrows("위치", if (signX != CardStyle.AUTO) "직접 지정" else CardStyle.SIGN_POSITIONS[signPos]) {
                    if (signX != CardStyle.AUTO) { signX = CardStyle.AUTO; signY = CardStyle.AUTO }
                    else signPos = Math.floorMod(signPos + it, CardStyle.SIGN_POSITIONS.size)
                }
                labels += y to ("서명 잉크   ·   " + CardStyle.SIGN_COLORS[signColor].first)
                val cell = controlW / 4
                CardStyle.SIGN_COLORS.forEachIndexed { i, ink ->
                    val b = button(x0 + i % 4 * cell, y + (1 + i / 4) * step, cell - 2, "", i == signColor) {
                        signColor = i
                        rebuildWidgets()
                    }
                    b.tooltip = Tooltip.create(Component.literal(ink.first))
                }
                labels += (y + step * 4) to if (signature == null) "등록된 서명이 없습니다" else "카드 위에서 서명을 끌어 이동"
            }
        }
        val half = controlW / 2
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(x0 + controlW, panelY + 4) { onClose() })
        button(x0 + half + 2, panelY + h - 24, half - 2, "저장", true) { save() }
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        val left = width - x0 - controlW - 9
        g.fill(left, panelY, width - left, height - panelY, 0xFFF4F8FF.toInt())
        g.fillGradient(left, panelY, x0 - 9, height - panelY, 0xFF233B65.toInt(), 0xFF112038.toInt())
        g.drawString(font, CardArt.bold("트레이너 카드 꾸미기"), x0, panelY + 8, 0xFF19365A.toInt(), false)
        for ((y, title) in labels) g.drawString(font, title, x0, y + 5, 0xFF435D80.toInt(), false)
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
        val hint = if (tab == 1 && f.partner != null) "휠로 크기 조절  $partnerScale%" else "드래그 이동 · 우클릭 초기화"
        g.drawCenteredString(font, font.plainSubstrByWidth(hint, x0 - previewX - 6), previewX + w / 2, height - panelY - 17, -1)
        val y = panelY + 52 + 2 * step
        if (tab == 0) {
            val cell = controlW / swatches.size
            swatches.forEachIndexed { i, id ->
                val x = x0 + cell * i + 3
                val w0 = cell - 8
                g.enableScissor(x, y + 3, x + w0, y + 15)
                g.pose().pushPose()
                g.pose().translate(x.toFloat(), y + 3f, 0f)
                g.pose().scale(w0 / CardArt.W.toFloat(), 12f / CardArt.H, 1f)
                CardArt.background(g, id)
                g.pose().popPose()
                g.disableScissor()
            }
        } else if (tab == 2) {
            val cell = controlW / 4
            CardStyle.SIGN_COLORS.forEachIndexed { i, ink ->
                val x = x0 + i % 4 * cell + 4
                val sy = y + i / 4 * step + 4
                g.fill(x, sy, x + cell - 10, sy + 10, ink.second or 0xFF000000.toInt())
            }
        }
    }

    companion object {
        private const val MOVE_STEP = 5
    }
}
