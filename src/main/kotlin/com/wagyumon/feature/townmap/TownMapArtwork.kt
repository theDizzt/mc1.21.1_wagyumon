package com.wagyumon.feature.townmap

import com.wagyumon.feature.region.RegionDefinition
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/** Render region footprints on the server so the normal cached PNG transfer can be reused. */
object TownMapArtwork {
    private const val OCEAN = 0x7CC6E6
    private const val COAST = 0x5DAE45
    private const val GRASS = 0x8FD35C
    /** Final pixels per map cell: the map is drawn on a coarse grid and scaled up for the pixel-art look. */
    private const val CELL = 6
    private const val COLUMNS = 128

    fun kind(region: RegionDefinition): MapKind {
        val explicit = region.properties.get("mapType")?.takeIf { it.isJsonPrimitive }?.asString
        if (explicit != null) return when (explicit) {
            "town", "city" -> MapKind.TOWN
            "mountain" -> MapKind.MOUNTAIN
            "forest" -> MapKind.FOREST
            "route", "wild" -> MapKind.ROUTE
            "landmark" -> MapKind.LANDMARK
            else -> error("${region.id}: 알 수 없는 mapType: $explicit")
        }
        return MapKind.guess(region.name)
    }

    private fun drawn(map: TownMapConfig, regions: List<RegionDefinition>) = regions.filter {
        it.dimension == map.dimension && it.shapes.isNotEmpty() &&
            it.properties.get("placeholder")?.takeIf { p -> p.isJsonPrimitive }?.asBoolean != true
    }

    private fun corners(shape: com.wagyumon.feature.region.RegionShape): List<List<Double>> =
        if (shape.type == "cuboid") listOf(
            listOf(shape.min[0], shape.min[2]), listOf(shape.max[0], shape.min[2]),
            listOf(shape.max[0], shape.max[2]), listOf(shape.min[0], shape.max[2])
        ) else shape.points

    /**
     * Without a background image the configured bounds only frame the drawing, so shrink them to the drawn
     * regions (plus sea around them, 4:3) and move written place positions so they keep their world spot.
     */
    fun fit(map: TownMapConfig, regions: List<RegionDefinition>): TownMapConfig {
        val points = drawn(map, regions).flatMap { r -> r.shapes.flatMap { corners(it) } }
            .filter { it.size >= 2 && it[0].isFinite() && it[1].isFinite() }
        if (points.isEmpty()) return map
        var minX = points.minOf { it[0] }; var maxX = points.maxOf { it[0] }
        var minZ = points.minOf { it[1] }; var maxZ = points.maxOf { it[1] }
        val pad = maxOf(48.0, (maxX - minX) * 0.12, (maxZ - minZ) * 0.12)
        minX -= pad; maxX += pad; minZ -= pad; maxZ += pad
        val w = maxX - minX; val h = maxZ - minZ
        if (w / h < 4.0 / 3) { val extra = (h * 4 / 3 - w) / 2; minX -= extra; maxX += extra }
        else { val extra = (w * 3 / 4 - h) / 2; minZ -= extra; maxZ += extra }
        val places = map.places.map { place ->
            val wx = map.minX + place.x * (map.maxX - map.minX); val wz = map.minZ + place.y * (map.maxZ - map.minZ)
            place.copy(x = ((wx - minX) / (maxX - minX)).coerceIn(0.0, 1.0), y = ((wz - minZ) / (maxZ - minZ)).coerceIn(0.0, 1.0))
        }
        return map.copy(minX = minX, maxX = maxX, minZ = minZ, maxZ = maxZ, places = places)
    }

    fun render(map: TownMapConfig, regions: List<RegionDefinition>, background: ByteArray): ByteArray {
        val canvas = if (background.isNotEmpty()) overlay(map, regions, background) else pixelMap(map, regions)
        try {
            return ByteArrayOutputStream().use { output ->
                check(ImageIO.write(canvas, "png", output))
                output.toByteArray().also { require(it.size <= MAP_IMAGE_LIMIT) { "구역 합성 지도 최대 4 MiB" } }
            }
        } finally { canvas.flush() }
    }

