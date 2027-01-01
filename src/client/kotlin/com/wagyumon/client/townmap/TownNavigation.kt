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

    enum class Icon(val color: Int) {
        CENTER(0xFFDA405C.toInt()), SHOP(0xFF2879CF.toInt()), GYM(0xFF9552C2.toInt()),
        TRAIN(0xFF305F79.toInt()), PORT(0xFF007F9A.toInt()), OTHER(0xFF268261.toInt());

        fun draw(g: GuiGraphics, x: Int, y: Int) {
            DexDraw.disc(g, x, y, 6, -1)
            DexDraw.disc(g, x, y, 5, color)
            val pose = g.pose()
            pose.pushPose()
            pose.translate(x + .5f, y + .5f, 0f)
            pose.scale(.32f, .32f, 1f)
            fun box(l: Int, t: Int, w: Int, h: Int, radius: Float, fill: Int = -1) =
                DexDraw.roundRect(g, l, t, w, h, fill, radius)
            fun dot(cx: Int, cy: Int, radius: Int, fill: Int = -1) =
                DexDraw.disc(g, cx, cy, radius, fill)
            fun branch(cx: Int, cy: Int, angle: Float, length: Int) {
                pose.pushPose()
                pose.translate(cx.toFloat(), cy.toFloat(), 0f)
                pose.mulPose(Axis.ZP.rotationDegrees(angle))
                box(-1, -2, length + 2, 4, 2f)
                pose.popPose()
            }
            when (this) {
                CENTER -> {
                    box(-11, -3, 22, 6, 2f)
                    box(-3, -11, 6, 22, 2f)
                }
                SHOP -> {
                    box(-9, -5, 18, 15, 3f)
                    box(-6, -11, 12, 12, 6f)
                    box(-3, -8, 6, 6, 3f, color)
                }
                GYM -> {
                    for (side in listOf(-1, 1)) {
                        dot(side * 7, -4, 5)
                        dot(side * 7, -4, 2, color)
                    }
                    box(-7, -10, 14, 13, 5f)
                    box(-2, 0, 4, 9, 2f)
                    box(-7, 7, 14, 4, 2f)
                }
                TRAIN -> {
                    branch(-4, 5, 128f, 7)
                    branch(4, 5, 52f, 7)
                    box(-9, -11, 18, 18, 5f)
                    box(-6, -8, 12, 7, 2f, color)
                    dot(-5, 2, 1, color)
                    dot(4, 2, 1, color)
                }
                PORT -> {
                    dot(0, -7, 4)
                    dot(0, -7, 1, color)
                    box(-2, -4, 4, 14, 2f)
                    box(-7, -2, 14, 3, 1.5f)
                    branch(0, 9, -145f, 12)
                    branch(0, 9, -35f, 12)
                }
                OTHER -> {
                    dot(0, -7, 2)
                    box(-2, -2, 5, 12, 2f)
                    box(-5, 7, 11, 3, 1.5f)
                }
            }
            pose.popPose()
        }
    }

    data class Pin(val index: Int, val icon: Icon, val target: Target, val approximate: Boolean)
    var target: Target? = null
    var showFacilities = true
    var showRailways = false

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
        PersonalMarkers.register()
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
