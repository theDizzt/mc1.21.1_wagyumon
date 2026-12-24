package com.wagyumon.feature.townmap

/** Chunk-major pixel order. Resume within a chunk when a tick runs out of time. */
internal class SatelliteSweep(val xs: IntArray, val zs: IntArray, val mask: IntArray) {
    val columns = xs.indices.groupBy { xs[it] shr 4 }.values.toList()
    val rows = zs.indices.groupBy { zs[it] shr 4 }.values.toList()
    val count = columns.size * rows.size
    private var chunk = 0
    private var offset = 0
    val complete get() = chunk == 0 && offset == 0

    inline fun <T : Any> step(
        limit: Int, expired: () -> Boolean, lookup: (Int, Int) -> T?, sample: (T, Int, Int, Int) -> Unit
    ) {
        var remaining = limit
        while (chunk < count && remaining > 0) {
            if (expired()) return
            val xx = columns[chunk % columns.size]
            val zz = rows[chunk / columns.size]
            val size = xx.size * zz.size
            var loaded: T? = null
            while (offset < size && remaining > 0) {
                if (offset % 16 == 0 && expired()) return
                val col = xx[offset % xx.size]
                val row = zz[offset / xx.size]
                offset++
                remaining--
                val pixel = row * xs.size + col
                if (mask[pixel] == 0) continue
                val x = xs[col]
                val z = zs[row]
                val source = loaded ?: lookup(x shr 4, z shr 4)
                if (source == null) {
                    offset = size
                    break
                }
                loaded = source
                sample(source, pixel, x, z)
            }
            if (offset == size) {
                chunk++
                offset = 0
            }
        }
        if (chunk == count) chunk = 0
    }
}
