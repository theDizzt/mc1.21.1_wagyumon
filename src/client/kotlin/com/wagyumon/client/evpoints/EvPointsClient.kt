package com.wagyumon.client.evpoints

import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.summary.StatLabels
import com.wagyumon.feature.evpoints.EvPointAction
import com.wagyumon.feature.evpoints.EvPointActionPayload
import com.wagyumon.feature.evpoints.EvPointRequestPayload
import com.wagyumon.feature.evpoints.EvPointStatePayload
import com.wagyumon.feature.evpoints.EvPoints
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.sounds.SoundEvents
import java.util.UUID

/**
 * 요약 화면 노력치 탭 위에 그리는 조작부 (StatWidgetEvPointsMixin 이 부른다).
 *
 * 능력치마다: [−] 노력치 [+] 와 그 아래 "P 포인트 · 실능 값".
 * - [+] 포인트 → 노력치, [−] 노력치 → 포인트 (4 씩, Shift 는 전부)
 * - P 줄을 클릭해 전환할 포인트를 고르고, 다른 능력치의 P 줄을 클릭하면 4 씩 옮긴다 (Shift 는 전부).
 * 클릭마다 서버가 규칙을 검사해 반영하고, 노력치는 Cobblemon 동기화로, 포인트는 EvPointStatePayload 로 돌아온다.
 */
object EvPointsClient {
    /** Cobblemon StatWidget 의 육각형 라벨 위치 (hexagonVerticesOffset), EvPoints.STATS 순서. */
    private val LABELS = listOf(67.0 to 10.5, 122.0 to 42.5, 122.0 to 93.5, 12.0 to 42.5, 12.0 to 93.5, 67.0 to 124.5)
    /** 줄 정렬: 0 가운데, -1 왼쪽, 1 오른쪽 (가장자리 능력치는 위젯 밖으로 넘치지 않게). */
    private val ALIGN = listOf(0, 1, 1, -1, -1, 0)
    private const val WIDGET_WIDTH = StatLabels.WIDGET_WIDTH
    private const val SCALE = StatLabels.SCALE
    private const val BUTTON = 6.0
    private const val BUTTON_HEIGHT = 7.0
    /** 값 글자 중심에서 버튼 안쪽 가장자리까지 (세 자리 값 반폭 6.75 보다 조금 넓게). */
    private const val BUTTON_GAP = 7.5
    private const val TEXT_HEIGHT = 9 * SCALE

    private const val POINT_COLOR = 0xFFE27A
    private const val STAT_COLOR = 0x9BD8FF
    private const val SELECTED_COLOR = 0x66FFE27A
    private const val BUTTON_COLOR = 0xAA1E1E1E.toInt()
    private const val BUTTON_HOVER = 0xDD4A4A4A.toInt()

    private val cache = HashMap<UUID, IntArray>()
    private var lastPokemon: UUID? = null
    private var lastFrame = 0L
    private var source = -1
    private var message = ""
    private var messageUntil = 0L

    fun register() {
        WagyumonClientNetwork.receive(EvPointStatePayload.TYPE) { payload, _ ->
            if (payload.points.size != EvPoints.STATS.size) return@receive
            cache[payload.pokemon] = payload.points.toIntArray()
            if (payload.pokemon != lastPokemon) return@receive
            messageUntil = 0L
            if (payload.message.isNotEmpty()) {
                message = payload.message
                messageUntil = System.currentTimeMillis() + 3000
            }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> cache.clear(); lastPokemon = null }
    }

    private fun send(payload: CustomPacketPayload) {
        if (ClientPlayNetworking.canSend(payload.type())) ClientPlayNetworking.send(payload)
    }

