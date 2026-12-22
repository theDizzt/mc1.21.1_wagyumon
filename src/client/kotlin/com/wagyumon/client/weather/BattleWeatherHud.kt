package com.wagyumon.client.weather

import com.cobblemon.mod.common.client.CobblemonClient
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.weather.BattleWeatherPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics

object BattleWeatherHud {
    private enum class Icon { RAIN, SUN, SNOW, WIND, ASH, HEAT }
    private data class Badge(val name: String, val color: Int, val icon: Icon)
    private val badges = mapOf(
        "raindance" to Badge("비", 0x79CAFF, Icon.RAIN),
        "primordialsea" to Badge("폭우", 0x689CFF, Icon.RAIN),
        "sunnyday" to Badge("쾌청", 0xFFDC76, Icon.SUN),
        "desolateland" to Badge("강한 햇살", 0xFF9D54, Icon.SUN),
        "hail" to Badge("싸라기눈", 0xACE8FF, Icon.SNOW),
        "snow" to Badge("눈", 0xDCFAFF, Icon.SNOW),
        "sandstorm" to Badge("모래바람", 0xF1C889, Icon.WIND),
        "deltastream" to Badge("강풍", 0x79F0CE, Icon.WIND),
        "wagyuheat" to Badge("열기", 0xFF935B, Icon.HEAT),
        "wagyuash" to Badge("화산재", 0xD9C2CF, Icon.ASH)
    )
    private var current: BattleWeatherPayload? = null

    fun register() {
        WagyumonClientNetwork.receive(BattleWeatherPayload.TYPE) { data, _ -> current = data }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> current = null }
        HudRenderCallback.EVENT.register { g, _ -> draw(g) }
    }

    private fun draw(g: GuiGraphics) {
        val data = current ?: return
        if (data.weather.isEmpty() || CobblemonClient.battle?.battleId != data.battle) return
        val mc = Minecraft.getInstance()
        if (mc.options.hideGui || mc.player == null) return
        val badge = badges[data.weather] ?: Badge(data.weather.take(16), 0xC7DBEE, Icon.WIND)
        val color = if (data.suppressed) 0xFFACB8C4.toInt() else badge.color or 0xFF000000.toInt()
        val label = DexDraw.bold(badge.name + if (data.suppressed) " · 효과 무효" else "")
        val width = mc.font.width(label) + 27
        val left = (g.guiWidth() - width) / 2
        val top = 7
        DexDraw.roundRect(g, left, top, width, 17, 0xE6112033.toInt(), 5f)
        DexDraw.roundRect(g, left + 4, top + 15, width - 8, 1, color, 0f)
        icon(g, left + 5, top + 4, badge.icon, color)
        g.drawString(mc.font, label, left + 19, top + 5, if (data.suppressed) color else -1, false)
    }

    private fun icon(g: GuiGraphics, x: Int, y: Int, icon: Icon, color: Int) {
        fun line(u: Int, v: Int, w: Int = 1, h: Int = 1) = g.fill(x + u, y + v, x + u + w, y + v + h, color)
        when (icon) {
            Icon.RAIN, Icon.ASH -> {
                line(1, 2, 7, 3); line(3, 1, 3); line(0, 3, 9)
                if (icon == Icon.RAIN) for (u in 1..7 step 3) line(u, 6, 1, 2)
                else { line(1, 6); line(3, 8); line(5, 6); line(7, 7) }
            }
            Icon.SUN, Icon.SNOW -> {
                if (icon == Icon.SUN) DexDraw.disc(g, x + 4, y + 4, 2, color)
                else { line(1, 4, 7); line(4, 1, 1, 7) }
                for (i in 0..8 step 8) { line(i, 4); line(4, i) }
                for (i in if (icon == Icon.SNOW) 1..3 else 3..3) {
                    line(4 - i, 4 - i); line(4 + i, 4 - i); line(4 - i, 4 + i); line(4 + i, 4 + i)
                }
            }
            Icon.WIND -> {
                line(1, 2, 6); line(6, 1); line(0, 4, 9); line(8, 3)
                line(2, 6, 5); line(6, 7)
            }
            Icon.HEAT -> for (u in 0..6 step 3) {
                line(u + 1, 1, 1, 2); line(u, 3, 1, 3); line(u + 1, 6, 1, 2)
            }
        }
    }
}
