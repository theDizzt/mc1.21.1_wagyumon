package com.wagyumon.feature.spawn

import com.google.gson.JsonObject
import kotlin.math.floor

data class Distribution(
    val enabled: Boolean = false, val gridSize: Int = 16, val maxPerGrid: Int = 4,
    val minDistance: Int = 5, val sameSpeciesDistance: Int = 8
) {
    init {
        require(gridSize in 4..128 && maxPerGrid in 1..32 &&
            minDistance in 0..64 && sameSpeciesDistance in 0..64) {
            "격자 4~128, 한도 1~32, 거리 0~64"
        }
    }

    data class Point(val x: Double, val y: Double, val z: Double, val species: String)

    fun cell(p: Point) = floor(p.x / gridSize).toInt() to floor(p.z / gridSize).toInt()

    fun rejection(p: Point, others: List<Point>, roll: Int): String? {
        if (!enabled) return null
        val target = cell(p)
        var n = 0
        for (other in others) {
            val dx = p.x - other.x
            val dy = p.y - other.y
            val dz = p.z - other.z
            val squared = dx * dx + dy * dy + dz * dz
            if (squared < minDistance * minDistance) return "최소 거리"
            if (p.species == other.species && squared < sameSpeciesDistance * sameSpeciesDistance)
                return "동종 거리"
            if (kotlin.math.abs(dy) < 8 && cell(other) == target) n++
        }
        if (n >= maxPerGrid) return "격자 한도"
        val chance = when (4 * n / maxPerGrid) {
            0 -> 100
            1 -> 70
            2 -> 30
            else -> 10
        }
        return if (roll >= chance) "밀도 확률" else null
    }

    companion object {
        fun read(table: JsonObject): Distribution {
            val obj = table.get("distribution")?.asJsonObject ?: return Distribution()
            fun number(key: String, default: Int): Int {
                val value = obj.get(key) ?: return default
                require(value.asJsonPrimitive.isNumber) { "$key 정수 필요" }
                return value.asString.toInt()
            }
            val enabled = obj.get("enabled")?.asJsonPrimitive
            require(enabled == null || enabled.isBoolean) { "distribution.enabled true/false 필요" }
            return Distribution(enabled?.asBoolean ?: false, number("gridSize", 16),
                number("maxPerGrid", 4), number("minDistance", 5), number("sameSpeciesDistance", 8))
        }
    }
}