    private class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
        fun has(x: Double, y: Double) = x >= x0 && x < x1 && y >= y0 && y < y1
    }

    private fun buttonTop(y: Int, i: Int) = y + StatLabels.rowY(LABELS[i].second, true, 1) - 0.5

    /** 가장자리 능력치의 버튼은 위젯 안으로 밀어 넣는다. */
    private fun minus(x: Int, y: Int, i: Int): Box {
        val left = (LABELS[i].first - BUTTON_GAP - BUTTON).coerceAtLeast(0.0)
        val top = buttonTop(y, i)
        return Box(x + left, top, x + left + BUTTON, top + BUTTON_HEIGHT)
    }

    private fun plus(x: Int, y: Int, i: Int): Box {
        val left = (LABELS[i].first + BUTTON_GAP).coerceAtMost(WIDGET_WIDTH - BUTTON)
        val top = buttonTop(y, i)
        return Box(x + left, top, x + left + BUTTON, top + BUTTON_HEIGHT)
    }

    private fun lineText(points: IntArray?, pokemon: Pokemon, i: Int): Component {
        val stat = runCatching { pokemon.getStat(EvPoints.STATS[i]) }.getOrNull()
        return Component.empty()
            .append(Component.literal("P ${points?.get(i) ?: "-"}").withColor(POINT_COLOR))
            .append(Component.literal(" · 실능 ${stat ?: "-"}").withColor(STAT_COLOR))
    }

    private fun line(x: Int, y: Int, i: Int, width: Int): Box {
        val (cx, cy) = LABELS[i]
        val w = width * SCALE
        val left = when (ALIGN[i]) {
            -1 -> x + 1.0
            1 -> x + WIDGET_WIDTH - 1.0 - w
            else -> x + cx - w / 2
        }
        val top = y + StatLabels.rowY(cy, true, 2)
        return Box(left, top, left + w, top + TEXT_HEIGHT)
    }

    fun render(graphics: GuiGraphics, pokemon: Pokemon, x: Int, y: Int, mouseX: Int, mouseY: Int) {
        val now = System.currentTimeMillis()
        if (pokemon.uuid != lastPokemon || now - lastFrame > 1000) {
            lastPokemon = pokemon.uuid
            messageUntil = 0L
            source = -1
            send(EvPointRequestPayload(pokemon.uuid))
        }
        lastFrame = now
        val font = Minecraft.getInstance().font
        val points = cache[pokemon.uuid]
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()
        var tooltip: Component? = null

        for (i in EvPoints.STATS.indices) {
            for ((box, sign) in listOf(minus(x, y, i) to "-", plus(x, y, i) to "+")) {
                val hover = box.has(mx, my)
                graphics.fill(box.x0.toInt(), box.y0.toInt(), box.x1.toInt(), box.y1.toInt(), if (hover) BUTTON_HOVER else BUTTON_COLOR)
                text(graphics, Component.literal(sign), box.x0 + BUTTON / 2 - font.width(sign) * SCALE / 2, box.y0 + 0.5, 0xFFFFFF)
                if (hover) tooltip = Component.literal(
                    if (sign == "+") "모든 능력치의 포인트를 ${EvPoints.NAMES[i]}에 투자 (4씩, Shift: 최대)"
                    else "${EvPoints.NAMES[i]} 노력치를 포인트로 회수 (4씩, Shift: 전부)",
                )
            }
            val text = lineText(points, pokemon, i)
            val box = line(x, y, i, font.width(text))
            if (source == i) graphics.fill(box.x0.toInt() - 1, box.y0.toInt() - 1, box.x1.toInt() + 1, box.y1.toInt() + 1, SELECTED_COLOR)
            text(graphics, text, box.x0, box.y0, 0xFFFFFF)
            if (box.has(mx, my)) tooltip = Component.literal(
                when {
                    source < 0 -> "클릭: ${EvPoints.NAMES[i]} 포인트를 다른 능력치로 전환"
                    source == i -> "클릭: 전환 취소"
                    else -> "클릭: ${EvPoints.NAMES[source]} 포인트 → ${EvPoints.NAMES[i]} 포인트 (4씩, Shift: 전부)"
                },
            )
        }

        // 위쪽 한 줄: 평소엔 합계, 알림·전환 중에는 그 안내 (글자가 커져 두 줄은 체력 라벨과 겹친다).
        val total = EvPoints.STATS.sumOf { pokemon.evs.getOrDefault(it) }
        val status = when {
            now < messageUntil -> message
            source >= 0 -> "${EvPoints.NAMES[source]} 포인트 전환: 받을 능력치의 P 를 클릭"
            else -> ""
        }
        if (status.isNotEmpty()) text(graphics, Component.literal(status), x + 1.0, y + 0.5, if (now < messageUntil) 0xFF8080 else POINT_COLOR)
        else text(graphics, Component.literal("합계 $total/${EvPoints.MAX_TOTAL} · 잔여 P ${points?.sumOf { it.toLong() } ?: "-"}"), x + 1.0, y + 0.5, 0xFFFFFF)
        tooltip?.let { graphics.renderTooltip(font, it, mouseX, mouseY) }
    }

    private fun text(graphics: GuiGraphics, text: Component, x: Double, y: Double, color: Int) {
        val pose = graphics.pose()
        pose.pushPose()
        pose.translate(x, y, 0.0)
        pose.scale(SCALE, SCALE, 1f)
        graphics.drawString(Minecraft.getInstance().font, text, 0, 0, color, true)
        pose.popPose()
    }

    /** 처리했으면 true (Cobblemon 의 클릭 처리를 막는다). */
    fun click(pokemon: Pokemon, x: Int, y: Int, mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button != 0) return false
        val all = Screen.hasShiftDown()
        val font = Minecraft.getInstance().font
        val points = cache[pokemon.uuid]
        for (i in EvPoints.STATS.indices) {
            val action = when {
                minus(x, y, i).has(mouseX, mouseY) -> EvPointAction.WITHDRAW
                plus(x, y, i).has(mouseX, mouseY) -> EvPointAction.INVEST
                line(x, y, i, font.width(lineText(points, pokemon, i))).has(mouseX, mouseY) -> EvPointAction.TRANSFER
                else -> continue
            }
            when {
                action != EvPointAction.TRANSFER -> send(EvPointActionPayload(pokemon.uuid, action, i, i, all))
                source < 0 -> source = i
                source == i -> source = -1
                else -> send(EvPointActionPayload(pokemon.uuid, action, source, i, all))
            }
            Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f))
            return true
        }
        return false
    }
}
