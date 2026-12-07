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
    fun contains(dimension: String, x: Double, y: Double, z: Double, bounds: AABB): Boolean =
        this.dimension == dimension && shapes.any { it.contains(x, y, z, bounds) }
}

/** Coordinates are the player's feet, in this region's dimension. Omission disables flight. */
data class FlyDestination(val enabled: Boolean = false, val x: Double = 0.0, val y: Double = 64.0,
    val z: Double = 0.0, val yaw: Float = 0f, val pitch: Float = 0f,
    val requiredBadges: List<String> = emptyList()) {
    fun validate() {
        require(listOf(x, y, z).all { it.isFinite() } && x in -29999984.0..29999984.0 && z in -29999984.0..29999984.0) { "공중날기 좌표가 올바르지 않습니다." }
        require(y in -2048.0..2048.0 && yaw.isFinite() && pitch.isFinite() && pitch in -90f..90f) { "공중날기 높이 또는 방향이 올바르지 않습니다." }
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
