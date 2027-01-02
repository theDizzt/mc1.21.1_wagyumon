package com.wagyumon.client.townmap

import net.minecraft.client.renderer.RenderType
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.townmap.TownMapConfig
import com.wagyumon.feature.station.StationLine
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.Minecraft
import kotlin.math.*


internal class TownRailways(config: TownMapConfig) {
    private val orderedLines = config.railLines.sortedBy { StationLine.order(it.prefix, it.name) }
    private val stops = config.railStations.associate { station ->
        station.name to TownNavigation.Target(station.name, config.dimension, station.x + .5, station.z + .5)
    }
    private val captions = stops.keys.associateWith { name ->
        val routes = orderedLines.mapNotNull { line ->
            line.numbers[name]?.let { line.name + " " + line.prefix + it.toString().padStart(2, '0') }
        }
        (listOf(name) + routes).joinToString("\n")
    }
    // Keep the first route’s travel direction instead of sorting endpoints by station name.
    private val tracks = linkedMapOf<Pair<String, String>, MutableList<Int>>()
    private val continuations = mutableMapOf<Pair<String, String>, MutableList<String>>()
    init {
        for (line in orderedLines) {
            val stops = line.orderedStops()
            val route = if (line.loop && stops.size > 2) stops + stops.first() else stops
            // Record both directions so reversing a shared edge keeps the same curve.
            val path = if (route.size > stops.size) listOf(stops.last()) + route else route
            for ((prev, station, next) in path.windowed(3)) {
                continuations.getOrPut(station to next) { mutableListOf() }.add(prev)
                continuations.getOrPut(station to prev) { mutableListOf() }.add(next)
            }
            val color = line.color.toInt(16) or 0xFF000000.toInt()
            for ((a, b) in route.zipWithNext()) {
                val key = if ((b to a) in tracks) b to a else a to b
                tracks.getOrPut(key) { mutableListOf() }.add(color)
            }
        }
    }

    // A joining route can be listed first and travel in the opposite direction.
    // Orient each shared corridor once, starting at its widest section.
    private val corridors = buildList<Pair<Pair<String, String>, List<Int>>> {
        val seen = mutableSetOf<Pair<String, String>>()
        val queue = ArrayDeque<Pair<String, String>>()
        for (seed in tracks.keys.sortedByDescending { tracks.getValue(it).size }) {
            queue.addLast(seed)
            while (queue.isNotEmpty()) {
                val edge = queue.removeFirst()
                val (a, b) = edge
                val key = if (edge in tracks) edge else b to a
                if (!seen.add(key)) continue
                val lanes = tracks.getValue(key)
                add(edge to lanes)
                if (lanes.size < 2) continue
                fun extend(station: String, other: String, forward: Boolean) {
                    val neighbors = continuations[station to other] ?: return
                    for ((next, count) in neighbors.groupingBy { it }.eachCount()) {
                        if (count >= 2) queue.addLast(if (forward) station to next else next to station)
                    }
                }
                extend(b, a, true)
                extend(a, b, false)
            }
        }
    }.sortedBy { it.second.size }

