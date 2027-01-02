package com.wagyumon.feature.region

import com.google.gson.JsonObject
import net.minecraft.world.phys.AABB
import kotlin.math.abs

data class RegionDefinition(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val dimension: String = "minecraft:overworld",
    val priority: Int = 0,
    val music: String = "",
    val announce: Boolean = true,
    /** 진입 연출 강조색 `#RRGGBB`. 비우면 기본 금색. */
    val titleColor: String = "",
    val shapes: List<RegionShape> = emptyList(),
    /** Future spawn/weather/map modules can consume these without changing the schema. */
    val properties: JsonObject = JsonObject(),
    val fly: FlyDestination? = null,
) {
    @delegate:Transient
    val footprintArea: Double by lazy {
        val footprint = java.awt.geom.Area()
        for (shape in shapes) {
            val outline = if (shape.type == "cuboid") {
                java.awt.geom.Rectangle2D.Double(shape.min[0], shape.min[2], shape.max[0] - shape.min[0], shape.max[2] - shape.min[2])
            } else java.awt.geom.Path2D.Double().apply {
                moveTo(shape.points.first()[0], shape.points.first()[1])
                for (point in shape.points.drop(1)) lineTo(point[0], point[1])
                closePath()
            }
            footprint.add(java.awt.geom.Area(outline))
        }
        val path = footprint.getPathIterator(null)
        val coordinates = DoubleArray(6)
        var originX = 0.0
        var originZ = 0.0
        var previousX = 0.0
        var previousZ = 0.0
        var twiceArea = 0.0
        while (!path.isDone) {
            when (path.currentSegment(coordinates)) {
                java.awt.geom.PathIterator.SEG_MOVETO -> {
                    originX = coordinates[0]; originZ = coordinates[1]
                    previousX = 0.0; previousZ = 0.0
                }
                java.awt.geom.PathIterator.SEG_LINETO -> {
                    val nextX = coordinates[0] - originX
                    val nextZ = coordinates[1] - originZ
                    twiceArea += previousX * nextZ - previousZ * nextX
                    previousX = nextX; previousZ = nextZ
                }
            }
            path.next()
        }
        abs(twiceArea) / 2
    }

    fun isCenter() = properties.get("facility")?.takeIf { it.isJsonPrimitive }?.asString == "pokemon_center"

    // Allow separate buildings (zone92_moran, 93_airport) to share the same preset.
    internal fun facilityTrack(): String? {
        val zone = properties.get("legacyZone")?.takeIf { it.isJsonPrimitive }?.asString
            ?: id.removePrefix("zone").substringBefore('_')
        return when {
            isCenter() || zone == "92" -> "bgm_a23"
            zone == "93" -> "bgm_a25"
            zone == "91" -> "bgm_b01"
            else -> null
        }
    }

    /** A center may land just outside the building without extending its music or visit zone. */
    fun acceptsLanding(x: Double, y: Double, z: Double, bounds: AABB): Boolean =
        contains(dimension, x, y, z, bounds) || (isCenter() && shapes.any { shape ->
            shape.type == "cuboid" && y in (shape.min[1] - 4)..(shape.max[1] + 4) &&
                x in (shape.min[0] - 12)..(shape.max[0] + 12) && z in (shape.min[2] - 12)..(shape.max[2] + 12)
        })

    fun contains(dimension: String, x: Double, y: Double, z: Double, bounds: AABB): Boolean =
        this.dimension == dimension && shapes.any { it.contains(x, y, z, bounds) }
}

/** Coordinates are the player's feet, in this region's dimension. Omission disables flight. */
data class FlyDestination(val enabled: Boolean = false, val x: Double = 0.0, val y: Double = 64.0,
    val z: Double = 0.0, val yaw: Float = 0f, val pitch: Float = 0f,
    val requiredBadges: List<String> = emptyList(), val name: String = "", val floorOnly: Boolean = true) {
    fun validate() {
        require(listOf(x, y, z).all { it.isFinite() } && x in -29999984.0..29999984.0 && z in -29999984.0..29999984.0) { "공중날기 좌표가 올바르지 않습니다." }
        require(y in -2048.0..2048.0 && yaw.isFinite() && pitch.isFinite() && pitch in -90f..90f) { "공중날기 높이 또는 방향이 올바르지 않습니다." }
        require(name.length <= 40 && name.none { it.isISOControl() || it == '§' }) { "공중날기 스팟 이름은 서식 없이 40자까지 입력하세요." }
        require(requiredBadges.size <= 32 && requiredBadges.distinct().size == requiredBadges.size &&
            requiredBadges.all { it.matches(Regex("[a-z0-9_-]{1,48}")) }) { "공중날기 필수 배지 ID를 확인하세요." }
    }
}

