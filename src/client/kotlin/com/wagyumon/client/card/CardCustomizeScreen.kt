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
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.network.chat.Component

/**
 * 카드 꾸미기: 저지 넘버, 디자인, 포즈, 파트너 포켓몬(지금 파티에서 골라 함께 찍기).
 * 왼쪽에 앞면 미리보기, 저장하면 서버가 새 카드를 보내 카드 화면으로 돌아간다.
 */
class CardCustomizeScreen(private val parent: Screen, private val data: TrainerCardPayload) : Screen(Component.literal("카드 꾸미기")) {
    private var design = data.design
    private var pose = data.pose
    private var jerseyText = if (data.jersey >= 0) data.jersey.toString() else ""
    /** [CardCustomizePayload.PARTNER_KEEP] = 저장된 사진 그대로 */
    private var partnerSlot = CardCustomizePayload.PARTNER_KEEP
    private val savedPartner = CardPartner.of(data.partnerSpecies, data.partnerAspects)
    private val slotPartners = HashMap<Int, CardPartner>()
    private var sent = false
    private var previewScale = 1f
    private var previewX = 0
    private var previewY = 0

    private val skin: PlayerSkin by lazy {
        Minecraft.getInstance().connection?.getPlayerInfo(data.owner)?.skin ?: DefaultPlayerSkin.get(data.owner)
    }

    private fun party() = runCatching { CobblemonClient.storage.party.slots.take(6) }.getOrDefault(emptyList())

    private fun partner(): CardPartner? = when (partnerSlot) {
        CardCustomizePayload.PARTNER_KEEP -> savedPartner
        CardCustomizePayload.PARTNER_NONE -> null
        else -> slotPartners.getOrPut(partnerSlot) {
            val pokemon = party().getOrNull(partnerSlot) ?: return null
            CardPartner(pokemon.asRenderablePokemon())
        }
    }

    override fun init() {
        previewScale = ((height - 40) / CardArt.H.toFloat()).coerceIn(0.5f, 1.1f)
        val previewW = (CardArt.W * previewScale).toInt()
        val panelW = 170
        val total = previewW + 16 + panelW
        previewX = (width - total) / 2
        previewY = (height - (CardArt.H * previewScale).toInt()) / 2
        val x = previewX + previewW + 16
        var y = previewY + SECTION_TOP + 11 // 각 칸: 제목 11px 아래에 조작 버튼

        fun arrows(label: () -> String, change: (Int) -> Unit) {
            addRenderableWidget(Button.builder(Component.literal("◀")) { change(-1); rebuildWidgets() }.bounds(x, y, 20, 18).build())
            addRenderableWidget(Button.builder(Component.literal(label())) { change(1); rebuildWidgets() }.bounds(x + 22, y, panelW - 44, 18).build())
            addRenderableWidget(Button.builder(Component.literal("▶")) { change(1); rebuildWidgets() }.bounds(x + panelW - 20, y, 20, 18).build())
            y += 32
        }
        arrows({ "디자인: ${CardArt.designName(design)}" }) { design = Math.floorMod(design + it, CardStyle.DESIGNS.size) }
        arrows({ "포즈: ${CardArt.poseName(pose)}" }) { pose = Math.floorMod(pose + it, CardStyle.POSES.size) }

        val box = EditBox(font, x, y, 60, 18, Component.literal("저지 넘버"))
        box.setMaxLength(3)
        box.setFilter { it.all(Char::isDigit) }
        box.value = jerseyText
        box.setResponder { jerseyText = it }
        addRenderableWidget(box)
        y += 32

        val choices = mutableListOf(CardCustomizePayload.PARTNER_NONE to "혼자 찍기")
        if (savedPartner != null) choices.add(0, CardCustomizePayload.PARTNER_KEEP to "지금 사진 유지")
        party().forEachIndexed { i, pokemon -> if (pokemon != null) choices += i to pokemon.getDisplayName().string }
        val half = (panelW - 4) / 2
        choices.forEachIndexed { i, (slot, label) ->
            val text = (if (slot == partnerSlot) "▶ " else "") + label
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text, half - 6))) { partnerSlot = slot; rebuildWidgets() }
                .bounds(x + (i % 2) * (half + 4), y + (i / 2) * 20, half, 18).build())
        }
        y += ((choices.size + 1) / 2) * 20 + 8

        addRenderableWidget(Button.builder(Component.literal("저장")) { save() }.bounds(x, y, half, 18).build())
        addRenderableWidget(Button.builder(Component.literal("취소")) { onClose() }.bounds(x + half + 4, y, half, 18).build())
    }

    override fun onClose() { minecraft?.setScreen(parent) }

    override fun isPauseScreen() = false

    private fun jersey() = jerseyText.toIntOrNull()?.coerceIn(0, CardStyle.MAX_JERSEY) ?: CardStyle.NO_JERSEY

    private fun save() {
        if (sent) return
        if (WagyumonClientNetwork.send(CardCustomizePayload(jersey(), design, pose, partnerSlot))) sent = true
        else minecraft?.player?.displayClientMessage(Component.literal("서버가 트레이너 카드 꾸미기를 지원하지 않습니다."), false)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val w = (CardArt.W * previewScale).toInt()
        val h = (CardArt.H * previewScale).toInt()
        g.fill(previewX + 3, previewY + 4, previewX + w + 3, previewY + h + 4, 0x55000000)
        g.enableScissor(previewX, previewY, previewX + w, previewY + h)
        g.pose().pushPose()
        g.pose().translate(previewX.toFloat(), previewY.toFloat(), 0f)
        g.pose().scale(previewScale, previewScale, 1f)
        CardArt.front(g, font, CardFront(data.name, jersey(), design, pose, skin, partner(), null, false),
            (minecraft?.player?.tickCount ?: 0) + partialTick)
        g.pose().popPose()
        g.disableScissor()

        val x = previewX + w + 16
        g.drawString(font, "트레이너 카드 꾸미기", x, previewY + 4, -1, true)
        listOf("디자인", "포즈", "저지 넘버 (0~999, 빈칸: 없음)", "파트너 포켓몬과 사진 (지금 파티)").forEachIndexed { i, label ->
            g.drawString(font, label, x, previewY + SECTION_TOP + i * 32, 0xFFB8B8C4.toInt(), false)
        }
    }

    companion object {
        private const val SECTION_TOP = 18
    }
}
