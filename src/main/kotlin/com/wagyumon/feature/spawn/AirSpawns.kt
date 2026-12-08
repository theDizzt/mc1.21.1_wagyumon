package com.wagyumon.feature.spawn

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.wagyumon.feature.region.RegionModule
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.minecraft.core.BlockPos
import java.util.WeakHashMap
import kotlin.math.floor
import kotlin.math.ceil

/** Ground candidates still determine spawn conditions; relocation happens before entity insertion. */
internal object AirSpawns {
    private data class Pending(val region: String, val heights: IntRange)
    private val pending = WeakHashMap<SpawnablePosition, Pending>()
    fun clear(position: SpawnablePosition) { pending.remove(position) }
    fun prepare(position: SpawnablePosition, region: String, heights: IntRange) {
        pending[position] = Pending(region, heights)
    }
    fun register() {
        ServerLifecycleEvents.SERVER_STOPPED.register { pending.clear() }
        CobblemonEvents.ENTITY_SPAWN.subscribe(Priority.LOWEST) { event ->
            val settings = pending.remove(event.spawnablePosition) ?: return@subscribe
            if (event.isCanceled) return@subscribe
            val entity = event.entity as? PokemonEntity ?: return@subscribe
            val position = event.spawnablePosition
            val world = position.world
            val region = RegionModule.definitions().firstOrNull { it.id == settings.region }
            if (region == null || !entity.behaviour.moving.fly.canFly) {
                event.cancel(); return@subscribe
            }
            val dimension = world.dimension().location().toString()
            val original = entity.position()
            val found = settings.heights.shuffled().any { offset ->
                entity.setPos(original.x, original.y + offset, original.z)
                val box = entity.boundingBox.inflate(0.25)
                if (box.minY < world.minBuildHeight || box.maxY >= world.maxBuildHeight ||
                    !world.worldBorder.isWithinBounds(box)) return@any false
                // Test the whole clearance box rather than allowing intersectPlayer regions to leak.
                for (bx in listOf(box.minX, box.maxX)) for (by in listOf(box.minY, box.maxY)) for (bz in listOf(box.minZ, box.maxZ)) {
                    if (!region.contains(dimension, bx, by, bz, net.minecraft.world.phys.AABB(bx, by, bz, bx, by, bz))) return@any false
                }
                val minX = floor(box.minX).toInt(); val maxX = ceil(box.maxX).toInt() - 1
                val minY = floor(box.minY).toInt(); val maxY = ceil(box.maxY).toInt() - 1
                val minZ = floor(box.minZ).toInt(); val maxZ = ceil(box.maxZ).toInt() - 1
                if ((maxX - minX + 1).toLong() * (maxY - minY + 1) * (maxZ - minZ + 1) > 4096) return@any false
                for (bx in minX..maxX) for (bz in minZ..maxZ) {
                    if (!world.hasChunkAt(BlockPos(bx, minY, bz))) return@any false
                    for (by in minY..maxY) if (!world.getFluidState(BlockPos(bx, by, bz)).isEmpty) return@any false
                }
                world.noCollision(entity, box)
            }
            if (found) entity.setBehaviourFlag(com.cobblemon.mod.common.entity.pokemon.PokemonBehaviourFlag.FLYING, true)
            else { entity.setPos(original); event.cancel() }
        }
    }
}
