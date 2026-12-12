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
    /** Air-spawned wild Pokémon and when they may pick their next flight target (server tick). Server thread only. */
    private class Flyer(val region: String, val heights: IntRange, var next: Int = 0)
    private val flyers = WeakHashMap<PokemonEntity, Flyer>()
    fun clear(position: SpawnablePosition) { pending.remove(position) }
    fun prepare(position: SpawnablePosition, region: String, heights: IntRange) {
        pending[position] = Pending(region, heights)
    }
    fun register() {
        ServerLifecycleEvents.SERVER_STOPPED.register { pending.clear(); flyers.clear() }
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register { server ->
            if (server.tickCount % 10 == 0 && flyers.isNotEmpty()) runCatching { tickFlyers(server.tickCount) }
                .onFailure { com.wagyumon.Wagyumon.LOGGER.warn("공중 포켓몬 이동 실패", it); flyers.clear() }
        }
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
            if (found) {
                entity.setBehaviourFlag(com.cobblemon.mod.common.entity.pokemon.PokemonBehaviourFlag.FLYING, true)
                flyers[entity] = Flyer(region.id, settings.heights)
            }
            else { entity.setPos(original); event.cancel() }
        }
    }

    /**
     * Cobblemon's wander tasks only pick targets near the ground, so a Pokémon spawned higher up just hovers in place.
     * Every few seconds an idle air-spawned wild Pokémon flies to a random clear spot within 10 blocks, at the region's
     * air height above the ground there, inside its region. Stops for good once it is caught, battling or gone.
     */
    private fun tickFlyers(now: Int) {
        val it = flyers.entries.iterator()
        while (it.hasNext()) {
            val (entity, flyer) = it.next()
            if (entity.isRemoved || !entity.isAlive || entity.ownerUUID != null || !entity.pokemon.isWild()) { it.remove(); continue }
            if (entity.isBattling || entity.isBusy || now < flyer.next) continue
            if (!entity.navigation.isDone) continue
            flyer.next = now + 60 + entity.random.nextInt(100)
            val region = RegionModule.definitions().firstOrNull { r -> r.id == flyer.region } ?: continue
            entity.setBehaviourFlag(com.cobblemon.mod.common.entity.pokemon.PokemonBehaviourFlag.FLYING, true)
            val target = pickTarget(entity, region, flyer.heights) ?: continue
            if (!entity.navigation.moveTo(target.x, target.y, target.z, 1.0)) {
                // No path (open air can fail): fly straight when the line there is clear.
                if (clearLine(entity, target)) entity.moveControl.setWantedPosition(target.x, target.y, target.z, 1.0)
            }
        }
    }

    private fun pickTarget(entity: PokemonEntity, region: com.wagyumon.feature.region.RegionDefinition, heights: IntRange): net.minecraft.world.phys.Vec3? {
        val world = entity.level()
        val dimension = world.dimension().location().toString()
        repeat(6) {
            val angle = entity.random.nextDouble() * Math.PI * 2
            val distance = 3.0 + entity.random.nextDouble() * 7.0
            val x = entity.x + Math.cos(angle) * distance
            val z = entity.z + Math.sin(angle) * distance
            val column = BlockPos.containing(x, entity.y, z)
            if (!world.hasChunkAt(column)) return@repeat
            val ground = world.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, column.x, column.z)
            val y = ground + heights.first + entity.random.nextInt(heights.last - heights.first + 1)
            if (!region.contains(dimension, x, y.toDouble(), z, net.minecraft.world.phys.AABB(x, y.toDouble(), z, x, y.toDouble(), z))) return@repeat
            val box = entity.boundingBox.move(x - entity.x, y - entity.y, z - entity.z)
            if (box.minY < world.minBuildHeight || box.maxY >= world.maxBuildHeight || !world.noCollision(entity, box.inflate(0.25))) return@repeat
            if (!world.getFluidState(BlockPos.containing(x, y.toDouble(), z)).isEmpty) return@repeat
            return net.minecraft.world.phys.Vec3(x, y.toDouble(), z)
        }
        return null
    }

    /** Samples the straight flight path for collisions (blocks and entities). */
    private fun clearLine(entity: PokemonEntity, target: net.minecraft.world.phys.Vec3): Boolean {
        val world = entity.level()
        for (i in 1..8) {
            val t = i / 8.0
            val box = entity.boundingBox.move((target.x - entity.x) * t, (target.y - entity.y) * t, (target.z - entity.z) * t)
            if (!world.noCollision(entity, box)) return false
        }
        return true
    }
}
