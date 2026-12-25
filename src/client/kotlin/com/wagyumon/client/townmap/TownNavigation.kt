package com.wagyumon.client.townmap

import com.cobblemon.mod.common.client.CobblemonClient
import com.mojang.math.Axis
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.townmap.MapFacility
import com.wagyumon.feature.townmap.MapKind
import com.wagyumon.feature.townmap.MapPlace
import com.wagyumon.feature.townmap.TownMapConfig
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.RenderType
import net.minecraft.network.chat.Component
import kotlin.math.*

internal object TownNavigation {
    data class Target(val name: String, val dimension: String, val x: Double, val z: Double) {
        fun distance(): Double? {
            val player = Minecraft.getInstance().player ?: return null
            if (player.level().dimension().location().toString() != dimension) return null
            return hypot(x - player.x, z - player.z)
        }
        fun label() = name + " · " + (distance()?.let { "${it.roundToInt()}블록" } ?: "다른 차원")
    }

    enum class Icon(val color: Int, val rows: List<String>) {
        CENTER(0xFFE34C60.toInt(), listOf("00100","00100","11111","00100","00100")),
        SHOP(0xFF3285DA.toInt(), listOf("01110","10001","11111","10101","11111")),
        GYM(0xFFAF62CA.toInt(), listOf("11111","10101","01110","00100","01110")),
        TRAIN(0xFF336677.toInt(), listOf("11111","10001","11111","01010","10001")),
        PORT(0xFF138FAD.toInt(), listOf("00100","01110","00100","10101","01110")),
        OTHER(0xFF398768.toInt(), listOf("00100","00000","01100","00100","01110"));

        fun draw(g: GuiGraphics, x: Int, y: Int) {
            DexDraw.disc(g, x, y, 6, 0xFF162D43.toInt())
            DexDraw.disc(g, x, y, 5, color)
            rows.forEachIndexed { v, row -> row.forEachIndexed { u, bit ->
                if (bit == '1') g.fill(x + u - 2, y + v - 2, x + u - 1, y + v - 1, -1)
            } }
        }
    }

    data class Pin(val index: Int, val icon: Icon, val target: Target, val approximate: Boolean)
    var target: Target? = null
    var showFacilities = true

    fun point(c: TownMapConfig, name: String, u: Double, v: Double) =
        Target(name, c.dimension, c.minX + u * (c.maxX - c.minX), c.minZ + v * (c.maxZ - c.minZ))

    fun pins(c: TownMapConfig, places: List<MapPlace>): List<Pin> = buildList {
        places.forEachIndexed { index, place ->
            val list = place.facilities.split(',').map { MapFacility.parse(it) }.filter { it.name.isNotBlank() }.distinct().toMutableList()
            if (place.kind == MapKind.HARBOR.id && list.none { "항구" in it.name || "선착장" in it.name }) list.add(MapFacility("항구"))
            if (place.name.endsWith("역") && list.none { it.name.endsWith("역") }) list.add(MapFacility(place.name))
            for (facility in list) {
                val n = facility.name.replace(" ", "")
                val icon = when {
                    "센터" in n -> Icon.CENTER
                    "상점" in n || "마트" in n || "숍" in n -> Icon.SHOP
                    "체육관" in n || "스타디움" in n -> Icon.GYM
                    n.endsWith("역") || "전철" in n -> Icon.TRAIN
                    "항구" in n || "선착장" in n -> Icon.PORT
                    else -> Icon.OTHER
                }
                val label = if (place.name == facility.name) facility.name else place.name + " · " + facility.name
                val x = facility.x
                val z = facility.z
                val dest = if (x != null && z != null) Target(label, c.dimension, x + 0.5, z + 0.5)
                    else point(c, "$label (지역 마커)", place.x, place.y)
                add(Pin(index, icon, dest, x == null))
            }
        }
    }

    private fun drawDirection(g: GuiGraphics, angle: Float) {
        val pose = g.pose()
        pose.pushPose()
        pose.translate(10f, 9f, 0f)
        pose.mulPose(Axis.ZP.rotationDegrees(angle))
        val matrix = pose.last().pose()
        val buffer = g.bufferSource().getBuffer(RenderType.gui())
        fun point(x: Float, y: Float, color: Int) {
            buffer.addVertex(matrix, x, y, 0f).setColor(color)
        }
        // Two faces share the ridge from the tip to the recessed tail.
        val tip = 0xFFFFF6BD.toInt()
        val light = 0xFFFFDE72.toInt()
        val gold = 0xFFFFAC32.toInt()
        point(0f, -6.5f, tip)
        point(-5.25f, 5f, light)
        point(0f, 2.5f, light)
        point(0f, -6.5f, tip)
        point(0f, -6.5f, light)
        point(0f, 2.5f, gold)
        point(5.25f, 5f, gold)
        point(0f, -6.5f, light)
        pose.popPose()
    }

    fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> target = null }
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            val dest = target ?: return@register
            if (mc.screen == null && (dest.distance() ?: return@register) <= 6.0) {
                mc.player?.displayClientMessage(Component.literal(dest.name + " 근처에 도착했습니다."), true)
                target = null
            }
        }
        HudRenderCallback.EVENT.register { g, _ ->
            val dest = target ?: return@register
            val mc = Minecraft.getInstance()
            val player = mc.player ?: return@register
            if (mc.options.hideGui || mc.screen != null || CobblemonClient.battle != null || dest.distance() == null) return@register
            val angle = Math.toDegrees(atan2(player.x - dest.x, dest.z - player.z)).toFloat() - player.yRot
            val font = mc.font
            val text = DexDraw.bold(dest.label())
            val w = font.width(text) + 27
            val scale = min(1f, g.guiWidth() * 0.55f / w)
            val pose = g.pose()
            pose.pushPose()
            pose.translate((g.guiWidth() - w * scale) / 2, 6f, 0f)
            pose.scale(scale, scale, 1f)
            DexDraw.roundRect(g, 0, 0, w, 18, 0xE7152C42.toInt(), 6f)
            g.drawString(font, text, 20, 5, -1, false)
            drawDirection(g, angle)
            pose.popPose()
        }
    }
}