/** Cuboids use [min,max) bounds; polygon edges are included, maxY is excluded. */
data class RegionShape(
    val type: String = "cuboid",
    val min: List<Double> = emptyList(),
    val max: List<Double> = emptyList(),
    val points: List<List<Double>> = emptyList(),
    val minY: Double = -64.0,
    val maxY: Double = 320.0,
    /** Matches Minecraft's dx/dy/dz selectors when importing the old datapack. */
    val intersectPlayer: Boolean = false,
) {
    fun validate() {
        when (type) {
            "cuboid" -> {
                require(min.size == 3 && max.size == 3) { "cuboid min/max must have 3 coordinates" }
                require((0..2).all { min[it].isFinite() && max[it].isFinite() && min[it] < max[it] }) {
                    "cuboid requires finite min < max on every axis"
                }
            }
            "polygon" -> {
                require(!intersectPlayer) { "polygon uses player feet, not bounding-box intersection" }
                require(minY.isFinite() && maxY.isFinite() && minY < maxY) { "polygon requires minY < maxY" }
                require(points.size in 3..256 && points.all { p -> p.size == 2 && p.all(Double::isFinite) }) {
                    "polygon requires 3..256 finite [x,z] points"
                }
                val area = points.indices.sumOf { i ->
                    val a = points[i]
                    val b = points[(i + 1) % points.size]
                    a[0] * b[1] - b[0] * a[1]
                }
                require(abs(area) > 1e-8) { "polygon has zero area" }
                require(points.distinct().size == points.size) { "polygon has duplicate vertices" }
                for (i in points.indices) for (j in i + 1 until points.size) {
                    if (j == i + 1 || (i == 0 && j == points.lastIndex)) continue
                    require(!intersects(points[i], points[(i + 1) % points.size], points[j], points[(j + 1) % points.size])) {
                        "polygon edges must not intersect"
                    }
                }
            }
            else -> error("Unknown region shape: $type")
        }
    }

    private fun intersects(a: List<Double>, b: List<Double>, c: List<Double>, d: List<Double>): Boolean {
        fun cross(p: List<Double>, q: List<Double>, r: List<Double>) =
            (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])
        if (maxOf(a[0], b[0]) < minOf(c[0], d[0]) || maxOf(c[0], d[0]) < minOf(a[0], b[0]) ||
            maxOf(a[1], b[1]) < minOf(c[1], d[1]) || maxOf(c[1], d[1]) < minOf(a[1], b[1])) return false
        return cross(a, b, c) * cross(a, b, d) <= 0 && cross(c, d, a) * cross(c, d, b) <= 0
    }

    fun contains(x: Double, y: Double, z: Double, bounds: AABB): Boolean {
        if (type == "cuboid") {
            if (intersectPlayer) return bounds.maxX > min[0] && bounds.minX < max[0] &&
                bounds.maxY > min[1] && bounds.minY < max[1] && bounds.maxZ > min[2] && bounds.minZ < max[2]
            return x >= min[0] && x < max[0] && y >= min[1] && y < max[1] && z >= min[2] && z < max[2]
        }
        if (y < minY || y >= maxY) return false
        var inside = false
        var previous = points.last()
        for (current in points) {
            val ax = previous[0]; val az = previous[1]
            val bx = current[0]; val bz = current[1]
            val cross = (x - ax) * (bz - az) - (z - az) * (bx - ax)
            if (abs(cross) < 1e-8 && x >= minOf(ax, bx) && x <= maxOf(ax, bx) &&
                z >= minOf(az, bz) && z <= maxOf(az, bz)) return true
            if ((az > z) != (bz > z) && x < (bx - ax) * (z - az) / (bz - az) + ax) inside = !inside
            previous = current
        }
        return inside
    }
}
