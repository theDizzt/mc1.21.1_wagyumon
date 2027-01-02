package com.wagyumon.feature.region

import com.wagyumon.Wagyumon
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.server.MinecraftServer
import net.minecraft.server.commands.FillBiomeCommand
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.biome.Biomes
import kotlin.math.ceil
import kotlin.math.floor

/** Persistent biome edits. Only touch complete 4x4x4 cells in loaded chunks. */
internal object RegionBiomeFill {
    val presets = mapOf(
        "minecraft:swamp" to Biomes.SWAMP,
        "wagyumon:amethyst_marsh" to ResourceKey.create(Registries.BIOME, Wagyumon.id("amethyst_marsh"))
    )

    private data class Area(val dimension: String, val x: IntRange, val y: IntRange, val z: IntRange,
                            val biome: ResourceKey<Biome>) {
        val chunksX = (x.first shr 2)..(x.last shr 2)
        val chunksZ = (z.first shr 2)..(z.last shr 2)
    }
    private val areas = mutableListOf<Area>()
    private val pending = linkedSetOf<Pair<Area, ChunkPos>>()

    fun register() {
        ServerChunkEvents.CHUNK_LOAD.register { level, chunk ->
            val pos = chunk.pos
            for (area in areas) {
                if (pos.x in area.chunksX && pos.z in area.chunksZ &&
                    level.dimension().location().toString() == area.dimension) pending.add(area to pos)
            }
        }
    }

    fun clear() { areas.clear(); pending.clear() }

    fun reload(regions: List<RegionDefinition>) {
        clear()
        for (region in regions) {
            val id = region.properties.get("fillBiome")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            val biome = presets[id] ?: continue
            for (shape in region.shapes) {
                if (shape.type != "cuboid") continue
                fun cells(i: Int) = ceil(shape.min[i] / 4).toInt()..floor((shape.max[i] - 3) / 4).toInt()
                val area = Area(region.dimension, cells(0), cells(1), cells(2), biome)
                if (area.x.isEmpty() || area.y.isEmpty() || area.z.isEmpty()) continue
                if (area.chunksX.count().toLong() * area.chunksZ.count() > 4096) {
                    Wagyumon.LOGGER.warn("바이옴 변경 범위 초과: {}", region.id)
                    continue
                }
                areas.add(area)
                for (x in area.chunksX) for (z in area.chunksZ) pending.add(area to ChunkPos(x, z))
            }
        }
    }

    fun tick(server: MinecraftServer) {
        repeat(4) {
            val work = pending.firstOrNull() ?: return
            pending.remove(work)
            val (area, pos) = work
            val level = server.allLevels.firstOrNull { it.dimension().location().toString() == area.dimension } ?: return@repeat
            val chunk = level.chunkSource.getChunkNow(pos.x, pos.z) ?: return@repeat
            val xs = maxOf(area.x.first, pos.x * 4)..minOf(area.x.last, pos.x * 4 + 3)
            val zs = maxOf(area.z.first, pos.z * 4)..minOf(area.z.last, pos.z * 4 + 3)
            val ys = maxOf(area.y.first, level.minBuildHeight shr 2)..minOf(area.y.last, (level.maxBuildHeight - 1) shr 2)
            if (ys.isEmpty() || xs.all { x -> zs.all { z -> ys.all { y ->
                    chunk.getNoiseBiome(x, y, z).`is`(area.biome)
                } } }) return@repeat
            val target = level.registryAccess().registryOrThrow(Registries.BIOME).getHolder(area.biome).orElse(null)
                ?: return@repeat
            val start = BlockPos(xs.first * 4, ys.first * 4, zs.first * 4)
            val end = BlockPos(xs.last * 4, ys.last * 4, zs.last * 4)
            FillBiomeCommand.fill(level, start, end, target).right().ifPresent {
                Wagyumon.LOGGER.warn("바이옴 적용 실패: {} / {} / {}", area.biome.location(), pos, it.message)
            }
        }
    }
}
