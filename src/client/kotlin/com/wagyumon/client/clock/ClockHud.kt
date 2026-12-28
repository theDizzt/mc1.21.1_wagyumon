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
    private const val BASE_SCALE = 0.50f
    private var payload: ClockPayload? = null
    private var received = 0L
    private class Shown(val second: Long, val payload: ClockPayload, val date: Component, val game: Component, val real: Component, val width: Int, val night: Boolean)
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

    fun draw(g: GuiGraphics, right: Int, bottom: Int, maxWidth: Int) {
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
            val date = String.format(Locale.ROOT, "%02d.%02d.%02d %s", now.year % 100, now.monthValue, now.dayOfMonth, day)
            val dateText = DexDraw.bold(date)
            val gameText = DexDraw.bold(game)
            val realText = Component.literal(now.format(realTime))
            val width = maxOf(64, font.width(dateText) + 8, font.width(realText) + 12,
                (font.width(gameText) * 1.35f).toInt() + 25)
            Shown(second, p, dateText, gameText, realText, width, minutes !in 360 until 1080).also { cached = it }
        }
        val w = shown.width
        val scale = minOf(p.scale * BASE_SCALE, maxWidth.toFloat() / w, (right - 3f) / w)
        val pose = g.pose()
        pose.pushPose()
        val left = right - w * scale
        pose.translate(left, bottom - 40f * scale, 0f)
        pose.scale(scale, scale, 1f)
        DexDraw.roundRect(g, 0, 0, w, 40, LightTheme.ACCENT_BORDER, 11f)
        DexDraw.roundRect(g, 2, 2, w - 4, 36, -1, 9f)
        fun line(text: Component, y: Float, size: Float, color: Int) {
            DexDraw.scaled(g, font, text, (w - font.width(text) * size) / 2f, y, size, color)
        }
        line(shown.date, 4f, .87f, LightTheme.TEXT_DIM)
        val gameWidth = font.width(shown.game) * 1.35f
        val iconX = ((w - gameWidth - 15f) / 2f).toInt() + 5
        if (shown.night) {
            DexDraw.disc(g, iconX, 20, 5, 0xFF10BE99.toInt())
            DexDraw.disc(g, iconX + 3, 17, 4, -1)
        } else {
            DexDraw.disc(g, iconX, 20, 5, 0xFFFFB52C.toInt())
        }
        DexDraw.scaled(g, font, shown.game, iconX + 10f, 14.5f, 1.35f, LightTheme.TEXT)
        line(shown.real, 28.5f, .9f, LightTheme.ACCENT_TEXT)
        pose.popPose()
    }
}
