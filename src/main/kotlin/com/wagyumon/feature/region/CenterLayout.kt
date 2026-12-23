package com.wagyumon.feature.region

/** Local axes are right and forward from the middle floor block. Y is the player's feet. */
internal class CenterLayout(val x: Int, val y: Int, val z: Int, val dx: Int, val dz: Int) {
    init { require(kotlin.math.abs(dx) + kotlin.math.abs(dz) == 1) }

    private fun box(left: Int, right: Int, back: Int, front: Int, bottom: Int, top: Int): RegionShape {
        val x1 = x + dx * back - dz * left
        val z1 = z + dz * back + dx * left
        val x2 = x + dx * front - dz * right
        val z2 = z + dz * front + dx * right
        return RegionShape(min = listOf(minOf(x1, x2).toDouble(), (y + bottom).toDouble(), minOf(z1, z2).toDouble()),
            max = listOf(maxOf(x1, x2) + 1.0, (y + top).toDouble(), maxOf(z1, z2) + 1.0))
    }

    fun rectangle(width: Int, depth: Int, height: Int): List<RegionShape> {
        require(width in 1..128 && depth in 1..128 && height in 1..64) { "가로·세로는 1~128, 높이는 1~64로 입력하세요." }
        return listOf(box(-(width - 1) / 2, width / 2, -(depth - 1) / 2, depth / 2, 0, height))
    }

    fun round(): List<RegionShape> = buildList {
        // Interior half-widths measured at successive distances from heal.schem's center.
        val layers = listOf("77666541", "77776653", "877776540", "888776642", "888777652",
            "888777652", "888777652", "888776642", "877776540", "77776653", "77666541",
            "6665542", "554431", "3220", "0")
        layers.forEachIndexed { h, widths ->
            if (h > 0 && widths == layers[h - 1]) return@forEachIndexed
            val top = (h + 1 until layers.size).firstOrNull { layers[it] != widths } ?: layers.size
            val extent = widths.lastIndex
            var start = -extent
            while (start <= extent) {
                val half = widths[kotlin.math.abs(start)].digitToInt()
                var end = start
                while (end < extent && widths[kotlin.math.abs(end + 1)].digitToInt() == half) end++
                add(box(-half, half, start, end, h, top))
                start = end + 1
            }
        }
        // Three-wide recessed doorway. Stop before the exterior path.
        add(box(-1, 1, 8, 8, 0, 3))
    }

    fun landing(shapes: List<RegionShape>, round: Boolean): FlyDestination {
        val base = shapes.first()
        fun axis(i: Int, direction: Int) = when {
            round -> (if (i == 0) x else z) + 0.5 + 11 * direction
            direction > 0 -> base.max[i] + 1.5
            direction < 0 -> base.min[i] - 1.5
            else -> (base.min[i] + base.max[i]) / 2
        }
        return FlyDestination(true, axis(0, dx), base.min[1], axis(2, dz),
            when { dx == 1 -> 90f; dx == -1 -> -90f; dz == 1 -> 180f; else -> 0f })
    }
}
