package com.wagyumon.client.card

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.card.CardSignature
import com.wagyumon.feature.card.CardSignaturePayload
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 서명 그리기. 왼쪽 버튼으로 그리고 오른쪽 버튼으로 지운다.
 * 저장하면 서버가 갱신된 카드를 다시 보내 카드 화면으로 돌아간다.
 */
class SignatureScreen(private val parent: Screen, initial: ByteArray) : Screen(Component.literal("서명하기")) {
    private val bits = if (initial.size == CardSignature.BYTES) initial.copyOf() else ByteArray(CardSignature.BYTES)
    private val undo = ArrayDeque<ByteArray>()
    private var texture: SignatureTexture? = null
    private var scale = 1
    private var padX = 0
    private var padY = 0
    private var last: Pair<Int, Int>? = null
    private var erasing = false
    private var sent = false

    override fun init() {
        scale = if (width >= CardSignature.WIDTH * 2 + 24 && height >= CardSignature.HEIGHT * 2 + 80) 2 else 1
        padX = (width - CardSignature.WIDTH * scale) / 2
        padY = (height - CardSignature.HEIGHT * scale) / 2 - 10
        if (texture == null) texture = SignatureTexture.create().also { it.update(bits) }
        val y = padY + CardSignature.HEIGHT * scale + 10
        val buttons = listOf<Pair<String, () -> Unit>>(
            "되돌리기" to { undo.removeLastOrNull()?.copyInto(bits); refresh() },
            "모두 지우기" to { push(); bits.fill(0); refresh() },
            "저장" to ::save,
        )
        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - 6, 3) { onClose() })
        val bw = 62
        val rowWidth = buttons.size * bw + (buttons.size - 1) * 4
        var x = maxOf(padX + CardSignature.WIDTH * scale - rowWidth, (width - rowWidth) / 2)
        buttons.forEach { (label, action) ->
            addRenderableWidget(Button.builder(Component.literal(label)) { action() }.bounds(x, y, bw, 18).build())
            x += bw + 4
        }
    }

    override fun removed() {
        texture?.release()
        texture = null
    }

    override fun onClose() { minecraft?.setScreen(parent) }

    override fun isPauseScreen() = false

    private fun save() {
        if (sent) return
        val payload = CardSignaturePayload(if (CardSignature.blank(bits)) ByteArray(0) else bits.copyOf())
        if (WagyumonClientNetwork.send(payload)) sent = true // 서버가 새 카드를 보내 화면을 바꾼다.
        else minecraft?.player?.displayClientMessage(Component.literal("서버가 트레이너 카드를 지원하지 않습니다."), false)
    }

    private fun refresh() { texture?.update(bits) }

    private fun push() {
        undo.addLast(bits.copyOf())
        while (undo.size > 30) undo.removeFirst()
    }

    private fun toPad(mouseX: Double, mouseY: Double): Pair<Int, Int> =
        ((mouseX - padX) / scale).toInt() to ((mouseY - padY) / scale).toInt()

    private fun inPad(mouseX: Double, mouseY: Double) = mouseX >= padX && mouseY >= padY &&
        mouseX < padX + CardSignature.WIDTH * scale && mouseY < padY + CardSignature.HEIGHT * scale

    /** 반지름 1.5 정도의 둥근 펜 (지우개는 더 굵게). */
    private fun stamp(cx: Int, cy: Int) {
        val r = if (erasing) 4 else 1
        for (dy in -r..r) for (dx in -r..r) {
            if (dx * dx + dy * dy <= r * r + 1) CardSignature.set(bits, cx + dx, cy + dy, !erasing)
        }
    }

    private fun line(from: Pair<Int, Int>, to: Pair<Int, Int>) {
        val steps = max(abs(to.first - from.first), abs(to.second - from.second)).coerceAtLeast(1)
        for (i in 0..steps) {
            val t = i.toDouble() / steps
            stamp((from.first + (to.first - from.first) * t).roundToInt(), (from.second + (to.second - from.second) * t).roundToInt())
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if ((button == 0 || button == 1) && inPad(mouseX, mouseY)) {
            push()
            erasing = button == 1
            val p = toPad(mouseX, mouseY)
            stamp(p.first, p.second)
            last = p
            refresh()
            return true
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        val from = last ?: return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
        val to = toPad(mouseX, mouseY)
        line(from, to)
        last = to
        refresh()
        return true
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (last != null) { last = null; return true }
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val w = CardSignature.WIDTH * scale
        val h = CardSignature.HEIGHT * scale
        g.drawCenteredString(font, "트레이너 카드 서명", width / 2, padY - 24, 0xFFFFFFFF.toInt())
        g.drawCenteredString(font, "왼쪽 버튼: 그리기 · 오른쪽 버튼: 지우개", width / 2, padY - 12, 0xFFB8B8C4.toInt())
        g.fill(padX - 2, padY - 2, padX + w + 2, padY + h + 2, 0xFF2F86CF.toInt())
        g.fill(padX, padY, padX + w, padY + h, 0xFFF6F3EC.toInt())
        // 서명 기준선
        g.fill(padX + 8, padY + h * 3 / 4, padX + w - 8, padY + h * 3 / 4 + 1, 0xFFDAD5CA.toInt())
        if (CardSignature.blank(bits)) g.drawCenteredString(font, "여기에 서명하세요", width / 2, padY + h / 2 - 8, 0xFFB0ACB8.toInt())
        texture?.draw(g, padX, padY, w, h)
        if (inPad(mouseX.toDouble(), mouseY.toDouble())) {
            val r = (if (last != null && erasing) 4 else 1) * scale
            g.fill(mouseX - r, mouseY - r, mouseX + r + 1, mouseY + r + 1, 0x553D0B2A)
        }
    }
}
