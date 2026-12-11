package com.wagyumon.feature.region

import net.minecraft.world.phys.AABB

/**
 * An immutable region list with each region's outer box precomputed, so point lookups skip far-away regions
 * with six comparisons instead of running every shape test (polygons walk all their edges). Lookups allocate
 * nothing beyond the result. Safe to share between threads (spawn checks may run off the main thread).
 */
class RegionIndex(val regions: List<RegionDefinition>) {
    private val dimensions = Array(regions.size) { regions[it].dimension }
    /** minX, maxX, minY, maxY, minZ, maxZ per region (inclusive). */
    private val boxes = DoubleArray(regions.size * 6)

    init {
        regions.forEachIndexed { i, region ->
            var minX = Double.POSITIVE_INFINITY; var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY; var maxY = Double.NEGATIVE_INFINITY
            var minZ = Double.POSITIVE_INFINITY; var maxZ = Double.NEGATIVE_INFINITY
            for (shape in region.shapes) {
                if (shape.type == "cuboid" && shape.min.size == 3 && shape.max.size == 3) {
                    minX = minOf(minX, shape.min[0]); maxX = maxOf(maxX, shape.max[0])
                    minY = minOf(minY, shape.min[1]); maxY = maxOf(maxY, shape.max[1])
                    minZ = minOf(minZ, shape.min[2]); maxZ = maxOf(maxZ, shape.max[2])
                } else if (shape.points.isNotEmpty()) {
                    for (p in shape.points) if (p.size >= 2) {
                        minX = minOf(minX, p[0]); maxX = maxOf(maxX, p[0])
                        minZ = minOf(minZ, p[1]); maxZ = maxOf(maxZ, p[1])
                    }
                    minY = minOf(minY, shape.minY); maxY = maxOf(maxY, shape.maxY)
                } else {
                    // Unknown shape: never skip it.
                    minX = Double.NEGATIVE_INFINITY; maxX = Double.POSITIVE_INFINITY
                    minY = Double.NEGATIVE_INFINITY; maxY = Double.POSITIVE_INFINITY
                    minZ = Double.NEGATIVE_INFINITY; maxZ = Double.POSITIVE_INFINITY
                }
            }
            val o = i * 6
            boxes[o] = minX; boxes[o + 1] = maxX; boxes[o + 2] = minY; boxes[o + 3] = maxY; boxes[o + 4] = minZ; boxes[o + 5] = maxZ
        }
    }

    fun isEmpty() = regions.isEmpty()

    /**
     * Whether region [i] can contain the point or touch [box]: shapes test either the point or (cuboids with
     * `intersectPlayer`) the box, so the outer box is compared with both together.
     */
    private fun near(i: Int, dimension: String, x: Double, y: Double, z: Double, box: AABB): Boolean {
        if (dimensions[i] != dimension) return false
        val o = i * 6
        return maxOf(x, box.maxX) >= boxes[o] && minOf(x, box.minX) <= boxes[o + 1] &&
            maxOf(y, box.maxY) >= boxes[o + 2] && minOf(y, box.minY) <= boxes[o + 3] &&
            maxOf(z, box.maxZ) >= boxes[o + 4] && minOf(z, box.minZ) <= boxes[o + 5]
    }

    /** The first region in list order containing the point (same rule as [RegionDefinition.contains]). */
    fun first(dimension: String, x: Double, y: Double, z: Double, box: AABB): RegionDefinition? {
        for (i in regions.indices) if (near(i, dimension, x, y, z, box) && regions[i].contains(dimension, x, y, z, box)) return regions[i]
        return null
    }

    /** First non-null [pick] among the regions containing the point, in list order. */
    inline fun <T> firstNotNull(dimension: String, x: Double, y: Double, z: Double, box: AABB, pick: (RegionDefinition) -> T?): T? {
        var from = 0
        while (true) {
            val i = nextAt(from, dimension, x, y, z, box)
            if (i < 0) return null
            pick(regions[i])?.let { return it }
            from = i + 1
        }
    }

    /** Index of the next region at or after [from] containing the point, or -1. */
    fun nextAt(from: Int, dimension: String, x: Double, y: Double, z: Double, box: AABB): Int {
        for (i in from until regions.size) if (near(i, dimension, x, y, z, box) && regions[i].contains(dimension, x, y, z, box)) return i
        return -1
    }

    /** All regions containing the point, in list order. */
    fun all(dimension: String, x: Double, y: Double, z: Double, box: AABB): List<RegionDefinition> {
        var result: MutableList<RegionDefinition>? = null
        for (i in regions.indices) if (near(i, dimension, x, y, z, box) && regions[i].contains(dimension, x, y, z, box)) {
            (result ?: ArrayList<RegionDefinition>(2).also { result = it }).add(regions[i])
        }
        return result ?: emptyList()
    }

    companion object {
        val EMPTY = RegionIndex(emptyList())
    }
}
