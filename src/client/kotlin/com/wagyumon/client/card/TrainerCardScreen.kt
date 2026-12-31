package com.wagyumon.client.card

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.card.CardFriendActionPayload
import com.wagyumon.feature.card.CardRelation
import com.wagyumon.feature.card.CardSignature
import com.wagyumon.feature.card.TrainerCardPayload
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.lwjgl.glfw.GLFW
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor

/** 서명 비트맵을 잉크 색 텍스처로 만든다. 닫을 때 [release] 해야 한다. */
class SignatureTexture(name: String) {
    val id: ResourceLocation = Wagyumon.id("card_signature/$name")
    private val texture = DynamicTexture(NativeImage(CardSignature.WIDTH, CardSignature.HEIGHT, true))

    init {
        Minecraft.getInstance().textureManager.register(id, texture)
        texture.setFilter(true, false) // 축소해 그릴 때 가는 선이 끊기지 않게
    }

    fun update(bits: ByteArray) {
        val image = texture.pixels ?: return
        for (y in 0 until CardSignature.HEIGHT) for (x in 0 until CardSignature.WIDTH) {
            image.setPixelRGBA(x, y, if (bits.size == CardSignature.BYTES && CardSignature.get(bits, x, y)) -1 else 0)
        }
        texture.upload()
    }

    /** 흰 잉크 텍스처를 [rgb] 색으로 물들여 그린다. [shadow] 면 밝은 잉크가 보이게 1px 어두운 그림자를 먼저 깐다. */
    fun draw(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, rgb: Int = INK_RGB, shadow: Boolean = false) {
        RenderSystem.enableBlend()
        if (shadow) {
            g.setColor(0f, 0f, 0f, 0.55f)
            g.blit(id, x + 1, y + 1, w, h, 0f, 0f, CardSignature.WIDTH, CardSignature.HEIGHT, CardSignature.WIDTH, CardSignature.HEIGHT)
        }
        g.setColor((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f, 1f)
        g.blit(id, x, y, w, h, 0f, 0f, CardSignature.WIDTH, CardSignature.HEIGHT, CardSignature.WIDTH, CardSignature.HEIGHT)
        g.setColor(1f, 1f, 1f, 1f)
        RenderSystem.disableBlend()
    }

    fun release() = Minecraft.getInstance().textureManager.release(id)

    companion object {
        /** 기본 잉크: 짙은 보라 (RGB). 텍스처는 흰색으로 두고 그릴 때 물들인다. */
        const val INK_RGB = 0x2A0B3D
        private var counter = 0
        fun create() = SignatureTexture("t${counter++}")
    }
}

/**
 * 트레이너 카드. 앞면: 플레이어 모습·트레이너 ID·이름·서명. 뒷면: 기록.
 * 카드나 [뒤집기]를 누르면(스페이스도) 뒤집는다.
 */
class TrainerCardScreen(private val data: TrainerCardPayload) : Screen(Component.literal("트레이너 카드")) {
    private var signature: SignatureTexture? = null
    private var back = false
    private var flipStart = 0L
    private var cardScale = 1f
    private val cx get() = width / 2
    private val levelText = com.wagyumon.feature.economy.LevelCurve.run {
        val (earned, required) = progress(data.trainerExp)
        val percent = if (required == 0L) 100.0 else earned * 100.0 / required
        "Lv. %d (%.2f%%)".format(java.util.Locale.ROOT, level(data.trainerExp), percent)
    }
    private val cy get() = (height - 22) / 2

    private val partner = CardPartner.of(data.partnerSpecies, data.partnerAspects)
    private val skin: PlayerSkin get() = CardArt.skin(data.owner, data.skin)

