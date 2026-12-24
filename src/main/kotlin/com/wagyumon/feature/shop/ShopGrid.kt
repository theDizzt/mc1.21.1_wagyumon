package com.wagyumon.feature.shop

/** Geometry uses panel-local coordinates. A visible position is never a server trade ID. */
class ShopGrid(width: Int, height: Int, private val size: Int, start: Int) {
    val columns = 5
    val x = 8
    val y = 48
    val cell = (width * 3 / 5 / columns).coerceIn(34, 50)
    val rows = ((height - y - 54) / cell).coerceAtLeast(1)
    val right = x + cell * columns
    val bottom = y + cell * rows
    val limit = ((size + columns - 1) / columns - rows).coerceAtLeast(0)
    var firstRow = start.coerceIn(0, limit)
        set(value) { field = value.coerceIn(0, limit) }
    val first get() = firstRow * columns
    val end get() = minOf(size, first + rows * columns)
    val thumbHeight = ((bottom - y) * rows / (limit + rows)).coerceAtLeast(10)
    val travel = bottom - y - thumbHeight
    val thumbY get() = y + travel * firstRow / limit.coerceAtLeast(1)

    fun hit(mx: Int, my: Int): Int? {
        if (mx !in x until right || my !in y until bottom) return null
        val dx = mx - x
        val dy = my - y
        if (dx % cell >= cell - 2 || dy % cell >= cell - 2) return null
        return (first + dy / cell * columns + dx / cell).takeIf { it < size }
    }
}
