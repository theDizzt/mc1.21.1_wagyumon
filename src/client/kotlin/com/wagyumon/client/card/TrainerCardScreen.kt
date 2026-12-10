package com.wagyumon.client.card

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.math.Axis
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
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
            image.setPixelRGBA(x, y, if (bits.size == CardSignature.BYTES && CardSignature.get(bits, x, y)) INK_ABGR else 0)
        }
        texture.upload()
    }

    fun draw(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
        RenderSystem.enableBlend()
        g.blit(id, x, y, w, h, 0f, 0f, CardSignature.WIDTH, CardSignature.HEIGHT, CardSignature.WIDTH, CardSignature.HEIGHT)
        RenderSystem.disableBlend()
    }

    fun release() = Minecraft.getInstance().textureManager.release(id)

    companion object {
        /** 짙은 보라 잉크 (NativeImage 는 ABGR). */
        const val INK_ABGR = 0xFF3D0B2A.toInt()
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
    private val cy get() = (height - 22) / 2

    private val skin: PlayerSkin by lazy {
        Minecraft.getInstance().connection?.getPlayerInfo(data.owner)?.skin ?: DefaultPlayerSkin.get(data.owner)
    }

    override fun init() {
        cardScale = ((height - 44) / H.toFloat()).coerceIn(0.6f, 1.25f)
        if (signature == null && data.signature.isNotEmpty()) signature = SignatureTexture.create().also { it.update(data.signature) }
        val bottom = cy + (H * cardScale / 2).toInt() + 6
        val labels = listOfNotNull("뒤집기", if (data.editable) "서명하기" else null, "닫기")
        val bw = 60
        var x = cx - (labels.size * bw + (labels.size - 1) * 4) / 2
        labels.forEach { label ->
            addRenderableWidget(Button.builder(Component.literal(label)) {
                when (label) {
                    "뒤집기" -> flip()
                    "서명하기" -> minecraft?.setScreen(SignatureScreen(this, data.signature))
                    else -> onClose()
                }
            }.bounds(x, minOf(bottom, height - 22), bw, 18).build())
            x += bw + 4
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
        if (showBack) renderBack(g) else renderFront(g)
        pose.popPose()
        g.disableScissor()
        // 테두리
        g.fill(x1, y1, x2, y1 + 1, 0x66FFFFFF); g.fill(x1, y2 - 1, x2, y2, 0x66000000)
        g.fill(x1, y1, x1 + 1, y2, 0x44FFFFFF); g.fill(x2 - 1, y1, x2, y2, 0x44000000)
    }

    // ---------- 앞면 ----------

    private fun renderFront(g: GuiGraphics) {
        val pose = g.pose()
        g.fill(0, 0, W, H, 0xFF3FB8D8.toInt())
        // 사선 줄무늬 배경
        pose.pushPose()
        pose.translate(W / 2f, H / 2f, 0f)
        pose.mulPose(Axis.ZP.rotationDegrees(-28f))
        var x = -260
        while (x < 260) {
            g.fill(x, -220, x + 11, 220, 0xFF66D3EA.toInt())
            g.fill(x + 11, -220, x + 14, 220, 0xFFF4FBFF.toInt())
            g.fill(x + 14, -220, x + 24, 220, 0xFF2F86CF.toInt())
            g.fill(x + 24, -220, x + 28, 220, 0xFFE9628E.toInt())
            x += 28
        }
        pose.popPose()

        g.drawString(font, bold("WAGYUMON"), W - 6 - font.width(bold("WAGYUMON")), 6, 0xFFFFFFFF.toInt(), true)
        g.drawString(font, bold("TRAINER CARD"), 6, 6, 0xFFFFFFFF.toInt(), true)

        renderBust(g, W / 2, 30, 6)

        // 아래 띠: 초록 선 + 보라 그라데이션, 살짝 기울임.
        pose.pushPose()
        pose.translate(0f, H - 44f, 0f)
        pose.mulPose(Axis.ZP.rotationDegrees(-7f))
        g.fill(-30, -3, W + 40, 0, 0xFF46D67E.toInt())
        g.fillGradient(-30, 0, W + 40, 80, 0xFF7A3299.toInt(), 0xFF3B1758.toInt())
        pose.popPose()

        // 서명: 그림 오른쪽 위에 겹친다.
        val sig = signature
        if (sig != null) sig.draw(g, W - 104, H - 108, 96, 36)
        else if (data.editable) {
            g.drawString(font, "서명 없음", W - 56 - font.width("서명 없음") / 2, H - 92, 0xCCFFFFFF.toInt(), true)
        }

        val number = if (data.tag in 1..9999) data.tag.toString().padStart(4, '0') else "----"
        pose.pushPose()
        pose.translate(7f, H - 31f, 0f)
        pose.scale(3f, 3f, 1f)
        g.drawString(font, bold(number), 0, 0, 0xFFFFFFFF.toInt(), true)
        pose.popPose()
        val name = font.plainSubstrByWidth(data.name, 68)
        g.drawString(font, bold(name), W - 7 - font.width(bold(name)), H - 14, 0xFFFFFFFF.toInt(), true)
    }

    /** 스킨 텍스처로 그린 상반신 (머리 꼭대기 [top], 스킨 1칸 = [k] 픽셀). */
    private fun renderBust(g: GuiGraphics, centerX: Int, top: Int, k: Int) {
        val tex = skin.texture()
        val aw = if (skin.model() == PlayerSkin.Model.SLIM) 3 else 4
        fun part(x: Int, y: Int, w: Int, h: Int, u: Int, v: Int) =
            g.blit(tex, x, y, w * k, h * k, u.toFloat(), v.toFloat(), w, h, 64, 64)
        RenderSystem.enableBlend()
        val left = centerX - 4 * k
        val body = top + 8 * k
        val legs = body + 12 * k
        // 다리 (아래 띠에 대부분 가려짐)
        part(left, legs, 4, 12, 4, 20); part(left + 4 * k, legs, 4, 12, 20, 52)
        part(left, legs, 4, 12, 4, 36); part(left + 4 * k, legs, 4, 12, 4, 52)
        // 몸통과 팔
        part(left, body, 8, 12, 20, 20); part(left, body, 8, 12, 20, 36)
        part(left - aw * k, body, aw, 12, 44, 20); part(left - aw * k, body, aw, 12, 44, 36)
        part(left + 8 * k, body, aw, 12, 36, 52); part(left + 8 * k, body, aw, 12, 52, 52)
        // 머리, 모자 층은 조금 크게
        part(left, top, 8, 8, 8, 8)
        g.blit(tex, left - k / 2, top - k / 2, 8 * k + k, 8 * k + k, 40f, 8f, 8, 8, 64, 64)
        RenderSystem.disableBlend()
    }

    // ---------- 뒷면 ----------

    private fun renderBack(g: GuiGraphics) {
        g.fill(0, 0, W, H, 0xFFF6F3EC.toInt())
        g.fillGradient(0, 0, W, 22, 0xFF3FB8D8.toInt(), 0xFF2F86CF.toInt())
        g.fill(0, 22, W, 24, 0xFFE9628E.toInt())
        g.drawString(font, bold("TRAINER CARD"), 7, 7, 0xFFFFFFFF.toInt(), true)
        val id = "IDNo. " + if (data.tag in 1..9999) data.tag.toString().padStart(4, '0') else "----"
        g.drawString(font, id, W - 7 - font.width(id), 7, 0xFFFFFFFF.toInt(), true)

        val rows = listOf(
            "이름" to data.name,
            "트레이너 ID" to if (data.tag in 1..9999) data.tag.toString().padStart(4, '0') else "-",
            "소지금" to "%,dP".format(data.money),
            "도감" to if (data.dexOwned < 0) "불러오지 못함" else "획득 ${data.dexOwned} · 발견 ${data.dexSeen}",
            "플레이 시간" to "%d:%02d".format(data.playSeconds / 3600, data.playSeconds % 3600 / 60),
            "모험 시작" to date(data.journeyStart, "-"),
            "첫 전당 등록" to date(data.hallOfFame, "아직 없음"),
            "통신 대전" to "${data.linkWins}승 ${data.linkLosses}패",
            "통신 교환" to "${data.trades}회",
        )
        var y = 29
        rows.forEach { (label, value) ->
            g.drawString(font, label, 8, y, 0xFF7C7A86.toInt(), false)
            val v = font.plainSubstrByWidth(value, W - 24 - font.width(label))
            g.drawString(font, v, W - 8 - font.width(v), y, 0xFF2A2833.toInt(), false)
            g.fill(8, y + 10, W - 8, y + 11, 0xFFE3DED2.toInt())
            y += 13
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

    private fun bold(text: String): Component =
        Component.literal(text).withStyle { it.withFont(com.wagyumon.client.font.WagyumonFonts.BOLD) }

    companion object {
        const val W = 160
        const val H = 200
        private const val FLIP_MS = 280L
    }
}

object TrainerCardClient {
    fun register() {
        WagyumonClientNetwork.receive(TrainerCardPayload.TYPE) { payload, client ->
            if (client.player != null && client.level != null) client.setScreen(TrainerCardScreen(payload))
        }
    }
}
