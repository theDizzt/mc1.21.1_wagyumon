package com.wagyumon.client.townmap

import com.mojang.math.Axis
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.townmap.TownMapConfig
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import kotlin.math.*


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

    private data class Badge(val code: String, val color: Int)
    private val badges = stops.keys.associateWith { name ->
        config.railLines.mapNotNull { line ->
            line.numbers[name]?.let {
                Badge(line.prefix + it.toString().padStart(2, '0'), line.color.toInt(16) or 0xFF000000.toInt())
            }
        }
    }
    fun replaces(pin: TownNavigation.Pin): Boolean {
        if (pin.icon != TownNavigation.Icon.TRAIN) return false
        val name = pin.target.name.substringAfterLast(" · ").removeSuffix(" (지역 마커)")
        return !badges[name].isNullOrEmpty() || stops.any { (station, target) ->
            target.x == pin.target.x && target.z == pin.target.z && !badges[station].isNullOrEmpty()
        }
    }

    private data class Box(val name: String, val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Double, my: Double) = mx >= x && mx < x + w && my >= y && my < y + h
        fun overlaps(other: Box) = x < other.x + other.w + 1 && x + w + 1 > other.x &&
            y < other.y + other.h + 1 && y + h + 1 > other.y
    }
    private val boxes = mutableListOf<Box>()
    private fun stationAt(mx: Double, my: Double) = boxes.lastOrNull { it.contains(mx, my) }?.name
    fun targetAt(mx: Double, my: Double) = stationAt(mx, my)?.let { stops[it] }

    // Ease into the diagonal between the two straight approaches. Each shared
    // segment uses the same direction and lane order throughout the bend.
    fun drawTracks(g: GuiGraphics, zoom: Float, project: (TownNavigation.Target) -> Pair<Int, Int>?) {
        val points = stops.mapValues { project(it.value) }
        val unit = (zoom * .85f).coerceIn(1.15f, 2f)
        val pose = g.pose()
        for ((edge, colors) in tracks) {
            val a = points[edge.first] ?: continue
            val b = points[edge.second] ?: continue
            val dx = (b.first - a.first).toFloat()
            val dy = (b.second - a.second).toFloat()
            val horizontal = abs(dx) >= abs(dy)
            val major = max(abs(dx), abs(dy))
            val minor = min(abs(dx), abs(dy))
            if (major < 1f) continue
            val bend = (minor / major * 1.35f).coerceIn(.25f, 1f)
            val steps = if (minor < 2f) 1 else (minor / 3).roundToInt().coerceIn(8, 32)
            var x = a.first + .5f
            var y = a.second + .5f
            for (i in 0..steps + 1) {
                val t = min(i, steps).toFloat() / steps
                val along = if (i > steps) 1f else .5f + (t - .5f) * bend
                val across = t * t * (3 - 2 * t)
                val nx = a.first + .5f + dx * (if (horizontal) along else across)
                val ny = a.second + .5f + dy * (if (horizontal) across else along)
                val length = hypot(nx - x, ny - y)
                if (length > .01f) {
                    pose.pushPose()
                    pose.translate(x, y, 0f)
                    pose.mulPose(Axis.ZP.rotation(atan2(ny - y, nx - x)))
                    pose.translate(-.35f, 0f, 0f)
                    pose.scale(length + .7f, unit * .5f, 1f)
                    val n = colors.size
                    g.fill(0, -n - 1, 1, n + 1, -1)
                    colors.forEachIndexed { lane, color ->
                        g.fill(0, lane * 2 - n, 1, lane * 2 - n + 2, color)
                    }
                    pose.popPose()
                }
                x = nx
                y = ny
            }
        }
    }

    fun drawNumbers(g: GuiGraphics, zoom: Float, mx: Int, my: Int,
                    project: (TownNavigation.Target) -> Pair<Int, Int>?): String? {
        boxes.clear()
        val font = Minecraft.getInstance().font
        val scale = (.52f + zoom * .08f).coerceAtMost(.85f)
        val h = ceil(font.lineHeight * scale).toInt() + 3
        for ((name, codes) in badges) {
            if (codes.isEmpty()) continue
            val (x, y) = project(stops.getValue(name)) ?: continue
            val w = ceil(codes.maxOf { font.width(it.code) } * scale).toInt() + 5
            val cols = minOf(2, codes.size)
            val rows = (codes.size + cols - 1) / cols
            val bw = cols * (w + 1) - 1
            val bh = rows * (h + 1) - 1
            val center = Box(name, x - bw / 2, y - bh / 2, bw, bh)
            val box = sequenceOf(center, center.copy(y = y - bh - 4), center.copy(y = y + 4),
                center.copy(x = x + 4), center.copy(x = x - bw - 4))
                .firstOrNull { candidate -> boxes.none { candidate.overlaps(it) } } ?: center
            boxes += box
            if (box != center) {
                DexDraw.disc(g, x, y, 2, -1)
                DexDraw.disc(g, x, y, 1, codes.first().color)
            }
            codes.forEachIndexed { i, badge ->
                val bx = box.x + i % cols * (w + 1)
                val by = box.y + i / cols * (h + 1)
                DexDraw.roundRect(g, bx - 1, by - 1, w + 2, h + 2, -1, 3.5f)
                DexDraw.roundRect(g, bx, by, w, h, badge.color, 2.5f)
                val c = badge.color
                val light = (c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114
                DexDraw.scaled(g, font, Component.literal(badge.code), bx + (w - font.width(badge.code) * scale) / 2,
                    by + (h - 8 * scale) / 2, scale, if (light >= 136000) 0xFF102235.toInt() else -1)
            }
        }
        return stationAt(mx.toDouble(), my.toDouble())?.let { captions[it] }
    }
}
