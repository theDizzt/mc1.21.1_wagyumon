package com.wagyumon.client.townmap

import com.mojang.math.Axis
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.townmap.TownMapConfig
import net.minecraft.client.gui.GuiGraphics
import kotlin.math.atan2
import kotlin.math.hypot

internal class TownRailways(config: TownMapConfig) {
    private val stops = config.railStations.associate { station ->
        station.name to TownNavigation.Target(station.name, config.dimension, station.x + .5, station.z + .5)
    }
    private val captions = stops.keys.associateWith { name ->
        val routes = config.railLines.mapNotNull { line ->
            line.numbers[name]?.let { line.name + " " + line.prefix + it.toString().padStart(2, '0') }
        }
        (listOf(name) + routes).joinToString("\n")
    }
    // Canonical endpoints keep shared tracks parallel even when line directions differ.
    private val tracks = linkedMapOf<Pair<String, String>, MutableList<Int>>()
    init {
        for (line in config.railLines) {
            val stops = line.orderedStops()
            val route = if (line.loop && stops.size > 2) stops + stops.first() else stops
            val color = line.color.toInt(16) or 0xFF000000.toInt()
            for ((a, b) in route.zipWithNext()) {
                val key = if (a < b) a to b else b to a
                tracks.getOrPut(key) { mutableListOf() }.add(color)
            }
        }
    }

    fun draw(g: GuiGraphics, zoom: Float, mx: Int, my: Int,
             project: (TownNavigation.Target) -> Pair<Int, Int>?): String? {
        val points = stops.mapValues { project(it.value) }
        val unit = (zoom * .65f).coerceIn(.8f, 1.65f)
        val pose = g.pose()
        for ((edge, colors) in tracks) {
            val a = points[edge.first] ?: continue
            val b = points[edge.second] ?: continue
            val dx = (b.first - a.first).toFloat()
            val dy = (b.second - a.second).toFloat()
            val length = hypot(dx, dy)
            if (length < 1f) continue
            pose.pushPose()
            pose.translate(a.first + .5f, a.second + .5f, 0f)
            pose.mulPose(Axis.ZP.rotation(atan2(dy, dx)))
            pose.scale(length, unit * .5f, 1f)
            val n = colors.size
            g.fill(0, -n - 1, 1, n + 1, 0xEEFFFFFF.toInt())
            colors.forEachIndexed { i, color -> g.fill(0, i * 2 - n, 1, i * 2 - n + 2, color) }
            pose.popPose()
        }
        var hovered: String? = null
        var best = 26
        for ((name, point) in points) {
            val (x, y) = point ?: continue
            val radius = if (zoom >= 2f) 3 else 2
            DexDraw.disc(g, x, y, radius, 0xFF153650.toInt())
            DexDraw.disc(g, x, y, radius - 1, -1)
            val distance = (x - mx) * (x - mx) + (y - my) * (y - my)
            if (distance < best) {
                best = distance
                hovered = captions[name]
            }
        }
        return hovered
    }
}
