package com.wagyumon.client.townmap

import com.mojang.math.Axis
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.townmap.TownMapConfig
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.Minecraft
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

    private data class Badge(val line: String, val number: String, val color: Int)
    private val badges = stops.keys.associateWith { name ->
        config.railLines.mapNotNull { line ->
            line.numbers[name]?.let {
                Badge(line.prefix, it.toString().padStart(2, '0'), line.color.toInt(16) or 0xFF000000.toInt())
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
        val unit = (1.45f + zoom * .45f).coerceAtMost(2.8f)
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
                    if (n > 1) pose.scale(1f, .72f, 1f)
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

    private val ink = 0xFF182D41.toInt()
    private fun drawBadge(g: GuiGraphics, badge: Badge, x: Int, y: Int, r: Int, compact: Boolean) {
        val font = Minecraft.getInstance().font
        fun centered(value: String, cy: Float, size: Float, color: Int) {
            val text = DexDraw.bold(value)
            val width = font.width(text).coerceAtLeast(1)
            val scale = minOf(size, (r * 1.6f) / width)
            DexDraw.scaled(g, font, text, x + .5f - width * scale / 2, cy - 4 * scale, scale, color)
        }
        val c = badge.color
        val light = (c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114
        val foreground = if (light > 140000) ink else -1
        DexDraw.disc(g, x, y, r, c)
        if (compact) {
            centered(badge.line.ifBlank { badge.number }, y + .5f, r * .15f, foreground)
        } else {
            DexDraw.disc(g, x, y, r - 1, -1, clipTop = y)
            centered(badge.line.ifBlank { "•" }, y - r * .48f, r * .105f, foreground)
            centered(badge.number, y + r * .43f, r * .096f, ink)
        }
    }

    fun drawNumbers(g: GuiGraphics, zoom: Float, mx: Int, my: Int,
                    project: (TownNavigation.Target) -> Pair<Int, Int>?,
                    blocked: (Int, Int, Int, Int) -> Boolean): String? {
        boxes.clear()
        val font = Minecraft.getInstance().font
        val names = mutableListOf<Box>()
        for ((name, codes) in badges) {
            if (codes.isEmpty()) continue
            val (x, y) = project(stops.getValue(name)) ?: continue
            if (x !in 0 until g.guiWidth() || y !in 0 until g.guiHeight()) continue
            val compact = codes.size > 1 && zoom < 1.5f
            val r = if (compact) 4 else if (zoom < 1.5f) 6 else 7
            val pitch = 2 * r + 2
            val count = codes.size
            fun group(cols: Int): Box {
                val rows = (count + cols - 1) / cols
                val w = cols * pitch + 1
                val h = rows * pitch + 1
                return Box(name, x - w / 2, y - h / 2, w, h)
            }
            fun free(b: Box) = boxes.none { it.overlaps(b) } && !blocked(b.x, b.y, b.w, b.h)
            // Try both transfer orientations before moving the marker away from the tracks.
            val options = listOf(minOf(count, 5), 1, ceil(sqrt(count.toDouble())).toInt()).distinct()
                .map(::group).filter { max(it.w, it.h) <= pitch * 7 + 1 }
            val candidates = sequence {
                yieldAll(options)
                for (b in options) {
                    yield(b.copy(y = y + 3))
                    yield(b.copy(y = y - b.h - 3))
                    yield(b.copy(x = x + 3))
                    yield(b.copy(x = x - b.w - 3))
                }
            }
            val box = candidates.firstOrNull(::free) ?: candidates.firstOrNull { b -> boxes.none { it.overlaps(b) } }
                ?: options.first()
            boxes += box
            if (!box.contains(x.toDouble(), y.toDouble())) {
                val ax = x.coerceIn(box.x, box.x + box.w - 1)
                val ay = y.coerceIn(box.y, box.y + box.h - 1)
                g.fill(minOf(x, ax), minOf(y, ay), maxOf(x, ax) + 1, maxOf(y, ay) + 1, ink)
                DexDraw.disc(g, x, y, 2, ink)
                DexDraw.disc(g, x, y, 1, -1)
            }
            val cols = box.w / pitch
            val transfer = count > 1
            val hover = box.contains(mx.toDouble(), my.toDouble())
            val rim = if (hover) 0xFFFFCF55.toInt() else if (transfer) ink else -1
            DexDraw.roundRect(g, box.x - 1, box.y - 1, box.w + 2, box.h + 2, rim, r + 2f)
            DexDraw.roundRect(g, box.x, box.y, box.w, box.h, -1, r + 1f)
            codes.forEachIndexed { i, badge ->
                val rowSize = minOf(cols, count - i / cols * cols)
                val cx = box.x + (cols - rowSize) * pitch / 2 + i % cols * pitch + r + 1
                val cy = box.y + i / cols * pitch + r + 1
                drawBadge(g, badge, cx, cy, r, compact)
            }
        }
        if (zoom >= 1.5f) for (b in boxes) {
            val w = ceil(font.width(DexDraw.bold(b.name)) * .72f).toInt() + 4
            val right = Box(b.name, b.x + b.w + 3, b.y + b.h / 2 - 5, w, 10)
            val above = right.copy(x = b.x + (b.w - w) / 2, y = b.y - 13)
            val label = listOf(right, right.copy(x = b.x - w - 3), above, above.copy(y = b.y + b.h + 3))
                .firstOrNull { l -> boxes.none { it.overlaps(l) } && names.none { it.overlaps(l) } &&
                    !blocked(l.x, l.y, l.w, l.h) } ?: continue
            names += label
            DexDraw.outlined(g, font, label.name, label.x + 2f, label.y + 2f, .72f, ink, -1)
        }
        return stationAt(mx.toDouble(), my.toDouble())?.let { captions[it] }
    }
}
