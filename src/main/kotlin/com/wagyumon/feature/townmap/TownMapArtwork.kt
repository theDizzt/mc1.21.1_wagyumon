package com.wagyumon.feature.townmap

import com.wagyumon.feature.region.RegionDefinition
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Area
import java.awt.geom.Rectangle2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/** Render region footprints on the server so the normal cached PNG transfer can be reused. */
object TownMapArtwork {
    private const val OCEAN = 0x7CC6E6
    private const val COAST = 0x68AC83
    private const val GRASS = 0xACDB99
    private const val SHALLOW = 0xB6E7ED
    private const val WAVE = 0xB8E4F5
    /** Final pixels per map cell: the map is drawn on a coarse grid and scaled up for the pixel-art look. */
    private const val CELL = 6
    private const val COLUMNS = 128

    /** 분위기 키워드 → 마을 색 (파스텔). 먼저 맞는 것을 쓴다. */
    private val TOWN_MOODS = listOf(
        listOf("항구", "포구", "해안", "바다", "어촌", "harbor", "port", "sea") to 0x8CCBE0,
        listOf("숲", "나무", "수림", "forest", "wood") to 0xA9D58A,
        listOf("눈", "설", "얼음", "빙", "snow", "ice", "frost") to 0xD6EAF6,
        listOf("화산", "불", "용암", "열", "volcano", "fire", "lava") to 0xF2A97E,
        listOf("사막", "모래", "desert", "sand") to 0xEBD49A,
        listOf("꽃", "벚", "정원", "flower", "garden", "blossom") to 0xF5B8CF,
        listOf("광산", "고원", "돌", "바위", "mine", "stone", "rock") to 0xC9B49A,
        listOf("유령", "묘지", "안개", "ghost", "grave", "mist") to 0xB4A6CF,
        listOf("성", "궁", "왕", "castle", "royal") to 0xD8C2EE,
        listOf("도시", "시티", "city", "metro") to 0xB7C3E0,
    )
    /** 키워드가 없는 마을은 이름으로 정해지는 색 (마을마다 다르게, 다시 그려도 같은 색). */
    private val TOWN_PALETTE = listOf(0xF4C7A1, 0xF6D98B, 0xB9E0B0, 0xA9D3EE, 0xD9C2EE, 0xF3B6B6, 0xF2D0A4, 0xC4E3D8)

    /**
     * 마을 색 (0xRRGGBB): 영역의 `titleColor`(진입 연출 색)가 있으면 그 색을 옅게, 없으면 이름·설명의 분위기 키워드,
     * 그것도 없으면 이름으로 고른 파스텔 색. 지도 그림과 타운맵 마커가 같은 색을 쓴다.
     */
    fun townColor(region: RegionDefinition): Int {
        region.titleColor.trim().removePrefix("#").takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }?.let { hex ->
            val c = hex.toInt(16)
            fun ch(s: Int) = (((c shr s) and 255) + (255 - ((c shr s) and 255)) * 0.45f).toInt().coerceIn(0, 255)
            return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        val text = (region.name + " " + region.description).lowercase()
        TOWN_MOODS.firstOrNull { (words, _) -> words.any { it in text } }?.let { return it.second }
        val key = region.id.ifBlank { region.name }
        return TOWN_PALETTE[Math.floorMod(key.hashCode(), TOWN_PALETTE.size)]
    }

