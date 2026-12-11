package com.wagyumon.client.clock

import com.cobblemon.mod.common.client.CobblemonClient

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.clock.ClockPayload
import com.wagyumon.feature.clock.ClockTime
import com.wagyumon.client.battle.BattleTheme
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.ChatFormatting
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ClockHud {
    /** Client-side base size; the server's hudScale (clock.json) multiplies on top of this. */
    private const val BASE_SCALE = 0.6f
    private var payload: ClockPayload? = null
    private var received = 0L
    private class Shown(val second: Long, val payload: ClockPayload, val date: Component, val game: Component, val real: Component, val width: Float)
    /** HUD text of the current real second (rebuilt when the second or the clock packet changes). */
    private var cached: Shown? = null
    private val DAYS = listOf("월", "화", "수", "목", "금", "토", "일")
    private var zone = ZoneId.of("Asia/Seoul")
    private const val PANEL_Y = 10
    private const val PANEL_HEIGHT = 21
    private val realTime = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
    /** Same scanline silhouette and navy border as the battle gauges, without an XP notch. */
    private fun clockPanel(g: GuiGraphics, width: Int) {
        val y = PANEL_Y
        val height = PANEL_HEIGHT
        val cut = 7
        for (row in 0 until height) {
            val start = (cut - row).coerceAtLeast(0)
            val end = width - (row - (height - cut - 1)).coerceAtLeast(0)
            val border = BattleTheme.argb(1f, 0x243A60)
            if (row == 0 || row == height - 1) {
                g.fill(start, y + row, end, y + row + 1, border)
            } else {
                val shade = BattleTheme.mix(0xF0F1F4, 0x92969F, row / (height - 1f))
                g.fill(start, y + row, start + 1, y + row + 1, border)
                g.fill(start + 1, y + row, end - 1, y + row + 1, BattleTheme.argb(0.65f, shade))
                g.fill(end - 1, y + row, end, y + row + 1, border)
            }
        }
    }
    fun register() {
        WagyumonClientNetwork.receive(ClockPayload.TYPE) { p, _ ->
            if (!p.enabled) payload = null
            else if (p.phaseMinutes in 1..1440 && p.scale.isFinite() && p.scale in 0.5f..1.5f) {
                runCatching { ZoneId.of(p.zone) }.onSuccess { zone = it; payload = p; received = Util.getMillis() }
            }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> payload = null }
        HudRenderCallback.EVENT.register { g, _ ->
            val p = payload ?: return@register
            val mc = Minecraft.getInstance()
            if (CobblemonClient.battle != null) return@register
            if (mc.level == null || mc.player == null || mc.options.hideGui || mc.screen != null) return@register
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
                val dateText = Component.literal(date).withStyle(ChatFormatting.BOLD)
                val gameText = Component.literal(game).withStyle(ChatFormatting.BOLD)
                Shown(second, p, dateText, gameText, Component.literal(now.format(realTime)).withStyle(ChatFormatting.BOLD),
                    maxOf(60f, font.width(dateText) * 0.85f + 4f, font.width(gameText) * 1.7f + 18f)).also { cached = it }
            }
            val dateText = shown.date; val gameText = shown.game; val realText = shown.real
            val width = shown.width
            val scale = p.scale * BASE_SCALE
            g.pose().pushPose()
            g.pose().translate(g.guiWidth() - width * scale - 6f, 6f, 0f)
            g.pose().scale(scale, scale, 1f)
            clockPanel(g, width.toInt())
            fun line(text: Component, y: Float, scale: Float, color: Int) {
                g.pose().pushPose()
                g.pose().translate((width - font.width(text) * scale) / 2f, y, 0f)
                g.pose().scale(scale, scale, 1f)
                g.drawString(font, text, 0, 0, color, true)
                g.pose().popPose()
            }
            line(dateText, 0f, 0.85f, 0xFFFFFF)
            line(gameText, PANEL_Y + 4f, 1.7f, 0xFFFFFF)
            line(realText, PANEL_Y + PANEL_HEIGHT + 3f, 0.85f, 0xFFFFFF)
            g.pose().popPose()
        }
    }
}