    private fun path(map: TownMapConfig, points: List<List<Double>>, width: Double, height: Double) = Path2D.Double().apply {
        points.forEachIndexed { index, point ->
            val x = (point[0] - map.minX) / (map.maxX - map.minX) * width
            val y = (point[1] - map.minZ) / (map.maxZ - map.minZ) * height
            if (index == 0) moveTo(x, y) else lineTo(x, y)
        }
        closePath()
    }

    /** map.png given: the admin's art is the land, only region outlines are drawn on top. */
    private fun overlay(map: TownMapConfig, regions: List<RegionDefinition>, background: ByteArray): BufferedImage {
        val canvas = ImageIO.read(ByteArrayInputStream(background)) ?: error("지도 PNG를 읽을 수 없습니다.")
        val g = canvas.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.stroke = BasicStroke((canvas.width / 512f).coerceAtLeast(1f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            drawn(map, regions).sortedBy { it.priority }.forEach { region ->
                val color = Color(kind(region).color)
                region.shapes.forEach { shape ->
                    val p = path(map, corners(shape), canvas.width.toDouble(), canvas.height.toDouble())
                    g.color = color; g.fill(p); g.color = color.darker(); g.draw(p)
                }
            }
        } finally { g.dispose() }
        return canvas
    }

    /** Town-map style: sea with a tile grid, an island grown around the regions, terrain and yellow roads. */
    private fun pixelMap(map: TownMapConfig, regions: List<RegionDefinition>): BufferedImage {
        val cols = COLUMNS
        val rows = (cols * (map.maxZ - map.minZ) / (map.maxX - map.minX)).roundToInt().coerceIn(8, 2048 / CELL)
        val low = BufferedImage(cols, rows, BufferedImage.TYPE_INT_ARGB)
        val shown = drawn(map, regions)
        val g = low.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
            g.color = Color(OCEAN); g.fillRect(0, 0, cols, rows)
            val paths = shown.associateWith { r -> r.shapes.map { path(map, corners(it), cols.toDouble(), rows.toDouble()) } }
            // The island: every region grown by a few cells, with a darker coast ring.
            fun grow(width: Float, color: Int) {
                g.color = Color(color); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                paths.values.flatten().forEach { g.fill(it); g.draw(it) }
            }
            grow(9f, COAST); grow(6f, GRASS)
            val order = listOf(MapKind.ROUTE, MapKind.LANDMARK, MapKind.FOREST, MapKind.MOUNTAIN, MapKind.TOWN)
            shown.sortedWith(compareBy({ it.priority }, { order.indexOf(kind(it)) })).forEach { region ->
                val kind = kind(region)
                paths.getValue(region).forEach { p -> terrain(g, kind, p) }
            }
            roads(g, shown, paths)
            // Towns sit on top of the roads that lead into them.
            shown.filter { kind(it) == MapKind.TOWN }.sortedBy { it.priority }
                .forEach { region -> paths.getValue(region).forEach { p -> terrain(g, MapKind.TOWN, p) } }
        } finally { g.dispose() }
        val canvas = BufferedImage(cols * CELL, rows * CELL, BufferedImage.TYPE_INT_ARGB)
        val out = canvas.createGraphics()
        try {
            out.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
            out.drawImage(low, 0, 0, canvas.width, canvas.height, null)
            // Faint tile grid, like the reference town maps.
            out.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.12f)
            out.color = Color.WHITE
            for (x in 0 until cols) out.fillRect(x * CELL, 0, 1, canvas.height)
            for (y in 0 until rows) out.fillRect(0, y * CELL, canvas.width, 1)
        } finally { out.dispose(); low.flush() }
        return canvas
    }

    /**
     * Yellow roads between touching areas, drawn only inside the two areas they join: an L from one centre
     * to the other. Wild zones link to their neighbours, and towns link to towns.
     */
    private fun roads(g: Graphics2D, shown: List<RegionDefinition>, paths: Map<RegionDefinition, List<Path2D>>) {
        val boxes = shown.associateWith { r -> paths.getValue(r).map { it.bounds2D }.reduce { a, b -> a.createUnion(b) } }
        val candidates = mutableListOf<Pair<RegionDefinition, RegionDefinition>>()
        shown.forEachIndexed { i, a ->
            shown.drop(i + 1).forEach { b ->
                val ka = kind(a); val kb = kind(b)
                val linked = ka == MapKind.ROUTE || kb == MapKind.ROUTE || (ka == MapKind.TOWN && kb == MapKind.TOWN)
                val near = boxes.getValue(a).bounds.apply { grow(2, 2) }.intersects(boxes.getValue(b))
                if (linked && near) candidates += a to b
            }
        }
        // Shortest links first, skipping any that would close a loop: a tree of roads instead of a tangle.
        val group = shown.associateWith { it }.toMutableMap()
        fun root(r: RegionDefinition): RegionDefinition { var c = r; while (group.getValue(c) !== c) c = group.getValue(c); return c }
        val links = candidates.sortedBy { (a, b) ->
            val ca = boxes.getValue(a); val cb = boxes.getValue(b)
            kotlin.math.abs(ca.centerX - cb.centerX) + kotlin.math.abs(ca.centerY - cb.centerY)
        }.filter { (a, b) -> val ra = root(a); val rb = root(b); if (ra === rb) false else { group[ra] = rb; true } }
        val saved = g.clip
        for ((width, color) in listOf(5f to 0xC9952E, 3f to MapKind.ROUTE.color)) {
            g.color = Color(color)
            g.stroke = BasicStroke(width, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER)
            links.forEach { (a, b) ->
                val ca = boxes.getValue(a); val cb = boxes.getValue(b)
                val area = java.awt.geom.Area()
                (paths.getValue(a) + paths.getValue(b)).forEach { p ->
                    val grown = BasicStroke(4f).createStrokedShape(p)
                    area.add(java.awt.geom.Area(p)); area.add(java.awt.geom.Area(grown))
                }
                g.clip = area
                val road = Path2D.Double().apply {
                    moveTo(ca.centerX, ca.centerY); lineTo(cb.centerX, ca.centerY); lineTo(cb.centerX, cb.centerY)
                }
                g.draw(road)
                g.clip = saved
            }
        }
    }

    private fun terrain(g: Graphics2D, kind: MapKind, p: Path2D) {
        when (kind) {
            MapKind.ROUTE -> {
                // Wild zones are tall grass; the yellow roads run through them.
                g.color = Color(0x66B044); g.stroke = BasicStroke(1f); g.fill(p); g.draw(p)
                g.color = Color(0x7CC653); g.fill(p)
                val saved = g.clip
                g.clip(p)
                g.color = Color(0x6BB548)
                val b = p.bounds
                for (y in b.y..b.y + b.height step 2) for (x in b.x + (y / 2 % 2)..b.x + b.width step 2) g.fillRect(x, y, 1, 1)
                g.clip = saved
            }
            MapKind.MOUNTAIN -> {
                g.color = Color(0x7A4A26); g.stroke = BasicStroke(2f); g.fill(p); g.draw(p)
                g.color = Color(kind.color); g.fill(p)
            }
            MapKind.FOREST -> {
                g.color = Color(0x2F7A30); g.stroke = BasicStroke(2f); g.fill(p); g.draw(p)
                g.color = Color(kind.color); g.fill(p)
            }
            MapKind.TOWN -> {
                g.color = Color(0xB9A777); g.stroke = BasicStroke(1f); g.fill(p); g.draw(p)
                g.color = Color(0xEDE3BF); g.fill(p)
            }
            MapKind.LANDMARK -> {
                g.color = Color(0x78C24A); g.stroke = BasicStroke(1f); g.fill(p); g.draw(p)
                g.color = Color(0xA6DD72); g.fill(p)
            }
        }
    }
}
