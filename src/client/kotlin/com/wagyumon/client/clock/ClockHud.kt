package com.wagyumon.client.clock

import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.clock.ClockPayload
import com.wagyumon.feature.clock.ClockTime
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ClockHud {
    /** Client-side base size; the server's hudScale (clock.json) multiplies on top of this. */
    private const val BASE_SCALE = 0.72f
    private var payload: ClockPayload? = null
    private var received = 0L
    private class Shown(val second: Long, val payload: ClockPayload, val date: Component, val game: Component, val real: Component, val width: Int)
    /** HUD text of the current real second (rebuilt when the second or the clock packet changes). */
    private var cached: Shown? = null
    private val DAYS = listOf("월", "화", "수", "목", "금", "토", "일")
    private var zone = ZoneId.of("Asia/Seoul")
    private val realTime = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
    fun register() {
        WagyumonClientNetwork.receive(ClockPayload.TYPE) { p, _ ->
            if (!p.enabled) payload = null
            else if (p.phaseMinutes in 1..1440 && p.scale.isFinite() && p.scale in 0.5f..1.5f) {
                runCatching { ZoneId.of(p.zone) }.onSuccess { zone = it; payload = p; received = Util.getMillis() }
            }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            payload = null
            cached = null
        }
    }

    fun draw(g: GuiGraphics, right: Int, top: Int) {
        val p = payload ?: return
        val mc = Minecraft.getInstance()
        val millis = p.epochMillis + (Util.getMillis() - received).coerceAtLeast(0)
        val font = mc.font
        // Everything shown changes at most once a real second (a game minute is several seconds): build it then.
        val second = Math.floorDiv(millis, 1000L)
        val shown = cached?.takeIf { it.second == second && it.payload === p } ?: run {
            val now = Instant.ofEpochMilli(millis).atZone(zone)
            val ticks = ClockTime.dayTicks(now.toLocalTime().toNanoOfDay() / 1_000_000L, p.phaseMinutes)
            val minutes = ((ticks * 1440L / 24000L + 360L) % 1440L).toInt()
            val game = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
            val day = DAYS[now.dayOfWeek.value - 1]
            val date = String.format(Locale.ROOT, "'%02d. %d. %d. %s", now.year % 100, now.monthValue, now.dayOfMonth, day)
            val dateText = DexDraw.bold(date)
            val gameText = DexDraw.bold(game)
            val realText = Component.literal(now.format(realTime))
            val width = maxOf(64, font.width(dateText) + 12, font.width(realText) + 12,
                (font.width(gameText) * 1.45f).toInt() + 16)
            Shown(second, p, dateText, gameText, realText, width).also { cached = it }
        }
        val w = shown.width
        val scale = minOf(p.scale * BASE_SCALE, (right - 3f) / w)
        val pose = g.pose()
        pose.pushPose()
        val left = right - w * scale
        val safeTop = if (left < g.guiWidth() / 2f + 100f)
            minOf(top.toFloat(), g.guiHeight() - 55f - 44f * scale) else top.toFloat()
        pose.translate(left, safeTop.coerceAtLeast(3f), 0f)
        pose.scale(scale, scale, 1f)
        DexDraw.roundRect(g, 0, 2, w, 42, 0x401C3956, 7f)
        DexDraw.roundRect(g, 0, 0, w, 42, LightTheme.ACCENT, 7f)
        DexDraw.roundRect(g, 1, 1, w - 2, 40, -1, 6f, LightTheme.ACCENT_PALE)
        DexDraw.roundRect(g, 4, 13, w - 8, 16, LightTheme.ACCENT_SOFT, 4f)
        fun line(text: Component, y: Float, size: Float, color: Int) {
            DexDraw.scaled(g, font, text, (w - font.width(text) * size) / 2f, y, size, color)
        }
        line(shown.date, 3.5f, .9f, LightTheme.TEXT)
        line(shown.game, 15f, 1.45f, LightTheme.ACCENT_TEXT)
        line(shown.real, 31.5f, .9f, LightTheme.TEXT_DIM)
        pose.popPose()
    }
}
