package com.wagyumon.feature.spawn

import com.wagyumon.feature.region.RegionDefinition
import java.util.UUID
import kotlin.math.floor

/**
 * Only cache possible matches. Coordinates, bounding boxes, ownership and life state can
 * change without a chunk transition, so callers must still check those on every query.
 * Candidate snapshots remain safe to iterate when discarding an entity triggers unload.
 */
internal class PopulationIndex<T : Any> {
    private class Entry<T>(val entity: T, val dimension: String, var chunk: Long, val order: Long, var oversized: Boolean = false)
    private class Dimension<T> {
        val buckets = hashMapOf<Long, MutableSet<Entry<T>>>()
        val oversized = hashSetOf<Entry<T>>()
        val cache = hashMapOf<String, Pair<RegionDefinition, List<T>>>()
    }

    private val entries = hashMapOf<UUID, Entry<T>>()
    private val dimensions = hashMapOf<String, Dimension<T>>()
    private var sequence = 0L

    private fun key(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)

    @Synchronized operator fun get(id: UUID): T? = entries[id]?.entity

    @Synchronized fun load(id: UUID, entity: T, dimension: String, cx: Int, cz: Int) {
        val previous = entries[id]
        if (previous != null) remove(previous)
        val entry = Entry(entity, dimension, key(cx, cz), previous?.order ?: sequence++)
        entries[id] = entry
        add(entry)
    }

    @Synchronized fun move(id: UUID, entity: T, cx: Int, cz: Int) {
        val entry = entries[id] ?: return
        val next = key(cx, cz)
        if (entry.entity !== entity || entry.chunk == next) return
        remove(entry)
        entry.chunk = next
        add(entry)
    }

    // A rare oversized or offset hitbox stays in the fallback set until unload. A later
    // size reduction is harmless because the exact bounds are tested by the caller.
    @Synchronized fun markOversized(id: UUID, entity: T) {
        val entry = entries[id] ?: return
        if (entry.entity !== entity || entry.oversized) return
        entry.oversized = true
        val world = dimensions.getValue(entry.dimension)
        world.oversized.add(entry)
        world.cache.clear()
    }

    @Synchronized fun unload(id: UUID, entity: T) {
        val entry = entries[id] ?: return
        if (entry.entity !== entity) return
        entries.remove(id)
        remove(entry)
    }

    private fun add(entry: Entry<T>) {
        val world = dimensions.getOrPut(entry.dimension) { Dimension() }
        if (entry.oversized) world.oversized.add(entry)
        world.buckets.getOrPut(entry.chunk) { hashSetOf() }.add(entry)
        world.cache.clear()
    }

    private fun remove(entry: Entry<T>) {
        val world = dimensions.getValue(entry.dimension)
        val bucket = world.buckets.getValue(entry.chunk)
        bucket.remove(entry)
        if (entry.oversized) world.oversized.remove(entry)
        if (bucket.isEmpty()) world.buckets.remove(entry.chunk)
        world.cache.clear()
        if (world.buckets.isEmpty()) dimensions.remove(entry.dimension)
    }

    @Synchronized fun clear() {
        entries.clear()
        dimensions.clear()
        sequence = 0
    }

    @Synchronized fun candidates(region: RegionDefinition): List<T> {
        val world = dimensions[region.dimension] ?: return emptyList()
        world.cache[region.id]?.let { if (it.first === region) return it.second }
        val found = ArrayList<Entry<T>>()
        val intersect = region.shapes.any { it.intersectPlayer }
        val margin = if (intersect) 16.0 else 0.0
        run {
            var x0 = Int.MAX_VALUE
            var z0 = Int.MAX_VALUE
            var x1 = Int.MIN_VALUE
            var z1 = Int.MIN_VALUE
            fun include(x: Double, z: Double) {
                x0 = minOf(x0, floor((x - margin) / 16).toInt())
                z0 = minOf(z0, floor((z - margin) / 16).toInt())
                x1 = maxOf(x1, floor((x + margin) / 16).toInt())
                z1 = maxOf(z1, floor((z + margin) / 16).toInt())
            }
            for (shape in region.shapes) {
                if (shape.type == "cuboid") {
                    include(shape.min[0], shape.min[2])
                    include(shape.max[0], shape.max[2])
                } else shape.points.forEach { include(it[0], it[1]) }
            }
            if (intersect) for (entry in world.oversized) {
                if ((entry.chunk shr 32).toInt() !in x0..x1 || entry.chunk.toInt() !in z0..z1) found.add(entry)
            }
            // Sparse or world-sized regions must never enumerate millions of empty chunks.
            val width = x1.toLong() - x0 + 1
            val depth = z1.toLong() - z0 + 1
            if (width > 0 && depth > 0 && width <= world.buckets.size / depth) {
                for (x in x0..x1) for (z in z0..z1) world.buckets[key(x, z)]?.let { found.addAll(it) }
            } else {
                for ((key, bucket) in world.buckets) {
                    if ((key shr 32).toInt() in x0..x1 && key.toInt() in z0..z1) found.addAll(bucket)
                }
            }
        }
        // Match the previous insertion order, including the first distribution rejection reason.
        found.sortBy { it.order }
        val result = found.map { it.entity }
        if (world.cache.size >= 256) world.cache.clear()
        world.cache[region.id] = region to result
        return result
    }
}