    private data class Badge(val line: String, val number: String, val color: Int)
    private val badges = stops.keys.associateWith { name ->
        orderedLines.mapNotNull { line ->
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

    // At a fork, keep the largest group of through lines on the same tangent.
    private val through = continuations.mapValues { (_, choices) ->
        choices.groupingBy { it }.eachCount().maxBy { it.value }.key
    }

    fun drawTracks(g: GuiGraphics, zoom: Float, project: (TownNavigation.Target) -> Pair<Int, Int>?) {
        val points = stops.mapValues { project(it.value) }
        val unit = (1.45f + zoom * .45f).coerceAtMost(2.8f)
        val matrix = g.pose().last().pose()
        val out = g.bufferSource().getBuffer(RenderType.gui())
        // Bisect the incoming and outgoing directions. Limit the handle by both
        // spans so a long express segment cannot pull a short bend out of shape.
        fun handle(from: String, dest: String, dx: Float, dy: Float, span: Float): Pair<Float, Float> {
            val at = points[from] ?: return dx / 3f to dy / 3f
            val prev = through[from to dest]?.let { points[it] } ?: return dx / 3f to dy / 3f
            val px = (at.first - prev.first).toFloat()
            val py = (at.second - prev.second).toFloat()
            val before = hypot(px, py)
            if (before < 1f) return dx / 3f to dy / 3f
            val tx = px / before + dx / span
            val ty = py / before + dy / span
            val scale = min(span * .38f, before * .5f) / max(1f, hypot(tx, ty))
            return tx * scale to ty * scale
        }
        for ((edge, colors) in corridors) {
            val a = points[edge.first] ?: continue
            val b = points[edge.second] ?: continue
            val dx = (b.first - a.first).toFloat()
            val dy = (b.second - a.second).toFloat()
            val span = hypot(dx, dy)
            if (span < 1f) continue
            val (ax, ay) = handle(edge.first, edge.second, dx, dy, span)
            val (bx, by) = handle(edge.second, edge.first, -dx, -dy, span)
            val bend = max(abs(ax * dy - ay * dx), abs(bx * dy - by * dx)) / span
            val steps = if (bend < .25f) 1 else ceil(4f * sqrt(bend)).toInt().coerceIn(8, 48)
            var x = a.first + .5f
            var y = a.second + .5f
            val n = colors.size
            val half = unit * (if (n > 1) .36f else .5f)
            var normX = 0f
            var normY = 0f
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val u = 1f - t
                val along = t * t * (3f - 2f * t)
                val start = 3f * u * u * t
                val end = 3f * u * t * t
                val nx = a.first + .5f + dx * along + ax * start + bx * end
                val ny = a.second + .5f + dy * along + ay * start + by * end
                // Adjacent strips share the exact same vertices on the curve normal.
                val vx = 3 * (u * u * ax + 2 * u * t * (dx + bx - ax) - t * t * bx)
                val vy = 3 * (u * u * ay + 2 * u * t * (dy + by - ay) - t * t * by)
                val length = hypot(vx, vy)
                val nextX = if (length > .01f) -vy / length else -dy / span
                val nextY = if (length > .01f) vx / length else dx / span
                if (i == 1) {
                    val initial = hypot(ax, ay)
                    normX = if (initial > .01f) -ay / initial else -dy / span
                    normY = if (initial > .01f) ax / initial else dx / span
                }
                fun strip(lo: Float, hi: Float, color: Int) {
                    out.addVertex(matrix, x + normX * lo, y + normY * lo, 0f).setColor(color)
                    out.addVertex(matrix, x + normX * hi, y + normY * hi, 0f).setColor(color)
                    out.addVertex(matrix, nx + nextX * hi, ny + nextY * hi, 0f).setColor(color)
                    out.addVertex(matrix, nx + nextX * lo, ny + nextY * lo, 0f).setColor(color)
                }
                strip(-(n + 1) * half, -n * half, -1)
                colors.forEachIndexed { lane, color ->
                    strip((lane * 2 - n) * half, (lane * 2 - n + 2) * half, color)
                }
                strip(n * half, (n + 1) * half, -1)
                normX = nextX
                normY = nextY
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
                    dotsOnly: Boolean,
                    blocked: (Int, Int, Int, Int) -> Boolean): String? {
        boxes.clear()
        val font = Minecraft.getInstance().font
        val names = mutableListOf<Box>()
        for ((name, codes) in badges) {
            if (codes.isEmpty()) continue
            val (x, y) = project(stops.getValue(name)) ?: continue
            if (x !in 0 until g.guiWidth() || y !in 0 until g.guiHeight()) continue
            val compact = codes.size > 1 && zoom < 1.5f
            val r = when {
                dotsOnly -> 2
                compact -> 4
                zoom < 1.5f -> 6
                else -> 7
            }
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
                if (dotsOnly) DexDraw.disc(g, cx, cy, r, badge.color)
                else drawBadge(g, badge, cx, cy, r, compact)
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