    /** 지붕 테두리용으로 어둡게. */
    private fun rimOf(color: Int): Int {
        fun ch(s: Int) = (((color shr s) and 255) * 0.72f).toInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun kind(region: RegionDefinition): MapKind {
        val explicit = region.properties.get("mapType")?.takeIf { it.isJsonPrimitive }?.asString
        if (explicit != null) return when (explicit) {
            "town", "city" -> MapKind.TOWN
            "harbor" -> MapKind.HARBOR
            "mountain" -> MapKind.MOUNTAIN
            "forest" -> MapKind.FOREST
            "route", "wild" -> MapKind.ROUTE
            "landmark" -> MapKind.LANDMARK
            "beach" -> MapKind.BEACH
            "sea", "water" -> MapKind.SEA
            "island" -> MapKind.ISLAND
            "gate" -> MapKind.ROUTE
            else -> error("${region.id}: 알 수 없는 mapType: $explicit")
        }
        return MapKind.guess(region.name)
    }

    private fun drawn(map: TownMapConfig, regions: List<RegionDefinition>) = regions.filter {
        it.dimension == map.dimension && it.shapes.isNotEmpty() &&
            it.properties.get("placeholder")?.takeIf { p -> p.isJsonPrimitive }?.asBoolean != true
    }

    // Keep the key in drawing order. Labels, flight rules, facilities, weather and
    // music are separate layers. A name can still change the inferred kind or color.
    internal data class Layer(
        val footprint: List<List<List<Double>>>, val priority: Int, val kind: MapKind,
        val color: Int?, val gate: Boolean, val half: String?, val landSize: String?
    )

    internal class ImageInputs(
        private val frame: TownMapConfig, private val layers: List<Layer>,
        private val satellite: Boolean, private val background: ByteArray
    ) {
        fun matches(other: ImageInputs?): Boolean = other != null && satellite == other.satellite &&
            frame == other.frame && layers == other.layers && background.contentEquals(other.background)
    }

    internal fun imageInputs(map: TownMapConfig, regions: List<RegionDefinition>, satellite: Boolean,
                             background: ByteArray): ImageInputs {
        val frame = map.copy(title = "", places = emptyList(), requiredFlyBadges = emptyList(),
            railStations = emptyList(), railLines = emptyList())
        val layers = drawn(map, regions).map { r ->
            val type = kind(r)
            val half = r.properties.get("mapWaterHalf")?.takeIf { it.isJsonPrimitive }?.asString
            val size = r.properties.get("mapLandSize")?.takeIf { it.isJsonPrimitive }?.asString
            Layer(r.shapes.map(::corners), r.priority,
                if (satellite) coverageKind(type) else type,
                if (!satellite && type == MapKind.TOWN) townColor(r) else null,
                !satellite && background.isEmpty() && isGate(r),
                if (satellite) null else half, if (!satellite && half == "around") size else null)
        }
        return ImageInputs(frame, layers, satellite, background)
    }

    // The satellite mask distinguishes only water-adjacent and ordinary land.
    private fun coverageKind(kind: MapKind) = when (kind) {
        MapKind.SEA, MapKind.HARBOR, MapKind.BEACH, MapKind.ISLAND -> MapKind.SEA
        else -> MapKind.LANDMARK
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

    /** Index the current weather in map coordinates. Highest priority wins, then the upper floor. */
    internal fun weatherMask(map: TownMapConfig, regions: List<RegionDefinition>, codes: Map<String, Int>): ByteArray {
        val w = TownWeatherLayer.W
        val h = TownWeatherLayer.H
        val mask = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = mask.createGraphics()
        try {
            drawn(map, regions).filter { it.id in codes }
                .sortedWith(compareBy<RegionDefinition> { it.priority }
                    .thenBy { region -> region.shapes.maxOf { if (it.type == "cuboid") it.max[1] else it.maxY } }
                    .thenByDescending { it.id })
                .forEach { region ->
                    g.color = Color(codes.getValue(region.id))
                    region.shapes.forEach { g.fill(path(map, corners(it), w.toDouble(), h.toDouble())) }
                }
        } finally { g.dispose() }
        val pixels = (mask.raster.dataBuffer as java.awt.image.DataBufferInt).data
        return ByteArray(pixels.size) { pixels[it].toByte() }
    }

    /** Zero outside registered footprints, one on land, two on water. No antialiasing at boundaries. */
    internal fun coverage(map: TownMapConfig, regions: List<RegionDefinition>, w: Int, h: Int): IntArray {
        val mask = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = mask.createGraphics()
        try {
            drawn(map, regions).sortedBy { it.priority }.forEach { region ->
                val water = coverageKind(kind(region)) == MapKind.SEA
                g.color = Color(if (water) 2 else 1)
                region.shapes.forEach { g.fill(path(map, corners(it), w.toDouble(), h.toDouble())) }
            }
        } finally { g.dispose() }
        val pixels = (mask.raster.dataBuffer as java.awt.image.DataBufferInt).data
        for (i in pixels.indices) pixels[i] = pixels[i] and 0xFF
        return pixels
    }

    /** map.png given: the admin's art is the land, only region outlines are drawn on top. */
    private fun overlay(map: TownMapConfig, regions: List<RegionDefinition>, background: ByteArray): BufferedImage {
        val canvas = ImageIO.read(ByteArrayInputStream(background)) ?: error("지도 PNG를 읽을 수 없습니다.")
        val g = canvas.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.stroke = BasicStroke((canvas.width / 512f).coerceAtLeast(1f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            drawn(map, regions).sortedBy { it.priority }.forEach { region ->
                val kind = kind(region)
                val color = Color(if (kind == MapKind.TOWN) townColor(region) else kind.color)
                val paths = region.shapes.map { path(map, corners(it), canvas.width.toDouble(), canvas.height.toDouble()) }
                if (kind == MapKind.HARBOR || kind == MapKind.SEA) {
                    val areas = parts(region, kind, paths)
                    g.color = Color(0xF1D49A)
                    g.fill(areas.land)
                    g.color = Color(OCEAN)
                    g.fill(areas.water)
                    val saved = g.clip
                    g.clip(areas.water)
                    val b = areas.water.bounds.intersection(java.awt.Rectangle(0, 0, canvas.width, canvas.height))
                    g.color = Color(WAVE)
                    for (y in b.y until b.y + b.height step 12)
                        for (x in b.x until b.x + b.width step 24) g.fillRect(x + y % 17, y, 8, 2)
                    g.clip = saved
                    if (kind == MapKind.HARBOR) piers(g, areas.water, region)
                } else paths.forEach { p ->
                    g.color = color; g.fill(p); g.color = color.darker(); g.draw(p)
                }
            }
        } finally { g.dispose() }
        return canvas
    }


    /** World-space footprints that meet or overlap (within two blocks). */
    private fun touches(a: RegionDefinition, b: RegionDefinition): Boolean {
        fun box(r: RegionDefinition): DoubleArray {
            val pts = r.shapes.flatMap { corners(it) }
            return doubleArrayOf(pts.minOf { it[0] }, pts.maxOf { it[0] }, pts.minOf { it[1] }, pts.maxOf { it[1] })
        }
        val x = box(a); val y = box(b)
        return x[0] <= y[1] + 2 && y[0] <= x[1] + 2 && x[2] <= y[3] + 2 && y[2] <= x[3] + 2
    }

    /** One region split into the part drawn as land and the part drawn as water. */
    private class Parts(val land: Area, val water: Area)

    /**
     * `mapType: sea` makes the whole area water. `properties.mapWaterHalf` (`north`/`south`/`west`/`east`)
     * makes only that half of the area water, for zones that are half shore and half sea. `around` keeps only
     * the middle as land (`properties.mapLandSize`, 0.1~0.9 of each side, default 0.4) with sea all round it,
     * for a place built out in the sea such as a stadium; roads to it cross the water as a bridge.
     */
    private fun parts(region: RegionDefinition, kind: MapKind, paths: List<Path2D>): Parts {
        val whole = Area().apply { paths.forEach { add(Area(it)) } }
        if (kind == MapKind.SEA) return Parts(Area(), whole)
        val half = region.properties.get("mapWaterHalf")?.takeIf { it.isJsonPrimitive }?.asString
            ?: if (kind == MapKind.HARBOR) "south" else return Parts(whole, Area())
        val b = whole.bounds2D
        val rect = when (half) {
            "north" -> Rectangle2D.Double(b.x, b.y, b.width, b.height / 2)
            "south" -> Rectangle2D.Double(b.x, b.centerY, b.width, b.height / 2)
            "west" -> Rectangle2D.Double(b.x, b.y, b.width / 2, b.height)
            "east" -> Rectangle2D.Double(b.centerX, b.y, b.width / 2, b.height)
            "around" -> {
                val size = region.properties.get("mapLandSize")?.takeIf { it.isJsonPrimitive }?.asDouble ?: 0.4
                require(size in 0.1..0.9) { "${region.id}: mapLandSize 는 0.1~0.9" }
                val core = Rectangle2D.Double(b.centerX - b.width * size / 2, b.centerY - b.height * size / 2,
                    b.width * size, b.height * size)
                val land = Area(core).apply { intersect(whole) }
                return Parts(land, Area(whole).apply { subtract(land) })
            }
            else -> error("${region.id}: 알 수 없는 mapWaterHalf: $half")
        }
        val water = Area(rect).apply { intersect(whole) }
        return Parts(Area(whole).apply { subtract(water) }, water)
    }

    /** The shape plus a band of [width]/2 cells around it. */
    private fun grown(shape: Area, width: Float) = Area(shape).apply {
        if (!shape.isEmpty) add(Area(BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(shape)))
    }

    /**
     * Town-map style: open sea, land grown around the regions with a coast ring, water zones
     * cut out of it, islands set apart by a strait, then terrain and yellow roads.
     */
    private fun pixelMap(map: TownMapConfig, regions: List<RegionDefinition>): BufferedImage {
        val cols = COLUMNS
        val rows = (cols * (map.maxZ - map.minZ) / (map.maxX - map.minX)).roundToInt().coerceIn(8, 2048 / CELL)
        val all = drawn(map, regions)
        val gates = all.filter { isGate(it) }
        val shown = all - gates.toSet()
        val kinds = shown.associateWith { kind(it) }
        val paths = shown.associateWith { r -> r.shapes.map { path(map, corners(it), cols.toDouble(), rows.toDouble()) } }
        val parts = shown.associateWith { parts(it, kinds.getValue(it), paths.getValue(it)) }

        // An island takes the beaches that touch it with it; a strait keeps the group apart from the mainland.
        val islands = shown.filter { kinds[it] == MapKind.ISLAND }
        val group = islands + shown.filter { r -> kinds[r] == MapKind.BEACH && islands.any { touches(it, r) } }
        val groupLand = Area().apply { group.forEach { add(parts.getValue(it).land) } }
        val mainExact = Area().apply { shown.filter { it !in group }.forEach { add(parts.getValue(it).land) } }
        val water = Area().apply { parts.values.forEach { add(it.water) } }
        val land = Area()
        shown.filter { it !in group }.forEach { land.add(grown(parts.getValue(it).land, 6f)) }
        land.subtract(grown(groupLand, 14f))
        land.subtract(water)
        land.add(mainExact)
        // Both sides give way by two cells where the island group meets the mainland.
        land.subtract(grown(groupLand, 4f))
        land.add(grown(groupLand, 6f).apply { subtract(water); subtract(grown(mainExact, 4f)); add(groupLand) })
        val links = links(map, cols.toDouble(), rows.toDouble(), shown, gates, kinds, parts)
        // A gate across the strait (or any water) is a bridge: its stretch of road stays land.
        links.forEach { link -> link.gate?.let { gate ->
            land.add(Area(BasicStroke(3f).createStrokedShape(link.path)).apply { intersect(grown(gate, 10f)) })
        } }
        links.forEach { link -> link.bridge?.let { ring ->
            land.add(Area(BasicStroke(3f).createStrokedShape(link.path)).apply { intersect(ring) })
        } }
        val seaRoute = water

        val low = BufferedImage(cols, rows, BufferedImage.TYPE_INT_ARGB)
        val g = low.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
            // Land mask first, then colour every cell from it: coast where land meets water, shallows beside it.
            g.color = Color.BLACK; g.fillRect(0, 0, cols, rows)
            g.color = Color.WHITE; g.fill(land)
            val isLand = Array(cols) { x -> BooleanArray(rows) { y -> low.getRGB(x, y) and 0xFFFFFF != 0 } }
            g.color = Color.WHITE; g.fillRect(0, 0, cols, rows)
            g.color = Color.BLACK; g.fill(seaRoute)
            val isRoute = Array(cols) { x -> BooleanArray(rows) { y -> low.getRGB(x, y) and 0xFFFFFF == 0 } }
            fun landAt(x: Int, y: Int) = x in 0 until cols && y in 0 until rows && isLand[x][y]
            for (x in 0 until cols) for (y in 0 until rows) {
                val color = if (isLand[x][y]) {
                    if (!landAt(x - 1, y) || !landAt(x + 1, y) || !landAt(x, y - 1) || !landAt(x, y + 1)) COAST else GRASS
                } else {
                    val shore = (-1..1).any { dx -> (-1..1).any { dy -> landAt(x + dx, y + dy) } }
                    when {
                        shore -> SHALLOW
                        isRoute[x][y] && y % 3 == 0 && (x + y / 3 * 2) % 5 < 2 -> WAVE
                        else -> OCEAN
                    }
                }
                low.setRGB(x, y, color or 0xFF000000.toInt())
            }
            g.clip = land
            val order = listOf(MapKind.ISLAND, MapKind.ROUTE, MapKind.BEACH, MapKind.HARBOR, MapKind.LANDMARK, MapKind.FOREST, MapKind.MOUNTAIN, MapKind.TOWN)
            shown.filter { kinds.getValue(it) in order }
                .sortedWith(compareBy({ it.priority }, { order.indexOf(kinds.getValue(it)) }))
                .forEach { region -> terrain(g, kinds.getValue(region), parts.getValue(region).land, townColor(region)) }
            roads(g, links, land)
            // Towns sit on top of the roads that lead into them.
            shown.filter { kinds[it] == MapKind.TOWN }.sortedBy { it.priority }
                .forEach { region -> terrain(g, MapKind.TOWN, parts.getValue(region).land, townColor(region)) }
        } finally { g.dispose() }
        val canvas = BufferedImage(cols * CELL, rows * CELL, BufferedImage.TYPE_INT_ARGB)
        val out = canvas.createGraphics()
        try {
            out.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
            out.drawImage(low, 0, 0, canvas.width, canvas.height, null)
            shown.filter { kinds[it] == MapKind.HARBOR }.forEach { region ->
                val waterArea = Area(parts.getValue(region).water)
                waterArea.subtract(land)
                waterArea.transform(java.awt.geom.AffineTransform.getScaleInstance(CELL.toDouble(), CELL.toDouble()))
                piers(out, waterArea, region)
            }
        } finally { out.dispose(); low.flush() }
        return canvas
    }

    /**
     * A road between two regions: [gate] is set when it runs through a 도로게이트 piece, [bridge] is the
     * sea ring of a `mapWaterHalf: around` end that the road crosses.
     */
    private class Link(val path: Path2D, val clip: Area, val gate: Area?, val bridge: Area? = null)

    private fun ringed(region: RegionDefinition) =
        region.properties.get("mapWaterHalf")?.takeIf { it.isJsonPrimitive }?.asString == "around"

    /** Road-gate pieces only join the regions on either side; they are not places of their own. */
    private fun isGate(region: RegionDefinition): Boolean {
        val type = region.properties.get("mapType")?.takeIf { it.isJsonPrimitive }?.asString
        return type == "gate" || "게이트" in region.name || "gate" in region.name.lowercase()
    }

    private fun worldBox(points: List<List<Double>>) =
        doubleArrayOf(points.minOf { it[0] }, points.maxOf { it[0] }, points.minOf { it[1] }, points.maxOf { it[1] })

    private fun meets(a: DoubleArray, b: DoubleArray, slack: Double = 2.0) =
        a[0] <= b[1] + slack && b[0] <= a[1] + slack && a[2] <= b[3] + slack && b[2] <= a[3] + slack

    /**
     * The real connections: two regions touching the same road-gate piece are joined through that gate,
     * and regions whose footprints touch each other are joined directly. Water zones get no road.
     */
    private fun links(map: TownMapConfig, width: Double, height: Double, shown: List<RegionDefinition>,
                      gates: List<RegionDefinition>, kinds: Map<RegionDefinition, MapKind>,
                      parts: Map<RegionDefinition, Parts>): List<Link> {
        val roadable = shown.filter { kinds[it] != MapKind.SEA && !parts.getValue(it).land.isEmpty }
        val boxes = roadable.associateWith { r -> r.shapes.map { worldBox(corners(it)) } }
        val centres = roadable.associateWith { parts.getValue(it).land.bounds2D }
        fun cell(x: Double, z: Double) = (x - map.minX) / (map.maxX - map.minX) * width to (z - map.minZ) / (map.maxZ - map.minZ) * height
        fun area(r: RegionDefinition) = parts.getValue(r).land
        // Layers of one zone stacked at the same spot (e.g. a cave under a peak) are not a road.
        fun sameSpot(a: RegionDefinition, b: RegionDefinition) = boxes.getValue(a).map { it.toList() } == boxes.getValue(b).map { it.toList() }
        val result = mutableListOf<Link>()
        val joined = mutableSetOf<Pair<RegionDefinition, RegionDefinition>>()
        gates.flatMap { it.shapes }.forEach { shape ->
            val box = worldBox(corners(shape))
            val ends = roadable.filter { r -> boxes.getValue(r).any { meets(it, box) } }
            val (gx, gy) = cell((box[0] + box[1]) / 2, (box[2] + box[3]) / 2)
            val alongZ = box[3] - box[2] >= box[1] - box[0]
            val gateArea = Area(path(map, corners(shape), width, height).bounds2D)
            ends.forEachIndexed { i, a -> ends.drop(i + 1).forEach { b ->
                if (sameSpot(a, b)) return@forEach
                val ca = centres.getValue(a); val cb = centres.getValue(b)
                // Leave each region along the gate's crossing direction, so the road goes straight through it.
                val road = Path2D.Double().apply {
                    moveTo(ca.centerX, ca.centerY)
                    if (alongZ) { lineTo(gx, ca.centerY); lineTo(gx, cb.centerY) } else { lineTo(ca.centerX, gy); lineTo(cb.centerX, gy) }
                    lineTo(cb.centerX, cb.centerY)
                }
                val clip = grown(Area(area(a)).apply { add(area(b)) }, 8f).apply { add(grown(gateArea, 10f)) }
                result += Link(road, clip, gateArea)
                joined += a to b; joined += b to a
            } }
        }
        roadable.forEachIndexed { i, a -> roadable.drop(i + 1).forEach { b ->
            if ((a to b) in joined || sameSpot(a, b)) return@forEach
            if (boxes.getValue(a).none { x -> boxes.getValue(b).any { y -> meets(x, y) } }) return@forEach
            val ca = centres.getValue(a); val cb = centres.getValue(b)
            val road = Path2D.Double().apply {
                moveTo(ca.centerX, ca.centerY); lineTo(cb.centerX, ca.centerY); lineTo(cb.centerX, cb.centerY)
            }
            val ring = listOf(a, b).filter { ringed(it) }
            val bridge = if (ring.isEmpty()) null else Area().apply { ring.forEach { add(parts.getValue(it).water) } }
            val clip = grown(Area(area(a)).apply { add(area(b)) }, 8f).apply { bridge?.let { add(it) } }
            result += Link(road, clip, null, bridge)
        } }
        return result
    }

    /** Yellow roads along the links, kept on land and inside the regions (and gate) each one joins. */
    private fun roads(g: Graphics2D, links: List<Link>, land: Area) {
        val saved = g.clip
        for ((width, color) in listOf(3f to 0xD9B56C, 2f to 0xFFE19A)) {
            g.color = Color(color)
            g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            links.forEach { link ->
                g.clip = Area(link.clip).apply { intersect(land) }
                g.draw(link.path)
                g.clip = saved
            }
        }
    }

    private fun dots(g: Graphics2D, p: Shape, color: Int, step: Int) {
        val saved = g.clip
        g.clip(p)
        g.color = Color(color)
        val b = p.bounds
        for (y in b.y..b.y + b.height step step) for (x in b.x + (y / step % 2)..b.x + b.width step step) g.fillRect(x, y, 1, 1)
        g.clip = saved
    }

    /** Draw timber jetties from the shore, clipped to this zone's water. */
    private fun piers(parent: Graphics2D, water: Area, region: RegionDefinition) {
        if (water.isEmpty) return
        val b = water.bounds2D
        val g = parent.create() as Graphics2D
        try {
            g.clip(water)
            g.translate(b.centerX, b.centerY)
            val direction = region.properties.get("mapWaterHalf")?.asString
            val side = direction == "west" || direction == "east"
            g.rotate(when (direction) {
                "north" -> Math.PI
                "west" -> Math.PI / 2
                "east" -> -Math.PI / 2
                else -> 0.0
            })
            g.scale((if (side) b.height else b.width) / 32, (if (side) b.width else b.height) / 16)
            for (x in listOf(-9, 6)) {
                g.color = Color(0x785237)
                g.fillRect(x - 1, -8, 5, 12)
                g.fillRect(x - 3, 2, 9, 4)
                g.color = Color(0xFFD492)
                g.fillRect(x, -8, 3, 12)
                g.fillRect(x - 2, 3, 7, 2)
            }
        } finally { g.dispose() }
    }

    private fun terrain(g: Graphics2D, kind: MapKind, footprint: Area, town: Int = 0xEDE3BF) {
        // Round broad rectangular interiors without removing narrow paths or changing the coast.
        val p = if (footprint.isRectangular && kind != MapKind.HARBOR) {
            val b = footprint.bounds2D
            val arc = minOf(10.0, b.width * .65, b.height * .65)
            Area(java.awt.geom.RoundRectangle2D.Double(b.x, b.y, b.width, b.height, arc, arc))
        } else footprint
        if (p.isEmpty) return
        fun rimmed(rim: Int, fill: Int, width: Float = 1f) {
            g.color = Color(rim); g.stroke = BasicStroke(width); g.fill(p); g.draw(p)
            g.color = Color(fill); g.fill(p)
        }
        when (kind) {
            // Wild zones are tall grass; the yellow roads run through them.
            MapKind.ROUTE -> { g.color = Color(0x90CC8B); g.fill(p) }
            MapKind.BEACH -> { rimmed(0xDCC690, 0xF6EBC4); dots(g, p, 0xE5D29C, 3) }
            // Island grass is the land itself (its coast stays visible); only a light texture marks it.
            MapKind.ISLAND -> dots(g, p, 0x99CF90, 5)
            MapKind.MOUNTAIN -> {
                rimmed(0xAB886C, 0xDBBA96)
                val ridge = Area(p)
                for (shade in listOf(0xBD947B, 0x99796F, 0xF3D9B6)) {
                    if (ridge.isEmpty) break
                    ridge.subtract(Area(BasicStroke(5f).createStrokedShape(ridge)))
                    g.color = Color(shade)
                    g.fill(ridge)
                }
            }
            MapKind.FOREST -> rimmed(0x599873, 0x76BC8B)
            // 마을은 분위기 색 (townColor)
            MapKind.TOWN -> rimmed(rimOf(town), town)
            MapKind.LANDMARK -> rimmed(0x85BC89, 0xB9E1A8)
            MapKind.HARBOR -> rimmed(0x99714D, 0xF1D49A)
            MapKind.SEA -> Unit
        }
    }
}
