package com.wagyumon.client.townmap

import com.mojang.blaze3d.platform.NativeImage
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.townmap.TownWeatherPayload
import com.wagyumon.feature.townmap.TownWeatherPayload.Companion.H
import com.wagyumon.feature.townmap.TownWeatherPayload.Companion.W
import com.wagyumon.feature.townmap.TownWeatherRequest
import com.wagyumon.feature.weather.WeatherType
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.texture.DynamicTexture
import java.util.UUID

internal class TownWeatherOverlay(private val token: UUID) {
    private val texture = Wagyumon.id("townmap/weather")
    private var state: TownWeatherPayload? = null
    private var wait = 0
    var enabled = false
        private set
    val world get() = state?.world
    fun local(region: String) = state?.places?.get(region)
    fun label(region: String) = local(region)?.label ?: world?.let { "월드 · ${it.label}" } ?: "확인 중"

    fun toggle() {
        enabled = !enabled
        if (enabled) poll() else release()
    }

    fun tick() {
        if (enabled && --wait <= 0) poll()
    }

    private fun poll() {
        wait = 40
        if (!WagyumonClientNetwork.send(TownWeatherRequest(token, state?.revision ?: -1))) enabled = false
    }

    fun release() {
        if (state != null) Minecraft.getInstance().textureManager.release(texture)
        state = null
        wait = 0
    }

    fun receive(packet: TownWeatherPayload) {
        if (!enabled || packet.token != token) return
        val image = NativeImage(W, H, true)
        for (i in packet.mask.indices) {
            val kind = WeatherType.entries.getOrNull(packet.mask[i].toInt() - 1) ?: continue
            val rgb = color(kind)
            val abgr = (rgb and 255 shl 16) or (rgb and 0xFF00) or (rgb ushr 16 and 255)
            image.setPixelRGBA(i % W, i / W, 0x60000000 or abgr)
        }
        Minecraft.getInstance().textureManager.register(texture, DynamicTexture(image))
        state = packet
    }

    fun tint(g: GuiGraphics, x: Int, y: Int, width: Int, height: Int) {
        if (state != null) g.blit(texture, x, y, width, height, 0f, 0f, W, H, W, H)
    }

    private fun color(type: WeatherType) = when (type) {
        WeatherType.CLEAR -> 0xFFE070
        WeatherType.RAIN -> 0x60B5FF
        WeatherType.THUNDER -> 0xC397FF
        WeatherType.SNOW -> 0xDDFAFF
        WeatherType.SANDSTORM -> 0xFFC16A
        WeatherType.FOG -> 0xCEDDE2
        WeatherType.HEAT -> 0xFF7849
        WeatherType.ASH -> 0xB6A5BA
    }

    fun badge(g: GuiGraphics, x: Int, y: Int, type: WeatherType, ticks: Int) {
        val flash = type == WeatherType.THUNDER && ticks % 60 in 0..3
        val ink = if (flash) -1 else color(type) or 0xFF000000.toInt()
        DexDraw.disc(g, x, y, 7, ink)
        DexDraw.disc(g, x, y, 6, 0xFF1D3046.toInt())
        fun bar(u: Int, v: Int, w: Int = 1, h: Int = 1) = g.fill(x + u, y + v, x + u + w, y + v + h, ink)
        when (type) {
            WeatherType.CLEAR -> {
                DexDraw.disc(g, x, y, 2, ink)
                for (i in listOf(-4, 4)) { bar(i, 0); bar(0, i) }
            }
            WeatherType.RAIN, WeatherType.ASH -> {
                bar(-4, -2, 9, 2); bar(-2, -3, 5)
                for (i in -3..3 step 3) {
                    if (type == WeatherType.RAIN) bar(i, 1, 1, 3)
                    else bar(i, 1 + ((ticks / 6 + i + 4) % 4))
                }
            }
            WeatherType.THUNDER -> {
                bar(0, -4, 3); bar(-1, -3, 3); bar(-2, -2, 3); bar(-3, -1, 6, 2)
                bar(0, 1, 3); bar(-1, 2, 3); bar(-2, 3, 3); bar(-2, 4)
            }
            WeatherType.SNOW -> {
                bar(-4, 0, 9); bar(0, -4, 1, 9)
                for (i in -3..3) { bar(i, i); bar(i, -i) }
            }
            WeatherType.HEAT -> for (i in -3..3 step 3) {
                bar(i, -3, 1, 2); bar(i - 1, -1, 1, 3); bar(i, 2, 1, 2)
            }
            WeatherType.FOG, WeatherType.SANDSTORM -> {
                bar(-3, -2, 6); bar(-4, 0, 9); bar(-2, 2, 6)
                if (type == WeatherType.SANDSTORM) { bar(2, -3); bar(3, 3) }
            }
        }
    }
}