    override fun init() {
        cardScale = ((height - 44) / H.toFloat()).coerceIn(0.6f, 1.25f)
        if (signature == null && data.signature.isNotEmpty()) signature = SignatureTexture.create().also { it.update(data.signature) }
        val bottom = cy + (H * cardScale / 2).toInt() + 6
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        val labels = when (data.relation) {
            CardRelation.SELF -> listOf("뒤집기", "꾸미기", "닉네임 변경", "서명하기", "카드첩")
            CardRelation.STRANGER -> listOf("뒤집기", "카드 교환 신청")
            CardRelation.SENT -> listOf("뒤집기", "신청 보냄")
            CardRelation.RECEIVED -> listOf("뒤집기", "교환 수락", "거절")
            else -> listOf("뒤집기", "카드첩")
        }
        val bw = minOf(if (labels.size <= 3) 80 else 60, (width - 16) / labels.size - 4)
        var x = cx - (labels.size * bw + (labels.size - 1) * 4) / 2
        labels.forEach { label ->
            val button = Button.builder(Component.literal(label)) {
                when (label) {
                    "뒤집기" -> flip()
                    "닉네임 변경" -> minecraft?.connection?.sendCommand("wm nickname")
                    "서명하기" -> minecraft?.setScreen(SignatureScreen(this, data.signature))
                    "꾸미기" -> minecraft?.setScreen(CardCustomizeScreen(this, data))
                    "카드첩" -> friendAction(CardFriendActionPayload.LIST)
                    "카드 교환 신청" -> friendAction(CardFriendActionPayload.REQUEST)
                    "교환 수락" -> friendAction(CardFriendActionPayload.ACCEPT)
                    "거절" -> { friendAction(CardFriendActionPayload.DECLINE); onClose() }
                    else -> onClose()
                }
            }.bounds(x, minOf(bottom, height - 22), bw, 18).build()
            if (label == "신청 보냄") button.active = false
            addRenderableWidget(button)
            x += bw + 4
        }
    }

    private fun friendAction(action: Int) {
        if (!WagyumonClientNetwork.send(CardFriendActionPayload(action, data.owner))) {
            minecraft?.player?.displayClientMessage(Component.literal("서버가 카드 교환을 지원하지 않습니다."), false)
        }
    }

    override fun removed() {
        signature?.release()
        signature = null
    }

    override fun isPauseScreen() = false

    private fun flipping() = Util.getMillis() - flipStart < FLIP_MS

    private fun flip() {
        if (flipping()) return
        back = !back
        flipStart = Util.getMillis()
    }

