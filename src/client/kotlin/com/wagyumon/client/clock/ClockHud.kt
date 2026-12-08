package com.wagyumon.client.clock

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.clock.ClockPayload
import com.wagyumon.feature.clock.ClockTime
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.Util
import net.minecraft.client.Minecraft
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ClockHud {
    private var payload: ClockPayload? = null
    private var received = 0L
    private var zone = ZoneId.of("Asia/Seoul")
    private val realTime = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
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
            if (mc.level == null || mc.player == null || mc.options.hideGui || mc.screen != null) return@register
            val now = Instant.ofEpochMilli(p.epochMillis + (Util.getMillis() - received).coerceAtLeast(0)).atZone(zone)
            val ticks = ClockTime.dayTicks(now.toLocalTime().toNanoOfDay() / 1_000_000L, p.phaseMinutes)
            val minutes = ((ticks * 1440L / 24000L + 360L) % 1440L).toInt()
            val game = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
            val day = listOf("월", "화", "수", "목", "금", "토", "일")[now.dayOfWeek.value - 1]
            val date = String.format(Locale.ROOT, "'%02d. %d. %d. %s", now.year % 100, now.monthValue, now.dayOfMonth, day)
            val font = mc.font
            val width = maxOf(92f, font.width(date) * 0.8f + 14f)
            g.pose().pushPose()
            g.pose().translate(g.guiWidth() - width * p.scale - 8f, 8f, 0f)
            g.pose().scale(p.scale, p.scale, 1f)
            g.fill(0, 0, width.toInt(), 50, 0x70202B38)
            fun line(text: String, y: Float, scale: Float, color: Int) {
                g.pose().pushPose()
                g.pose().translate((width - font.width(text) * scale) / 2f, y, 0f)
                g.pose().scale(scale, scale, 1f)
                g.drawString(font, text, 0, 0, color, false)
                g.pose().popPose()
            }
            line(date, 6f, 0.8f, 0xCFD9E5)
            line(game, 18f, 1.65f, 0xFFFFFF)
            line(now.format(realTime), 38f, 0.8f, 0xCFD9E5)
            g.pose().popPose()
        }
    }
}