    private fun cardRect(): IntArray {
        val hw = (W * cardScale / 2).toInt()
        val hh = (H * cardScale / 2).toInt()
        return intArrayOf(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val r = cardRect()
        if (button == 0 && mouseX >= r[0] && mouseX < r[2] && mouseY >= r[1] && mouseY < r[3]) { flip(); return true }
        return false
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (keyCode == GLFW.GLFW_KEY_SPACE) { flip(); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        // 뒤집기: 가로 폭을 cos 로 줄였다가 반대 면으로 다시 편다.
        val t = ((Util.getMillis() - flipStart).toFloat() / FLIP_MS).coerceIn(0f, 1f)
        val showBack = if (t < 0.5f) !back else back
        val sx = abs(cos(Math.PI * t).toFloat()).coerceAtLeast(0.02f)
        val halfW = W * cardScale * sx / 2
        val halfH = H * cardScale / 2
        val x1 = floor(cx - halfW).toInt(); val x2 = ceil(cx + halfW).toInt()
        val y1 = floor(cy - halfH).toInt(); val y2 = ceil(cy + halfH).toInt()
        g.fill(x1 + 3, y1 + 4, x2 + 3, y2 + 4, 0x55000000)
        g.enableScissor(x1, y1, x2, y2)
        val pose = g.pose()
        pose.pushPose()
        pose.translate(cx.toFloat(), cy.toFloat(), 0f)
        pose.scale(cardScale * sx, cardScale, 1f)
        pose.translate(-W / 2f, -H / 2f, 0f)
        if (showBack) renderBack(g) else renderFront(g, partialTick)
        pose.popPose()
        g.disableScissor()
        // 테두리
        g.fill(x1, y1, x2, y1 + 1, 0x66FFFFFF); g.fill(x1, y2 - 1, x2, y2, 0x66000000)
        g.fill(x1, y1, x1 + 1, y2, 0x44FFFFFF); g.fill(x2 - 1, y1, x2, y2, 0x44000000)
        val note = when (data.relation) {
            CardRelation.FRIEND -> "친구 · ${date(data.friendSince, "-")} 카드 교환"
            CardRelation.RECEIVED -> "카드 교환 신청을 받았습니다"
            CardRelation.SENT -> "카드 교환 신청을 보냈습니다"
            else -> null
        }
        if (note != null && y1 >= 12) g.drawCenteredString(font, note, cx, y1 - 11, 0xFFE8E4F0.toInt())
    }

    private fun renderFront(g: GuiGraphics, partialTick: Float) {
        CardArt.front(g, font, CardFront(data.name, data.jersey, data.design, data.pose, skin, partner, signature, data.editable, data.role,
            data.frame, data.signPos, data.signColor, data.signX, data.signY, data.partnerX, data.partnerY, data.partnerScale, data.band),
            (minecraft?.player?.tickCount ?: 0) + partialTick)
    }

    // ---------- 뒷면 ----------

    private fun renderBack(g: GuiGraphics) {
        g.fill(0, 0, W, H, 0xFFF6F3EC.toInt())
        val theme = CardArt.theme(data.design)
        g.fillGradient(0, 0, W, 22, theme.base, theme.stripes[2])
        g.fillGradient(0, 0, W, 22, 0x33000000, 0x66000000)
        for (i in 0..2) {
            val x = W - 16 - i * 7
            g.fill(x, 18, x + 5, 20, theme.line)
        }
        g.fill(0, 22, W, 24, theme.stripes[3])
        g.drawString(font, bold("TRAINER CARD"), 7, 7, 0xFFFFFFFF.toInt(), true)
        val id = "IDNo. " + if (data.tag in 1..9999) data.tag.toString().padStart(4, '0') else "----"
        g.drawString(font, id, W - 7 - font.width(id), 7, 0xFFFFFFFF.toInt(), true)

        val rows = listOf(
            "이름" to data.name,
            "트레이너 레벨" to levelText,
            "MCID" to data.account.ifEmpty { "-" },
            "소지금" to "%,dP".format(data.money),
            "도감" to if (data.dexOwned < 0) "불러오지 못함" else "획득 ${data.dexOwned} · 발견 ${data.dexSeen}",
            "플레이 시간" to "%d:%02d".format(data.playSeconds / 3600, data.playSeconds % 3600 / 60),
            "모험 시작" to date(data.journeyStart, "-"),
            "첫 전당 등록" to date(data.hallOfFame, "아직 없음"),
            "통신 대전" to "${data.linkWins}승 ${data.linkLosses}패",
            "통신 교환" to "${data.trades}회",
        )
        var y = 29
        rows.forEachIndexed { index, (label, value) ->
            if (index % 2 == 0) g.fill(4, y - 1, W - 4, y + 10, 0x66FFFFFF)
            g.fill(4, y + 1, 6, y + 7, theme.stripes[2])
            g.drawString(font, label, 8, y, 0xFF7C7A86.toInt(), false)
            val v = font.plainSubstrByWidth(value, W - 24 - font.width(label))
            g.drawString(font, v, W - 8 - font.width(v), y, 0xFF2A2833.toInt(), false)
            g.fill(8, y + 10, W - 8, y + 11, 0xFFE3DED2.toInt())
            y += 12
        }

        y += 2
        g.drawString(font, "배지", 8, y, 0xFF7C7A86.toInt(), false)
        val count = if (data.badges.isEmpty()) "${data.badgesEarned}개" else "${data.badges.count { it.owned }} / ${data.badges.size}"
        g.drawString(font, count, W - 8 - font.width(count), y, 0xFF2A2833.toInt(), false)
        y += 11
        if (data.badges.isEmpty()) {
            g.drawString(font, "등록된 배지가 없습니다", 8, y + 4, 0xFFA09CA8.toInt(), false)
            return
        }
        val slot = 18
        data.badges.chunked(8).forEach { line ->
            var x = (W - line.size * slot) / 2
            line.forEach { b ->
                val color = 0xFF000000.toInt() or b.color
                g.fill(x + 1, y, x + slot - 1, y + slot - 1, if (b.owned) color else 0xFFDAD5CA.toInt())
                g.fill(x + 2, y + 1, x + slot - 2, y + slot - 2, if (b.owned) 0xFFFFFFFF.toInt() else 0xFFE9E5DC.toInt())
                g.renderItem(icon(b.icon), x + 1, y)
                if (!b.owned) {
                    g.pose().pushPose()
                    g.pose().translate(0f, 0f, 250f)
                    g.fill(x + 1, y, x + slot - 1, y + slot - 1, 0xC0E9E5DC.toInt())
                    g.pose().popPose()
                }
                x += slot
            }
            y += slot
        }
    }

    private fun icon(id: String): ItemStack {
        val item = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: Items.GOLD_NUGGET
        return ItemStack(item)
    }

    private fun date(millis: Long, none: String) = if (millis <= 0L) none
        else DateTimeFormatter.ofPattern("yyyy.MM.dd").format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

    private fun bold(text: String) = CardArt.bold(text)

    companion object {
        const val W = CardArt.W
        const val H = CardArt.H
        private const val FLIP_MS = 280L
    }
}

object TrainerCardClient {
    fun register() {
        WagyumonClientNetwork.receive(TrainerCardPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(TrainerCardScreen(payload))
        }
        WagyumonClientNetwork.receive(com.wagyumon.feature.card.CardFriendListPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(CardBinderScreen(payload))
        }
    }
}
